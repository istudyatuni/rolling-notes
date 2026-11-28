package io.github.istudyatuni.notes.ui.settings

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
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.istudyatuni.notes.R
import io.github.istudyatuni.notes.UpdateSettingsToolbar
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.flow.collectLatest

@Composable
internal fun BackupSettingsScreen(viewModel: BackupSettingsViewModel, onBack: () -> Unit) {
  val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
  val restoreFile by viewModel.restoreFile.collectAsStateWithLifecycle()
  val hasAudio by viewModel.hasAudio.collectAsStateWithLifecycle(initialValue = null)
  val createJson = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) {
    it?.let { uri -> viewModel.createBackup(uri, zipped = false) }
  }
  val createZip = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) {
    it?.let { uri -> viewModel.createBackup(uri, zipped = true) }
  }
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
        onClick = {
          val dateTime = LocalDateTime.now().format(backupFileDateFormat)
          val name = "rolling-notes-backup-$dateTime"
          if (hasAudio == true) createZip.launch("$name.zip") else createJson.launch("$name.json")
        },
        enabled = !isBusy && hasAudio != null,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text(stringResource(R.string.backup_create))
      }
      OutlinedButton(
        // Document providers may report any MIME type for a .json file.
        onClick = { openDocument.launch(arrayOf("*/*")) },
        enabled = !isBusy,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text(stringResource(R.string.backup_restore))
      }
      if (isBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
    }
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
