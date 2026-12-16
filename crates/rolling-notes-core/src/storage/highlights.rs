use std::collections::HashMap;

use rusqlite::{Result, Statement};

use super::Note;

/// Half-open UTF-16 offsets into the original string, as used by Compose.
#[derive(Debug, PartialEq, Eq)]
pub struct TextMatch {
    pub start: i32,
    pub end: i32,
}

#[derive(Debug, Default)]
pub struct NoteHighlights {
    pub text: Vec<TextMatch>,
    pub titles: HashMap<String, Vec<TextMatch>>,
}

pub(super) fn note_highlights(
    words: &mut Statement<'_>,
    terms: &[String],
    note: &Note,
) -> Result<NoteHighlights> {
    let mut highlights = NoteHighlights {
        text: text_matches(words, terms, &note.text)?,
        titles: HashMap::new(),
    };
    for article in &note.articles {
        let matches = text_matches(words, terms, &article.title)?;
        if !matches.is_empty() {
            highlights.titles.insert(article.uuid.clone(), matches);
        }
    }
    Ok(highlights)
}

fn text_matches(words: &mut Statement<'_>, terms: &[String], text: &str) -> Result<Vec<TextMatch>> {
    let mut found = vec![false; terms.len()];
    let mut matches: Vec<TextMatch> = Vec::new();
    let mut offsets = Vec::new();
    let mut previous = 0;
    let mut position = 0;
    let mut rows = words.query([text])?;
    while let Some(row) = rows.next()? {
        let token = row.get_ref(0)?.as_str()?;
        let start = row.get::<_, u32>(1)? as usize;
        let end = row.get::<_, u32>(2)? as usize;
        position += text[previous..start].encode_utf16().count() as i32;
        previous = end;

        // unicode61 gives byte offsets for the entire word. Each folded character
        // maps to one original character plus any combining accents it stripped.
        offsets.clear();
        for ch in text[start..end].chars() {
            if !matches!(ch, '\u{0300}'..='\u{036f}') {
                offsets.push(position);
            }
            position += ch.len_utf16() as i32;
        }
        offsets.push(position);
        for (index, (byte, _)) in token.char_indices().enumerate() {
            for (i, term) in terms.iter().enumerate() {
                if !token[byte..].starts_with(term) {
                    continue;
                }
                let Some(&end) = offsets.get(index + term.chars().count()) else {
                    continue;
                };
                found[i] = true;
                let start = offsets[index];
                if let Some(last) = matches.last_mut()
                    && last.end >= start
                {
                    last.end = last.end.max(end);
                } else {
                    matches.push(TextMatch { start, end });
                }
            }
        }
    }
    // The same note may have several titles. Only a source matching the full query qualifies.
    if !found.iter().all(|hit| *hit) {
        matches.clear();
    }
    Ok(matches)
}
