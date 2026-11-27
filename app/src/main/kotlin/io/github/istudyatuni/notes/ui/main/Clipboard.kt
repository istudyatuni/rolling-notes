package io.github.istudyatuni.notes.ui.main

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import android.widget.Toast
import androidx.annotation.StringRes
import io.github.istudyatuni.notes.R

internal fun copyTextToClipboard(
  context: Context,
  label: String,
  text: String,
  @StringRes errorMessage: Int,
  sensitive: Boolean,
) {
  val clip = ClipData.newPlainText(label, text)
  if (sensitive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
    clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
  }
  val clipboard = context.getSystemService(ClipboardManager::class.java)
  val copied = try {
    checkNotNull(clipboard).setPrimaryClip(clip)
    true
  } catch (_: RuntimeException) {
    false
  }
  val message = when {
    !copied -> errorMessage
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU -> R.string.text_copied
    else -> return
  }
  Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
}
