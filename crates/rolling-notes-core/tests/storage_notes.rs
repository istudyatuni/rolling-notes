use std::sync::Barrier;

use rolling_notes_core::storage::{Error, NotesStore, Timestamp};
use rusqlite::{Connection, params};
use tempfile::tempdir;

const DAY: &str = "2026-11-25";
const OTHER: &str = "2026-11-24";
const CREATED: Timestamp<'static> = Timestamp {
    date_time: "2026-11-26T14:30:01.123456789+09:00",
    zone_id: "Asia/Tokyo",
};
const UPDATED: Timestamp<'static> = Timestamp {
    date_time: "2026-11-26T05:30:01Z",
    zone_id: "UTC",
};

fn root_order(store: &NotesStore) -> Vec<(i64, i64)> {
    store
        .notes(1, Some(DAY))
        .unwrap()
        .into_iter()
        .map(|tree| (tree.note.id, tree.note.sort_order))
        .collect()
}

#[test]
fn moving_across_gaps_keeps_positions_and_only_reorders_the_given_siblings() {
    let mut store = NotesStore::in_memory().unwrap();
    let first = store.add_note(1, DAY, "one", CREATED).unwrap();
    let gap = store.add_note(1, DAY, "two", CREATED).unwrap();
    let third = store.add_note(1, DAY, "three", CREATED).unwrap();
    let fourth = store.add_note(1, DAY, "four", CREATED).unwrap();
    store.delete_note(gap).unwrap();
    let child = store.add_child_note(first, "older child", CREATED).unwrap();
    let other_child = store.add_child_note(first, "newer child", CREATED).unwrap();
    let unrelated = store.add_note(1, OTHER, "one", CREATED).unwrap();
    store.move_root_note(first, -2).unwrap();
    store.move_root_note(first, -1).unwrap();
    store.move_root_note(child, 1).unwrap();
    store.move_child_note(first, child, -1).unwrap();
    store.move_child_note(unrelated, child, 1).unwrap();
    store.move_child_note(first, child, i32::MIN).unwrap();
    assert_eq!(
        root_order(&store),
        vec![(first, 4), (fourth, 3), (third, 1)]
    );
    let trees = store.notes(1, Some(DAY)).unwrap();
    assert_eq!(
        trees[0]
            .children
            .iter()
            .map(|n| (n.id, n.sort_order))
            .collect::<Vec<_>>(),
        vec![(child, 2), (other_child, 1)]
    );
    assert_eq!(store.notes(1, Some(OTHER)).unwrap()[0].note.sort_order, 1);
}

#[test]
fn promotion_shift_and_undo_preserve_tree_and_rollback_when_undo_is_stale() {
    let mut store = NotesStore::in_memory().unwrap();
    let parent = store.add_note(1, DAY, "Parent", CREATED).unwrap();
    let above = store.add_note(1, DAY, "Above", CREATED).unwrap();
    let child = store.add_child_note(parent, "Promoted", CREATED).unwrap();
    assert!(matches!(
        store.add_child_note(child, "too deep", CREATED),
        Err(Error::InvalidInput(_))
    ));
    let undo = store.promote_child_note(child).unwrap().unwrap();
    assert!(store.promote_child_note(child).unwrap().is_none());
    assert_eq!(
        root_order(&store),
        vec![(above, 3), (child, 2), (parent, 1)]
    );
    let newest = store
        .add_child_note(parent, "Slot reused", CREATED)
        .unwrap();
    let nested = store.add_child_note(child, "Blocks undo", CREATED).unwrap();
    let original = store.notes(1, Some(DAY)).unwrap();
    assert!(matches!(
        store.undo_promotion(&undo),
        Err(Error::Conflict(_))
    ));
    assert_eq!(store.notes(1, Some(DAY)).unwrap(), original);
    store.delete_note(nested).unwrap();
    store.undo_promotion(&undo).unwrap();
    let roots = store
        .search_notes(1, Some(DAY), "Promot", None)
        .unwrap()
        .trees;
    assert_eq!(roots[0].note.id, parent);
    assert_eq!(roots[0].children[1].id, child);
    let trees = store.notes(1, Some(DAY)).unwrap();
    assert_eq!(
        trees[1]
            .children
            .iter()
            .map(|n| (n.id, n.sort_order))
            .collect::<Vec<_>>(),
        vec![(newest, 2), (child, 1)]
    );
    assert_eq!(trees[1].children[1].created_at, CREATED.date_time);
    assert_eq!(trees[1].children[1].created_zone_id, CREATED.zone_id);
}

