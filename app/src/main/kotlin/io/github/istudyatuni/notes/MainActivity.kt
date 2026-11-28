package io.github.istudyatuni.notes

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.istudyatuni.notes.ui.main.MainScreen
import io.github.istudyatuni.notes.ui.main.MainScreenViewModel
import io.github.istudyatuni.notes.ui.theme.RollingNotesTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
  private val notesRepository get() = (application as NotesApplication).notesRepository
  private val mainViewModel by viewModels<MainScreenViewModel> {
    viewModelFactory { initializer { MainScreenViewModel(notesRepository, createSavedStateHandle()) } }
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)

    enableEdgeToEdge()
    val shortcuts = GroupShortcuts(this)
    lifecycleScope.launch(Dispatchers.IO) {
      notesRepository.observeGroups().distinctUntilChanged()
        .onEach(shortcuts::sync)
        .catch { Log.w("GroupShortcuts", "Could not update pinned shortcuts", it) }
        .collect()
    }
    if (savedInstanceState == null) handleShortcut(intent)
    setContent {
      RollingNotesTheme {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
          MainScreen(
            viewModel = mainViewModel,
            onOpenSettings = { startActivity(Intent(this, SettingsActivity::class.java)) },
            onCreateWidget = { group ->
              lifecycleScope.launch {
                val requested = withContext(Dispatchers.IO) { shortcuts.requestPin(group) }
                if (!requested) {
                  Toast.makeText(this@MainActivity, R.string.group_shortcut_unavailable, Toast.LENGTH_SHORT).show()
                }
              }
            },
          )
        }
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    handleShortcut(intent)
  }

  private fun handleShortcut(intent: Intent) {
    GroupShortcuts.targetGroup(intent)?.let(mainViewModel::createFromShortcut)
  }
}
