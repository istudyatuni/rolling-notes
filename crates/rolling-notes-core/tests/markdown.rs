use rolling_notes_core::markdown::{
    MarkdownEntry, MarkdownNote, MarkdownOptions, MarkdownPreview, format_day_markdown,
};

const DAY: &str = "2026-11-26";
const PREVIOUS_DAY: &str = "2026-11-25";

fn note(id: i64, text: &str) -> MarkdownNote {
    MarkdownNote {
        id,
        text: text.into(),
        sort_order: id,
        duration_ms: None,
    }
}

fn entry(day: &str, root: MarkdownNote, children: Vec<MarkdownNote>) -> MarkdownEntry {
    MarkdownEntry {
        day: Some(day.into()),
        root,
        children,
    }
}

fn export(
    notes: Vec<MarkdownEntry>,
    options: MarkdownOptions,
    selected: Option<Vec<i64>>,
) -> MarkdownPreview {
    format_day_markdown(None, "Личное".into(), notes, options, selected)
}

#[test]
fn reverse_changes_root_order_but_children_stay_sorted_and_indented() {
    let notes = vec![
        entry(DAY, note(1, "Top"), vec![]),
        entry(
            DAY,
            note(2, "Root\r\nBody"),
            vec![note(4, "Second"), note(3, "First\r\nNext\r\n\rAfter\n")],
        ),
    ];
    let header = "---\ndate: 2026-11-26\ngroup: \"Личное\"\n---\n\n";
    let card = "Root\r\nBody\n\n- First\n  Next\n  \n  After\n  \n- Second\n";
    assert_eq!(
        export(notes.clone(), MarkdownOptions::default(), None).text,
        format!("{header}Top\n\n---\n\n{card}")
    );
    let options = MarkdownOptions {
        reverse_notes: true,
        ..Default::default()
    };
    assert_eq!(
        export(notes, options, None).text,
        format!("{header}{card}\n---\n\nTop\n")
    );
}

#[test]
fn selected_audio_includes_captions_and_truncated_minutes_seconds() {
    let root = MarkdownNote {
        duration_ms: Some(154_999),
        ..note(1, "Caption")
    };
    let child = MarkdownNote {
        duration_ms: Some(3_661_000),
        ..note(2, "")
    };
    let notes = vec![entry(DAY, root, vec![child])];
    let options = MarkdownOptions {
        include_header: false,
        ..Default::default()
    };
    let all = export(notes.clone(), options.clone(), None);
    assert_eq!(all.text, "Caption\n🎙 02:34\n\n- 🎙 61:01\n");
    assert!(all.has_audio);
    assert_eq!(export(notes, options, Some(vec![2])).text, "- 🎙 61:01\n");
}

#[test]
fn hidden_recordings_affect_audio_flag_before_empty_days_are_removed() {
    let voice_only = MarkdownNote {
        duration_ms: Some(3000),
        ..note(1, "")
    };
    let captioned = MarkdownNote {
        duration_ms: Some(1000),
        ..note(2, "Spoken caption")
    };
    let voice_child = MarkdownNote {
        duration_ms: Some(1000),
        ..note(4, "")
    };
    let notes = vec![
        entry(PREVIOUS_DAY, voice_only, vec![]),
        entry(DAY, captioned, vec![note(3, "Written reply"), voice_child]),
    ];
    let options = MarkdownOptions {
        hide_voice_markers: true,
        ..Default::default()
    };
    let all = export(notes.clone(), options.clone(), None);
    assert_eq!(
        all.text,
        "---\ndate: 2026-11-26\ngroup: \"Личное\"\n---\n\nSpoken caption\n\n- Written reply\n"
    );
    assert!(!all.has_multiple_days);
    assert!(all.has_audio);

    let options = MarkdownOptions {
        include_header: false,
        ..options
    };
    for (selected, expected, has_audio) in [
        (vec![4], "", true),
        (vec![3], "- Written reply\n", false),
        (vec![], "", false),
    ] {
        let preview = export(notes.clone(), options.clone(), Some(selected));
        assert_eq!(
            preview,
            MarkdownPreview {
                text: expected.into(),
                has_multiple_days: false,
                has_audio
            }
        );
    }
}

#[test]
fn selected_children_use_parent_day_and_headings_follow_export_order() {
    let notes = vec![
        entry(DAY, note(1, "A"), vec![]),
        entry(DAY, note(2, "B"), vec![]),
        entry(
            PREVIOUS_DAY,
            note(3, "Omitted"),
            vec![note(4, "Child only")],
        ),
    ];
    let ids = Some(vec![1, 2, 4]);
    let options = MarkdownOptions {
        include_header: false,
        ..Default::default()
    };
    let preview = export(notes.clone(), options, ids.clone());
    assert_eq!(
        preview.text,
        "## 2026-11-26\n\nA\n\n---\n\nB\n\n## 2026-11-25\n\n- Child only\n"
    );
    assert!(preview.has_multiple_days);
    let options = MarkdownOptions {
        reverse_notes: true,
        include_separators: false,
        ..Default::default()
    };
    assert_eq!(
        export(notes.clone(), options, ids.clone()).text,
        "---\ndates:\n  - 2026-11-25\n  - 2026-11-26\ngroup: \"Личное\"\n---\n\n## 2026-11-25\n\n- Child only\n\n## 2026-11-26\n\nB\n\nA\n",
    );
    let options = MarkdownOptions {
        include_dates: false,
        include_header: false,
        ..Default::default()
    };
    assert_eq!(
        export(notes, options, ids).text,
        "A\n\n---\n\nB\n\n---\n\n- Child only\n"
    );
}

#[test]
fn empty_day_quotes_yaml_strings_and_escapes_control_characters() {
    for (name, encoded) in [
        ("on", "on"),
        ("Личные дела 🎙", "Личные дела 🎙"),
        ("A: \"#1\"\\\n\r\t ", "A: \\\"#1\\\"\\\\\\n\\r\\t "),
        (
            "A\u{85}\u{2028}\u{2029}\u{feff}\u{fffe}\u{ffff}\u{1}",
            "A\\u0085\\u2028\\u2029\\ufeff\\ufffe\\uffff\\u0001",
        ),
    ] {
        let preview = format_day_markdown(
            Some(DAY.into()),
            name.into(),
            vec![],
            Default::default(),
            None,
        );
        assert_eq!(
            preview.text,
            format!("---\ndate: {DAY}\ngroup: \"{encoded}\"\n---\n")
        );
    }
    assert_eq!(
        export(vec![], Default::default(), None).text,
        "---\ngroup: \"Личное\"\n---\n"
    );
}
