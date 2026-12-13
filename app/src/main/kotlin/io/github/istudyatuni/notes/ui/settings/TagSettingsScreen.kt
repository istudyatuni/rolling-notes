package io.github.istudyatuni.notes.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.istudyatuni.notes.R
import io.github.istudyatuni.notes.UpdateSettingsToolbar
import io.github.istudyatuni.notes.ui.TagChip
import io.github.istudyatuni.notes.ui.TagEditorDialog

@Composable
internal fun TagSettingsScreen(viewModel: TagSettingsViewModel, onBack: () -> Unit) {
  UpdateSettingsToolbar(R.string.manage_tags, onBack)
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val tags = state.tags
  if (tags == null) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
      if (state.failed) Text(stringResource(R.string.tag_load_error)) else CircularProgressIndicator()
    }
    return
  }
  var query by rememberSaveable { mutableStateOf("") }
  val dismiss = { viewModel.show(null) }
  state.dialog?.let { dialog ->
    val usage = tags.find { it.tag.id == dialog.id }
    val tag = usage?.tag
    // Keep the editor mounted while confirming deletion so Cancel preserves the draft.
    TagEditorDialog(
      initialName = tag?.name ?: query.trim(),
      initialColor = tag?.color,
      takenNames = tags.filter { it.tag.id != dialog.id }.map { it.tag.name },
      saving = state.saving,
      failed = state.failed && dialog is TagDialog.Edit,
      onDelete = tag?.let { { viewModel.show(TagDialog.Delete(it.id)) } },
      onDismiss = dismiss,
      onSave = viewModel::save,
    )
    if (dialog is TagDialog.Delete && usage != null) {
      val cancelDelete = { viewModel.show(TagDialog.Edit(dialog.id)) }
      AlertDialog(
        onDismissRequest = cancelDelete,
        title = { Text(stringResource(R.string.delete_tag_title, usage.tag.name)) },
        text = {
          Column {
            Text(stringResource(R.string.delete_tag_message, usage.noteCount))
            if (state.failed) Text(stringResource(R.string.tag_update_error), color = MaterialTheme.colorScheme.error)
          }
        },
        confirmButton = {
          TextButton(onClick = viewModel::delete, enabled = !state.saving) {
            Text(stringResource(R.string.delete_note), color = MaterialTheme.colorScheme.error)
          }
        },
        dismissButton = {
          TextButton(onClick = cancelDelete, enabled = !state.saving) { Text(stringResource(R.string.cancel)) }
        },
      )
    }
  }
  Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    OutlinedTextField(
      value = query,
      onValueChange = { query = it },
      modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
      label = { Text(stringResource(R.string.search_tags)) },
      singleLine = true,
    )
    Button(onClick = { viewModel.show(TagDialog.Edit()) }) {
      Icon(Icons.Filled.Add, null)
      Text(stringResource(R.string.create_tag))
    }
    LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
      items(tags.filter { it.tag.name.contains(query.trim(), ignoreCase = true) }, key = { it.tag.id }) { usage ->
        val tag = usage.tag
        Row(
          modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.edit_tag)) {
              viewModel.show(TagDialog.Edit(tag.id))
            }
            .padding(vertical = 6.dp),
          horizontalArrangement = Arrangement.spacedBy(12.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Box(Modifier.weight(1f)) { TagChip(tag.name, tag.color) }
          Text(
            stringResource(R.string.tag_usage, usage.noteCount),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  }
}
