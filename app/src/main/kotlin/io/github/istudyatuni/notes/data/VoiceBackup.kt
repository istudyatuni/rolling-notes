package io.github.istudyatuni.notes.data

import io.github.istudyatuni.notes.voice.audioDuration
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.time.DateTimeException
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uniffi.rolling_notes_ffi.MediaValidator

private object AndroidMediaValidator : MediaValidator {
  override fun isValidZone(zoneId: String): Boolean = try {
    ZoneId.of(zoneId)
    true
  } catch (_: DateTimeException) {
    false
  }

  override fun audioDurationMs(path: String): Long? = try {
    audioDuration(File(path))
  } catch (_: Exception) {
    null
  }
}

// Document providers can supply a pipe. Keep the local copy until Rust or the provider has finished reading it.
private suspend fun <T> withBackupFile(block: suspend (File) -> T): T = withContext(Dispatchers.IO) {
  val file = File.createTempFile("rolling-notes-backup-", ".tmp")
  try {
    block(file)
  } finally {
    file.delete()
  }
}

internal suspend fun RustNotesRepository.writeBackup(output: OutputStream, zipped: Boolean) = withBackupFile { file ->
  session.read { exportBackup(file.absolutePath, zipped) }
  file.inputStream().use { it.copyTo(output) }
  output.flush()
}

internal suspend fun RustNotesRepository.importBackup(source: InputStream) = withBackupFile { file ->
  file.outputStream().use { source.copyTo(it) }
  session.write { importBackup(file.absolutePath, AndroidMediaValidator) }
}
