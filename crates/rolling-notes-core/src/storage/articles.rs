use std::collections::HashSet;
use std::fs;
use std::path::Path;

use rusqlite::{OptionalExtension, TransactionBehavior, params};
use serde::{Deserialize, Serialize};
use uuid::Uuid;

use super::{Error, NotesStore, Result};
use crate::article::MAX_IMAGES;

// Indexed by the local file number for this version only. Keep the hashes
// out of ArticlePreview so reading a note never loads its image metadata.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
pub struct ArticleImageMetadata {
    pub index: u8,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub url_hash: Option<String>,
    pub original_hash: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub compressed_hash: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub etag: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub last_modified: Option<String>,
}

impl ArticleImageMetadata {
    pub(super) fn validate_all(entries: &[Self]) -> Result<()> {
        let mut seen = HashSet::new();
        for entry in entries {
            let digests = [
                entry.url_hash.as_ref(),
                Some(&entry.original_hash),
                entry.compressed_hash.as_ref(),
            ];
            let validators = [entry.etag.as_ref(), entry.last_modified.as_ref()];
            if entry.index >= MAX_IMAGES
                || validators.into_iter().flatten().any(|value| {
                    value.len() > 512 || !value.bytes().all(|c| (b' '..=b'~').contains(&c))
                })
                || !seen.insert(entry.index)
                || digests.into_iter().flatten().any(|digest| {
                    digest.len() != 64 || !digest.bytes().all(|c| c.is_ascii_hexdigit())
                })
            {
                return Err(Error::InvalidInput("invalid article image metadata"));
            }
        }
        Ok(())
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ArticlePreview {
    pub uuid: String,
    pub url: String,
    pub title: String,
    pub size_bytes: i64,
    pub had_download_errors: bool,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct SavedArticle {
    pub preview: ArticlePreview,
    pub note_id: i64,
    pub note_text: String,
    pub group_name: Option<String>,
}

fn read_preview(row: &rusqlite::Row<'_>) -> rusqlite::Result<ArticlePreview> {
    Ok(ArticlePreview {
        uuid: row.get(0)?,
        url: row.get(1)?,
        title: row.get(2)?,
        size_bytes: row.get(3)?,
        had_download_errors: row.get(4)?,
    })
}

impl NotesStore {
    pub fn has_articles(&self) -> Result<bool> {
        Ok(self.articles.is_some()
            && self.connection.query_row(
                "SELECT EXISTS(SELECT 1 FROM cache.articles)",
                [],
                |row| row.get(0),
            )?)
    }

    /// The index and the published article directories live outside Android backups.
    /// A connection-local trigger participates in the same commit as a delete or restore.
    pub fn attach_articles(&mut self, directory: &Path) -> Result<()> {
        fs::create_dir_all(directory)?;
        let db = directory.join("articles.db");
        self.connection
            .execute("ATTACH DATABASE ?1 AS cache", [db.to_string_lossy()])?;
        let tx = self
            .connection
            .transaction_with_behavior(TransactionBehavior::Immediate)?;
        tx.execute_batch(
            "CREATE TABLE IF NOT EXISTS cache.articles (
                uuid TEXT NOT NULL PRIMARY KEY, noteId INTEGER NOT NULL,
                url TEXT NOT NULL, title TEXT NOT NULL, sizeBytes INTEGER NOT NULL,
                hadDownloadErrors INTEGER NOT NULL DEFAULT 0,
                imageMetadata TEXT NOT NULL DEFAULT '[]',
                UNIQUE (noteId, url)
            );
            CREATE TEMP TRIGGER remove_note_articles AFTER DELETE ON main.notes BEGIN
                DELETE FROM articles WHERE noteId = OLD.id;
            END;",
        )?;
        if !tx.column_exists(Some("cache"), "articles", "hadDownloadErrors")? {
            tx.execute_batch(
                "ALTER TABLE cache.articles ADD COLUMN hadDownloadErrors INTEGER NOT NULL DEFAULT 0",
            )?;
        }
        if !tx.column_exists(Some("cache"), "articles", "imageMetadata")? {
            tx.execute_batch(
                "ALTER TABLE cache.articles ADD COLUMN imageMetadata TEXT NOT NULL DEFAULT '[]'",
            )?;
        }
        // Keep the index beside the cache so titles stay out of Android backups.
        if !tx.table_exists(Some("cache"), "article_trigrams")? {
            tx.execute_batch(
                "DROP TRIGGER IF EXISTS cache.articles_fts_before_update;
                DROP TRIGGER IF EXISTS cache.articles_fts_before_delete;
                DROP TRIGGER IF EXISTS cache.articles_fts_after_update;
                DROP TRIGGER IF EXISTS cache.articles_fts_after_insert;
                DROP TABLE IF EXISTS cache.articles_fts;

                CREATE VIRTUAL TABLE cache.article_trigrams USING fts5(
                    title, noteId UNINDEXED, tokenize='trigram remove_diacritics 1', content=articles
                );
                INSERT INTO cache.article_trigrams(article_trigrams) VALUES ('rebuild');
                CREATE TRIGGER cache.article_trigrams_delete AFTER DELETE ON articles BEGIN
                    INSERT INTO article_trigrams(article_trigrams, rowid, title) VALUES ('delete', OLD.rowid, OLD.title);
                END;
                CREATE TRIGGER cache.article_trigrams_update AFTER UPDATE ON articles
                WHEN OLD.title != NEW.title OR OLD.rowid != NEW.rowid BEGIN
                    INSERT INTO article_trigrams(article_trigrams, rowid, title) VALUES ('delete', OLD.rowid, OLD.title);
                    INSERT INTO article_trigrams(rowid, title) VALUES (NEW.rowid, NEW.title);
                END;
                CREATE TRIGGER cache.article_trigrams_insert AFTER INSERT ON articles BEGIN
                    INSERT INTO article_trigrams(rowid, title) VALUES (NEW.rowid, NEW.title);
                END;",
            )?;
        }
        tx.commit()?;
        self.articles = Some(directory.to_owned());
        self.collect_orphan_articles();
        Ok(())
    }

    pub(super) fn collect_orphan_articles(&self) {
        let Some(dir) = &self.articles else { return };
        // Only UUID directories are published. Interrupted downloads stay in staging.
        let Ok(entries) = fs::read_dir(dir) else {
            return;
        };
        let Ok(mut stmt) = self.connection.prepare("SELECT uuid FROM cache.articles") else {
            return;
        };
        let Ok(rows) = stmt.query_map([], |r| r.get::<_, String>(0)) else {
            return;
        };
        let Ok(retained) = rows.collect::<rusqlite::Result<HashSet<_>>>() else {
            return;
        };
        for entry in entries.flatten() {
            if let Ok(name) = entry.file_name().into_string()
                && Uuid::try_parse(&name).is_ok()
                && !retained.contains(&name)
            {
                let _ = fs::remove_dir_all(entry.path());
            }
        }
    }

    pub fn article_image_metadata(&self, uuid: &str) -> Result<Vec<ArticleImageMetadata>> {
        let json: String = self.connection.query_row(
            "SELECT imageMetadata FROM cache.articles WHERE uuid = ?1",
            [uuid],
            |r| r.get(0),
        )?;
        Ok(serde_json::from_str(&json)?)
    }

    pub fn save_article(
        &mut self,
        note_id: i64,
        text: &str,
        previous: Option<&str>,
        article: &ArticlePreview,
        image_metadata: &[ArticleImageMetadata],
    ) -> Result<()> {
        ArticleImageMetadata::validate_all(image_metadata)?;
        let dir = self
            .articles
            .as_ref()
            .ok_or(Error::Conflict("article cache unavailable"))?;
        if !Uuid::try_parse(&article.uuid).is_ok_and(|id| id.to_string() == article.uuid)
            || !dir.join(&article.uuid).join("article.html").is_file()
        {
            return Err(Error::InvalidInput("missing article files"));
        }
        let tx = self.connection.transaction()?;
        let current: Option<String> = tx
            .query_row(
                "SELECT uuid FROM cache.articles WHERE noteId = ?1 AND url = ?2",
                params![note_id, article.url],
                |r| r.get(0),
            )
            .optional()?;
        if current.as_deref() != previous {
            return Err(Error::Conflict("article changed while downloading"));
        }
        let changed = tx.execute(
            "INSERT INTO cache.articles(uuid, noteId, url, title, sizeBytes, hadDownloadErrors, imageMetadata)
             SELECT ?1, id, ?3, ?4, ?5, ?6, ?7 FROM main.notes WHERE id = ?2 AND text = ?8
             ON CONFLICT(noteId, url) DO UPDATE SET uuid = excluded.uuid,
                title = excluded.title, sizeBytes = excluded.sizeBytes,
                hadDownloadErrors = excluded.hadDownloadErrors, imageMetadata = excluded.imageMetadata",
            params![
                article.uuid,
                note_id,
                article.url,
                article.title,
                article.size_bytes,
                article.had_download_errors,
                serde_json::to_string(image_metadata)?,
                text
            ],
        )?;
        if changed != 1 {
            return Err(Error::Conflict("note changed while downloading"));
        }
        tx.commit()?;
        if let Some(uuid) =
            current.filter(|uuid| uuid != &article.uuid && Uuid::try_parse(uuid).is_ok())
        {
            let _ = fs::remove_dir_all(dir.join(uuid));
        }
        Ok(())
    }

    pub fn delete_articles(&mut self, uuids: &[String]) -> Result<()> {
        self.connection.execute(
            "DELETE FROM cache.articles WHERE uuid IN (SELECT value FROM json_each(?1))",
            [serde_json::to_string(uuids)?],
        )?;
        self.collect_orphan_articles();
        Ok(())
    }

    pub fn article_previews(&self, id: i64) -> Result<Vec<ArticlePreview>> {
        if self.articles.is_none() {
            return Ok(vec![]);
        }
        let mut stmt = self.connection.prepare_cached(
            "SELECT uuid, url, title, sizeBytes, hadDownloadErrors
             FROM cache.articles WHERE noteId = ?1 ORDER BY rowid",
        )?;
        Ok(stmt
            .query_map([id], read_preview)?
            .collect::<rusqlite::Result<_>>()?)
    }

    pub fn saved_articles(&self) -> Result<Vec<SavedArticle>> {
        if self.articles.is_none() {
            return Ok(vec![]);
        }
        let mut stmt = self.connection.prepare_cached(
            "SELECT a.uuid, a.url, a.title, a.sizeBytes, a.hadDownloadErrors, n.id, n.text, g.name
             FROM cache.articles AS a
             JOIN main.notes AS n ON n.id = a.noteId
             LEFT JOIN main.notes AS parent ON parent.id = n.parentId
             JOIN main.note_groups AS g ON g.id = coalesce(n.groupId, parent.groupId)
             ORDER BY a.sizeBytes DESC, a.rowid",
        )?;
        Ok(stmt
            .query_map([], |row| {
                Ok(SavedArticle {
                    preview: read_preview(row)?,
                    note_id: row.get(5)?,
                    note_text: row.get(6)?,
                    group_name: row.get(7)?,
                })
            })?
            .collect::<rusqlite::Result<_>>()?)
    }
}
