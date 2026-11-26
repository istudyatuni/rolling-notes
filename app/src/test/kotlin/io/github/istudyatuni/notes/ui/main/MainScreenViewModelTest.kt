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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.job
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MainScreenViewModelTest {
  private val mainDispatcher = StandardTestDispatcher()

  @Before
  fun setUp() {
    Dispatchers.setMain(mainDispatcher)
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  @Test
  fun loadsFirstGroupForRequestedDay() = runTest(mainDispatcher) {
    val day = LocalDate.of(2026, 11, 26)
    val group = Group(id = 7, name = null, iconKey = "person", sortOrder = 1)
    val secondGroup = group.copy(id = 8, name = "Work", sortOrder = 2)
    val repository = FakeNotesRepository(listOf(group, secondGroup))
    val viewModel = MainScreenViewModel(repository, day)
    try {
      assertEquals(MainScreenUiState.Loading, viewModel.uiState.value)
      val state = viewModel.uiState.first { it != MainScreenUiState.Loading }
      assertEquals(MainScreenUiState.Success(group, emptyList()), state)
      assertEquals(group.id to day, repository.requestedDay)
    } finally {
      viewModel.viewModelScope.coroutineContext.job.cancelAndJoin()
    }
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
