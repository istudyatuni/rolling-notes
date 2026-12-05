mod store;

use rolling_notes_core::markdown::{
    self, MarkdownEntry, MarkdownNote, MarkdownOptions, MarkdownPreview,
};
use rolling_notes_core::waveform::{self, RecordingPeak};

uniffi::setup_scaffolding!();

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
