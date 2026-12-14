package io.github.istudyatuni.notes.ui.settings

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.istudyatuni.notes.R
import io.github.istudyatuni.notes.data.importBackup
import io.github.istudyatuni.notes.data.writeBackup
import io.github.istudyatuni.notes.data.RustNotesRepository
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.rolling_notes_ffi.BackupFormat

internal class BackupSettingsViewModel(
  private val repository: RustNotesRepository,
  private val contentResolver: ContentResolver,
  private val savedStateHandle: SavedStateHandle,
) : ViewModel() {
  private val busy = MutableStateFlow(false)
  val isBusy = busy.asStateFlow()
  val restoreFile = savedStateHandle.getStateFlow<Uri?>(RESTORE_FILE, null)

  private val messages = Channel<Int>(Channel.CONFLATED)
  val feedback = messages.receiveAsFlow()

  val attachments = repository.backupAttachments

  fun createBackup(uri: Uri, format: BackupFormat) {
    runBackupOperation(R.string.backup_create_error) {
      withContext(Dispatchers.IO) {
        val output = contentResolver.openOutputStream(uri, "wt") ?: throw IOException("Backup file unavailable")
        output.use { repository.writeBackup(it, format) }
      }
      messages.trySend(R.string.backup_created)
    }
  }

  fun chooseRestoreFile(uri: Uri) {
    runBackupOperation(R.string.backup_restore_error) {
      val name = withContext(Dispatchers.IO) {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
          val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
          if (column >= 0 && cursor.moveToFirst()) cursor.getString(column) else null
        }
      }
      if (name == null || name.substringAfterLast('.').lowercase() in setOf("json", "zip")) {
        savedStateHandle[RESTORE_FILE] = uri
      } else {
        messages.trySend(R.string.backup_json_required)
      }
    }
  }

  fun dismissRestore() {
    savedStateHandle.set<Uri?>(RESTORE_FILE, null)
  }

  fun restoreBackup() {
    val uri = restoreFile.value ?: return
    dismissRestore()
    runBackupOperation(R.string.backup_restore_error) {
      withContext(Dispatchers.IO) {
        val input = contentResolver.openInputStream(uri) ?: throw IOException("Backup file unavailable")
        input.use { repository.importBackup(it) }
      }
      messages.trySend(R.string.backup_restored)
    }
  }

  private fun runBackupOperation(@StringRes error: Int, operation: suspend () -> Unit) {
    if (busy.value) return
    busy.value = true
    viewModelScope.launch {
      try {
        operation()
      } catch (exception: CancellationException) {
        throw exception
      } catch (_: Exception) {
        messages.trySend(error)
      } finally {
        busy.value = false
      }
    }
  }
}

private const val RESTORE_FILE = "backup_restore_file"
