package io.github.istudyatuni.notes.data

import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId

data class Note(
  val id: Long = 0,
  val text: String,
  val createdAt: OffsetDateTime,
  val createdZoneId: ZoneId,
  val updatedAt: OffsetDateTime? = null,
  val updatedZoneId: ZoneId? = null,
  val groupId: Long? = null,
  val parentId: Long? = null,
  val day: LocalDate? = null,
  val sortOrder: Long,
  val tags: List<Tag> = emptyList(),
)

data class NoteWithChildren(
  val note: Note,
  val children: List<Note>,
  val audio: Map<Long, VoiceAttachment> = emptyMap(),
)
