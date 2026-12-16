use std::time::Duration;

use rusqlite::{Connection, TransactionBehavior};

use super::{Error, Result};

const SCHEMA_VERSION: i64 = 6;
const SCHEMA_IDENTITIES: [&str; 6] = [
    "e9921e1c464333c66bf38e5f0fd5b9b9",
    "1de953eb18ed699fa1016f59d91651df",
    "584b7af34bf2abd4e25c9533a3c7f007",
    "dfa83b0c5635fa6ab0b1b596f8e75cac",
    "rolling-notes-v5",
    "rolling-notes-v6",
];
// The second identity accepted by the v4 RoomOpenDelegate.
const LEGACY_V4_HASH: &str = "2707c34dca808f65dffddfe8a7acbcc8";

pub(super) fn initialize(connection: &mut Connection) -> Result<()> {
    connection.busy_timeout(Duration::from_secs(5))?;
    connection.pragma_update(None, "foreign_keys", true)?;

    // Serialize the version check with the migration, even when two clients first open the file.
    let tx = connection.transaction_with_behavior(TransactionBehavior::Immediate)?;
    let version: i64 = tx.pragma_query_value(None, "user_version", |row| row.get(0))?;
    if !(0..=SCHEMA_VERSION).contains(&version) {
        return Err(Error::UnsupportedVersion(version));
    }
    if version == 0 {
        let nonempty: bool =
            tx.query_row("SELECT EXISTS(SELECT 1 FROM sqlite_schema)", [], |row| {
                row.get(0)
            })?;
        if nonempty {
            return Err(Error::InvalidInput("unversioned database is not empty"));
        }
        tx.execute_batch(CREATE_NOTES)?;
        tx.execute(
            "INSERT INTO note_groups (name, iconKey, sortOrder) VALUES (NULL, 'user', 1)",
            [],
        )?;
        tx.execute_batch(
            "CREATE TABLE room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT)",
        )?;
    } else {
        let identity: Option<String> = tx.query_row(
            "SELECT (SELECT identity_hash FROM room_master_table WHERE id = 42)",
            [],
            |row| row.get(0),
        )?;
        if identity.as_deref() != Some(SCHEMA_IDENTITIES[version as usize - 1])
            && !(version == 4 && identity.as_deref() == Some(LEGACY_V4_HASH))
        {
            return Err(Error::InvalidInput("unexpected schema identity"));
        }
    }

    if version < 3 {
        tx.execute_batch(ADD_AUDIO)?;
    }
    if version < 4 {
        tx.execute_batch("ALTER TABLE audio ADD COLUMN waveform BLOB")?;
    }
    if version < 5 {
        tx.execute_batch(ADD_TAGS)?;
    }
    if version < 6 {
        tx.execute_batch(ADD_SUBSTRING_SEARCH)?;
        tx.execute(
            "INSERT OR REPLACE INTO room_master_table (id, identity_hash) VALUES (42, ?1)",
            [SCHEMA_IDENTITIES[SCHEMA_VERSION as usize - 1]],
        )?;
        tx.pragma_update(None, "user_version", SCHEMA_VERSION)?;
    }
    // Use SQLite's Unicode word folding for the query and for terms too short for trigrams.
    tx.execute_batch(
        "CREATE VIRTUAL TABLE temp.search_words USING fts3tokenize(unicode61, 'remove_diacritics=2')",
    )?;
    tx.commit()?;
    Ok(())
}

const CREATE_NOTES: &str = "
    CREATE TABLE note_groups (
        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
        name TEXT,
        iconKey TEXT NOT NULL,
        sortOrder INTEGER NOT NULL
    );
    CREATE TABLE notes (
        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
        text TEXT NOT NULL,
        createdAt TEXT NOT NULL,
        createdZoneId TEXT NOT NULL,
        updatedAt TEXT,
        updatedZoneId TEXT,
        groupId INTEGER REFERENCES note_groups(id) ON DELETE RESTRICT,
        parentId INTEGER REFERENCES notes(id) ON DELETE CASCADE,
        day TEXT,
        sortOrder INTEGER NOT NULL
    );
    CREATE UNIQUE INDEX index_notes_groupId_day_sortOrder ON notes (groupId, day, sortOrder);
    CREATE UNIQUE INDEX index_notes_parentId_sortOrder ON notes (parentId, sortOrder);
