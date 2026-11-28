package io.github.istudyatuni.notes.voice

import kotlin.math.roundToInt

internal const val WAVEFORM_SIZE = 64

internal class RecordingWaveform {
  private data class Peak(val endMs: Long, val amplitude: Int)

  private val peaks = mutableListOf<Peak>()
  private var durationMs = 0L

  fun add(intervalMs: Long, amplitude: Int) {
    if (intervalMs <= 0) return
    durationMs += intervalMs
    peaks.add(Peak(durationMs, amplitude.coerceIn(0, Short.MAX_VALUE.toInt())))
  }

  fun levels(): List<Int>? {
    if (peaks.isEmpty()) return null
    // Split the active recording time evenly, including samples that straddle a bar boundary.
    val width = durationMs.toDouble() / WAVEFORM_SIZE
    var index = 0
    var time = 0.0
    return List(WAVEFORM_SIZE) { bar ->
      val end = durationMs * (bar + 1).toDouble() / WAVEFORM_SIZE
      var sum = 0.0
      while (time < end) {
        val peak = peaks[index]
        val next = minOf(end, peak.endMs.toDouble())
        sum += (next - time) * peak.amplitude
        time = next
        if (time == peak.endMs.toDouble()) index++
      }
      (sum / width * 255 / Short.MAX_VALUE).roundToInt()
    }
  }
}
