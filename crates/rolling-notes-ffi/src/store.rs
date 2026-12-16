use std::collections::HashMap;
use std::fmt;
use std::fs::File;
use std::io::BufWriter;
use std::sync::{Arc, Mutex, MutexGuard};

use rolling_notes_core::storage::{
    self, ArticleImageMetadata, ArticlePreview, BackupFormat, DraftIntent, Group as StoreGroup,
    GroupDeletionResult, InterruptedRecording, NewTag, NoteHighlights, SavedArticle, SearchFilters,
    Tag as StoreTag, TagFilter, TagUsage, TextMatch, VoiceDraft,
};

#[derive(Debug, uniffi::Error)]
pub enum StoreError {
    Failed { reason: String },
}

impl fmt::Display for StoreError {
    fn fmt(&self, out: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Self::Failed { reason } => out.write_str(reason),
        }
    }
}

impl std::error::Error for StoreError {}

impl From<storage::Error> for StoreError {
    fn from(error: storage::Error) -> Self {
        Self::Failed {
            reason: error.to_string(),
        }
    }
}

type Result<T> = std::result::Result<T, StoreError>;

#[uniffi::remote(Record)]
pub struct StoreGroup {
    pub id: i64,
    pub name: Option<String>,
    pub icon_key: String,
    pub sort_order: i64,
    pub has_notes: bool,
}

#[uniffi::remote(Record)]
pub struct StoreTag {
    pub id: i64,
    pub name: String,
    pub color: i32,
}

#[uniffi::remote(Record)]
pub struct TagUsage {
    pub tag: StoreTag,
    pub note_count: i64,
}

#[uniffi::remote(Record)]
pub struct NewTag {
    pub name: String,
    pub color: i32,
}

#[uniffi::remote(Enum)]
pub enum TagFilter {
    Untagged,
    Selected {
        included: Vec<i64>,
        excluded: Vec<i64>,
        match_any: bool,
    },
}

#[uniffi::remote(Record)]
pub struct SearchFilters {
    pub tags: Option<TagFilter>,
    pub has_articles: Option<bool>,
    pub with_audio: bool,
}

#[uniffi::remote(Record)]
pub struct TextMatch {
    pub start: i32,
    pub end: i32,
}

#[uniffi::remote(Record)]
pub struct NoteHighlights {
    pub text: Vec<TextMatch>,
    pub titles: HashMap<String, Vec<TextMatch>>,
}

#[derive(uniffi::Record)]
pub struct StoreSearchResult {
    pub trees: Vec<StoreNoteTree>,
    pub matched_ids: Vec<i64>,
    pub highlights: HashMap<i64, NoteHighlights>,
}

#[uniffi::remote(Enum)]
pub enum BackupFormat {
    Json,
    Zip,
    ZipWithArticles,
}

#[uniffi::remote(Enum)]
pub enum GroupDeletionResult {
    Deleted,
    HasNotes,
    LastGroup,
}

#[uniffi::remote(Enum)]
pub enum DraftIntent {
    Record,
    Save,
    Discard,
}

#[uniffi::remote(Record)]
pub struct VoiceDraft {
    pub uuid: String,
    pub group_id: i64,
    pub day: String,
    pub parent_id: Option<i64>,
    pub created_at: String,
    pub created_zone_id: String,
    pub intent: DraftIntent,
}

#[uniffi::remote(Record)]
pub struct InterruptedRecording {
    pub draft: VoiceDraft,
    pub duration_ms: i64,
    pub reason: Option<String>,
}

#[derive(uniffi::Record)]
pub struct DraftWaveform {
    pub uuid: String,
    pub levels: Vec<u8>,
}

fn waveform_levels(bytes: &[u8]) -> storage::Result<[u8; 64]> {
    bytes
        .try_into()
        .map_err(|_| storage::Error::InvalidInput("expected 64 waveform samples"))
}

#[derive(uniffi::Record)]
pub struct StoreTimestamp {
    pub date_time: String,
    pub zone_id: String,
}

#[derive(uniffi::Record)]
pub struct StoreRootNoteSource {
    pub id: i64,
    pub day: String,
}

impl StoreTimestamp {
    fn borrowed(&self) -> storage::Timestamp<'_> {
        storage::Timestamp {
            date_time: &self.date_time,
            zone_id: &self.zone_id,
        }
    }
}

#[derive(uniffi::Record)]
pub struct StoreAttachment {
    pub uuid: String,
    pub duration_ms: i64,
    pub waveform: Option<Vec<u8>>,
}

#[uniffi::remote(Record)]
pub struct ArticleImageMetadata {
    pub index: u8,
    pub url_hash: Option<String>,
    pub original_hash: String,
    pub compressed_hash: Option<String>,
    pub etag: Option<String>,
    pub last_modified: Option<String>,
}

