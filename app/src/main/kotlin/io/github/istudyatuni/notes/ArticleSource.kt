package io.github.istudyatuni.notes

import androidx.collection.IntList
import androidx.collection.mutableIntListOf
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun ArticleSourceDialog(
  source: String,
  title: String = stringResource(R.string.article_source),
  onDismiss: () -> Unit,
) {
  var search by rememberSaveable { mutableStateOf<String?>(null) }
  val query = search.orEmpty()
  var selected by rememberSaveable(query) { mutableIntStateOf(0) }
  var matches by remember(source, query) { mutableStateOf<IntList?>(null) }
  LaunchedEffect(source, query) {
    if (query.isNotEmpty()) matches = withContext(Dispatchers.Default) { articleSourceMatches(source, query) }
  }
  val count = matches?.size ?: 0
  val back = { if (search == null) onDismiss() else search = null }
  Dialog(
    onDismissRequest = back,
    properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
  ) {
    Scaffold(topBar = {
      ArticleTopBar(
        title = title,
        searchLabel = stringResource(R.string.article_source_search),
        query = search,
        result = matches?.let { ArticleSearchResult(selected, count) },
        onQueryChange = { search = it },
        onFindNext = { forward ->
          selected = if (forward) (selected + 1) % count else (selected + count - 1) % count
        },
        onBack = onDismiss,
      )
    }) { padding ->
      val match = if (selected in 0 until count) matches?.get(selected) else null
      SourceText(source, match, query.length, Modifier.padding(padding).consumeWindowInsets(padding).imePadding())
    }
  }
}

@Composable
private fun SourceText(html: String, match: Int?, matchLength: Int, modifier: Modifier) {
  val list = rememberLazyListState()
  val style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
  val colors = MaterialTheme.colorScheme
  val highlight = SpanStyle(color = colors.onPrimary, background = colors.primary)
  val measurer = rememberTextMeasurer()
  var viewport by remember { mutableStateOf(IntSize.Zero) }
  LaunchedEffect(match, viewport) {
    if (match == null || viewport.width == 0) return@LaunchedEffect
    // A block can span many screens. Scroll to the line containing the match.
    val index = match / SOURCE_BLOCK_SIZE
    val layout = measurer.measure(
      articleSourceBlock(html, index), style, constraints = Constraints(maxWidth = viewport.width),
    )
    val line = layout.getLineForOffset(match - sourceBoundary(html, index))
    list.scrollToItem(index, layout.getLineTop(line).toInt() - viewport.height / 3)
  }
  SelectionContainer(modifier.fillMaxSize()) {
    LazyColumn(
      Modifier.fillMaxSize().padding(horizontal = 16.dp).onSizeChanged { viewport = it },
      state = list,
      contentPadding = PaddingValues(vertical = 16.dp),
    ) {
      items((html.length + SOURCE_BLOCK_SIZE - 1) / SOURCE_BLOCK_SIZE) { index ->
        val text = remember(html, index, match, matchLength, highlight) {
          highlightedSourceBlock(html, index, match, matchLength, highlight)
        }
        Text(text, style = style)
      }
    }
  }
}

internal fun highlightedSourceBlock(html: String, index: Int, match: Int?, matchLength: Int, highlight: SpanStyle) =
  buildAnnotatedString {
    append(articleSourceBlock(html, index))
    if (match != null) {
      val start = match - sourceBoundary(html, index)
      val end = minOf(start + matchLength, length)
      if (end > 0 && start < length) addStyle(highlight, maxOf(0, start), end)
    }
  }

internal fun articleSourceMatches(html: String, query: String): IntList {
  val matches = mutableIntListOf()
  if (query.isEmpty()) return matches
  var offset = 0
  while (true) {
    val index = html.indexOf(query, offset, ignoreCase = true)
    if (index < 0) return matches
    matches.add(index)
    offset = index + query.length
  }
}

// The extracted body can be one long line. Only lay out the visible blocks.
internal const val SOURCE_BLOCK_SIZE = 4096

private fun sourceBoundary(html: String, index: Int): Int {
  val offset = index * SOURCE_BLOCK_SIZE
  return when {
    offset >= html.length -> html.length
    html[offset].isLowSurrogate() -> offset + 1
    else -> offset
  }
}

internal fun articleSourceBlock(html: String, index: Int): String =
  html.substring(sourceBoundary(html, index), sourceBoundary(html, index + 1))
