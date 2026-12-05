package io.github.istudyatuni.notes.voice

import java.io.File
import java.nio.file.Files
import java.util.UUID
import uniffi.rolling_notes_ffi.adtsDurationMs
import uniffi.rolling_notes_ffi.muxAdtsToM4a

internal class VoiceFiles(val directory: File) {
  fun file(uuid: String, extension: String): File {
    require(UUID.fromString(uuid).toString() == uuid)
    Files.createDirectories(directory.toPath())
    return File(directory, "$uuid.$extension")
  }

  fun recordedMs(uuid: String): Long = adtsDurationMs(file(uuid, "adts").path)

  fun prepare(uuid: String): Long = muxAdtsToM4a(file(uuid, "adts").path, file(uuid, "part").path)
}
