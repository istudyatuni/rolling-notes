use rolling_notes_core::markdown::MarkdownEntry;
use rolling_notes_core::storage::{NotesStore, SearchFilters, TagFilter, TextMatch};
use rusqlite::Connection;

const DAY: &str = "2026-12-05";
const PREVIOUS_DAY: &str = "2026-12-04";
const CREATED: &str = "2026-12-06T00:02:13.123456789+09:00";

fn tags(included: &[i64], excluded: &[i64], match_any: bool) -> SearchFilters {
    SearchFilters {
        tags: Some(TagFilter::Selected {
            included: included.to_vec(),
            excluded: excluded.to_vec(),
            match_any,
        }),
        ..Default::default()
    }
}

fn untagged() -> SearchFilters {
    SearchFilters {
        tags: Some(TagFilter::Untagged),
        ..Default::default()
    }
}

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
fn search_keeps_context_and_marks_hits_in_archive_order() {
    let (_dir, store) = fixture();
    let result = store.search_notes(1, None, "КаС", None).unwrap();
    assert_eq!(result.matched_ids, [12, 10, 17, 15, 13]);
    let matches = result.trees;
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
        [15, 14, 13]
    );
    assert_eq!(
        store.search_notes(1, Some(DAY), "кас", None).unwrap().trees,
        matches[..2]
    );
    assert_eq!(
        store
            .search_notes(1, None, "\"кас\":чек*", None)
            .unwrap()
            .trees,
        matches[2..]
    );
    assert!(matches[2].note.audio.is_some());
    assert!(matches[2].children[2].audio.is_some());
    assert!(
        store
            .search_notes(1, Some(DAY), "чек", None)
            .unwrap()
            .trees
            .is_empty()
    );
    assert!(
        store
            .search_notes(1, None, "?!-*", None)
            .unwrap()
            .trees
            .is_empty()
    );
    assert_eq!(
        store.search_notes(1, None, "OR", None).unwrap().trees,
        matches[1..2]
    );
}

#[test]
fn search_finds_substrings_including_short_terms_and_mixed_queries() {
    let (_dir, mut store) = fixture();
    let id = store
        .add_note(
            1,
            DAY,
            "test Заметка CAFÉ",
            rolling_notes_core::storage::Timestamp {
                date_time: CREATED,
                zone_id: "Asia/Tokyo",
            },
        )
        .unwrap();
    let hits = |query| {
        store
            .search_notes(1, Some(DAY), query, None)
            .unwrap()
            .matched_ids
    };
    for query in [
        "est",
        "ES",
        "s",
        "аМеТ",
        "МЕ",
        "м",
        "afe",
        "fé",
        "ка est ме",
        "EST, ме!",
    ] {
        assert_eq!(hits(query), [id], "{query}");
    }
    assert!(hits("est че").is_empty());
    assert!(hits("ES Я").is_empty());
    assert!(hits("ets").is_empty());
}

#[test]
fn highlights_use_original_utf16_offsets_and_merge_overlapping_matches() {
    let (_dir, mut store) = fixture();
    let id = store
        .add_note(
            1,
            DAY,
            "📌 test TEST café Cafe\u{301} банана",
            rolling_notes_core::storage::Timestamp {
                date_time: CREATED,
                zone_id: "Asia/Tokyo",
            },
        )
        .unwrap();
    let result = store.search_notes(1, None, "АНА, est fe", None).unwrap();
    assert_eq!(
        result.highlights[&id].text,
        [
            TextMatch { start: 4, end: 7 },
            TextMatch { start: 9, end: 12 },
            TextMatch { start: 15, end: 17 },
            TextMatch { start: 20, end: 23 },
            TextMatch { start: 25, end: 30 },
        ]
    );
    assert!(
        store
            .search_notes(1, None, "", Some(untagged()))
            .unwrap()
            .highlights
            .is_empty()
    );
}

