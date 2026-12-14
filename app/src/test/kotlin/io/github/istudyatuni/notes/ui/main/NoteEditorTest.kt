package io.github.istudyatuni.notes.ui.main

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class NoteEditorTest {
  @Test
  fun insertsIsoDateAtCursorWithoutChangingSurroundingText() {
    val input = TextFieldValue("[]", selection = TextRange(1))
    val result = input.insertDate(LocalDate.of(2027, 1, 5))

    assertEquals("[2027-01-05]", result.text)
    assertEquals(TextRange(11), result.selection)
  }

  @Test
  fun replacesReversedSelectionAndMovesCursorPastTheDate() {
    val input = TextFieldValue("Due then.", selection = TextRange(8, 4))
    val result = input.insertDate(LocalDate.of(2026, 12, 14))

    assertEquals("Due 2026-12-14.", result.text)
    assertEquals(TextRange(14), result.selection)
  }
}
