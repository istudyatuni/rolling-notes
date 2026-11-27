package io.github.istudyatuni.notes.ui.main

import io.github.istudyatuni.notes.data.MarkdownExportOptions
import io.github.istudyatuni.notes.data.Note
import io.github.istudyatuni.notes.data.NoteWithChildren
import java.time.LocalDate

internal fun formatDayMarkdown(
  day: LocalDate,
  groupName: String,
  notes: List<NoteWithChildren>,
  options: MarkdownExportOptions = MarkdownExportOptions(),
): String = buildString {
  if (options.includeHeader) {
    appendLine("---")
    appendLine("date: $day")
    appendLine("group: ${groupName.yamlString()}")
    appendLine("---")
  }

  val orderedNotes = if (options.reverseNotes) notes.asReversed() else notes
  orderedNotes.forEachIndexed { index, entry ->
    if (index > 0 && options.includeSeparators) append("\n---\n")
    if (options.includeHeader || index > 0) appendLine()
    appendLine(entry.note.text)
    if (entry.children.isNotEmpty()) {
      appendLine()
      for (child in entry.children.sortedBy(Note::sortOrder)) {
        child.text.lineSequence().joinTo(this, separator = "\n  ", prefix = "- ", postfix = "\n")
      }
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
