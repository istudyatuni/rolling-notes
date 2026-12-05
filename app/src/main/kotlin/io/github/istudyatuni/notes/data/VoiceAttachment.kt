package io.github.istudyatuni.notes.data

import io.github.istudyatuni.notes.voice.WAVEFORM_SIZE
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.Locale

data class VoiceAttachment(
  val uuid: String,
  val noteId: Long,
  val durationMs: Long,
  val waveform: List<Int>? = null,
) {
  init {
    require(waveform == null || (waveform.size == WAVEFORM_SIZE && waveform.all { it in 0..255 }))
  }
}

internal data class VoiceDraft(
  val uuid: String,
  val groupId: Long,
  val day: LocalDate,
  val parentId: Long?,
  val createdAt: OffsetDateTime,
  val createdZoneId: ZoneId,
  val intent: DraftIntent = DraftIntent.Record,
)

internal enum class DraftIntent { Record, Save, Discard }

internal fun durationLabel(ms: Long): String = String.format(Locale.ROOT, "%02d:%02d", ms / 60000, ms / 1000 % 60)