#[test]
fn transfer_to_another_group_and_day_checks_source_and_preserves_children_and_edits() {
    let dir = tempdir().unwrap();
    let path = dir.path().join("notes.db");
    let mut store = NotesStore::open(&path).unwrap();
    let work = store.add_group("Work", "star").unwrap();
    store.add_note(work, OTHER, "existing", CREATED).unwrap();
    let id = store
        .add_note(1, DAY, "\u{001f}Parent\u{00a0}", CREATED)
        .unwrap();
    let child = store.add_child_note(id, " Child\n", CREATED).unwrap();
    store.update_note(id, "  Edited  ", UPDATED).unwrap();
    store.update_note(id, "Edited", CREATED).unwrap();
    assert!(matches!(
        store.update_note(id, "\t", CREATED),
        Err(Error::InvalidInput(_))
    ));
    store.transfer_root_note(id, 1, DAY, work, OTHER).unwrap();
    assert!(matches!(
        store.transfer_root_note(id, 1, DAY, work, OTHER),
        Err(Error::Conflict(_))
    ));
    drop(store);
    let store = NotesStore::open(&path).unwrap();
    assert!(store.notes(1, None).unwrap().is_empty());
    let trees = store.notes(work, Some(OTHER)).unwrap();
    assert_eq!(trees[0].note.text, "Edited");
    assert_eq!(trees[0].note.sort_order, 2);
    assert_eq!(trees[0].note.updated_at.as_deref(), Some(UPDATED.date_time));
    assert_eq!(
        trees[0].note.updated_zone_id.as_deref(),
        Some(UPDATED.zone_id)
    );
    assert_eq!(trees[0].children[0].id, child);
    assert_eq!(trees[0].children[0].text, "Child");
    assert_eq!(trees[0].children[0].day, None);
}

#[test]
fn move_under_note_preserves_identity_and_prepends_to_the_new_parents_children() {
    let mut store = NotesStore::in_memory().unwrap();
    let work = store.add_group("Work", "star").unwrap();
    let source = store.add_note(1, DAY, "Original", CREATED).unwrap();
    store.update_note(source, "Edited", UPDATED).unwrap();
    let target = store.add_note(1, OTHER, "Target", CREATED).unwrap();
    let sibling = store.add_child_note(target, "Existing", CREATED).unwrap();
    let next = store.add_note(work, DAY, "Next", CREATED).unwrap();

    store.move_under_note(source, None, target).unwrap();
    assert!(root_order(&store).is_empty());
    let trees = store.notes(1, Some(OTHER)).unwrap();
    let children = &trees[0].children;
    assert_eq!(children.len(), 2);
    assert_eq!(children[0].id, source);
    assert_eq!(children[0].parent_id, Some(target));
    assert_eq!(children[0].day, None);
    assert_eq!(children[0].group_id, None);
    assert_eq!(children[0].updated_at.as_deref(), Some(UPDATED.date_time));
    assert_eq!(children[1].id, sibling);

    store.move_under_note(source, Some(target), next).unwrap();
    assert_eq!(
        store.notes(1, Some(OTHER)).unwrap()[0].children,
        children[1..]
    );
    let found = store.search_notes(work, Some(DAY), "Edited", None).unwrap();
    assert_eq!(found.trees[0].note.id, next);
    assert_eq!(found.trees[0].children[0].id, source);
}

#[test]
fn move_under_note_rejects_nesting_and_stale_or_invalid_moves_without_changes() {
    let mut store = NotesStore::in_memory().unwrap();
    let root = store.add_note(1, DAY, "Parent", CREATED).unwrap();
    let child = store.add_child_note(root, "Child", CREATED).unwrap();
    let other = store.add_note(1, DAY, "Other", CREATED).unwrap();
    let before = store.notes(1, None).unwrap();
    for (id, parent, target) in [
        (root, None, other),
        (other, None, other),
        (other, None, child),
        (other, None, 999),
        (child, Some(root), root),
        (child, None, other),
        (child, Some(999), other),
        (999, None, other),
    ] {
        assert!(store.move_under_note(id, parent, target).is_err());
        assert_eq!(store.notes(1, None).unwrap(), before);
    }
}

#[test]
fn bulk_transfer_preserves_display_order_and_rolls_back_if_a_source_has_changed() {
    let mut store = NotesStore::in_memory().unwrap();
    let work = store.add_group("Work", "star").unwrap();
    let existing = store.add_note(work, DAY, "Existing", CREATED).unwrap();
    let older = store.add_note(1, DAY, "Older", CREATED).unwrap();
    let newer = store.add_note(1, DAY, "Newer", CREATED).unwrap();
    let child = store.add_child_note(newer, "Child", CREATED).unwrap();
    let archive = store.add_note(1, OTHER, "Archive", CREATED).unwrap();

    assert!(matches!(
        store.transfer_root_notes(&[(newer, OTHER), (older, DAY)], 1, work, None),
        Err(Error::Conflict(_))
    ));
    assert_eq!(root_order(&store), vec![(newer, 2), (older, 1)]);
    assert_eq!(store.notes(work, None).unwrap().len(), 1);

    let sources = [(newer, DAY), (older, DAY), (archive, OTHER)];
    store.transfer_root_notes(&sources, 1, work, None).unwrap();
    assert!(store.notes(1, None).unwrap().is_empty());
    let roots = store.notes(work, Some(DAY)).unwrap();
    let order: Vec<_> = roots.iter().map(|tree| tree.note.id).collect();
    assert_eq!(order, [newer, older, existing]);
    assert_eq!(roots[0].children[0].id, child);
    assert_eq!(store.notes(work, Some(OTHER)).unwrap()[0].note.id, archive);

    store
        .transfer_root_notes(&sources, work, work, Some(OTHER))
        .unwrap();
    let roots = store.notes(work, Some(OTHER)).unwrap();
    let order: Vec<_> = roots.iter().map(|tree| tree.note.id).collect();
    assert_eq!(order, [newer, older, archive]);
    assert_eq!(roots[2].note.sort_order, 1);
    assert_eq!(store.notes(work, Some(DAY)).unwrap()[0].note.id, existing);
}

