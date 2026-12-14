package io.github.istudyatuni.notes.ui.main

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import io.github.istudyatuni.notes.R
import java.time.LocalDate
import kotlinx.coroutines.flow.collectLatest

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NoteEditor(
  draft: NoteDraft,
  state: NoteEditorState,
  onAction: (NoteEditorAction) -> Unit,
  today: LocalDate,
  onDismissDatePicker: (() -> Unit)?,
) {
  val focusRequester = remember { FocusRequester() }
  val bringIntoViewRequester = remember { BringIntoViewRequester() }
  val keyboard = LocalSoftwareKeyboardController.current
  val ime = WindowInsets.ime
  val density = LocalDensity.current
  var textFieldValue by remember {
    mutableStateOf(TextFieldValue(draft.text, selection = TextRange(draft.text.length)))
  }

  fun updateValue(value: TextFieldValue) {
    val textChanged = value.text != textFieldValue.text
    textFieldValue = value
    if (textChanged) onAction(NoteEditorAction.ChangeText(value.text))
  }

  if (onDismissDatePicker != null) {
    // Keep the insertion range even if moving focus to the calendar clears the selection.
    val start = rememberSaveable { textFieldValue.selection.start }
    val end = rememberSaveable { textFieldValue.selection.end }
    val input = textFieldValue.copy(selection = TextRange(start, end))
    NotesCalendarDialog(
      day = today,
      today = today,
      noteDays = emptySet(),
      allowFuture = true,
      confirmLabel = { stringResource(R.string.insert_date) },
      onDismiss = {
        textFieldValue = input
        onDismissDatePicker()
      },
      onSelectDay = { date ->
        updateValue(input.insertDate(date))
        onDismissDatePicker()
      },
    )
  }

  LaunchedEffect(state.dialog, onDismissDatePicker != null) {
    if (onDismissDatePicker != null) {
      keyboard?.hide()
    } else if (state.dialog == null && !state.isWriting) {
      focusRequester.requestFocus()
      keyboard?.show()
      bringIntoViewRequester.bringIntoView()
    }
  }
  LaunchedEffect(ime, density) {
    snapshotFlow { ime.getBottom(density) }.collectLatest { bottom ->
      if (bottom > 0) {
        withFrameNanos {}
        bringIntoViewRequester.bringIntoView()
      }
    }
  }

  Column(
    modifier = Modifier.fillMaxWidth().bringIntoViewRequester(bringIntoViewRequester),
    verticalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    OutlinedTextField(
      value = textFieldValue.copy(text = draft.text),
      onValueChange = ::updateValue,
      modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
      label = { Text(stringResource(R.string.note_text)) },
      minLines = 3,
      maxLines = 5,
      readOnly = state.isWriting,
      keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
    )
    val error = when (state.error) {
      NoteEditorError.Save -> R.string.note_save_error
      NoteEditorError.Delete -> R.string.note_delete_error
      NoteEditorError.Promote, NoteEditorError.UndoPromotion, NoteEditorError.UndoAudio, null -> null
    }
    if (error != null) {
      Text(
        stringResource(error),
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodySmall,
      )
    }
    FlowRow(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
    ) {
      if (draft.noteId != null) {
        TextButton(
          onClick = { onAction(NoteEditorAction.RequestDelete) },
          enabled = !state.isWriting,
        ) {
          Text(stringResource(R.string.delete_note))
        }
      }
      TextButton(onClick = { onAction(NoteEditorAction.Cancel) }, enabled = !state.isWriting) {
        Text(stringResource(R.string.cancel))
      }
      Button(onClick = { onAction(NoteEditorAction.Save) }, enabled = state.canSave) {
        Text(stringResource(R.string.save_note))
      }
    }
  }
}

internal fun TextFieldValue.insertDate(date: LocalDate): TextFieldValue {
  val formatted = date.toString()
  return TextFieldValue(
    text = text.replaceRange(selection.min, selection.max, formatted),
    selection = TextRange(selection.min + formatted.length),
  )
}

@Composable
internal fun NoteEditorActionBar(
  state: NoteEditorState,
  onAction: (NoteEditorAction) -> Unit,
  onInsertDate: () -> Unit,
  modifier: Modifier = Modifier,
  actions: @Composable RowScope.() -> Unit = {},
) {
  val colors = MaterialTheme.colorScheme
  // Higher container levels are lighter in dark themes and darker in light themes.
  // Keep the bar lighter than surfaceContainer so it stands out above the keyboard.
  val background = if (colors.surface.luminance() < 0.5f) colors.surfaceContainerHigh else colors.surfaceContainerLowest
  Surface(modifier = modifier, color = background) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
        .padding(horizontal = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
        EditorActionButton(
          icon = Icons.Filled.DateRange,
          label = stringResource(R.string.insert_date),
          onClick = onInsertDate,
          enabled = !state.isWriting,
        )
        actions()
      }
      EditorActionButton(
        icon = Icons.Filled.Close,
        label = stringResource(R.string.cancel),
        onClick = { onAction(NoteEditorAction.Cancel) },
        enabled = !state.isWriting,
      )
      EditorActionButton(
        icon = Icons.Filled.Check,
        label = stringResource(R.string.save_note),
        onClick = { onAction(NoteEditorAction.Save) },
        enabled = state.canSave,
        colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.primary),
      )
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditorActionButton(
  icon: ImageVector,
  label: String,
  onClick: () -> Unit,
  enabled: Boolean,
  colors: IconButtonColors = IconButtonDefaults.iconButtonColors(),
) {
  TooltipBox(
    positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
    tooltip = { PlainTooltip { Text(label) } },
    state = rememberTooltipState(),
    focusable = false,
  ) {
    IconButton(onClick = onClick, enabled = enabled, colors = colors) {
      Icon(icon, contentDescription = label)
    }
  }
}

@Composable
internal fun NoteEditorDialogs(state: NoteEditorState, onAction: (NoteEditorAction) -> Unit) {
  val draft = state.draft ?: return
  val dismiss = { onAction(NoteEditorAction.DismissDialog) }
  when (state.dialog) {
    NoteEditorDialog.UnsavedChanges -> AlertDialog(
      onDismissRequest = dismiss,
      title = { Text(stringResource(R.string.unsaved_note_title)) },
      text = { Text(stringResource(R.string.unsaved_note_message)) },
      confirmButton = {
        TextButton(onClick = { onAction(NoteEditorAction.Save) }, enabled = draft.canSave) {
          Text(stringResource(R.string.save_note))
        }
      },
      dismissButton = {
        TextButton(onClick = dismiss) { Text(stringResource(R.string.keep_editing_note)) }
        TextButton(onClick = { onAction(NoteEditorAction.Discard) }) {
          Text(stringResource(R.string.discard_note))
        }
      },
    )
    NoteEditorDialog.Delete -> AlertDialog(
      onDismissRequest = dismiss,
      title = {
        val title = if (draft.parentId == null) R.string.delete_note_title else R.string.delete_subnote_title
        Text(stringResource(title))
      },
      text = if (draft.parentId == null) {
        { Text(stringResource(R.string.delete_note_message)) }
      } else {
        null
      },
      confirmButton = {
        TextButton(onClick = { onAction(NoteEditorAction.ConfirmDelete) }) {
          Text(stringResource(R.string.delete_note))
        }
      },
      dismissButton = {
        TextButton(onClick = dismiss) { Text(stringResource(R.string.cancel)) }
      },
    )
    null -> Unit
  }
}
