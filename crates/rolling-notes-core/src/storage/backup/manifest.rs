use std::collections::{HashMap, HashSet, VecDeque};
use std::path::Path;

use rusqlite::{Connection, params};
use serde::{Deserialize, Serialize};

use super::{BackupValidator, articles::Article};
use crate::storage::{Error, Result, Tag, Timestamp, tags::insert_tag, validate_day};

#[derive(Deserialize, Serialize)]
#[serde(deny_unknown_fields)]
pub(super) struct Manifest {
    version: i32,
    groups: Vec<Group>,
    notes: Vec<Note>,
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub audio: Vec<Audio>,
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub articles: Vec<Article>,
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    tags: Vec<Tag>,
    #[serde(default, rename = "noteTags", skip_serializing_if = "Vec::is_empty")]
    note_tags: Vec<NoteTag>,
}

#[derive(Deserialize, Serialize)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
struct NoteTag {
    note_id: i64,
    tag_id: i64,
}

#[derive(Deserialize, Serialize)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
struct Group {
    id: i64,
    #[serde(skip_serializing_if = "Option::is_none")]
    name: Option<String>,
    icon_key: String,
    sort_order: i64,
}

#[derive(Deserialize, Serialize)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
struct Note {
    id: i64,
    text: String,
    created_at: String,
    created_zone_id: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    updated_at: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    updated_zone_id: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    group_id: Option<i64>,
    #[serde(skip_serializing_if = "Option::is_none")]
    parent_id: Option<i64>,
    #[serde(skip_serializing_if = "Option::is_none")]
    day: Option<String>,
    sort_order: i64,
}

#[derive(Deserialize, Serialize)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
pub(super) struct Audio {
    pub uuid: String,
    note_id: i64,
    pub duration_ms: i64,
    #[serde(skip_serializing_if = "Option::is_none")]
    waveform: Option<Vec<u8>>,
}

impl Manifest {
    pub fn snapshot(db: &Connection, articles_dir: Option<&Path>) -> Result<Self> {
        let groups = db
            .prepare("SELECT id, name, iconKey, sortOrder FROM note_groups ORDER BY sortOrder, id")?
            .query_map([], |r| {
                Ok(Group {
                    id: r.get(0)?,
                    name: r.get(1)?,
                    icon_key: r.get(2)?,
                    sort_order: r.get(3)?,
                })
            })?
            .collect::<rusqlite::Result<_>>()?;
        let notes = db
            .prepare(
                "SELECT id, text, createdAt, createdZoneId, updatedAt, updatedZoneId,
                    groupId, parentId, day, sortOrder FROM notes ORDER BY id",
            )?
            .query_map([], |row| {
                Ok(Note {
                    id: row.get(0)?,
                    text: row.get(1)?,
                    created_at: row.get(2)?,
                    created_zone_id: row.get(3)?,
                    updated_at: row.get(4)?,
                    updated_zone_id: row.get(5)?,
                    group_id: row.get(6)?,
                    parent_id: row.get(7)?,
                    day: row.get(8)?,
                    sort_order: row.get(9)?,
                })
            })?
            .collect::<rusqlite::Result<_>>()?;
        let audio = db
            .prepare("SELECT uuid, noteId, durationMs, waveform FROM audio ORDER BY noteId")?
            .query_map([], |r| {
                Ok(Audio {
                    uuid: r.get(0)?,
                    note_id: r.get(1)?,
                    duration_ms: r.get(2)?,
                    waveform: r.get(3)?,
                })
            })?
            .collect::<rusqlite::Result<_>>()?;
        let tags: Vec<Tag> = db
            .prepare("SELECT id,name,color FROM tags ORDER BY id")?
            .query_map([], |r| {
                Ok(Tag {
                    id: r.get(0)?,
                    name: r.get(1)?,
                    color: r.get(2)?,
                })
            })?
            .collect::<rusqlite::Result<_>>()?;
        let note_tags = db
            .prepare("SELECT noteId,tagId FROM note_tags ORDER BY noteId,tagId")?
            .query_map([], |r| {
                Ok(NoteTag {
                    note_id: r.get(0)?,
                    tag_id: r.get(1)?,
                })
            })?
            .collect::<rusqlite::Result<_>>()?;
        let articles = match articles_dir {
            Some(dir) => Article::snapshot(db, dir)?,
            None => Vec::new(),
        };
        Ok(Self {
            version: if articles.iter().any(|a| !a.image_metadata.is_empty()) {
                4
            } else if !articles.is_empty() {
                3
            } else if tags.is_empty() {
                1
            } else {
                2
            },
            tags,
            note_tags,
            groups,
            notes,
            audio,
            articles,
        })
    }

