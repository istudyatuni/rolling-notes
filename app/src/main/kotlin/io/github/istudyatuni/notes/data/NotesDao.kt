package io.github.istudyatuni.notes.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow

@Dao
internal interface NotesDao {
  @Query("SELECT * FROM note_groups ORDER BY sortOrder, id")
  fun observeGroups(): Flow<List<Group>>

  @Transaction
  @Query("SELECT * FROM notes WHERE groupId = :groupId AND day = :day ORDER BY sortOrder DESC")
  fun observeNotes(groupId: Long, day: LocalDate): Flow<List<NoteWithChildren>>

  @Query("SELECT * FROM notes WHERE id = :id")
  suspend fun findNote(id: Long): Note?

  @Query("SELECT MAX(sortOrder) FROM notes WHERE groupId = :groupId AND day = :day")
  suspend fun maxRootOrder(groupId: Long, day: LocalDate): Long?

  @Query("SELECT MAX(sortOrder) FROM notes WHERE parentId = :parentId")
  suspend fun maxChildOrder(parentId: Long): Long?

  @Insert
  suspend fun insertNote(note: Note): Long

  @Query("UPDATE notes SET text = :text, updatedAt = :updatedAt, updatedZoneId = :zoneId WHERE id = :id")
  suspend fun updateNote(id: Long, text: String, updatedAt: OffsetDateTime, zoneId: ZoneId)

  @Query("DELETE FROM notes WHERE id = :id")
  suspend fun deleteNote(id: Long)
}
