package io.github.istudyatuni.notes.voice

import java.io.InputStream

internal data class AacConfig(val frequencyIndex: Int) {
  val sampleRate: Int get() = rates[frequencyIndex]
  // MPEG-4 AudioSpecificConfig for AAC-LC, one channel.
  val codecConfig: ByteArray get() = byteArrayOf(
    (0x10 or (frequencyIndex shr 1)).toByte(),
    (((frequencyIndex and 1) shl 7) or 8).toByte(),
  )

  fun timeUs(frame: Long): Long = frame * 1024 * 1_000_000 / sampleRate

  companion object {
    val rates = intArrayOf(96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350)
  }
}

// An unflushed or broken tail is expected after process death. Only hand complete frames to the muxer.
internal fun InputStream.readAdts(onFrame: (AacConfig, ByteArray, Int, Long) -> Unit): Long {
  val header = ByteArray(7)
  val payload = ByteArray(8191)
  var config: AacConfig? = null
  var frames = 0L
  while (readFully(header, 7)) {
    val flags = header[1].toInt() and 0xff
    val frequencyIndex = (header[2].toInt() shr 2) and 15
    val channels = ((header[2].toInt() and 1) shl 2) or ((header[3].toInt() shr 6) and 3)
    if (header[0] != (-1).toByte() || flags and 0xf6 != 0xf0 ||
      header[2].toInt() ushr 6 != 1 || frequencyIndex !in AacConfig.rates.indices ||
      channels != 1 || header[6].toInt() and 3 != 0) break
    val crcBytes = if (flags and 1 == 0) 2 else 0
    val size = (((header[3].toInt() and 3) shl 11) or ((header[4].toInt() and 255) shl 3) or
      ((header[5].toInt() shr 5) and 7)) - 7 - crcBytes
    if (size <= 0 || !readFully(payload, crcBytes) || !readFully(payload, size)) break
    val format = config ?: AacConfig(frequencyIndex).also { config = it }
    if (format.frequencyIndex != frequencyIndex) break
    onFrame(format, payload, size, format.timeUs(frames++))
  }
  return config?.timeUs(frames) ?: 0L
}

private fun InputStream.readFully(buffer: ByteArray, size: Int): Boolean {
  var count = 0
  while (count < size) {
    val read = read(buffer, count, size - count)
    if (read < 0) return false
    count += read
  }
  return true
}
