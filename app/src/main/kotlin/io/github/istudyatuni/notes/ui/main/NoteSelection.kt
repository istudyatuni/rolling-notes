package io.github.istudyatuni.notes.ui.main

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
  onAction: (NoteSelectionAction) -> Unit,
) {
  IconButton(
    onClick = { onAction(NoteSelectionAction.SelectAll) },
    enabled = !state.isDeleting && !state.ids.containsAll(noteIds),
  ) {
    Icon(painterResource(R.drawable.ic_select_all), stringResource(R.string.select_all_notes))
  }
  IconButton(
    onClick = { onAction(NoteSelectionAction.RequestDelete) },
    enabled = !state.isDeleting && state.ids.any { it in noteIds },
  ) {
    Icon(Icons.Filled.Delete, stringResource(R.string.delete_selected_notes))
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
