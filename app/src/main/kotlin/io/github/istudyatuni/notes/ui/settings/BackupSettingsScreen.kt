package io.github.istudyatuni.notes.ui.settings

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.istudyatuni.notes.R
import io.github.istudyatuni.notes.UpdateSettingsToolbar
import io.github.istudyatuni.notes.ui.ExportSwitch
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.flow.collectLatest
import uniffi.rolling_notes_ffi.BackupFormat

@Composable
internal fun BackupSettingsScreen(viewModel: BackupSettingsViewModel, onBack: () -> Unit) {
  val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
  val restoreFile by viewModel.restoreFile.collectAsStateWithLifecycle()
  val attachments by viewModel.attachments.collectAsStateWithLifecycle(initialValue = null)
  var showCreate by rememberSaveable { mutableStateOf(false) }
  var pendingFormat by rememberSaveable { mutableStateOf<BackupFormat?>(null) }
  val onCreated: (Uri?) -> Unit = { uri ->
    val format = pendingFormat
    pendingFormat = null
    if (uri != null && format != null) viewModel.createBackup(uri, format)
  }
  val createJson = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json"), onCreated)
  val createZip = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip"), onCreated)
  val openDocument = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
    it?.let(viewModel::chooseRestoreFile)
  }
  val snackbarHost = remember { SnackbarHostState() }
  val context = LocalContext.current
  LaunchedEffect(viewModel, context) {
    viewModel.feedback.collectLatest { snackbarHost.showSnackbar(context.getString(it)) }
  }
  BackHandler(enabled = isBusy) {}
  UpdateSettingsToolbar(R.string.backup_settings, onBack, backEnabled = !isBusy)

  Scaffold(
    contentWindowInsets = WindowInsets(0, 0, 0, 0),
    snackbarHost = { SnackbarHost(snackbarHost) },
  ) { padding ->
    Column(
      modifier = Modifier.fillMaxSize().padding(padding)
        .verticalScroll(rememberScrollState()).padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Button(
        onClick = { showCreate = true },
        enabled = !isBusy && attachments != null,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text(stringResource(R.string.backup_create))
      }
      OutlinedButton(
        // Document providers may report any MIME type for a backup.
        onClick = { openDocument.launch(arrayOf("*/*")) },
        enabled = !isBusy,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text(stringResource(R.string.backup_restore))
      }
      if (isBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
    }
  }

  if (showCreate) {
    var includeArticles by rememberSaveable { mutableStateOf(true) }
    AlertDialog(
      onDismissRequest = { showCreate = false },
      title = { Text(stringResource(R.string.backup_create)) },
      text = {
        ExportSwitch(stringResource(R.string.backup_include_articles), includeArticles) { includeArticles = it }
      },
      confirmButton = {
        TextButton(
          enabled = attachments != null,
          onClick = {
            val format = attachments?.format(includeArticles) ?: return@TextButton
            showCreate = false
            pendingFormat = format
            val name = "rolling-notes-backup-${LocalDateTime.now().format(backupFileDateFormat)}"
            if (format == BackupFormat.JSON) createJson.launch("$name.json") else createZip.launch("$name.zip")
          },
        ) { Text(stringResource(R.string.backup_continue)) }
      },
      dismissButton = {
        TextButton(onClick = { showCreate = false }) { Text(stringResource(R.string.cancel)) }
      },
    )
  }

  if (restoreFile != null) {
    AlertDialog(
      onDismissRequest = viewModel::dismissRestore,
      title = { Text(stringResource(R.string.backup_restore_title)) },
      text = { Text(stringResource(R.string.backup_restore_confirmation)) },
      confirmButton = {
        TextButton(onClick = viewModel::restoreBackup) { Text(stringResource(R.string.backup_restore)) }
      },
      dismissButton = {
        TextButton(onClick = viewModel::dismissRestore) { Text(stringResource(R.string.cancel)) }
      },
    )
  }
}

private val backupFileDateFormat = DateTimeFormatter.ofPattern("uuuu-MM-dd_HH-mm-ss", Locale.ROOT)
