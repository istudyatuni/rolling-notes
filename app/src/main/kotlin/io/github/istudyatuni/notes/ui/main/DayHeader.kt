package io.github.istudyatuni.notes.ui.main

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.istudyatuni.notes.R
import io.github.istudyatuni.notes.data.NoteWithChildren
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.flow.Flow

@Composable
internal fun DayHeader(
  state: MainScreenUiState.Content,
  onSelectDay: (LocalDate) -> Unit,
  onShiftDay: (Long) -> Unit,
  onShowToday: () -> Unit,
  onShowAllDays: () -> Unit,
  observeNoteDays: (Long) -> Flow<Set<LocalDate>>,
) {
  val formatter = rememberDayFormatter()
  var showCalendar by rememberSaveable { mutableStateOf(false) }
  Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      if (state.day != null) {
        IconButton(onClick = { onShiftDay(-1) }) {
          Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.previous_day))
        }
      }
      FilledTonalButton(onClick = { showCalendar = true }, modifier = Modifier.weight(1f)) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
          Icon(Icons.Filled.DateRange, contentDescription = null)
          Text(
            state.day?.format(formatter) ?: stringResource(R.string.choose_date),
            modifier = Modifier.weight(1f, fill = false),
            textAlign = TextAlign.Center,
          )
        }
      }
      if (state.day != null) {
        IconButton(onClick = { onShiftDay(1) }, enabled = state.day < state.today) {
          Icon(Icons.AutoMirrored.Filled.ArrowForward, stringResource(R.string.next_day))
        }
      }
    }
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Box(Modifier.weight(1f)) {
        state.notes?.let {
          if (state.searchQuery?.active == true) {
            Text(
              stringResource(R.string.search_match_count, state.matchedIds.size),
              style = MaterialTheme.typography.labelLarge,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          } else {
            NoteCount(it)
          }
        }
      }
      if (state.searchQuery != null && state.day != null) {
        TextButton(onClick = onShowAllDays) { Text(stringResource(R.string.search_all_days)) }
      }
      if (state.day != state.today) {
        TextButton(onClick = onShowToday) { Text(stringResource(R.string.today)) }
      }
    }
  }
  if (showCalendar) {
    val noteDays by remember(state.group.id, observeNoteDays) { observeNoteDays(state.group.id) }
      .collectAsStateWithLifecycle(initialValue = emptySet())
    NotesCalendarDialog(
      day = state.day ?: state.today,
      today = state.today,
      latestDay = maxOf(state.today, state.day ?: state.today),
      noteDays = noteDays,
      onDismiss = { showCalendar = false },
      onSelectDay = { day ->
        showCalendar = false
        onSelectDay(day)
      },
    )
  }
}

@Composable
private fun NoteCount(notes: List<NoteWithChildren>) {
  val count = pluralStringResource(R.plurals.note_count, notes.size, notes.size)
  val children = notes.sumOf { it.children.size }
  val style = MaterialTheme.typography.labelLarge
  val color = MaterialTheme.colorScheme.onSurfaceVariant
  if (children == 0) {
    Text(count, style = style, color = color)
  } else {
    val childCount = pluralStringResource(R.plurals.child_note_count, children, children)
    val spoken = stringResource(R.string.note_count_spoken, count, childCount)
    Box(Modifier.clearAndSetSemantics { contentDescription = spoken }) {
      Text(stringResource(R.string.note_count_with_children, count, children), style = style, color = color)
    }
  }
}

@Composable
internal fun rememberDayFormatter(): DateTimeFormatter {
  val locale = LocalConfiguration.current.locales[0]
  return remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale) }
}
