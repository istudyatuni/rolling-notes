package io.github.istudyatuni.notes.ui.main

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.istudyatuni.notes.R
import io.github.istudyatuni.notes.data.Group
import io.github.istudyatuni.notes.ui.displayName
import java.time.LocalDate

internal data class ParentMoveState(
  val id: Long,
  val previousParentId: Long?,
  val targetId: Long? = null,
  val isMoving: Boolean = false,
  val failed: Boolean = false,
) {
  fun canSelect(noteId: Long) = noteId != id && noteId != previousParentId
}

internal sealed interface ParentMoveAction {
  data class Start(val id: Long) : ParentMoveAction
  data class Select(val id: Long) : ParentMoveAction
  data object Cancel : ParentMoveAction
  data object Dismiss : ParentMoveAction
  data object Confirm : ParentMoveAction
}

@Composable
internal fun ParentMoveDialog(
  state: ParentMoveState,
  targetSummary: String?,
  onAction: (ParentMoveAction) -> Unit,
) {
  val dismiss = { onAction(ParentMoveAction.Dismiss) }
  AlertDialog(
    onDismissRequest = dismiss,
    title = { Text(stringResource(R.string.confirm_move_under_note)) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (targetSummary != null) {
          Text(targetSummary, maxLines = 4, overflow = TextOverflow.Ellipsis)
        }
        if (state.failed) {
          Text(stringResource(R.string.note_transfer_error), color = MaterialTheme.colorScheme.error)
        }
      }
    },
    dismissButton = {
      TextButton(onClick = dismiss, enabled = !state.isMoving) { Text(stringResource(R.string.cancel)) }
    },
    confirmButton = {
      TextButton(onClick = { onAction(ParentMoveAction.Confirm) }, enabled = !state.isMoving) {
        Text(stringResource(R.string.confirm_note_transfer))
      }
    },
  )
}

@Composable
internal fun SelectParentForTransferDialog(onDismiss: () -> Unit) {
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.transfer_select_parent)) },
    confirmButton = {
      TextButton(onClick = onDismiss) { Text(stringResource(R.string.back_to_selection)) }
    },
  )
}

@Composable
internal fun NoteTransferState.confirmLabel(targetDay: LocalDate? = null): String {
  if (!hasUnselectedParents) return stringResource(R.string.confirm_note_transfer)
  val count = sources.count { it.day != targetDay }
  return pluralStringResource(R.plurals.confirm_selected_note_transfer, count, count)
}

@Composable
internal fun NoteTransferDialog(
  state: NoteTransferState,
  groups: List<Group>,
  onConfirm: (Long) -> Unit,
  onDismiss: () -> Unit,
) {
  var selectedId by rememberSaveable { mutableStateOf<Long?>(null) }
  val destination = groups.firstOrNull { it.id == selectedId }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.move_to_group)) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.hasUnselectedParents) Text(stringResource(R.string.transfer_unselected_parents))
        LazyColumn(Modifier.weight(1f, fill = false).selectableGroup()) {
          items(groups, key = Group::id) { group ->
            val selected = group.id == selectedId
            Row(
              modifier = Modifier.fillMaxWidth()
                .selectable(selected, enabled = !state.isMoving, role = Role.RadioButton) { selectedId = group.id }
                .heightIn(min = 48.dp)
                .padding(horizontal = 8.dp),
              horizontalArrangement = Arrangement.spacedBy(16.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              RadioButton(selected, onClick = null, enabled = !state.isMoving)
              Text(group.displayName(), style = MaterialTheme.typography.bodyLarge)
            }
          }
        }
        if (state.failed) {
          Text(stringResource(R.string.note_transfer_error), color = MaterialTheme.colorScheme.error)
        }
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, enabled = !state.isMoving) { Text(stringResource(R.string.cancel)) }
    },
    confirmButton = {
      TextButton(onClick = { destination?.let { onConfirm(it.id) } }, enabled = destination != null && !state.isMoving) {
        Text(state.confirmLabel())
      }
    },
  )
}
