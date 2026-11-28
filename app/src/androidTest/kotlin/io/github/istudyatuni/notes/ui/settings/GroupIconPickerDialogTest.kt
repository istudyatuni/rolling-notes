package io.github.istudyatuni.notes.ui.settings

import android.graphics.drawable.VectorDrawable
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.assertion.ViewAssertions.doesNotExist
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
import io.github.istudyatuni.notes.ui.DEFAULT_GROUP_ICON_KEY
import io.github.istudyatuni.notes.ui.groupIconDrawables
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class GroupIconPickerDialogTest {
  @get:Rule val composeTestRule = createAndroidComposeRule<ComponentActivity>()

  @Test
  fun defaultGroupIconsResolveToPackagedLucideDrawables() {
    val resources = composeTestRule.activity.resources
    val defaults = mapOf(DEFAULT_GROUP_ICON_KEY to "lucide_ic_list", "user" to "lucide_ic_user")

    for ((key, name) in defaults) {
      val drawable = checkNotNull(groupIconDrawables[key]) { "Missing Lucide drawable for $key" }
      assertEquals(name, resources.getResourceEntryName(drawable))
      assertTrue(resources.getDrawable(drawable, null) is VectorDrawable)
    }
  }

  @Test
  fun filtersPackagedLucideCatalogAndSelectsMatchingIcon() {
    var selection: String? = null
    composeTestRule.setContent {
      GroupIconPickerDialog(
        selectedKey = "list",
        onSelect = { selection = it },
        onDismiss = {},
      )
    }

    val search = composeTestRule.onNode(hasSetTextAction()).assertIsDisplayed()
    fun icon(name: String) = onView(withContentDescription(name)).inRoot(isDialog())

    icon("a arrow down").check(matches(isDisplayed()))
    search.performClick().performTextInput("OOK OP")
    composeTestRule.waitForIdle()
    icon("a arrow down").check(doesNotExist())
    icon("book open").check(matches(isDisplayed())).perform(click())
    composeTestRule.runOnIdle { assertEquals("book-open", selection) }
  }
}
