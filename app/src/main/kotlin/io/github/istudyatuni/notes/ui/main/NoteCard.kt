package io.github.istudyatuni.notes.ui.main

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.istudyatuni.notes.R
import io.github.istudyatuni.notes.data.Note
import io.github.istudyatuni.notes.data.NoteWithChildren
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private val clockFormat = DateTimeFormatter.ofPattern("HH:mm")
private val offsetFormat = DateTimeFormatter.ofPattern("xxx")

@Composable
internal fun NoteCard(
  entry: NoteWithChildren,
  draft: NoteDraft?,
  onEditorAction: (NoteEditorAction) -> Unit,
  editor: @Composable () -> Unit,
  selection: NoteSelectionState?,
  onToggleSelection: (Long) -> Unit,
  showMatchingChildren: Boolean,
  revealedNoteIds: Set<Long>,
  onToggleVisibility: ((Long) -> Unit)?,
) {
  val note = entry.note
  val privateMode = onToggleVisibility != null
  val textHidden = privateMode && note.id !in revealedNoteIds
  val editing = draft?.noteId == note.id
  val editingSubnote = draft?.parentId == note.id
  val toggleNoteText = onToggleVisibility?.let { toggle -> { toggle(note.id) } }
  val addingChild = draft != null && draft.noteId == null
  var childrenExpanded by rememberSaveable { mutableStateOf(true) }
  LaunchedEffect(editingSubnote) {
    if (editingSubnote) childrenExpanded = true
  }
  val showChildren = childrenExpanded || editingSubnote || selection != null || showMatchingChildren
  val visibleChildren = if (showChildren) entry.children else emptyList()
  val bottomPadding = if (addingChild || visibleChildren.isNotEmpty()) 16.dp else 0.dp
  val childPadding = Modifier.padding(horizontal = 16.dp)
  NoteCardSurface {
    Column(
      modifier = Modifier.fillMaxWidth()
        .toggleNoteSelection(note.id, selection, onToggleSelection)
        .padding(bottom = bottomPadding),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Column(
        modifier = Modifier.fillMaxWidth()
          .tapToToggleNoteText(textHidden, toggleNoteText.takeUnless { editing || selection != null })
          .padding(start = 16.dp, top = 16.dp, end = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        if (selection != null) {
          NoteSelectionContent(note, selection, textHidden, toggleNoteText)
        } else {
          if (editing) {
            editor()
          } else {
            NotePreviewText(note.text, hidden = textHidden, style = MaterialTheme.typography.bodyLarge)
          }
          NoteActions(note, editing, onEditorAction) { actionColors ->
            if (entry.children.isNotEmpty() && !showMatchingChildren) {
              IconButton(
                onClick = { childrenExpanded = !childrenExpanded },
                enabled = !editingSubnote,
                colors = actionColors,
              ) {
                Icon(
                  if (showChildren) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                  stringResource(if (showChildren) R.string.collapse_subnotes else R.string.expand_subnotes),
                )
              }
            }
          }
        }
      }
      if (addingChild) {
        ChildSurface(modifier = childPadding) { Box(Modifier.padding(bottom = 8.dp)) { editor() } }
      }
      for (child in visibleChildren) {
        key(child.id) {
          val editingChild = draft?.noteId == child.id
          val childTextHidden = privateMode && child.id !in revealedNoteIds
          val toggleChildText = onToggleVisibility?.let { toggle -> { toggle(child.id) } }
          val childModifier = if (selection != null) {
            Modifier.toggleNoteSelection(child.id, selection, onToggleSelection)
          } else {
            Modifier.tapToToggleNoteText(childTextHidden, toggleChildText.takeUnless { editingChild })
          }
          ChildSurface(modifier = childPadding, contentModifier = childModifier) {
            if (selection != null) {
              NoteSelectionContent(child, selection, childTextHidden, toggleChildText)
            } else {
              if (editingChild) {
                editor()
              } else {
                NotePreviewText(
                  child.text,
                  hidden = childTextHidden,
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              NoteActions(child, editingChild, onEditorAction)
            }
          }
        }
      }
    }
  }
}

private fun Modifier.toggleNoteSelection(
  id: Long,
  selection: NoteSelectionState?,
  onToggle: (Long) -> Unit,
): Modifier = if (selection == null) this else toggleable(
  value = id in selection.ids,
  enabled = !selection.isDeleting,
  role = Role.Checkbox,
  onValueChange = { onToggle(id) },
)

@Composable
private fun NoteSelectionContent(
  note: Note,
  selection: NoteSelectionState,
  textHidden: Boolean,
  onToggleVisibility: (() -> Unit)?,
) {
  val subnote = note.parentId != null
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .sizeIn(minHeight = 48.dp)
      .padding(bottom = 4.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    verticalAlignment = Alignment.Top,
  ) {
    Checkbox(checked = note.id in selection.ids, onCheckedChange = null, enabled = !selection.isDeleting)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
      NoteTextVisibility(textHidden, Modifier.tapToToggleNoteText(textHidden, onToggleVisibility)) {
        Text(
          note.text,
          style = if (subnote) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
          color = if (subnote) MaterialTheme.colorScheme.onSurfaceVariant else LocalContentColor.current,
        )
      }
      NoteTime(note, interactive = false)
    }
  }
}

@Composable
internal fun ReorderNoteCard(
  text: String,
  dragging: Boolean,
  textHidden: Boolean,
  onToggleVisibility: (() -> Unit)?,
  handle: @Composable () -> Unit,
) {
  NoteCardSurface(dragging) {
    Row(
      modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(end = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Box(
        modifier = Modifier.weight(1f).fillMaxHeight()
          .tapToToggleNoteText(textHidden, onToggleVisibility)
          .padding(start = 16.dp, end = 8.dp),
        contentAlignment = Alignment.CenterStart,
      ) {
        NoteTextVisibility(hidden = textHidden) {
          Text(
            text,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
      handle()
    }
  }
}

@Composable
private fun NoteCardSurface(dragging: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
  Card(
    modifier = Modifier.fillMaxWidth(),
    shape = MaterialTheme.shapes.medium,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    elevation = CardDefaults.cardElevation(defaultElevation = if (dragging) 4.dp else 0.dp),
    content = content,
  )
}

@Composable
private fun ChildSurface(
  modifier: Modifier,
  contentModifier: Modifier = Modifier,
  content: @Composable () -> Unit,
) {
  val colors = MaterialTheme.colorScheme
  Surface(
    modifier = modifier.fillMaxWidth(),
    shape = MaterialTheme.shapes.small,
    color = colors.onSurface.copy(alpha = 0.05f).compositeOver(colors.surfaceContainerHighest),
    contentColor = colors.onSurface,
  ) {
    Column(contentModifier.padding(start = 12.dp, top = 12.dp, end = 12.dp)) {
      content()
    }
  }
}

@Composable
private fun NoteActions(
  note: Note,
  editing: Boolean,
  onEditorAction: (NoteEditorAction) -> Unit,
  leadingAction: @Composable (IconButtonColors) -> Unit = {},
) {
  val actionColors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant)
  Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.weight(1f)) { NoteTime(note) }
    if (!editing) {
      leadingAction(actionColors)
      val context = LocalContext.current
      val clipLabel = stringResource(R.string.note_text)
      IconButton(
        onClick = { copyTextToClipboard(context, clipLabel, note.text, R.string.note_copy_error) },
        colors = actionColors,
      ) {
        val label = if (note.parentId == null) R.string.copy_note_text else R.string.copy_subnote_text
        Icon(Icons.Filled.ContentCopy, stringResource(label))
      }
      IconButton(onClick = { onEditorAction(NoteEditorAction.Edit(note)) }, colors = actionColors) {
        val label = if (note.parentId == null) R.string.edit_note else R.string.edit_subnote
        Icon(Icons.Filled.Edit, stringResource(label))
      }
    }
    if (note.parentId == null) {
      IconButton(onClick = { onEditorAction(NoteEditorAction.AddChild(note.id)) }, colors = actionColors) {
        Icon(Icons.Filled.Add, stringResource(R.string.add_subnote))
      }
    }
  }
}

@Composable
private fun NoteTime(note: Note, interactive: Boolean = true) {
  val createdTime = note.createdAt.format(clockFormat)
  val updatedTime = note.updatedAt?.format(clockFormat)
  if (!interactive) {
    NoteTimeLabel(createdTime, updatedTime)
    return
  }

  val locale = LocalConfiguration.current.locales[0]
  val dateFormat = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale) }
  val created = stringResource(
    R.string.note_created_at,
    formattedTimestamp(note.createdAt, note.createdZoneId, dateFormat),
  )
  val updated = note.updatedAt?.let { time ->
    stringResource(R.string.note_updated_at, formattedTimestamp(time, note.updatedZoneId ?: time.offset, dateFormat))
  }
  val spoken = listOfNotNull(created, updated).joinToString("\n")
  var showDetails by rememberSaveable { mutableStateOf(false) }

  Box(
    modifier = Modifier
      .minimumInteractiveComponentSize()
      .clip(MaterialTheme.shapes.small)
      .clickable(
        role = Role.Button,
        onClickLabel = stringResource(R.string.show_time_details),
        onClick = { showDetails = true },
      )
      .clearAndSetSemantics { contentDescription = spoken }
      .padding(horizontal = 8.dp, vertical = 4.dp),
  ) {
    NoteTimeLabel(createdTime, updatedTime)
  }
  if (showDetails) {
    AlertDialog(
      onDismissRequest = { showDetails = false },
      title = { Text(stringResource(R.string.note_time_details)) },
      text = { Text(spoken, modifier = Modifier.verticalScroll(rememberScrollState())) },
      confirmButton = {
        TextButton(onClick = { showDetails = false }) { Text(stringResource(R.string.close)) }
      },
    )
  }
}

@Composable
private fun NoteTimeLabel(createdTime: String, updatedTime: String?) {
  val color = MaterialTheme.colorScheme.onSurfaceVariant
  Row(
    horizontalArrangement = Arrangement.spacedBy(4.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(createdTime, style = MaterialTheme.typography.labelMedium, color = color)
    if (updatedTime != null) {
      Icon(
        Icons.Filled.Edit,
        contentDescription = stringResource(R.string.note_updated_at, updatedTime),
        modifier = Modifier.size(12.dp),
        tint = color,
      )
    }
  }
}

@Composable
private fun formattedTimestamp(time: OffsetDateTime, zone: ZoneId, dateFormat: DateTimeFormatter): String =
  stringResource(
    R.string.note_full_time,
    time.format(dateFormat),
    time.format(clockFormat),
    zone.id,
    time.format(offsetFormat),
  )
