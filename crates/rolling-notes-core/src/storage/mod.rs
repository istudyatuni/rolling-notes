//! Local SQLite storage compatible with the Android Room database.

mod groups;
mod notes;
mod read;
mod schema;
mod timestamp;

use rusqlite::Connection;
use std::path::Path;

pub use groups::GroupDeletionResult;
pub use notes::NotePromotion;
pub use read::{Group, Note, NoteTree, VoiceAttachment};
pub use timestamp::Timestamp;
use timestamp::validate_day;

#[derive(Debug, thiserror::Error)]
pub enum Error {
    #[error("{0}")]
    InvalidInput(&'static str),
    #[error("{0}")]
    Conflict(&'static str),
    #[error("unsupported database version {0}")]
    UnsupportedVersion(i64),
    #[error(transparent)]
    Sql(#[from] rusqlite::Error),
}

pub type Result<T> = std::result::Result<T, Error>;

pub struct NotesStore {
    connection: Connection,
}

impl NotesStore {
    /// Opens a database, upgrading a supported earlier Room schema in place.
    pub fn open(path: impl AsRef<Path>) -> Result<Self> {
        Self::initialize(Connection::open(path)?)
    }

    pub fn in_memory() -> Result<Self> {
        Self::initialize(Connection::open_in_memory()?)
    }

    fn initialize(mut connection: Connection) -> Result<Self> {
        schema::initialize(&mut connection)?;
        Ok(Self { connection })
    }
}

fn trim_text(value: &str) -> &str {
    // Kotlin's Char.isWhitespace includes the Java separator controls, and excludes NEL.
    value.trim_matches(|c: char| {
        (c.is_whitespace() && c != '\u{85}') || ('\u{1c}'..='\u{1f}').contains(&c)
    })
}
