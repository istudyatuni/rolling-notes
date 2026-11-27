package io.github.istudyatuni.notes

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.istudyatuni.notes.ui.main.MainScreen
import io.github.istudyatuni.notes.ui.main.MainScreenViewModel
import io.github.istudyatuni.notes.ui.theme.RollingNotesTheme

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)

    enableEdgeToEdge()
    val notesRepository = (application as NotesApplication).notesRepository
    setContent {
      RollingNotesTheme {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
          MainScreen(
            viewModel = viewModel { MainScreenViewModel(notesRepository, createSavedStateHandle()) },
            onOpenSettings = { startActivity(Intent(this, SettingsActivity::class.java)) },
          )
        }
      }
    }
  }
}
