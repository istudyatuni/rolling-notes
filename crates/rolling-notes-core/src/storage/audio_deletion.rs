use std::fs::File;
use std::io::{self, Seek};
use std::path::Path;
use std::sync::Arc;

use rusqlite::{Connection, OptionalExtension, TransactionBehavior, params};

use super::notes::Siblings;
use super::read::read_note;
use super::{
    Error, Note, NotesStore, Result, Timestamp, VoiceAttachment, audio_path, sync_media_dir,
    trim_text,
};

/// Dropping the token dismisses undo and releases the retained recording.
#[derive(Debug)]
pub struct AudioDeletion {
    epoch: Arc<()>,
    note: Note,
    audio: VoiceAttachment,
    tag_ids: Vec<i64>,
    remaining: Option<RemainingCaption>,
    recording: Option<File>,
}

#[derive(Debug)]
struct RemainingCaption {
    text: String,
    updated_at: String,
    updated_zone_id: String,
}

fn retain_recording(dir: &Path, file: &Path) -> Result<Option<File>> {
    match file.symlink_metadata() {
        Ok(metadata) if metadata.is_file() => (),
        Ok(_) => return Err(Error::InvalidInput("expected a recording file")),
        Err(e) if e.kind() == io::ErrorKind::NotFound => return Ok(None),
        Err(e) => return Err(e.into()),
    }
    let mut source = File::open(file)?;
    // The OS owns this private temporary file until the last handle closes,
    // including on process exit. GC can now unlink the published name on all platforms.
    let mut retained = tempfile::tempfile_in(dir)?;
    io::copy(&mut source, &mut retained)?;
    Ok(Some(retained))
}

impl NotesStore {
    /// Removes the named attachment if the note still owns it. A missing file
    /// allows removal of its metadata, but produces no undo token.
    pub fn delete_audio(
        &mut self,
        note_id: i64,
        uuid: &str,
        placeholder: &str,
        updated: Timestamp<'_>,
    ) -> Result<Option<AudioDeletion>> {
        updated.validate()?;
        let dir = self.audio_dir()?.to_owned();
        let path = audio_path(&dir, uuid, "m4a")?;
        let tx = self
            .connection
            .transaction_with_behavior(TransactionBehavior::Immediate)?;
        let Some(mut note) = tx
            .query_row(
                "SELECT n.*, a.uuid, a.durationMs, a.waveform FROM notes n
             JOIN audio a ON a.noteId = n.id WHERE n.id = ?1 AND a.uuid = ?2",
                params![note_id, uuid],
                read_note,
            )
            .optional()?
        else {
            return Ok(None);
        };
        let audio = note.audio.take().expect("inner join returns an attachment");
        let recording = retain_recording(&dir, &path)?;
        tx.execute("DELETE FROM audio WHERE noteId = ?1", [note_id])?;
        let has_children: bool = tx.query_row(
            "SELECT EXISTS(SELECT 1 FROM notes WHERE parentId = ?1)",
            [note_id],
            |r| r.get(0),
        )?;
        let blank = trim_text(&note.text).is_empty();
        let mut tag_ids = Vec::new();
        let remaining = if blank && !has_children {
            tag_ids = tx
                .prepare("SELECT tagId FROM note_tags WHERE noteId = ?1")?
                .query_map([note_id], |row| row.get(0))?
                .collect::<rusqlite::Result<_>>()?;
            tx.execute("DELETE FROM notes WHERE id = ?1", [note_id])?;
            None
        } else {
            let text = if blank { placeholder } else { &note.text };
            tx.execute(
                "UPDATE notes SET text = ?1, updatedAt = ?2, updatedZoneId = ?3 WHERE id = ?4",
                params![text, updated.date_time, updated.zone_id, note_id],
            )?;
            Some(RemainingCaption {
                text: text.into(),
                updated_at: updated.date_time.into(),
                updated_zone_id: updated.zone_id.into(),
            })
        };
        tx.commit()?;
        self.cleanup_after_commit();
        Ok(recording.map(|file| AudioDeletion {
            epoch: self.epoch.clone(),
            note,
            audio,
            tag_ids,
            remaining,
            recording: Some(file),
        }))
    }

