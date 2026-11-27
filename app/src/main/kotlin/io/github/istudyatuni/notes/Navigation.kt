package io.github.istudyatuni.notes

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import io.github.istudyatuni.notes.data.RoomNotesRepository
import io.github.istudyatuni.notes.ui.main.MainScreen
import io.github.istudyatuni.notes.ui.main.MainScreenViewModel
import io.github.istudyatuni.notes.ui.settings.BackupSettingsScreen
import io.github.istudyatuni.notes.ui.settings.BackupSettingsViewModel
import io.github.istudyatuni.notes.ui.settings.GroupSettingsScreen
import io.github.istudyatuni.notes.ui.settings.GroupSettingsViewModel
import io.github.istudyatuni.notes.ui.settings.SettingsScreen

@Composable
internal fun MainNavigation(notesRepository: RoomNotesRepository) {
  val contentResolver = LocalContext.current.applicationContext.contentResolver
  val backStack = rememberNavBackStack(Main)
  val goBack: () -> Unit = { if (backStack.size > 1) backStack.removeLastOrNull() }

  NavDisplay(
    backStack = backStack,
    onBack = goBack,
    entryDecorators = listOf(
      rememberSaveableStateHolderNavEntryDecorator(),
      rememberViewModelStoreNavEntryDecorator(),
    ),
    entryProvider =
      entryProvider {
        entry<Main> {
          MainScreen(
            viewModel = viewModel { MainScreenViewModel(notesRepository, createSavedStateHandle()) },
            onOpenSettings = { if (backStack.lastOrNull() == Main) backStack.add(Settings) },
          )
        }
        entry<Settings> {
          SettingsScreen(
            onBack = goBack,
            onOpenGroups = { if (backStack.lastOrNull() == Settings) backStack.add(GroupSettings) },
            onOpenBackup = { if (backStack.lastOrNull() == Settings) backStack.add(BackupSettings) },
          )
        }
        entry<GroupSettings> {
          GroupSettingsScreen(viewModel = viewModel { GroupSettingsViewModel(notesRepository) }, onBack = goBack)
        }
        entry<BackupSettings> {
          BackupSettingsScreen(
            viewModel = viewModel {
              BackupSettingsViewModel(notesRepository, contentResolver, createSavedStateHandle())
            },
            onBack = goBack,
          )
        }
      },
  )
}
