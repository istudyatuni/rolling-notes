use std::collections::HashSet;
use std::fs;
use std::path::{Path, PathBuf};

use rusqlite::{Connection, OptionalExtension, Row, TransactionBehavior, params};

use super::notes::Siblings;
use super::{Error, NotesStore, Result, Timestamp, audio_path, sync_audio_dir, validate_day};
use crate::audio::{adts_duration_ms, mux_adts_to_m4a};

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum DraftIntent {
    Record,
    Save,
    Discard,
}

impl DraftIntent {
    fn as_str(self) -> &'static str {
        match self {
            Self::Record => "Record",
            Self::Save => "Save",
            Self::Discard => "Discard",
        }
    }
}

#[derive(Clone, Debug, Eq, PartialEq)]
pub struct VoiceDraft {
    pub uuid: String,
    pub group_id: i64,
    pub day: String,
    pub parent_id: Option<i64>,
    pub created_at: String,
    pub created_zone_id: String,
    pub intent: DraftIntent,
}

/// A pending draft that needs a decision from the user or a retry.
#[derive(Clone, Debug, Eq, PartialEq)]
pub struct InterruptedRecording {
    pub draft: VoiceDraft,
    pub duration_ms: i64,
    pub reason: Option<String>,
}

fn read_draft(row: &Row<'_>) -> rusqlite::Result<VoiceDraft> {
    let intent = match row.get::<_, String>("intent")?.as_str() {
        "Record" => DraftIntent::Record,
        "Save" => DraftIntent::Save,
        "Discard" => DraftIntent::Discard,
        _ => {
            return Err(rusqlite::Error::FromSqlConversionFailure(
                row.as_ref().column_index("intent")?,
                rusqlite::types::Type::Text,
                "unknown voice draft intent".into(),
            ));
        }
    };
    Ok(VoiceDraft {
        uuid: row.get("uuid")?,
        group_id: row.get("groupId")?,
        day: row.get("day")?,
        parent_id: row.get("parentId")?,
        created_at: row.get("createdAt")?,
        created_zone_id: row.get("createdZoneId")?,
        intent,
    })
}

#[derive(Clone, Debug, Eq, PartialEq)]
pub struct VoicePaths {
    /// Original capture, retained until the note and its attachment commit.
    pub raw: PathBuf,
    /// Complete M4A staged for validation and publication.
    pub prepared: PathBuf,
    /// Playback file, also the source of media metadata when retrying after publication.
    pub published: PathBuf,
}

impl NotesStore {
    pub fn voice_paths(&self, uuid: &str) -> Result<VoicePaths> {
        let dir = self.audio_dir()?;
        Ok(VoicePaths {
            raw: audio_path(dir, uuid, "adts")?,
            prepared: audio_path(dir, uuid, "part")?,
            published: audio_path(dir, uuid, "m4a")?,
        })
    }

