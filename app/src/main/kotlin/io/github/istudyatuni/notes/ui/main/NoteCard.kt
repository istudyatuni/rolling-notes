package io.github.istudyatuni.notes.ui.main

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
internal fun NoteCard(entry: NoteWithChildren) {
  Card(
    modifier = Modifier.fillMaxWidth(),
    shape = MaterialTheme.shapes.extraLarge,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
  ) {
    Column(
      modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Text(entry.note.text, style = MaterialTheme.typography.bodyLarge)
      for (child in entry.children) {
        key(child.id) { ChildCard(child) }
      }
      NoteTime(entry.note)
    }
  }
}

@Composable
private fun ChildCard(note: Note) {
  Surface(
    modifier = Modifier.fillMaxWidth().padding(start = 12.dp),
    shape = MaterialTheme.shapes.large,
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
  ) {
    Column(Modifier.padding(start = 12.dp, top = 12.dp, end = 12.dp)) {
      Text(note.text, style = MaterialTheme.typography.bodyMedium)
      NoteTime(note)
    }
  }
}

@Composable
private fun NoteTime(note: Note) {
  val locale = LocalConfiguration.current.locales[0]
  val dateFormat = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale) }
  val created = stringResource(
    R.string.note_created_at,
    formattedTimestamp(note.createdAt, note.createdZoneId, dateFormat),
  )
  val updated = note.updatedAt?.let { time ->
    stringResource(R.string.note_updated_at, formattedTimestamp(time, note.updatedZoneId ?: time.offset, dateFormat))
  }
  val createdTime = note.createdAt.format(clockFormat)
  val timeLabel = note.updatedAt?.let {
    stringResource(R.string.note_time_with_edit, createdTime, it.format(clockFormat))
  } ?: createdTime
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
      .semantics { contentDescription = spoken },
    contentAlignment = Alignment.CenterStart,
  ) {
    Text(
      timeLabel,
      style = MaterialTheme.typography.labelMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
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
private fun formattedTimestamp(time: OffsetDateTime, zone: ZoneId, dateFormat: DateTimeFormatter): String =
  stringResource(
    R.string.note_full_time,
    time.format(dateFormat),
    time.format(clockFormat),
    zone.id,
    time.format(offsetFormat),
  )
