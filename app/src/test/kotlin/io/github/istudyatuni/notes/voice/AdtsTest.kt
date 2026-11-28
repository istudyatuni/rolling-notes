package io.github.istudyatuni.notes.voice

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class AdtsTest {
  private val frame = byteArrayOf(-1, -15, 0x50, 0x40, 1, 0x7f, -4, 1, 0x18, 0x20, 7)

  @Test
  fun recoversOnlyWholeFramesAcrossEveryPossibleTailCut() {
    for (length in 0..frame.size) {
      val times = mutableListOf<Long>()
      val duration = (frame + frame.copyOf(length)).inputStream().readAdts { config, bytes, size, time ->
        assertEquals(44100, config.sampleRate)
        assertArrayEquals(byteArrayOf(0x12, 8), config.codecConfig)
        assertArrayEquals(frame.copyOfRange(7, 11), bytes.copyOf(size))
        times.add(time)
      }
      val complete = length == frame.size
      assertEquals(if (complete) listOf(0L, 23219L) else listOf(0L), times)
      assertEquals(if (complete) 46439L else 23219L, duration)
    }
  }

  @Test
  fun handlesCrcAndRejectsIncompleteOrUnsupportedFirstFrames() {
    val crcFrame = byteArrayOf(-1, -16, 0x50, 0x40, 1, -65, -4, 0, 0) + frame.copyOfRange(7, 11)
    assertEquals(23219L, crcFrame.inputStream().readAdts { _, bytes, size, _ ->
      assertArrayEquals(frame.copyOfRange(7, 11), bytes.copyOf(size))
    })
    val invalid = listOf(frame.copyOf(0), frame.copyOf(6), frame.copyOf(10),
      frame.copyOf().apply { this[2] = 0x7c }, frame.copyOf().apply { this[3] = -128 })
    invalid.forEach { input -> assertEquals(0L, input.inputStream().readAdts { _, _, _, _ -> error("Invalid frame") }) }
  }
}
