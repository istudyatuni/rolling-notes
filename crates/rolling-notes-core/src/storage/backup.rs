//! Compact JSON or ZIP with recordings and optional offline articles.
mod articles;
mod manifest;

use std::collections::HashSet;
use std::fs::File;
use std::io::{self, BufReader, Read, Seek, Write};
use std::path::Path;
use std::sync::Arc;

use rusqlite::TransactionBehavior;
use tempfile::{TempDir, TempPath};
use uuid::Uuid;
use zip::write::SimpleFileOptions;
use zip::{CompressionMethod, ZipArchive, ZipWriter};

use crate::audio::m4a_duration_ms;

use self::manifest::Manifest;
use super::{Error, NotesStore, Result, audio_path, sync_media_dir};

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum BackupFormat {
    Json,
    Zip,
    ZipWithArticles,
}

#[derive(Default)]
struct StagedFiles {
    audio: Vec<TempPath>,
    articles: Vec<TempDir>,
}

/// The platform supplies its time zone database.
pub trait BackupValidator {
    fn validate_zone(&self, zone_id: &str) -> Result<()>;
}

impl NotesStore {
    /// Writes a consistent snapshot. Only selected, published attachments enter the ZIP.
    pub fn export_backup(&mut self, mut writer: impl Write, format: BackupFormat) -> Result<()> {
        let dir = if format != BackupFormat::Json {
            Some(self.audio_dir()?.to_owned())
        } else {
            None
        };
        let articles = self
            .articles
            .as_deref()
            .filter(|_| format == BackupFormat::ZipWithArticles);
        let tx = self
            .connection
            .transaction_with_behavior(TransactionBehavior::Immediate)?;
        let backup = Manifest::snapshot(&tx, articles)?;
        match dir {
            None if backup.audio.is_empty() => serde_json::to_writer(&mut writer, &backup)?,
            None => return Err(Error::Conflict("use ZIP to export recordings")),
            Some(dir) => {
                let mut zip = ZipWriter::new_stream(&mut writer);
                let options =
                    SimpleFileOptions::default().compression_method(CompressionMethod::Deflated);
                zip.start_file("notes.json", options)?;
                serde_json::to_writer(&mut zip, &backup)?;
                for audio in &backup.audio {
                    let path = audio_path(&dir, &audio.uuid, "m4a")?;
                    if !path.symlink_metadata()?.is_file() {
                        return Err(Error::InvalidInput("expected a recording file"));
                    }
                    let mut file = File::open(path)?;
                    zip.start_file(
                        format!("audio/{}.m4a", audio.uuid),
                        options.large_file(file.metadata()?.len() >= u32::MAX as u64),
                    )?;
                    io::copy(&mut file, &mut zip)?;
                }
                if let Some(dir) = articles {
                    for article in &backup.articles {
                        article.write_zip(dir, &mut zip, options)?;
                    }
                }
                zip.finish()?;
            }
        }
        writer.flush()?;
        tx.commit()?;
        Ok(())
    }

    /// Detects compact JSON or a ZIP with notes.json and attachments. Stages each attachment
    /// under a fresh UUID before committing the replacement. Time zone validation runs inside
    /// the transaction.
    pub fn import_backup(
        &mut self,
        source: impl Read,
        validator: &impl BackupValidator,
    ) -> Result<()> {
        self.import_with_zip(source, validator, |mut source, dir| {
            // A pipe cannot seek to the central directory. The PK prefix was already read.
            let mut archive = tempfile::tempfile_in(dir)?;
            archive.write_all(b"PK")?;
            io::copy(&mut source, &mut archive)?;
            archive.rewind()?;
            Ok(archive)
        })
    }

    /// Imports a local document, reading its ZIP directory directly from the file.
    pub fn import_backup_file(
        &mut self,
        path: impl AsRef<Path>,
        validator: &impl BackupValidator,
    ) -> Result<()> {
        self.import_with_zip(File::open(path)?, validator, |mut file, _| {
            file.rewind()?;
            Ok(file)
        })
    }

