package io.github.istudyatuni.notes

import android.app.Application
import io.github.istudyatuni.notes.data.NotesDatabase
import io.github.istudyatuni.notes.data.RoomNotesRepository
import io.github.istudyatuni.notes.data.VoiceStorage
import io.github.istudyatuni.notes.voice.RecordingController
import io.github.istudyatuni.notes.voice.VoiceFiles
import java.io.File

class NotesApplication : Application() {
  private val database by lazy { NotesDatabase.open(this) }
  internal val voice by lazy { VoiceStorage(database, VoiceFiles(File(filesDir, "audio"))) }
  internal val recording by lazy { RecordingController(this, voice) }
  internal val notesRepository by lazy {
    RoomNotesRepository(database, getSharedPreferences("notes_preferences", MODE_PRIVATE), voice)
  }
}
