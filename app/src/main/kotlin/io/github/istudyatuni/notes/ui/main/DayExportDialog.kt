package io.github.istudyatuni.notes.ui.main

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import io.github.istudyatuni.notes.R
import io.github.istudyatuni.notes.ui.displayName

@Composable
internal fun DayExportDialog(state: DayExportState, onDismiss: () -> Unit) {
  val context = LocalContext.current
  val title = stringResource(R.string.markdown_preview)
  val markdown = if (state is DayExportState.Ready) {
    val groupName = state.group.displayName()
    remember(state, groupName) { formatDayMarkdown(state.day, groupName, state.notes) }
  } else {
    null
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = {
      when {
        markdown != null -> Text(
          text = markdown,
          modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
          fontFamily = FontFamily.Monospace,
          style = MaterialTheme.typography.bodyMedium,
        )
        state == DayExportState.Loading -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
          CircularProgressIndicator()
        }
        else -> Text(stringResource(R.string.notes_load_error))
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
    },
    confirmButton = {
      if (markdown != null) {
        TextButton(onClick = { copyMarkdown(context, title, markdown) }) {
          Text(stringResource(R.string.copy_markdown))
        }
      }
    },
  )
}

private fun copyMarkdown(context: Context, label: String, markdown: String) {
  val clip = ClipData.newPlainText(label, markdown)
  clip.description.extras = PersistableBundle().apply {
    putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
  }
  val clipboard = context.getSystemService(ClipboardManager::class.java)
  val copied = try {
    checkNotNull(clipboard).setPrimaryClip(clip)
    true
  } catch (_: RuntimeException) {
    false
  }
  val message = when {
    !copied -> R.string.markdown_copy_error
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU -> R.string.markdown_copied
    else -> return
  }
  Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
}
