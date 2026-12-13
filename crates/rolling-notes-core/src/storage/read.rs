use std::fmt::Write;
use std::sync::LazyLock;

use regex::Regex;
use rusqlite::{Params, Row, params};

use super::{NotesStore, Result, Tag};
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
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct NoteTree {
    pub note: Note,
    pub children: Vec<Note>,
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
        self.read_trees(
            "visible(id, rootId) AS (
                SELECT id, id FROM roots
                UNION ALL
                SELECT child.id, roots.id FROM roots JOIN notes AS child ON child.parentId = roots.id
            )",
            params![group_id, day],
        )
    }

    /// A matching child includes its root as context. Only matched children are returned.
    pub fn search_notes(
        &self,
        group_id: i64,
        day: Option<&str>,
        query: &str,
    ) -> Result<Vec<NoteTree>> {
        // Same word and prefix rules as the Android repository. Quoting each token also
        // treats FTS operators in user input as search terms.
        static WORD: LazyLock<Regex> =
            LazyLock::new(|| Regex::new(r"[\p{L}\p{N}\p{Co}][\p{L}\p{N}\p{M}\p{Co}]*").unwrap());
        let mut expression = String::new();
        for token in WORD.find_iter(query) {
            if !expression.is_empty() {
                expression.push(' ');
            }
            write!(expression, "\"{}*\"", token.as_str()).unwrap();
        }
        if expression.is_empty() {
            return Ok(vec![]);
        }
        self.read_trees(
            "hits(id, rootId) AS (
                SELECT n.id, roots.id FROM notes_fts JOIN notes AS n ON n.id = notes_fts.rowid
                JOIN roots ON roots.id = COALESCE(n.parentId, n.id)
                WHERE notes_fts MATCH ?3
            ),
            visible(id, rootId) AS (
                SELECT id, rootId FROM hits UNION SELECT rootId, rootId FROM hits
            )",
            params![group_id, day, expression],
        )
    }

    // The entire tree (including attachments) is read in one SQLite snapshot.
    fn read_trees(&self, visible_rows: &str, params: impl Params) -> Result<Vec<NoteTree>> {
        let sql = format!(
            "WITH roots AS (
                SELECT id, day, sortOrder FROM notes WHERE groupId = ?1 AND (?2 IS NULL OR day = ?2)
            ),
            {visible_rows}
            SELECT visible.rootId, n.*, a.uuid, a.durationMs, a.waveform,
                   t.id AS tagId, t.name AS tagName, t.color AS tagColor
            FROM visible JOIN roots ON roots.id = visible.rootId
            JOIN notes AS n ON n.id = visible.id
            LEFT JOIN audio AS a ON a.noteId = n.id
            LEFT JOIN note_tags AS nt ON nt.noteId = n.id
            LEFT JOIN tags AS t ON t.id = nt.tagId
            ORDER BY roots.day DESC, roots.sortOrder DESC, roots.id, (n.id = roots.id) DESC, n.sortOrder DESC, n.id, t.normalizedName"
        );
        let mut stmt = self.connection.prepare(&sql)?;
        let mut rows = stmt.query(params)?;
        let mut trees: Vec<NoteTree> = Vec::new();
        // Rows for one note are adjacent, one per tag (or one NULL row).
        let mut current: Option<&mut Note> = None;
        while let Some(row) = rows.next()? {
            let id: i64 = row.get("id")?;
            if current.as_ref().is_none_or(|n| n.id != id) {
                let note = read_note(row)?;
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
        Ok(trees)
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
    })
}
