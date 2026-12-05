package io.github.istudyatuni.notes.data

import io.github.istudyatuni.notes.voice.RecordingWaveform
import io.github.istudyatuni.notes.voice.VoiceFiles
import java.io.File
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import uniffi.rolling_notes_ffi.DraftIntent as CoreDraftIntent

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

  suspend fun save(uuid: String, waveform: RecordingWaveform? = null) = session.write {
    val draft = voiceDrafts().firstOrNull { it.uuid == uuid } ?: return@write
    check(draft.intent == CoreDraftIntent.SAVE)
    val duration = files.prepare(uuid)
    val levels = waveform?.levels()?.let { samples -> ByteArray(samples.size) { samples[it].toByte() } }
    saveVoiceDraft(uuid, duration, levels)
    Unit
  }

  suspend fun discard(uuid: String) = session.write { discardVoiceDraft(uuid) }

  suspend fun drafts() = session.read {
    voiceDrafts().map { draft ->
      VoiceDraft(
        draft.uuid, draft.groupId, LocalDate.parse(draft.day), draft.parentId,
        OffsetDateTime.parse(draft.createdAt), ZoneId.of(draft.createdZoneId),
        when (draft.intent) {
          CoreDraftIntent.RECORD -> DraftIntent.Record
          CoreDraftIntent.SAVE -> DraftIntent.Save
          CoreDraftIntent.DISCARD -> DraftIntent.Discard
        },
      )
    }
  }

  suspend fun recordedMs(uuid: String) = session.read { files.recordedMs(uuid) }

  suspend fun collectOrphans() = session.read { collectOrphanAudio() }
}
