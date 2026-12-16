package io.github.istudyatuni.notes

import android.app.Application
import android.widget.Toast
import io.github.istudyatuni.notes.article.ArticleCache
import io.github.istudyatuni.notes.data.RustNotesRepository
import io.github.istudyatuni.notes.data.StoreSession
import io.github.istudyatuni.notes.data.VoiceStorage
import io.github.istudyatuni.notes.voice.RecordingController
import io.github.istudyatuni.notes.voice.VoiceFiles
import java.io.File
import java.nio.file.Files
import uniffi.rolling_notes_ffi.NotesStore

class NotesApplication : Application() {
  // Only user-created archives can include articles. Keep them out of Android Auto Backup.
  private val articleDirectory by lazy { File(noBackupFilesDir, "articles") }
  private val audioFiles by lazy { VoiceFiles(File(filesDir, "audio")) }
  private val session = StoreSession {
    val database = getDatabasePath("notes.db")
    Files.createDirectories(database.parentFile!!.toPath())
    NotesStore(database.absolutePath, audioFiles.directory.absolutePath).apply {
      attachArticles(articleDirectory.absolutePath)
      File(articleDirectory, "staging").deleteRecursively()
    }
  }
  internal val articles by lazy {
    ArticleCache(session, articleDirectory, settings = notesRepository.articleSettings) {
      Toast.makeText(this, it, Toast.LENGTH_SHORT).show()
    }
  }
  internal val voice by lazy { VoiceStorage(session, audioFiles) }
  internal val recording by lazy { RecordingController(this, voice) }
  internal val notesRepository by lazy {
    RustNotesRepository(session, getSharedPreferences("notes_preferences", MODE_PRIVATE), voice)
  }
}
