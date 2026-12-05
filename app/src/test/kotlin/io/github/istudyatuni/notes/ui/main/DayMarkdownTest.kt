package io.github.istudyatuni.notes.ui.main

import io.github.istudyatuni.notes.data.MarkdownExportOptions
import io.github.istudyatuni.notes.data.Note
import io.github.istudyatuni.notes.data.NoteWithChildren
import io.github.istudyatuni.notes.data.VoiceAttachment
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Test
import uniffi.rolling_notes_ffi.MarkdownPreview

class DayMarkdownTest {
  private val day = LocalDate.of(2026, 11, 26)
  private val first = Note(
    id = 2,
    text = "Moved to the first position\nSecond line",
    createdAt = OffsetDateTime.parse("2026-11-26T14:30:00Z"),
    createdZoneId = ZoneOffset.UTC,
    groupId = 1,
    day = day,
    sortOrder = 2,
  )

  @Test
  fun reversesOnlyTopLevelNotesWhenRequested() {
    val top = first.copy(id = 1, text = "Top card", sortOrder = 8)
    val child = first.copy(
      id = 3, parentId = first.id, day = null, groupId = null,
      text = "First subnote\r\nContinuation\n\nAfter a blank line", sortOrder = 1,
    )
    val otherChild = child.copy(id = 4, text = "Second subnote", sortOrder = 4)
    val notes = listOf(NoteWithChildren(top, emptyList()), NoteWithChildren(first, listOf(otherChild, child)))
    val header = "---\ndate: 2026-11-26\ngroup: \"Личное\"\n---\n\n"
    val cardWithChildren = "Moved to the first position\nSecond line\n\n" +
      "- First subnote\n  Continuation\n  \n  After a blank line\n- Second subnote\n"

    assertEquals(header + "Top card\n\n---\n\n" + cardWithChildren, formatDayMarkdown(day, "Личное", notes).text)
    assertEquals(
      header + cardWithChildren + "\n---\n\nTop card\n",
      formatDayMarkdown(day, "Личное", notes, MarkdownExportOptions(reverseNotes = true)).text,
    )
  }

  @Test
  fun exportsCaptionAndDurationUsingTheSelectedNotesIndentation() {
    val root = first.copy(text = "Caption")
    val child = first.copy(id = 7, parentId = root.id, text = "")
    val entry = NoteWithChildren(root, listOf(child), mapOf(
      root.id to VoiceAttachment("root", root.id, 154_999),
      child.id to VoiceAttachment("child", child.id, 3_661_000),
    ))
    val options = MarkdownExportOptions(includeHeader = false)
    assertEquals("Caption\n🎙 02:34\n\n- 🎙 61:01\n", formatDayMarkdown(day, "", listOf(entry), options).text)
    assertEquals("- 🎙 61:01\n", formatDayMarkdown(day, "", listOf(entry), options, setOf(child.id)).text)
  }

  @Test
  fun hidesRecordingMarkersAndKeepsCaptionsBeforeFormattingCardsAndDates() {
    val spoken = first.copy(text = "Spoken caption")
    val textChild = first.copy(id = 3, parentId = spoken.id, day = null, text = "Written reply")
    val voiceChild = textChild.copy(id = 4, text = "")
    val mixed = NoteWithChildren(spoken, listOf(textChild, voiceChild), mapOf(
      spoken.id to VoiceAttachment("root", spoken.id, 1000),
      voiceChild.id to VoiceAttachment("child", voiceChild.id, 2000),
    ))
    val older = spoken.copy(id = 5, day = day.minusDays(1), text = "")
    val onlyVoice = NoteWithChildren(older, emptyList(), mapOf(older.id to VoiceAttachment("older", older.id, 3000)))
    val notes = listOf(onlyVoice, mixed)
    val options = MarkdownExportOptions(hideVoiceMarkers = true)
    assertEquals(
      MarkdownPreview("---\ndate: 2026-11-26\ngroup: \"Personal\"\n---\n\nSpoken caption\n\n- Written reply\n", hasMultipleDays = false, hasAudio = true),
      formatDayMarkdown(null, "Personal", notes, options),
    )
    val captionedChild = voiceChild.copy(text = "Child caption")
    val silentRoot = mixed.copy(note = spoken.copy(text = ""), children = listOf(captionedChild))
    assertEquals("- Child caption\n", formatDayMarkdown(day, "", listOf(silentRoot), options.copy(includeHeader = false)).text)
    val withoutHeader = options.copy(includeHeader = false)
    assertEquals(MarkdownPreview("", hasMultipleDays = false, hasAudio = true),
      formatDayMarkdown(null, "Personal", notes, withoutHeader, selectedIds = setOf(voiceChild.id)))
    assertEquals(MarkdownPreview("- Written reply\n", hasMultipleDays = false, hasAudio = false),
      formatDayMarkdown(null, "Personal", notes, withoutHeader, selectedIds = setOf(textChild.id)))
  }

