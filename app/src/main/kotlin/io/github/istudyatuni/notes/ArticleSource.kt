package io.github.istudyatuni.notes

import androidx.collection.IntList
import androidx.collection.mutableIntListOf
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ArticleSourceDialog(html: String, onDismiss: () -> Unit) {
  var search by rememberSaveable { mutableStateOf<String?>(null) }
  val query = search.orEmpty()
  var selected by rememberSaveable(query) { mutableIntStateOf(0) }
  var matches by remember(html, query) { mutableStateOf<IntList?>(null) }
  LaunchedEffect(html, query) {
    if (query.isNotEmpty()) matches = withContext(Dispatchers.Default) { articleSourceMatches(html, query) }
  }
  val count = matches?.size ?: 0
  val back = { if (search == null) onDismiss() else search = null }
  Dialog(
    onDismissRequest = back,
    properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
  ) {
    Scaffold(topBar = {
      TopAppBar(
        navigationIcon = {
          IconButton(onClick = back) {
            val label = if (search == null) R.string.back else R.string.close_note_search
            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(label))
          }
        },
        title = {
          if (search == null) Text(stringResource(R.string.article_source))
          else SourceSearchField(query) { search = it }
        },
        actions = {
          if (search == null) {
            IconButton(onClick = { search = "" }) {
              Icon(Icons.Default.Search, stringResource(R.string.article_source_search))
            }
          } else if (matches != null) {
            Text(
              stringResource(R.string.article_source_count, if (count == 0) 0 else selected + 1, count),
              style = MaterialTheme.typography.labelMedium,
            )
            IconButton(enabled = count > 1, onClick = { selected = (selected + count - 1) % count }) {
              Icon(Icons.Default.KeyboardArrowUp, stringResource(R.string.article_source_previous))
            }
            IconButton(enabled = count > 1, onClick = { selected = (selected + 1) % count }) {
              Icon(Icons.Default.KeyboardArrowDown, stringResource(R.string.article_source_next))
            }
          }
        },
      )
    }) { padding ->
      val match = if (selected in 0 until count) matches?.get(selected) else null
      SourceText(html, match, query.length, Modifier.padding(padding).consumeWindowInsets(padding).imePadding())
    }
  }
}

@Composable
private fun SourceSearchField(query: String, onChange: (String) -> Unit) {
  val focus = remember { FocusRequester() }
  val keyboard = LocalSoftwareKeyboardController.current
  LaunchedEffect(focus) { focus.requestFocus() }
  TextField(
    value = query,
    onValueChange = onChange,
    modifier = Modifier.fillMaxWidth().focusRequester(focus),
    placeholder = { Text(stringResource(R.string.article_source_search), maxLines = 1) },
    singleLine = true,
    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
    keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
    trailingIcon = {
      if (query.isNotEmpty()) IconButton(onClick = { onChange("") }) {
        Icon(Icons.Default.Close, stringResource(R.string.clear_note_search))
      }
    },
    colors = TextFieldDefaults.colors(
      focusedContainerColor = Color.Transparent,
      unfocusedContainerColor = Color.Transparent,
      focusedIndicatorColor = Color.Transparent,
      unfocusedIndicatorColor = Color.Transparent,
    ),
  )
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
