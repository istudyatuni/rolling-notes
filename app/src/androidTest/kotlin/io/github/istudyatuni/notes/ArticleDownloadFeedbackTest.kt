package io.github.istudyatuni.notes

import android.content.Context
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import io.github.istudyatuni.notes.article.DownloadIssue
import io.github.istudyatuni.notes.article.DownloadReport
import io.github.istudyatuni.notes.article.DownloadedArticle
import io.github.istudyatuni.notes.article.ImageFailure
import io.github.istudyatuni.notes.ui.main.ArticleDownloadFeedback
import org.junit.Rule
import org.junit.Test

class ArticleDownloadFeedbackTest {
  @get:Rule val compose = createComposeRule()
  private val context = ApplicationProvider.getApplicationContext<Context>()

  @Test
  fun reportsWaitForUndoAndOpenDetailsForTheRightDownload() {
    val host = SnackbarHostState()
    var undo by mutableStateOf(true)
    var reports by mutableStateOf(listOf(
      DownloadReport("https://example.org/a", DownloadIssue(R.string.download_http, "HTTP 403")),
      DownloadReport(
        "https://example.org/b",
        article = DownloadedArticle(
          "Story", 512, 1,
          listOf(ImageFailure("https://example.org/photo", DownloadIssue(R.string.download_http, "HTTP 404"), 1)),
        ),
      ),
    ))
    compose.setContent {
      SnackbarHost(host)
      reports.firstOrNull()?.let { report ->
        ArticleDownloadFeedback(report, host, undo) { reports = reports.drop(1) }
      }
    }
    val details = compose.onNodeWithText(context.getString(R.string.download_details))
    val close = compose.onNodeWithText(context.getString(R.string.close))
    details.assertDoesNotExist()
    compose.runOnIdle { undo = false }
    compose.onNodeWithText(context.getString(R.string.article_download_failed)).assertIsDisplayed()
    details.performClick()
    compose.onNodeWithText("https://example.org/a", substring = true).assertIsDisplayed()
    compose.onNodeWithText("HTTP 403", substring = true).assertIsDisplayed()
    close.performClick()

    compose.onNodeWithText(context.getString(R.string.article_missing_images)).assertIsDisplayed()
    details.performClick()
    compose.onNodeWithText(context.getString(R.string.download_image_counts, 1, 1), substring = true).assertIsDisplayed()
    compose.onNodeWithText("https://example.org/photo", substring = true).assertIsDisplayed()
    compose.onNodeWithText("images/1", substring = true).assertDoesNotExist()
    compose.onNodeWithText("HTTP 404", substring = true).assertIsDisplayed()
    close.performClick()
    details.assertDoesNotExist()
  }
}
