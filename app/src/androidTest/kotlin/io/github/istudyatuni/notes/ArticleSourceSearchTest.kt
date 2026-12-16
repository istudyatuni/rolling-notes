package io.github.istudyatuni.notes

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import io.github.istudyatuni.notes.ui.settings.SvgSourceButton
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ArticleSourceSearchTest {
  @get:Rule val compose = createComposeRule()
  @get:Rule val folder = TemporaryFolder()
  private val context = ApplicationProvider.getApplicationContext<Context>()

  @Test
  fun inspectorOpensSavedSvgAsSearchableText() {
    val svg = """<svg xmlns="http://www.w3.org/2000/svg"><text>Схема</text></svg>"""
    val file = folder.newFile("12").apply { writeText(svg) }
    compose.setContent { SvgSourceButton(file) }
    val button = compose.onNodeWithContentDescription(context.getString(R.string.article_view_svg_source))
    button.performClick()
    compose.waitUntil(5_000) { compose.onAllNodesWithText(svg).fetchSemanticsNodes().isNotEmpty() }
    compose.onNodeWithText(context.getString(R.string.article_svg_source, "12")).assertIsDisplayed()
    compose.onNodeWithContentDescription(context.getString(R.string.article_source_search)).performClick()
    compose.onNode(hasSetTextAction()).performTextReplacement("схема")
    waitForCount(1, 1)
    compose.onNodeWithContentDescription(context.getString(R.string.close_note_search)).performClick()
    compose.onNodeWithContentDescription(context.getString(R.string.back)).performClick()
    compose.onNodeWithText(svg).assertDoesNotExist()
    button.assertIsDisplayed()
  }

  @Test
  fun findsMatchesAcrossScreensAndWrapsInBothDirections() {
    val html = "<p>First</p>" + "x".repeat(SOURCE_BLOCK_SIZE * 3) + "<P>Last</P>"
    compose.setContent { ArticleSourceDialog(html, onDismiss = {}) }
    compose.onNodeWithContentDescription(context.getString(R.string.article_source_search)).performClick()
    val field = compose.onNode(hasSetTextAction())
    field.performTextReplacement("<p>")
    waitForCount(1, 2)

    val previous = compose.onNodeWithContentDescription(context.getString(R.string.article_search_previous))
    val next = compose.onNodeWithContentDescription(context.getString(R.string.article_search_next))
    previous.performClick()
    waitForCount(2, 2)
    compose.onNodeWithText("Last", substring = true).assertIsDisplayed()
    next.performClick()
    waitForCount(1, 2)
    compose.onNodeWithText("First", substring = true).assertIsDisplayed()

    field.performTextReplacement("missing")
    waitForCount(0, 0)
    compose.onNodeWithContentDescription(context.getString(R.string.clear_note_search)).performClick()
    next.assertDoesNotExist()
    compose.onNodeWithContentDescription(context.getString(R.string.close_note_search)).performClick()
    compose.onNodeWithText(context.getString(R.string.article_source)).assertIsDisplayed()
  }

  private fun waitForCount(current: Int, total: Int) {
    val label = context.getString(R.string.article_search_count, current, total)
    compose.waitUntil(5_000) { compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
  }
}
