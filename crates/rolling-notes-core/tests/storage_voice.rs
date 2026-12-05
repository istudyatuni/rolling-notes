use std::fs;

use rolling_notes_core::storage::{DraftIntent, NotesStore, Timestamp};
use rusqlite::Connection;
use tempfile::tempdir;

const RECORDING: &[u8] = include_bytes!("fixtures/mono-aac.m4a");
const SILENT_FRAME: &[u8] = &[0xff, 0xf1, 0x50, 0x40, 1, 0x7f, 0xfc, 1, 0x18, 0x20, 7];
const ID: &str = "88b114c6-a9d5-48a5-b672-4261094706b2";
const OTHER: &str = "7b36872d-743d-40ec-9a7f-fb9b1fcb7615";
const DAY: &str = "2026-12-05";
const CREATED: Timestamp<'static> = Timestamp {
    date_time: "2026-12-06T00:01:02.345+09:00",
    zone_id: "Asia/Tokyo",
};

#[test]
fn requested_save_survives_failure_between_publication_and_commit() {
    let tmp = tempdir().unwrap();
    let db = tmp.path().join("notes.db");
    let dir = tmp.path().join("audio");
    let mut store = NotesStore::open_with_audio(&db, &dir).unwrap();
    let parent = store.add_note(1, DAY, "parent", CREATED).unwrap();
    let paths = store
        .begin_voice_draft(ID, 1, DAY, Some(parent), CREATED)
        .unwrap();
    fs::write(&paths.raw, b"original recording").unwrap();
    fs::write(&paths.prepared, RECORDING).unwrap();
    store.set_voice_intent(ID, DraftIntent::Save).unwrap();
    assert!(store.save_voice_draft(ID, Some(1000), None).is_err());
    assert!(!paths.published.exists());
    let sql = Connection::open(&db).unwrap();
    sql.execute_batch("CREATE TRIGGER fail_save BEFORE INSERT ON audio BEGIN SELECT RAISE(ABORT, 'simulate failure'); END").unwrap();
    assert!(store.save_voice_draft(ID, Some(232), None).is_err());
    assert!(store.notes(1, None).unwrap()[0].children.is_empty());
    assert!(paths.published.is_file());
    assert!(paths.raw.is_file());
    sql.execute_batch("DROP TRIGGER fail_save").unwrap();
    drop(store);

    let mut store = NotesStore::open_with_audio(&db, &dir).unwrap();
    let draft = store.voice_drafts().unwrap().pop().unwrap();
    assert_eq!(draft.intent, DraftIntent::Save);
    assert_eq!(draft.parent_id, Some(parent));
    assert!(store.recover_voice_drafts(None).unwrap().is_none());
    assert!(store.recover_voice_drafts(None).unwrap().is_none());
    assert!(store.voice_drafts().unwrap().is_empty());
    let trees = store.notes(1, None).unwrap();
    assert_eq!(trees.len(), 1);
    let children = &trees[0].children;
    assert_eq!(children.len(), 1);
    assert_eq!(children[0].created_at, CREATED.date_time);
    assert_eq!(children[0].created_zone_id, CREATED.zone_id);
    assert_eq!(
        store.save_voice_draft(ID, Some(232), None).unwrap(),
        Some(children[0].id)
    );
    assert_eq!(children[0].day, None);
    let attachment = children[0].audio.as_ref().unwrap();
    assert_eq!(attachment.waveform, None);
    assert_eq!(attachment.duration_ms, 232);
    assert_eq!(attachment.uuid, ID);
    assert_eq!(fs::read(&paths.published).unwrap(), RECORDING);
    assert!(!paths.raw.exists());
    assert!(!paths.prepared.exists());
    assert!(store.begin_voice_draft(ID, 1, DAY, None, CREATED).is_err());

    // Crash after committing the attachment but before cleaning the original capture.
    fs::write(&paths.raw, b"old recording").unwrap();
    drop(store);
    let store = NotesStore::open_with_audio(&db, &dir).unwrap();
    assert!(!paths.raw.exists());
    assert!(paths.published.is_file());
    drop(store);
}

#[test]
fn recovery_measures_complete_frames_and_saves_only_the_matching_waveform() {
    let tmp = tempdir().unwrap();
    let db = tmp.path().join("notes.db");
    let dir = tmp.path().join("audio");
    let capture = [SILENT_FRAME, SILENT_FRAME, &SILENT_FRAME[..10]].concat();
    for (uuid, expected_waveform) in [(ID, Some([64; 64])), (OTHER, None)] {
        let mut store = NotesStore::open_with_audio(&db, &dir).unwrap();
        let paths = store
            .begin_voice_draft(uuid, 1, DAY, None, CREATED)
            .unwrap();
        fs::write(&paths.raw, &capture).unwrap();
        drop(store);

        let mut store = NotesStore::open_with_audio(&db, &dir).unwrap();
        let interrupted = store.recover_voice_drafts(None).unwrap().unwrap();
        assert_eq!(interrupted.draft.uuid, uuid);
        assert_eq!(interrupted.draft.intent, DraftIntent::Record);
        assert_eq!(interrupted.duration_ms, 46);
        assert_eq!(interrupted.reason, None);
        assert!(!paths.published.exists());
        store.set_voice_intent(uuid, DraftIntent::Save).unwrap();
        drop(store);

        let mut store = NotesStore::open_with_audio(&db, &dir).unwrap();
        assert!(
            store
                .recover_voice_drafts(Some((ID, [64; 64])))
                .unwrap()
                .is_none()
        );
        let notes = store.notes(1, Some(DAY)).unwrap();
        let attachment = notes
            .iter()
            .filter_map(|tree| tree.note.audio.as_ref())
            .find(|audio| audio.uuid == uuid)
            .unwrap();
        assert_eq!(attachment.duration_ms, 46);
        assert_eq!(attachment.waveform, expected_waveform);
        assert!(paths.published.is_file());
        assert!(!paths.raw.exists());
    }
}

