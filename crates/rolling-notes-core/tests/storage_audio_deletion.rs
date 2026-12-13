use std::fs;
use std::io::Cursor;
use std::path::{Path, PathBuf};

use rolling_notes_core::storage::{BackupValidator, NotesStore, Result, Timestamp};
use rusqlite::{Connection, params};
use tempfile::tempdir;

const ROOT: &str = "dd1daebe-e4ec-4857-bbfd-3cc72c60f5e1";
const CHILD: &str = "f4584fcf-b74d-46c6-8c28-03422f5bb435";
const DAY: &str = "2026-12-05";
const CREATED: Timestamp = Timestamp {
    date_time: "2026-12-05T00:00:00Z",
    zone_id: "UTC",
};
const UPDATED: Timestamp = Timestamp {
    date_time: "2026-12-05T01:00:00Z",
    zone_id: "UTC",
};
const PLACEHOLDER: &str = "[аудио удалено]";

fn open(dir: &Path) -> NotesStore {
    NotesStore::open_with_audio(dir.join("notes.db"), dir.join("audio")).unwrap()
}

fn attach(dir: &Path, id: i64, uuid: &str, text: &str) -> PathBuf {
    let path = dir.join("audio").join(format!("{uuid}.m4a"));
    fs::write(&path, uuid.as_bytes()).unwrap();
    let db = Connection::open(dir.join("notes.db")).unwrap();
    db.execute(
        "INSERT INTO audio(uuid,noteId,durationMs,waveform) VALUES (?1,?2,1000,?3)",
        params![uuid, id, [192_u8; 64].as_slice()],
    )
    .unwrap();
    db.execute(
        "UPDATE notes SET text = ?1 WHERE id = ?2",
        params![text, id],
    )
    .unwrap();
    path
}

#[test]
fn undo_preserves_the_original_tree_audio_bytes_and_edits_made_after_deletion() {
    let dir = tempdir().unwrap();
    let mut store = open(dir.path());
    let parent = store.add_note(1, DAY, "root", CREATED).unwrap();
    let child = store.add_child_note(parent, "child", CREATED).unwrap();
    let root_file = attach(dir.path(), parent, ROOT, "");
    let child_file = attach(dir.path(), child, CHILD, "caption");
    let original = store.notes(1, None).unwrap();

    for (note, uuid, file) in [(parent, ROOT, &root_file), (child, CHILD, &child_file)] {
        let mut token = store
            .delete_audio(note, uuid, PLACEHOLDER, UPDATED)
            .unwrap()
            .unwrap();
        let tree = &store.notes(1, None).unwrap()[0];
        if note == parent {
            assert_eq!(tree.note.text, PLACEHOLDER);
            assert!(tree.children[0].audio.is_some());
        } else {
            assert_eq!(tree.children[0].text, "caption");
        }
        assert!(!file.exists());
        store.collect_orphan_audio().unwrap();
        store.undo_audio_deletion(&mut token).unwrap();
        assert_eq!(fs::read(file).unwrap(), uuid.as_bytes());
        assert_eq!(store.notes(1, None).unwrap(), original);
        assert!(store.undo_audio_deletion(&mut token).is_err());
    }

    let mut token = store
        .delete_audio(parent, ROOT, PLACEHOLDER, UPDATED)
        .unwrap()
        .unwrap();
    store.update_note(parent, "New caption", UPDATED).unwrap();
    store.undo_audio_deletion(&mut token).unwrap();
    let root = &store.notes(1, None).unwrap()[0].note;
    assert_eq!(root.text, "New caption");
    assert_eq!(root.updated_at.as_deref(), Some(UPDATED.date_time));
    assert_eq!(root.audio, original[0].note.audio);
}

