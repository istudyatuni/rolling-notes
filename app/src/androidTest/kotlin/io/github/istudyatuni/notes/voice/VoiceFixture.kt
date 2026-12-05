package io.github.istudyatuni.notes.voice

import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import uniffi.rolling_notes_ffi.muxAdtsToM4a

private val silentAacFrame = byteArrayOf(1, 0x18, 0x20, 7)

// A complete 44.1 kHz mono AAC-LC silence access unit with its ADTS header.
internal fun File.writeSilentAdts(frames: Int, truncatedTail: Boolean = false) {
  val frame = byteArrayOf(-1, -15, 0x50, 0x40, 1, 0x7f, -4) + silentAacFrame
  outputStream().buffered().use { out ->
    repeat(frames) { out.write(frame) }
    if (truncatedTail) out.write(frame, 0, frame.size - 1)
  }
}

// Produce the M4A layout used by Android releases that saved recordings via MediaMuxer.
internal fun File.writeLegacyM4a(frames: Int) {
  val muxer = MediaMuxer(path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
  try {
    val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, 44100, 1)
    format.setByteBuffer("csd-0", ByteBuffer.wrap(byteArrayOf(0x12, 8)))
    val track = muxer.addTrack(format)
    muxer.start()
    val packet = ByteBuffer.wrap(silentAacFrame)
    val info = MediaCodec.BufferInfo()
    fun timestampUs(index: Int) = index * 1024_000_000L / 44100
    repeat(frames) { index ->
      info.set(0, silentAacFrame.size, timestampUs(index), MediaCodec.BUFFER_FLAG_KEY_FRAME)
      muxer.writeSampleData(track, packet, info)
    }
    info.set(0, 0, timestampUs(frames), MediaCodec.BUFFER_FLAG_END_OF_STREAM)
    muxer.writeSampleData(track, ByteBuffer.allocate(0), info)
    muxer.stop()
  } finally {
    muxer.release()
  }
}

internal fun VoiceFiles.publishFixture(uuid: String): Long {
  val prepared = file(uuid, "part")
  val duration = muxAdtsToM4a(file(uuid, "adts").path, prepared.path)
  Files.move(prepared.toPath(), file(uuid, "m4a").toPath(), StandardCopyOption.ATOMIC_MOVE)
  return duration
}