    pub fn replace(&self, db: &Connection, validator: &impl BackupValidator) -> Result<()> {
        match self.version {
            1 if self.tags.is_empty() && self.note_tags.is_empty() && self.articles.is_empty() => {}
            2 if self.articles.is_empty() => {}
            3 if self.articles.iter().all(|a| a.image_metadata.is_empty()) => {}
            4 => {}
            _ => return Err(Error::InvalidInput("unsupported backup version")),
        }
        if self.groups.is_empty() || self.groups.iter().any(|g| g.id <= 0) {
            return Err(Error::InvalidInput("expected groups with positive IDs"));
        }
        // SQLite checks unique IDs, foreign keys, sibling positions and attachment ownership.
        db.execute_batch("DELETE FROM notes; DELETE FROM tags; DELETE FROM note_groups;")?;
        let mut group =
            db.prepare("INSERT INTO note_groups(id,name,iconKey,sortOrder) VALUES (?1,?2,?3,?4)")?;
        for g in &self.groups {
            group.execute(params![g.id, g.name, g.icon_key, g.sort_order])?;
        }

        let mut by_parent = HashMap::<_, Vec<_>>::new();
        let mut checked_zones = HashSet::new();
        for n in &self.notes {
            if n.id <= 0
                || !matches!(
                    (n.parent_id, n.group_id, &n.day),
                    (None, Some(_), Some(_)) | (Some(_), None, None)
                )
            {
                return Err(Error::InvalidInput("invalid root or child note in backup"));
            }
            if let Some(day) = &n.day {
                validate_day(day)?;
            }
            for zone in std::iter::once(&n.created_zone_id).chain(n.updated_zone_id.iter()) {
                if checked_zones.insert(zone.as_str()) {
                    validator.validate_zone(zone)?;
                }
            }
            Timestamp {
                date_time: &n.created_at,
                zone_id: &n.created_zone_id,
            }
            .validate()?;
            if let Some(updated) = &n.updated_at {
                Timestamp {
                    date_time: updated,
                    zone_id: n.updated_zone_id.as_deref().unwrap_or("UTC"),
                }
                .validate()?;
            }
            by_parent.entry(n.parent_id).or_default().push(n);
        }
        let mut queue = VecDeque::from(by_parent.remove(&None).unwrap_or_default());
        let mut note = db.prepare("INSERT INTO notes(id,text,createdAt,createdZoneId,updatedAt,updatedZoneId,groupId,parentId,day,sortOrder)
            VALUES (?1,?2,?3,?4,?5,?6,?7,?8,?9,?10)")?;
        while let Some(n) = queue.pop_front() {
            note.execute(params![
                n.id,
                n.text,
                n.created_at,
                n.created_zone_id,
                n.updated_at,
                n.updated_zone_id,
                n.group_id,
                n.parent_id,
                n.day,
                n.sort_order
            ])?;
            if let Some(children) = by_parent.remove(&Some(n.id)) {
                queue.extend(children);
            }
        }
        if !by_parent.is_empty() {
            return Err(Error::InvalidInput("missing or cyclic parent references"));
        }
        for tag in &self.tags {
            insert_tag(db, Some(tag.id), &tag.name, tag.color)?;
        }
        let mut link = db.prepare("INSERT INTO note_tags(noteId,tagId) VALUES (?1,?2)")?;
        for entry in &self.note_tags {
            link.execute([entry.note_id, entry.tag_id])?;
        }
        let mut audio =
            db.prepare("INSERT INTO audio(uuid,noteId,durationMs,waveform) VALUES (?1,?2,?3,?4)")?;
        for a in &self.audio {
            if a.waveform
                .as_ref()
                .is_some_and(|samples| samples.len() != 64)
            {
                return Err(Error::InvalidInput("expected 64 waveform samples"));
            }
            audio.execute(params![a.uuid, a.note_id, a.duration_ms, a.waveform])?;
        }
        for article in &self.articles {
            article.insert(db)?;
        }
        Ok(())
    }
}
