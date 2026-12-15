package io.github.istudyatuni.notes

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow

internal data class ArticleSearchResult(val index: Int, val count: Int)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ArticleTopBar(
  title: String,
  searchLabel: String,
  query: String?,
  result: ArticleSearchResult?,
  onQueryChange: (String?) -> Unit,
  onFindNext: (Boolean) -> Unit,
  onBack: () -> Unit,
  @StringRes backLabel: Int = R.string.back,
  menu: @Composable () -> Unit = {},
) {
  TopAppBar(
    navigationIcon = {
      IconButton(onClick = { if (query == null) onBack() else onQueryChange(null) }) {
        val label = if (query == null) backLabel else R.string.close_note_search
        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(label))
      }
    },
    title = {
      if (query == null) Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
      else ArticleSearchField(query, searchLabel, onQueryChange)
    },
    actions = {
      if (query == null) {
        IconButton(onClick = { onQueryChange("") }) {
          Icon(Icons.Default.Search, searchLabel)
        }
        menu()
      } else if (result != null) {
        val current = if (result.count == 0) 0 else result.index + 1
        Text(
          stringResource(R.string.article_search_count, current, result.count),
          style = MaterialTheme.typography.labelMedium,
        )
        IconButton(enabled = result.count > 1, onClick = { onFindNext(false) }) {
          Icon(Icons.Default.KeyboardArrowUp, stringResource(R.string.article_search_previous))
        }
        IconButton(enabled = result.count > 1, onClick = { onFindNext(true) }) {
          Icon(Icons.Default.KeyboardArrowDown, stringResource(R.string.article_search_next))
        }
      }
    },
  )
}

@Composable
private fun ArticleSearchField(query: String, label: String, onChange: (String) -> Unit) {
  val focus = remember { FocusRequester() }
  val keyboard = LocalSoftwareKeyboardController.current
  LaunchedEffect(focus) { focus.requestFocus() }
  TextField(
    value = query,
    onValueChange = onChange,
    modifier = Modifier.fillMaxWidth().focusRequester(focus),
    placeholder = { Text(label, maxLines = 1) },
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
