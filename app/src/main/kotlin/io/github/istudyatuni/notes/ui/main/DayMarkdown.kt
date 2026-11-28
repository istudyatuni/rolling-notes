package io.github.istudyatuni.notes.ui.main

import io.github.istudyatuni.notes.data.MarkdownExportOptions
import io.github.istudyatuni.notes.data.Note
import io.github.istudyatuni.notes.data.NoteWithChildren
import io.github.istudyatuni.notes.data.durationLabel
import java.time.LocalDate

internal data class MarkdownPreview(val text: String, val hasMultipleDays: Boolean, val hasAudio: Boolean)
private data class MarkdownCard(val day: LocalDate?, val text: String?, val children: List<String>)

internal fun formatDayMarkdown(
  day: LocalDate?,
  groupName: String,
  notes: List<NoteWithChildren>,
  options: MarkdownExportOptions = MarkdownExportOptions(),
  selectedIds: Set<Long>? = null,
): MarkdownPreview {
  var hasAudio = false
  val cards = notes.mapNotNull { entry ->
    fun rendered(note: Note): String? {
      if (selectedIds != null && note.id !in selectedIds) return null
      val attachment = entry.audio[note.id] ?: return note.text
      hasAudio = true
      if (options.hideVoiceMarkers) return note.text.ifEmpty { null }
      val marker = "🎙 " + durationLabel(attachment.durationMs)
      return if (note.text.isEmpty()) marker else "${note.text}\n$marker"
    }
    val text = rendered(entry.note)
    val children = entry.children.sortedBy(Note::sortOrder).mapNotNull(::rendered)
    if (text == null && children.isEmpty()) null else MarkdownCard(entry.note.day, text, children)
  }
  val orderedNotes = if (options.reverseNotes) cards.asReversed() else cards
  val days = day?.let { listOf(it) } ?: orderedNotes.mapNotNull { it.day }.distinct()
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
    orderedNotes.forEachIndexed { index, card ->
      if (options.includeHeader || index > 0) appendLine()
      val noteDay = card.day ?: day
      if (hasMultipleDays && options.includeDates && noteDay != null && noteDay != previousDay) {
        appendLine("## $noteDay")
        appendLine()
      } else if (index > 0 && options.includeSeparators) {
        appendLine("---")
        appendLine()
      }
      previousDay = noteDay
      if (card.text != null) {
        appendLine(card.text)
        if (card.children.isNotEmpty()) appendLine()
      }
      for (child in card.children) {
        child.lineSequence().joinTo(this, separator = "\n  ", prefix = "- ", postfix = "\n")
      }
    }
  }
  return MarkdownPreview(text, hasMultipleDays, hasAudio)
}

internal fun NoteWithChildren.summary(note: Note): String =
  note.text.ifEmpty { audio[note.id]?.let { "🎙 " + durationLabel(it.durationMs) }.orEmpty() }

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