#[test]
fn existing_article_titles_match_with_the_same_scope_and_filters_as_notes() {
    let (dir, mut store) = fixture();
    let tag = store.add_tag("Читать", 0).unwrap();
    store.set_note_tags(14, &[tag], &[]).unwrap();
    // Simulate an existing cache from before title search.
    Connection::open(dir.path().join("articles.db"))
        .unwrap()
        .execute_batch(
            "CREATE TABLE articles (
            uuid TEXT NOT NULL PRIMARY KEY, noteId INTEGER NOT NULL,
            url TEXT NOT NULL, title TEXT NOT NULL, sizeBytes INTEGER NOT NULL,
            UNIQUE (noteId, url)
        );
        INSERT INTO articles VALUES
            ('a', 14, 'https://example.org/a', 'История печати', 1),
            ('b', 14, 'https://example.org/b', 'Печатные машины', 1),
            ('c', 10, 'https://example.org/c', 'Касса и печать', 1),
            ('d', 16, 'https://example.org/d', 'Печать в другой группе', 1);",
        )
        .unwrap();
    store.attach_articles(dir.path()).unwrap();

    let result = store.search_notes(1, None, "ПеЧаТ", None).unwrap();
    assert_eq!(result.matched_ids, [10, 14]);
    assert_eq!(result.trees[1].note.id, 11);
    assert_eq!(result.trees[1].children[1].articles.len(), 2);
    assert!(!result.trees[1].children[1].articles[0].had_download_errors);
    assert!(store.article_image_metadata("a").unwrap().is_empty());
    assert_eq!(result.highlights[&14].titles.len(), 2);
    let result = store.search_notes(1, None, "тори еч", None).unwrap();
    assert_eq!(result.highlights.len(), 1);
    let highlights = &result.highlights[&14];
    assert!(highlights.text.is_empty());
    assert_eq!(highlights.titles.len(), 1);
    assert_eq!(
        highlights.titles["a"],
        [
            TextMatch { start: 2, end: 6 },
            TextMatch { start: 9, end: 11 },
        ]
    );
    let hits = |query, day, filter| {
        store
            .search_notes(1, day, query, filter)
            .unwrap()
            .matched_ids
    };
    assert_eq!(hits("истор печ", None, None), [14]);
    assert_eq!(hits("тори еч", None, None), [14]);
    assert_eq!(hits("ИЯ", None, None), [14]);
    assert!(hits("тори ши", None, None).is_empty());
    assert!(hits("пуст ия", None, None).is_empty());
    assert_eq!(hits("печат", Some(DAY), None), [10]);
    assert_eq!(hits("печат", None, Some(tags(&[tag], &[], true))), [14]);
    assert_eq!(hits("еча ОР", None, Some(tags(&[tag], &[], true))), [14]);
    assert_eq!(hits("печат", None, Some(tags(&[], &[tag], false))), [10]);
    assert_eq!(hits("печат", None, Some(untagged())), [10]);
    let articles = |present| {
        Some(SearchFilters {
            has_articles: Some(present),
            ..Default::default()
        })
    };
    assert_eq!(hits("", None, articles(true)), [10, 14]);
    assert_eq!(hits("", Some(DAY), articles(false)), [12, 17]);
    assert_eq!(hits("истор", None, articles(true)), [14]);
    assert!(hits("печат", None, articles(false)).is_empty());
    assert_eq!(
        hits(
            "",
            None,
            Some(SearchFilters {
                has_articles: Some(true),
                ..untagged()
            })
        ),
        [10]
    );
    // Audio on a parent and articles on its child cannot form a single match.
    let audio = |present| {
        Some(SearchFilters {
            with_audio: true,
            has_articles: Some(present),
            ..Default::default()
        })
    };
    assert!(hits("", None, audio(true)).is_empty());
    assert_eq!(hits("", None, audio(false)), [11, 13]);
    assert_eq!(hits("кас", None, None), [12, 10, 17, 15, 13]);
    assert!(hits("example", None, None).is_empty());
    assert!(hits("14", None, None).is_empty());

    drop(store);
    let mut store = NotesStore::open(dir.path().join("notes.db")).unwrap();
    store.attach_articles(dir.path()).unwrap();
    assert_eq!(
        store
            .search_notes(1, None, "печат", None)
            .unwrap()
            .matched_ids,
        [10, 14]
    );
}

