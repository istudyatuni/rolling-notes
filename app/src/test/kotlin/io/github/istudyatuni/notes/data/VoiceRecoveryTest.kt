package io.github.istudyatuni.notes.data

import io.github.istudyatuni.notes.voice.RecordingWaveform
import io.github.istudyatuni.notes.voice.VoiceFiles
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import uniffi.rolling_notes_ffi.NotesStore

class VoiceRecoveryTest {
  @get:Rule val folder = TemporaryFolder()

  @Test fun reopenedDraftReturnsToAndroidAndSavesThroughTheSameRecoveryCall() = runBlocking {
    val files = VoiceFiles(folder.newFolder("audio"))
    val database = folder.root.resolve("notes.db")
    val open = { NotesStore(database.path, files.directory.path) }
    val created = OffsetDateTime.parse("2026-11-26T12:01:00Z")
    val draft = VoiceDraft(UUID.randomUUID().toString(), 1, created.toLocalDate(), null, created, ZoneId.of("UTC"))
    val frame = byteArrayOf(-1, -15, 0x50, 0x40, 1, 0x7f, -4, 1, 0x18, 0x20, 7)
    StoreSession(open).use { session ->
      VoiceStorage(session, files).begin(draft).writeBytes(frame + frame.copyOf(5))
    }

    StoreSession(open).use { session ->
      val storage = VoiceStorage(session, files)
      assertEquals(InterruptedRecording(draft, 23, null), storage.recover())
      storage.mark(draft.uuid, DraftIntent.Save)
      val waveform = RecordingWaveform().apply { add(23, 32767) }
      assertNull(storage.recover(draft.uuid, waveform))
      assertNull(storage.recover())
      val audio = session.read { requireNotNull(notes(1, null).single().note.audio) }
      assertEquals(draft.uuid, audio.uuid)
      assertArrayEquals(ByteArray(64) { -1 }, audio.waveform)
    }
  }
}
