package io.github.istudyatuni.notes.ui.main

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.istudyatuni.notes.data.ArticlePreview
import io.github.istudyatuni.notes.data.Group
import io.github.istudyatuni.notes.data.MarkdownExportOptions
import io.github.istudyatuni.notes.data.Note
import io.github.istudyatuni.notes.data.NewTag
import io.github.istudyatuni.notes.R
import io.github.istudyatuni.notes.data.NoteHighlights
import io.github.istudyatuni.notes.data.NoteSearch
import io.github.istudyatuni.notes.data.SearchOption
import io.github.istudyatuni.notes.data.TagFilter
import io.github.istudyatuni.notes.data.TagUsage
import io.github.istudyatuni.notes.data.NoteTimestamp
import io.github.istudyatuni.notes.data.NoteWithChildren
import io.github.istudyatuni.notes.data.NotesRepository
import io.github.istudyatuni.notes.data.RootNoteSource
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
  private val mutableUnlinkedArticles = MutableStateFlow<List<ArticlePreview>>(emptyList())
  internal val unlinkedArticles = mutableUnlinkedArticles.asStateFlow()

  internal fun dismissUnlinkedArticle() {
    mutableUnlinkedArticles.update { it.drop(1) }
  }

  private val mutableTagPicker = MutableStateFlow<TagPickerState?>(null)
  internal val tagPicker = mutableTagPicker.asStateFlow()

  private val mutableEditorState = MutableStateFlow(NoteEditorState(draft = savedStateHandle[DRAFT_KEY]))
  internal val editorState: StateFlow<NoteEditorState> = mutableEditorState.asStateFlow()
  private val mutableUndoSnackbar = MutableStateFlow<UndoSnackbar?>(null)
  internal val undoSnackbar = mutableUndoSnackbar.asStateFlow()
  private val mutableReorderState = MutableStateFlow<NoteReorderState?>(null)
  internal val reorderState: StateFlow<NoteReorderState?> = mutableReorderState.asStateFlow()
  private val reorderBlocksOtherModes: Boolean
    get() = reorderState.value?.let { it.parentId == null || it.status == NoteReorderStatus.Moving } == true
  private val mutableSelectionState = MutableStateFlow<NoteSelectionState?>(null)
  internal val selectionState: StateFlow<NoteSelectionState?> = mutableSelectionState.asStateFlow()
  private val mutableTransferState = MutableStateFlow<NoteTransferState?>(null)
  internal val transferState = mutableTransferState.asStateFlow()
  private val mutableParentMove = MutableStateFlow<ParentMoveState?>(null)
  internal val parentMove = mutableParentMove.asStateFlow()
  private val mutableExportState = MutableStateFlow<DayExportState?>(null)
  internal val exportState: StateFlow<DayExportState?> = mutableExportState.asStateFlow()
  internal val markdownExportOptions = notesRepository.markdownExportOptions
  internal val searchOnTagTap = notesRepository.searchOnTagTap
  private val mutableSearchQuery = MutableStateFlow<NoteSearch?>(null)
  internal val searchQuery = mutableSearchQuery.asStateFlow()
  private val mutableSearchTags = MutableStateFlow(SearchTags())
  internal val searchTags = mutableSearchTags.asStateFlow()
  private var searchTagsJob: Job? = null
  private var exportJob: Job? = null
  private val dates = MutableStateFlow(currentDate().let { today ->
    val allDays = savedStateHandle.get<Boolean>(ALL_DAYS_KEY) == true
    DaySelection(today, if (allDays) null else editorState.value.draft?.day ?: today)
  })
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
      .flatMapLatest { content ->
        // Clear the list only when entering a new notes context. Within it, replace
        // the notes, matched IDs and their query together once the read completes.
        searchQuery.flatMapLatest { query ->
          val result = content.copy(searchQuery = query)
          if (query?.active != true) {
            notesRepository.observeNotes(content.group.id, content.day).map { result.copy(notes = it) }
          } else {
            notesRepository.searchNotes(content.group.id, content.day, query)
              .map { result.copy(notes = it.notes, matchedIds = it.matchedIds, highlights = it.highlights) }
              .catch { emit(result.copy(searchFailed = true)) }
          }
        }.onStart { emit(content.copy(searchQuery = searchQuery.value)) }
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
    if (reorderBlocksOtherModes) return
    requestEditorExit {
      finishSubnoteReordering()
      settingsRequests.trySend(Unit)
    }
  }

  internal fun createFromShortcut(groupId: Long) {
    viewModelScope.launch {
      val content = uiState.first { it !is MainScreenUiState.Loading } as? MainScreenUiState.Content ?: return@launch
      if (content.groups.none { it.id == groupId }) return@launch
      if (selectionState.value?.isDeleting == true || reorderState.value?.status == NoteReorderStatus.Moving ||
        transferState.value?.isMoving == true || parentMove.value?.isMoving == true
      ) return@launch
      requestEditorExit {
        dismissTransfer()
        mutableParentMove.value = null
        mutableSelectionState.value = null
        mutableReorderState.value = null
        closeSearch()
        closeExport()
        val today = currentDate()
        notesRepository.selectGroup(groupId)
        savedStateHandle.remove<Boolean>(ALL_DAYS_KEY)
        dates.value = DaySelection(today)
        putDraft(NoteDraft(groupId = groupId, day = today, created = currentTimestamp()))
      }
    }
  }

  internal fun openSearch() = openSearch(NoteSearch())

  internal fun onTagTap(id: Long) {
    val query = searchQuery.value
    if (query != null) {
      updateSearchFilter(query.filter.toggle(id))
    } else if (searchOnTagTap.value) {
      openSearch(NoteSearch(filter = TagFilter.Selected(setOf(id))))
    }
  }

  private fun openSearch(initial: NoteSearch) {
    if (uiState.value !is MainScreenUiState.Content || searchQuery.value != null ||
      selectionState.value != null || reorderBlocksOtherModes
    ) return
    requestEditorExit {
      finishSubnoteReordering()
      mutableSearchQuery.value = initial
      searchTagsJob = viewModelScope.launch {
        notesRepository.observeTags()
          .catch { mutableSearchTags.value = SearchTags(failed = true) }
          .collect { tags ->
            val ids = tags.mapTo(mutableSetOf()) { it.tag.id }
            mutableSearchQuery.update { it?.copy(filter = it.filter.retain(ids)) }
            mutableSearchTags.value = SearchTags(tags)
          }
      }
    }
  }

  internal fun updateSearchQuery(query: String) {
    mutableSearchQuery.update { it?.copy(text = query) }
  }

  internal fun toggleSearchOption(option: SearchOption) {
    mutableSearchQuery.update { it?.toggle(option) }
  }

  internal fun updateSearchFilter(filter: TagFilter) {
    val tags = searchTags.value.tags
    val valid = if (tags == null) filter else filter.retain(tags.mapTo(mutableSetOf()) { it.tag.id })
    mutableSearchQuery.update { it?.copy(filter = valid) }
  }

  internal fun closeSearch() {
    searchTagsJob?.cancel()
    searchTagsJob = null
    mutableSearchTags.value = SearchTags()
    mutableSearchQuery.value = null
  }

  internal fun openExport() {
    val content = uiState.value as? MainScreenUiState.Content ?: return
    val day = content.day ?: return
    if (exportState.value != null || reorderBlocksOtherModes) return
    requestEditorExit {
      finishSubnoteReordering()
      mutableExportState.value = DayExportState.Loading
      exportJob = viewModelScope.launch {
        mutableExportState.value = try {
          // Read after the editor has saved, including any change still pending in the screen's flow.
          val notes = notesRepository.observeNotes(content.group.id, day).first()
          DayExportState.Ready(day, content.group, notes)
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

  internal fun requestTransfer(id: Long, kind: NoteTransferKind) {
    val content = uiState.value as? MainScreenUiState.Content ?: return
    if (transferState.value != null || parentMove.value != null || selectionState.value != null || reorderBlocksOtherModes ||
      (kind == NoteTransferKind.Group && content.groups.size < 2)
    ) return
    val sourceDay = currentNotes().firstOrNull { it.note.id == id }?.note?.day ?: return
    requestEditorExit {
      finishSubnoteReordering()
      mutableTransferState.value = NoteTransferState(listOf(RootNoteSource(id, sourceDay)), content.group.id, kind)
    }
  }

  internal fun dismissTransfer() {
    mutableTransferState.update { it?.takeIf { state -> state.isMoving } }
  }

  internal fun confirmTransfer(targetGroupId: Long, targetDay: LocalDate? = null) {
    val state = transferState.value ?: return
    if (state.isMoving || state.sources.isEmpty()) return
    when (state.kind) {
      NoteTransferKind.Date -> if (
        targetDay == null || targetGroupId != state.sourceGroupId || state.sources.none { it.day != targetDay }
      ) return
      NoteTransferKind.Group -> if (targetDay != null || targetGroupId == state.sourceGroupId) return
    }
    val moving = state.copy(isMoving = true, failed = false)
    mutableTransferState.value = moving
    viewModelScope.launch {
      val result = try {
        notesRepository.transferRootNotes(state.sources, state.sourceGroupId, targetGroupId, targetDay)
        mutableSelectionState.value = null
        null
      } catch (exception: CancellationException) {
        throw exception
      } catch (_: Exception) {
        state.copy(failed = true)
      }
      mutableTransferState.compareAndSet(moving, result)
    }
  }

  internal fun onParentMove(action: ParentMoveAction) {
    val state = parentMove.value
    if (state?.isMoving == true) return
    when (action) {
      is ParentMoveAction.Start -> {
        if (state != null || transferState.value != null || selectionState.value != null || reorderBlocksOtherModes) return
        val entry = currentNotes().firstOrNull { tree ->
          tree.note.id == action.id || tree.children.any { it.id == action.id }
        } ?: return
        val previousParentId = entry.note.id.takeUnless { it == action.id }
        if (previousParentId == null && entry.children.isNotEmpty()) return
        requestEditorExit {
          finishSubnoteReordering()
          closeSearch()
          mutableParentMove.value = ParentMoveState(action.id, previousParentId)
        }
      }
      ParentMoveAction.Cancel -> mutableParentMove.value = null
      ParentMoveAction.Dismiss -> mutableParentMove.value = state?.copy(targetId = null, failed = false)
      is ParentMoveAction.Select -> {
        if (state?.canSelect(action.id) == true && currentNotes().any { it.note.id == action.id }) {
          mutableParentMove.value = state.copy(targetId = action.id, failed = false)
        }
      }
      ParentMoveAction.Confirm -> {
        val targetId = state?.targetId ?: return
        mutableParentMove.value = state.copy(isMoving = true, failed = false)
        viewModelScope.launch {
          try {
            notesRepository.moveUnderNote(state.id, state.previousParentId, targetId)
            mutableParentMove.value = null
            mutableEditorState.update { it.copy(savedRootNoteId = targetId) }
          } catch (exception: CancellationException) {
            throw exception
          } catch (_: Exception) {
            mutableParentMove.value = state.copy(failed = true)
          }
        }
      }
    }
  }

  internal fun startReordering(parentId: Long? = null) {
    if (selectionState.value != null || reorderBlocksOtherModes || searchQuery.value != null) return
    if (parentId == null && dates.value.day == null) return
    if (parentId != null &&
      currentNotes().none { it.note.id == parentId && it.children.size > 1 }
    ) return
    requestEditorExit { mutableReorderState.value = NoteReorderState(parentId) }
  }

  internal fun finishReordering() {
    if (reorderState.value?.status != NoteReorderStatus.Moving) mutableReorderState.value = null
  }

  private fun finishSubnoteReordering() {
    mutableReorderState.update { it?.takeIf { state -> state.parentId == null } }
  }

  internal fun moveNote(id: Long, offset: Int) {
    val state = reorderState.value ?: return
    if (state.status == NoteReorderStatus.Moving || offset == 0) return
    val parentId = state.parentId
    val entries = currentNotes()
    val ids = if (parentId == null) {
      entries.map { it.note.id }
    } else {
      entries.firstOrNull { it.note.id == parentId }?.children.orEmpty().map(Note::id)
    }
    val index = ids.indexOf(id)
    if (index == -1 || index.toLong() + offset !in 0L..ids.lastIndex.toLong()) return

    val moving = state.copy(status = NoteReorderStatus.Moving)
    mutableReorderState.value = moving
    viewModelScope.launch {
      val status = try {
        if (parentId == null) {
          notesRepository.moveRootNote(id, offset)
        } else {
          notesRepository.moveChildNote(parentId, id, offset)
        }
        NoteReorderStatus.Ready
      } catch (exception: CancellationException) {
        throw exception
      } catch (_: Exception) {
        NoteReorderStatus.Failed
      }
      mutableReorderState.compareAndSet(moving, state.copy(status = status))
    }
  }

  private fun currentNotes(): List<NoteWithChildren> {
    val groupId = editorState.value.draft?.groupId ?: notesRepository.selectedGroupId.value
    return (uiState.value as? MainScreenUiState.Content)
      ?.takeIf { it.day == dates.value.day && it.group.id == groupId }
      ?.notes.orEmpty()
  }

  internal fun onSelectionAction(action: NoteSelectionAction) {
    if (transferState.value != null || parentMove.value != null) return
    val state = selectionState.value
    val notes = currentNotes()
    if (action == NoteSelectionAction.Start) {
      if (state == null && !reorderBlocksOtherModes && notes.isNotEmpty()) {
        requestEditorExit {
          finishSubnoteReordering()
          mutableSelectionState.value = NoteSelectionState()
        }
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
      NoteSelectionAction.Export -> {
        val content = uiState.value as? MainScreenUiState.Content ?: return
        val ids = state.ids intersect notes.noteIds()
        if (ids.isNotEmpty() && exportState.value == null) {
          mutableExportState.value = DayExportState.Ready(content.day, content.group, notes, ids)
        }
      }
      is NoteSelectionAction.Transfer -> {
        val content = uiState.value as? MainScreenUiState.Content ?: return
        if (action.kind == NoteTransferKind.Group && content.groups.size < 2) return
        val sources = notes.mapNotNull { (note, _) ->
          note.day?.takeIf { note.id in state.ids }?.let { RootNoteSource(note.id, it) }
        }
        val hasUnselectedParents = notes.any { (note, children) ->
          note.id !in state.ids && children.any { it.id in state.ids }
        }
        if (sources.isNotEmpty() || hasUnselectedParents) {
          mutableTransferState.value = NoteTransferState(sources, content.group.id, action.kind, hasUnselectedParents)
        }
      }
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
    if (selectionState.value?.isDeleting == true || transferState.value?.isMoving == true || parentMove.value?.targetId != null ||
      reorderState.value?.let { it.parentId != null && it.status == NoteReorderStatus.Moving } == true
    ) return
    requestEditorExit {
      dismissTransfer()
      mutableSelectionState.value = null
      finishSubnoteReordering()
      action()
    }
  }

  fun selectDay(day: LocalDate) = navigateToDay(day, fromLink = false)

  internal fun openDateLink(day: LocalDate) = navigateToDay(day, fromLink = true)

  private fun navigateToDay(day: LocalDate, fromLink: Boolean) {
    if (day == dates.value.day && !(fromLink && searchQuery.value != null)) return
    changeNotesContext {
      if (fromLink) closeSearch()
      savedStateHandle.remove<Boolean>(ALL_DAYS_KEY)
      dates.update { it.copy(day = day) }
    }
  }

  fun shiftDay(days: Long) {
    dates.value.day?.let { selectDay(it.plusDays(days)) }
  }

  fun showToday() = selectDay(dates.value.today)

  internal fun showAllDays() {
    if (dates.value.day == null || reorderBlocksOtherModes) return
    changeNotesContext {
      savedStateHandle[ALL_DAYS_KEY] = true
      dates.update { it.copy(day = null) }
    }
  }

  fun refreshToday() {
    val today = currentDate()
    val draft = editorState.value.draft
    val previousDay = dates.value.day
    dates.update { selection ->
      val day = when {
        selection.day == null -> null
        draft != null -> draft.day
        selection.day == selection.today -> today
        else -> selection.day
      }
      DaySelection(today, day)
    }
    if (dates.value.day != previousDay) {
      mutableSelectionState.value = null
      finishSubnoteReordering()
    }
  }

  private fun openTagPicker(note: Note) {
    val initial = TagPickerState(note.id, note.tags.mapTo(mutableSetOf()) { it.id })
    mutableTagPicker.value = initial
    viewModelScope.launch {
      val loaded = try {
        initial.copy(tags = notesRepository.observeTags().first().map { it.tag })
      } catch (e: CancellationException) {
        throw e
      } catch (_: Exception) {
        initial.copy(failed = true)
      }
      mutableTagPicker.compareAndSet(initial, loaded)
    }
  }

  internal fun dismissTagPicker() {
    if (tagPicker.value?.saving != true) mutableTagPicker.value = null
  }

  internal fun saveTags(existing: Set<Long>, newTags: List<NewTag>) {
    val state = tagPicker.value ?: return
    if (state.saving || state.tags == null) return
    mutableTagPicker.value = state.copy(saving = true, failed = false)
    viewModelScope.launch {
      try {
        notesRepository.setNoteTags(state.noteId, existing, newTags)
        mutableTagPicker.value = null
      } catch (e: CancellationException) {
        throw e
      } catch (_: Exception) {
        mutableTagPicker.value = state.copy(failed = true)
      }
    }
  }

  internal fun onEditorAction(action: NoteEditorAction) {
    val state = editorState.value
    if (state.isWriting || reorderBlocksOtherModes || selectionState.value != null || parentMove.value != null) return
    when (action) {
      NoteEditorAction.Add -> openEditor()
      is NoteEditorAction.AddChild -> openEditor(parentId = action.parentId)
      is NoteEditorAction.PromoteChild -> requestEditorExit {
        finishSubnoteReordering()
        writeNote(NoteEditorError.Promote) {
          val promotion = notesRepository.promoteChildNote(action.id)
          if (promotion != null) {
            mutableUndoSnackbar.value = UndoSnackbar(
              R.string.subnote_promoted, R.string.restore_subnote, NoteEditorError.UndoPromotion,
              dismiss = promotion::close,
            ) {
              notesRepository.undoPromotion(promotion)
              promotion.parentId
            }
          }
          promotion?.noteId
        }
      }
      is NoteEditorAction.EditTags -> requestEditorExit {
        finishSubnoteReordering()
        openTagPicker(action.note)
      }
      is NoteEditorAction.Edit -> openEditor(note = action.note)
      is NoteEditorAction.DeleteAudio -> requestEditorExit {
        finishSubnoteReordering()
        writeNote(NoteEditorError.Delete) {
          val deletion = notesRepository.deleteAudio(action.audio, action.placeholder, currentTimestamp())
          if (deletion != null) {
            mutableUndoSnackbar.value = UndoSnackbar(
              R.string.audio_deleted, R.string.undo_audio_deletion, NoteEditorError.UndoAudio, deletion::close,
            ) {
              deletion.undo()
              null
            }
          }
          null
        }
      }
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
            writeNote(NoteEditorError.Delete) {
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
    val rootParentId = note?.parentId ?: parentId
    val draftDay = content.day ?: note?.day ?: if (rootParentId == null) content.today else {
      content.notes?.firstOrNull { it.note.id == rootParentId }?.note?.day ?: return
    }
    val draft = NoteDraft(
      groupId = content.group.id,
      day = draftDay,
      parentId = rootParentId,
      noteId = note?.id,
      created = if (note == null) currentTimestamp() else null,
      originalText = note?.text.orEmpty(),
      hasAudio = note != null && content.notes.orEmpty().any { note.id in it.audio },
    )
    requestEditorExit {
      finishSubnoteReordering()
      closeSearch()
      putDraft(draft)
    }
  }

  internal fun finishUndoSnackbar(snackbar: UndoSnackbar, undo: Boolean) {
    if (!mutableUndoSnackbar.compareAndSet(snackbar, null)) return
    if (undo) {
      writeNote(snackbar.error) {
        try {
          snackbar.undo()
        } finally {
          snackbar.dismiss()
        }
      }
    } else {
      snackbar.dismiss()
    }
  }

  override fun onCleared() {
    mutableUndoSnackbar.value?.dismiss()
  }

  private fun requestEditorExit(action: (() -> Unit)? = null) {
    val state = editorState.value
    if (state.isWriting || state.dialog != null) return
    mutableUndoSnackbar.value?.let { finishUndoSnackbar(it, undo = false) }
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
    if (draft.noteId != null && draft.text.trim() == draft.originalText) {
      finishEditing(pendingAction)
      return
    }
    writeNote(NoteEditorError.Save) {
      when {
        draft.noteId != null -> {
          val articles = notesRepository.updateNote(draft.noteId, draft.text, currentTimestamp())
          if (articles.isNotEmpty()) {
            val before = NoteLinks(draft.originalText, articles).articleUrls
            val after = NoteLinks(draft.text.trim(), articles).articleUrls
            mutableUnlinkedArticles.value = articles.filter { it.url in before && it.url !in after }
          }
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

  private fun writeNote(error: NoteEditorError, write: suspend () -> Long?) {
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
      dates.update { DaySelection(today, if (it.day == null) null else draft.day) }
    }
    action?.invoke()
  }

  private fun putDraft(draft: NoteDraft) {
    savedStateHandle[DRAFT_KEY] = draft
    mutableEditorState.value = NoteEditorState(draft = draft)
  }
}

private const val ALL_DAYS_KEY = "showAllDays"
private const val DRAFT_KEY = "noteDraft"

internal class UndoSnackbar(
  val message: Int,
  val actionLabel: Int,
  val error: NoteEditorError,
  val dismiss: () -> Unit = {},
  val undo: suspend () -> Long?,
)

internal enum class NoteTransferKind { Group, Date }

internal data class NoteTransferState(
  val sources: List<RootNoteSource>,
  val sourceGroupId: Long,
  val kind: NoteTransferKind,
  val hasUnselectedParents: Boolean = false,
  val isMoving: Boolean = false,
  val failed: Boolean = false,
)

internal data class NoteReorderState(
  val parentId: Long? = null,
  val status: NoteReorderStatus = NoteReorderStatus.Ready,
)

internal enum class NoteReorderStatus { Ready, Moving, Failed }

internal sealed interface DayExportState {
  data object Loading : DayExportState
  data object Failed : DayExportState
  data class Ready(
    val day: LocalDate?,
    val group: Group,
    val notes: List<NoteWithChildren>,
    val selectedIds: Set<Long>? = null,
  ) : DayExportState
}

internal data class SearchTags(val tags: List<TagUsage>? = null, val failed: Boolean = false)

private data class DaySelection(val today: LocalDate, val day: LocalDate? = today)

sealed interface MainScreenUiState {
  data object Loading : MainScreenUiState

  data class Error(val throwable: Throwable) : MainScreenUiState

  data class Content(
    val groups: List<Group>,
    val group: Group,
    val day: LocalDate?,
    val today: LocalDate,
    val notes: List<NoteWithChildren>? = null,
    val searchQuery: NoteSearch? = null,
    val matchedIds: Set<Long> = emptySet(),
    val highlights: Map<Long, NoteHighlights> = emptyMap(),
    val searchFailed: Boolean = false,
  ) : MainScreenUiState
}
