package io.github.istudyatuni.notes.voice

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.content.FileProvider
import io.github.istudyatuni.notes.NotesApplication
import io.github.istudyatuni.notes.R
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

class AudioShareProvider : FileProvider()

private val audioFileDateFormat = DateTimeFormatter.ofPattern("uuuu-MM-dd-HH-ss", Locale.ROOT)

internal fun shareAudio(context: Context, uuid: String, createdAt: OffsetDateTime) {
  try {
    val files = (context.applicationContext as NotesApplication).voice.files
    val file = files.file(uuid, "m4a")
    check(file.isFile) { "Recording is missing" }
    val displayName = "${createdAt.format(audioFileDateFormat)}.${file.extension}"
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.audio", file, displayName)
    val send = Intent(Intent.ACTION_SEND).apply {
      type = "audio/mp4"
      putExtra(Intent.EXTRA_STREAM, uri)
      clipData = ClipData.newRawUri(displayName, uri)
      addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, null))
  } catch (_: Exception) {
    Toast.makeText(context, R.string.share_audio_error, Toast.LENGTH_SHORT).show()
  }
}
