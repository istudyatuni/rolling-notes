package io.github.istudyatuni.notes.voice

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

// A complete 44.1 kHz mono AAC-LC silence access unit with its ADTS header.
internal fun File.writeSilentAdts(frames: Int, truncatedTail: Boolean = false) {
  val frame = byteArrayOf(-1, -15, 0x50, 0x40, 1, 0x7f, -4, 1, 0x18, 0x20, 7)
  outputStream().buffered().use { out ->
    repeat(frames) { out.write(frame) }
    if (truncatedTail) out.write(frame, 0, frame.size - 1)
  }
}

internal fun VoiceFiles.publishFixture(uuid: String): Long {
  val duration = prepare(uuid)
  Files.move(file(uuid, "part").toPath(), file(uuid, "m4a").toPath(), StandardCopyOption.ATOMIC_MOVE)
  return duration
}
