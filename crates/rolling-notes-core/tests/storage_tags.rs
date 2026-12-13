use rolling_notes_core::storage::{NewTag, NotesStore, Timestamp};

const DAY: &str = "2026-12-05";
const CREATED: Timestamp = Timestamp {
    date_time: "2026-12-05T00:00:00Z",
    zone_id: "UTC",
};

#[test]
fn shared_tags_survive_transfers_and_promotion_without_inheritance() {
    let mut store = NotesStore::in_memory().unwrap();
    let root = store.add_note(1, DAY, "root", CREATED).unwrap();
    let shared = store.add_tag("  Работа  ", 0xabcdef).unwrap();
    store.set_note_tags(root, &[shared], &[]).unwrap();
    let child = store.add_child_note(root, "child", CREATED).unwrap();
    assert!(store.notes(1, None).unwrap()[0].children[0].tags.is_empty());
    store
        .set_note_tags(
            child,
            &[shared],
            &[NewTag {
                name: "Важно".into(),
                color: 0,
            }],
        )
        .unwrap();
    let group = store.add_group("Second", "star").unwrap();
    store.transfer_root_note(root, 1, DAY, group, DAY).unwrap();

    let trees = store.notes(group, None).unwrap();
    assert_eq!(trees.len(), 1);
    assert_eq!(
        trees,
        store
            .search_notes(group, None, "child", None)
            .unwrap()
            .trees
    );
    assert!(
        store
            .search_notes(group, None, "Важно", None)
            .unwrap()
            .trees
            .is_empty()
    );
    let tree = &trees[0];
    assert!(tree.note.updated_at.is_none());
    assert_eq!(tree.note.tags.len(), 1);
    assert_eq!(tree.note.tags[0].name, "Работа");
    assert_eq!(tree.children.len(), 1);
    assert_eq!(tree.children[0].tags.len(), 2);
    assert_eq!(tree.children[0].tags[0].name, "Важно");
    assert_eq!(store.tags().unwrap()[1].note_count, 2);

    let token = store.promote_child_note(child).unwrap().unwrap();
    store.update_tag(shared, "Work", 0xffffff).unwrap();
    let promoted = store.notes(group, None).unwrap();
    assert_eq!(promoted.len(), 2);
    for tree in promoted {
        assert_eq!(tree.note.tags[0].name, "Work");
        assert_eq!(tree.note.tags[0].color, 0xffffff);
    }
    store.undo_promotion(&token).unwrap();
    store.delete_tag(shared).unwrap();
    let tree = &store.notes(group, None).unwrap()[0];
    assert!(tree.note.tags.is_empty());
    assert_eq!(
        tree.children[0].tags,
        [store.tags().unwrap()[0].tag.clone()]
    );
    store.delete_note(root).unwrap();
    assert_eq!(store.tags().unwrap()[0].note_count, 0);
}

#[test]
fn invalid_tag_writes_are_atomic_and_names_are_unique_across_case() {
    let mut store = NotesStore::in_memory().unwrap();
    let note = store.add_note(1, DAY, "root", CREATED).unwrap();
    let tag = store.add_tag("вАжНо", 0x550011).unwrap();
    let other = store.add_tag("Other", 0).unwrap();
    store.set_note_tags(note, &[tag], &[]).unwrap();
    assert!(store.add_tag(" ВАЖНО ", 1).is_err());
    assert!(store.update_tag(other, "важно", 1).is_err());
    assert!(store.add_tag("  ", 0).is_err());
    assert!(store.add_tag("one\ntwo", 0).is_err());
    assert!(store.add_tag("bad", 0x1000000).is_err());
    assert!(store.update_tag(tag, "bad", -1).is_err());
    assert!(store.set_note_tags(note, &[tag, tag], &[]).is_err());
    assert!(store.set_note_tags(note, &[999], &[]).is_err());
    assert!(store.set_note_tags(999, &[], &[]).is_err());
    let pending = [
        NewTag {
            name: "New".into(),
            color: 0,
        },
        NewTag {
            name: "new".into(),
            color: 1,
        },
    ];
    assert!(store.set_note_tags(note, &[other], &pending).is_err());
    assert_eq!(store.tags().unwrap().len(), 2);
    assert_eq!(store.notes(1, None).unwrap()[0].note.tags[0].id, tag);
    store.set_note_tags(note, &[], &[]).unwrap();
    assert!(store.notes(1, None).unwrap()[0].note.tags.is_empty());
    assert!(store.tags().unwrap().iter().all(|t| t.note_count == 0));
}
