package io.github.istudyatuni.notes.ui.main

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import io.github.istudyatuni.notes.R
import io.github.istudyatuni.notes.data.NoteWithChildren

internal data class NoteSelectionState(
  val ids: Set<Long> = emptySet(),
  val status: NoteSelectionStatus = NoteSelectionStatus.Selecting,
) {
  val isDeleting: Boolean get() = status == NoteSelectionStatus.Deleting
}

internal enum class NoteSelectionStatus { Selecting, ConfirmingDelete, Deleting, DeleteFailed }

internal sealed interface NoteSelectionAction {
  data object Start : NoteSelectionAction
  data object Cancel : NoteSelectionAction
  data class Toggle(val id: Long) : NoteSelectionAction
  data object SelectAll : NoteSelectionAction
  data object Export : NoteSelectionAction
  data class Transfer(val kind: NoteTransferKind) : NoteSelectionAction
  data object RequestDelete : NoteSelectionAction
  data object ConfirmDelete : NoteSelectionAction
  data object DismissDelete : NoteSelectionAction
}

internal fun List<NoteWithChildren>.noteIds(): Set<Long> = buildSet {
  for (entry in this@noteIds) {
    add(entry.note.id)
    for (child in entry.children) add(child.id)
  }
}

@Composable
internal fun NoteSelectionActions(
  state: NoteSelectionState,
  noteIds: Set<Long>,
  canTransferGroup: Boolean,
  onAction: (NoteSelectionAction) -> Unit,
) {
  IconButton(
    onClick = { onAction(NoteSelectionAction.SelectAll) },
    enabled = !state.isDeleting && !state.ids.containsAll(noteIds),
  ) {
    Icon(painterResource(R.drawable.ic_select_all), stringResource(R.string.select_all_notes))
  }
  val enabled = !state.isDeleting && state.ids.any { it in noteIds }
  var expanded by remember(enabled) { mutableStateOf(false) }
  Box {
    IconButton(onClick = { expanded = true }, enabled = enabled) {
      Icon(Icons.Filled.MoreVert, stringResource(R.string.more_options))
    }
    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
      DropdownMenuItem(
        text = { Text(stringResource(R.string.export_selected_notes)) },
        onClick = {
          expanded = false
          onAction(NoteSelectionAction.Export)
        },
      )
      DropdownMenuItem(
        text = { Text(stringResource(R.string.move_to_group)) },
        enabled = canTransferGroup,
        onClick = {
          expanded = false
          onAction(NoteSelectionAction.Transfer(NoteTransferKind.Group))
        }
      )
      DropdownMenuItem(
        text = { Text(stringResource(R.string.move_to_date)) },
        onClick = {
          expanded = false
          onAction(NoteSelectionAction.Transfer(NoteTransferKind.Date))
        }
      )
      DropdownMenuItem(
        text = { Text(stringResource(R.string.delete_note)) },
        onClick = {
          expanded = false
          onAction(NoteSelectionAction.RequestDelete)
        },
      )
    }
  }
}

@Composable
internal fun DeleteSelectedNotesDialog(
  includesChildren: Boolean,
  onAction: (NoteSelectionAction) -> Unit,
) {
  AlertDialog(
    onDismissRequest = { onAction(NoteSelectionAction.DismissDelete) },
    title = { Text(stringResource(R.string.delete_selected_notes_title)) },
    text = if (includesChildren) {
      { Text(stringResource(R.string.delete_selected_notes_with_children)) }
    } else null,
    confirmButton = {
      TextButton(onClick = { onAction(NoteSelectionAction.ConfirmDelete) }) {
        Text(stringResource(R.string.delete_note))
      }
    },
    dismissButton = {
      TextButton(onClick = { onAction(NoteSelectionAction.DismissDelete) }) {
        Text(stringResource(R.string.cancel))
      }
    },
  )
}