  @Test
  fun exportsOnlyCheckedCardsAndSubnotesAcrossDays() {
    val child = first.copy(id = 3, text = "Child\nContinuation", groupId = null, day = null, parentId = first.id)
    val older = first.copy(id = 4, text = "Older", day = day.minusDays(1))
    val notes = listOf(
      NoteWithChildren(first, listOf(child, child.copy(id = 5, text = "Sibling"))),
      NoteWithChildren(older, listOf(child.copy(id = 6, parentId = older.id, text = "Other child"))),
    )
    val options = MarkdownExportOptions(includeDates = false)
    assertEquals(
      MarkdownPreview(
        "---\ndates:\n  - 2026-11-26\n  - 2026-11-25\ngroup: \"Personal\"\n---\n\n- Child\n  Continuation\n\n---\n\nOlder\n",
        hasMultipleDays = true,
        hasAudio = false,
      ),
      formatDayMarkdown(null, "Personal", notes, options, selectedIds = setOf(child.id, older.id)),
    )
    assertEquals(
      MarkdownPreview(
        "---\ndate: 2026-11-26\ngroup: \"Personal\"\n---\n\n${first.text}\n\n- Child\n  Continuation\n",
        hasMultipleDays = false,
        hasAudio = false,
      ),
      formatDayMarkdown(null, "Personal", notes, selectedIds = setOf(first.id, child.id)),
    )
  }

  @Test
  fun placesDateHeadingsBeforeTheFirstSelectedCardOfEachDayInExportOrder() {
    val older = first.copy(id = 3, day = day.minusDays(1))
    val child = older.copy(id = 4, parentId = older.id, groupId = null, day = null, text = "Child only")
    val notes = listOf(
      NoteWithChildren(first.copy(text = "A"), emptyList()),
      NoteWithChildren(first.copy(id = 5, text = "B"), emptyList()),
      NoteWithChildren(older, listOf(child)),
    )
    val selected = setOf(first.id, 5L, child.id)
    val options = MarkdownExportOptions(includeHeader = false)
    assertEquals(
      "## 2026-11-26\n\nA\n\n---\n\nB\n\n## 2026-11-25\n\n- Child only\n",
      formatDayMarkdown(null, "Personal", notes, options, selected).text,
    )
    val reversed = options.copy(reverseNotes = true, includeHeader = true, includeSeparators = false)
    assertEquals(
      "---\ndates:\n  - 2026-11-25\n  - 2026-11-26\ngroup: \"Personal\"\n---\n\n" +
        "## 2026-11-25\n\n- Child only\n\n## 2026-11-26\n\nB\n\nA\n",
      formatDayMarkdown(null, "Personal", notes, reversed, selected).text,
    )
  }

  @Test
  fun omitsHeaderAndNoteSeparatorsIndependently() {
    val notes = listOf(
      NoteWithChildren(first.copy(id = 3, text = "First card", sortOrder = 3), emptyList()),
      NoteWithChildren(first.copy(text = "Second card"), emptyList()),
    )

    assertEquals(
      "First card\n\n---\n\nSecond card\n",
      formatDayMarkdown(day, "Personal", notes, MarkdownExportOptions(includeHeader = false)).text,
    )
    assertEquals(
      "---\ndate: 2026-11-26\ngroup: \"Personal\"\n---\n\nFirst card\n\nSecond card\n",
      formatDayMarkdown(day, "Personal", notes, MarkdownExportOptions(includeSeparators = false)).text,
    )
    assertEquals(
      "First card\n\nSecond card\n",
      formatDayMarkdown(day, "Personal", notes, MarkdownExportOptions(includeHeader = false, includeSeparators = false)).text,
    )
    assertEquals("", formatDayMarkdown(day, "Personal", emptyList(), MarkdownExportOptions(includeHeader = false)).text)
  }

  @Test
  fun rendersOnlyTheHeaderOnAnEmptyDayAndAlwaysQuotesGroupNames() {
    val names = mapOf(
      "Personal" to "\"Personal\"",
      "Личные дела" to "\"Личные дела\"",
      "on" to "\"on\"",
      "2026-11-26" to "\"2026-11-26\"",
      "  Work: \"Projects\" #1\\A\nB\t " to "\"  Work: \\\"Projects\\\" #1\\\\A\\nB\\t \"",
      "A\u0085B\u2028C\u0001" to "\"A\\u0085B\\u2028C\\u0001\"",
    )
    for ((name, encoded) in names) {
      assertEquals("---\ndate: 2026-11-26\ngroup: $encoded\n---\n", formatDayMarkdown(day, name, emptyList()).text)
    }
  }
}
