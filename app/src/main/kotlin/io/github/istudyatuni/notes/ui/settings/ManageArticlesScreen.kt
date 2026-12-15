package io.github.istudyatuni.notes.ui.settings

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.istudyatuni.notes.ArticleActivity
import io.github.istudyatuni.notes.R
import io.github.istudyatuni.notes.UpdateSettingsToolbar
import io.github.istudyatuni.notes.data.toPreview
import io.github.istudyatuni.notes.ui.TooltipIconButton
import io.github.istudyatuni.notes.ui.main.ArticleDownloadFeedback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import uniffi.rolling_notes_ffi.SavedArticle

@Composable
internal fun fileSize(bytes: Long): String = Formatter.formatShortFileSize(LocalContext.current, bytes)

@Composable
internal fun SelectAllRow(count: Int, available: Int, onSelect: (Boolean) -> Unit) {
  val state = when (count) {
    0 -> ToggleableState.Off
    available -> ToggleableState.On
    else -> ToggleableState.Indeterminate
  }
  Row(
    Modifier.heightIn(min = 48.dp)
      .triStateToggleable(state, enabled = available > 0, role = Role.Checkbox) { onSelect(state != ToggleableState.On) }
      .padding(horizontal = 14.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    TriStateCheckbox(state, onClick = null, enabled = available > 0)
    Text(
      if (count == 0) stringResource(R.string.select_all) else stringResource(R.string.articles_selected, count, available),
      style = MaterialTheme.typography.labelLarge,
    )
  }
}

@Composable
internal fun ManageArticlesScreen(model: ManageArticlesViewModel, onBack: () -> Unit) {
  val listState = rememberLazyListState()
  var ascending by rememberSaveable { mutableStateOf(false) }
  val entries = model.articles
  val selected = model.selected
  val inspector = model.inspecting
  if (inspector != null) {
    ArticleInspector(model, inspector)
    return
  }
  fun back() {
    if (selected.isNotEmpty()) model.select(emptySet()) else onBack()
  }
  UpdateSettingsToolbar(R.string.manage_articles, ::back)
  BackHandler(selected.isNotEmpty(), ::back)
  val cache = model.cache
  val downloads by cache.downloads.collectAsStateWithLifecycle()
  val reports by cache.reports.collectAsStateWithLifecycle()
  val host = remember { SnackbarHostState() }
  var pending by remember { mutableStateOf<List<SavedArticle>>(emptyList()) }
  var deleting by remember { mutableStateOf(false) }
  fun confirm(targets: List<SavedArticle>, delete: Boolean) {
    deleting = delete
    pending = targets
  }

  Column(Modifier.fillMaxSize()) {
    if (entries.isNullOrEmpty()) {
      Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
        when {
          model.loadFailed -> Text(stringResource(R.string.articles_load_failed))
          entries == null -> CircularProgressIndicator()
          else -> Text(stringResource(R.string.articles_empty))
        }
      }
    } else {
      val ordered = if (ascending) entries.asReversed() else entries
      val available = remember(entries, downloads) {
        if (downloads.isEmpty()) entries
        else entries.filterNot { (it.noteId to it.preview.url.toHttpUrlOrNull()) in downloads }
      }
      val ids = remember(available) { available.mapTo(hashSetOf()) { it.preview.uuid } }
      val targets = available.filter { it.preview.uuid in selected }
      val total = remember(entries) { entries.sumOf { it.preview.sizeBytes } }
      Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(Modifier.weight(1f)) {
          Text(stringResource(R.string.articles_count, entries.size), style = MaterialTheme.typography.labelLarge)
          Text(stringResource(R.string.article_size, fileSize(total)), style = MaterialTheme.typography.titleLarge)
        }
        TextButton(onClick = {
          ascending = !ascending
          listState.requestScrollToItem(0)
        }) {
          Text(stringResource(R.string.articles_by_size))
          Icon(
            if (ascending) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward,
            stringResource(if (ascending) R.string.articles_smallest else R.string.articles_largest),
          )
        }
      }
      Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
          SelectAllRow(targets.size, available.size) { model.select(if (it) ids else emptySet()) }
        }
        if (targets.isNotEmpty()) {
          Text(fileSize(targets.sumOf { it.preview.sizeBytes }), style = MaterialTheme.typography.labelLarge)
          TooltipIconButton(
            icon = Icons.Default.Refresh,
            label = stringResource(R.string.articles_refresh_selected),
            onClick = { confirm(targets, false) },
          )
          IconButton(onClick = { confirm(targets, true) }) {
            Icon(Icons.Default.Delete, stringResource(R.string.articles_delete), tint = MaterialTheme.colorScheme.error)
          }
        }
      }
      HorizontalDivider()
      LazyColumn(Modifier.weight(1f), state = listState) {
        items(ordered, key = { it.preview.uuid }) { entry ->
          val id = entry.preview.uuid
          ArticleRow(
            entry, loading = id !in ids, selected = id in selected, selecting = selected.isNotEmpty(),
            onSelect = { model.select(if (id in selected) selected - id else selected + id) },
            inspect = { model.inspect(entry) },
            refresh = { confirm(listOf(entry), false) },
            delete = { confirm(listOf(entry), true) },
          )
          HorizontalDivider(Modifier.padding(start = 56.dp))
        }
      }
    }
    SnackbarHost(host)
  }
  reports.firstOrNull()?.let { report ->
    ArticleDownloadFeedback(report, host, undoPending = false) { cache.dismissReport(report) }
  }
  if (pending.isNotEmpty()) {
    val single = pending.singleOrNull()
    AlertDialog(
      onDismissRequest = { pending = emptyList() },
      title = { Text(stringResource(if (deleting) R.string.articles_delete_title else R.string.articles_refresh_title)) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          if (single != null) Text(single.preview.title, maxLines = 3, overflow = TextOverflow.Ellipsis)
          Text(stringResource(R.string.articles_count, pending.size) + " · " + fileSize(pending.sumOf { it.preview.sizeBytes }))
          Text(stringResource(if (deleting) R.string.articles_delete_hint else R.string.articles_refresh_hint))
        }
      },
      confirmButton = {
        TextButton(onClick = {
          if (deleting) cache.delete(pending.map { it.preview.uuid }) else cache.refresh(pending)
          model.select(emptySet())
          pending = emptyList()
        }) { Text(stringResource(if (deleting) R.string.delete_note else R.string.articles_refresh)) }
      },
      dismissButton = { TextButton(onClick = { pending = emptyList() }) { Text(stringResource(R.string.cancel)) } },
    )
  }
}

