package io.github.istudyatuni.notes

import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.pressBack
import java.io.File
import java.util.UUID
import org.junit.Rule
import org.junit.Test

class ArticleReaderTest {
  @get:Rule val compose = createEmptyComposeRule()

  @Test
  fun menuShowsBrowserAndSourceOfTheRenderedArticle() {
    val app = ApplicationProvider.getApplicationContext<NotesApplication>()
    val uuid = UUID.randomUUID().toString()
    val directory = File(app.articles.directory, uuid)
    val body = """<p>Text<img src="images/0" alt=""></p>"""
    val intent = Intent(app, ArticleActivity::class.java)
      .putExtra("uuid", uuid).putExtra("url", "https://example.org/news").putExtra("title", "A & B")
    try {
      directory.mkdirs()
      File(directory, "article.html").writeText(body)
      ActivityScenario.launch<ArticleActivity>(intent).use {
        compose.waitUntil(5_000) {
          compose.onAllNodesWithText("example.org").fetchSemanticsNodes().isNotEmpty()
        }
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
    } finally {
      directory.deleteRecursively()
    }
  }
}
