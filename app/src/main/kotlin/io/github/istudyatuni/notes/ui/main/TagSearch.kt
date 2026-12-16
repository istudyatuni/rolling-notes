package io.github.istudyatuni.notes.ui.main

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import io.github.istudyatuni.notes.R
import io.github.istudyatuni.notes.data.NoteSearch
import io.github.istudyatuni.notes.data.SearchOption
import io.github.istudyatuni.notes.data.TagFilter
import io.github.istudyatuni.notes.ui.TagChip

@StringRes
private fun modeLabel(any: Boolean, compact: Boolean = false) = when {
  any -> R.string.match_any_tag
  compact -> R.string.match_all_tags_short
  else -> R.string.match_all_tags
}

@Composable
internal fun SearchOptions(query: NoteSearch, onToggle: (SearchOption) -> Unit) {
  Row(
    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)
      .horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    for (option in SearchOption.entries) {
      val label = when (option) {
        SearchOption.Untagged -> R.string.untagged
        SearchOption.Articles -> R.string.filter_articles
        SearchOption.WithAudio -> R.string.with_audio
      }
      val articleState = if (option == SearchOption.Articles) query.hasArticles else null
      val description = articleState?.let { stringResource(if (it) R.string.with_articles else R.string.without_articles) }
      FilterChip(
        selected = query.isSelected(option),
        onClick = { onToggle(option) },
        modifier = if (description == null) Modifier else Modifier.semantics { stateDescription = description },
        label = { Text(stringResource(label)) },
        leadingIcon = if (articleState == false) {
          { Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) }
        } else null,
      )
    }
  }
}

@Composable
internal fun ActiveTagFilters(filter: TagFilter, catalog: SearchTags, onChange: (TagFilter) -> Unit) {
  if (filter !is TagFilter.Selected) return
  val remove = stringResource(R.string.remove_tag_filter)
  Row(
    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)
      .padding(horizontal = 16.dp).padding(bottom = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Row(
      Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(vertical = 6.dp),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      if (catalog.tags == null && !catalog.failed) CircularProgressIndicator(Modifier.size(24.dp))
      catalog.tags?.forEach { (tag, _) ->
        if (tag.id in filter.ids) {
          val excluded = tag.id in filter.excludedIds
          TagChip(
            tag.name, tag.color, Modifier.widthIn(max = 220.dp),
            filled = !excluded,
            excluded = excluded,
            onClickLabel = remove,
            onLongClickLabel = stringResource(if (excluded) R.string.include_tag else R.string.exclude_tag),
            onLongClick = { onChange(filter.toggleExclusion(tag.id)) },
            onClick = { onChange(filter.toggle(tag.id)) },
          )
        }
      }
      if (catalog.failed) {
        TextButton(onClick = { onChange(TagFilter.None) }) { Text(stringResource(R.string.reset_tags)) }
      }
    }
    if (filter.canChooseMode) {
      Text(
        stringResource(modeLabel(filter.matchAny, compact = true)),
        modifier = Modifier.clip(MaterialTheme.shapes.small)
          .clickable(role = Role.Button) { onChange(filter.copy(matchAny = !filter.matchAny)) }
          .padding(horizontal = 12.dp, vertical = 8.dp),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
      )
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TagSearchSheet(
  initial: TagFilter,
  catalog: SearchTags,
  onApply: (TagFilter) -> Unit,
  onDismiss: () -> Unit,
) {
  var draft by rememberSaveable { mutableStateOf(initial) }
  var query by rememberSaveable { mutableStateOf("") }
  val tags = catalog.tags
  val filter = remember(tags, draft) {
    if (tags == null) draft else draft.retain(tags.mapTo(mutableSetOf()) { it.tag.id })
  }
  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
  ) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
      Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.tags), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        TextButton(onClick = { onApply(filter) }) { Text(stringResource(R.string.apply_tags)) }
      }
      Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
          TagSearchField(query, R.string.search_tags) { query = it }
        }
        TextButton(onClick = { draft = TagFilter.None }, enabled = filter is TagFilter.Selected) {
          Text(stringResource(R.string.reset_tags))
        }
      }
      if (filter is TagFilter.Selected && filter.canChooseMode) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
          for (index in 0..1) {
            val any = index == 1
            SegmentedButton(
              selected = filter.matchAny == any,
              onClick = { draft = filter.copy(matchAny = any) },
              shape = SegmentedButtonDefaults.itemShape(index, 2),
            ) { Text(stringResource(modeLabel(any))) }
          }
        }
      }
      if (tags == null) {
        if (catalog.failed) Text(stringResource(R.string.tag_load_error), color = MaterialTheme.colorScheme.error)
        else CircularProgressIndicator(Modifier.padding(16.dp))
        return@Column
      }
      val options = remember(tags, query) {
        val term = query.trim()
        tags.filter { it.tag.name.contains(term, ignoreCase = true) }
      }
      LazyColumn(Modifier.weight(1f, fill = false), contentPadding = PaddingValues(vertical = 8.dp)) {
        if (options.isEmpty()) item { Text(stringResource(R.string.no_matching_tags)) }
        items(options, key = { it.tag.id }) { (tag, count) ->
          val state = when {
            filter !is TagFilter.Selected || tag.id !in filter.ids -> ToggleableState.Off
            tag.id in filter.excludedIds -> ToggleableState.Indeterminate
            else -> ToggleableState.On
          }
          Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp)
              .triStateToggleable(state, role = Role.Checkbox) { draft = filter.cycle(tag.id) }
              .padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Box(Modifier.weight(1f)) {
              TagChip(
                tag.name, tag.color,
                filled = state == ToggleableState.On,
                excluded = state == ToggleableState.Indeterminate,
              )
            }
            Text(
              stringResource(R.string.tag_usage, count),
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }
  }
}