    /// Commits ownership before the platform opens the raw file for recording.
    pub fn begin_voice_draft(
        &mut self,
        uuid: &str,
        group_id: i64,
        day: &str,
        parent_id: Option<i64>,
        created: Timestamp<'_>,
    ) -> Result<VoicePaths> {
        let paths = self.voice_paths(uuid)?;
        validate_day(day)?;
        created.validate()?;
        let tx = self
            .connection
            .transaction_with_behavior(TransactionBehavior::Immediate)?;
        let occupied: bool = tx.query_row(
            "SELECT EXISTS(SELECT 1 FROM voice_drafts)
                 OR EXISTS(SELECT 1 FROM audio WHERE uuid = ?1)",
            [uuid],
            |r| r.get(0),
        )?;
        if occupied {
            return Err(Error::Conflict("voice draft or attachment already exists"));
        }
        for path in [&paths.raw, &paths.prepared, &paths.published] {
            match fs::symlink_metadata(path) {
                Ok(_) => return Err(Error::Conflict("recording UUID already owns files")),
                Err(e) if e.kind() == std::io::ErrorKind::NotFound => (),
                Err(e) => return Err(e.into()),
            }
        }
        if let Some(parent) = parent_id {
            let belongs: bool = tx.query_row(
                "SELECT EXISTS(SELECT 1 FROM notes
                 WHERE id = ?1 AND groupId = ?2 AND parentId IS NULL)",
                params![parent, group_id],
                |r| r.get(0),
            )?;
            if !belongs {
                return Err(Error::InvalidInput(
                    "voice draft requires a root in the selected group",
                ));
            }
        }
        tx.execute(
            "INSERT INTO voice_drafts(uuid,groupId,day,parentId,createdAt,createdZoneId,intent)
            VALUES (?1,?2,?3,?4,?5,?6,'Record')",
            params![
                uuid,
                group_id,
                day,
                parent_id,
                created.date_time,
                created.zone_id
            ],
        )?;
        tx.commit()?;
        Ok(paths)
    }

    pub fn voice_drafts(&self) -> Result<Vec<VoiceDraft>> {
        Ok(self
            .connection
            .prepare("SELECT * FROM voice_drafts ORDER BY createdAt, uuid")?
            .query_map([], read_draft)?
            .collect::<rusqlite::Result<_>>()?)
    }

    /// Run after reopening the store or stopping the microphone. Finish persisted
    /// actions in order, stopping at the first draft that still needs attention.
    /// A caller in the same process can supply the waveform of the recording it just stopped.
    pub fn recover_voice_drafts(
        &mut self,
        waveform: Option<(&str, [u8; 64])>,
    ) -> Result<Option<InterruptedRecording>> {
        self.collect_orphan_audio()?;
        for draft in self.voice_drafts()? {
            let paths = self.voice_paths(&draft.uuid)?;
            let reason = match draft.intent {
                DraftIntent::Record => None,
                DraftIntent::Save => {
                    let levels = waveform
                        .filter(|(uuid, _)| *uuid == draft.uuid)
                        .map(|(_, w)| w);
                    match self.resume_voice_save(&draft.uuid, &paths, levels) {
                        Ok(()) => continue,
                        Err(error) => Some(error.to_string()),
                    }
                }
                DraftIntent::Discard => match self.discard_voice_draft(&draft.uuid) {
                    Ok(()) => continue,
                    Err(error) => Some(error.to_string()),
                },
            };
            let duration_ms = adts_duration_ms(&paths.raw)?;
            return Ok(Some(InterruptedRecording {
                draft,
                duration_ms,
                reason,
            }));
        }
        Ok(None)
    }

    fn resume_voice_save(
        &mut self,
        uuid: &str,
        paths: &VoicePaths,
        waveform: Option<[u8; 64]>,
    ) -> Result<()> {
        let duration = if paths.published.try_exists()? {
            None
        } else {
            Some(mux_adts_to_m4a(&paths.raw, &paths.prepared)?)
        };
        self.save_voice_draft(uuid, duration, waveform)?;
        Ok(())
    }

    /// Persist the requested action before stopping the microphone or touching its files.
    pub fn set_voice_intent(&mut self, uuid: &str, intent: DraftIntent) -> Result<()> {
        self.voice_paths(uuid)?;
        let changed = self.connection.execute(
            "UPDATE voice_drafts SET intent = ?2 WHERE uuid = ?1
                AND (intent = ?2 OR (intent != 'Discard' AND ?2 != 'Record'))",
            params![uuid, intent.as_str()],
        )?;
        if changed != 1 {
            return Err(Error::Conflict("draft is missing or its decision is final"));
        }
        Ok(())
    }

    /// Validates and publishes a closed M4A. When supplied, the duration from
    /// the raw capture must match the measured duration of the M4A.
    /// A retry after commit returns the existing note ID while the attachment exists.
    pub fn save_voice_draft(
        &mut self,
        uuid: &str,
        expected_duration_ms: Option<i64>,
        waveform: Option<[u8; 64]>,
    ) -> Result<Option<i64>> {
        let paths = self.voice_paths(uuid)?;
        let tx = self
            .connection
            .transaction_with_behavior(TransactionBehavior::Immediate)?;
        let draft = tx
            .query_row(
                "SELECT * FROM voice_drafts WHERE uuid = ?1",
                [uuid],
                read_draft,
            )
            .optional()?;
        let existing: Option<i64> = tx
            .query_row("SELECT noteId FROM audio WHERE uuid = ?1", [uuid], |r| {
                r.get(0)
            })
            .optional()?;
        let Some(draft) = draft else {
            tx.commit()?;
            self.cleanup_after_commit();
            return Ok(existing);
        };
        if draft.intent != DraftIntent::Save || existing.is_some() {
            return Err(Error::Conflict("draft is not pending publication"));
        }
        let siblings = match draft.parent_id {
            None => Siblings::Roots(draft.group_id, &draft.day),
            Some(parent) => {
                let root: bool = tx.query_row(
                    "SELECT EXISTS(SELECT 1 FROM notes
                     WHERE id = ?1 AND groupId IS NOT NULL AND parentId IS NULL)",
                    [parent],
                    |r| r.get(0),
                )?;
                if !root {
                    return Err(Error::Conflict("draft parent is no longer a root"));
                }
                Siblings::Children(parent)
            }
        };
        let order = siblings.next_order(&tx)?;
        let root = draft.parent_id.is_none();
        let duration_ms = publish_prepared(&paths, expected_duration_ms)?;
        tx.execute(
            "INSERT INTO notes(text, createdAt, createdZoneId, groupId, day, parentId, sortOrder)
                VALUES ('', ?1, ?2, ?3, ?4, ?5, ?6)",
            params![
                draft.created_at,
                draft.created_zone_id,
                root.then_some(draft.group_id),
                root.then_some(draft.day),
                draft.parent_id,
                order
            ],
        )?;
        let id = tx.last_insert_rowid();
        tx.execute(
            "INSERT INTO audio(uuid,noteId,durationMs,waveform) VALUES (?1,?2,?3,?4)",
            params![
                uuid,
                id,
                duration_ms,
                waveform.as_ref().map(<[u8; 64]>::as_slice)
            ],
        )?;
        tx.execute("DELETE FROM voice_drafts WHERE uuid=?1", [uuid])?;
        tx.commit()?;
        self.cleanup_after_commit();
        Ok(Some(id))
    }

    /// Once the row is gone, startup cleanup can finish any interrupted unlinks.
    pub fn discard_voice_draft(&mut self, uuid: &str) -> Result<()> {
        self.voice_paths(uuid)?;
        self.connection
            .execute("DELETE FROM voice_drafts WHERE uuid = ?1", [uuid])?;
        self.cleanup_after_commit();
        Ok(())
    }

    pub fn collect_orphan_audio(&mut self) -> Result<()> {
        let dir = self.audio_dir()?.to_owned();
        let tx = self
            .connection
            .transaction_with_behavior(TransactionBehavior::Immediate)?;
        collect_orphans(&tx, &dir)?;
        tx.commit()?;
        Ok(())
    }
}

