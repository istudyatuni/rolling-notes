package io.github.istudyatuni.notes.data

import io.github.istudyatuni.notes.voice.audioDuration
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.CheckedInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

internal suspend fun RoomNotesRepository.writeBackup(output: OutputStream, zipped: Boolean) = voice.exclusive {
  val backup = createBackup()
  if (!zipped) {
    check(backup.audio.isEmpty())
    backup.writeTo(output)
  } else {
    ZipOutputStream(output.buffered()).use { zip ->
      zip.putNextEntry(ZipEntry("notes.json"))
      backup.writeTo(zip)
      zip.closeEntry()
      for (audio in backup.audio) {
        zip.putNextEntry(ZipEntry("audio/${audio.uuid}.m4a"))
        voice.files.file(audio.uuid, "m4a").inputStream().use { it.copyTo(zip) }
        zip.closeEntry()
      }
    }
  }
}

internal suspend fun RoomNotesRepository.importBackup(source: InputStream) = voice.exclusive {
  val input = source.buffered()
  input.mark(4)
  val zipped = input.read() == 'P'.code && input.read() == 'K'.code
  input.reset()
  try {
    val backup = if (zipped) {
      // ZipFile checks the central directory. ZipInputStream alone accepts archives cut off after the last entry.
      val archive = voice.files.file(UUID.randomUUID().toString(), "zip")
      archive.outputStream().use { input.copyTo(it) }
      ZipFile(archive).use { zip -> stageArchive(zip) }
    } else {
      NotesBackup.readFrom(input).also { require(it.audio.isEmpty()) }
    }
    restoreBackup(backup)
  } finally {
    voice.collectOrphans()
  }
}

private fun RoomNotesRepository.stageArchive(zip: ZipFile): NotesBackup {
  val entries = zip.entries().asSequence().toList()
  val manifest = entries.single { it.name == "notes.json" }
  val backup = zip.readVerified(manifest) { NotesBackup.readFrom(it) }
  val attachments = backup.audio.associateBy { "audio/${it.uuid}.m4a" }
  require(attachments.size == backup.audio.size && backup.audio.distinctBy { it.noteId }.size == attachments.size)
  val names = entries.filterNot { it === manifest || (it.isDirectory && it.name == "audio/") }.map { it.name }
  require(names.size == attachments.size && names.toSet() == attachments.keys)
  return backup.copy(audio = backup.audio.map { audio ->
    require(UUID.fromString(audio.uuid).toString() == audio.uuid)
    val uuid = UUID.randomUUID().toString()
    val file = voice.files.file(uuid, "m4a")
    zip.readVerified(zip.getEntry("audio/${audio.uuid}.m4a")) { input ->
      file.outputStream().use { input.copyTo(it) }
    }
    require(audioDuration(file) == audio.durationMs)
    audio.copy(uuid = uuid)
  })
}

private fun <T> ZipFile.readVerified(entry: ZipEntry, read: (InputStream) -> T): T {
  val checksum = CRC32()
  return CheckedInputStream(getInputStream(entry), checksum).use { input ->
    val result = read(input)
    require(input.read() == -1 && checksum.value == entry.crc) { "Damaged ZIP entry" }
    result
  }
}
