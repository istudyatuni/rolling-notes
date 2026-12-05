use std::collections::HashSet;
use std::fmt::Write;

#[derive(Clone, Debug)]
pub struct MarkdownNote {
    pub id: i64,
    pub text: String,
    pub sort_order: i64,
    pub duration_ms: Option<i64>,
}

#[derive(Clone, Debug)]
pub struct MarkdownEntry {
    /// Archive day in ISO-8601 form, as recorded on the root note.
    pub day: Option<String>,
    pub root: MarkdownNote,
    pub children: Vec<MarkdownNote>,
}

#[derive(Clone, Debug)]
pub struct MarkdownOptions {
    pub include_header: bool,
    pub include_separators: bool,
    pub reverse_notes: bool,
    pub include_dates: bool,
    pub hide_voice_markers: bool,
}

impl Default for MarkdownOptions {
    fn default() -> Self {
        Self {
            include_header: true,
            include_separators: true,
            reverse_notes: false,
            include_dates: true,
            hide_voice_markers: false,
        }
    }
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct MarkdownPreview {
    pub text: String,
    pub has_multiple_days: bool,
    pub has_audio: bool,
}

struct Card {
    day: Option<String>,
    text: Option<String>,
    children: Vec<String>,
}

/// Keeps the supplied root order unless reversed. Child notes use ascending sort order.
/// A missing selection exports all notes, while an empty selection exports none.
pub fn format_day_markdown(
    day: Option<String>,
    group_name: String,
    notes: Vec<MarkdownEntry>,
    options: MarkdownOptions,
    selected_ids: Option<Vec<i64>>,
) -> MarkdownPreview {
    let selected = selected_ids.map(HashSet::<i64>::from_iter);
    let mut has_audio = false;
    let mut render_note = |note: MarkdownNote| {
        if selected.as_ref().is_some_and(|ids| !ids.contains(&note.id)) {
            return None;
        }
        let mut text = note.text;
        if let Some(duration) = note.duration_ms {
            has_audio = true;
            if options.hide_voice_markers {
                return (!text.is_empty()).then_some(text);
            }
            if !text.is_empty() {
                text.push('\n');
            }
            write!(
                text,
                "🎙 {:02}:{:02}",
                duration / 60_000,
                duration / 1_000 % 60
            )
            .unwrap();
        }
        Some(text)
    };

    let mut cards = Vec::new();
    for mut entry in notes {
        let text = render_note(entry.root);
        entry.children.sort_by_key(|child| child.sort_order);
        let children: Vec<_> = entry
            .children
            .into_iter()
            .filter_map(&mut render_note)
            .collect();
        if text.is_some() || !children.is_empty() {
            cards.push(Card {
                day: entry.day,
                text,
                children,
            });
        }
    }
    if options.reverse_notes {
        cards.reverse();
    }

    let days = match day.as_deref() {
        Some(day) => vec![day],
        None => {
            let mut seen = HashSet::new();
            cards
                .iter()
                .filter_map(|card| card.day.as_deref())
                .filter(|date| seen.insert(*date))
                .collect()
        }
    };
    let has_multiple_days = days.len() > 1;
    let mut text = String::new();
    if options.include_header {
        write_header(&mut text, &days, &group_name);
    }

    let mut previous_day = None;
    for (index, card) in cards.iter().enumerate() {
        if options.include_header || index > 0 {
            text.push('\n');
        }
        let note_day = card.day.as_deref().or(day.as_deref());
        if let Some(date) = note_day
            && has_multiple_days
            && options.include_dates
            && note_day != previous_day
        {
            writeln!(text, "## {date}\n").unwrap();
        } else if index > 0 && options.include_separators {
            text.push_str("---\n\n");
        }
        previous_day = note_day;
        if let Some(root_text) = &card.text {
            writeln!(text, "{root_text}").unwrap();
            if !card.children.is_empty() {
                text.push('\n');
            }
        }
        for child in &card.children {
            // Kotlin lineSequence accepts LF, CRLF and CR and preserves the final empty line.
            let normalized = child.replace("\r\n", "\n").replace('\r', "\n");
            let mut lines = normalized.split('\n');
            write!(text, "- {}", lines.next().unwrap()).unwrap();
            for line in lines {
                write!(text, "\n  {line}").unwrap();
            }
            text.push('\n');
        }
    }
    MarkdownPreview {
        text,
        has_multiple_days,
        has_audio,
    }
}

fn write_header(text: &mut String, days: &[&str], group: &str) {
    text.push_str("---\n");
    match days {
        [] => {}
        [date] => writeln!(text, "date: {date}").unwrap(),
        _ => {
            text.push_str("dates:\n");
            for date in days {
                writeln!(text, "  - {date}").unwrap();
            }
        }
    }
    text.push_str("group: \"");
    for character in group.chars() {
        match character {
            '"' => text.push_str("\\\""),
            '\\' => text.push_str("\\\\"),
            '\n' => text.push_str("\\n"),
            '\r' => text.push_str("\\r"),
            '\t' => text.push_str("\\t"),
            '\u{2028}' | '\u{2029}' | '\u{feff}' | '\u{fffe}' | '\u{ffff}' => {
                write!(text, "\\u{:04x}", character as u32).unwrap()
            }
            c if c.is_control() => write!(text, "\\u{:04x}", c as u32).unwrap(),
            c => text.push(c),
        }
    }
    text.push_str("\"\n---\n");
}
