package io.github.istudyatuni.notes.ui.main

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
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
import com.composables.icons.lucide.R as LucideResources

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
) {
  val note = entry.note
  val addingChild = draft != null && draft.noteId == null
  val bottomPadding = if (addingChild || entry.children.isNotEmpty()) 16.dp else 0.dp
  NoteCardSurface {
    Column(
      modifier = Modifier
        .toggleNoteSelection(note.id, selection, onToggleSelection)
        .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = bottomPadding),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      if (selection != null) {
        NoteSelectionContent(note, selection)
      } else {
        if (draft?.noteId == note.id) {
          editor()
        } else {
          Text(note.text, style = MaterialTheme.typography.bodyLarge)
        }
        NoteActions(note, draft?.noteId == note.id, onEditorAction)
      }
      if (addingChild) {
        ChildSurface { Box(Modifier.padding(bottom = 8.dp)) { editor() } }
      }
      for (child in entry.children) {
        key(child.id) {
          ChildSurface(contentModifier = Modifier.toggleNoteSelection(child.id, selection, onToggleSelection)) {
            if (selection != null) {
              NoteSelectionContent(child, selection)
            } else {
              val editing = draft?.noteId == child.id
              if (editing) {
                editor()
              } else {
                Text(
                  child.text,
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              NoteActions(child, editing, onEditorAction)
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
private fun NoteSelectionContent(note: Note, selection: NoteSelectionState) {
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
      Text(
        note.text,
        style = if (subnote) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
        color = if (subnote) MaterialTheme.colorScheme.onSurfaceVariant else LocalContentColor.current,
      )
      NoteTime(note, interactive = false)
    }
  }
}

@Composable
internal fun ReorderNoteCard(text: String, dragging: Boolean, handle: @Composable () -> Unit) {
  NoteCardSurface(dragging) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text,
        modifier = Modifier.weight(1f),
        style = MaterialTheme.typography.bodyLarge,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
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
private fun ChildSurface(contentModifier: Modifier = Modifier, content: @Composable () -> Unit) {
  val colors = MaterialTheme.colorScheme
  Surface(
    modifier = Modifier.fillMaxWidth(),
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
) {
  Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.weight(1f)) { NoteTime(note) }
    if (!editing) {
      val context = LocalContext.current
      val clipLabel = stringResource(R.string.note_text)
      IconButton(onClick = { copyTextToClipboard(context, clipLabel, note.text, R.string.note_copy_error) }) {
        val label = if (note.parentId == null) R.string.copy_note_text else R.string.copy_subnote_text
        Icon(painterResource(LucideResources.drawable.lucide_ic_copy), stringResource(label))
      }
      IconButton(onClick = { onEditorAction(NoteEditorAction.Edit(note)) }) {
        val label = if (note.parentId == null) R.string.edit_note else R.string.edit_subnote
        Icon(Icons.Filled.Edit, stringResource(label))
      }
    }
    if (note.parentId == null) {
      IconButton(onClick = { onEditorAction(NoteEditorAction.AddChild(note.id)) }) {
        Icon(Icons.Filled.Add, stringResource(R.string.add_subnote))
      }
    }
  }
}

@Composable
private fun NoteTime(note: Note, interactive: Boolean = true) {
  val createdTime = note.createdAt.format(clockFormat)
  val timeLabel = note.updatedAt?.let {
    stringResource(R.string.note_time_with_edit, createdTime, it.format(clockFormat))
  } ?: createdTime
  if (!interactive) {
    NoteTimeLabel(timeLabel)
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
      .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
      .clickable(
        role = Role.Button,
        onClickLabel = stringResource(R.string.show_time_details),
        onClick = { showDetails = true },
      )
      .clearAndSetSemantics { contentDescription = spoken },
    contentAlignment = Alignment.CenterStart,
  ) {
    NoteTimeLabel(timeLabel)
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
private fun NoteTimeLabel(timeLabel: String) {
  Text(
    timeLabel,
    style = MaterialTheme.typography.labelMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
  )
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
