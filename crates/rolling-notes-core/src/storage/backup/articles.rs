use std::fs::{self, File};
use std::io::{self, Read, Seek, Write};
use std::path::Path;

use rusqlite::{Connection, params};
use serde::{Deserialize, Serialize};
use tempfile::{Builder, TempDir};
use uuid::Uuid;
use zip::{ZipArchive, ZipWriter, write::SimpleFileOptions};

use crate::article::{MAX_IMAGES, valid_saved_html, web_url};
use crate::storage::{ArticleImageMetadata, Error, Result, sync_media_dir};

// Use the maximum configurable sizes, independent of current download preferences.
// Image numbers can have gaps after a partial download.
const ARTICLE_LIMIT: u32 = 128 * 1024 * 1024;
const IMAGE_LIMIT: u64 = 16 * 1024 * 1024;
const PAGE: &str = "article.html";

#[derive(Deserialize, Serialize)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
pub(super) struct Article {
    uuid: String,
    note_id: i64,
    url: String,
    title: String,
    size_bytes: u32,
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    images: Vec<u8>,
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub(super) image_metadata: Vec<ArticleImageMetadata>,
}

impl Article {
    pub fn snapshot(db: &Connection, dir: &Path) -> Result<Vec<Self>> {
        let mut stmt = db.prepare(
            "SELECT uuid, noteId, url, title, sizeBytes, imageMetadata FROM cache.articles ORDER BY rowid",
        )?;
        let mut rows = stmt.query([])?;
        let mut articles = Vec::new();
        while let Some(row) = rows.next()? {
            let mut article = Self {
                uuid: row.get(0)?,
                note_id: row.get(1)?,
                url: row.get(2)?,
                title: row.get(3)?,
                size_bytes: row.get(4)?,
                images: Vec::new(),
                image_metadata: serde_json::from_str(&row.get::<_, String>(5)?)?,
            };
            article.validate()?;
            let path = dir.join(&article.uuid);
            if !path.symlink_metadata()?.is_dir() {
                return Err(Error::InvalidInput("expected an article directory"));
            }
            for entry in fs::read_dir(path)? {
                let name = entry?.file_name();
                if let Some(i) = name.to_str().and_then(|s| s.parse::<u8>().ok())
                    && i < MAX_IMAGES
                    && name == i.to_string().as_str()
                {
                    article.images.push(i);
                }
            }
            article.images.sort_unstable();
            articles.push(article);
        }
        Ok(articles)
    }

    pub fn validate(&self) -> Result<()> {
        ArticleImageMetadata::validate_all(&self.image_metadata)?;
        if !Uuid::try_parse(&self.uuid).is_ok_and(|id| id.to_string() == self.uuid)
            || !web_url(&self.url)
            || self.title.chars().count() > 300
            || !(1..=ARTICLE_LIMIT).contains(&self.size_bytes)
            || self.images.contains(&MAX_IMAGES)
        {
            return Err(Error::InvalidInput("invalid article in backup"));
        }
        Ok(())
    }

    pub fn files(&self) -> impl Iterator<Item = String> {
        std::iter::once(PAGE.to_owned()).chain(self.images.iter().map(u8::to_string))
    }

    pub fn zip_path(&self, file: &str) -> String {
        format!("articles/{}/{file}", self.uuid)
    }

    pub fn write_zip(
        &self,
        dir: &Path,
        zip: &mut ZipWriter<impl Write + Seek>,
        options: SimpleFileOptions,
    ) -> Result<()> {
        let mut remaining = u64::from(self.size_bytes);
        for name in self.files() {
            let path = dir.join(&self.uuid).join(&name);
            let metadata = path.symlink_metadata()?;
            if !metadata.is_file() {
                return Err(Error::InvalidInput("expected an article file"));
            }
            zip.start_file(self.zip_path(&name), options)?;
            copy_file(
                &name,
                metadata.len(),
                &mut remaining,
                File::open(path)?,
                zip,
            )?;
        }
        if remaining != 0 {
            return Err(Error::InvalidInput("incomplete cached article"));
        }
        Ok(())
    }

    pub fn stage(&mut self, dir: &Path, zip: &mut ZipArchive<impl Read + Seek>) -> Result<TempDir> {
        // Never overwrite live files, even when restoring the just-exported archive.
        let uuid = Uuid::new_v4().to_string();
        let staged = Builder::new().prefix(&uuid).rand_bytes(0).tempdir_in(dir)?;
        let mut remaining = u64::from(self.size_bytes);
        for name in self.files() {
            let entry = zip.by_name(&self.zip_path(&name))?;
            if !entry.is_file() {
                return Err(Error::InvalidInput("invalid article file"));
            }
            let mut file = File::create_new(staged.path().join(&name))?;
            copy_file(&name, entry.size(), &mut remaining, entry, &mut file)?;
            file.sync_all()?;
        }
        if remaining != 0 {
            return Err(Error::InvalidInput("article size does not match manifest"));
        }
        sync_media_dir(staged.path())?;
        self.uuid = uuid;
        Ok(staged)
    }

    pub fn insert(&self, db: &Connection) -> Result<()> {
        // SQLite cannot enforce foreign keys across the two attached databases.
        let changed = db.execute(
            "INSERT INTO cache.articles(uuid, noteId, url, title, sizeBytes, imageMetadata)
             SELECT ?1, id, ?3, ?4, ?5, ?6 FROM main.notes WHERE id = ?2",
            params![
                self.uuid,
                self.note_id,
                self.url,
                self.title,
                self.size_bytes,
                serde_json::to_string(&self.image_metadata)?
            ],
        )?;
        if changed != 1 {
            return Err(Error::InvalidInput("missing article owner"));
        }
        Ok(())
    }
}

// Apply the same checks in both directions so an incomplete cache cannot produce
// a backup that the reader would reject. Read through EOF for ZIP CRC verification.
fn copy_file(
    name: &str,
    size: u64,
    remaining: &mut u64,
    source: impl Read,
    output: &mut impl Write,
) -> Result<()> {
    if size == 0 || size > *remaining || (name != PAGE && size > IMAGE_LIMIT) {
        return Err(Error::InvalidInput("invalid article file size"));
    }
    let mut input = source.take(size + 1);
    if name == PAGE {
        let mut html = String::with_capacity(size as usize);
        input.read_to_string(&mut html)?;
        if html.len() as u64 != size || !valid_saved_html(&html) {
            return Err(Error::InvalidInput("invalid article HTML"));
        }
        output.write_all(html.as_bytes())?;
    } else if io::copy(&mut input, output)? != size {
        return Err(Error::InvalidInput("incomplete article image"));
    }
    *remaining -= size;
    Ok(())
}
