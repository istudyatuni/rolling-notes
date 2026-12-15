package io.github.istudyatuni.notes

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.ContextThemeWrapper
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.longClick
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineArticleTest {
  @Test
  fun rendersCachedSvgForTheReaderTheme() {
    checkPicture(android.R.style.Theme_Material_Light_NoActionBar, Color.RED)
    checkPicture(android.R.style.Theme_Material_NoActionBar, Color.BLUE)
  }

  private fun checkPicture(theme: Int, expectedColor: Int) {
    val rendered = CountDownLatch(1)
    ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
      lateinit var reader: WebView
      lateinit var directory: File
      scenario.onActivity { activity ->
        directory = Files.createTempDirectory(activity.cacheDir.toPath(), "article").toFile()
        for ((index, color) in listOf("#ff0000", "#0000ff").withIndex()) {
          File(directory, index.toString()).writeText("""
            <svg xmlns="http://www.w3.org/2000/svg" width="100" height="100">
              <rect width="100" height="100" fill="$color"/>
            </svg>
          """.trimIndent())
        }
        reader = WebView(ContextThemeWrapper(activity, theme))
        activity.setContentView(reader)
        val html = """
          <meta name="color-scheme" content="light dark">
          <body style="margin:0"><picture>
            <source media="(prefers-color-scheme: dark)" srcset="images/1">
            <img src="images/0" alt="">
          </picture></body>
        """.trimIndent()
        reader.loadOfflineArticle(directory, html, onReady = { view ->
          view.postVisualStateCallback(0, object : WebView.VisualStateCallback() {
            override fun onComplete(requestId: Long) = rendered.countDown()
          })
        }) { _, _ -> }
      }
      try {
        assertTrue(rendered.await(10, TimeUnit.SECONDS))
        scenario.onActivity {
          val bitmap = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888)
          reader.draw(Canvas(bitmap))
          assertEquals(expectedColor, bitmap.getPixel(10, 10))
        }
      } finally {
        scenario.onActivity {
          (reader.parent as? ViewGroup)?.removeView(reader)
          reader.destroy()
        }
        directory.deleteRecursively()
      }
    }
  }

  @Test
  fun longPressOnArticleLinkReturnsItsTextAndFullUrl() {
    checkLinkLongPress("<strong>Текст ссылки</strong>", expectedText = "Текст ссылки")
  }

  @Test
  fun longPressOnLinkedImageReturnsTheAnchorInsteadOfTheCachedImageUrl() {
    checkLinkLongPress("""<img src="images/0" style="width:100%;height:100%">""", expectedText = null)
  }

  private fun checkLinkLongPress(linkContent: String, expectedText: String?) {
    val rendered = CountDownLatch(1)
    val title = "Сохранённая статья"
    val url = "https://example.com/" + "a".repeat(150) + "?query=42#part"
    val links = LinkedBlockingQueue<Pair<String, String?>>()
    ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
      lateinit var reader: WebView
      lateinit var directory: File
      scenario.onActivity { activity ->
        directory = Files.createTempDirectory(activity.cacheDir.toPath(), "article").toFile()
        File(directory, "0").outputStream().use {
          Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        reader = WebView(activity)
        activity.setContentView(reader)
        reader.webChromeClient = object : WebChromeClient() {
          override fun onReceivedTitle(view: WebView, pageTitle: String?) {
            if (pageTitle == title) {
              view.postVisualStateCallback(0, object : WebView.VisualStateCallback() {
                override fun onComplete(requestId: Long) = rendered.countDown()
              })
            }
          }
        }
        val html = """
          <title>$title</title>
          <a href="$url" style="position:fixed;top:0;left:0;width:100%;height:100%;
             display:flex;align-items:center;justify-content:center">$linkContent</a>
        """.trimIndent()
        reader.loadOfflineArticle(directory, html) { link, text -> links.offer(link.toString() to text) }
        assertTrue(reader.settings.blockNetworkLoads)
        assertFalse(reader.settings.javaScriptEnabled)
      }
      try {
        assertTrue("WebView did not render the saved HTML", rendered.await(10, TimeUnit.SECONDS))
        onView(isAssignableFrom(WebView::class.java)).perform(longClick())
        assertEquals(url to expectedText, links.poll(5, TimeUnit.SECONDS))
      } finally {
        scenario.onActivity {
          (reader.parent as? ViewGroup)?.removeView(reader)
          reader.destroy()
        }
        directory.deleteRecursively()
      }
    }
  }
}
