use std::fs;
use std::io::{Cursor, Read, Write};
use std::path::PathBuf;

use rolling_notes_core::storage::{
    ArticleImageMetadata, ArticlePreview, BackupFormat, BackupValidator, Error, NotesStore, Result,
};
use rusqlite::{Connection, params};
use serde_json::{Value, json};
use zip::write::SimpleFileOptions;
use zip::{CompressionMethod, ZipArchive, ZipWriter};

// Same nullable fields and minute-precision java.time strings as Android's legacy JSON test.
const LEGACY: &str = include_str!("fixtures/legacy.json");
const OLD: &str = "01df6559-f105-41ea-a541-d9eca40e930f";
const ENTRY: &str = "audio/01df6559-f105-41ea-a541-d9eca40e930f.m4a";
// The recording from the legacy Kotlin ZIP interop test has 10 AAC-LC frames at 44.1 kHz.
const MEDIA: &[u8] = include_bytes!("fixtures/mono-aac.m4a");
const DURATION_MS: i64 = 232;
struct Validator;

struct Pipe<'a>(&'a [u8]);

impl Read for Pipe<'_> {
    fn read(&mut self, buf: &mut [u8]) -> std::io::Result<usize> {
        let capacity = buf.len().min(1);
        self.0.read(&mut buf[..capacity])
    }
}
impl BackupValidator for Validator {
    fn validate_zone(&self, zone: &str) -> Result<()> {
        if matches!(zone, "UTC" | "Asia/Tokyo") {
            Ok(())
        } else {
            Err(Error::InvalidInput("unrecognized zone"))
        }
    }
}

struct Fixture {
    dir: tempfile::TempDir,
    audio: PathBuf,
    db: PathBuf,
    store: NotesStore,
}
impl Fixture {
    fn new() -> Self {
        let dir = tempfile::tempdir().unwrap();
        let audio = dir.path().join("audio");
        let db = dir.path().join("notes.db");
        let mut store = NotesStore::open_with_audio(&db, &audio).unwrap();
        store
            .import_backup(Pipe(LEGACY.as_bytes()), &Validator)
            .unwrap();
        Self {
            dir,
            audio,
            db,
            store,
        }
    }
    fn attach(&self) {
        let db = Connection::open(&self.db).unwrap();
        db.execute(
            "INSERT INTO audio(uuid,noteId,durationMs,waveform) VALUES (?1,12,?2,?3)",
            params![OLD, DURATION_MS, &[246u8; 64][..]],
        )
        .unwrap();
        fs::write(self.audio.join(format!("{OLD}.m4a")), MEDIA).unwrap();
    }
    fn recordings(&self) -> Vec<String> {
        fs::read_dir(&self.audio)
            .unwrap()
            .map(|e| e.unwrap().file_name().into_string().unwrap())
            .filter(|name| name.ends_with(".m4a"))
            .collect()
    }
}

fn archive(json: &Value, members: &[(&str, &[u8])]) -> Vec<u8> {
    // Stored entries let the corruption tests change payload bytes while preserving valid JSON and headers.
    let mut zip = ZipWriter::new(Cursor::new(Vec::new()));
    let options = SimpleFileOptions::default().compression_method(CompressionMethod::Stored);
    zip.start_file("notes.json", options).unwrap();
    serde_json::to_writer(&mut zip, json).unwrap();
    for (name, data) in members {
        zip.start_file(*name, options).unwrap();
        zip.write_all(data).unwrap();
    }
    zip.finish().unwrap().into_inner()
}
fn audio_manifest() -> Value {
    let mut json: Value = serde_json::from_str(LEGACY).unwrap();
    json["audio"] =
        json!([{"uuid":OLD,"noteId":12,"durationMs":DURATION_MS,"waveform":vec![246u8;64]}]);
    json
}