#[test]
fn undo_reclaims_a_reused_leaf_slot_and_survives_failed_file_publication() {
    let dir = tempdir().unwrap();
    let mut store = open(dir.path());
    let parent = store.add_note(1, DAY, "root", CREATED).unwrap();
    let child = store.add_child_note(parent, "child", CREATED).unwrap();
    let path = attach(dir.path(), child, CHILD, "");
    let tag = store.add_tag("Voice", 123).unwrap();
    store.set_note_tags(child, &[tag], &[]).unwrap();
    let mut token = store
        .delete_audio(child, CHILD, PLACEHOLDER, UPDATED)
        .unwrap()
        .unwrap();
    assert!(store.notes(1, None).unwrap()[0].children.is_empty());
    let sibling = store.add_child_note(parent, "New child", CREATED).unwrap();
    let after_insert = store.notes(1, None).unwrap();
    let other_dir = tempdir().unwrap();
    let mut other_store = open(other_dir.path());
    assert!(other_store.undo_audio_deletion(&mut token).is_err());
    assert!(other_store.notes(1, None).unwrap().is_empty());
    fs::create_dir(&path).unwrap();
    assert!(store.undo_audio_deletion(&mut token).is_err());
    assert_eq!(store.notes(1, None).unwrap(), after_insert);
    fs::remove_dir(&path).unwrap();
    store.undo_audio_deletion(&mut token).unwrap();
    let children = &store.notes(1, None).unwrap()[0].children;
    assert_eq!(children[1].tags[0].id, tag);
    assert_eq!(
        children
            .iter()
            .map(|n| (n.id, n.sort_order))
            .collect::<Vec<_>>(),
        [(sibling, 2), (child, 1)]
    );
    assert_eq!(fs::read(path).unwrap(), CHILD.as_bytes());
}

#[test]
fn stale_deletes_leave_audio_intact_and_missing_files_are_detached() {
    let dir = tempdir().unwrap();
    let mut store = open(dir.path());
    let id = store.add_note(1, DAY, "root", CREATED).unwrap();
    let path = attach(dir.path(), id, ROOT, "");
    assert!(
        store
            .delete_audio(id, CHILD, PLACEHOLDER, UPDATED)
            .unwrap()
            .is_none()
    );
    assert!(path.exists());
    fs::remove_file(path).unwrap();
    assert!(
        store
            .delete_audio(id, ROOT, PLACEHOLDER, UPDATED)
            .unwrap()
            .is_none()
    );
    assert!(store.notes(1, None).unwrap().is_empty());
}

#[test]
fn failed_leaf_deletion_preserves_the_original_file_and_attachment() {
    let dir = tempdir().unwrap();
    let mut store = open(dir.path());
    let id = store.add_note(1, DAY, "root", CREATED).unwrap();
    let path = attach(dir.path(), id, ROOT, "");
    let before = store.notes(1, None).unwrap();
    // The active draft holds a foreign key to the otherwise deletable parent.
    let db = Connection::open(dir.path().join("notes.db")).unwrap();
    db.execute(
        "INSERT INTO voice_drafts(uuid,groupId,day,parentId,createdAt,createdZoneId,intent)
         VALUES (?1,1,?2,?3,?4,?5,'Record')",
        params![CHILD, DAY, id, CREATED.date_time, CREATED.zone_id],
    )
    .unwrap();
    assert!(store.delete_audio(id, ROOT, PLACEHOLDER, UPDATED).is_err());
    assert_eq!(store.notes(1, None).unwrap(), before);
    assert_eq!(fs::read(path).unwrap(), ROOT.as_bytes());
}

struct NoAttachments;
impl BackupValidator for NoAttachments {
    fn validate_zone(&self, _: &str) -> Result<()> {
        Ok(())
    }
}

#[test]
fn successful_restore_invalidates_undo_even_when_database_ids_are_reused() {
    let dir = tempdir().unwrap();
    let mut store = open(dir.path());
    let id = store.add_note(1, DAY, "root", CREATED).unwrap();
    let path = attach(dir.path(), id, ROOT, "caption");
    let mut token = store
        .delete_audio(id, ROOT, PLACEHOLDER, UPDATED)
        .unwrap()
        .unwrap();
    let manifest = br#"{"version":1,"groups":[{"id":1,"iconKey":"user","sortOrder":1}],"notes":[{"id":1,"text":"Imported","createdAt":"2026-12-05T01:00Z","createdZoneId":"UTC","groupId":1,"day":"2026-12-05","sortOrder":1}]}"#;
    store
        .import_backup(Cursor::new(manifest), &NoAttachments)
        .unwrap();
    assert!(store.undo_audio_deletion(&mut token).is_err());
    let imported = &store.notes(1, None).unwrap()[0].note;
    assert_eq!(imported.text, "Imported");
    assert!(imported.audio.is_none());
    assert!(!path.exists());
}