#[test]
fn imported_maximum_positions_allow_promotion_and_undo_but_reject_overflow_on_append() {
    let dir = tempdir().unwrap();
    let path = dir.path().join("notes.db");
    let mut store = NotesStore::open(&path).unwrap();
    let parent = store.add_note(1, DAY, "parent", CREATED).unwrap();
    let child = store.add_child_note(parent, "child", CREATED).unwrap();
    let source = store.add_note(1, OTHER, "source", CREATED).unwrap();
    let sql = Connection::open(path).unwrap();
    for id in [parent, child] {
        sql.execute(
            "UPDATE notes SET sortOrder=?1 WHERE id=?2",
            params![i64::MAX, id],
        )
        .unwrap();
    }
    assert!(store.add_note(1, DAY, "overflow", CREATED).is_err());
    assert!(store.add_child_note(parent, "overflow", CREATED).is_err());
    assert!(store.transfer_root_note(source, 1, OTHER, 1, DAY).is_err());
    let undo = store.promote_child_note(child).unwrap().unwrap();
    assert_eq!(
        root_order(&store),
        vec![(child, i64::MAX), (parent, i64::MAX - 1)]
    );
    let sibling = store.add_child_note(parent, "sibling", CREATED).unwrap();
    sql.execute(
        "UPDATE notes SET sortOrder=?1 WHERE id=?2",
        params![i64::MAX, sibling],
    )
    .unwrap();
    store.undo_promotion(&undo).unwrap();
    let roots = store.notes(1, Some(DAY)).unwrap();
    assert_eq!(roots[0].children[0].sort_order, i64::MAX);
    assert_eq!(roots[0].children[1].sort_order, i64::MAX - 1);
}

#[test]
fn bulk_deletion_is_atomic_with_draft_restrictions_and_cascades_through_audio() {
    let dir = tempdir().unwrap();
    let path = dir.path().join("notes.db");
    let mut store = NotesStore::open(&path).unwrap();
    let sql = Connection::open(&path).unwrap();
    let root = store.add_note(1, DAY, "root", CREATED).unwrap();
    let other = store.add_note(1, DAY, "other", CREATED).unwrap();
    let child = store.add_child_note(root, "caption", CREATED).unwrap();
    sql.execute("INSERT INTO audio(uuid, noteId, durationMs) VALUES ('f4584fcf-b74d-46c6-8c28-03422f5bb435',?1,2000)",[child]).unwrap();
    store.update_note(child, "  ", UPDATED).unwrap();
    sql.execute(
        "INSERT INTO voice_drafts(uuid, groupId, day, parentId, createdAt, createdZoneId, intent)
        VALUES ('draft',1,?1,?2,?3,?4,'Record')",
        params![DAY, root, CREATED.date_time, CREATED.zone_id],
    )
    .unwrap();
    assert!(store.delete_notes(&[other, root]).is_err());
    assert_eq!(root_order(&store), vec![(other, 2), (root, 1)]);
    sql.execute("DELETE FROM voice_drafts", []).unwrap();
    store.delete_notes(&[root, child, other]).unwrap();
    assert_eq!(
        sql.query_row("SELECT count(*) FROM audio", [], |r| r.get::<_, i64>(0))
            .unwrap(),
        0
    );
    assert!(store.notes(1, None).unwrap().is_empty());
}

#[test]
fn concurrent_connections_allocate_distinct_sort_positions() {
    let dir = tempdir().unwrap();
    let path = dir.path().join("notes.db");
    let store = NotesStore::open(&path).unwrap();
    let workers = 4;
    let barrier = Barrier::new(workers);
    std::thread::scope(|s| {
        for _ in 0..workers {
            s.spawn(|| {
                let mut writer = NotesStore::open(&path).unwrap();
                barrier.wait();
                for _ in 0..4 {
                    writer.add_note(1, DAY, "simultaneous", CREATED).unwrap();
                }
            });
        }
    });
    let orders: Vec<_> = root_order(&store)
        .into_iter()
        .map(|(_, order)| order)
        .collect();
    assert_eq!(orders, (1..=16).rev().collect::<Vec<_>>());
}
