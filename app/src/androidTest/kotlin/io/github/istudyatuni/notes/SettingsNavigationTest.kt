package io.github.istudyatuni.notes

import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.espresso.Espresso.pressBack
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SettingsNavigationTest {
  @get:Rule val composeTestRule = createAndroidComposeRule<MainActivity>()

  @Test
  fun opensSettingsInSeparateActivityAndReturnsToNotes() {
    val main = composeTestRule.activity
    val menu = composeTestRule.onNodeWithContentDescription(main.getString(R.string.more_options))
    val settingsTitle = main.getString(R.string.settings)

    menu.performClick()
    composeTestRule.onNodeWithText(settingsTitle).performClick()
    val settingsRoot = composeTestRule.onNodeWithText(main.getString(R.string.groups_settings_description))
    settingsRoot.assertIsDisplayed()
    composeTestRule.runOnIdle {
      val activities = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
      assertTrue(activities.any { it is SettingsActivity })
    }

    settingsRoot.performClick()
    waitForSection(main.getString(R.string.create_group), settingsTitle)
    pressBack()
    waitForSettings(settingsTitle)
    settingsRoot.assertIsDisplayed()

    composeTestRule.onNodeWithText(main.getString(R.string.tags_settings_description)).performClick()
    val tagOption = main.getString(R.string.search_on_tag_tap)
    waitForSection(tagOption, settingsTitle)
    composeTestRule.onNodeWithText(main.getString(R.string.manage_tags)).performClick()
    waitForSection(main.getString(R.string.create_tag), tagOption)
    composeTestRule.onNodeWithContentDescription(main.getString(R.string.back)).performClick()
    waitForSection(tagOption, main.getString(R.string.create_tag))
    pressBack()
    waitForSettings(settingsTitle)

    composeTestRule.onNodeWithText(main.getString(R.string.backup_settings)).performScrollTo().performClick()
    waitForSection(main.getString(R.string.backup_create), settingsTitle)
    composeTestRule.onNodeWithContentDescription(main.getString(R.string.back)).performClick()
    waitForSettings(settingsTitle)
    settingsRoot.performScrollTo().assertIsDisplayed()

    pressBack()
    menu.assertIsDisplayed()
  }

  @Test
  fun backupDialogIncludesArticlesByDefaultEachTime() {
    val main = composeTestRule.activity
    val settings = main.getString(R.string.settings)
    val create = main.getString(R.string.backup_create)
    val articles = composeTestRule.onNodeWithText(main.getString(R.string.backup_include_articles))
    composeTestRule.onNodeWithContentDescription(main.getString(R.string.more_options)).performClick()
    composeTestRule.onNodeWithText(settings).performClick()
    composeTestRule.onNodeWithText(main.getString(R.string.backup_settings)).performScrollTo().performClick()
    waitForSection(create, settings)

    composeTestRule.onNodeWithText(create).performClick()
    articles.assertIsOn().performClick().assertIsOff()
    composeTestRule.onNodeWithText(main.getString(R.string.cancel)).performClick()
    articles.assertDoesNotExist()
    composeTestRule.onNodeWithText(create).performClick()
    articles.assertIsOn()
    pressBack()
    articles.assertDoesNotExist()
  }

  @Test
  fun changesTabSizeInArticleSettings() {
    val main = composeTestRule.activity
    val repository = (main.application as NotesApplication).notesRepository
    val original = repository.articleTabSize.value
    val newSize = if (original == 2) 1 else 2
    val settingsTitle = main.getString(R.string.settings)
    val tabSize = main.getString(R.string.article_tab_size)
    val articles = composeTestRule.onNodeWithText(main.getString(R.string.article_settings_description))
    val option = composeTestRule.onNodeWithText(tabSize)
    try {
      composeTestRule.onNodeWithContentDescription(main.getString(R.string.more_options)).performClick()
      composeTestRule.onNodeWithText(settingsTitle).performClick()
      articles.performScrollTo().performClick()
      waitForSection(tabSize, settingsTitle)
      option.assert(hasText(original.toString())).performClick()
      composeTestRule.onNodeWithText(newSize.toString()).performClick()
      option.assert(hasText(newSize.toString()))
      val manage = main.getString(R.string.manage_articles)
      composeTestRule.onNodeWithText(manage).performScrollTo().performClick()
      waitForSection(manage, tabSize)
      pressBack()
      waitForSection(tabSize, settingsTitle)
      pressBack()
      waitForSettings(settingsTitle)
      articles.performScrollTo().performClick()
      waitForSection(tabSize, settingsTitle)
      option.assert(hasText(newSize.toString()))
    } finally {
      repository.setArticleTabSize(original)
    }
  }

  @Test
  fun deletingATagStartsInEditorAndCancelPreservesChanges() {
    val main = composeTestRule.activity
    val repository = (main.application as NotesApplication).notesRepository
    val name = "Test-${UUID.randomUUID()}"
    val id = runBlocking { repository.addTag(name, 0x123456) }
    try {
      composeTestRule.onNodeWithContentDescription(main.getString(R.string.more_options)).performClick()
      composeTestRule.onNodeWithText(main.getString(R.string.settings)).performClick()
      composeTestRule.onNodeWithText(main.getString(R.string.tags_settings_description)).performClick()
      waitForSection(main.getString(R.string.search_on_tag_tap), main.getString(R.string.settings))
      composeTestRule.onNodeWithText(main.getString(R.string.manage_tags)).performClick()
      waitForSection(main.getString(R.string.create_tag), main.getString(R.string.search_on_tag_tap))
      composeTestRule.onNodeWithText(main.getString(R.string.search_tags)).performTextReplacement(name)
      val deleteLabel = main.getString(R.string.delete_note)
      val delete = composeTestRule.onNodeWithText(deleteLabel)
      delete.assertDoesNotExist()
      composeTestRule.onNodeWithText(main.getString(R.string.tag_usage, 0)).performClick()
      val cancel = composeTestRule.onNodeWithText(main.getString(R.string.cancel))
      assertTrue(delete.fetchSemanticsNode().boundsInRoot.right <= cancel.fetchSemanticsNode().boundsInRoot.left)
      composeTestRule.onNodeWithText(main.getString(R.string.tag_name)).performTextReplacement("Draft")
      delete.performClick()
      composeTestRule.onNodeWithText(main.getString(R.string.delete_tag_message, 0)).assertIsDisplayed()
      pressBack()
      composeTestRule.onNodeWithText(main.getString(R.string.tag_name)).assert(hasText("Draft"))
      delete.performClick()
      val confirmation = isDialog() and hasAnyDescendant(hasText(main.getString(R.string.delete_tag_title, name)))
      composeTestRule.onNode(hasText(deleteLabel) and hasAnyAncestor(confirmation)).performClick()
      composeTestRule.waitUntil(5_000) {
        composeTestRule.onAllNodesWithText(main.getString(R.string.tag_usage, 0)).fetchSemanticsNodes().isEmpty()
      }
    } finally {
      runBlocking { repository.deleteTag(id) }
    }
  }

  private fun waitForSection(content: String, settingsTitle: String) {
    composeTestRule.waitUntil(5_000) {
      composeTestRule.onAllNodesWithText(content).fetchSemanticsNodes().isNotEmpty() &&
        composeTestRule.onAllNodesWithText(settingsTitle).fetchSemanticsNodes().isEmpty()
    }
    composeTestRule.onNodeWithText(content).assertIsDisplayed()
  }

  private fun waitForSettings(settingsTitle: String) {
    composeTestRule.waitUntil(5_000) {
      composeTestRule.onAllNodesWithText(settingsTitle).fetchSemanticsNodes().isNotEmpty()
    }
  }
}
