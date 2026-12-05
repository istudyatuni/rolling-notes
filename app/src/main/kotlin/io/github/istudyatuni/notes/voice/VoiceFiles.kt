package io.github.istudyatuni.notes.voice

import java.io.File
import java.nio.file.Files
import java.util.UUID
import uniffi.rolling_notes_ffi.adtsDurationMs

internal class VoiceFiles(val directory: File) {
  fun file(uuid: String, extension: String): File {
    require(UUID.fromString(uuid).toString() == uuid)
    Files.createDirectories(directory.toPath())
    return File(directory, "$uuid.$extension")
  }

  fun recordedMs(uuid: String): Long = adtsDurationMs(file(uuid, "adts").path)
}
