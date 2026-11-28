package io.github.istudyatuni.notes.ui.main

import io.github.istudyatuni.notes.data.MarkdownExportOptions
import io.github.istudyatuni.notes.data.Note
import io.github.istudyatuni.notes.data.NoteWithChildren
import java.time.LocalDate

internal data class MarkdownPreview(val text: String, val hasMultipleDays: Boolean)

internal fun formatDayMarkdown(
  day: LocalDate?,
  groupName: String,
  notes: List<NoteWithChildren>,
  options: MarkdownExportOptions = MarkdownExportOptions(),
  selectedIds: Set<Long>? = null,
): MarkdownPreview {
  val cards = if (selectedIds == null) notes else notes.filter { entry ->
    entry.note.id in selectedIds || entry.children.any { it.id in selectedIds }
  }
  val orderedNotes = if (options.reverseNotes) cards.asReversed() else cards
  val days = day?.let { listOf(it) } ?: orderedNotes.mapNotNull { it.note.day }.distinct()
  val hasMultipleDays = days.size > 1
  val text = buildString {
    if (options.includeHeader) {
      appendLine("---")
      when (days.size) {
        0 -> Unit
        1 -> appendLine("date: ${days.single()}")
        else -> {
          appendLine("dates:")
          for (date in days) appendLine("  - $date")
        }
      }
      appendLine("group: ${groupName.yamlString()}")
      appendLine("---")
    }

    var previousDay: LocalDate? = null
    orderedNotes.forEachIndexed { index, entry ->
      if (options.includeHeader || index > 0) appendLine()
      val noteDay = entry.note.day ?: day
      if (hasMultipleDays && options.includeDates && noteDay != null && noteDay != previousDay) {
        appendLine("## $noteDay")
        appendLine()
      } else if (index > 0 && options.includeSeparators) {
        appendLine("---")
        appendLine()
      }
      previousDay = noteDay
      val children = if (selectedIds == null) entry.children else entry.children.filter { it.id in selectedIds }
      if (selectedIds == null || entry.note.id in selectedIds) {
        appendLine(entry.note.text)
        if (children.isNotEmpty()) appendLine()
      }
      for (child in children.sortedBy(Note::sortOrder)) {
        child.text.lineSequence().joinTo(this, separator = "\n  ", prefix = "- ", postfix = "\n")
      }
    }
  }
  return MarkdownPreview(text, hasMultipleDays)
}

private fun String.yamlString(): String = buildString {
  append('"')
  for (character in this@yamlString) {
    when (character) {
      '"' -> append("\\\"")
      '\\' -> append("\\\\")
      '\n' -> append("\\n")
      '\r' -> append("\\r")
      '\t' -> append("\\t")
      else -> if (character.isISOControl() || character in '\u2028'..'\u2029' ||
        character == '\ufeff' || character in '\ufffe'..'\uffff'
      ) {
        append("\\u")
        append(character.code.toString(16).padStart(4, '0'))
      } else {
        append(character)
      }
    }
  }
  append('"')
}
