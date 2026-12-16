use std::path::Path;

use rolling_notes_core::markdown::format_day_markdown;
use rolling_notes_core::storage::NotesStore;
use rusqlite::Connection;
use serde_json::Value;
use tempfile::tempdir;

#[test]
fn desktop_client_can_promote_undo_and_export_a_room_subnote() {
    let dir = tempdir().unwrap();
    let file = dir.path().join("archive.db");
    let db = room_database(&file, 2);
    db.execute_batch(
        "
        INSERT INTO note_groups(id, name, iconKey, sortOrder) VALUES (9, 'Дневник', 'star', 1);
        INSERT INTO notes(id, text, createdAt, createdZoneId, groupId, day, sortOrder)
            VALUES (11, 'Поездка', '2026-11-25T23:59:00Z', 'UTC', 9, '2026-11-25', 1);
        INSERT INTO notes(id, text, createdAt, createdZoneId, parentId, sortOrder)
            VALUES (12, 'Расписание', '2026-11-26T08:59:00+09:00', 'Asia/Tokyo', 11, 3);
    ",
    )
    .unwrap();
    drop(db);

    let mut store = NotesStore::open(&file).unwrap();
    let before = store.notes(9, None).unwrap();
    let hit = store.search_notes(9, None, "распис", None).unwrap().trees;
    let id = hit[0].children[0].id;
    let promotion = store.promote_child_note(id).unwrap().unwrap();
    assert_eq!(store.notes(9, None).unwrap()[0].note.id, id);
    store.undo_promotion(&promotion).unwrap();
    drop(store);
    let restored = NotesStore::open(file)
        .unwrap()
        .notes(9, Some("2026-11-25"))
        .unwrap();
    assert_eq!(restored, before);
    let export = format_day_markdown(
        None,
        "Дневник".into(),
        restored.into_iter().map(Into::into).collect(),
        Default::default(),
        None,
    );
    assert_eq!(
        export.text,
        "---\ndate: 2026-11-25\ngroup: \"Дневник\"\n---\n\nПоездка\n\n- Расписание\n"
    );
}

// Build each fixture from Room's checked-in schema, independently of the Rust migrations.
fn room_database(path: &Path, version: i64) -> Connection {
    let schema = Path::new(env!("CARGO_MANIFEST_DIR"))
        .join("../../app/schemas/io.github.istudyatuni.notes.data.NotesDatabase")
        .join(format!("{version}.json"));
    let json: Value = serde_json::from_slice(&std::fs::read(schema).unwrap()).unwrap();
    let schema = &json["database"];
    let db = Connection::open(path).unwrap();
    for entity in schema["entities"].as_array().unwrap() {
        let table = entity["tableName"].as_str().unwrap();
        let create = |sql: &Value| {
            db.execute_batch(&sql.as_str().unwrap().replace("${TABLE_NAME}", table))
                .unwrap();
        };
        create(&entity["createSql"]);
        if let Some(indices) = entity["indices"].as_array() {
            for index in indices {
                create(&index["createSql"]);
            }
        }
        if let Some(triggers) = entity["contentSyncTriggers"].as_array() {
            for trigger in triggers {
                create(trigger);
            }
        }
    }
    for sql in schema["setupQueries"].as_array().unwrap() {
        db.execute_batch(sql.as_str().unwrap()).unwrap();
    }
    db.pragma_update(None, "user_version", version).unwrap();
    db
}

fn matches(db: &Connection, term: &str) -> Vec<i64> {
    db.prepare("SELECT rowid FROM notes_fts WHERE notes_fts MATCH ?1 ORDER BY rowid")
        .unwrap()
        .query_map([term], |r| r.get(0))
        .unwrap()
        .collect::<Result<_, _>>()
        .unwrap()
}

// PRAGMA results describe columns, constraints and indices independently of SQL formatting.
fn rows(db: &Connection, sql: &str) -> Vec<Vec<rusqlite::types::Value>> {
    let mut statement = db.prepare(sql).unwrap();
    let columns = statement.column_count();
    statement
        .query_map([], |row| (0..columns).map(|i| row.get(i)).collect())
        .unwrap()
        .collect::<Result<_, _>>()
        .unwrap()
}