#[test]
fn import_invalidates_promotion_undo_when_restored_rows_reuse_ids() {
    let mut fixture = Fixture::new();
    let store = &mut fixture.store;
    let promotion = store.promote_child_note(12).unwrap().unwrap();
    let mut promoted = Vec::new();
    store
        .export_backup(&mut promoted, BackupFormat::Json)
        .unwrap();
    assert!(store.import_backup(&b"{}"[..], &Validator).is_err());
    store.undo_promotion(&promotion).unwrap();

    let promotion = store.promote_child_note(12).unwrap().unwrap();
    store
        .import_backup(promoted.as_slice(), &Validator)
        .unwrap();
    assert!(matches!(
        store.undo_promotion(&promotion),
        Err(Error::Conflict(_))
    ));
    assert_eq!(store.notes(7, None).unwrap().len(), 2);
}

#[test]
fn imports_legacy_children_first_and_exports_compact_v1() {
    let mut f = Fixture::new();
    let tree = f
        .store
        .search_notes(7, None, "распис", None)
        .unwrap()
        .trees
        .pop()
        .unwrap();
    assert_eq!(tree.note.id, 11);
    assert_eq!(tree.children[0].id, 12);
    let mut bytes = Vec::new();
    f.store
        .export_backup(&mut bytes, BackupFormat::Json)
        .unwrap();
    let text = String::from_utf8(bytes).unwrap();
    assert!(!text.contains(":null"));
    let json: Value = serde_json::from_str(&text).unwrap();
    assert_eq!(json["version"], 1);
    assert!(json.get("audio").is_none());
    assert_eq!(json["notes"][0]["id"], 11);
    assert_eq!(json["notes"][1]["createdZoneId"], "UTC");
    let before = f.store.notes(7, None).unwrap();
    f.store
        .import_backup(Cursor::new(text), &Validator)
        .unwrap();
    assert_eq!(f.store.notes(7, None).unwrap(), before);
}

#[test]
fn zip_export_and_restore_preserve_audio_and_remap_uuids() {
    let mut f = Fixture::new();
    f.attach();
    assert!(
        f.store
            .export_backup(Vec::new(), BackupFormat::Json)
            .is_err()
    );
    let mut bytes = Vec::new();
    f.store
        .export_backup(&mut bytes, BackupFormat::Zip)
        .unwrap();
    let mut zip = ZipArchive::new(Cursor::new(&bytes)).unwrap();
    assert_eq!(zip.len(), 2);
    let mut payload = Vec::new();
    zip.by_name(ENTRY)
        .unwrap()
        .read_to_end(&mut payload)
        .unwrap();
    assert_eq!(payload, MEDIA);
    let manifest: Value = serde_json::from_reader(zip.by_name("notes.json").unwrap()).unwrap();
    assert_eq!(manifest["audio"], audio_manifest()["audio"]);
    let path = f.dir.path().join("backup.zip");
    fs::write(&path, &bytes).unwrap();
    for from_file in [false, true] {
        if from_file {
            f.store.import_backup_file(&path, &Validator).unwrap();
        } else {
            f.store.import_backup(Pipe(&bytes), &Validator).unwrap();
        }
        let tree = f.store.notes(7, None).unwrap().pop().unwrap();
        let a = tree.children[0].audio.as_ref().unwrap();
        assert_ne!(a.uuid, OLD);
        assert_eq!(a.waveform, Some([246u8; 64]));
        assert_eq!(a.duration_ms, DURATION_MS);
        let name = format!("{}.m4a", a.uuid);
        assert_eq!(fs::read(f.audio.join(&name)).unwrap(), MEDIA);
        assert_eq!(f.recordings(), [name]);
    }
    f.store
        .import_backup(Cursor::new(LEGACY), &Validator)
        .unwrap();
    assert!(f.recordings().is_empty());
}

