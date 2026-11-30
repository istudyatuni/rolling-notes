package io.github.istudyatuni.notes.ui.main

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.istudyatuni.notes.R
import io.github.istudyatuni.notes.data.MarkdownExportOptions
import io.github.istudyatuni.notes.ui.displayName

@Composable
internal fun DayExportDialog(
  state: DayExportState,
  options: MarkdownExportOptions,
  privateMode: Boolean,
  onOptionsChange: ((MarkdownExportOptions) -> MarkdownExportOptions) -> Unit,
  onDismiss: () -> Unit,
) {
  val context = LocalContext.current
  val title = stringResource(R.string.markdown_preview)
  val preview = if (state is DayExportState.Ready) {
    val groupName = state.group.displayName()
    remember(state, groupName, options) {
      formatDayMarkdown(state.day, groupName, state.notes, options, state.selectedIds)
    }
  } else {
    null
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = {
      when {
        preview != null -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          if (preview.text.isNotEmpty() && privateMode) {
            Text(stringResource(R.string.note_text_hidden), style = MaterialTheme.typography.bodyMedium)
          } else if (preview.text.isNotEmpty()) {
            SelectionContainer(
              modifier = Modifier.fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            ) {
              Text(
                text = preview.text,
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodyMedium,
              )
            }
          }
          ExportSwitch(
            label = stringResource(R.string.export_include_header),
            checked = options.includeHeader,
            onCheckedChange = { checked -> onOptionsChange { it.copy(includeHeader = checked) } },
          )
          if (preview.hasMultipleDays) {
            ExportSwitch(
              label = stringResource(R.string.export_include_dates),
              checked = options.includeDates,
              onCheckedChange = { checked -> onOptionsChange { it.copy(includeDates = checked) } },
            )
          }
          ExportSwitch(
            label = stringResource(R.string.export_include_separators),
            checked = options.includeSeparators,
            onCheckedChange = { checked -> onOptionsChange { it.copy(includeSeparators = checked) } },
          )
          ExportSwitch(
            label = stringResource(R.string.export_reverse_notes),
            checked = options.reverseNotes,
            onCheckedChange = { checked -> onOptionsChange { it.copy(reverseNotes = checked) } },
          )
          if (preview.hasAudio) {
            ExportSwitch(
              label = stringResource(R.string.export_hide_voice_markers),
              checked = options.hideVoiceMarkers,
              onCheckedChange = { checked -> onOptionsChange { it.copy(hideVoiceMarkers = checked) } },
            )
          }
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
      if (preview != null) {
        TextButton(
          enabled = preview.text.isNotEmpty(),
          onClick = { copyTextToClipboard(context, title, preview.text, R.string.markdown_copy_error) },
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
      .clip(MaterialTheme.shapes.medium)
      .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
      .padding(horizontal = 8.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(label, modifier = Modifier.weight(1f))
    Switch(checked = checked, onCheckedChange = null)
  }
}
