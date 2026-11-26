package io.github.istudyatuni.notes

import androidx.compose.runtime.Composable
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import io.github.istudyatuni.notes.data.NotesRepository
import io.github.istudyatuni.notes.ui.main.MainScreen
import io.github.istudyatuni.notes.ui.main.MainScreenViewModel

@Composable
fun MainNavigation(notesRepository: NotesRepository) {
  val backStack = rememberNavBackStack(Main)

  NavDisplay(
    backStack = backStack,
    onBack = { backStack.removeLastOrNull() },
    entryProvider =
      entryProvider {
        entry<Main> {
          MainScreen(viewModel = viewModel { MainScreenViewModel(notesRepository, createSavedStateHandle()) })
        }
      },
  )
}
