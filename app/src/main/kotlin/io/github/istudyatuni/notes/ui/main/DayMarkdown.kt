package io.github.istudyatuni.notes.ui.main

import io.github.istudyatuni.notes.data.MarkdownExportOptions
import io.github.istudyatuni.notes.data.Note
import io.github.istudyatuni.notes.data.NoteWithChildren
import java.time.LocalDate

internal fun formatDayMarkdown(
  day: LocalDate?,
  groupName: String,
  notes: List<NoteWithChildren>,
  options: MarkdownExportOptions = MarkdownExportOptions(),
  selectedIds: Set<Long>? = null,
): String = buildString {
  val cards = if (selectedIds == null) notes else notes.filter { entry ->
    entry.note.id in selectedIds || entry.children.any { it.id in selectedIds }
  }
  if (options.includeHeader) {
    appendLine("---")
    val days = day?.let { listOf(it) } ?: cards.mapNotNull { it.note.day }.distinct()
    when (days.size) {
      0 -> Unit
      1 -> appendLine("date: ${days.single()}")
      else -> appendLine("dates: ${days.joinToString(prefix = "[", postfix = "]")}")
    }
    appendLine("group: ${groupName.yamlString()}")
    appendLine("---")
  }

  val orderedNotes = if (options.reverseNotes) cards.asReversed() else cards
  orderedNotes.forEachIndexed { index, entry ->
    if (index > 0 && options.includeSeparators) append("\n---\n")
    if (options.includeHeader || index > 0) appendLine()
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
