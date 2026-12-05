use rolling_notes_core::markdown::MarkdownEntry;
use rolling_notes_core::storage::NotesStore;
use rusqlite::Connection;

const DAY: &str = "2026-12-05";
const PREVIOUS_DAY: &str = "2026-12-04";
const CREATED: &str = "2026-12-06T00:02:13.123456789+09:00";

fn fixture() -> (tempfile::TempDir, NotesStore) {
    let dir = tempfile::tempdir().unwrap();
    let path = dir.path().join("notes.db");
    let store = NotesStore::open(&path).unwrap();
    let db = Connection::open(path).unwrap();
    db.execute_batch(
        "INSERT INTO note_groups (id, name, iconKey, sortOrder) VALUES
            (2, 'Work', 'star', 2), (3, 'Empty', 'user', 3);
         INSERT INTO notes (id, text, createdAt, createdZoneId, groupId, parentId, day, sortOrder) VALUES
            (10, 'Касса',                '2026-12-06T00:02:13.123456789+09:00', 'Asia/Tokyo', 1, NULL, '2026-12-05', 4),
            (11, 'Архив',                '2026-12-06T00:02:13.123456789+09:00', 'Asia/Tokyo', 1, NULL, '2026-12-04', 9),
            (12, 'Ещё одна касса',       '2026-12-06T00:02:13.123456789+09:00', 'Asia/Tokyo', 1, NULL, '2026-12-05', 7),
            (13, 'Кассовый чек',         '2026-12-06T00:02:13.123456789+09:00', 'Asia/Tokyo', NULL, 11, NULL, 1),
            (14, 'Пропустить',           '2026-12-06T00:02:13.123456789+09:00', 'Asia/Tokyo', NULL, 11, NULL, 3),
            (15, 'Кассовые чеки',        '2026-12-06T00:02:13.123456789+09:00', 'Asia/Tokyo', NULL, 11, NULL, 5),
            (16, 'Другие кассовые чеки', '2026-12-06T00:02:13.123456789+09:00', 'Asia/Tokyo', 2, NULL, '2026-12-03', 1),
            (17, 'Касса OR android',     '2026-12-06T00:02:13.123456789+09:00', 'Asia/Tokyo', NULL, 10, NULL, 1);
         UPDATE notes SET updatedAt = '2026-12-05T08:01:00Z', updatedZoneId = 'UTC' WHERE id = 13;
         INSERT INTO audio (uuid, noteId, durationMs, waveform) VALUES
            ('1a608d1c-51f3-4f66-9d8b-3ceeafa42e68', 11, 1500, NULL);"
    ).unwrap();
    db.execute(
        "INSERT INTO audio (uuid, noteId, durationMs, waveform)
         VALUES ('ccae1f0a-5e57-4040-8870-8d76c1f1a674', 13, 42000, ?1)",
        [[255_u8; 64].as_slice()],
    )
    .unwrap();
    (dir, store)
}

#[test]
fn groups_days_and_trees_preserve_archive_order_and_recorded_metadata() {
    let (_dir, store) = fixture();
    let groups = store.groups().unwrap();
    assert_eq!(
        groups
            .iter()
            .map(|g| (g.id, g.has_notes))
            .collect::<Vec<_>>(),
        [(1, true), (2, true), (3, false)]
    );
    assert_eq!(groups[1].name.as_deref(), Some("Work"));
    assert_eq!(groups[1].icon_key, "star");
    assert_eq!(store.note_days(1).unwrap(), [DAY, PREVIOUS_DAY]);
    assert_eq!(store.note_days(2).unwrap(), ["2026-12-03"]);
    assert!(store.note_days(3).unwrap().is_empty());

    let mut notes = store.notes(1, None).unwrap();
    assert_eq!(
        notes.iter().map(|t| t.note.id).collect::<Vec<_>>(),
        [12, 10, 11]
    );
    assert_eq!(store.notes(1, Some(DAY)).unwrap(), notes[..2]);
    let tree = notes.pop().unwrap();
    assert_eq!(tree.note.day.as_deref(), Some(PREVIOUS_DAY));
    assert_eq!(tree.note.created_at, CREATED);
    assert_eq!(tree.note.created_zone_id, "Asia/Tokyo");
    assert!(tree.note.audio.as_ref().unwrap().waveform.is_none());
    assert_eq!(
        tree.children.iter().map(|n| n.id).collect::<Vec<_>>(),
        [15, 14, 13]
    );
    let child = tree.children.last().unwrap();
    assert_eq!(child.parent_id, Some(11));
    assert_eq!(child.day, None);
    assert_eq!(child.updated_at.as_deref(), Some("2026-12-05T08:01:00Z"));
    assert_eq!(child.updated_zone_id.as_deref(), Some("UTC"));
    assert_eq!(child.audio.as_ref().unwrap().waveform, Some([255; 64]));
    let snapshot = MarkdownEntry::from(tree);
    assert_eq!(snapshot.day.as_deref(), Some(PREVIOUS_DAY));
    assert_eq!(snapshot.root.duration_ms, Some(1500));
    assert_eq!(snapshot.children.last().unwrap().duration_ms, Some(42000));
}

#[test]
fn search_filters_children_and_keeps_roots_in_archive_order() {
    let (_dir, store) = fixture();
    let matches = store.search_notes(1, None, "КаС").unwrap();
    assert_eq!(
        matches.iter().map(|t| t.note.id).collect::<Vec<_>>(),
        [12, 10, 11]
    );
    assert_eq!(
        matches[1].children.iter().map(|n| n.id).collect::<Vec<_>>(),
        [17]
    );
    assert_eq!(
        matches[2].children.iter().map(|n| n.id).collect::<Vec<_>>(),
        [15, 13]
    );
    assert_eq!(
        store.search_notes(1, Some(DAY), "кас").unwrap(),
        matches[..2]
    );
    assert_eq!(
        store.search_notes(1, None, "\"кас\":чек*").unwrap(),
        matches[2..]
    );
    assert!(matches[2].note.audio.is_some());
    assert!(matches[2].children[1].audio.is_some());
    assert!(store.search_notes(1, Some(DAY), "чек").unwrap().is_empty());
    assert!(store.search_notes(1, None, "?!-*").unwrap().is_empty());
    assert_eq!(store.search_notes(1, None, "OR").unwrap(), matches[1..2]);
}