fn publish_prepared(paths: &VoicePaths, expected_duration_ms: Option<i64>) -> Result<i64> {
    let published = paths.published.try_exists()?;
    let media = if published {
        &paths.published
    } else {
        &paths.prepared
    };
    let info = fs::symlink_metadata(media)?;
    if !info.is_file() || info.len() == 0 {
        return Err(Error::InvalidInput("expected a complete recording file"));
    }
    let duration = crate::audio::m4a_duration_ms(media)?;
    if expected_duration_ms.is_some_and(|expected| expected != duration) {
        return Err(Error::InvalidInput(
            "prepared recording duration differs from capture",
        ));
    }
    fs::OpenOptions::new().write(true).open(media)?.sync_all()?;
    if !published {
        fs::rename(&paths.prepared, &paths.published)?;
    }
    // Ensure the published name is durable before SQLite can commit a reference to it.
    sync_audio_dir(paths.published.parent().expect("audio file has parent"))?;
    Ok(duration)
}

// The caller holds an IMMEDIATE transaction and the snapshot reflects committed file ownership.
pub(super) fn collect_orphans(db: &Connection, dir: &Path) -> Result<()> {
    let uuids = |sql| -> Result<HashSet<String>> {
        Ok(db
            .prepare(sql)?
            .query_map([], |r| r.get(0))?
            .collect::<rusqlite::Result<_>>()?)
    };
    let drafts = uuids("SELECT uuid FROM voice_drafts")?;
    let audio = uuids("SELECT uuid FROM audio")?;
    for entry in dir.read_dir()? {
        let entry = entry?;
        let path = entry.path();
        let Some(ext @ ("adts" | "m4a" | "part" | "zip")) =
            path.extension().and_then(|e| e.to_str())
        else {
            continue;
        };
        let Some(id) = path.file_stem().and_then(|s| s.to_str()) else {
            continue;
        };
        if audio_path(dir, id, ext).is_err()
            || drafts.contains(id)
            || (ext == "m4a" && audio.contains(id))
        {
            continue;
        }
        if !entry.file_type()?.is_dir() {
            fs::remove_file(path)?;
        }
    }
    Ok(())
}
