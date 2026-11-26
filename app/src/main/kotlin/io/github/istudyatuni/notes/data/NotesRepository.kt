package io.github.istudyatuni.notes.data

import androidx.room.withTransaction
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

interface NotesRepository {
  fun observeGroups(): Flow<List<Group>>
  fun observeNotes(groupId: Long, day: LocalDate): Flow<List<NoteWithChildren>>
  suspend fun addNote(groupId: Long, day: LocalDate, text: String, created: NoteTimestamp): Long
  suspend fun addChildNote(parentId: Long, text: String, created: NoteTimestamp): Long
  suspend fun updateNote(id: Long, text: String, updated: NoteTimestamp)
  suspend fun deleteNote(id: Long)
}

internal class RoomNotesRepository(private val database: NotesDatabase) : NotesRepository {
  private val dao = database.notesDao()

  override fun observeGroups(): Flow<List<Group>> = dao.observeGroups()

  override fun observeNotes(groupId: Long, day: LocalDate): Flow<List<NoteWithChildren>> =
    dao.observeNotes(groupId, day)
      .map { notes ->
        notes.map { it.copy(children = it.children.sortedByDescending(Note::sortOrder)) }
      }
      .distinctUntilChanged()

  override suspend fun addNote(
    groupId: Long,
    day: LocalDate,
    text: String,
    created: NoteTimestamp,
  ): Long {
    require(text.isNotBlank())
    return database.withTransaction {
      dao.insertNote(
        Note(
          text = text,
          createdAt = created.dateTime,
          createdZoneId = created.zoneId,
          groupId = groupId,
          day = day,
          sortOrder = (dao.maxRootOrder(groupId, day) ?: 0) + 1,
        )
      )
    }
  }

  override suspend fun addChildNote(parentId: Long, text: String, created: NoteTimestamp): Long {
    require(text.isNotBlank())
    return database.withTransaction {
      require(dao.findNote(parentId)?.groupId != null) { "Expected a root note for parent $parentId" }
      dao.insertNote(
        Note(
          text = text,
          createdAt = created.dateTime,
          createdZoneId = created.zoneId,
          parentId = parentId,
          sortOrder = (dao.maxChildOrder(parentId) ?: 0) + 1,
        )
      )
    }
  }

  override suspend fun updateNote(id: Long, text: String, updated: NoteTimestamp) {
    require(text.isNotBlank())
    database.withTransaction {
      val note = checkNotNull(dao.findNote(id)) { "Note $id no longer exists" }
      if (note.text != text) {
        dao.updateNote(id, text, updated.dateTime, updated.zoneId)
      }
    }
  }

  override suspend fun deleteNote(id: Long) = dao.deleteNote(id)
}