#[uniffi::remote(Record)]
pub struct ArticlePreview {
    pub uuid: String,
    pub url: String,
    pub title: String,
    pub size_bytes: i64,
    pub had_download_errors: bool,
}

#[uniffi::remote(Record)]
pub struct SavedArticle {
    pub preview: ArticlePreview,
    pub note_id: i64,
    pub note_text: String,
    pub group_name: Option<String>,
}

#[derive(uniffi::Record)]
pub struct StoreNote {
    pub id: i64,
    pub text: String,
    pub created_at: String,
    pub created_zone_id: String,
    pub updated_at: Option<String>,
    pub updated_zone_id: Option<String>,
    pub group_id: Option<i64>,
    pub parent_id: Option<i64>,
    pub day: Option<String>,
    pub sort_order: i64,
    pub tags: Vec<StoreTag>,
    pub articles: Vec<ArticlePreview>,
    pub audio: Option<StoreAttachment>,
}

impl From<storage::Note> for StoreNote {
    fn from(note: storage::Note) -> Self {
        Self {
            id: note.id,
            text: note.text,
            created_at: note.created_at,
            created_zone_id: note.created_zone_id,
            updated_at: note.updated_at,
            updated_zone_id: note.updated_zone_id,
            group_id: note.group_id,
            parent_id: note.parent_id,
            day: note.day,
            sort_order: note.sort_order,
            tags: note.tags,
            articles: note.articles,
            audio: note.audio.map(|audio| StoreAttachment {
                uuid: audio.uuid,
                duration_ms: audio.duration_ms,
                waveform: audio.waveform.map(Vec::from),
            }),
        }
    }
}

#[derive(uniffi::Record)]
pub struct StoreNoteTree {
    pub note: StoreNote,
    pub children: Vec<StoreNote>,
}

impl From<storage::NoteTree> for StoreNoteTree {
    fn from(tree: storage::NoteTree) -> Self {
        Self {
            note: tree.note.into(),
            children: tree.children.into_iter().map(Into::into).collect(),
        }
    }
}

#[derive(uniffi::Record)]
pub struct VoicePaths {
    pub raw: String,
    pub prepared: String,
    pub published: String,
}

impl From<storage::VoicePaths> for VoicePaths {
    fn from(paths: storage::VoicePaths) -> Self {
        Self {
            raw: paths.raw.to_string_lossy().into_owned(),
            prepared: paths.prepared.to_string_lossy().into_owned(),
            published: paths.published.to_string_lossy().into_owned(),
        }
    }
}

#[uniffi::export(foreign)]
pub trait ZoneValidator: Send + Sync {
    fn is_valid_zone(&self, zone_id: String) -> bool;
}

impl storage::BackupValidator for &dyn ZoneValidator {
    fn validate_zone(&self, zone_id: &str) -> storage::Result<()> {
        self.is_valid_zone(zone_id.to_owned())
            .then_some(())
            .ok_or(storage::Error::InvalidInput("invalid time zone in backup"))
    }
}

#[derive(uniffi::Object)]
pub struct AudioDeletionToken(Mutex<storage::AudioDeletion>);

#[derive(uniffi::Object)]
pub struct PromotionToken(storage::NotePromotion);

#[uniffi::export]
impl PromotionToken {
    pub fn parent_id(&self) -> i64 {
        self.0.parent_id()
    }
    pub fn note_id(&self) -> i64 {
        self.0.note_id()
    }
}

#[derive(uniffi::Object)]
pub struct NotesStore(Mutex<storage::NotesStore>);

fn lock<T>(mutex: &Mutex<T>) -> Result<MutexGuard<'_, T>> {
    mutex.lock().map_err(|_| StoreError::Failed {
        reason: "store lock poisoned".into(),
    })
}

#[uniffi::export]
impl NotesStore {
    #[uniffi::constructor]
    pub fn new(database_path: String, audio_directory: String) -> Result<Self> {
        Ok(Self(Mutex::new(storage::NotesStore::open_with_audio(
            database_path,
            audio_directory,
        )?)))
    }

    pub fn attach_articles(&self, directory: String) -> Result<()> {
        Ok(lock(&self.0)?.attach_articles(std::path::Path::new(&directory))?)
    }

    pub fn article_image_metadata(&self, uuid: String) -> Result<Vec<ArticleImageMetadata>> {
        Ok(lock(&self.0)?.article_image_metadata(&uuid)?)
    }

    pub fn save_article(
        &self,
        note_id: i64,
        text: String,
        previous: Option<String>,
        article: ArticlePreview,
        image_metadata: Vec<ArticleImageMetadata>,
    ) -> Result<()> {
        Ok(lock(&self.0)?.save_article(
            note_id,
            &text,
            previous.as_deref(),
            &article,
            &image_metadata,
        )?)
    }