#[test]
fn one_media_owner_coordinates_recordings_and_cascaded_note_deletion() {
    let tmp = tempdir().unwrap();
    let db = tmp.path().join("notes.db");
    let dir = tmp.path().join("audio");
    let mut store = NotesStore::open_with_audio(&db, &dir).unwrap();
    assert!(matches!(
        NotesStore::open_with_audio(&db, &dir),
        Err(rolling_notes_core::storage::Error::Conflict(_))
    ));
    let parent = store.add_note(1, DAY, "parent", CREATED).unwrap();
    let paths = store
        .begin_voice_draft(ID, 1, DAY, Some(parent), CREATED)
        .unwrap();
    fs::write(&paths.prepared, RECORDING).unwrap();
    store.set_voice_intent(ID, DraftIntent::Save).unwrap();
    store.save_voice_draft(ID, Some(232), None).unwrap();
    store.delete_note(parent).unwrap();
    assert!(!paths.published.exists());
    drop(store);
    let store = NotesStore::open_with_audio(&db, &dir).unwrap();
    assert!(store.notes(1, None).unwrap().is_empty());
}

#[test]
fn interrupted_record_is_preserved_and_persisted_discard_cannot_be_saved() {
    let tmp = tempdir().unwrap();
    let db = tmp.path().join("notes.db");
    let dir = tmp.path().join("audio");
    let mut store = NotesStore::open_with_audio(&db, &dir).unwrap();
    let paths = store.begin_voice_draft(ID, 1, DAY, None, CREATED).unwrap();
    fs::write(&paths.raw, b"incomplete frame").unwrap();
    assert!(
        store
            .begin_voice_draft(OTHER, 1, DAY, None, CREATED)
            .is_err()
    );
    drop(store);
    let mut store = NotesStore::open_with_audio(&db, &dir).unwrap();
    let interrupted = store.recover_voice_drafts(None).unwrap().unwrap();
    assert_eq!(interrupted.draft.intent, DraftIntent::Record);
    assert_eq!(interrupted.duration_ms, 0);
    assert_eq!(interrupted.reason, None);
    assert!(paths.raw.is_file());
    assert!(store.save_voice_draft(ID, Some(232), None).is_err());
    store.set_voice_intent(ID, DraftIntent::Save).unwrap();
    assert!(store.save_voice_draft(ID, Some(232), None).is_err()); // missing .part
    fs::write(&paths.prepared, b"").unwrap();
    assert!(store.save_voice_draft(ID, Some(232), None).is_err()); // empty .part
    let interrupted = store.recover_voice_drafts(None).unwrap().unwrap();
    assert_eq!(interrupted.draft.uuid, ID);
    assert_eq!(interrupted.draft.intent, DraftIntent::Save);
    assert!(interrupted.reason.is_some());
    assert_eq!(interrupted.duration_ms, 0);
    assert!(!paths.published.exists());
    assert!(paths.raw.is_file());
    store.set_voice_intent(ID, DraftIntent::Discard).unwrap();
    drop(store);
    let mut store = NotesStore::open_with_audio(&db, &dir).unwrap();
    assert_eq!(
        store.voice_drafts().unwrap()[0].intent,
        DraftIntent::Discard
    );
    assert!(store.set_voice_intent(ID, DraftIntent::Save).is_err());
    assert!(store.recover_voice_drafts(None).unwrap().is_none());
    assert!(store.notes(1, None).unwrap().is_empty());
    assert!(store.voice_drafts().unwrap().is_empty());
    assert!(!paths.raw.exists());
    assert!(!paths.prepared.exists());
    store.discard_voice_draft(ID).unwrap();
}

#[test]
fn collection_only_removes_unowned_managed_files() {
    let tmp = tempdir().unwrap();
    let dir = tmp.path().join("audio");
    let mut store = NotesStore::open_with_audio(tmp.path().join("notes.db"), &dir).unwrap();
    assert!(
        store
            .begin_voice_draft("../outside", 1, DAY, None, CREATED)
            .is_err()
    );
    let other_group = store.add_group("Work", "star").unwrap();
    let root = store.add_note(1, DAY, "root", CREATED).unwrap();
    assert!(
        store
            .begin_voice_draft(ID, other_group, DAY, Some(root), CREATED)
            .is_err()
    );
    let paths = store.begin_voice_draft(ID, 1, DAY, None, CREATED).unwrap();
    fs::write(&paths.prepared, RECORDING).unwrap();
    store.set_voice_intent(ID, DraftIntent::Save).unwrap();
    let id = store
        .save_voice_draft(ID, Some(232), None)
        .unwrap()
        .unwrap();
    let entries = store.notes(1, Some(DAY)).unwrap();
    assert_eq!(entries[0].note.id, id);
    assert_eq!(entries[0].note.sort_order, 2);
    assert_eq!(entries[0].note.audio.as_ref().unwrap().uuid, ID);
    for suffix in ["adts", "part", "m4a", "zip", "txt"] {
        fs::write(dir.join(format!("{OTHER}.{suffix}")), b"file").unwrap();
    }
    fs::write(dir.join("personal.m4a"), b"unmanaged").unwrap();
    store.collect_orphan_audio().unwrap();
    for suffix in ["adts", "part", "m4a", "zip"] {
        assert!(!dir.join(format!("{OTHER}.{suffix}")).exists());
    }
    assert!(dir.join(format!("{OTHER}.txt")).is_file());
    assert!(dir.join("personal.m4a").is_file());
    assert!(paths.published.is_file());
}
