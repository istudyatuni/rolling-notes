package io.github.istudyatuni.notes.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "note_groups")
data class Group(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val name: String?,
  val iconKey: String,
  val sortOrder: Long,
)
