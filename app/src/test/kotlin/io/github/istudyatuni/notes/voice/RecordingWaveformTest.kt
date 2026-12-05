package io.github.istudyatuni.notes.voice

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RecordingWaveformTest {
  @Test
  fun averagesPeaksByTheirActiveDurationAcrossBarBoundaries() {
    val waveform = RecordingWaveform()
    waveform.add(63, 0)
    waveform.add(65, 32767)
    val expected = ByteArray(31) + 128.toByte() + ByteArray(32) { 255.toByte() }
    assertArrayEquals(expected, waveform.levels())
  }

  @Test
  fun distinguishesMissingSamplesFromAQuietShortRecording() {
    val waveform = RecordingWaveform()
    waveform.add(0, 32767)
    assertNull(waveform.levels())
    waveform.add(1, 0)
    assertArrayEquals(ByteArray(64), waveform.levels())
  }
}
