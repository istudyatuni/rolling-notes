package io.github.istudyatuni.notes

import android.app.Application
import io.github.istudyatuni.notes.data.NotesDatabase
import io.github.istudyatuni.notes.data.NotesRepository
import io.github.istudyatuni.notes.data.RoomNotesRepository

class NotesApplication : Application() {
  val notesRepository: NotesRepository by lazy {
    RoomNotesRepository(NotesDatabase.open(this), getSharedPreferences("notes_preferences", MODE_PRIVATE))
  }
}