#[test]
fn invalid_archives_rollback_tables_fts_and_files() {
    let mut f = Fixture::new();
    f.attach();
    let snapshot = f.store.notes(7, None).unwrap();
    let mut wrong_duration = audio_manifest();
    wrong_duration["audio"][0]["durationMs"] = json!(5678);
    let mut bad_waveform = audio_manifest();
    bad_waveform["audio"][0]["waveform"] = json!([12]);
    let mut duplicate = archive(&audio_manifest(), &[(ENTRY, MEDIA), ("dummy.json", b"{}")]);
    for offset in 0..duplicate.len() - 10 {
        if &duplicate[offset..offset + 10] == b"dummy.json" {
            duplicate[offset..offset + 10].copy_from_slice(b"notes.json");
        }
    }
    let mut crc = archive(&audio_manifest(), &[(ENTRY, MEDIA)]);
    let offset = crc.windows(MEDIA.len()).position(|v| v == MEDIA).unwrap();
    crc[offset] ^= 1;
    let mut bad_manifest_crc = archive(&audio_manifest(), &[(ENTRY, MEDIA)]);
    let offset = bad_manifest_crc
        .windows(4)
        .position(|v| v == b"star")
        .unwrap();
    bad_manifest_crc[offset] = b'c';
    let mut truncated = archive(&audio_manifest(), &[(ENTRY, MEDIA)]);
    truncated.truncate(truncated.len() - 18);
    let mut invalid_id = audio_manifest();
    invalid_id["audio"][0]["uuid"] = json!("../outside");
    let mut cycle = audio_manifest();
    cycle["notes"][0]["parentId"] = json!(12);
    let mut bad_zone = audio_manifest();
    bad_zone["notes"][0]["createdZoneId"] = json!("Bogus/Zone");
    let mut duplicate_order = audio_manifest();
    let mut root = duplicate_order["notes"][1].clone();
    root["id"] = json!(14);
    duplicate_order["notes"].as_array_mut().unwrap().push(root);
    // Remove one byte from mdat and update its box length. The sample table in moov is intact.
    let mut short_media = MEDIA.to_vec();
    let mdat = short_media
        .windows(4)
        .position(|bytes| bytes == b"mdat")
        .unwrap()
        - 4;
    let size = u32::from_be_bytes(short_media[mdat..mdat + 4].try_into().unwrap());
    short_media.remove(mdat + size as usize - 1);
    short_media[mdat..mdat + 4].copy_from_slice(&(size - 1).to_be_bytes());

    let cases = [
        (
            "incomplete AAC payload",
            archive(&audio_manifest(), &[(ENTRY, &short_media)]),
        ),
        ("missing audio", archive(&audio_manifest(), &[])),
        (
            "unplayable",
            archive(&audio_manifest(), &[(ENTRY, b"junk")]),
        ),
        (
            "unexpected entry",
            archive(&audio_manifest(), &[(ENTRY, MEDIA), ("loose.bin", b"x")]),
        ),
        ("duration", archive(&wrong_duration, &[(ENTRY, MEDIA)])),
        ("waveform", archive(&bad_waveform, &[(ENTRY, MEDIA)])),
        ("duplicate manifest", duplicate),
        ("crc", crc),
        ("manifest crc", bad_manifest_crc),
        ("truncation", truncated),
        (
            "path traversal",
            archive(&invalid_id, &[("audio/../outside.m4a", MEDIA)]),
        ),
        ("cycle", archive(&cycle, &[(ENTRY, MEDIA)])),
        ("unknown zone", archive(&bad_zone, &[(ENTRY, MEDIA)])),
        ("unique order", archive(&duplicate_order, &[(ENTRY, MEDIA)])),
        (
            "json with audio",
            serde_json::to_vec(&audio_manifest()).unwrap(),
        ),
    ];
    for (name, bytes) in cases {
        assert!(
            f.store
                .import_backup(Cursor::new(bytes), &Validator)
                .is_err(),
            "{name}"
        );
        assert_eq!(f.store.notes(7, None).unwrap(), snapshot, "{name}");
        assert_eq!(
            f.store.search_notes(7, None, "распис", None).unwrap().trees,
            snapshot,
            "{name}"
        );
        assert_eq!(f.recordings(), [format!("{OLD}.m4a")], "{name}");
        assert_eq!(fs::read(f.audio.join(&f.recordings()[0])).unwrap(), MEDIA);
    }
}

