package io.github.istudyatuni.notes

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.annotation.IdRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.fragment.app.Fragment
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.istudyatuni.notes.ui.settings.BackupSettingsScreen
import io.github.istudyatuni.notes.ui.settings.BackupSettingsViewModel
import io.github.istudyatuni.notes.ui.settings.GroupSettingsScreen
import io.github.istudyatuni.notes.ui.settings.GroupSettingsViewModel
import io.github.istudyatuni.notes.ui.settings.SettingsScreen
import io.github.istudyatuni.notes.ui.theme.RollingNotesTheme

class SettingsRootFragment : Fragment() {
  override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
    val activity = requireActivity() as SettingsActivity
    return settingsContent(R.id.settings_root_body) {
      SettingsScreen(
        onBack = activity::closeSettings,
        onOpenGroups = { activity.openSection(GroupSettingsFragment::class.java) },
        onOpenBackup = { activity.openSection(BackupSettingsFragment::class.java) },
      )
    }
  }
}

class GroupSettingsFragment : Fragment() {
  override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
    val activity = requireActivity() as SettingsActivity
    val repository = (activity.application as NotesApplication).notesRepository
    return settingsContent(R.id.settings_group_body) {
      GroupSettingsScreen(
        viewModel = viewModel { GroupSettingsViewModel(repository) },
        onBack = activity::closeSection,
      )
    }
  }
}

class BackupSettingsFragment : Fragment() {
  override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
    val activity = requireActivity() as SettingsActivity
    val application = activity.application as NotesApplication
    return settingsContent(R.id.settings_backup_body) {
      BackupSettingsScreen(
        viewModel = viewModel {
          BackupSettingsViewModel(application.notesRepository, application.contentResolver, createSavedStateHandle())
        },
        onBack = activity::closeSection,
      )
    }
  }
}

private fun Fragment.settingsContent(@IdRes viewId: Int, content: @Composable () -> Unit): ComposeView =
  ComposeView(requireContext()).apply {
    id = viewId
    setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
    setContent {
      RollingNotesTheme {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
          Box(
            Modifier.fillMaxSize()
              .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)),
          ) {
            content()
          }
        }
      }
    }
  }