#[test]
fn filters_apply_to_one_record_and_return_full_context() {
    use rolling_notes_core::storage::Timestamp;
    let mut store = NotesStore::in_memory().unwrap();
    let created = Timestamp {
        date_time: CREATED,
        zone_id: "Asia/Tokyo",
    };
    let root = store.add_note(1, DAY, "Купить монитор", created).unwrap();
    let delivery = store
        .add_child_note(root, "Уточнить доставку", created)
        .unwrap();
    let size = store
        .add_child_note(root, "Сравнить размеры", created)
        .unwrap();
    let oled = store
        .add_child_note(root, "Посмотреть цены на OLED", created)
        .unwrap();
    let buy = store.add_tag("Покупки", 0).unwrap();
    let tech = store.add_tag("Техника", 1).unwrap();
    let urgent = store.add_tag("Важно", 2).unwrap();
    store.set_note_tags(root, &[buy], &[]).unwrap();
    store.set_note_tags(oled, &[tech, urgent], &[]).unwrap();
    store.set_note_tags(size, &[tech], &[]).unwrap();
    let trees = store.notes(1, None).unwrap();
    for (text, filter, hits) in [
        ("", tags(&[buy], &[], false), vec![root]),
        (" ", tags(&[tech], &[], false), vec![oled, size]),
        ("", tags(&[tech, urgent, tech], &[], false), vec![oled]),
        ("", tags(&[buy, tech], &[], false), vec![]),
        ("", tags(&[buy, tech], &[], true), vec![root, oled, size]),
        ("ole", tags(&[urgent], &[], false), vec![oled]),
        ("монитор", tags(&[urgent], &[], false), vec![]),
        ("?!", tags(&[urgent], &[], true), vec![]),
        ("", tags(&[], &[tech], false), vec![root, delivery]),
        ("", tags(&[], &[tech, buy], true), vec![delivery]),
        ("", tags(&[tech], &[urgent], false), vec![size]),
        ("", tags(&[buy, tech], &[urgent], true), vec![root, size]),
        ("", tags(&[tech, urgent], &[buy], false), vec![oled]),
        ("ole", tags(&[tech], &[urgent], true), vec![]),
        ("срав", tags(&[], &[buy, urgent], false), vec![size]),
        ("", untagged(), vec![delivery]),
        ("дост", untagged(), vec![delivery]),
        ("цен", untagged(), vec![]),
    ] {
        let result = store.search_notes(1, None, text, Some(filter)).unwrap();
        assert_eq!(result.matched_ids, hits);
        if hits.is_empty() {
            assert!(result.trees.is_empty());
        } else {
            assert_eq!(result.trees, trees);
        }
    }
    assert!(
        store
            .search_notes(1, None, "", None)
            .unwrap()
            .trees
            .is_empty()
    );
}

#[test]
fn tag_only_search_includes_audio_without_text_in_the_selected_group_and_period() {
    let (dir, mut store) = fixture();
    Connection::open(dir.path().join("notes.db"))
        .unwrap()
        .execute("UPDATE notes SET text = '' WHERE id = 13", [])
        .unwrap();
    let tag = store.add_tag("A", 0).unwrap();
    for id in [10, 12, 13, 16] {
        store.set_note_tags(id, &[tag], &[]).unwrap();
    }
    let search = |group, day| {
        store
            .search_notes(group, day, "", Some(tags(&[tag], &[], true)))
            .unwrap()
    };
    assert_eq!(search(1, None).matched_ids, [12, 10, 13]);
    assert_eq!(search(1, Some(DAY)).matched_ids, [12, 10]);
    assert_eq!(search(2, None).matched_ids, [16]);
    let result = search(1, Some(PREVIOUS_DAY));
    assert_eq!(result.matched_ids, [13]);
    let child = result.trees[0].children.last().unwrap();
    assert!(child.text.is_empty() && child.audio.is_some());
    let with_audio = |query, filters| {
        store
            .search_notes(
                1,
                None,
                query,
                Some(SearchFilters {
                    with_audio: true,
                    ..filters
                }),
            )
            .unwrap()
            .matched_ids
    };
    assert_eq!(with_audio("", SearchFilters::default()), [11, 13]);
    assert_eq!(with_audio("", untagged()), [11]);
    assert_eq!(with_audio("", tags(&[tag], &[], false)), [13]);
    assert_eq!(with_audio("Архив", SearchFilters::default()), [11]);
    assert!(
        with_audio(
            "",
            SearchFilters {
                has_articles: Some(true),
                ..Default::default()
            }
        )
        .is_empty()
    );
    assert_eq!(
        with_audio(
            "",
            SearchFilters {
                has_articles: Some(false),
                ..Default::default()
            }
        ),
        [11, 13]
    );
}