    pub fn delete_articles(&self, uuids: Vec<String>) -> Result<()> {
        Ok(lock(&self.0)?.delete_articles(&uuids)?)
    }

    pub fn saved_articles(&self) -> Result<Vec<SavedArticle>> {
        Ok(lock(&self.0)?.saved_articles()?)
    }

    pub fn tags(&self) -> Result<Vec<TagUsage>> {
        Ok(lock(&self.0)?.tags()?)
    }

    pub fn add_tag(&self, name: String, color: i32) -> Result<i64> {
        Ok(lock(&self.0)?.add_tag(&name, color)?)
    }

    pub fn update_tag(&self, id: i64, name: String, color: i32) -> Result<()> {
        Ok(lock(&self.0)?.update_tag(id, &name, color)?)
    }

    pub fn delete_tag(&self, id: i64) -> Result<()> {
        Ok(lock(&self.0)?.delete_tag(id)?)
    }

    pub fn set_note_tags(
        &self,
        note_id: i64,
        existing: Vec<i64>,
        new_tags: Vec<NewTag>,
    ) -> Result<()> {
        Ok(lock(&self.0)?.set_note_tags(note_id, &existing, &new_tags)?)
    }

    pub fn groups(&self) -> Result<Vec<StoreGroup>> {
        Ok(lock(&self.0)?.groups()?)
    }

    pub fn add_group(&self, name: String, icon_key: String) -> Result<i64> {
        Ok(lock(&self.0)?.add_group(&name, &icon_key)?)
    }

    pub fn update_group(&self, id: i64, name: Option<String>, icon_key: String) -> Result<()> {
        Ok(lock(&self.0)?.update_group(id, name.as_deref(), &icon_key)?)
    }

    pub fn move_group(&self, id: i64, offset: i32) -> Result<()> {
        Ok(lock(&self.0)?.move_group(id, offset)?)
    }

    pub fn delete_group(&self, id: i64) -> Result<GroupDeletionResult> {
        Ok(lock(&self.0)?.delete_group(id)?)
    }

    pub fn has_audio(&self) -> Result<bool> {
        Ok(lock(&self.0)?.has_audio()?)
    }

    pub fn has_articles(&self) -> Result<bool> {
        Ok(lock(&self.0)?.has_articles()?)
    }

    pub fn notes(&self, group_id: i64, day: Option<String>) -> Result<Vec<StoreNoteTree>> {
        let trees = lock(&self.0)?.notes(group_id, day.as_deref())?;
        Ok(trees.into_iter().map(Into::into).collect())
    }

    pub fn note_days(&self, group_id: i64) -> Result<Vec<String>> {
        Ok(lock(&self.0)?.note_days(group_id)?)
    }

    pub fn search_notes(
        &self,
        group_id: i64,
        day: Option<String>,
        query: String,
        filters: Option<SearchFilters>,
    ) -> Result<StoreSearchResult> {
        let result = lock(&self.0)?.search_notes(group_id, day.as_deref(), &query, filters)?;
        Ok(StoreSearchResult {
            trees: result.trees.into_iter().map(Into::into).collect(),
            matched_ids: result.matched_ids,
            highlights: result.highlights,
        })
    }

    pub fn add_note(
        &self,
        group_id: i64,
        day: String,
        text: String,
        created: StoreTimestamp,
    ) -> Result<i64> {
        Ok(lock(&self.0)?.add_note(group_id, &day, &text, created.borrowed())?)
    }

    pub fn add_child_note(
        &self,
        parent_id: i64,
        text: String,
        created: StoreTimestamp,
    ) -> Result<i64> {
        Ok(lock(&self.0)?.add_child_note(parent_id, &text, created.borrowed())?)
    }

    pub fn update_note(
        &self,
        id: i64,
        text: String,
        updated: StoreTimestamp,
    ) -> Result<Vec<ArticlePreview>> {
        let mut store = lock(&self.0)?;
        let articles = store.article_previews(id)?;
        store.update_note(id, &text, updated.borrowed())?;
        Ok(articles)
    }

    pub fn move_root_note(&self, id: i64, offset: i32) -> Result<()> {
        Ok(lock(&self.0)?.move_root_note(id, offset)?)
    }

    pub fn move_child_note(&self, parent_id: i64, id: i64, offset: i32) -> Result<()> {
        Ok(lock(&self.0)?.move_child_note(parent_id, id, offset)?)
    }

    pub fn transfer_root_note(
        &self,
        id: i64,
        source_group: i64,
        source_day: String,
        target_group: i64,
        target_day: String,
    ) -> Result<()> {
        Ok(lock(&self.0)?.transfer_root_note(
            id,
            source_group,
            &source_day,
            target_group,
            &target_day,
        )?)
    }

