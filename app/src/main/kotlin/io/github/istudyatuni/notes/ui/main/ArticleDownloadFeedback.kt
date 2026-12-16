package io.github.istudyatuni.notes.ui.main

import android.content.Context
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.istudyatuni.notes.R
import io.github.istudyatuni.notes.article.DownloadIssue
import io.github.istudyatuni.notes.article.DownloadReport

@Composable
internal fun ArticleDownloadFeedback(
  report: DownloadReport,
  host: SnackbarHostState,
  undoPending: Boolean,
  onDismiss: () -> Unit,
) {
  val context = LocalContext.current
  var details by rememberSaveable(report) { mutableStateOf(false) }
  if (details) {
    DownloadDetails(report, onDismiss)
  } else if (!undoPending) {
    LaunchedEffect(report, host) {
      val result = host.showSnackbar(
        message = context.getString(report.message),
        actionLabel = context.getString(R.string.download_details),
        withDismissAction = true,
        duration = SnackbarDuration.Indefinite,
      )
      if (result == SnackbarResult.ActionPerformed) details = true else onDismiss()
    }
  }
}

@Composable
private fun DownloadDetails(report: DownloadReport, onDismiss: () -> Unit) {
  val context = LocalContext.current
  val title = stringResource(R.string.download_report)
  val article = report.article
  val summary = buildString {
    article?.let { appendLine(it.title) }
    append(report.url)
    report.failure?.let { appendLine().append(context.describe(it)) }
    article?.let {
      appendLine().append(context.getString(R.string.article_size, Formatter.formatShortFileSize(context, it.size)))
      appendLine().append(context.getString(R.string.download_image_counts, it.savedImages, it.failedImages.size))
    }
  }
  val images = article?.failedImages.orEmpty()
  fun imageDetails(index: Int): String {
    val image = images[index]
    val source = image.source?.ifBlank { context.getString(R.string.download_unnamed_image) }
      ?: context.getString(R.string.download_embedded_svg)
    return "$source\n${context.describe(image.issue)}"
  }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = {
      SelectionContainer {
        LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
          item { Text(summary) }
          itemsIndexed(images) { index, _ ->
            HorizontalDivider()
            Text(imageDetails(index), style = MaterialTheme.typography.bodySmall)
          }
        }
      }
    },
    confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
    dismissButton = {
      TextButton(onClick = {
        val text = buildString {
          append(summary)
          for (index in images.indices) append("\n\n").append(imageDetails(index))
        }
        copyTextToClipboard(context, title, text, R.string.note_copy_error)
      }) { Text(stringResource(R.string.copy)) }
    },
  )
}

private fun Context.describe(issue: DownloadIssue) = buildString {
  issue.redirectedTo?.let { appendLine("→ $it") }
  append(if (issue.limit == null) getString(issue.reason) else getString(issue.reason, issue.limit))
  issue.detail?.takeIf { it.isNotBlank() }?.let { appendLine().append(it) }
}
