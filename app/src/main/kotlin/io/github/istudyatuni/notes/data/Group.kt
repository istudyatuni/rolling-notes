package io.github.istudyatuni.notes.data

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "note_groups")
data class Group(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val name: String?,
  val iconKey: String,
  val sortOrder: Long,
)

data class GroupWithNoteStatus(
  @Embedded val group: Group,
  val hasNotes: Boolean,
)

enum class GroupDeletionResult { Deleted, HasNotes, LastGroup }
