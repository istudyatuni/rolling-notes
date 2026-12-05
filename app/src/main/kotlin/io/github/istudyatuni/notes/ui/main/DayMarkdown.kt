package io.github.istudyatuni.notes.ui.main

import io.github.istudyatuni.notes.data.MarkdownExportOptions
import io.github.istudyatuni.notes.data.Note
import io.github.istudyatuni.notes.data.NoteWithChildren
import io.github.istudyatuni.notes.data.durationLabel
import java.time.LocalDate
import uniffi.rolling_notes_ffi.MarkdownEntry
import uniffi.rolling_notes_ffi.MarkdownNote
import uniffi.rolling_notes_ffi.MarkdownOptions
import uniffi.rolling_notes_ffi.MarkdownPreview
import uniffi.rolling_notes_ffi.formatDayMarkdown as formatCoreMarkdown

internal fun formatDayMarkdown(
  day: LocalDate?,
  groupName: String,
  notes: List<NoteWithChildren>,
  options: MarkdownExportOptions = MarkdownExportOptions(),
  selectedIds: Set<Long>? = null,
): MarkdownPreview = formatCoreMarkdown(
  day = day?.toString(),
  groupName = groupName,
  notes = notes.map { entry ->
    fun snapshot(note: Note) = MarkdownNote(
      id = note.id,
      text = note.text,
      sortOrder = note.sortOrder,
      durationMs = entry.audio[note.id]?.durationMs,
    )
    MarkdownEntry(entry.note.day?.toString(), snapshot(entry.note), entry.children.map(::snapshot))
  },
  options = MarkdownOptions(
    includeHeader = options.includeHeader,
    includeSeparators = options.includeSeparators,
    reverseNotes = options.reverseNotes,
    includeDates = options.includeDates,
    hideVoiceMarkers = options.hideVoiceMarkers,
  ),
  selectedIds = selectedIds?.toList(),
)

internal fun NoteWithChildren.summary(note: Note): String =
  note.text.ifEmpty { audio[note.id]?.let { "🎙 " + durationLabel(it.durationMs) }.orEmpty() }
