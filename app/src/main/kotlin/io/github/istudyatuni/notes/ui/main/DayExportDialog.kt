package io.github.istudyatuni.notes.ui.main

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.istudyatuni.notes.R
import io.github.istudyatuni.notes.ui.displayName

@Composable
internal fun DayExportDialog(state: DayExportState, privateMode: Boolean, onDismiss: () -> Unit) {
  val context = LocalContext.current
  val title = stringResource(R.string.markdown_preview)
  var includeHeader by rememberSaveable { mutableStateOf(true) }
  var includeSeparators by rememberSaveable { mutableStateOf(true) }
  var reverseNotes by rememberSaveable { mutableStateOf(false) }
  val markdown = if (state is DayExportState.Ready) {
    val groupName = state.group.displayName()
    remember(state, groupName, includeHeader, includeSeparators, reverseNotes) {
      formatDayMarkdown(
        state.day, groupName, state.notes,
        includeHeader = includeHeader,
        includeSeparators = includeSeparators,
        reverseNotes = reverseNotes,
      )
    }
  } else {
    null
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = {
      when {
        markdown != null -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          if (markdown.isNotEmpty() && privateMode) {
            Text(stringResource(R.string.note_text_hidden), style = MaterialTheme.typography.bodyMedium)
          } else if (markdown.isNotEmpty()) {
            Text(
              text = markdown,
              modifier = Modifier.fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
              fontFamily = FontFamily.Monospace,
              style = MaterialTheme.typography.bodyMedium,
            )
          }
          ExportSwitch(
            label = stringResource(R.string.export_include_header),
            checked = includeHeader,
            onCheckedChange = { includeHeader = it },
          )
          ExportSwitch(
            label = stringResource(R.string.export_include_separators),
            checked = includeSeparators,
            onCheckedChange = { includeSeparators = it },
          )
          ExportSwitch(
            label = stringResource(R.string.export_reverse_notes),
            checked = reverseNotes,
            onCheckedChange = { reverseNotes = it },
          )
        }
        state == DayExportState.Loading -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
          CircularProgressIndicator()
        }
        else -> Text(stringResource(R.string.notes_load_error))
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
    },
    confirmButton = {
      if (markdown != null) {
        TextButton(
          enabled = markdown.isNotEmpty(),
          onClick = { copyTextToClipboard(context, title, markdown, R.string.markdown_copy_error, sensitive = privateMode) },
        ) {
          Text(stringResource(R.string.copy_markdown))
        }
      }
    },
  )
}

@Composable
private fun ExportSwitch(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
  Row(
    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
      .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(label, modifier = Modifier.weight(1f))
    Switch(checked = checked, onCheckedChange = null)
  }
}
