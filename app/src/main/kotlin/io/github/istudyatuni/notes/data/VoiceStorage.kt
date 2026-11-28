package io.github.istudyatuni.notes.data

import androidx.room.withTransaction
import io.github.istudyatuni.notes.voice.RecordingWaveform
import io.github.istudyatuni.notes.voice.VoiceFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class VoiceStorage(private val database: NotesDatabase, val files: VoiceFiles) {
  private val dao = database.notesDao()
  // Serializes publishing, imports, exports and garbage collection across both activities and the service.
  private val lock = Mutex()
  suspend fun <T> exclusive(block: suspend () -> T): T = withContext(Dispatchers.IO) { lock.withLock { block() } }

  suspend fun begin(draft: VoiceDraft) = exclusive {
    database.withTransaction {
      check(dao.drafts().isEmpty())
      draft.parentId?.let { check(dao.findNote(it)?.groupId == draft.groupId) }
      dao.insertDraft(draft)
    }
  }

  suspend fun mark(uuid: String, intent: DraftIntent) {
    check(dao.setDraftIntent(uuid, intent) == 1)
  }

  suspend fun save(uuid: String, waveform: RecordingWaveform? = null) = exclusive {
    val draft = dao.drafts().firstOrNull { it.uuid == uuid } ?: return@exclusive
    check(draft.intent == DraftIntent.Save)
    val duration = files.publish(uuid)
    val levels = waveform?.levels()
    database.withTransaction {
      val parent = draft.parentId
      val order = if (parent == null) dao.maxRootOrder(draft.groupId, draft.day) else dao.maxChildOrder(parent)
      val id = dao.insertNote(Note(
        text = "", createdAt = draft.createdAt, createdZoneId = draft.createdZoneId,
        groupId = draft.groupId.takeIf { parent == null }, day = draft.day.takeIf { parent == null },
        parentId = parent, sortOrder = (order ?: 0) + 1,
      ))
      dao.insertAudio(VoiceAttachment(uuid, id, duration, levels))
      dao.deleteDraft(uuid)
    }
    files.file(uuid, "adts").delete()
  }

  suspend fun discard(uuid: String) = exclusive {
    // Persist rejection before touching files, so recovery never offers this draft again.
    dao.setDraftIntent(uuid, DraftIntent.Discard)
    dao.deleteDraft(uuid)
    collectOrphans()
  }

  suspend fun drafts() = dao.drafts()

  // Caller holds the lock. A live recorder only writes files owned by its committed draft.
  suspend fun collectOrphans() {
    val keep = database.withTransaction {
      val drafts = dao.drafts().map { it.uuid }.toSet()
      val audio = dao.listAudio().map { it.uuid }.toSet()
      drafts to audio
    }
    for (file in files.directory.listFiles().orEmpty()) {
      if (file.nameWithoutExtension in keep.first) continue
      if (file.extension == "m4a" && file.nameWithoutExtension in keep.second) continue
      if (file.extension in setOf("adts", "part", "m4a", "zip")) file.delete()
    }
  }
}
