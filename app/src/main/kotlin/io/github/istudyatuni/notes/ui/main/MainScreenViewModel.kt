package io.github.istudyatuni.notes.ui.main

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.istudyatuni.notes.data.Group
import io.github.istudyatuni.notes.data.NoteWithChildren
import io.github.istudyatuni.notes.data.NotesRepository
import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

class MainScreenViewModel(
  notesRepository: NotesRepository,
  day: LocalDate = LocalDate.now(),
) : ViewModel() {
  @OptIn(ExperimentalCoroutinesApi::class)
  val uiState: StateFlow<MainScreenUiState> =
    notesRepository.observeGroups()
      .map { it.first() }
      .distinctUntilChanged()
      .flatMapLatest { group ->
        notesRepository.observeNotes(group.id, day)
          .map<List<NoteWithChildren>, MainScreenUiState> { MainScreenUiState.Success(group, it) }
      }
      .catch { emit(MainScreenUiState.Error(it)) }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), MainScreenUiState.Loading)
}

sealed interface MainScreenUiState {
  object Loading : MainScreenUiState

  data class Error(val throwable: Throwable) : MainScreenUiState

  data class Success(val group: Group, val notes: List<NoteWithChildren>) : MainScreenUiState
}
