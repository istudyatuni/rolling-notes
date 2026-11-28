package io.github.istudyatuni.notes.ui.main

import io.github.istudyatuni.notes.data.MarkdownExportOptions
import io.github.istudyatuni.notes.data.Note
import io.github.istudyatuni.notes.data.NoteWithChildren
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Test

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

    assertEquals(header + "Top card\n\n---\n\n" + cardWithChildren, formatDayMarkdown(day, "Личное", notes))
    assertEquals(
      header + cardWithChildren + "\n---\n\nTop card\n",
      formatDayMarkdown(day, "Личное", notes, MarkdownExportOptions(reverseNotes = true)),
    )
  }

  @Test
  fun exportsOnlyCheckedCardsAndSubnotesAcrossDays() {
    val child = first.copy(id = 3, text = "Child\nContinuation", groupId = null, day = null, parentId = first.id)
    val older = first.copy(id = 4, text = "Older", day = day.minusDays(1))
    val notes = listOf(
      NoteWithChildren(first, listOf(child, child.copy(id = 5, text = "Sibling"))),
      NoteWithChildren(older, listOf(child.copy(id = 6, parentId = older.id, text = "Other child"))),
    )
    assertEquals(
      "---\ndates: [2026-11-26, 2026-11-25]\ngroup: \"Personal\"\n---\n\n- Child\n  Continuation\n\n---\n\nOlder\n",
      formatDayMarkdown(null, "Personal", notes, selectedIds = setOf(child.id, older.id)),
    )
    assertEquals(
      "---\ndate: 2026-11-26\ngroup: \"Personal\"\n---\n\n${first.text}\n\n- Child\n  Continuation\n",
      formatDayMarkdown(null, "Personal", notes, selectedIds = setOf(first.id, child.id)),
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
      formatDayMarkdown(day, "Personal", notes, MarkdownExportOptions(includeHeader = false)),
    )
    assertEquals(
      "---\ndate: 2026-11-26\ngroup: \"Personal\"\n---\n\nFirst card\n\nSecond card\n",
      formatDayMarkdown(day, "Personal", notes, MarkdownExportOptions(includeSeparators = false)),
    )
    assertEquals(
      "First card\n\nSecond card\n",
      formatDayMarkdown(day, "Personal", notes, MarkdownExportOptions(includeHeader = false, includeSeparators = false)),
    )
    assertEquals("", formatDayMarkdown(day, "Personal", emptyList(), MarkdownExportOptions(includeHeader = false)))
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
      assertEquals("---\ndate: 2026-11-26\ngroup: $encoded\n---\n", formatDayMarkdown(day, name, emptyList()))
    }
  }
}
