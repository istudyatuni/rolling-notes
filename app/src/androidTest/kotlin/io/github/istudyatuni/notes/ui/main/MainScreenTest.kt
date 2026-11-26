package io.github.istudyatuni.notes.ui.main

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import io.github.istudyatuni.notes.R
import io.github.istudyatuni.notes.data.Group
import io.github.istudyatuni.notes.data.Note
import io.github.istudyatuni.notes.data.NoteWithChildren
import java.time.LocalDate
import java.time.OffsetDateTime
import org.junit.Rule
import org.junit.Test

class MainScreenTest {
  @get:Rule val composeTestRule = createAndroidComposeRule<ComponentActivity>()

  private val group = Group(id = 1, name = null, iconKey = "person", sortOrder = 1)

  @Test
  fun showsEmptyDayWithLocalizedGroupName() {
    val activity = composeTestRule.activity
    val groupName = activity.getString(R.string.default_group_name)
    val message = activity.getString(R.string.empty_notes, groupName)

    composeTestRule.setContent { MainScreen(MainScreenUiState.Success(group, emptyList())) }

    composeTestRule.onNodeWithText(message).assertExists()
  }

  @Test
  fun showsSavedCardAndItsChild() {
    val createdAt = OffsetDateTime.parse("2026-11-26T01:23:00+03:00")
    val note = Note(
      id = 1,
      text = "Root note",
      createdAt = createdAt,
      createdZoneId = createdAt.offset,
      groupId = group.id,
      day = LocalDate.of(2026, 11, 26),
      sortOrder = 1,
    )
    val child = note.copy(id = 2, text = "Child note", groupId = null, day = null, parentId = note.id)

    composeTestRule.setContent {
      MainScreen(MainScreenUiState.Success(group, listOf(NoteWithChildren(note, listOf(child)))))
    }

    composeTestRule.onNodeWithText(note.text).assertExists()
    composeTestRule.onNodeWithText(child.text).assertExists()
  }
}
