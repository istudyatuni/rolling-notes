package io.github.istudyatuni.notes.ui.main

import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Article
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.istudyatuni.notes.ArticleActivity
import io.github.istudyatuni.notes.NotesApplication
import io.github.istudyatuni.notes.R
import io.github.istudyatuni.notes.data.ArticlePreview
import io.github.istudyatuni.notes.data.Note
import io.github.istudyatuni.notes.openArticleUrl
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

private val articleSelectionSaver = listSaver<Set<HttpUrl>, String>(
  save = { urls -> urls.map { it.toString() } },
  restore = { urls -> urls.mapTo(mutableSetOf()) { it.toHttpUrl() } },
)

@Composable
internal fun ArticlePicker(
  urls: Map<HttpUrl, String>,
  isDownloading: (HttpUrl) -> Boolean,
  onConfirm: (List<HttpUrl>) -> Unit,
  onDismiss: () -> Unit,
) {
  var selected by rememberSaveable(stateSaver = articleSelectionSaver) { mutableStateOf(emptySet<HttpUrl>()) }
  val choices = remember(urls) { urls.entries.toList() }
  val available = urls.keys.filterNotTo(linkedSetOf(), isDownloading)
  val toDownload = available.filter { it in selected }
  val selectAllState = when {
    toDownload.isEmpty() -> ToggleableState.Off
    toDownload.size == available.size -> ToggleableState.On
    else -> ToggleableState.Indeterminate
  }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.choose_articles)) },
    text = {
      Column {
        ArticlePickerRow(
          label = stringResource(R.string.select_all),
          state = selectAllState,
          enabled = available.isNotEmpty(),
          color = MaterialTheme.colorScheme.onSurface,
        ) {
          selected = if (selectAllState == ToggleableState.On) emptySet() else available
        }
        HorizontalDivider()
        LazyColumn(Modifier.weight(1f, fill = false)) {
          items(choices, key = { it.key.toString() }) { (url, label) ->
            val enabled = url in available
            val checked = enabled && url in selected
            ArticlePickerRow(label, ToggleableState(checked), enabled, MaterialTheme.colorScheme.primary) {
              selected = if (checked) selected - url else selected + url
            }
          }
        }
      }
    },
    confirmButton = {
      TextButton(onClick = { onConfirm(toDownload) }, enabled = toDownload.isNotEmpty()) {
        Text(stringResource(R.string.cache_selected_articles))
      }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
  )
}

@Composable
private fun ArticlePickerRow(
  label: String,
  state: ToggleableState,
  enabled: Boolean,
  color: Color,
  onClick: () -> Unit,
) {
  Row(
    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(MaterialTheme.shapes.small)
      .triStateToggleable(state, enabled = enabled, role = Role.Checkbox, onClick = onClick)
      .padding(horizontal = 8.dp, vertical = 10.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    TriStateCheckbox(state, onClick = null, enabled = enabled)
    Text(label, color = if (enabled) color else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f))
  }
}

@Composable
internal fun ArticlePreviews(note: Note, links: NoteLinks?, highlights: Map<String, List<IntRange>>) {
  val urls = links?.articleUrls.orEmpty()
  if (note.articles.isEmpty() && urls.isEmpty()) return
  val cache = (LocalContext.current.applicationContext as NotesApplication).articles
  val downloads by cache.downloads.collectAsStateWithLifecycle()
  val loading = downloads.any { it.first == note.id }
  if (note.articles.isEmpty() && !loading) return
  val hidden = links == null
  NoteTextVisibility(hidden, Modifier.padding(top = if (note.parentId == null) 0.dp else 8.dp)) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
      if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
      val ordered = remember(note.articles, urls) {
        note.articles.sortedBy { urls.indexOf(it.url).takeIf { index -> index >= 0 } ?: Int.MAX_VALUE }
      }
      ordered.forEach { article ->
        key(article.uuid) {
          val context = LocalContext.current
          val shape = MaterialTheme.shapes.medium
          Surface(
            shape = shape,
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            modifier = Modifier.fillMaxWidth().clip(shape).then(
              if (hidden) Modifier else Modifier.clickable { ArticleActivity.open(context, article) },
            ),
          ) {
            Row(
              modifier = Modifier.padding(start = 12.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Icon(Icons.Default.Article, null, tint = MaterialTheme.colorScheme.primary)
              Text(
                highlightedText(article.title, if (hidden) emptyList() else highlights[article.uuid].orEmpty()),
                modifier = Modifier.weight(1f).padding(vertical = 10.dp),
                style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
              )
              if (!hidden) ArticleMenu(note, article, (note.id to article.url) in downloads)
            }
          }
        }
      }
    }
  }
}

@Composable
private fun ArticleMenu(note: Note, article: ArticlePreview, loading: Boolean) {
  val context = LocalContext.current
  val cache = (context.applicationContext as NotesApplication).articles
  var expanded by remember { mutableStateOf(false) }
  var delete by rememberSaveable { mutableStateOf(false) }
  Box {
    IconButton(onClick = { expanded = true }) {
      Icon(Icons.Default.MoreVert, stringResource(R.string.article_options), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
      Text(
        stringResource(R.string.article_size, Formatter.formatShortFileSize(context, article.sizeBytes)),
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      HorizontalDivider()
      DropdownMenuItem(
        text = { Text(stringResource(R.string.article_refresh)) },
        enabled = !loading,
        onClick = {
          expanded = false
          cache.download(note, article.url, previous = article)
        },
      )
      DropdownMenuItem(
        text = { Text(stringResource(R.string.article_browser)) },
        onClick = {
          expanded = false
          openArticleUrl(context, article.url)
        },
      )
      DropdownMenuItem(
        text = { Text(stringResource(R.string.article_delete)) },
        onClick = {
          expanded = false
          delete = true
        },
      )
    }
  }
  if (delete) DeleteArticleDialog(article, unlinked = false) { delete = false }
}

@Composable
internal fun DeleteArticleDialog(article: ArticlePreview, unlinked: Boolean, dismiss: () -> Unit) {
  val cache = (LocalContext.current.applicationContext as NotesApplication).articles
  AlertDialog(
    onDismissRequest = dismiss,
    title = { Text(stringResource(if (unlinked) R.string.article_unlinked else R.string.article_delete_title)) },
    text = { Text(article.title, maxLines = 4, overflow = TextOverflow.Ellipsis) },
    confirmButton = {
      TextButton(onClick = {
        cache.delete(article)
        dismiss()
      }) { Text(stringResource(R.string.delete_note)) }
    },
    dismissButton = {
      TextButton(onClick = dismiss) { Text(stringResource(if (unlinked) R.string.article_keep else R.string.cancel)) }
    },
  )
}
