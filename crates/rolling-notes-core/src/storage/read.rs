use std::collections::{BTreeSet, HashMap};
use std::fmt::Write;

use rusqlite::{Params, Row, ToSql, params};

use super::highlights::note_highlights;
use super::{NoteHighlights, NotesStore, Result, Tag};
use crate::markdown::{MarkdownEntry, MarkdownNote};

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Group {
    pub id: i64,
    pub name: Option<String>,
    pub icon_key: String,
    pub sort_order: i64,
    pub has_notes: bool,
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct VoiceAttachment {
    pub uuid: String,
    pub duration_ms: i64,
    pub waveform: Option<[u8; 64]>,
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Note {
    pub id: i64,
    pub text: String,
    pub created_at: String,
    pub created_zone_id: String,
    pub updated_at: Option<String>,
    pub updated_zone_id: Option<String>,
    pub group_id: Option<i64>,
    pub parent_id: Option<i64>,
    pub day: Option<String>,
    pub sort_order: i64,
    pub audio: Option<VoiceAttachment>,
    pub tags: Vec<Tag>,
    pub articles: Vec<super::ArticlePreview>,
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct NoteTree {
    pub note: Note,
    pub children: Vec<Note>,
}

pub enum TagFilter {
    Untagged,
    Selected {
        included: Vec<i64>,
        excluded: Vec<i64>,
        match_any: bool,
    },
}

#[derive(Default)]
pub struct SearchFilters {
    pub tags: Option<TagFilter>,
    pub has_articles: Option<bool>,
    pub with_audio: bool,
}

#[derive(Default, Debug)]
pub struct SearchResult {
    pub trees: Vec<NoteTree>,
    pub matched_ids: Vec<i64>,
    pub highlights: HashMap<i64, NoteHighlights>,
}

impl From<Note> for MarkdownNote {
    fn from(note: Note) -> Self {
        Self {
            id: note.id,
            text: note.text,
            sort_order: note.sort_order,
            duration_ms: note.audio.map(|attachment| attachment.duration_ms),
        }
    }
}

impl From<NoteTree> for MarkdownEntry {
    fn from(mut tree: NoteTree) -> Self {
        Self {
            day: tree.note.day.take(),
            root: tree.note.into(),
            children: tree.children.into_iter().map(Into::into).collect(),
        }
    }
}

// Each candidate is one note body or one article title. Never combine words from
// different sources. For short-only queries, scan just the selected group and date.
fn text_matches(articles: bool, indexed: bool, short: bool) -> String {
    let mut sources = if indexed {
        "SELECT rowid AS id, text AS body FROM notes_fts WHERE notes_fts MATCH ?3"
    } else {
        "SELECT id, text AS body FROM notes WHERE id IN (SELECT id FROM scoped)"
    }
    .to_owned();
    if articles {
        sources.push_str(if indexed {
            " UNION ALL SELECT noteId, title FROM cache.article_trigrams WHERE article_trigrams MATCH ?3"
        } else {
            " UNION ALL SELECT noteId, title FROM cache.articles WHERE noteId IN (SELECT id FROM scoped)"
        });
    }
    let check = if short {
        "WHERE NOT EXISTS (
            SELECT 1 FROM json_each(?) AS term WHERE NOT EXISTS (
                SELECT 1 FROM search_words WHERE input = candidate.body AND instr(token, term.value) > 0
            )
        )"
    } else {
        ""
    };
    format!("s.id IN (SELECT id FROM ({sources}) AS candidate {check})")
}

impl NotesStore {
    pub fn has_audio(&self) -> Result<bool> {
        Ok(self
            .connection
            .query_row("SELECT EXISTS(SELECT 1 FROM audio)", [], |row| row.get(0))?)
    }

    pub fn groups(&self) -> Result<Vec<Group>> {
        let mut stmt = self.connection.prepare(
            "SELECT id, name, iconKey, sortOrder, EXISTS(SELECT 1 FROM notes WHERE groupId = g.id)
             FROM note_groups AS g ORDER BY sortOrder, id",
        )?;
        let groups = stmt.query_map([], |row| {
            Ok(Group {
                id: row.get(0)?,
                name: row.get(1)?,
                icon_key: row.get(2)?,
                sort_order: row.get(3)?,
                has_notes: row.get(4)?,
            })
        })?;
        Ok(groups.collect::<rusqlite::Result<_>>()?)
    }

    /// Archive days with at least one root in the group, newest first.
    pub fn note_days(&self, group_id: i64) -> Result<Vec<String>> {
        let mut stmt = self.connection.prepare(
            "SELECT DISTINCT day FROM notes WHERE groupId = ?1 AND day IS NOT NULL ORDER BY day DESC",
        )?;
        let days = stmt.query_map([group_id], |row| row.get(0))?;
        Ok(days.collect::<rusqlite::Result<_>>()?)
    }

    /// All roots in the chosen group/day, or across the group when day is absent.
    pub fn notes(&self, group_id: i64, day: Option<&str>) -> Result<Vec<NoteTree>> {
        Ok(self
            .read_trees(
                "visible AS (SELECT id, rootId, 0 AS matched FROM scoped)",
                params![group_id, day],
                &[],
            )?
            .trees)
    }

    /// Return full trees for context, with each direct hit listed once in display order.
    pub fn search_notes(
        &self,
        group_id: i64,
        day: Option<&str>,
        query: &str,
        filters: Option<SearchFilters>,
    ) -> Result<SearchResult> {
        let mut args: Vec<&dyn ToSql> = vec![&group_id, &day];
        let mut conditions = Vec::new();
        let text_condition;
        let mut expression = String::new();
        let mut terms = Vec::new();
        let short_json;
        if !query.trim().is_empty() {
            let mut short = Vec::new();
            let mut words = self
                .connection
                .prepare("SELECT DISTINCT token FROM search_words WHERE input = ?1")?;
            for word in words.query_map([query], |row| row.get::<_, String>(0))? {
                let word = word?;
                if word.chars().nth(2).is_none() {
                    short.push(word.clone());
                } else {
                    // Quoted phrases require contiguous trigrams and keep FTS operators literal.
                    write!(expression, " \"{word}\"").unwrap();
                }
                terms.push(word);
            }
            if expression.is_empty() && short.is_empty() {
                return Ok(SearchResult::default());
            }
            if !expression.is_empty() {
                args.push(&expression);
            }
            if !short.is_empty() {
                short_json = serde_json::to_string(&short)?;
                args.push(&short_json);
            }
            text_condition = text_matches(
                self.articles.is_some(),
                !expression.is_empty(),
                !short.is_empty(),
            );
            conditions.push(text_condition.as_str());
        }
        let filters = filters.unwrap_or_default();
        if filters.with_audio {
            conditions.push("EXISTS (SELECT 1 FROM audio WHERE noteId = s.id)");
        }
        if let Some(has_articles) = filters.has_articles {
            conditions.push(match (self.articles.is_some(), has_articles) {
                (true, true) => "EXISTS (SELECT 1 FROM cache.articles WHERE noteId = s.id)",
                (true, false) => "NOT EXISTS (SELECT 1 FROM cache.articles WHERE noteId = s.id)",
                (false, true) => return Ok(SearchResult::default()),
                (false, false) => "1",
            });
        }
        let included_json;
        let excluded_json;
        let required;
        match &filters.tags {
            Some(TagFilter::Untagged) => {
                conditions.push("NOT EXISTS (SELECT 1 FROM note_tags WHERE noteId = s.id)");
            }
            Some(TagFilter::Selected {
                included,
                excluded,
                match_any,
            }) => {
                // One bound parameter per set keeps large selections below SQLite's variable limit.
                if !included.is_empty() {
                    let ids = included.iter().collect::<BTreeSet<_>>();
                    included_json = serde_json::to_string(&ids)?;
                    args.push(&included_json);
                    if *match_any || ids.len() == 1 {
                        conditions.push(
                            "EXISTS (SELECT 1 FROM note_tags WHERE noteId = s.id
                                     AND tagId IN (SELECT value FROM json_each(?)))",
                        );
                    } else {
                        required = ids.len() as i64;
                        args.push(&required);
                        conditions.push(
                            "(SELECT COUNT(*) FROM note_tags WHERE noteId = s.id
                              AND tagId IN (SELECT value FROM json_each(?))) = ?",
                        );
                    }
                }
                if !excluded.is_empty() {
                    excluded_json = serde_json::to_string(excluded)?;
                    args.push(&excluded_json);
                    conditions.push(
                        "NOT EXISTS (SELECT 1 FROM note_tags WHERE noteId = s.id
                                     AND tagId IN (SELECT value FROM json_each(?)))",
                    );
                }
            }
            None => {}
        }
        if conditions.is_empty() {
            return Ok(SearchResult::default());
        }
        self.read_trees(
            &format!(
                "hits AS MATERIALIZED (
                SELECT s.id, s.rootId FROM scoped s WHERE {}
            ),
            visible AS (
                SELECT s.id, s.rootId, hits.id IS NOT NULL AS matched
                FROM scoped s LEFT JOIN hits ON hits.id = s.id
                WHERE s.rootId IN (SELECT rootId FROM hits)
            )",
                conditions.join(" AND ")
            ),
            args.as_slice(),
            &terms,
        )
    }

    // The entire tree (including attachments) is read in one SQLite snapshot.
    fn read_trees(
        &self,
        visible_rows: &str,
        params: impl Params,
        terms: &[String],
    ) -> Result<SearchResult> {
        // Avoid a separate preview query for every note in the all-days view.
        let has_articles = if self.articles.is_some() {
            "EXISTS (SELECT 1 FROM cache.articles WHERE noteId = n.id)"
        } else {
            "0"
        };
        let sql = format!(
            "WITH roots AS (
                SELECT id, day, sortOrder FROM notes WHERE groupId = ?1 AND (?2 IS NULL OR day = ?2)
            ),
            scoped(id, rootId) AS (
                SELECT id, id FROM roots
                UNION ALL
                SELECT child.id, roots.id FROM roots JOIN notes AS child ON child.parentId = roots.id
            ),
            {visible_rows}
            SELECT visible.rootId, visible.matched, n.*, a.uuid, a.durationMs, a.waveform,
                   t.id AS tagId, t.name AS tagName, t.color AS tagColor, {has_articles} AS hasArticles
            FROM visible JOIN roots ON roots.id = visible.rootId
            JOIN notes AS n ON n.id = visible.id
            LEFT JOIN audio AS a ON a.noteId = n.id
            LEFT JOIN note_tags AS nt ON nt.noteId = n.id
            LEFT JOIN tags AS t ON t.id = nt.tagId
            ORDER BY roots.day DESC, roots.sortOrder DESC, roots.id, (n.id = roots.id) DESC, n.sortOrder DESC, n.id, t.normalizedName"
        );
        let mut stmt = self.connection.prepare(&sql)?;
        let mut rows = stmt.query(params)?;
        let mut matched_ids = vec![];
        let mut highlights = HashMap::new();
        let mut words = if terms.is_empty() {
            None
        } else {
            Some(
                self.connection
                    .prepare("SELECT token, start, end FROM search_words WHERE input = ?1")?,
            )
        };
        let mut trees: Vec<NoteTree> = Vec::new();
        // Rows for one note are adjacent, one per tag (or one NULL row).
        let mut current: Option<&mut Note> = None;
        while let Some(row) = rows.next()? {
            let id: i64 = row.get("id")?;
            if current.as_ref().is_none_or(|n| n.id != id) {
                let mut note = read_note(row)?;
                if row.get("hasArticles")? {
                    note.articles = self.article_previews(id)?;
                }
                if row.get("matched")? {
                    matched_ids.push(id);
                    if let Some(words) = &mut words {
                        highlights.insert(id, note_highlights(words, terms, &note)?);
                    }
                }
                current = Some(if row.get::<_, i64>("rootId")? == id {
                    trees.push(NoteTree {
                        note,
                        children: vec![],
                    });
                    &mut trees.last_mut().unwrap().note
                } else {
                    let tree = trees.last_mut().expect("query orders root before children");
                    tree.children.push(note);
                    tree.children.last_mut().unwrap()
                });
            }
            if let Some(id) = row.get("tagId")? {
                current.as_mut().unwrap().tags.push(Tag {
                    id,
                    name: row.get("tagName")?,
                    color: row.get("tagColor")?,
                });
            }
        }
        Ok(SearchResult {
            trees,
            matched_ids,
            highlights,
        })
    }
}

pub(super) fn read_note(row: &Row<'_>) -> rusqlite::Result<Note> {
    let audio = match row.get::<_, Option<String>>("uuid")? {
        Some(uuid) => Some(VoiceAttachment {
            uuid,
            duration_ms: row.get("durationMs")?,
            waveform: row.get("waveform")?,
        }),
        None => None,
    };
    Ok(Note {
        id: row.get("id")?,
        text: row.get("text")?,
        created_at: row.get("createdAt")?,
        created_zone_id: row.get("createdZoneId")?,
        updated_at: row.get("updatedAt")?,
        updated_zone_id: row.get("updatedZoneId")?,
        group_id: row.get("groupId")?,
        parent_id: row.get("parentId")?,
        day: row.get("day")?,
        sort_order: row.get("sortOrder")?,
        audio,
        tags: vec![],
        articles: vec![],
    })
}
