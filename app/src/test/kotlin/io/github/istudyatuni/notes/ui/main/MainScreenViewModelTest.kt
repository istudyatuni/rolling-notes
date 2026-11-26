package io.github.istudyatuni.notes.ui.main

import androidx.lifecycle.viewModelScope
import io.github.istudyatuni.notes.data.Group
import io.github.istudyatuni.notes.data.NoteTimestamp
import io.github.istudyatuni.notes.data.NoteWithChildren
import io.github.istudyatuni.notes.data.NotesRepository
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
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

  @Before
  fun setUp() {
    Dispatchers.setMain(mainDispatcher)
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  @Test
  fun keepsDayWhenSwitchingGroupsAndGroupWhenSwitchingDays() = runTest(mainDispatcher) {
    val viewModel = MainScreenViewModel(repository) { today }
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
      viewModel.selectDay(today.plusDays(1))
      runCurrent()
      assertLoaded(viewModel, work, today, today)
    } finally {
      viewModel.viewModelScope.coroutineContext.job.cancelAndJoin()
    }
  }

  @Test
  fun refreshesTodayAtMidnightAndKeepsTheArchiveDay() = runTest(mainDispatcher) {
    var currentDate = today
    val viewModel = MainScreenViewModel(repository) { currentDate }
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

  private fun assertLoaded(viewModel: MainScreenViewModel, group: Group, day: LocalDate, today: LocalDate) {
    assertEquals(MainScreenUiState.Content(groups, group, day, today, emptyList()), viewModel.uiState.value)
    assertEquals(group.id to day, repository.requestedDay)
  }
}

private class FakeNotesRepository(private val groups: List<Group>) : NotesRepository {
  var requestedDay: Pair<Long, LocalDate>? = null
    private set

  override fun observeGroups(): Flow<List<Group>> = flowOf(groups)

  override fun observeNotes(groupId: Long, day: LocalDate): Flow<List<NoteWithChildren>> {
    requestedDay = groupId to day
    return flowOf(emptyList())
  }

  override suspend fun addNote(groupId: Long, day: LocalDate, text: String, created: NoteTimestamp): Long =
    error("Unexpected write")

  override suspend fun addChildNote(parentId: Long, text: String, created: NoteTimestamp): Long =
    error("Unexpected write")

  override suspend fun updateNote(id: Long, text: String, updated: NoteTimestamp): Unit =
    error("Unexpected write")

  override suspend fun deleteNote(id: Long): Unit = error("Unexpected write")
}