    pub fn transfer_root_notes(
        &self,
        sources: Vec<StoreRootNoteSource>,
        source_group: i64,
        target_group: i64,
        target_day: Option<String>,
    ) -> Result<()> {
        let sources: Vec<_> = sources
            .iter()
            .map(|source| (source.id, source.day.as_str()))
            .collect();
        Ok(lock(&self.0)?.transfer_root_notes(
            &sources,
            source_group,
            target_group,
            target_day.as_deref(),
        )?)
    }

    pub fn move_under_note(
        &self,
        id: i64,
        previous_parent_id: Option<i64>,
        target_id: i64,
    ) -> Result<()> {
        Ok(lock(&self.0)?.move_under_note(id, previous_parent_id, target_id)?)
    }

    pub fn promote_child_note(&self, id: i64) -> Result<Option<Arc<PromotionToken>>> {
        Ok(lock(&self.0)?
            .promote_child_note(id)?
            .map(|promotion| Arc::new(PromotionToken(promotion))))
    }

    pub fn undo_promotion(&self, token: Arc<PromotionToken>) -> Result<()> {
        Ok(lock(&self.0)?.undo_promotion(&token.0)?)
    }

    pub fn delete_note(&self, id: i64) -> Result<()> {
        Ok(lock(&self.0)?.delete_note(id)?)
    }

    pub fn delete_notes(&self, ids: Vec<i64>) -> Result<()> {
        Ok(lock(&self.0)?.delete_notes(&ids)?)
    }

    pub fn delete_audio(
        &self,
        note_id: i64,
        uuid: String,
        placeholder: String,
        updated: StoreTimestamp,
    ) -> Result<Option<Arc<AudioDeletionToken>>> {
        let token =
            lock(&self.0)?.delete_audio(note_id, &uuid, &placeholder, updated.borrowed())?;
        Ok(token.map(|deletion| Arc::new(AudioDeletionToken(Mutex::new(deletion)))))
    }

    pub fn undo_audio_deletion(&self, token: Arc<AudioDeletionToken>) -> Result<()> {
        let mut store = lock(&self.0)?;
        let mut deletion = lock(&token.0)?;
        Ok(store.undo_audio_deletion(&mut deletion)?)
    }

    pub fn voice_paths(&self, uuid: String) -> Result<VoicePaths> {
        Ok(lock(&self.0)?.voice_paths(&uuid)?.into())
    }

    pub fn voice_drafts(&self) -> Result<Vec<VoiceDraft>> {
        Ok(lock(&self.0)?.voice_drafts()?)
    }

    pub fn recover_voice_drafts(
        &self,
        waveform: Option<DraftWaveform>,
    ) -> Result<Option<InterruptedRecording>> {
        let waveform = match &waveform {
            Some(w) => Some((w.uuid.as_str(), waveform_levels(&w.levels)?)),
            None => None,
        };
        Ok(lock(&self.0)?.recover_voice_drafts(waveform)?)
    }

    pub fn begin_voice_draft(
        &self,
        uuid: String,
        group_id: i64,
        day: String,
        parent_id: Option<i64>,
        created: StoreTimestamp,
    ) -> Result<VoicePaths> {
        Ok(lock(&self.0)?
            .begin_voice_draft(&uuid, group_id, &day, parent_id, created.borrowed())?
            .into())
    }

    pub fn set_voice_intent(&self, uuid: String, intent: DraftIntent) -> Result<()> {
        Ok(lock(&self.0)?.set_voice_intent(&uuid, intent)?)
    }

    pub fn save_voice_draft(
        &self,
        uuid: String,
        duration_ms: Option<i64>,
        waveform: Option<Vec<u8>>,
    ) -> Result<Option<i64>> {
        let levels = waveform.as_deref().map(waveform_levels).transpose()?;
        Ok(lock(&self.0)?.save_voice_draft(&uuid, duration_ms, levels)?)
    }

    pub fn discard_voice_draft(&self, uuid: String) -> Result<()> {
        Ok(lock(&self.0)?.discard_voice_draft(&uuid)?)
    }

    pub fn collect_orphan_audio(&self) -> Result<()> {
        Ok(lock(&self.0)?.collect_orphan_audio()?)
    }

    /// The caller owns the temporary file used to transfer this snapshot to a platform URI.
    pub fn export_backup(&self, path: String, format: BackupFormat) -> Result<()> {
        let file = File::create(path).map_err(storage::Error::from)?;
        Ok(lock(&self.0)?.export_backup(BufWriter::new(file), format)?)
    }

    pub fn import_backup(&self, path: String, validator: Arc<dyn ZoneValidator>) -> Result<()> {
        Ok(lock(&self.0)?.import_backup_file(path, &validator.as_ref())?)
    }
}
