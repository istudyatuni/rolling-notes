package io.github.istudyatuni.notes.ui.main

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import io.github.istudyatuni.notes.data.ArticlePreview
import io.github.istudyatuni.notes.data.AudioDeletion
import io.github.istudyatuni.notes.data.Group
import io.github.istudyatuni.notes.data.GroupDeletionResult
import io.github.istudyatuni.notes.data.GroupWithNoteStatus
import io.github.istudyatuni.notes.data.MarkdownExportOptions
import io.github.istudyatuni.notes.data.NewTag
import io.github.istudyatuni.notes.data.Note
import io.github.istudyatuni.notes.data.NotePromotion
import io.github.istudyatuni.notes.data.NoteSearch
import io.github.istudyatuni.notes.data.NoteSearchResult
import io.github.istudyatuni.notes.data.SearchOption
import io.github.istudyatuni.notes.data.TagFilter
import io.github.istudyatuni.notes.data.NoteTimestamp
import io.github.istudyatuni.notes.data.NoteWithChildren
import io.github.istudyatuni.notes.data.NotesRepository
import io.github.istudyatuni.notes.data.RootNoteSource
import io.github.istudyatuni.notes.data.Tag
import io.github.istudyatuni.notes.data.TagUsage
import io.github.istudyatuni.notes.data.VoiceAttachment
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MainScreenViewModelTest {
  private val mainDispatcher = StandardTestDispatcher()
  private val today = LocalDate.of(2026, 11, 26)
  private val personal = Group(id = 7, name = null, iconKey = "person", sortOrder = 1)
  private val work = Group(id = 8, name = "Work", iconKey = "star", sortOrder = 2)
  private val groups = listOf(personal, work)
  private val repository = FakeNotesRepository(groups)
  private val created = NoteTimestamp(OffsetDateTime.parse("2026-11-26T23:59:00+03:00"), ZoneId.of("Europe/Moscow"))
  private val updated = created.copy(dateTime = created.dateTime.plusMinutes(2))

  @Before
  fun setUp() {
    Dispatchers.setMain(mainDispatcher)
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  @Test
  fun tagSearchFollowsGroupDayAndCatalogChangesWithoutLosingTextOrMode() = runTest(mainDispatcher) {
    val viewModel = MainScreenViewModel(repository, SavedStateHandle()) { today }
    val one = TagUsage(Tag(1, "One", 0x001234), 1)
    val two = TagUsage(Tag(2, "Two", 0xffffff), 1)
    repository.catalog.value = listOf(one, two)
    try {
      backgroundScope.launch { viewModel.uiState.collect() }
      runCurrent()
      viewModel.selectDay(today.minusDays(1))
      runCurrent()
      viewModel.onTagTap(1)
      runCurrent()
      assertEquals(personal.id to today.minusDays(1), repository.requestedDay)
      assertEquals(NoteSearch(filter = TagFilter.Selected(setOf(1))), repository.requestedSearch)
      viewModel.updateSearchQuery("монитор")
      viewModel.onTagTap(2)
      runCurrent()
      val all = TagFilter.Selected(setOf(1L, 2L))
      assertEquals(NoteSearch("монитор", all), repository.requestedSearch)
      val any = all.copy(matchAny = true)
      viewModel.updateSearchFilter(any)
      viewModel.showAllDays()
      viewModel.selectGroup(work.id)
      runCurrent()
      assertEquals(work.id to null, repository.requestedDay)
      assertEquals(NoteSearch("монитор", any), repository.requestedSearch)
      val renamed = one.copy(tag = Tag(1, "Renamed", 0xff0000))
      repository.catalog.value = listOf(renamed)
      runCurrent()
      assertEquals(listOf(renamed), viewModel.searchTags.value.tags)
      assertEquals(NoteSearch("монитор", any.copy(ids = setOf(1))), repository.requestedSearch)
      repository.catalog.value = emptyList()
      runCurrent()
      assertEquals(NoteSearch("монитор"), repository.requestedSearch)
      viewModel.closeSearch()
      runCurrent()
      assertNull(viewModel.searchQuery.value)
      assertLoaded(viewModel, work, null, today)
    } finally {
      viewModel.viewModelScope.coroutineContext.job.cancelAndJoin()
    }
  }

  @Test
  fun changingFiltersKeepsLastResultUntilReadyButChangingDayClearsIt() = runTest(mainDispatcher) {
    val viewModel = MainScreenViewModel(repository, SavedStateHandle()) { today }
    val tags = listOf(Tag(1, "First", 0), Tag(2, "Second", 0xffffff))
    val note = Note(
      id = 42, text = "Both", groupId = personal.id, day = today, sortOrder = 1, tags = tags,
      createdAt = created.dateTime, createdZoneId = created.zoneId,
    )
    val entries = listOf(NoteWithChildren(note, emptyList()))
    repository.catalog.value = tags.map { TagUsage(it, 1) }
    repository.notesForDay = { _, day -> if (day == today) entries else emptyList() }
    fun content() = viewModel.uiState.value as MainScreenUiState.Content
    try {
      backgroundScope.launch { viewModel.uiState.collect() }
      runCurrent()
      viewModel.onTagTap(1)
      runCurrent()
      assertEquals(entries, content().notes)
      assertEquals(setOf(note.id), content().matchedIds)

      for (id in listOf(2L, 1L, 2L)) {
        val previous = content()
        val pending = CompletableDeferred<Unit>()
        repository.beforeRead = { pending.await() }
        viewModel.onTagTap(id)
        runCurrent()
        assertEquals(previous, content())
        pending.complete(Unit)
        runCurrent()
        assertEquals(viewModel.searchQuery.value, content().searchQuery)
        assertEquals(entries, content().notes)
      }
      assertEquals(NoteSearch(), content().searchQuery)
      assertEquals(emptySet<Long>(), content().matchedIds)

      val pending = CompletableDeferred<Unit>()
      repository.beforeRead = { pending.await() }
      viewModel.shiftDay(-1)
      runCurrent()
      assertEquals(today.minusDays(1), content().day)
      assertNull(content().notes)
      pending.complete(Unit)
      runCurrent()
      assertEquals(emptyList<NoteWithChildren>(), content().notes)
    } finally {
      viewModel.viewModelScope.coroutineContext.job.cancelAndJoin()
    }
  }

  @Test
  fun extraFiltersCombineAndFollowGroupAndDayWithoutATextQuery() = runTest(mainDispatcher) {
    val viewModel = MainScreenViewModel(repository, SavedStateHandle()) { today }
    try {
      backgroundScope.launch { viewModel.uiState.collect() }
      runCurrent()
      viewModel.openSearch()
      viewModel.toggleSearchOption(SearchOption.Articles)
      runCurrent()
      assertEquals(NoteSearch(hasArticles = true), repository.requestedSearch)
      viewModel.toggleSearchOption(SearchOption.Articles)
      runCurrent()
      assertEquals(NoteSearch(hasArticles = false), repository.requestedSearch)
      viewModel.toggleSearchOption(SearchOption.WithAudio)
      viewModel.toggleSearchOption(SearchOption.Untagged)
      viewModel.showAllDays()
      viewModel.selectGroup(work.id)
      runCurrent()
      assertEquals(work.id to null, repository.requestedDay)
      assertEquals(NoteSearch(filter = TagFilter.Untagged, hasArticles = false, withAudio = true), repository.requestedSearch)
      viewModel.toggleSearchOption(SearchOption.Articles)
      viewModel.toggleSearchOption(SearchOption.Untagged)
      runCurrent()
      assertEquals(NoteSearch(withAudio = true), repository.requestedSearch)
      viewModel.toggleSearchOption(SearchOption.WithAudio)
      runCurrent()
      assertEquals(NoteSearch(), (viewModel.uiState.value as MainScreenUiState.Content).searchQuery)
    } finally {
      viewModel.viewModelScope.coroutineContext.job.cancelAndJoin()
    }
  }

  @Test
  fun disablingTagSearchShortcutStillAllowsTogglingTagsInOpenSearch() = runTest(mainDispatcher) {
    val viewModel = MainScreenViewModel(repository, SavedStateHandle()) { today }
    repository.catalog.value = listOf(TagUsage(Tag(1, "One", 0x112233), 1))
    try {
      backgroundScope.launch { viewModel.uiState.collect() }
      runCurrent()
      repository.setSearchOnTagTap(false)
      viewModel.onTagTap(1)
      assertNull(viewModel.searchQuery.value)
      viewModel.openSearch()
      viewModel.toggleSearchOption(SearchOption.Untagged)
      runCurrent()
      assertEquals(NoteSearch(filter = TagFilter.Untagged), repository.requestedSearch)
      viewModel.onTagTap(1)
      runCurrent()
      assertEquals(NoteSearch(filter = TagFilter.Selected(setOf(1))), repository.requestedSearch)
      viewModel.onTagTap(1)
      runCurrent()
      assertEquals(NoteSearch(), viewModel.searchQuery.value)
      assertEquals(NoteSearch(), (viewModel.uiState.value as MainScreenUiState.Content).searchQuery)
      assertEquals(emptyList<NoteWithChildren>(), (viewModel.uiState.value as MainScreenUiState.Content).notes)
      viewModel.onTagTap(1)
      assertEquals(NoteSearch(filter = TagFilter.Selected(setOf(1))), viewModel.searchQuery.value)
      viewModel.closeSearch()
      viewModel.onTagTap(1)
      assertNull(viewModel.searchQuery.value)
    } finally {
      viewModel.viewModelScope.coroutineContext.job.cancelAndJoin()
    }
  }

  @Test
  fun tagTapWaitsForUnsavedDraftDecision() = runTest(mainDispatcher) {
    val viewModel = MainScreenViewModel(repository, SavedStateHandle(), { created }) { today }
    repository.catalog.value = listOf(TagUsage(Tag(1, "One", 0), 1))
    try {
      backgroundScope.launch { viewModel.uiState.collect() }
      runCurrent()
      viewModel.onEditorAction(NoteEditorAction.Add)
      viewModel.onEditorAction(NoteEditorAction.ChangeText("Draft"))
      viewModel.onTagTap(1)
      assertEquals(NoteEditorDialog.UnsavedChanges, viewModel.editorState.value.dialog)
      assertNull(viewModel.searchQuery.value)
      viewModel.onEditorAction(NoteEditorAction.DismissDialog)
      assertEquals("Draft", viewModel.editorState.value.draft?.text)
      viewModel.onTagTap(1)
      viewModel.onEditorAction(NoteEditorAction.Save)
      runCurrent()
      assertEquals("Draft", repository.added?.text)
      assertEquals(NoteSearch(filter = TagFilter.Selected(setOf(1))), repository.requestedSearch)
    } finally {
      viewModel.viewModelScope.coroutineContext.job.cancelAndJoin()
    }
  }

  @Test
  fun pickerDoesNotWriteUntilConfirmedAndTargetsOnlyTheSelectedSubnote() = runTest(mainDispatcher) {
    val viewModel = MainScreenViewModel(repository, SavedStateHandle()) { today }
    val tag = Tag(23, "One", 0x123456)
    repository.catalog.value = listOf(TagUsage(tag, 1))
    val child = Note(
      id = 12, text = "Child", parentId = 11, sortOrder = 1, tags = listOf(tag),
      createdAt = created.dateTime, createdZoneId = created.zoneId,
    )
    try {
      viewModel.onEditorAction(NoteEditorAction.EditTags(child))
      runCurrent()
      assertEquals(listOf(tag), viewModel.tagPicker.value?.tags)
      assertEquals(setOf(tag.id), viewModel.tagPicker.value?.selected)
      viewModel.dismissTagPicker()
      assertNull(repository.tagWrite)
      assertNull(viewModel.tagPicker.value)

      viewModel.onEditorAction(NoteEditorAction.EditTags(child))
      runCurrent()
      val pending = listOf(NewTag("Two", 0))
      viewModel.saveTags(emptySet(), pending)
      viewModel.saveTags(setOf(tag.id), emptyList())
      runCurrent()
      assertEquals(Triple(child.id, emptySet<Long>(), pending), repository.tagWrite)
      assertNull(viewModel.tagPicker.value)
    } finally {
      viewModel.viewModelScope.coroutineContext.job.cancelAndJoin()
    }
  }

  @Test
  fun keepsDayWhenSwitchingGroupsAndGroupWhenSwitchingDays() = runTest(mainDispatcher) {
    val viewModel = MainScreenViewModel(repository, SavedStateHandle()) { today }
    try {
      assertEquals(MainScreenUiState.Loading, viewModel.uiState.value)
      backgroundScope.launch { viewModel.uiState.collect() }
      runCurrent()
      assertLoaded(viewModel, personal, today, today)

      val yesterday = today.minusDays(1)
      viewModel.shiftDay(-1)
      runCurrent()
      assertLoaded(viewModel, personal, yesterday, today)

      viewModel.selectGroup(work.id)
      runCurrent()
      assertLoaded(viewModel, work, yesterday, today)

      viewModel.selectDay(yesterday.minusDays(1))
      runCurrent()
      assertLoaded(viewModel, work, yesterday.minusDays(1), today)

      viewModel.showToday()
      runCurrent()
      assertLoaded(viewModel, work, today, today)

      viewModel.shiftDay(1)
      runCurrent()
      assertLoaded(viewModel, work, today.plusDays(1), today)

      viewModel.selectDay(today.plusYears(1))
      runCurrent()
      assertLoaded(viewModel, work, today.plusYears(1), today)
    } finally {
      viewModel.viewModelScope.coroutineContext.job.cancelAndJoin()
    }
  }

  @Test
  fun dateLinksOpenTheCurrentGroupWithoutSearchAndKeepFutureDaysSelected() = runTest(mainDispatcher) {
    val viewModel = MainScreenViewModel(repository, SavedStateHandle(), { created }) { today }
    val future = today.plusDays(10)
    try {
      backgroundScope.launch { viewModel.uiState.collect() }
      runCurrent()
      viewModel.selectGroup(work.id)
      viewModel.showAllDays()
      runCurrent()
      viewModel.openSearch()
      viewModel.updateSearchQuery("date")
      runCurrent()
      viewModel.openDateLink(future)
      runCurrent()
      assertNull(viewModel.searchQuery.value)
      assertLoaded(viewModel, work, future, today)

      viewModel.refreshToday()
      runCurrent()
      assertLoaded(viewModel, work, future, today)
      viewModel.onEditorAction(NoteEditorAction.Add)
      viewModel.onEditorAction(NoteEditorAction.ChangeText("Plan"))
      viewModel.onEditorAction(NoteEditorAction.Save)
      runCurrent()
      assertEquals(future, repository.added?.day)
      assertLoaded(viewModel, work, future, today)

      viewModel.shiftDay(-1)
      runCurrent()
      assertLoaded(viewModel, work, future.minusDays(1), today)
      viewModel.openDateLink(today.minusDays(1))
      runCurrent()
      assertLoaded(viewModel, work, today.minusDays(1), today)
    } finally {
      viewModel.viewModelScope.coroutineContext.job.cancelAndJoin()
    }
  }

  @Test
  fun browsesAllDaysUntilADateIsChosenAndCreatesNotesForToday() = runTest(mainDispatcher) {
    var now = today
    val viewModel = MainScreenViewModel(repository, SavedStateHandle(), { created }) { now }
    try {
      backgroundScope.launch { viewModel.uiState.collect() }
      runCurrent()
      viewModel.showAllDays()
      runCurrent()
      assertLoaded(viewModel, personal, null, now)
      viewModel.selectGroup(work.id)
      now = today.plusDays(1)
      viewModel.refreshToday()
      runCurrent()
      assertLoaded(viewModel, work, null, now)

      viewModel.onEditorAction(NoteEditorAction.Add)
      viewModel.onEditorAction(NoteEditorAction.ChangeText("New note"))
      viewModel.onEditorAction(NoteEditorAction.Save)
      runCurrent()
      assertEquals(now, repository.added?.day)
      assertLoaded(viewModel, work, null, now)

      viewModel.selectDay(today)
      runCurrent()
      assertLoaded(viewModel, work, today, now)
      viewModel.showAllDays()
      runCurrent()
      viewModel.showToday()
      runCurrent()
      assertLoaded(viewModel, work, now, now)
    } finally {
      viewModel.viewModelScope.coroutineContext.job.cancelAndJoin()
    }
  }

  @Test
  fun groupShortcutOpensTodaysEditorOnColdStart() = runTest(mainDispatcher) {
    val viewModel = MainScreenViewModel(repository, SavedStateHandle(), { created }) { today }
    try {
      viewModel.createFromShortcut(work.id)
      backgroundScope.launch { viewModel.uiState.collect() }
      runCurrent()
      assertLoaded(viewModel, work, today, today)
      assertEquals(NoteDraft(work.id, today, created = created), viewModel.editorState.value.draft)
      assertEquals(work.id, repository.selectedGroupId.value)
    } finally {
      viewModel.viewModelScope.coroutineContext.job.cancelAndJoin()
    }
  }

  @Test
  fun groupShortcutProtectsAnOpenArchiveDraft() = runTest(mainDispatcher) {
    val viewModel = MainScreenViewModel(repository, SavedStateHandle(), { created }) { today }
    try {
      backgroundScope.launch { viewModel.uiState.collect() }
      runCurrent()
      val yesterday = today.minusDays(1)
      viewModel.selectDay(yesterday)
      runCurrent()
      viewModel.onEditorAction(NoteEditorAction.Add)
      viewModel.onEditorAction(NoteEditorAction.ChangeText("Archive draft"))
      viewModel.createFromShortcut(work.id)
      runCurrent()
      assertEquals(NoteEditorDialog.UnsavedChanges, viewModel.editorState.value.dialog)
      assertEquals("Archive draft", viewModel.editorState.value.draft?.text)

      viewModel.onEditorAction(NoteEditorAction.Save)
      runCurrent()
      assertEquals(personal.id, repository.added?.groupId)
      assertEquals(yesterday, repository.added?.day)
      assertLoaded(viewModel, work, today, today)
      assertEquals(NoteDraft(work.id, today, created = created), viewModel.editorState.value.draft)
    } finally {
      viewModel.viewModelScope.coroutineContext.job.cancelAndJoin()
    }
  }

  @Test
  fun refreshesTodayAtMidnightAndKeepsTheArchiveDay() = runTest(mainDispatcher) {
    var currentDate = today
    val viewModel = MainScreenViewModel(repository, SavedStateHandle()) { currentDate }
    try {
      backgroundScope.launch { viewModel.uiState.collect() }
      runCurrent()

      currentDate = today.plusDays(1)
      viewModel.refreshToday()
      runCurrent()
      assertLoaded(viewModel, personal, currentDate, currentDate)

      viewModel.selectDay(today)
      runCurrent()
      currentDate = currentDate.plusDays(1)
      viewModel.refreshToday()
      runCurrent()
      assertLoaded(viewModel, personal, today, currentDate)

      viewModel.showToday()
      runCurrent()
      assertLoaded(viewModel, personal, currentDate, currentDate)
    } finally {
      viewModel.viewModelScope.coroutineContext.job.cancelAndJoin()
    }
  }

  @Test
  fun restoresADraftAndSavesItOnItsOriginalDayAfterMidnight() = runTest(mainDispatcher) {
    val handle = SavedStateHandle()
    val original = MainScreenViewModel(repository, handle, { created }) { today }
    val restoredState = try {
      backgroundScope.launch { original.uiState.collect() }
      runCurrent()
      original.selectGroup(work.id)
      runCurrent()
      original.onEditorAction(NoteEditorAction.Add)
      original.onEditorAction(NoteEditorAction.ChangeText(" \n "))
      assertFalse(original.editorState.value.draft!!.canSave)
      original.onEditorAction(NoteEditorAction.Save)
      assertNull(repository.added)
      original.onEditorAction(NoteEditorAction.ChangeText("Line one\nLine two"))
      handle.keys().associateWith { key ->
        val bytes = ByteArrayOutputStream()
        ObjectOutputStream(bytes).use { it.writeObject(handle.get<NoteDraft>(key)) }
        ObjectInputStream(ByteArrayInputStream(bytes.toByteArray())).use { it.readObject() }
      }
    } finally {
      original.viewModelScope.coroutineContext.job.cancelAndJoin()
    }

    val tomorrow = today.plusDays(1)
    val restoredHandle = SavedStateHandle(restoredState)
    val restored = MainScreenViewModel(repository, restoredHandle, { updated }) { tomorrow }
    try {
      backgroundScope.launch { restored.uiState.collect() }
      runCurrent()
      assertLoaded(restored, work, today, tomorrow)
      assertEquals("Line one\nLine two", restored.editorState.value.draft?.text)

      restored.onEditorAction(NoteEditorAction.Save)
      runCurrent()
      assertEquals(
        Note(
          id = 1, text = "Line one\nLine two", createdAt = created.dateTime, createdZoneId = created.zoneId,
          groupId = work.id, day = today, sortOrder = 1,
        ),
        repository.added,
      )
      assertNull(restored.editorState.value.draft)
      val savedNoteId = checkNotNull(repository.added).id
      assertEquals(savedNoteId, restored.editorState.value.savedRootNoteId)
      restored.onEditorAction(NoteEditorAction.SavedNoteShown(savedNoteId))
      assertNull(restored.editorState.value.savedRootNoteId)
      assertEquals(emptySet<String>(), restoredHandle.keys())
      assertLoaded(restored, work, today, tomorrow)
    } finally {
      restored.viewModelScope.coroutineContext.job.cancelAndJoin()
    }
  }

  @Test
  fun guardsNavigationAndKeepsTheDraftWhenSavingFails() = runTest(mainDispatcher) {
    val viewModel = MainScreenViewModel(repository, SavedStateHandle(), { created }) { today }
    try {
      backgroundScope.launch { viewModel.uiState.collect() }
      runCurrent()
      viewModel.onEditorAction(NoteEditorAction.Add)
      viewModel.onEditorAction(NoteEditorAction.ChangeText("Draft"))
      viewModel.selectGroup(work.id)
      assertEquals(NoteEditorDialog.UnsavedChanges, viewModel.editorState.value.dialog)
      viewModel.onEditorAction(NoteEditorAction.DismissDialog)
      runCurrent()
      assertLoaded(viewModel, personal, today, today)

      viewModel.shiftDay(-1)
      repository.failNextWrite = true
      viewModel.onEditorAction(NoteEditorAction.Save)
      runCurrent()
      assertEquals(NoteEditorError.Save, viewModel.editorState.value.error)
      assertEquals("Draft", viewModel.editorState.value.draft?.text)
      assertLoaded(viewModel, personal, today, today)

      viewModel.shiftDay(-1)
      viewModel.onEditorAction(NoteEditorAction.Save)
      runCurrent()
      assertEquals(today, repository.added?.day)
      assertNull(viewModel.editorState.value.draft)
      assertNull(viewModel.editorState.value.savedRootNoteId)
      assertLoaded(viewModel, personal, today.minusDays(1), today)

      viewModel.onEditorAction(NoteEditorAction.Add)
      viewModel.onEditorAction(NoteEditorAction.ChangeText("Discard this"))
      viewModel.onEditorAction(NoteEditorAction.Back)
      assertEquals(NoteEditorDialog.UnsavedChanges, viewModel.editorState.value.dialog)
      viewModel.onEditorAction(NoteEditorAction.Discard)
      assertNull(viewModel.editorState.value.draft)
      assertEquals("Draft", repository.added?.text)
    } finally {
      viewModel.viewModelScope.coroutineContext.job.cancelAndJoin()
    }
  }

  @Test
  fun opensSettingsOnlyAfterResolvingAnUnsavedDraft() = runTest(mainDispatcher) {
    val viewModel = MainScreenViewModel(repository, SavedStateHandle(), { created }) { today }
    try {
      var settingsRequests = 0
      backgroundScope.launch { viewModel.uiState.collect() }
      backgroundScope.launch { viewModel.openSettingsEvents.collect { settingsRequests++ } }
      runCurrent()

      viewModel.onEditorAction(NoteEditorAction.Add)
      viewModel.onEditorAction(NoteEditorAction.ChangeText("Draft"))
      viewModel.openSettings()
      runCurrent()
      assertEquals(NoteEditorDialog.UnsavedChanges, viewModel.editorState.value.dialog)
      assertEquals(0, settingsRequests)

      viewModel.onEditorAction(NoteEditorAction.DismissDialog)
      assertEquals("Draft", viewModel.editorState.value.draft?.text)
      viewModel.openSettings()
      viewModel.onEditorAction(NoteEditorAction.Save)
      runCurrent()
      assertEquals("Draft", repository.added?.text)
      assertNull(viewModel.editorState.value.draft)
      assertEquals(1, settingsRequests)
    } finally {
      viewModel.viewModelScope.coroutineContext.job.cancelAndJoin()
    }
  }

  @Test
  fun exportsTheSelectedArchiveDayUsingOnlySavedNotes() = runTest(mainDispatcher) {
    val archive = today.minusDays(1)
    repository.notesForDay = { groupId, day ->
      repository.added
        ?.takeIf { it.groupId == groupId && it.day == day }
        ?.let { listOf(NoteWithChildren(it, emptyList())) }
        .orEmpty()
    }
    val viewModel = MainScreenViewModel(repository, SavedStateHandle(), { created }) { today }
    try {
      backgroundScope.launch { viewModel.uiState.collect() }
      runCurrent()
      viewModel.selectGroup(work.id)
      viewModel.selectDay(archive)
      runCurrent()

      viewModel.onEditorAction(NoteEditorAction.Add)
      viewModel.onEditorAction(NoteEditorAction.ChangeText("Unsaved note"))
      viewModel.openExport()
      assertEquals(NoteEditorDialog.UnsavedChanges, viewModel.editorState.value.dialog)
      assertNull(viewModel.exportState.value)
      viewModel.onEditorAction(NoteEditorAction.DismissDialog)
      assertEquals("Unsaved note", viewModel.editorState.value.draft?.text)

      viewModel.openExport()
      viewModel.onEditorAction(NoteEditorAction.Discard)
      runCurrent()
      assertEquals(DayExportState.Ready(archive, work, emptyList()), viewModel.exportState.value)
      assertNull(repository.added)
      viewModel.closeExport()
      assertNull(viewModel.exportState.value)

      viewModel.onEditorAction(NoteEditorAction.Add)
      viewModel.onEditorAction(NoteEditorAction.ChangeText("Saved note"))
      viewModel.openExport()
      viewModel.onEditorAction(NoteEditorAction.Save)
      runCurrent()
      val saved = checkNotNull(repository.added)
      assertEquals("Saved note", saved.text)
      assertEquals(
        DayExportState.Ready(archive, work, listOf(NoteWithChildren(saved, emptyList()))),
        viewModel.exportState.value,
      )
    } finally {
      viewModel.viewModelScope.coroutineContext.job.cancelAndJoin()
    }
  }

  @Test
  fun addsAnArchivedSubnoteAndUpdatesOnlyChangedText() = runTest(mainDispatcher) {
    var now = created
    val viewModel = MainScreenViewModel(repository, SavedStateHandle(), { now }) { today }
    try {
      backgroundScope.launch { viewModel.uiState.collect() }
      runCurrent()
      val archive = today.minusDays(1)
      viewModel.selectDay(archive)
      runCurrent()

      viewModel.onEditorAction(NoteEditorAction.AddChild(parentId = 10))
      assertEquals(archive, viewModel.editorState.value.draft?.day)
      viewModel.onEditorAction(NoteEditorAction.ChangeText("Child"))
      now = updated
      viewModel.onEditorAction(NoteEditorAction.Save)
      runCurrent()
      val child = checkNotNull(repository.added)
      assertEquals(10L, child.parentId)
      assertEquals(created.dateTime, child.createdAt)

      viewModel.onEditorAction(NoteEditorAction.Edit(child))
      viewModel.onEditorAction(NoteEditorAction.Save)
      runCurrent()
      assertNull(repository.edit)

      viewModel.onEditorAction(NoteEditorAction.Edit(child))
      viewModel.onEditorAction(NoteEditorAction.ChangeText("Edited child"))
      viewModel.onEditorAction(NoteEditorAction.Save)
      runCurrent()
      assertEquals(Triple(child.id, "Edited child", updated), repository.edit)

      viewModel.onEditorAction(NoteEditorAction.Edit(child))
      viewModel.onEditorAction(NoteEditorAction.RequestDelete)
      assertEquals(NoteEditorDialog.Delete, viewModel.editorState.value.dialog)
      assertNull(repository.deletedId)
      viewModel.onEditorAction(NoteEditorAction.ConfirmDelete)
      runCurrent()
      assertEquals(child.id, repository.deletedId)
      assertNull(viewModel.editorState.value.draft)
    } finally {
      viewModel.viewModelScope.coroutineContext.job.cancelAndJoin()
    }
  }

  @Test
  fun selectsRootsAndChildrenAndRetriesBulkDeletionAfterFailure() = runTest(mainDispatcher) {
    val root = Note(
      id = 10, text = "Root", createdAt = created.dateTime, createdZoneId = created.zoneId,
      groupId = personal.id, day = today, sortOrder = 1,
    )
    val child = root.copy(id = 11, text = "Child", groupId = null, day = null, parentId = root.id)
    val other = root.copy(id = 12, text = "Other", sortOrder = 2)
    repository.notesForDay = { groupId, day ->
      if (groupId == personal.id && day == today) {
        listOf(NoteWithChildren(other, emptyList()), NoteWithChildren(root, listOf(child)))
      } else emptyList()
    }
    val viewModel = MainScreenViewModel(repository, SavedStateHandle(), { created }) { today }
    try {
      backgroundScope.launch { viewModel.uiState.collect() }
      runCurrent()
      viewModel.onEditorAction(NoteEditorAction.Edit(root))
      viewModel.onEditorAction(NoteEditorAction.ChangeText("Unsaved text"))
      viewModel.onSelectionAction(NoteSelectionAction.Start)
      assertEquals(NoteEditorDialog.UnsavedChanges, viewModel.editorState.value.dialog)
      assertNull(viewModel.selectionState.value)
      viewModel.onEditorAction(NoteEditorAction.Discard)
      assertEquals(NoteSelectionState(), viewModel.selectionState.value)
      viewModel.onSelectionAction(NoteSelectionAction.Export)
      assertNull(viewModel.exportState.value)

      viewModel.onSelectionAction(NoteSelectionAction.Toggle(child.id))
      assertEquals(setOf(child.id), viewModel.selectionState.value?.ids)
      viewModel.onSelectionAction(NoteSelectionAction.SelectAll)
      assertEquals(setOf(other.id, root.id, child.id), viewModel.selectionState.value?.ids)
      viewModel.onSelectionAction(NoteSelectionAction.Toggle(root.id))
      val selected = setOf(other.id, child.id)
      viewModel.onSelectionAction(NoteSelectionAction.Export)
      val preview = viewModel.exportState.value as DayExportState.Ready
      assertEquals(selected, preview.selectedIds)
      assertEquals(personal, preview.group)
      assertEquals(today, preview.day)
      viewModel.closeExport()
      assertEquals(NoteSelectionState(selected), viewModel.selectionState.value)
      viewModel.onSelectionAction(NoteSelectionAction.RequestDelete)
      assertEquals(NoteSelectionState(selected, NoteSelectionStatus.ConfirmingDelete), viewModel.selectionState.value)
      viewModel.onSelectionAction(NoteSelectionAction.DismissDelete)
      assertEquals(NoteSelectionState(selected), viewModel.selectionState.value)
      assertNull(repository.deletedIds)

      repository.failNextWrite = true
      viewModel.onSelectionAction(NoteSelectionAction.RequestDelete)
      viewModel.onSelectionAction(NoteSelectionAction.ConfirmDelete)
      runCurrent()
      assertEquals(NoteSelectionState(selected, NoteSelectionStatus.DeleteFailed), viewModel.selectionState.value)
      assertNull(repository.deletedIds)

      viewModel.onSelectionAction(NoteSelectionAction.RequestDelete)
      viewModel.onSelectionAction(NoteSelectionAction.ConfirmDelete)
      runCurrent()
      assertEquals(selected, repository.deletedIds)
      assertNull(viewModel.selectionState.value)

      viewModel.onSelectionAction(NoteSelectionAction.Start)
      viewModel.selectDay(today.minusDays(1))
      assertNull(viewModel.selectionState.value)
      runCurrent()
      viewModel.onSelectionAction(NoteSelectionAction.Start)
      assertNull(viewModel.selectionState.value)
    } finally {
      viewModel.viewModelScope.coroutineContext.job.cancelAndJoin()
    }
  }

  @Test
  fun movingSubnoteKeepsTheSourceAcrossDatesAndDismissalUntilConfirmationSucceeds() = runTest(mainDispatcher) {
    val root = Note(
      id = 10, text = "Root", createdAt = created.dateTime, createdZoneId = created.zoneId,
      groupId = personal.id, day = today, sortOrder = 1,
    )
    val child = root.copy(id = 11, parentId = root.id, day = null, groupId = null)
    val tomorrow = today.plusDays(1)
    val target = root.copy(id = 12, day = tomorrow, groupId = work.id)
    repository.notesForDay = { group, day ->
      when (group to day) {
        personal.id to today -> listOf(NoteWithChildren(root, listOf(child)))
        work.id to tomorrow -> listOf(NoteWithChildren(target, emptyList()))
        else -> emptyList()
      }
    }
    val viewModel = MainScreenViewModel(repository, SavedStateHandle()) { today }
    try {
      backgroundScope.launch { viewModel.uiState.collect() }
      runCurrent()
      viewModel.onParentMove(ParentMoveAction.Start(root.id))
      assertNull(viewModel.parentMove.value)
      viewModel.onParentMove(ParentMoveAction.Start(child.id))
      viewModel.onParentMove(ParentMoveAction.Select(root.id))
      val choosing = ParentMoveState(child.id, root.id)
      assertEquals(choosing, viewModel.parentMove.value)
      viewModel.shiftDay(1)
      viewModel.selectGroup(work.id)
      runCurrent()
      viewModel.onParentMove(ParentMoveAction.Select(target.id))
      assertEquals(target.id, viewModel.parentMove.value?.targetId)
      viewModel.onParentMove(ParentMoveAction.Dismiss)
      assertEquals(choosing, viewModel.parentMove.value)
      assertNull(repository.movedUnder)
      viewModel.onParentMove(ParentMoveAction.Select(target.id))
      repository.failNextWrite = true
      viewModel.onParentMove(ParentMoveAction.Confirm)
      runCurrent()
      assertEquals(choosing.copy(targetId = target.id, failed = true), viewModel.parentMove.value)
      viewModel.onParentMove(ParentMoveAction.Confirm)
      viewModel.onParentMove(ParentMoveAction.Cancel)
      assertEquals(true, viewModel.parentMove.value?.isMoving)
      runCurrent()
      assertEquals(Triple(child.id, root.id, target.id), repository.movedUnder)
      assertNull(viewModel.parentMove.value)
      assertEquals(target.id, viewModel.editorState.value.savedRootNoteId)
    } finally {
      viewModel.viewModelScope.coroutineContext.job.cancelAndJoin()
    }
  }

  @Test
  fun movingRootFromSearchExcludesItselfAndSubnotesAndCanBeCancelled() = runTest(mainDispatcher) {
    val root = Note(
      id = 10, text = "Root", createdAt = created.dateTime, createdZoneId = created.zoneId,
      groupId = personal.id, day = today, sortOrder = 1,
    )
    val target = root.copy(id = 11)
    val child = root.copy(id = 12, parentId = target.id, day = null, groupId = null)
    repository.notesForDay = { _, _ ->
      listOf(NoteWithChildren(root, emptyList()), NoteWithChildren(target, listOf(child)))
    }
    val viewModel = MainScreenViewModel(repository, SavedStateHandle()) { today }
    try {
      backgroundScope.launch { viewModel.uiState.collect() }
      runCurrent()
      viewModel.openSearch()
      runCurrent()
      viewModel.updateSearchQuery("Root")
      runCurrent()
      assertEquals("Root", viewModel.searchQuery.value?.text)
      viewModel.onParentMove(ParentMoveAction.Start(root.id))
      assertNull(viewModel.searchQuery.value)
      viewModel.showAllDays()
      runCurrent()
      viewModel.onParentMove(ParentMoveAction.Select(root.id))
      viewModel.onParentMove(ParentMoveAction.Select(child.id))
      assertEquals(ParentMoveState(root.id, null), viewModel.parentMove.value)
      viewModel.onParentMove(ParentMoveAction.Cancel)
      assertNull(viewModel.parentMove.value)
      assertNull(repository.movedUnder)
    } finally {
      viewModel.viewModelScope.coroutineContext.job.cancelAndJoin()
    }
  }

  @Test
  fun transfersNoteToAFutureDay() = runTest(mainDispatcher) {
    val root = Note(
      id = 10, text = "Plan", createdAt = created.dateTime, createdZoneId = created.zoneId,
      groupId = personal.id, day = today, sortOrder = 1,
    )
    repository.notesForDay = { _, _ -> listOf(NoteWithChildren(root, emptyList())) }
    var destination: LocalDate? = null
    repository.transfer = { _, _, _, day -> destination = day }
    val viewModel = MainScreenViewModel(repository, SavedStateHandle()) { today }
    try {
      backgroundScope.launch { viewModel.uiState.collect() }
      runCurrent()
      viewModel.requestTransfer(root.id, NoteTransferKind.Date)
      viewModel.confirmTransfer(personal.id, today.plusDays(1))
      runCurrent()
      assertEquals(today.plusDays(1), destination)
      assertNull(viewModel.transferState.value)
    } finally {
      viewModel.viewModelScope.coroutineContext.job.cancelAndJoin()
    }
  }

  @Test
  fun transfersSelectedRootsAcrossDaysAndKeepsSelectionUntilSuccess() = runTest(mainDispatcher) {
    val yesterday = today.minusDays(1)
    val root = Note(
      id = 10, text = "Root", createdAt = created.dateTime, createdZoneId = created.zoneId,
      groupId = personal.id, day = today, sortOrder = 1,
    )
    val child = root.copy(id = 11, text = "Child", groupId = null, day = null, parentId = root.id)
    val selectedToday = root.copy(id = 12)
    val selectedYesterday = root.copy(id = 13, day = yesterday)
    val sources = listOf(RootNoteSource(selectedToday.id, today), RootNoteSource(selectedYesterday.id, yesterday))
    repository.notesForDay = { _, _ ->
      listOf(
        NoteWithChildren(selectedToday, emptyList()),
        NoteWithChildren(root, listOf(child)),
        NoteWithChildren(selectedYesterday, emptyList()),
      )
    }
    val viewModel = MainScreenViewModel(repository, SavedStateHandle(), { created }) { today }
    try {
      backgroundScope.launch { viewModel.uiState.collect() }
      runCurrent()
      viewModel.showAllDays()
      runCurrent()
      viewModel.onSelectionAction(NoteSelectionAction.Start)
      viewModel.onSelectionAction(NoteSelectionAction.Toggle(child.id))
      viewModel.onSelectionAction(NoteSelectionAction.Transfer(NoteTransferKind.Date))
      assertEquals(NoteTransferState(emptyList(), personal.id, NoteTransferKind.Date, true), viewModel.transferState.value)
      viewModel.dismissTransfer()
      assertEquals(setOf(child.id), viewModel.selectionState.value?.ids)

      viewModel.onSelectionAction(NoteSelectionAction.Toggle(selectedYesterday.id))
      viewModel.onSelectionAction(NoteSelectionAction.Toggle(selectedToday.id))
      viewModel.onSelectionAction(NoteSelectionAction.Transfer(NoteTransferKind.Group))
      assertEquals(NoteTransferState(sources, personal.id, NoteTransferKind.Group, true), viewModel.transferState.value)
      repository.failNextWrite = true
      viewModel.confirmTransfer(work.id)
      runCurrent()
      assertEquals(true, viewModel.transferState.value?.failed)
      assertEquals(setOf(child.id, selectedToday.id, selectedYesterday.id), viewModel.selectionState.value?.ids)

      repository.transfer = { moved, from, to, day ->
        assertEquals(sources, moved)
        assertEquals(personal.id, from)
        assertEquals(work.id, to)
        assertNull(day)
      }
      viewModel.confirmTransfer(work.id)
      runCurrent()
      assertNull(viewModel.transferState.value)
      assertNull(viewModel.selectionState.value)
      val content = viewModel.uiState.value as MainScreenUiState.Content
      assertEquals(personal, content.group)
      assertNull(content.day)
    } finally {
      viewModel.viewModelScope.coroutineContext.job.cancelAndJoin()
    }
  }

  @Test
  fun onlyTheCurrentAudioSnackbarCanUndoItsDeletion() = runTest(mainDispatcher) {
    val viewModel = MainScreenViewModel(repository, SavedStateHandle()) { today }
    try {
      fun delete(id: Long): UndoSnackbar {
        val audio = VoiceAttachment("audio-$id", id, 1000)
        viewModel.onEditorAction(NoteEditorAction.DeleteAudio(audio, "[audio deleted]"))
        runCurrent()
        return checkNotNull(viewModel.undoSnackbar.value)
      }
      val first = delete(1)
      val second = delete(2)
      viewModel.finishUndoSnackbar(first, undo = true)
      viewModel.finishUndoSnackbar(second, undo = true)
      runCurrent()
      viewModel.finishUndoSnackbar(delete(3), undo = false)
      assertEquals(listOf(2L), repository.restoredAudio)
      assertEquals(listOf(1L, 2L, 3L), repository.releasedAudio)
      assertNull(viewModel.undoSnackbar.value)
    } finally {
      viewModel.viewModelScope.coroutineContext.job.cancelAndJoin()
    }
  }

  private fun assertLoaded(viewModel: MainScreenViewModel, group: Group, day: LocalDate?, today: LocalDate) {
    assertEquals(MainScreenUiState.Content(groups, group, day, today, emptyList()), viewModel.uiState.value)
    assertEquals(group.id to day, repository.requestedDay)
  }
}

private class FakeNotesRepository(private val groups: List<Group>) : NotesRepository {
  var requestedDay: Pair<Long, LocalDate?>? = null
    private set
  var added: Note? = null
    private set
  var edit: Triple<Long, String, NoteTimestamp>? = null
    private set
  var deletedId: Long? = null
    private set
  var deletedIds: Set<Long>? = null
    private set
  var failNextWrite = false
  var transfer: (List<RootNoteSource>, Long, Long, LocalDate?) -> Unit = { _, _, _, _ ->
    error("Transfer not configured")
  }
  val restoredAudio = mutableListOf<Long>()
  val releasedAudio = mutableListOf<Long>()
  var beforeRead: suspend () -> Unit = {}
  var notesForDay: (Long, LocalDate?) -> List<NoteWithChildren> = { _, _ -> emptyList() }
  override val selectedGroupId = MutableStateFlow<Long?>(null)
  override val searchOnTagTap = MutableStateFlow(true)
  override fun setSearchOnTagTap(enabled: Boolean) {
    searchOnTagTap.value = enabled
  }

  override val privateMode = MutableStateFlow(false)
  override val markdownExportOptions = MutableStateFlow(MarkdownExportOptions())

  override fun setPrivateMode(enabled: Boolean) {
    privateMode.value = enabled
  }

  override fun updateMarkdownExportOptions(update: (MarkdownExportOptions) -> MarkdownExportOptions) {
    markdownExportOptions.update(update)
  }

  override fun selectGroup(id: Long) {
    selectedGroupId.value = id
  }

  val catalog = MutableStateFlow(emptyList<TagUsage>())
  override fun observeTags(): Flow<List<TagUsage>> = catalog
  override suspend fun addTag(name: String, color: Int): Long = error("Not used by this screen")
  override suspend fun updateTag(id: Long, name: String, color: Int): Unit = error("Not used by this screen")
  override suspend fun deleteTag(id: Long): Unit = error("Not used by this screen")
  var tagWrite: Triple<Long, Set<Long>, List<NewTag>>? = null
  override suspend fun setNoteTags(noteId: Long, existing: Set<Long>, newTags: List<NewTag>) {
    tagWrite = Triple(noteId, existing, newTags)
  }

  override fun observeGroups(): Flow<List<Group>> = flowOf(groups)
  override fun observeGroupsWithNoteStatus(): Flow<List<GroupWithNoteStatus>> = error("Not used by this screen")
  override suspend fun addGroup(name: String, iconKey: String): Long = error("Not used by this screen")
  override suspend fun updateGroup(id: Long, name: String?, iconKey: String) = error("Not used by this screen")
  override suspend fun moveGroup(id: Long, offset: Int) = error("Not used by this screen")
  override suspend fun deleteGroup(id: Long): GroupDeletionResult = error("Not used by this screen")

  override fun observeNotes(groupId: Long, day: LocalDate?): Flow<List<NoteWithChildren>> {
    requestedDay = groupId to day
    return flowOf(notesForDay(groupId, day)).onStart { beforeRead() }
  }

  override fun observeNoteDays(groupId: Long): Flow<Set<LocalDate>> = flowOf(emptySet())

  var requestedSearch: NoteSearch? = null
  override fun searchNotes(groupId: Long, day: LocalDate?, query: NoteSearch): Flow<NoteSearchResult> {
    requestedDay = groupId to day
    requestedSearch = query
    val notes = notesForDay(groupId, day)
    return flowOf(NoteSearchResult(notes, notes.mapTo(mutableSetOf()) { it.note.id })).onStart { beforeRead() }
  }

  override suspend fun addNote(groupId: Long, day: LocalDate, text: String, created: NoteTimestamp): Long {
    if (failNextWrite) {
      failNextWrite = false
      error("Write failed")
    }
    added = Note(
      id = 1, text = text, createdAt = created.dateTime, createdZoneId = created.zoneId,
      groupId = groupId, day = day, sortOrder = 1,
    )
    return 1
  }

  override suspend fun addChildNote(parentId: Long, text: String, created: NoteTimestamp): Long {
    added = Note(
      id = 2, text = text, createdAt = created.dateTime, createdZoneId = created.zoneId,
      parentId = parentId, sortOrder = 1,
    )
    return 2
  }

  override suspend fun updateNote(id: Long, text: String, updated: NoteTimestamp): List<ArticlePreview> {
    edit = Triple(id, text, updated)
    return emptyList()
  }

  override suspend fun moveRootNote(id: Long, offset: Int) = error("Move not configured")
  override suspend fun promoteChildNote(id: Long) = error("Promotion not configured")
  override suspend fun undoPromotion(promotion: NotePromotion) = error("Undo not configured")
  override suspend fun transferRootNotes(
    sources: List<RootNoteSource>,
    sourceGroupId: Long,
    targetGroupId: Long,
    targetDay: LocalDate?,
  ) {
    if (failNextWrite) {
      failNextWrite = false
      error("Transfer failed")
    }
    transfer(sources, sourceGroupId, targetGroupId, targetDay)
  }
  override suspend fun moveChildNote(parentId: Long, id: Long, offset: Int) = error("Move not configured")
  var movedUnder: Triple<Long, Long?, Long>? = null
  override suspend fun moveUnderNote(id: Long, previousParentId: Long?, targetId: Long) {
    if (failNextWrite) {
      failNextWrite = false
      error("Move failed")
    }
    movedUnder = Triple(id, previousParentId, targetId)
  }

  override suspend fun deleteNote(id: Long) {
    deletedId = id
  }

  override suspend fun deleteAudio(audio: VoiceAttachment, placeholder: String, updated: NoteTimestamp): AudioDeletion =
    object : AudioDeletion {
      override suspend fun undo() { restoredAudio.add(audio.noteId) }
      override fun close() { releasedAudio.add(audio.noteId) }
    }

  override suspend fun deleteNotes(ids: Set<Long>) {
    if (failNextWrite) {
      failNextWrite = false
      error("Delete failed")
    }
    deletedIds = ids
  }
}
