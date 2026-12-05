package io.github.istudyatuni.notes.data

data class Group(
  val id: Long = 0,
  val name: String?,
  val iconKey: String,
  val sortOrder: Long,
)

data class GroupWithNoteStatus(
  val group: Group,
  val hasNotes: Boolean,
)

enum class GroupDeletionResult { Deleted, HasNotes, LastGroup }
