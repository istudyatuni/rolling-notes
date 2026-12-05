use rolling_notes_core::storage::{GroupDeletionResult, NotesStore, Timestamp};

#[test]
fn group_commands_preserve_order_names_and_deletion_rules_after_reopen() {
    let dir = tempfile::tempdir().unwrap();
    let path = dir.path().join("groups.db");
    let mut store = NotesStore::open(&path).unwrap();
    assert_eq!(
        store.delete_group(1).unwrap(),
        GroupDeletionResult::LastGroup
    );
    assert!(store.add_group(" \u{00a0}", "user").is_err());
    let archive = store.add_group("  Архив  ", "archive").unwrap();
    let work = store.add_group("Work", "briefcase").unwrap();
    store.move_group(work, -2).unwrap();
    store.move_group(work, -1).unwrap();
    store.update_group(1, None, "star").unwrap();
    assert!(store.update_group(archive, Some(" "), "star").is_err());
    let ts = Timestamp {
        date_time: "2026-12-05T00:15:00+09:00",
        zone_id: "Asia/Tokyo",
    };
    let note = store.add_note(archive, "2026-12-04", "Запись", ts).unwrap();
    assert_eq!(
        store.delete_group(archive).unwrap(),
        GroupDeletionResult::HasNotes
    );
    drop(store);

    let mut store = NotesStore::open(&path).unwrap();
    let groups = store.groups().unwrap();
    assert_eq!(
        groups.iter().map(|g| g.id).collect::<Vec<_>>(),
        [work, 1, archive]
    );
    assert_eq!(
        (groups[1].name.as_deref(), groups[1].icon_key.as_str()),
        (None, "star")
    );
    assert_eq!(groups[2].name.as_deref(), Some("Архив"));
    assert!(groups[2].has_notes);
    store.delete_note(note).unwrap();
    assert_eq!(
        store.delete_group(archive).unwrap(),
        GroupDeletionResult::Deleted
    );
}
