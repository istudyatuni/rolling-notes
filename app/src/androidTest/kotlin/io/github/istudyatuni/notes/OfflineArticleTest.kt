package io.github.istudyatuni.notes

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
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
  fun rendersCachedSvgOffline() {
    val rendered = CountDownLatch(1)
    ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
      lateinit var reader: WebView
      lateinit var directory: File
      scenario.onActivity { activity ->
        directory = Files.createTempDirectory(activity.cacheDir.toPath(), "article").toFile()
        File(directory, "0").writeText("""
          <svg xmlns="http://www.w3.org/2000/svg" width="100" height="100">
            <rect width="100" height="100" fill="#ff0000"/>
          </svg>
        """.trimIndent())
        reader = WebView(activity)
        activity.setContentView(reader)
        val html = """<body style="margin:0"><img src="images/0"></body>"""
        reader.loadOfflineArticle(directory, html, onReady = { view ->
          view.postVisualStateCallback(0, object : WebView.VisualStateCallback() {
            override fun onComplete(requestId: Long) = rendered.countDown()
          })
        }) {}
      }
      try {
        assertTrue(rendered.await(10, TimeUnit.SECONDS))
        scenario.onActivity {
          val bitmap = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888)
          reader.draw(Canvas(bitmap))
          assertEquals(Color.RED, bitmap.getPixel(10, 10))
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
  fun longPressOnArticleLinkReturnsTheFullUrl() {
    checkLinkLongPress("Текст ссылки")
  }

  @Test
  fun longPressOnLinkedImageReturnsTheAnchorInsteadOfTheCachedImageUrl() {
    checkLinkLongPress("""<img src="images/0" style="width:100%;height:100%">""")
  }

  private fun checkLinkLongPress(linkContent: String) {
    val rendered = CountDownLatch(1)
    val title = "Сохранённая статья"
    val url = "https://example.com/" + "a".repeat(150) + "?query=42#part"
    val links = LinkedBlockingQueue<String>()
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
        reader.loadOfflineArticle(directory, html) { links.offer(it.toString()) }
        assertTrue(reader.settings.blockNetworkLoads)
        assertFalse(reader.settings.javaScriptEnabled)
      }
      try {
        assertTrue("WebView did not render the saved HTML", rendered.await(10, TimeUnit.SECONDS))
        onView(isAssignableFrom(WebView::class.java)).perform(longClick())
        assertEquals(url, links.poll(5, TimeUnit.SECONDS))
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
