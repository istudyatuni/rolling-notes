package io.github.istudyatuni.notes.ui.main

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.istudyatuni.notes.data.Group
import io.github.istudyatuni.notes.data.NoteWithChildren
import io.github.istudyatuni.notes.data.NotesRepository
import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

class MainScreenViewModel(
  notesRepository: NotesRepository,
  private val currentDate: () -> LocalDate = { LocalDate.now() },
) : ViewModel() {
  private val selectedGroupId = MutableStateFlow<Long?>(null)
  private val dates = MutableStateFlow(DaySelection(today = currentDate()))

  @OptIn(ExperimentalCoroutinesApi::class)
  val uiState: StateFlow<MainScreenUiState> =
    combine(notesRepository.observeGroups(), selectedGroupId, dates) { groups, groupId, selection ->
      MainScreenUiState.Content(
        groups = groups,
        group = groups.firstOrNull { it.id == groupId } ?: groups.first(),
        day = selection.day,
        today = selection.today,
      )
    }
      .flatMapLatest { content ->
        notesRepository.observeNotes(content.group.id, content.day)
          .map<List<NoteWithChildren>, MainScreenUiState> { content.copy(notes = it) }
          .onStart { emit(content) }
      }
      .catch { emit(MainScreenUiState.Error(it)) }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), MainScreenUiState.Loading)

  fun selectGroup(groupId: Long) {
    selectedGroupId.value = groupId
  }

  fun selectDay(day: LocalDate) {
    dates.update { it.select(day) }
  }

  fun shiftDay(days: Long) {
    dates.update { it.select(it.day.plusDays(days)) }
  }

  fun showToday() {
    dates.update { it.copy(archiveDay = null) }
  }

  fun refreshToday() {
    val today = currentDate()
    dates.update { DaySelection(today, it.archiveDay?.takeIf { day -> day < today }) }
  }
}

private data class DaySelection(val today: LocalDate, val archiveDay: LocalDate? = null) {
  val day: LocalDate get() = archiveDay ?: today

  fun select(day: LocalDate): DaySelection =
    if (day <= today) copy(archiveDay = day.takeIf { it < today }) else this
}

sealed interface MainScreenUiState {
  data object Loading : MainScreenUiState

  data class Error(val throwable: Throwable) : MainScreenUiState

  data class Content(
    val groups: List<Group>,
    val group: Group,
    val day: LocalDate,
    val today: LocalDate,
    val notes: List<NoteWithChildren>? = null,
  ) : MainScreenUiState
}
