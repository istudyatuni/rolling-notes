package io.github.istudyatuni.notes.voice

import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.nio.ByteBuffer
import java.nio.file.Files
import java.util.UUID
import uniffi.rolling_notes_ffi.adtsDurationMs
import uniffi.rolling_notes_ffi.muxAdtsToM4a

private val aacSampleRates = intArrayOf(96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350)

internal class VoiceFiles(val directory: File) {
  fun file(uuid: String, extension: String): File {
    require(UUID.fromString(uuid).toString() == uuid)
    Files.createDirectories(directory.toPath())
    return File(directory, "$uuid.$extension")
  }

  fun recordedMs(uuid: String): Long = adtsDurationMs(file(uuid, "adts").path)

  // Rust publishes the validated .part and commits its attachment to the note.
  fun prepare(uuid: String): Long {
    val finished = file(uuid, "m4a")
    if (finished.exists()) return audioDuration(finished)
    val temporary = file(uuid, "part")
    val duration = muxAdtsToM4a(file(uuid, "adts").path, temporary.path)
    check(audioDuration(temporary) == duration) { "Prepared recording duration differs from capture" }
    return duration
  }
}

// Read all samples before accepting an imported recording. Metadata alone can survive a truncated payload.
internal fun audioDuration(file: File): Long {
  val extractor = MediaExtractor()
  try {
    extractor.setDataSource(file.path)
    require(extractor.trackCount == 1)
    val format = extractor.getTrackFormat(0)
    require(format.getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_AUDIO_AAC)
    require(format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) == 1)
    val config = requireNotNull(format.getByteBuffer("csd-0"))
    require((config.get(0).toInt() and 255) shr 3 == 2)
    val rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
    require(rate in aacSampleRates)
    extractor.selectTrack(0)
    val buffer = ByteBuffer.allocate(8192)
    var count = 0L
    while (extractor.sampleTime >= 0) {
      val size = extractor.sampleSize
      require(size in 1L..buffer.capacity().toLong() && extractor.readSampleData(buffer, 0).toLong() == size)
      count++
      if (!extractor.advance()) break
    }
    require(count > 0)
    val us = count * 1024 * 1_000_000 / rate
    require(kotlin.math.abs(us - format.getLong(MediaFormat.KEY_DURATION)) <= 1024_000_000L / rate + 1000)
    return us / 1000
  } finally {
    extractor.release()
  }
}
