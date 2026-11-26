package io.github.istudyatuni.notes.data

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId

@Entity(
  tableName = "notes",
  foreignKeys = [
    ForeignKey(
      entity = Group::class,
      parentColumns = ["id"],
      childColumns = ["groupId"],
      onDelete = ForeignKey.RESTRICT,
    ),
    ForeignKey(
      entity = Note::class,
      parentColumns = ["id"],
      childColumns = ["parentId"],
      onDelete = ForeignKey.CASCADE,
    ),
  ],
  indices = [
    Index(value = ["groupId", "day", "sortOrder"], unique = true),
    Index(value = ["parentId", "sortOrder"], unique = true),
  ],
)
data class Note(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val text: String,
  val createdAt: OffsetDateTime,
  val createdZoneId: ZoneId,
  val updatedAt: OffsetDateTime? = null,
  val updatedZoneId: ZoneId? = null,
  val groupId: Long? = null,
  val parentId: Long? = null,
  val day: LocalDate? = null,
  val sortOrder: Long,
)

data class NoteWithChildren(
  @Embedded val note: Note,
  @Relation(parentColumn = "id", entityColumn = "parentId")
  val children: List<Note>,
)
