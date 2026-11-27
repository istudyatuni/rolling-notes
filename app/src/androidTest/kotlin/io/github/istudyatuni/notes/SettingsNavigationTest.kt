package io.github.istudyatuni.notes

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso.pressBack
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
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

    composeTestRule.onNodeWithText(main.getString(R.string.backup_settings)).performClick()
    waitForSection(main.getString(R.string.backup_create), settingsTitle)
    composeTestRule.onNodeWithContentDescription(main.getString(R.string.back)).performClick()
    waitForSettings(settingsTitle)
    settingsRoot.assertIsDisplayed()

    pressBack()
    menu.assertIsDisplayed()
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
