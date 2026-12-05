package io.github.istudyatuni.notes.voice

import uniffi.rolling_notes_ffi.RecordingPeak
import uniffi.rolling_notes_ffi.recordingWaveform

internal const val WAVEFORM_SIZE = 64

internal class RecordingWaveform {
  private val peaks = mutableListOf<RecordingPeak>()

  fun add(intervalMs: Long, amplitude: Int) {
    peaks.add(RecordingPeak(intervalMs, amplitude))
  }

  fun levels(): ByteArray? = recordingWaveform(peaks)
}