#[test]
fn creates_and_reopens_a_v6_database_preserving_room_tables() {
    let dir = tempdir().unwrap();
    let file = dir.path().join("notes.db");
    drop(NotesStore::open(&file).unwrap());
    drop(NotesStore::open(&file).unwrap());
    let db = Connection::open(file).unwrap();
    let reference = room_database(Path::new(":memory:"), 4);
    for table in ["note_groups", "notes", "notes_fts", "audio", "voice_drafts"] {
        for pragma in ["table_info", "foreign_key_list", "index_list"] {
            let sql = format!("PRAGMA {pragma}({table})");
            assert_eq!(rows(&db, &sql), rows(&reference, &sql), "{sql}");
        }
    }
    let indices = "SELECT m.name, i.seqno, i.name FROM sqlite_schema m, pragma_index_info(m.name) i
        WHERE m.type='index' AND m.tbl_name NOT IN ('tags','note_tags','group_tags')
            AND m.tbl_name NOT GLOB 'notes_fts_*' ORDER BY m.name, i.seqno";
    assert_eq!(rows(&db, indices), rows(&reference, indices));
    let groups: i64 = db
        .query_row(
            "SELECT count(*) FROM note_groups WHERE name IS NULL AND iconKey='user' AND sortOrder=1",
            [],
            |r| r.get(0),
        )
        .unwrap();
    assert_eq!(groups, 1);
    let version: i64 = db
        .pragma_query_value(None, "user_version", |r| r.get(0))
        .unwrap();
    assert_eq!(version, 6);
    let hash: String = db
        .query_row(
            "SELECT identity_hash FROM room_master_table WHERE id=42",
            [],
            |r| r.get(0),
        )
        .unwrap();
    assert_eq!(hash, "rolling-notes-v6");
}

#[test]
fn tags_can_belong_to_zero_or_more_groups_after_migration() {
    let dir = tempdir().unwrap();
    let file = dir.path().join("notes.db");
    let db = room_database(&file, 4);
    let mut store = NotesStore::open(&file).unwrap();
    let first = store.add_group("First", "star").unwrap();
    let second = store.add_group("Second", "star").unwrap();
    let tag = store.add_tag("Shared", 0).unwrap();
    let other = store.add_tag("Other", 0).unwrap();
    let links = || rows(&db, "SELECT groupId, tagId FROM group_tags");
    assert!(links().is_empty());

    let insert = "INSERT INTO group_tags(groupId, tagId) VALUES (?1, ?2)";
    db.execute(insert, [first, tag]).unwrap();
    db.execute(insert, [second, tag]).unwrap();
    db.execute(insert, [second, other]).unwrap();
    assert!(db.execute(insert, [first, tag]).is_err());
    assert_eq!(links().len(), 3);

    store.delete_group(first).unwrap();
    assert_eq!(links().len(), 2);
    assert_eq!(store.tags().unwrap().len(), 2);
    store.delete_tag(tag).unwrap();
    assert_eq!(links(), vec![vec![second.into(), other.into()]]);
}

