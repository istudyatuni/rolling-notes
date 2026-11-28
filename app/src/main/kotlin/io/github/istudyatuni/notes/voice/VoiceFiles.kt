package io.github.istudyatuni.notes.voice

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

internal class VoiceFiles(val directory: File) {
  fun file(uuid: String, extension: String): File {
    require(UUID.fromString(uuid).toString() == uuid)
    Files.createDirectories(directory.toPath())
    return File(directory, "$uuid.$extension")
  }

  fun recordedMs(uuid: String): Long {
    val raw = file(uuid, "adts")
    return if (raw.exists()) raw.inputStream().buffered().use { it.readAdts { _, _, _, _ -> } } / 1000 else 0
  }

  fun publish(uuid: String): Long {
    val finished = file(uuid, "m4a")
    if (finished.exists()) return audioDuration(finished)
    val temporary = file(uuid, "part")
    val muxer = MediaMuxer(temporary.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    var track = -1
    val info = MediaCodec.BufferInfo()
    val durationUs = try {
      val duration = file(uuid, "adts").inputStream().buffered().use { input ->
        input.readAdts { config, bytes, size, timeUs ->
          if (track == -1) {
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, config.sampleRate, 1)
            format.setByteBuffer("csd-0", ByteBuffer.wrap(config.codecConfig))
            track = muxer.addTrack(format)
            muxer.start()
          }
          info.set(0, size, timeUs, MediaCodec.BUFFER_FLAG_KEY_FRAME)
          muxer.writeSampleData(track, ByteBuffer.wrap(bytes, 0, size), info)
        }
      }
      if (track == -1) throw IOException("No complete AAC frames")
      info.set(0, 0, duration, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
      muxer.writeSampleData(track, ByteBuffer.allocate(0), info)
      muxer.stop()
      duration
    } finally {
      muxer.release()
    }
    audioDuration(temporary)
    Files.move(temporary.toPath(), finished.toPath(), StandardCopyOption.ATOMIC_MOVE)
    return durationUs / 1000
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
    require(rate in AacConfig.rates)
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