#[test]
fn active_voice_draft_blocks_replacement_before_staging() {
    let mut f = Fixture::new();
    f.attach();
    Connection::open(&f.db)
        .unwrap()
        .execute(
            "INSERT INTO voice_drafts(uuid,groupId,day,createdAt,createdZoneId,intent)
         VALUES('draft',7,'2026-12-01','2026-12-01T10:00Z','UTC','Record')",
            [],
        )
        .unwrap();
    assert!(matches!(
        f.store.import_backup(
            Cursor::new(archive(&audio_manifest(), &[(ENTRY, MEDIA)])),
            &Validator
        ),
        Err(Error::Conflict(_))
    ));
    assert_eq!(f.recordings(), [format!("{OLD}.m4a")]);
}

#[test]
fn tag_catalog_and_links_round_trip_and_legacy_restore_clears_them() {
    for format in [BackupFormat::Json, BackupFormat::Zip] {
        let mut fixture = Fixture::new();
        if format == BackupFormat::Zip {
            fixture.attach();
        }
        let store = &mut fixture.store;
        let id = store.add_tag("Планы", 0x0506ab).unwrap();
        store.add_tag("Unused", 0xffffff).unwrap();
        store.set_note_tags(12, &[id], &[]).unwrap();
        let original = store.notes(7, None).unwrap();
        let mut bytes = vec![];
        store.export_backup(&mut bytes, format).unwrap();
        store.import_backup(LEGACY.as_bytes(), &Validator).unwrap();
        assert!(store.tags().unwrap().is_empty());
        store.import_backup(bytes.as_slice(), &Validator).unwrap();
        let restored = store.notes(7, None).unwrap();
        assert_eq!(restored[0].note, original[0].note);
        let child = &restored[0].children[0];
        assert_eq!(child.id, 12);
        assert_eq!(child.tags, original[0].children[0].tags);
        assert_eq!(child.audio.is_some(), format == BackupFormat::Zip);
        let tags = store.tags().unwrap();
        assert_eq!(tags.len(), 2);
        assert_eq!(tags[0].note_count, 0);
        assert_eq!(tags[1].note_count, 1);
        assert_eq!(tags[1].tag.color, 0x0506ab);
        if format == BackupFormat::Json {
            let mut json: Value = serde_json::from_slice(&bytes).unwrap();
            assert_eq!(json["version"], 2);
            json["noteTags"][0]["tagId"] = json!(999);
            let broken = serde_json::to_vec(&json).unwrap();
            assert!(store.import_backup(broken.as_slice(), &Validator).is_err());
            assert_eq!(store.notes(7, None).unwrap(), original);
        }
    }
}