@Composable
private fun ArticleRow(
  entry: SavedArticle,
  loading: Boolean,
  selected: Boolean,
  selecting: Boolean,
  onSelect: () -> Unit,
  inspect: () -> Unit,
  refresh: () -> Unit,
  delete: () -> Unit,
) {
  val context = LocalContext.current
  val article = entry.preview
  val preview = remember(article) { article.toPreview() }
  val colors = MaterialTheme.colorScheme
  Row(
    Modifier.fillMaxWidth().clickable(enabled = !loading) {
      if (selecting) onSelect() else if (preview != null) ArticleActivity.open(context, preview) else inspect()
    }.padding(horizontal = 4.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    if (loading) {
      CircularProgressIndicator(Modifier.padding(12.dp).size(24.dp), strokeWidth = 2.dp)
    } else {
      Checkbox(checked = selected, onCheckedChange = { onSelect() })
    }
    Column(Modifier.weight(1f).padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
      Text(article.title.ifBlank { article.url }, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
          entry.groupName ?: stringResource(R.string.default_group_name), Modifier.weight(1f),
          style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Text(fileSize(article.sizeBytes), style = MaterialTheme.typography.labelLarge)
        if (!article.hadDownloadErrors) {
          Icon(Icons.Default.CheckCircle, stringResource(R.string.article_complete), Modifier.size(16.dp), colors.primary)
        }
      }
      if (article.hadDownloadErrors) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
          Icon(Icons.Default.Warning, null, Modifier.size(16.dp), tint = colors.error)
          Text(stringResource(R.string.article_incomplete), color = colors.error, style = MaterialTheme.typography.labelMedium)
        }
      }
    }
    var menu by remember { mutableStateOf(false) }
    Box {
      IconButton(enabled = !loading, onClick = { menu = true }) {
        Icon(Icons.Default.MoreVert, stringResource(R.string.article_options))
      }
      DropdownMenu(menu, onDismissRequest = { menu = false }) {
        DropdownMenuItem(text = { Text(stringResource(R.string.article_inspector)) }, onClick = { menu = false; inspect() })
        DropdownMenuItem(text = { Text(stringResource(R.string.articles_refresh)) }, onClick = { menu = false; refresh() })
        DropdownMenuItem(text = { Text(stringResource(R.string.article_delete)) }, onClick = { menu = false; delete() })
      }
    }
  }
}
