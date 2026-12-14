package io.github.istudyatuni.notes.ui.main

import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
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

@Composable
internal fun ArticlePicker(note: Note, urls: Map<HttpUrl, String>, dismiss: () -> Unit) {
  val cache = (LocalContext.current.applicationContext as NotesApplication).articles
  val downloads by cache.downloads.collectAsStateWithLifecycle()
  AlertDialog(
    onDismissRequest = dismiss,
    title = { Text(stringResource(R.string.article_choose_link)) },
    text = {
      Column(Modifier.verticalScroll(rememberScrollState())) {
        for ((url, label) in urls) {
          Text(
            label,
            modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
              .clickable(enabled = (note.id to url) !in downloads) {
                dismiss()
                cache.download(note, url)
              }.padding(12.dp),
            color = MaterialTheme.colorScheme.primary,
          )
        }
      }
    },
    confirmButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.cancel)) } },
  )
}

@Composable
internal fun ArticlePreviews(note: Note, links: NoteLinks?) {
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
                article.title, modifier = Modifier.weight(1f).padding(vertical = 10.dp),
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
