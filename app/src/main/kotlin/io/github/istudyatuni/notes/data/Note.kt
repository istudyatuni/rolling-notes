package io.github.istudyatuni.notes.data

import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import okhttp3.HttpUrl

data class ArticlePreview(
  val uuid: String,
  val url: HttpUrl,
  val title: String,
  val sizeBytes: Long,
  // The cache uses the original spelling as part of its unique key for older articles.
  internal val storedUrl: String = url.toString(),
)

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
  val articles: List<ArticlePreview> = emptyList(),
)

data class NoteWithChildren(
  val note: Note,
  val children: List<Note>,
  val audio: Map<Long, VoiceAttachment> = emptyMap(),
)
