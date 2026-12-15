mod store;

use rolling_notes_core::article::{self, ArticleImage, ExtractedArticle, SkippedImage, SvgError};
use rolling_notes_core::audio;
use rolling_notes_core::markdown::{
    self, MarkdownEntry, MarkdownNote, MarkdownOptions, MarkdownPreview,
};
use rolling_notes_core::waveform::{self, RecordingPeak};
use std::path::Path;

uniffi::setup_scaffolding!();

#[uniffi::remote(Error)]
pub enum SvgError {
    Empty,
    InvalidEncoding,
    InvalidXml { detail: String },
    InvalidRoot,
    InvalidNamespace,
    ComplexityLimit,
    EntityDeclaration,
    ProcessingInstruction,
    Script,
    ForeignObject,
    EventHandler { attribute: String },
    ExternalReference { element: String },
}

#[uniffi::export]
pub fn prepare_article_svg(data: Vec<u8>) -> Result<Vec<u8>, SvgError> {
    article::prepare_svg(&data)
}

#[uniffi::remote(Enum)]
pub enum ArticleImage {
    Url { url: String },
    Svg { data: Vec<u8> },
}

#[uniffi::remote(Enum)]
pub enum SkippedImage {
    NoUrl { alt: String },
    LongUrl { url: String },
    Limit { url: Option<String> },
}

#[uniffi::remote(Record)]
pub struct ExtractedArticle {
    pub title: String,
    pub html: String,
    pub images: Vec<ArticleImage>,
    pub skipped_images: Vec<SkippedImage>,
}

#[uniffi::export]
pub fn extract_article(html: String, url: String) -> Result<ExtractedArticle, store::StoreError> {
    article::extract(html, &url).map_err(|e| store::StoreError::Failed {
        reason: e.to_string(),
    })
}

#[uniffi::export]
pub fn adts_duration_ms(path: String) -> Result<i64, store::StoreError> {
    audio::adts_duration_ms(Path::new(&path)).map_err(|e| store::StoreError::Failed {
        reason: e.to_string(),
    })
}

#[uniffi::export]
pub fn m4a_duration_ms(path: String) -> Result<i64, store::StoreError> {
    audio::m4a_duration_ms(Path::new(&path)).map_err(|e| store::StoreError::Failed {
        reason: e.to_string(),
    })
}

#[uniffi::export]
pub fn mux_adts_to_m4a(raw_path: String, prepared_path: String) -> Result<i64, store::StoreError> {
    audio::mux_adts_to_m4a(Path::new(&raw_path), Path::new(&prepared_path)).map_err(|e| {
        store::StoreError::Failed {
            reason: e.to_string(),
        }
    })
}

#[uniffi::remote(Record)]
pub struct RecordingPeak {
    pub interval_ms: i64,
    pub amplitude: i32,
}

#[uniffi::export]
pub fn recording_waveform(peaks: Vec<RecordingPeak>) -> Option<Vec<u8>> {
    waveform::recording_waveform(&peaks).map(Vec::from)
}

#[uniffi::remote(Record)]
pub struct MarkdownNote {
    pub id: i64,
    pub text: String,
    pub sort_order: i64,
    pub duration_ms: Option<i64>,
}

#[uniffi::remote(Record)]
pub struct MarkdownEntry {
    pub day: Option<String>,
    pub root: MarkdownNote,
    pub children: Vec<MarkdownNote>,
}

#[uniffi::remote(Record)]
pub struct MarkdownOptions {
    pub include_header: bool,
    pub include_separators: bool,
    pub reverse_notes: bool,
    pub include_dates: bool,
    pub hide_voice_markers: bool,
}

#[uniffi::remote(Record)]
pub struct MarkdownPreview {
    pub text: String,
    pub has_multiple_days: bool,
    pub has_audio: bool,
}

#[uniffi::export]
pub fn format_day_markdown(
    day: Option<String>,
    group_name: String,
    notes: Vec<MarkdownEntry>,
    options: MarkdownOptions,
    selected_ids: Option<Vec<i64>>,
) -> MarkdownPreview {
    markdown::format_day_markdown(day, group_name, notes, options, selected_ids)
}
