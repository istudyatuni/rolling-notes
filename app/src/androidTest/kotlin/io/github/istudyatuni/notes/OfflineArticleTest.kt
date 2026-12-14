package io.github.istudyatuni.notes

import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.test.core.app.ActivityScenario
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineArticleTest {
  @Test
  fun webViewRendersTheSavedDocumentWithNetworkDisabled() {
    val rendered = CountDownLatch(1)
    val title = "Сохранённая статья"
    ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
      lateinit var reader: WebView
      scenario.onActivity { activity ->
        reader = WebView(activity)
        activity.setContentView(reader)
        reader.webChromeClient = object : WebChromeClient() {
          override fun onReceivedTitle(view: WebView, pageTitle: String?) {
            if (pageTitle == title) rendered.countDown()
          }
        }
        reader.loadOfflineArticle(activity.cacheDir, "<title>$title</title><p>Текст статьи</p>")
        assertTrue(reader.settings.blockNetworkLoads)
      }
      try {
        assertTrue("WebView did not render the saved HTML", rendered.await(10, TimeUnit.SECONDS))
      } finally {
        scenario.onActivity {
          (reader.parent as? ViewGroup)?.removeView(reader)
          reader.destroy()
        }
      }
    }
  }
}