";

const ADD_SUBSTRING_SEARCH: &str = "
    DROP TRIGGER IF EXISTS room_fts_content_sync_notes_fts_BEFORE_UPDATE;
    DROP TRIGGER IF EXISTS room_fts_content_sync_notes_fts_BEFORE_DELETE;
    DROP TRIGGER IF EXISTS room_fts_content_sync_notes_fts_AFTER_UPDATE;
    DROP TRIGGER IF EXISTS room_fts_content_sync_notes_fts_AFTER_INSERT;
    DROP TABLE IF EXISTS notes_fts;

    CREATE VIRTUAL TABLE notes_fts USING fts5(
        text, tokenize='trigram remove_diacritics 1', content=notes
    );
    INSERT INTO notes_fts(notes_fts) VALUES ('rebuild');
    CREATE TRIGGER notes_fts_delete AFTER DELETE ON notes BEGIN
        INSERT INTO notes_fts(notes_fts, rowid, text) VALUES ('delete', OLD.id, OLD.text);
    END;
    CREATE TRIGGER notes_fts_update AFTER UPDATE ON notes
    WHEN OLD.text != NEW.text OR OLD.id != NEW.id BEGIN
        INSERT INTO notes_fts(notes_fts, rowid, text) VALUES ('delete', OLD.id, OLD.text);
        INSERT INTO notes_fts(rowid, text) VALUES (NEW.id, NEW.text);
    END;
    CREATE TRIGGER notes_fts_insert AFTER INSERT ON notes BEGIN
        INSERT INTO notes_fts(rowid, text) VALUES (NEW.id, NEW.text);
    END;
";

const ADD_AUDIO: &str = "
    CREATE TABLE audio (
        uuid TEXT PRIMARY KEY NOT NULL,
        noteId INTEGER NOT NULL REFERENCES notes(id) ON DELETE CASCADE,
        durationMs INTEGER NOT NULL
    );
    CREATE UNIQUE INDEX index_audio_noteId ON audio (noteId);
    CREATE TABLE voice_drafts (
        uuid TEXT PRIMARY KEY NOT NULL,
        groupId INTEGER NOT NULL REFERENCES note_groups(id) ON DELETE RESTRICT,
        day TEXT NOT NULL,
        parentId INTEGER REFERENCES notes(id) ON DELETE RESTRICT,
        createdAt TEXT NOT NULL,
        createdZoneId TEXT NOT NULL,
        intent TEXT NOT NULL
    );
    CREATE INDEX index_voice_drafts_groupId ON voice_drafts (groupId);
    CREATE INDEX index_voice_drafts_parentId ON voice_drafts (parentId);
";

const ADD_TAGS: &str = "
    CREATE TABLE tags (
        id INTEGER PRIMARY KEY AUTOINCREMENT CHECK(id > 0),
        name TEXT NOT NULL,
        normalizedName TEXT NOT NULL UNIQUE,
        color INTEGER NOT NULL CHECK(color BETWEEN 0 AND 16777215)
    );
    CREATE TABLE note_tags (
        noteId INTEGER NOT NULL REFERENCES notes(id) ON DELETE CASCADE,
        tagId INTEGER NOT NULL REFERENCES tags(id) ON DELETE CASCADE,
        PRIMARY KEY (noteId, tagId)
    ) WITHOUT ROWID;
    CREATE INDEX index_note_tags_tagId ON note_tags(tagId);

    CREATE TABLE group_tags (
        groupId INTEGER NOT NULL REFERENCES note_groups(id) ON DELETE CASCADE,
        tagId INTEGER NOT NULL REFERENCES tags(id) ON DELETE CASCADE,
        PRIMARY KEY (groupId, tagId)
    ) WITHOUT ROWID;
    CREATE INDEX index_group_tags_tagId ON group_tags(tagId);
";
