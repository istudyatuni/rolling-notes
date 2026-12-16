//! Local SQLite storage compatible with the Android Room database.

mod articles;
mod audio_deletion;
mod backup;
mod groups;
mod highlights;
mod media;
mod notes;
mod read;
mod schema;
mod tags;
mod timestamp;
mod voice;

use rusqlite::Connection;
use std::path::Path;
use std::sync::Arc;

pub use articles::{ArticleImageMetadata, ArticlePreview, SavedArticle};
pub use audio_deletion::AudioDeletion;
pub use backup::{BackupFormat, BackupValidator};
pub use groups::GroupDeletionResult;
pub use highlights::{NoteHighlights, TextMatch};
use media::{AudioDirectory, audio_path, sync_media_dir};
pub use notes::NotePromotion;
pub use read::{Group, Note, NoteTree, SearchFilters, SearchResult, TagFilter, VoiceAttachment};
pub use tags::{NewTag, Tag, TagUsage};
pub use timestamp::Timestamp;
use timestamp::validate_day;
pub use voice::{DraftIntent, InterruptedRecording, VoiceDraft, VoicePaths};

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
    #[error(transparent)]
    Io(#[from] std::io::Error),
    #[error(transparent)]
    Mp4(#[from] mp4::Error),
    #[error(transparent)]
    Json(#[from] serde_json::Error),
    #[error(transparent)]
    Zip(#[from] zip::result::ZipError),
}

pub type Result<T> = std::result::Result<T, Error>;

pub struct NotesStore {
    connection: Connection,
    media: Option<AudioDirectory>,
    articles: Option<std::path::PathBuf>,
    // Undo handles belong to this database snapshot. Restoring a backup can reuse note IDs.
    epoch: Arc<()>,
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
        Ok(Self {
            connection,
            media: None,
            articles: None,
            epoch: Arc::new(()),
        })
    }
}

fn trim_text(value: &str) -> &str {
    // Kotlin's Char.isWhitespace includes the Java separator controls, and excludes NEL.
    value.trim_matches(|c: char| {
        (c.is_whitespace() && c != '\u{85}') || ('\u{1c}'..='\u{1f}').contains(&c)
    })
}
