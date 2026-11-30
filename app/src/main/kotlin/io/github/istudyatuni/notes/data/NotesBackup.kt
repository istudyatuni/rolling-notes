package io.github.istudyatuni.notes.data

import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream

@Serializable
internal data class NotesBackup(
  val version: Int,
  val groups: List<BackupGroup>,
  val notes: List<BackupNote>,
  val audio: List<VoiceAttachment> = emptyList(),
) {
  @OptIn(ExperimentalSerializationApi::class)
  fun writeTo(output: OutputStream) = json.encodeToStream(this, output)

  companion object {
    const val CURRENT_VERSION = 1
    private val json = Json { explicitNulls = false }

    @OptIn(ExperimentalSerializationApi::class)
    fun readFrom(input: InputStream): NotesBackup = json.decodeFromStream(input)
  }
}

@Serializable
internal data class BackupGroup(
  val id: Long,
  val name: String?,
  val iconKey: String,
  val sortOrder: Long,
) {
  constructor(group: Group) : this(group.id, group.name, group.iconKey, group.sortOrder)

  fun toGroup() = Group(id, name, iconKey, sortOrder)
}

@Serializable
internal data class BackupNote(
  val id: Long,
  val text: String,
  val createdAt: String,
  val createdZoneId: String,
  val updatedAt: String?,
  val updatedZoneId: String?,
  val groupId: Long?,
  val parentId: Long?,
  val day: String?,
  val sortOrder: Long,
) {
  constructor(note: Note) : this(
    id = note.id,
    text = note.text,
    createdAt = note.createdAt.toString(),
    createdZoneId = note.createdZoneId.id,
    updatedAt = note.updatedAt?.toString(),
    updatedZoneId = note.updatedZoneId?.id,
    groupId = note.groupId,
    parentId = note.parentId,
    day = note.day?.toString(),
    sortOrder = note.sortOrder,
  )

  fun toNote() = Note(
    id = id,
    text = text,
    createdAt = OffsetDateTime.parse(createdAt),
    createdZoneId = ZoneId.of(createdZoneId),
    updatedAt = updatedAt?.let(OffsetDateTime::parse),
    updatedZoneId = updatedZoneId?.let(ZoneId::of),
    groupId = groupId,
    parentId = parentId,
    day = day?.let(LocalDate::parse),
    sortOrder = sortOrder,
  )
}
