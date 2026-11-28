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
  @Insert
  suspend fun insertDraft(draft: VoiceDraft)

  @Query("SELECT * FROM voice_drafts ORDER BY createdAt")
  suspend fun drafts(): List<VoiceDraft>

  @Query("UPDATE voice_drafts SET intent = :intent WHERE uuid = :uuid")
  suspend fun setDraftIntent(uuid: String, intent: DraftIntent): Int

  @Query("DELETE FROM voice_drafts WHERE uuid = :uuid")
  suspend fun deleteDraft(uuid: String)

  @Insert
  suspend fun insertAudio(audio: VoiceAttachment)

  @Query("SELECT * FROM audio ORDER BY noteId")
  suspend fun listAudio(): List<VoiceAttachment>

  @Query("SELECT EXISTS(SELECT 1 FROM audio WHERE noteId = :id)")
  suspend fun hasAudio(id: Long): Boolean

  @Query("DELETE FROM audio WHERE noteId = :id AND uuid = :uuid")
  suspend fun deleteAudio(id: Long, uuid: String): Int

  @Query("SELECT EXISTS(SELECT 1 FROM audio)")
  fun observeHasAudio(): Flow<Boolean>

  @Query("SELECT * FROM note_groups ORDER BY sortOrder, id")
  fun observeGroups(): Flow<List<Group>>

  @Query("SELECT * FROM note_groups ORDER BY sortOrder, id")
  suspend fun listGroups(): List<Group>

  @Query(
    """
    SELECT note_groups.*, EXISTS(SELECT 1 FROM notes WHERE groupId = note_groups.id) AS hasNotes
    FROM note_groups ORDER BY sortOrder, id
    """
  )
  fun observeGroupsWithNoteStatus(): Flow<List<GroupWithNoteStatus>>

  @Query("SELECT MAX(sortOrder) FROM note_groups")
  suspend fun maxGroupOrder(): Long?

  @Insert
  suspend fun insertGroup(group: Group): Long

  @Insert
  suspend fun insertGroups(groups: List<Group>)

  @Query("DELETE FROM note_groups")
  suspend fun deleteAllGroups()

  @Query("UPDATE note_groups SET name = :name, iconKey = :iconKey WHERE id = :id")
  suspend fun updateGroup(id: Long, name: String?, iconKey: String): Int

  @Query("UPDATE note_groups SET sortOrder = :sortOrder WHERE id = :id")
  suspend fun updateGroupOrder(id: Long, sortOrder: Long)

  @Query("SELECT EXISTS(SELECT 1 FROM notes WHERE groupId = :groupId)")
  suspend fun groupHasNotes(groupId: Long): Boolean

  @Query("DELETE FROM note_groups WHERE id = :id")
  suspend fun deleteGroup(id: Long)

  @Transaction
  @Query("SELECT * FROM notes WHERE groupId = :groupId AND day = :day ORDER BY sortOrder DESC")
  fun observeNotes(groupId: Long, day: LocalDate): Flow<List<NoteTree>>

  @Transaction
  @Query("SELECT * FROM notes WHERE groupId = :groupId ORDER BY day DESC, sortOrder DESC")
  fun observeAllNotes(groupId: Long): Flow<List<NoteTree>>

  @Query("SELECT DISTINCT day FROM notes WHERE groupId = :groupId AND day IS NOT NULL")
  fun observeNoteDays(groupId: Long): Flow<List<LocalDate>>

  @Transaction
  @Query(
    """
    SELECT matched.* FROM notes_fts
    JOIN notes AS matched ON matched.id = notes_fts.rowid
    JOIN notes AS root ON root.id = COALESCE(matched.parentId, matched.id)
    WHERE notes_fts MATCH :match AND root.groupId = :groupId AND (:day IS NULL OR root.day = :day)
    ORDER BY root.day DESC, root.sortOrder DESC, matched.sortOrder DESC
    """
  )
  fun observeNoteMatches(groupId: Long, day: LocalDate?, match: String): Flow<List<NoteSearchMatch>>

  @Query("SELECT * FROM notes WHERE id = :id")
  suspend fun findNote(id: Long): Note?

  @Query("SELECT * FROM notes ORDER BY id")
  suspend fun listNotes(): List<Note>

  @Query("SELECT MAX(sortOrder) FROM notes WHERE groupId = :groupId AND day = :day")
  suspend fun maxRootOrder(groupId: Long, day: LocalDate): Long?

  @Query("SELECT id, sortOrder FROM notes WHERE groupId = :groupId AND day = :day ORDER BY sortOrder DESC")
  suspend fun rootPositions(groupId: Long, day: LocalDate): List<NotePosition>

  @Query(
    """
    SELECT id, sortOrder FROM notes WHERE groupId = :groupId AND day = :day AND sortOrder > :sortOrder
    ORDER BY sortOrder ASC LIMIT :count
    """,
  )
  suspend fun rootPositionsAbove(groupId: Long, day: LocalDate, sortOrder: Long, count: Long): List<NotePosition>

  @Query(
    """
    SELECT id, sortOrder FROM notes WHERE groupId = :groupId AND day = :day AND sortOrder < :sortOrder
    ORDER BY sortOrder DESC LIMIT :count
    """,
  )
  suspend fun rootPositionsBelow(groupId: Long, day: LocalDate, sortOrder: Long, count: Long): List<NotePosition>

  @Query("SELECT MAX(sortOrder) FROM notes WHERE parentId = :parentId")
  suspend fun maxChildOrder(parentId: Long): Long?

  @Query("SELECT id, sortOrder FROM notes WHERE parentId = :parentId ORDER BY sortOrder DESC")
  suspend fun childPositions(parentId: Long): List<NotePosition>

  @Insert
  suspend fun insertNote(note: Note): Long

  @Insert
  suspend fun insertNotes(notes: List<Note>)

  @Query("DELETE FROM notes")
  suspend fun deleteAllNotes()

  @Query("UPDATE notes SET text = :text, updatedAt = :updatedAt, updatedZoneId = :zoneId WHERE id = :id")
  suspend fun updateNote(id: Long, text: String, updatedAt: OffsetDateTime?, zoneId: ZoneId?)

  @Query("UPDATE notes SET sortOrder = :sortOrder WHERE id = :id")
  suspend fun updateNoteOrder(id: Long, sortOrder: Long)

  @Query(
    """
    UPDATE notes SET groupId = :targetGroupId, day = :targetDay, sortOrder = (
      SELECT COALESCE(MAX(target.sortOrder), 0) + 1 FROM notes AS target
      WHERE target.groupId = :targetGroupId AND target.day = :targetDay
    )
    WHERE id = :id AND parentId IS NULL AND groupId = :sourceGroupId AND day = :sourceDay
    """,
  )
  suspend fun transferRootNote(
    id: Long,
    sourceGroupId: Long,
    sourceDay: LocalDate,
    targetGroupId: Long,
    targetDay: LocalDate,
  ): Int

  @Query("UPDATE notes SET parentId = NULL, groupId = :groupId, day = :day, sortOrder = :sortOrder WHERE id = :id")
  suspend fun promoteChildNote(id: Long, groupId: Long, day: LocalDate, sortOrder: Long)

  @Query(
    """
    UPDATE notes SET parentId = :parentId, sortOrder = :sortOrder, groupId = NULL, day = NULL
    WHERE id = :id AND parentId IS NULL AND groupId = :groupId AND day = :day
      AND EXISTS (SELECT 1 FROM notes WHERE id = :parentId AND groupId = :groupId AND day = :day)
      AND NOT EXISTS (SELECT 1 FROM notes WHERE parentId = :id)
    """,
  )
  suspend fun restoreChildNote(id: Long, parentId: Long, sortOrder: Long, groupId: Long, day: LocalDate): Int

  @Query("DELETE FROM notes WHERE id IN (:ids)")
  suspend fun deleteNotes(ids: List<Long>)
}

internal data class NotePosition(val id: Long, val sortOrder: Long)
