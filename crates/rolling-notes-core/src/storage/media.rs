use super::{Error, NotesStore, Result};
use std::fs::{File, OpenOptions, TryLockError};
use std::path::{Path, PathBuf};
use std::sync::Arc;
use uuid::Uuid;

pub(super) struct AudioDirectory {
    path: PathBuf,
    // Keep ownership across transactions, including after a restore commits but before cleanup.
    // Closing the handle releases the OS lock, even on process termination.
    _lock: File,
    epoch: Arc<()>,
}

impl NotesStore {
    /// Opens a database and its dedicated directory of recordings (Android: filesDir/audio).
    /// Use the same directory on every open. Only one media owner may be active at a time.
    /// On startup, remove leftover recording files that belong to neither a draft nor an attachment.
    pub fn open_with_audio(db: impl AsRef<Path>, directory: impl AsRef<Path>) -> Result<Self> {
        std::fs::create_dir_all(&directory)?;
        let path = directory.as_ref().canonicalize()?;
        // Never unlink the lock file: another process can already be opening that inode.
        let lock = OpenOptions::new()
            .read(true)
            .write(true)
            .create(true)
            .truncate(false)
            .open(path.join(".rolling-notes.lock"))?;
        match lock.try_lock() {
            Ok(()) => (),
            Err(TryLockError::WouldBlock) => {
                return Err(Error::Conflict("recording directory is already in use"));
            }
            Err(TryLockError::Error(e)) => return Err(e.into()),
        }
        let mut store = Self::open(db)?;
        store.media = Some(AudioDirectory {
            path,
            _lock: lock,
            epoch: Arc::new(()),
        });
        store.collect_orphan_audio()?;
        Ok(store)
    }

    fn audio_directory(&self) -> Result<&AudioDirectory> {
        self.media.as_ref().ok_or(Error::Conflict(
            "open the store with its recording directory",
        ))
    }

    pub(super) fn audio_dir(&self) -> Result<&Path> {
        Ok(&self.audio_directory()?.path)
    }

    pub(super) fn media_epoch(&self) -> Result<Arc<()>> {
        Ok(self.audio_directory()?.epoch.clone())
    }

    pub(super) fn renew_media_epoch(&mut self) {
        if let Some(media) = &mut self.media {
            media.epoch = Arc::new(());
        }
    }

    pub(super) fn cleanup_after_commit(&mut self) {
        // A player can still have a deleted recording open. The logical operation succeeded;
        // opening the media store again retries any unlinks that failed.
        if self.media.is_some() {
            let _ = self.collect_orphan_audio();
        }
    }
}

pub(super) fn audio_path(dir: &Path, uuid: &str, extension: &str) -> Result<PathBuf> {
    if Uuid::try_parse(uuid).is_ok_and(|id| id.hyphenated().to_string() == uuid) {
        Ok(dir.join(format!("{uuid}.{extension}")))
    } else {
        Err(Error::InvalidInput("expected a canonical recording UUID"))
    }
}

// Persist new directory entries before committing SQLite rows that reference them.
pub(super) fn sync_audio_dir(dir: &Path) -> Result<()> {
    #[cfg(unix)]
    File::open(dir)?.sync_all()?;
    #[cfg(not(unix))]
    let _ = dir;
    Ok(())
}
