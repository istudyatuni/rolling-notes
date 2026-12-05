package io.github.istudyatuni.notes.voice

import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import uniffi.rolling_notes_ffi.m4aDurationMs
import uniffi.rolling_notes_ffi.muxAdtsToM4a

class AdtsTest {
  @get:Rule val folder = TemporaryFolder()

  private val frame = byteArrayOf(-1, -15, 0x50, 0x40, 1, 0x7f, -4, 1, 0x18, 0x20, 7)

  @Test
  fun recoveredDurationMatchesMuxedDurationAcrossEveryPossibleTailCut() {
    val files = VoiceFiles(folder.root)
    val uuid = UUID.randomUUID().toString()
    val raw = files.file(uuid, "adts")
    val prepared = files.file(uuid, "part")
    assertEquals(0L, files.recordedMs(uuid))
    for (length in 0..frame.size) {
      raw.writeBytes(frame + frame.copyOf(length))
      val expected = if (length == frame.size) 46L else 23L
      assertEquals(expected, files.recordedMs(uuid))
      assertEquals(expected, muxAdtsToM4a(raw.path, prepared.path))
      assertEquals(expected, m4aDurationMs(prepared.path))
    }
  }
}
