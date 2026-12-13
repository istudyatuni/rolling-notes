package io.github.istudyatuni.notes.ui.main

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.istudyatuni.notes.R
import io.github.istudyatuni.notes.data.NewTag
import io.github.istudyatuni.notes.data.Tag
import io.github.istudyatuni.notes.ui.TagChip
import io.github.istudyatuni.notes.ui.TagEditorDialog

internal data class TagPickerState(
  val noteId: Long,
  val selected: Set<Long>,
  val tags: List<Tag>? = null,
  val saving: Boolean = false,
  val failed: Boolean = false,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TagPickerSheet(
  state: TagPickerState,
  onSave: (Set<Long>, List<NewTag>) -> Unit,
  onDismiss: () -> Unit,
) {
  var selected by rememberSaveable(state.noteId) { mutableStateOf(state.selected) }
  var pending by rememberSaveable(state.noteId) { mutableStateOf(emptyList<NewTag>()) }
  var uncheckedPending by rememberSaveable { mutableStateOf(emptySet<String>()) }
  var query by rememberSaveable { mutableStateOf("") }
  var creating by rememberSaveable { mutableStateOf(false) }
  val tags = state.tags
  val term = query.trim()
  val names = tags.orEmpty().map { it.name } + pending.map { it.name }
  val normalized = term.lowercase()
  val canCreate = names.none { it.lowercase() == normalized }
  val saving by rememberUpdatedState(state.saving)
  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = { !saving }),
  ) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
      Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.tags), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        TextButton(onClick = onDismiss, enabled = !state.saving) { Text(stringResource(R.string.cancel)) }
        TextButton(
          onClick = { onSave(selected, pending.filterNot { it.name in uncheckedPending }) },
          enabled = tags != null && !state.saving,
        ) {
          Text(stringResource(R.string.tags_done))
        }
      }
      if (state.failed) {
        Text(
          stringResource(if (tags == null) R.string.tag_load_error else R.string.tag_update_error),
          color = MaterialTheme.colorScheme.error,
        )
      }
      if (tags == null) {
        if (!state.failed) CircularProgressIndicator(Modifier.padding(16.dp))
        return@Column
      }
      TagSearchField(query, R.string.find_or_create_tag, enabled = !state.saving) { query = it }
      LazyColumn(Modifier.weight(1f, fill = false), contentPadding = PaddingValues(vertical = 8.dp)) {
        if (canCreate) item {
          TextButton(onClick = { creating = true }, enabled = !state.saving) {
            Icon(Icons.Filled.Add, null)
            Text(
              if (term.isEmpty()) stringResource(R.string.create_tag) else stringResource(R.string.create_named_tag, term),
              maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
          }
        }
        items(pending.filter { it.name.contains(term, ignoreCase = true) }, key = { it.name }) { tag ->
          TagOption(tag.name, tag.color, tag.name !in uncheckedPending, !state.saving) { checked ->
            uncheckedPending = if (checked) uncheckedPending - tag.name else uncheckedPending + tag.name
          }
        }
        items(tags.filter { it.name.contains(term, ignoreCase = true) }, key = { it.id }) { tag ->
          TagOption(tag.name, tag.color, tag.id in selected, !state.saving) { checked ->
            selected = if (checked) selected + tag.id else selected - tag.id
          }
        }
      }
    }
  }
  if (creating) {
    TagEditorDialog(
      initialName = term,
      takenNames = names,
      onDismiss = { creating = false },
      onSave = { name, color ->
        pending = listOf(NewTag(name, color)) + pending
        query = ""
        creating = false
      },
    )
  }
}

@Composable
private fun TagOption(name: String, color: Int, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
  Row(
    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
      .toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChange)
      .padding(horizontal = 12.dp, vertical = 6.dp),
    horizontalArrangement = Arrangement.spacedBy(16.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Checkbox(checked, onCheckedChange = null, enabled = enabled)
    TagChip(name, color)
  }
}

@Composable
internal fun TagSearchField(query: String, @StringRes label: Int, enabled: Boolean = true, onChange: (String) -> Unit) {
  OutlinedTextField(
    value = query,
    onValueChange = onChange,
    modifier = Modifier.fillMaxWidth(),
    enabled = enabled,
    label = { Text(stringResource(label)) },
    singleLine = true,
    trailingIcon = {
      if (query.isNotEmpty()) IconButton(onClick = { onChange("") }) {
        Icon(Icons.Filled.Clear, stringResource(R.string.clear_tag_search))
      }
    },
  )
}