    fn import_with_zip<R: Read>(
        &mut self,
        mut source: R,
        validator: &impl BackupValidator,
        open_zip: impl FnOnce(R, &Path) -> Result<File>,
    ) -> Result<()> {
        let dir = self.audio_dir()?.to_owned();
        let tx = self
            .connection
            .transaction_with_behavior(TransactionBehavior::Immediate)?;
        if tx.query_row("SELECT EXISTS(SELECT 1 FROM voice_drafts)", [], |row| {
            row.get::<_, bool>(0)
        })? {
            return Err(Error::Conflict(
                "finish the recording before restoring a backup",
            ));
        }
        let mut prefix = [0; 2];
        source.read_exact(&mut prefix)?;
        let mut staged = StagedFiles::default();
        let backup: Manifest = if &prefix == b"PK" {
            stage_zip(
                &dir,
                self.articles.as_deref(),
                open_zip(source, &dir)?,
                &mut staged,
            )?
        } else {
            let json = prefix.as_slice().chain(source);
            let backup: Manifest = serde_json::from_reader(BufReader::new(json))?;
            if !backup.audio.is_empty() || !backup.articles.is_empty() {
                return Err(Error::InvalidInput(
                    "JSON backups cannot contain attachments",
                ));
            }
            backup
        };
        backup.replace(&tx, validator)?;
        tx.commit()?;
        for path in &mut staged.audio {
            path.disable_cleanup(true);
        }
        for dir in &mut staged.articles {
            dir.disable_cleanup(true);
        }
        self.epoch = Arc::new(());
        self.cleanup_after_commit();
        Ok(())
    }
}

fn stage_zip(
    dir: &Path,
    articles_dir: Option<&Path>,
    source: impl Read + Seek,
    staged: &mut StagedFiles,
) -> Result<Manifest> {
    let mut zip = ZipArchive::new(source)?;
    if zip.has_duplicate_names() {
        return Err(Error::InvalidInput("duplicate ZIP entry"));
    }
    let mut backup: Manifest = serde_json::from_reader(BufReader::new(zip.by_name("notes.json")?))?;
    let mut expected = HashSet::from(["notes.json".to_owned()]);
    for audio in &backup.audio {
        audio_path(dir, &audio.uuid, "m4a")?;
        if !expected.insert(format!("audio/{}.m4a", audio.uuid)) {
            return Err(Error::InvalidInput("duplicate audio UUID"));
        }
    }
    for article in &backup.articles {
        article.validate()?;
        for file in article.files() {
            if !expected.insert(article.zip_path(&file)) {
                return Err(Error::InvalidInput("duplicate article file"));
            }
        }
    }
    for name in zip.file_names() {
        let name = name?;
        if name != "audio/" && name != "articles/" && !expected.remove(name.as_ref()) {
            return Err(Error::InvalidInput("unexpected ZIP entry"));
        }
    }
    if !expected.is_empty() {
        return Err(Error::InvalidInput("missing ZIP entry"));
    }
    for audio in &mut backup.audio {
        let mut entry = zip.by_name(&format!("audio/{}.m4a", audio.uuid))?;
        if !entry.is_file() || entry.size() == 0 {
            return Err(Error::InvalidInput("expected a nonempty audio file"));
        }
        let uuid = Uuid::new_v4().to_string();
        let path = audio_path(dir, &uuid, "m4a")?;
        let mut file = File::create_new(&path)?;
        staged.audio.push(TempPath::try_from_path(&path)?);
        // Reading to EOF checks the entry's CRC as well as truncation errors.
        if io::copy(&mut entry, &mut file)? != entry.size() {
            return Err(Error::InvalidInput("incomplete audio file"));
        }
        file.sync_all()?;
        drop(file);
        if audio.duration_ms <= 0 || m4a_duration_ms(&path)? != audio.duration_ms {
            return Err(Error::InvalidInput(
                "recording duration does not match manifest",
            ));
        }
        audio.uuid = uuid;
    }
    if !staged.audio.is_empty() {
        sync_media_dir(dir)?;
    }
    if !backup.articles.is_empty() {
        let dir = articles_dir.ok_or(Error::Conflict("article cache unavailable"))?;
        for article in &mut backup.articles {
            staged.articles.push(article.stage(dir, &mut zip)?);
        }
        sync_media_dir(dir)?;
    }
    Ok(backup)
}
