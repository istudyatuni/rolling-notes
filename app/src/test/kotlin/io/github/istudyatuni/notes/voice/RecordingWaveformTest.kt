package io.github.istudyatuni.notes.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RecordingWaveformTest {
  @Test
  fun averagesPeaksByTheirActiveDurationAcrossBarBoundaries() {
    val waveform = RecordingWaveform()
    waveform.add(63, 0)
    waveform.add(65, 32767)
    assertEquals(List(31) { 0 } + 128 + List(32) { 255 }, waveform.levels())
  }

  @Test
  fun distinguishesMissingSamplesFromAQuietShortRecording() {
    val waveform = RecordingWaveform()
    waveform.add(0, 32767)
    assertNull(waveform.levels())
    waveform.add(1, 0)
    assertEquals(List(64) { 0 }, waveform.levels())
  }
}