#[test]
fn article_titles_follow_cache_changes_and_stay_out_of_backups_without_articles() {
    let mut f = Fixture::new();
    let dir = f.dir.path().join("articles");
    f.store.attach_articles(&dir).unwrap();
    let write = || {
        let uuid = uuid::Uuid::new_v4().to_string();
        let path = dir.join(&uuid);
        fs::create_dir(&path).unwrap();
        fs::write(path.join("article.html"), b"sample").unwrap();
        ArticlePreview {
            uuid,
            title: "SecretArticle".into(),
            url: "https://example.org".into(),
            size_bytes: 6,
            had_download_errors: true,
        }
    };
    let article = write();
    f.store
        .save_article(12, "Расписание", None, &article, &[])
        .unwrap();
    let tree = f.store.notes(7, None).unwrap().pop().unwrap();
    assert_eq!(tree.children[0].articles, std::slice::from_ref(&article));
    let hits = |store: &NotesStore, query| {
        store
            .search_notes(7, None, query, None)
            .unwrap()
            .matched_ids
    };
    assert_eq!(hits(&f.store, "secret"), [12]);
    assert!(hits(&f.store, "sample").is_empty());
    let mut updated = write();
    updated.title = "Updated".into();
    updated.had_download_errors = false;
    assert!(
        f.store
            .save_article(12, "stale", Some(&article.uuid), &updated, &[])
            .is_err()
    );
    assert!(dir.join(&article.uuid).exists());
    assert!(f.store.article_previews(12).unwrap()[0].had_download_errors);
    assert!(hits(&f.store, "updated").is_empty());
    f.store
        .save_article(12, "Расписание", Some(&article.uuid), &updated, &[])
        .unwrap();
    assert!(!dir.join(&article.uuid).exists());
    assert!(!f.store.article_previews(12).unwrap()[0].had_download_errors);
    assert!(hits(&f.store, "secret").is_empty());
    assert_eq!(hits(&f.store, "updated"), [12]);
    let mut json = vec![];
    f.store
        .export_backup(&mut json, BackupFormat::Json)
        .unwrap();
    assert!(!String::from_utf8_lossy(&json).contains("Updated"));
    let mut zip = vec![];
    f.store.export_backup(&mut zip, BackupFormat::Zip).unwrap();
    assert_eq!(ZipArchive::new(Cursor::new(zip)).unwrap().len(), 1);
    let broken = LEGACY.replace("Asia/Tokyo", "Invalid/Zone");
    assert!(
        f.store
            .import_backup(broken.as_bytes(), &Validator)
            .is_err()
    );
    assert_eq!(
        f.store.article_previews(12).unwrap(),
        std::slice::from_ref(&updated)
    );
    assert!(dir.join(&updated.uuid).exists());
    f.store.import_backup(&json[..], &Validator).unwrap();
    assert!(f.store.article_previews(12).unwrap().is_empty());
    assert!(hits(&f.store, "updated").is_empty());
    assert!(!dir.join(&updated.uuid).exists());
    let article = write();
    f.store
        .save_article(12, "Расписание", None, &article, &[])
        .unwrap();
    let root = write();
    f.store
        .save_article(11, "Поездка", None, &root, &[])
        .unwrap();
    assert_eq!(hits(&f.store, "secret"), [11, 12]);
    f.store
        .delete_articles(std::slice::from_ref(&root.uuid))
        .unwrap();
    assert!(!dir.join(&root.uuid).exists());
    assert_eq!(hits(&f.store, "secret"), [12]);
    assert!(dir.join(&article.uuid).exists());
    f.store.delete_note(11).unwrap();
    assert!(!dir.join(&article.uuid).exists());
}