    /// A successful undo consumes the recording; a failed write can be retried.
    pub fn undo_audio_deletion(&mut self, deletion: &mut AudioDeletion) -> Result<()> {
        if !Arc::ptr_eq(&self.epoch, &deletion.epoch) {
            return Err(Error::Conflict(
                "audio deletion belongs to another database snapshot",
            ));
        }
        let source = deletion
            .recording
            .as_mut()
            .ok_or(Error::Conflict("audio deletion has already been undone"))?;
        let dir = self.audio_dir()?.to_owned();
        let path = audio_path(&dir, &deletion.audio.uuid, "m4a")?;
        let tx = self
            .connection
            .transaction_with_behavior(TransactionBehavior::Immediate)?;
        let draft_exists: bool = tx.query_row(
            "SELECT EXISTS(SELECT 1 FROM voice_drafts WHERE uuid = ?1)",
            [&deletion.audio.uuid],
            |r| r.get(0),
        )?;
        if draft_exists {
            return Err(Error::Conflict("recording UUID belongs to a voice draft"));
        }
        let note = &deletion.note;
        if let Some(after) = &deletion.remaining {
            // Only undo the caption/timestamp change made at deletion. A newer
            // edit survives, including when a parent or its child has moved.
            tx.execute(
                "UPDATE notes SET text = ?1, updatedAt = ?2, updatedZoneId = ?3
                 WHERE id = ?4 AND text = ?5 AND updatedAt = ?6 AND updatedZoneId = ?7",
                params![
                    note.text,
                    note.updated_at,
                    note.updated_zone_id,
                    note.id,
                    after.text,
                    after.updated_at,
                    after.updated_zone_id
                ],
            )?;
        } else {
            restore_leaf(&tx, note)?;
            for id in &deletion.tag_ids {
                tx.execute(
                    "INSERT INTO note_tags(noteId,tagId) SELECT ?1,id FROM tags WHERE id = ?2",
                    params![note.id, id],
                )?;
            }
        }
        let audio = &deletion.audio;
        tx.execute(
            "INSERT INTO audio(uuid,noteId,durationMs,waveform) VALUES (?1,?2,?3,?4)",
            params![
                audio.uuid,
                note.id,
                audio.duration_ms,
                audio.waveform.as_ref().map(|w| w.as_slice())
            ],
        )?;
        source.rewind()?;
        // A crash before publication leaves a UUID.part file that normal GC recognizes.
        let temporary_id = uuid::Uuid::new_v4().to_string();
        let mut staged = tempfile::Builder::new()
            .prefix(&temporary_id)
            .rand_bytes(0)
            .suffix(".part")
            .tempfile_in(&dir)?;
        io::copy(source, staged.as_file_mut())?;
        staged.as_file().sync_all()?;
        staged.persist(&path).map_err(|e| e.error)?;
        if let Err(e) = sync_media_dir(&dir).and_then(|_| Ok(tx.commit()?)) {
            let _ = self.collect_orphan_audio();
            return Err(e);
        }
        deletion.recording.take();
        Ok(())
    }
}

fn restore_leaf(db: &Connection, note: &Note) -> Result<()> {
    let siblings = match (note.parent_id, note.group_id, note.day.as_deref()) {
        (Some(parent), None, None) => {
            let parent_is_root: bool = db.query_row(
                "SELECT EXISTS(SELECT 1 FROM notes WHERE id = ?1 AND groupId IS NOT NULL)",
                [parent],
                |r| r.get(0),
            )?;
            if !parent_is_root {
                return Err(Error::Conflict("original parent is no longer a root note"));
            }
            Siblings::Children(parent)
        }
        (None, Some(group), Some(day)) => Siblings::Roots(group, day),
        _ => return Err(Error::Conflict("original note has no valid location")),
    };
    siblings.free_position(db, note.sort_order)?;
    db.execute(
        "INSERT INTO notes(id,text,createdAt,createdZoneId,updatedAt,updatedZoneId,groupId,parentId,day,sortOrder)
         VALUES (?1,?2,?3,?4,?5,?6,?7,?8,?9,?10)",
        params![note.id, note.text, note.created_at, note.created_zone_id, note.updated_at,
            note.updated_zone_id, note.group_id, note.parent_id, note.day, note.sort_order],
    )?;
    Ok(())
}
