package io.github.istudyatuni.notes

import android.content.Intent
import android.view.ViewGroup
import android.webkit.WebView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.core.view.descendants
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.Espresso.pressBackUnconditionally
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.longClick
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ArticleReaderTest {
  @get:Rule val compose = createEmptyComposeRule()
  private val app = ApplicationProvider.getApplicationContext<NotesApplication>()

  // Espresso taps the WebView's center. Keep the actual link text there even after scrolling.
  private val centeredLink = "position:fixed;inset:0;display:flex;align-items:center;justify-content:center"

  @Test
  fun menuShowsBrowserAndSourceOfTheRenderedArticle() {
    val body = """<p>Text<img src="images/0" alt=""></p>""" +
      "<figure><code>fn example() {\n    work(); }</code></figure>"
    withReader(body) {
      compose.onNodeWithContentDescription(app.getString(R.string.article_contents)).assertDoesNotExist()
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
  fun longPressShowsTheTappedLinksTextAboveTheAddress() {
    val url = "https://example.org/details"
    val body = """
      <a href="$url" style="$centeredLink">Подробнее</a>
      <h2>Раздел</h2><a href="$url">Другая подпись</a>
    """.trimIndent()
    withReader(body) { scenario ->
      val ready = hasContentDescription(app.getString(R.string.article_contents)) and isEnabled()
      compose.waitUntil(5_000) { compose.onAllNodes(ready).fetchSemanticsNodes().isNotEmpty() }
      waitForReaderFrame(scenario)
      onView(isAssignableFrom(WebView::class.java)).perform(longClick())
      compose.waitUntil(5_000) { compose.onAllNodesWithText(url).fetchSemanticsNodes().isNotEmpty() }
      val label = compose.onNodeWithText("Подробнее").assertIsDisplayed()
      val address = compose.onNodeWithText(url).assertIsDisplayed()
      assertTrue(label.fetchSemanticsNode().boundsInRoot.bottom <= address.fetchSemanticsNode().boundsInRoot.top)
    }
  }

  @Test
  fun articleSupportsPinchZoomWithoutFloatingButtons() {
    withReader("<h2>Раздел</h2><p>Текст статьи</p>") { scenario ->
      val ready = hasContentDescription(app.getString(R.string.article_contents)) and isEnabled()
      compose.waitUntil(5_000) { compose.onAllNodes(ready).fetchSemanticsNodes().isNotEmpty() }
      scenario.onActivity { activity ->
        val reader = activity.readerView()
        assertTrue(reader.settings.supportZoom())
        assertTrue(reader.settings.builtInZoomControls)
        assertFalse(reader.settings.displayZoomControls)
        assertTrue(reader.zoomIn())
      }
    }
  }

  @Test
  fun backDismissesContentsThenRetracesJumpsBeforeClosingTheArticle() {
    val paragraphs = "<p>Длинная статья</p>".repeat(100)
    withReader("<h2>Начало</h2>$paragraphs<h3>Часть <em>вторая</em></h3>$paragraphs") { scenario ->
      val contents = hasContentDescription(app.getString(R.string.article_contents)) and isEnabled()
      compose.waitUntil(5_000) { compose.onAllNodes(contents).fetchSemanticsNodes().isNotEmpty() }
      val button = compose.onNode(contents)
      val section = compose.onNodeWithText("Часть вторая")
      button.performClick()
      section.assertIsDisplayed()
      pressBack()
      section.assertDoesNotExist()

      button.performClick()
      section.performClick()
      section.assertDoesNotExist()
      waitForScroll(scenario) { scrollY > height }
      button.performClick()
      compose.onNodeWithText("A & B").performClick()
      waitForScroll(scenario) { scrollY == 0 }

      button.performClick()
      section.assertIsDisplayed()
      pressBack()
      section.assertDoesNotExist()
      waitForScroll(scenario) { scrollY == 0 }
      pressBack()
      waitForScroll(scenario) { scrollY > height }
      pressBack()
      waitForScroll(scenario) { scrollY == 0 }
      pressBackUnconditionally()
      compose.waitUntil(5_000) { scenario.state == Lifecycle.State.DESTROYED }
    }
  }

  @Test
  fun backFromAnInternalLinkReturnsToThePreviousReadingPosition() {
    val body = """
      <a href="#ref-note" style="$centeredLink">Сноска</a>
      <p>${"Текст статьи. ".repeat(600)}</p>
      <h2 id="ref-note">Примечание</h2>
    """.trimIndent()
    withReader(body) { scenario ->
      val ready = hasContentDescription(app.getString(R.string.article_contents)) and isEnabled()
      compose.waitUntil(5_000) { compose.onAllNodes(ready).fetchSemanticsNodes().isNotEmpty() }
      var previousY = 0
      scenario.onActivity { activity ->
        val reader = activity.readerView()
        previousY = reader.height / 4
        reader.scrollTo(0, previousY)
      }
      waitForScroll(scenario) { previousY > 0 && abs(scrollY - previousY) <= 2 }
      waitForReaderFrame(scenario)
      onView(isAssignableFrom(WebView::class.java)).perform(click())
      waitForScroll(scenario) { scrollY > height }
      pressBack()
      waitForScroll(scenario) { abs(scrollY - previousY) <= 2 }
    }
  }

  private fun ArticleActivity.readerView() =
    (window.decorView as ViewGroup).descendants.filterIsInstance<WebView>().single()

  private fun waitForReaderFrame(scenario: ActivityScenario<ArticleActivity>) {
    val rendered = CountDownLatch(1)
    scenario.onActivity { activity ->
      activity.readerView().postVisualStateCallback(0, object : WebView.VisualStateCallback() {
        override fun onComplete(requestId: Long) = rendered.countDown()
      })
    }
    assertTrue("WebView did not render the article", rendered.await(5, TimeUnit.SECONDS))
  }

  private fun waitForScroll(scenario: ActivityScenario<ArticleActivity>, reachedPosition: WebView.() -> Boolean) {
    compose.waitUntil(5_000) {
      var reached = false
      scenario.onActivity { activity -> reached = activity.readerView().reachedPosition() }
      reached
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

  private fun withReader(body: String, checkReader: (ActivityScenario<ArticleActivity>) -> Unit) {
    val uuid = UUID.randomUUID().toString()
    val directory = File(app.articles.directory, uuid)
    val intent = Intent(app, ArticleActivity::class.java)
      .putExtra("uuid", uuid).putExtra("url", "https://example.org/news").putExtra("title", "A & B")
    try {
      directory.mkdirs()
      File(directory, "article.html").writeText(body)
      ActivityScenario.launch<ArticleActivity>(intent).use { scenario ->
        compose.waitUntil(5_000) {
          compose.onAllNodesWithText("example.org").fetchSemanticsNodes().isNotEmpty()
        }
        checkReader(scenario)
      }
    } finally {
      directory.deleteRecursively()
    }
  }
}