#[test]
fn zip_round_trips_articles_and_sparse_images_with_or_without_audio() {
    let mut f = Fixture::new();
    let dir = f.dir.path().join("articles");
    f.store.attach_articles(&dir).unwrap();
    assert!(!f.store.has_articles().unwrap());
    let html = r#"<p>Story<img src="images/0" alt=""><img src="images/254" alt="Photo"></p>"#;
    let image = b"fixture image";
    let hashes = [ArticleImageMetadata {
        index: 254,
        url_hash: Some("a".repeat(64)),
        original_hash: "b".repeat(64),
        compressed_hash: Some("c".repeat(64)),
        etag: Some(r#""v1""#.into()),
        last_modified: None,
    }];
    for (id, text) in [(12, "Расписание"), (11, "Поездка")] {
        let uuid = uuid::Uuid::new_v4().to_string();
        let path = dir.join(&uuid);
        fs::create_dir(&path).unwrap();
        fs::write(path.join("article.html"), html).unwrap();
        fs::write(path.join("254"), image).unwrap();
        let article = ArticlePreview {
            uuid,
            title: text.into(),
            url: "https://example.org/news".into(),
            size_bytes: (html.len() + image.len()) as i64,
            had_download_errors: false,
        };
        f.store
            .save_article(id, text, None, &article, &hashes)
            .unwrap();
    }
    assert!(f.store.has_articles().unwrap());
    for with_audio in [false, true] {
        if with_audio {
            f.attach();
        }
        let before = f.store.notes(7, None).unwrap().pop().unwrap();
        let mut bytes = vec![];
        f.store
            .export_backup(&mut bytes, BackupFormat::ZipWithArticles)
            .unwrap();
        let mut zip = ZipArchive::new(Cursor::new(&bytes)).unwrap();
        let manifest: Value = serde_json::from_reader(zip.by_name("notes.json").unwrap()).unwrap();
        assert_eq!(manifest["version"], 4);
        assert_eq!(manifest["articles"][0]["images"], json!([254]));
        assert_eq!(zip.len(), 5 + usize::from(with_audio));
        f.store.import_backup(Pipe(&bytes), &Validator).unwrap();
        let after = f.store.notes(7, None).unwrap().pop().unwrap();
        assert_eq!(after.children[0].audio.is_some(), with_audio);
        for (old, new) in [
            (&before.note, &after.note),
            (&before.children[0], &after.children[0]),
        ] {
            let old = &old.articles[0];
            let new = &new.articles[0];
            assert_ne!(old.uuid, new.uuid);
            assert!(!dir.join(&old.uuid).exists());
            assert_eq!(new.title, old.title);
            assert_eq!(new.url, old.url);
            assert_eq!(new.size_bytes, old.size_bytes);
            assert_eq!(f.store.article_image_metadata(&new.uuid).unwrap(), hashes);
            let path = dir.join(&new.uuid);
            assert_eq!(fs::read_to_string(path.join("article.html")).unwrap(), html);
            assert_eq!(fs::read(path.join("254")).unwrap(), image);
            assert!(!path.join("0").exists());
        }
    }
    // A missing file must not silently produce a partial backup or block an audio-only one.
    let article = f.store.article_previews(12).unwrap().pop().unwrap();
    fs::remove_file(dir.join(article.uuid).join("254")).unwrap();
    assert!(
        f.store
            .export_backup(Vec::new(), BackupFormat::ZipWithArticles)
            .is_err()
    );
    let mut audio_only = vec![];
    f.store
        .export_backup(&mut audio_only, BackupFormat::Zip)
        .unwrap();
    f.store.import_backup(&audio_only[..], &Validator).unwrap();
    assert!(!f.store.has_articles().unwrap());
    assert!(f.store.has_audio().unwrap());
}

#[test]
fn invalid_articles_roll_back_restored_notes_audio_and_files() {
    let mut f = Fixture::new();
    let dir = f.dir.path().join("articles");
    f.store.attach_articles(&dir).unwrap();
    let path = dir.join(OLD);
    fs::create_dir(&path).unwrap();
    fs::write(path.join("article.html"), "original").unwrap();
    f.store
        .save_article(
            12,
            "Расписание",
            None,
            &ArticlePreview {
                uuid: OLD.into(),
                url: "https://example.org/".into(),
                title: "Original".into(),
                size_bytes: 8,
                had_download_errors: false,
            },
            &[],
        )
        .unwrap();
    let before = f.store.notes(7, None).unwrap();
    let mut json = audio_manifest();
    json["version"] = json!(3);
    json["notes"][0]["text"] = json!("Replacement");
    let page = format!("articles/{OLD}/article.html");
    let image = format!("articles/{OLD}/1");
    for (id, html, images) in [
        (999, "new", vec![1]),
        (12, "<script>alert(1)</script>", vec![1]),
        (12, "new", vec![1, 2]),
        (12, "new", vec![1, 1]),
    ] {
        json["articles"] = json!([{
            "uuid":OLD, "noteId":id, "url":"https://example.org/", "title":"Replacement",
            "sizeBytes":html.len() + 1, "images":images,
        }]);
        let bytes = archive(
            &json,
            &[(ENTRY, MEDIA), (&page, html.as_bytes()), (&image, b"x")],
        );
        assert!(f.store.import_backup(&bytes[..], &Validator).is_err());
        assert_eq!(f.store.notes(7, None).unwrap(), before);
        assert_eq!(
            fs::read_to_string(path.join("article.html")).unwrap(),
            "original"
        );
        assert_eq!(
            fs::read_dir(&dir)
                .unwrap()
                .flatten()
                .filter(|e| e.path().is_dir())
                .count(),
            1
        );
        assert!(f.recordings().is_empty());
    }
}
