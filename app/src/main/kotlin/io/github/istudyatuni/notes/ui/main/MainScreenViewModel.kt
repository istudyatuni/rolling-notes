package io.github.istudyatuni.notes.ui.main

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.istudyatuni.notes.data.Group
import io.github.istudyatuni.notes.data.MarkdownExportOptions
import io.github.istudyatuni.notes.data.Note
import io.github.istudyatuni.notes.data.NoteTimestamp
import io.github.istudyatuni.notes.data.NoteWithChildren
import io.github.istudyatuni.notes.data.NotesRepository
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class MainScreenViewModel(
  private val notesRepository: NotesRepository,
  private val savedStateHandle: SavedStateHandle,
  private val currentTimestamp: () -> NoteTimestamp = { NoteTimestamp.now() },
  private val currentDate: () -> LocalDate = { LocalDate.now() },
) : ViewModel() {
  internal val privateMode = notesRepository.privateMode

  private val mutableEditorState = MutableStateFlow(NoteEditorState(draft = savedStateHandle[DRAFT_KEY]))
  internal val editorState: StateFlow<NoteEditorState> = mutableEditorState.asStateFlow()
  private val mutableReorderState = MutableStateFlow(NoteReorderState.Inactive)
  internal val reorderState: StateFlow<NoteReorderState> = mutableReorderState.asStateFlow()
  private val mutableSelectionState = MutableStateFlow<NoteSelectionState?>(null)
  internal val selectionState: StateFlow<NoteSelectionState?> = mutableSelectionState.asStateFlow()
  private val mutableExportState = MutableStateFlow<DayExportState?>(null)
  internal val exportState: StateFlow<DayExportState?> = mutableExportState.asStateFlow()
  internal val markdownExportOptions = notesRepository.markdownExportOptions
  private val mutableSearchQuery = MutableStateFlow<String?>(null)
  internal val searchQuery: StateFlow<String?> = mutableSearchQuery.asStateFlow()
  private var exportJob: Job? = null
  private val dates = MutableStateFlow(DaySelection(today = currentDate(), archiveDay = editorState.value.draft?.day))
  private var pendingAction: (() -> Unit)? = null
  private val settingsRequests = Channel<Unit>(Channel.CONFLATED)
  internal val openSettingsEvents = settingsRequests.receiveAsFlow()

  @OptIn(ExperimentalCoroutinesApi::class)
  val uiState: StateFlow<MainScreenUiState> =
    combine(
      notesRepository.observeGroups(),
      notesRepository.selectedGroupId,
      dates.map { it.day }.distinctUntilChanged(),
      editorState.map { it.draft?.groupId }.distinctUntilChanged(),
    ) { groups, selectedId, day, draftGroupId ->
      val selectedGroup = groups.firstOrNull { it.id == (draftGroupId ?: selectedId) } ?: groups.first()
      if (draftGroupId == null && selectedGroup.id != selectedId &&
        selectedId == notesRepository.selectedGroupId.value
      ) {
        notesRepository.selectGroup(selectedGroup.id)
      }
      MainScreenUiState.Content(
        groups = groups,
        group = selectedGroup,
        day = day,
        today = dates.value.today,
      )
    }
      .distinctUntilChanged()
      .combine(searchQuery) { content, query -> content.copy(searchQuery = query) }
      .flatMapLatest { content ->
        val query = content.searchQuery
        if (query.isNullOrBlank()) {
          notesRepository.observeNotes(content.group.id, content.day).map { content.copy(notes = it) }
        } else {
          notesRepository.searchNotes(content.group.id, content.day, query)
            .map { content.copy(notes = it) }
            .catch { emit(content.copy(searchFailed = true)) }
        }.onStart { emit(content) }
      }
      .combine<MainScreenUiState.Content, LocalDate, MainScreenUiState>(
        dates.map { it.today }.distinctUntilChanged(),
      ) { content, today ->
        content.copy(today = today)
      }
      .catch { emit(MainScreenUiState.Error(it)) }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), MainScreenUiState.Loading)

  internal fun setPrivateMode(enabled: Boolean) = notesRepository.setPrivateMode(enabled)

  internal fun observeNoteDays(groupId: Long) =
    notesRepository.observeNoteDays(groupId).catch { emit(emptySet()) }

  fun selectGroup(groupId: Long) {
    val selectedId = editorState.value.draft?.groupId ?: notesRepository.selectedGroupId.value
    if (groupId != selectedId) {
      changeNotesContext { notesRepository.selectGroup(groupId) }
    }
  }

  internal fun openSettings() {
    requestEditorExit { settingsRequests.trySend(Unit) }
  }

  internal fun openSearch() {
    if (uiState.value !is MainScreenUiState.Content || searchQuery.value != null ||
      selectionState.value != null || reorderState.value != NoteReorderState.Inactive
    ) return
    requestEditorExit { mutableSearchQuery.value = "" }
  }

  internal fun updateSearchQuery(query: String) {
    mutableSearchQuery.update { it?.let { query } }
  }

  internal fun closeSearch() {
    mutableSearchQuery.value = null
  }

  internal fun openExport() {
    val content = uiState.value as? MainScreenUiState.Content ?: return
    if (exportState.value != null) return
    requestEditorExit {
      mutableExportState.value = DayExportState.Loading
      exportJob = viewModelScope.launch {
        mutableExportState.value = try {
          // Read after the editor has saved, including any change still pending in the screen's flow.
          val notes = notesRepository.observeNotes(content.group.id, content.day).first()
          DayExportState.Ready(content.day, content.group, notes)
        } catch (exception: CancellationException) {
          throw exception
        } catch (_: Exception) {
          DayExportState.Failed
        }
      }
    }
  }

  internal fun closeExport() {
    exportJob?.cancel()
    exportJob = null
    mutableExportState.value = null
  }

  internal fun updateMarkdownExportOptions(update: (MarkdownExportOptions) -> MarkdownExportOptions) =
    notesRepository.updateMarkdownExportOptions(update)

  internal fun toggleReordering() {
    if (selectionState.value != null) return
    when (reorderState.value) {
      NoteReorderState.Inactive -> requestEditorExit { mutableReorderState.value = NoteReorderState.Ready }
      NoteReorderState.Ready, NoteReorderState.Failed -> mutableReorderState.value = NoteReorderState.Inactive
      NoteReorderState.Moving -> Unit
    }
  }

  internal fun moveRootNote(id: Long, offset: Int) {
    val state = reorderState.value
    if (state != NoteReorderState.Ready && state != NoteReorderState.Failed) return
    val notes = (uiState.value as? MainScreenUiState.Content)?.notes ?: return
    val index = notes.indexOfFirst { it.note.id == id }
    if (index == -1 || offset == 0 || index.toLong() + offset !in 0L..notes.lastIndex.toLong()) return

    mutableReorderState.value = NoteReorderState.Moving
    viewModelScope.launch {
      mutableReorderState.value = try {
        notesRepository.moveRootNote(id, offset)
        NoteReorderState.Ready
      } catch (exception: CancellationException) {
        throw exception
      } catch (_: Exception) {
        NoteReorderState.Failed
      }
    }
  }

  internal fun onSelectionAction(action: NoteSelectionAction) {
    val state = selectionState.value
    val groupId = editorState.value.draft?.groupId ?: notesRepository.selectedGroupId.value
    val notes = (uiState.value as? MainScreenUiState.Content)
      ?.takeIf { it.day == dates.value.day && it.group.id == groupId }
      ?.notes.orEmpty()
    if (action == NoteSelectionAction.Start) {
      if (state == null && reorderState.value == NoteReorderState.Inactive && notes.isNotEmpty()) {
        requestEditorExit { mutableSelectionState.value = NoteSelectionState() }
      }
      return
    }
    if (state == null || state.isDeleting) return
    if (state.status == NoteSelectionStatus.ConfirmingDelete) {
      when (action) {
        NoteSelectionAction.ConfirmDelete -> deleteSelectedNotes(state.ids intersect notes.noteIds())
        NoteSelectionAction.DismissDelete -> mutableSelectionState.value =
          state.copy(status = NoteSelectionStatus.Selecting)
        else -> Unit
      }
      return
    }
    when (action) {
      NoteSelectionAction.Cancel -> mutableSelectionState.value = null
      is NoteSelectionAction.Toggle -> {
        val id = action.id
        if (id in state.ids) {
          mutableSelectionState.value = NoteSelectionState(state.ids - id)
        } else if (notes.any { it.note.id == id || it.children.any { child -> child.id == id } }) {
          mutableSelectionState.value = NoteSelectionState(state.ids + id)
        }
      }
      NoteSelectionAction.SelectAll -> mutableSelectionState.value = NoteSelectionState(notes.noteIds())
      NoteSelectionAction.RequestDelete -> {
        val ids = state.ids intersect notes.noteIds()
        if (ids.isNotEmpty()) {
          mutableSelectionState.value = NoteSelectionState(ids, NoteSelectionStatus.ConfirmingDelete)
        }
      }
      else -> Unit
    }
  }

  private fun deleteSelectedNotes(ids: Set<Long>) {
    if (ids.isEmpty()) {
      mutableSelectionState.value = NoteSelectionState()
      return
    }
    val deleting = NoteSelectionState(ids, NoteSelectionStatus.Deleting)
    mutableSelectionState.value = deleting
    viewModelScope.launch {
      val result = try {
        notesRepository.deleteNotes(ids)
        null
      } catch (exception: CancellationException) {
        throw exception
      } catch (_: Exception) {
        deleting.copy(status = NoteSelectionStatus.DeleteFailed)
      }
      mutableSelectionState.compareAndSet(deleting, result)
    }
  }

  private fun changeNotesContext(action: () -> Unit) {
    if (selectionState.value?.isDeleting == true) return
    requestEditorExit {
      mutableSelectionState.value = null
      action()
    }
  }

  fun selectDay(day: LocalDate) {
    val selection = dates.value
    if (!day.isEqual(selection.day) && day <= selection.today) {
      changeNotesContext { dates.update { it.select(day) } }
    }
  }

  fun shiftDay(days: Long) = selectDay(dates.value.day.plusDays(days))

  fun showToday() {
    val selection = dates.value
    if (!selection.day.isEqual(selection.today)) {
      changeNotesContext { dates.update { it.copy(archiveDay = null) } }
    }
  }

  fun refreshToday() {
    val today = currentDate()
    val draft = editorState.value.draft
    val previousDay = dates.value.day
    dates.update { DaySelection(today, draft?.day ?: it.archiveDay?.takeIf { day -> day < today }) }
    if (dates.value.day != previousDay) mutableSelectionState.value = null
  }

  internal fun onEditorAction(action: NoteEditorAction) {
    val state = editorState.value
    if (state.isWriting || reorderState.value != NoteReorderState.Inactive || selectionState.value != null) return
    when (action) {
      NoteEditorAction.Add -> openEditor()
      is NoteEditorAction.AddChild -> openEditor(parentId = action.parentId)
      is NoteEditorAction.Edit -> openEditor(note = action.note)
      is NoteEditorAction.ChangeText -> state.draft?.let { draft ->
        if (state.dialog == null) {
          putDraft(draft.copy(text = action.text))
        }
      }
      NoteEditorAction.Save -> saveDraft()
      is NoteEditorAction.SavedNoteShown -> {
        if (state.savedRootNoteId == action.noteId) {
          mutableEditorState.value = state.copy(savedRootNoteId = null)
        }
      }
      NoteEditorAction.Cancel -> finishEditing()
      NoteEditorAction.Back -> requestEditorExit()
      NoteEditorAction.Discard -> finishEditing(pendingAction)
      NoteEditorAction.DismissDialog -> {
        pendingAction = null
        mutableEditorState.update { it.copy(dialog = null) }
      }
      NoteEditorAction.RequestDelete -> {
        if (state.draft?.noteId != null) {
          mutableEditorState.update { it.copy(dialog = NoteEditorDialog.Delete) }
        }
      }
      NoteEditorAction.ConfirmDelete -> {
        if (state.dialog == NoteEditorDialog.Delete) {
          state.draft?.noteId?.let { noteId ->
            writeDraft(NoteEditorError.Delete) {
              notesRepository.deleteNote(noteId)
              null
            }
          }
        }
      }
    }
  }

  private fun openEditor(parentId: Long? = null, note: Note? = null) {
    val content = uiState.value as? MainScreenUiState.Content ?: return
    val draft = NoteDraft(
      groupId = content.group.id,
      day = content.day,
      parentId = note?.parentId ?: parentId,
      noteId = note?.id,
      created = if (note == null) currentTimestamp() else null,
      originalText = note?.text.orEmpty(),
    )
    requestEditorExit {
      closeSearch()
      dates.update { it.copy(archiveDay = draft.day) }
      putDraft(draft)
    }
  }

  private fun requestEditorExit(action: (() -> Unit)? = null) {
    val state = editorState.value
    if (state.isWriting || state.dialog != null) return
    if (state.draft?.isDirty == true) {
      pendingAction = action
      mutableEditorState.update { it.copy(dialog = NoteEditorDialog.UnsavedChanges) }
    } else {
      finishEditing(action)
    }
  }

  private fun saveDraft() {
    val draft = editorState.value.draft ?: return
    if (!draft.canSave) return
    if (!draft.isDirty && draft.noteId != null) {
      finishEditing(pendingAction)
      return
    }
    writeDraft(NoteEditorError.Save) {
      when {
        draft.noteId != null -> {
          notesRepository.updateNote(draft.noteId, draft.text, currentTimestamp())
          null
        }
        draft.parentId != null -> {
          notesRepository.addChildNote(draft.parentId, draft.text, checkNotNull(draft.created))
          null
        }
        else -> notesRepository.addNote(draft.groupId, draft.day, draft.text, checkNotNull(draft.created))
      }
    }
  }

  private fun writeDraft(error: NoteEditorError, write: suspend () -> Long?) {
    mutableEditorState.update { it.copy(isWriting = true, dialog = null, error = null) }
    viewModelScope.launch {
      val savedRootNoteId = try {
        write()
      } catch (exception: CancellationException) {
        throw exception
      } catch (_: Exception) {
        pendingAction = null
        mutableEditorState.update { it.copy(isWriting = false, error = error) }
        return@launch
      }
      finishEditing(pendingAction, savedRootNoteId)
    }
  }

  private fun finishEditing(action: (() -> Unit)? = null, savedRootNoteId: Long? = null) {
    pendingAction = null
    val draft = editorState.value.draft
    if (draft != null) {
      savedStateHandle.remove<NoteDraft>(DRAFT_KEY)
    }
    mutableEditorState.value = NoteEditorState(savedRootNoteId = savedRootNoteId.takeIf { action == null })
    if (draft != null) {
      val today = currentDate()
      dates.value = DaySelection(today, draft.day.takeIf { it < today })
    }
    action?.invoke()
  }

  private fun putDraft(draft: NoteDraft) {
    savedStateHandle[DRAFT_KEY] = draft
    mutableEditorState.value = NoteEditorState(draft = draft)
  }
}

private const val DRAFT_KEY = "noteDraft"

internal enum class NoteReorderState { Inactive, Ready, Moving, Failed }

internal sealed interface DayExportState {
  data object Loading : DayExportState
  data object Failed : DayExportState
  data class Ready(val day: LocalDate, val group: Group, val notes: List<NoteWithChildren>) : DayExportState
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
    val searchQuery: String? = null,
    val searchFailed: Boolean = false,
  ) : MainScreenUiState
}
