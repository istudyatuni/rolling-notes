package io.github.istudyatuni.notes.data

import io.github.istudyatuni.notes.voice.RecordingWaveform
import io.github.istudyatuni.notes.voice.VoiceFiles
import java.io.File
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import uniffi.rolling_notes_ffi.DraftWaveform
import uniffi.rolling_notes_ffi.DraftIntent as CoreDraftIntent
import uniffi.rolling_notes_ffi.VoiceDraft as CoreVoiceDraft

internal data class InterruptedRecording(val draft: VoiceDraft, val durationMs: Long, val reason: String?)

private fun CoreVoiceDraft.toVoiceDraft() = VoiceDraft(
  uuid, groupId, LocalDate.parse(day), parentId, OffsetDateTime.parse(createdAt), ZoneId.of(createdZoneId),
  when (intent) {
    CoreDraftIntent.RECORD -> DraftIntent.Record
    CoreDraftIntent.SAVE -> DraftIntent.Save
    CoreDraftIntent.DISCARD -> DraftIntent.Discard
  },
)

internal class VoiceStorage(private val session: StoreSession, val files: VoiceFiles) {
  suspend fun begin(draft: VoiceDraft): File = session.write {
    val created = NoteTimestamp(draft.createdAt, draft.createdZoneId).toStoreTimestamp()
    File(beginVoiceDraft(draft.uuid, draft.groupId, draft.day.toString(), draft.parentId, created).raw)
  }

  suspend fun mark(uuid: String, intent: DraftIntent) = session.write {
    val next = when (intent) {
      DraftIntent.Record -> CoreDraftIntent.RECORD
      DraftIntent.Save -> CoreDraftIntent.SAVE
      DraftIntent.Discard -> CoreDraftIntent.DISCARD
    }
    setVoiceIntent(uuid, next)
  }

  suspend fun recover(uuid: String? = null, waveform: RecordingWaveform? = null) = session.write {
    val samples = waveform?.levels()?.let { DraftWaveform(requireNotNull(uuid), it) }
    // A previous draft may have committed before recovery failed on a later one.
    // Publish the revision before propagating that error.
    runCatching { recoverVoiceDrafts(samples) }
  }.getOrThrow()?.let { InterruptedRecording(it.draft.toVoiceDraft(), it.durationMs, it.reason) }

  suspend fun drafts() = session.read { voiceDrafts().map { it.toVoiceDraft() } }

  suspend fun recordedMs(uuid: String) = session.read { files.recordedMs(uuid) }

  suspend fun collectOrphans() = session.read { collectOrphanAudio() }
}
