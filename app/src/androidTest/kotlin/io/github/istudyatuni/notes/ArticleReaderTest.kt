package io.github.istudyatuni.notes

import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.pressBack
import java.io.File
import java.util.UUID
import org.junit.Rule
import org.junit.Test

class ArticleReaderTest {
  @get:Rule val compose = createEmptyComposeRule()
  private val app = ApplicationProvider.getApplicationContext<NotesApplication>()

  @Test
  fun menuShowsBrowserAndSourceOfTheRenderedArticle() {
    val body = """<p>Text<img src="images/0" alt=""></p>""" +
      "<figure><code>fn example() {\n    work(); }</code></figure>"
    withReader(body) {
      val menu = compose.onNodeWithContentDescription(app.getString(R.string.article_options))
      val browser = compose.onNodeWithText(app.getString(R.string.article_browser))
      browser.assertDoesNotExist()
      menu.performClick()
      browser.assertIsDisplayed()
      compose.onNodeWithText(app.getString(R.string.article_view_source)).performClick()
      compose.onNodeWithText("<!doctype html>", substring = true).assertIsDisplayed()
      val source = compose.onNodeWithText("<h1>A &amp; B</h1>$body", substring = true)
      source.assertIsDisplayed()
      pressBack()
      source.assertDoesNotExist()
      menu.assertIsDisplayed()
    }
  }

  @Test
  fun searchesRenderedTextAndWrapsInBothDirections() {
    withReader("<p>Текст</p><p>Другой текст</p>") {
      compose.onNodeWithContentDescription(app.getString(R.string.article_search)).performClick()
      val field = compose.onNode(hasSetTextAction())
      field.performTextReplacement("текст")
      waitForCount(1, 2)
      compose.onNodeWithContentDescription(app.getString(R.string.article_search_previous)).performClick()
      waitForCount(2, 2)
      val next = compose.onNodeWithContentDescription(app.getString(R.string.article_search_next))
      next.performClick()
      waitForCount(1, 2)

      field.performTextReplacement("<p>")
      waitForCount(0, 0)
      compose.onNodeWithContentDescription(app.getString(R.string.clear_note_search)).performClick()
      next.assertDoesNotExist()
      compose.onNodeWithContentDescription(app.getString(R.string.close_note_search)).performClick()
      compose.onNodeWithText("example.org").assertIsDisplayed()
      compose.onNodeWithContentDescription(app.getString(R.string.article_options)).assertIsDisplayed()
    }
  }

  private fun waitForCount(current: Int, total: Int) {
    val label = app.getString(R.string.article_search_count, current, total)
    compose.waitUntil(5_000) { compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
  }

  private fun withReader(body: String, checkReader: () -> Unit) {
    val uuid = UUID.randomUUID().toString()
    val directory = File(app.articles.directory, uuid)
    val intent = Intent(app, ArticleActivity::class.java)
      .putExtra("uuid", uuid).putExtra("url", "https://example.org/news").putExtra("title", "A & B")
    try {
      directory.mkdirs()
      File(directory, "article.html").writeText(body)
      ActivityScenario.launch<ArticleActivity>(intent).use {
        compose.waitUntil(5_000) {
          compose.onAllNodesWithText("example.org").fetchSemanticsNodes().isNotEmpty()
        }
        checkReader()
      }
    } finally {
      directory.deleteRecursively()
    }
  }
}