#[test]
fn upgrades_all_room_versions_preserving_subnotes_audio_and_search() {
    let dir = tempdir().unwrap();
    for version in 1..=4 {
        let file = dir.path().join(format!("v{version}.db"));
        let db = room_database(&file, version);
        db.execute_batch("
            INSERT INTO note_groups(id, name, iconKey, sortOrder) VALUES (9, 'Archive', 'star', 3);
            INSERT INTO notes(id, text, createdAt, createdZoneId, groupId, day, sortOrder)
                VALUES (11, 'Parent', '2026-11-26T23:59:00+09:00', 'Asia/Tokyo', 9, '2026-11-25', 31);
            INSERT INTO notes(id, text, createdAt, createdZoneId, parentId, sortOrder)
                VALUES (12, 'Старая заметка', '2026-11-27T00:01:00+09:00', 'Asia/Tokyo', 11, 42);
        ").unwrap();
        if version >= 3 {
            db.execute_batch("
                INSERT INTO audio(uuid,noteId,durationMs) VALUES ('voice',12,232);
                INSERT INTO voice_drafts(uuid,groupId,day,parentId,createdAt,createdZoneId,intent)
                    VALUES ('draft',9,'2026-11-25',11,'2026-11-26T23:59:00+09:00','Asia/Tokyo','Save');
            ").unwrap();
        }
        if version == 4 {
            db.execute_batch("UPDATE audio SET waveform=X'00FF'")
                .unwrap();
        }
        drop(db);
        let store = NotesStore::open(&file).unwrap();
        assert!(store.tags().unwrap().is_empty());
        drop(store);

        let db = Connection::open(file).unwrap();
        db.pragma_update(None, "foreign_keys", true).unwrap();
        let error = db
            .execute("DELETE FROM note_groups WHERE id=9", [])
            .unwrap_err();
        assert_eq!(
            error.sqlite_error_code(),
            Some(rusqlite::ErrorCode::ConstraintViolation)
        );
        assert_eq!(matches(&db, "ТАРА"), vec![12]);
        let original: bool = db.query_row("SELECT EXISTS(SELECT 1 FROM notes WHERE id=11 AND groupId=9
            AND day='2026-11-25' AND createdZoneId='Asia/Tokyo' AND createdAt='2026-11-26T23:59:00+09:00'
            AND sortOrder=31)", [], |r| r.get(0)).unwrap();
        assert!(original);
        if version < 3 {
            db.execute_batch("INSERT INTO audio(uuid,noteId,durationMs) VALUES ('voice',12,232)")
                .unwrap();
        }
        let audio: (i64, Option<Vec<u8>>) = db
            .query_row(
                "SELECT durationMs,waveform FROM audio WHERE noteId=12",
                [],
                |r| Ok((r.get(0)?, r.get(1)?)),
            )
            .unwrap();
        assert_eq!(audio, (232, (version == 4).then(|| vec![0, 255])));
        db.execute_batch("UPDATE notes SET text='Новая заметка' WHERE id=12")
            .unwrap();
        assert!(matches(&db, "тара").is_empty());
        assert_eq!(matches(&db, "овая"), vec![12]);
        if version >= 3 {
            assert!(db.execute("DELETE FROM notes WHERE id=11", []).is_err());
            assert_eq!(
                db.execute(
                    "DELETE FROM voice_drafts WHERE uuid='draft' AND intent='Save'",
                    []
                )
                .unwrap(),
                1
            );
        }
        db.execute_batch("DELETE FROM notes WHERE id=11").unwrap();
        assert!(matches(&db, "заметка").is_empty());
        assert!(
            db.query_row("SELECT NOT EXISTS(SELECT 1 FROM audio)", [], |r| r
                .get::<_, bool>(0))
                .unwrap()
        );
    }
}

#[test]
fn rejects_future_or_unrecognized_databases_and_rolls_back_partial_migrations() {
    let dir = tempdir().unwrap();
    let future = dir.path().join("future.db");
    let db = room_database(&future, 4);
    db.pragma_update(None, "user_version", 7).unwrap();
    assert!(NotesStore::open(&future).is_err());
    assert_eq!(
        db.pragma_query_value(None, "user_version", |r| r.get::<_, i64>(0))
            .unwrap(),
        7
    );

    let invalid = dir.path().join("unrecognized.db");
    let db = Connection::open(&invalid).unwrap();
    db.execute_batch("CREATE TABLE unrelated(a)").unwrap();
    assert!(NotesStore::open(&invalid).is_err());
    assert!(
        db.query_row(
            "SELECT NOT EXISTS(SELECT 1 FROM sqlite_schema WHERE name='notes')",
            [],
            |r| r.get::<_, bool>(0)
        )
        .unwrap()
    );

    let partial = dir.path().join("partial.db");
    let db = room_database(&partial, 1);
    db.execute_batch("CREATE TABLE audio(unexpected)").unwrap();
    assert!(NotesStore::open(&partial).is_err());
    assert_eq!(
        db.pragma_query_value(None, "user_version", |r| r.get::<_, i64>(0))
            .unwrap(),
        1
    );
    assert!(
        db.query_row(
            "SELECT NOT EXISTS(SELECT 1 FROM sqlite_schema WHERE name='notes_fts')",
            [],
            |r| r.get::<_, bool>(0)
        )
        .unwrap()
    );
}
