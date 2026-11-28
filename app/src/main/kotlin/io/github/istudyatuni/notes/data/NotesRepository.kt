package io.github.istudyatuni.notes.data

import android.content.SharedPreferences
import androidx.room.withTransaction
import java.io.Closeable
import java.io.FileInputStream
import java.time.LocalDate
import kotlin.math.abs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

interface NotesRepository {
  val selectedGroupId: StateFlow<Long?>
  fun selectGroup(id: Long)
  val privateMode: StateFlow<Boolean>
  fun setPrivateMode(enabled: Boolean)
  val markdownExportOptions: StateFlow<MarkdownExportOptions>
  fun updateMarkdownExportOptions(update: (MarkdownExportOptions) -> MarkdownExportOptions)
  fun observeGroups(): Flow<List<Group>>
  fun observeGroupsWithNoteStatus(): Flow<List<GroupWithNoteStatus>>
  suspend fun addGroup(name: String, iconKey: String): Long
  suspend fun updateGroup(id: Long, name: String?, iconKey: String)
  suspend fun moveGroup(id: Long, offset: Int)
  suspend fun deleteGroup(id: Long): GroupDeletionResult
  fun observeNotes(groupId: Long, day: LocalDate?): Flow<List<NoteWithChildren>>
  fun observeNoteDays(groupId: Long): Flow<Set<LocalDate>>
  fun searchNotes(groupId: Long, day: LocalDate?, query: String): Flow<List<NoteWithChildren>>
  suspend fun addNote(groupId: Long, day: LocalDate, text: String, created: NoteTimestamp): Long
  suspend fun addChildNote(parentId: Long, text: String, created: NoteTimestamp): Long
  suspend fun updateNote(id: Long, text: String, updated: NoteTimestamp)
  suspend fun moveRootNote(id: Long, offset: Int)
  suspend fun transferRootNote(
    id: Long,
    sourceGroupId: Long,
    sourceDay: LocalDate,
    targetGroupId: Long,
    targetDay: LocalDate,
  )
  suspend fun moveChildNote(parentId: Long, id: Long, offset: Int)
  suspend fun promoteChildNote(id: Long): NotePromotion?
  suspend fun undoPromotion(promotion: NotePromotion)
  suspend fun deleteNote(id: Long)
  suspend fun deleteAudio(audio: VoiceAttachment, placeholder: String, updated: NoteTimestamp): AudioDeletion?
  suspend fun deleteNotes(ids: Set<Long>)
}

interface AudioDeletion : Closeable {
  suspend fun undo()
}

data class NotePromotion(
  val noteId: Long,
  val parentId: Long,
  val childOrder: Long,
  val groupId: Long,
  val day: LocalDate,
)

data class MarkdownExportOptions(
  val includeHeader: Boolean = true,
  val includeSeparators: Boolean = true,
  val reverseNotes: Boolean = false,
  val includeDates: Boolean = true,
  val hideVoiceMarkers: Boolean = false,
)

internal class RoomNotesRepository(
  private val database: NotesDatabase,
  private val preferences: SharedPreferences,
  val voice: VoiceStorage,
) : NotesRepository {
  private val dao = database.notesDao()
  private var backupGeneration = 0L
  private val selection = MutableStateFlow(preferences.getLong(SELECTED_GROUP_KEY, 0).takeIf { it != 0L })
  override val selectedGroupId: StateFlow<Long?> = selection.asStateFlow()
  private val mutablePrivateMode = MutableStateFlow(preferences.getBoolean(PRIVATE_MODE_KEY, false))
  override val privateMode: StateFlow<Boolean> = mutablePrivateMode.asStateFlow()
  private val mutableMarkdownExportOptions = MutableStateFlow(
    MarkdownExportOptions().let { defaults ->
      defaults.copy(
        includeHeader = preferences.getBoolean(EXPORT_INCLUDE_HEADER_KEY, defaults.includeHeader),
        includeSeparators = preferences.getBoolean(EXPORT_INCLUDE_SEPARATORS_KEY, defaults.includeSeparators),
        reverseNotes = preferences.getBoolean(EXPORT_REVERSE_NOTES_KEY, defaults.reverseNotes),
        includeDates = preferences.getBoolean(EXPORT_INCLUDE_DATES_KEY, defaults.includeDates),
        hideVoiceMarkers = preferences.getBoolean(EXPORT_HIDE_VOICE_MARKERS_KEY, defaults.hideVoiceMarkers),
      )
    },
  )
  override val markdownExportOptions: StateFlow<MarkdownExportOptions> = mutableMarkdownExportOptions.asStateFlow()

  @Synchronized
  override fun selectGroup(id: Long) {
    if (id == selection.value) return
    preferences.edit().putLong(SELECTED_GROUP_KEY, id).apply()
    selection.value = id
  }

  @Synchronized
  override fun setPrivateMode(enabled: Boolean) {
    if (enabled == privateMode.value) return
    preferences.edit().putBoolean(PRIVATE_MODE_KEY, enabled).apply()
    mutablePrivateMode.value = enabled
  }

  @Synchronized
  override fun updateMarkdownExportOptions(update: (MarkdownExportOptions) -> MarkdownExportOptions) {
    val currentOptions = markdownExportOptions.value
    val options = update(currentOptions)
    if (options == currentOptions) return
    preferences.edit()
      .putBoolean(EXPORT_INCLUDE_HEADER_KEY, options.includeHeader)
      .putBoolean(EXPORT_INCLUDE_SEPARATORS_KEY, options.includeSeparators)
      .putBoolean(EXPORT_REVERSE_NOTES_KEY, options.reverseNotes)
      .putBoolean(EXPORT_INCLUDE_DATES_KEY, options.includeDates)
      .putBoolean(EXPORT_HIDE_VOICE_MARKERS_KEY, options.hideVoiceMarkers)
      .apply()
    mutableMarkdownExportOptions.value = options
  }

  override fun observeGroups(): Flow<List<Group>> = dao.observeGroups()

  override fun observeGroupsWithNoteStatus(): Flow<List<GroupWithNoteStatus>> =
    dao.observeGroupsWithNoteStatus().distinctUntilChanged()

  val hasAudio = dao.observeHasAudio()

  suspend fun createBackup(): NotesBackup = database.withTransaction {
    NotesBackup(
      version = NotesBackup.CURRENT_VERSION,
      groups = dao.listGroups().map(::BackupGroup),
      notes = dao.listNotes().map(::BackupNote),
      audio = dao.listAudio(),
    )
  }

  suspend fun restoreBackup(backup: NotesBackup) {
    require(backup.version == NotesBackup.CURRENT_VERSION) { "Unsupported backup version" }
    val groups = backup.groups.map(BackupGroup::toGroup)
    val groupIds = groups.mapTo(mutableSetOf(), Group::id)
    require(groupIds.isNotEmpty() && groupIds.size == groups.size && groupIds.all { it > 0 })
    val notes = backup.notes.map(BackupNote::toNote)
    require(notes.mapTo(mutableSetOf(), Note::id).size == notes.size && notes.all { it.id > 0 })
    require(notes.all { note ->
      if (note.parentId == null) {
        note.groupId != null && note.groupId in groupIds && note.day != null
      } else {
        note.groupId == null && note.day == null
      }
    })

    // Insert parents before their children, regardless of their order in the file.
    val byParent = notes.groupBy(Note::parentId)
    val pending = ArrayDeque(byParent[null].orEmpty())
    val ordered = buildList(notes.size) {
      while (pending.isNotEmpty()) {
        val note = pending.removeFirst()
        add(note)
        pending.addAll(byParent[note.id].orEmpty())
      }
    }
    require(ordered.size == notes.size) { "Backup contains missing or cyclic parent references" }

    database.withTransaction {
      check(dao.drafts().isEmpty()) { "Finish the recording before restoring a backup" }
      dao.deleteAllNotes()
      dao.deleteAllGroups()
      dao.insertGroups(groups)
      dao.insertNotes(ordered)
      backup.audio.forEach { dao.insertAudio(it) }
      backupGeneration++
    }
  }

  override suspend fun addGroup(name: String, iconKey: String): Long {
    val trimmedName = name.trimmedNonBlank()
    return database.withTransaction {
      dao.insertGroup(Group(name = trimmedName, iconKey = iconKey, sortOrder = (dao.maxGroupOrder() ?: 0) + 1))
    }
  }

  override suspend fun updateGroup(id: Long, name: String?, iconKey: String) {
    check(dao.updateGroup(id, name?.trimmedNonBlank(), iconKey) == 1) { "Group $id no longer exists" }
  }

  override suspend fun moveGroup(id: Long, offset: Int) {
    database.withTransaction {
      val groups = dao.listGroups()
      val index = groups.indexOfFirst { it.id == id }
      if (index == -1) return@withTransaction
      val destination = index.toLong() + offset
      if (destination !in 0L..groups.lastIndex.toLong() || destination == index.toLong()) return@withTransaction
      val target = destination.toInt()
      val reordered = groups.toMutableList()
      reordered.add(target, reordered.removeAt(index))
      for (position in minOf(index, target)..maxOf(index, target)) {
        dao.updateGroupOrder(reordered[position].id, groups[position].sortOrder)
      }
    }
  }

  override suspend fun deleteGroup(id: Long): GroupDeletionResult {
    val (nextId, result) = database.withTransaction {
      val groups = dao.listGroups()
      val remaining = groups.filterNot { it.id == id }
      if (dao.groupHasNotes(id)) return@withTransaction null to GroupDeletionResult.HasNotes
      if (remaining.isEmpty()) return@withTransaction null to GroupDeletionResult.LastGroup
      dao.deleteGroup(id)
      remaining.first().id to GroupDeletionResult.Deleted
    }
    if (nextId != null) {
      synchronized(this) {
        if (selection.value == id) selectGroup(nextId)
      }
    }
    return result
  }

  override fun observeNotes(groupId: Long, day: LocalDate?): Flow<List<NoteWithChildren>> =
    (if (day == null) dao.observeAllNotes(groupId) else dao.observeNotes(groupId, day))
      .map { notes ->
        notes.map { tree -> tree.note.withChildren(tree.children.sortedByDescending { it.note.sortOrder }) }
      }
      .distinctUntilChanged()

  override fun observeNoteDays(groupId: Long): Flow<Set<LocalDate>> =
    dao.observeNoteDays(groupId).map { it.toSet() }.distinctUntilChanged()

  override fun searchNotes(groupId: Long, day: LocalDate?, query: String): Flow<List<NoteWithChildren>> {
    val match = searchWord.findAll(query).joinToString(" ") { "\"${it.value}*\"" }
    if (match.isEmpty()) return flowOf(emptyList())
    return dao.observeNoteMatches(groupId, day, match)
      .map { matches ->
        matches.groupBy { it.parent ?: it.matched }.map { (root, entries) ->
          root.withChildren(entries.filter { it.parent != null }.map { it.matched })
        }
      }
      .distinctUntilChanged()
  }

  override suspend fun addNote(
    groupId: Long,
    day: LocalDate,
    text: String,
    created: NoteTimestamp,
  ): Long {
    val trimmedText = text.trimmedNonBlank()
    return database.withTransaction {
      dao.insertNote(
        Note(
          text = trimmedText,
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
    val trimmedText = text.trimmedNonBlank()
    return database.withTransaction {
      require(dao.findNote(parentId)?.groupId != null) { "Expected a root note for parent $parentId" }
      dao.insertNote(
        Note(
          text = trimmedText,
          createdAt = created.dateTime,
          createdZoneId = created.zoneId,
          parentId = parentId,
          sortOrder = (dao.maxChildOrder(parentId) ?: 0) + 1,
        )
      )
    }
  }

  override suspend fun updateNote(id: Long, text: String, updated: NoteTimestamp) {
    val trimmedText = text.trim()
    database.withTransaction {
      require(trimmedText.isNotEmpty() || dao.hasAudio(id))
      val note = checkNotNull(dao.findNote(id)) { "Note $id no longer exists" }
      if (note.text != trimmedText) {
        dao.updateNote(id, trimmedText, updated.dateTime, updated.zoneId)
      }
    }
  }

  override suspend fun moveRootNote(id: Long, offset: Int) {
    if (offset == 0) return
    database.withTransaction {
      val note = dao.findNote(id) ?: return@withTransaction
      val groupId = note.groupId ?: return@withTransaction
      val day = note.day ?: return@withTransaction
      val count = abs(offset.toLong())
      val neighbors = if (offset < 0) {
        dao.rootPositionsAbove(groupId, day, note.sortOrder, count)
      } else {
        dao.rootPositionsBelow(groupId, day, note.sortOrder, count)
      }
      if (neighbors.size.toLong() != count) return@withTransaction

      // Root positions start at 1, leaving 0 free while the intervening notes move.
      shiftNotePositions(NotePosition(id, note.sortOrder), neighbors, temporaryOrder = 0)
    }
  }

  override suspend fun transferRootNote(
    id: Long,
    sourceGroupId: Long,
    sourceDay: LocalDate,
    targetGroupId: Long,
    targetDay: LocalDate,
  ) {
    if (sourceGroupId == targetGroupId && sourceDay == targetDay) return
    check(dao.transferRootNote(id, sourceGroupId, sourceDay, targetGroupId, targetDay) == 1) {
      "Note $id is no longer in its source group and day"
    }
  }

  override suspend fun moveChildNote(parentId: Long, id: Long, offset: Int) {
    if (offset == 0) return
    database.withTransaction {
      val positions = dao.childPositions(parentId)
      val index = positions.indexOfFirst { it.id == id }
      val destination = index.toLong() + offset
      if (index < 0 || destination !in 0L..positions.lastIndex.toLong()) return@withTransaction
      val target = destination.toInt()
      val neighbors = if (target < index) {
        positions.subList(target, index).asReversed()
      } else {
        positions.subList(index + 1, target + 1)
      }
      val usedOrders = positions.mapTo(mutableSetOf(), NotePosition::sortOrder)
      val temporaryOrder = (0L..positions.size.toLong()).first { it !in usedOrders }
      shiftNotePositions(positions[index], neighbors, temporaryOrder)
    }
  }

  override suspend fun promoteChildNote(id: Long): NotePromotion? =
    database.withTransaction {
      val child = checkNotNull(dao.findNote(id)) { "Note $id no longer exists" }
      val parentId = child.parentId ?: return@withTransaction null
      val parent = checkNotNull(dao.findNote(parentId))
      val groupId = checkNotNull(parent.groupId)
      val day = checkNotNull(parent.day)
      val above = dao.rootPositionsAbove(groupId, day, parent.sortOrder, count = -1)
      val slot = if (parent.sortOrder < Long.MAX_VALUE - above.size) {
        val first = parent.sortOrder + 1
        shiftConsecutivePositions(above, first, 1)
        first
      } else {
        // Imported positions can reach Long.MAX_VALUE. Free the parent's slot from below.
        val below = dao.rootPositionsBelow(groupId, day, parent.sortOrder, count = -1)
        shiftConsecutivePositions(below, parent.sortOrder - 1, -1)
        dao.updateNoteOrder(parent.id, parent.sortOrder - 1)
        parent.sortOrder
      }
      dao.promoteChildNote(id, groupId, day, slot)
      NotePromotion(id, parentId, child.sortOrder, groupId, day)
    }

  override suspend fun undoPromotion(promotion: NotePromotion) {
    database.withTransaction {
      val (id, parentId, order, groupId, day) = promotion
      freeNotePosition(dao.childPositions(parentId), order)
      check(dao.restoreChildNote(id, parentId, order, groupId, day) == 1) { "Note can no longer be restored" }
    }
  }

  private suspend fun shiftConsecutivePositions(positions: List<NotePosition>, first: Long, step: Long) {
    var count = 0
    while (count < positions.size && positions[count].sortOrder == first + count * step) count++
    // Start at the free end so the unique position index holds after each update.
    for (index in count - 1 downTo 0) {
      val position = positions[index]
      dao.updateNoteOrder(position.id, position.sortOrder + step)
    }
  }

  private suspend fun freeNotePosition(siblings: List<NotePosition>, order: Long) {
    if (siblings.none { it.sortOrder == order }) return
    if (order <= Long.MAX_VALUE - siblings.size) {
      shiftConsecutivePositions(siblings.asReversed().dropWhile { it.sortOrder < order }, order, 1)
    } else {
      shiftConsecutivePositions(siblings.dropWhile { it.sortOrder > order }, order, -1)
    }
  }

  private suspend fun shiftNotePositions(
    note: NotePosition,
    neighbors: List<NotePosition>,
    temporaryOrder: Long,
  ) {
    dao.updateNoteOrder(note.id, temporaryOrder)
    var vacantOrder = note.sortOrder
    for (neighbor in neighbors) {
      dao.updateNoteOrder(neighbor.id, vacantOrder)
      vacantOrder = neighbor.sortOrder
    }
    dao.updateNoteOrder(note.id, vacantOrder)
  }

  override suspend fun deleteNote(id: Long) = deleteNotes(setOf(id))

  override suspend fun deleteAudio(audio: VoiceAttachment, placeholder: String, updated: NoteTimestamp): AudioDeletion? {
    // An open descriptor keeps the unlinked recording alive until dismissal, even during orphan collection.
    var retainedFile: FileInputStream? = null
    try {
      return voice.exclusive {
        val deletion = database.withTransaction {
          val id = audio.noteId
          if (dao.deleteAudio(id, audio.uuid) == 0) return@withTransaction null
          val note = checkNotNull(dao.findNote(id))
          val file = voice.files.file(audio.uuid, "m4a")
          val stream = if (file.exists()) file.inputStream() else null
          retainedFile = stream
          val remaining = if (note.text.isBlank() && dao.maxChildOrder(id) == null) {
            dao.deleteNotes(listOf(id))
            null
          } else {
            val text = note.text.ifBlank { placeholder }
            dao.updateNote(id, text, updated.dateTime, updated.zoneId)
            note.copy(text = text, updatedAt = updated.dateTime, updatedZoneId = updated.zoneId)
          }
          stream?.let { DeletedAudio(audio, note, remaining, it, backupGeneration) }
        }
        voice.collectOrphans()
        deletion
      }
    } catch (failure: Throwable) {
      retainedFile?.close()
      throw failure
    }
  }

  private inner class DeletedAudio(
    private val audio: VoiceAttachment,
    private val original: Note,
    private val remaining: Note?,
    private val stream: FileInputStream,
    private val generation: Long,
  ) : AudioDeletion {
    override fun close() = stream.close()

    override suspend fun undo() = voice.exclusive {
      check(stream.channel.isOpen && generation == backupGeneration)
      val file = voice.files.file(audio.uuid, "m4a")
      try {
        if (!file.exists()) {
          stream.channel.position(0)
          file.outputStream().use { stream.copyTo(it) }
        }
        database.withTransaction {
          if (remaining == null) {
            val siblings = original.parentId?.let { dao.childPositions(it) }
              ?: dao.rootPositions(checkNotNull(original.groupId), checkNotNull(original.day))
            freeNotePosition(siblings, original.sortOrder)
            dao.insertNote(original)
          } else {
            val current = checkNotNull(dao.findNote(original.id))
            if (current.text == remaining.text && current.updatedAt == remaining.updatedAt &&
              current.updatedZoneId == remaining.updatedZoneId) {
              dao.updateNote(original.id, original.text, original.updatedAt, original.updatedZoneId)
            }
          }
          dao.insertAudio(audio)
        }
      } finally {
        voice.collectOrphans()
      }
    }
  }

  override suspend fun deleteNotes(ids: Set<Long>) {
    if (ids.isEmpty()) return
    voice.exclusive {
      database.withTransaction {
        // Older Android SQLite versions support up to 999 bind parameters per statement.
        for (batch in ids.chunked(999)) dao.deleteNotes(batch)
      }
      voice.collectOrphans()
    }
  }
}

private fun NoteWithAudio.withChildren(children: List<NoteWithAudio>): NoteWithChildren =
  NoteWithChildren(note, children.map { it.note }, buildMap {
    audio?.let { put(it.noteId, it) }
    for (child in children) child.audio?.let { put(it.noteId, it) }
  })

private fun String.trimmedNonBlank(): String = trim().also { require(it.isNotEmpty()) }

private const val SELECTED_GROUP_KEY = "selected_group_id"
private const val PRIVATE_MODE_KEY = "private_mode"
private const val EXPORT_INCLUDE_HEADER_KEY = "markdown_export_include_header"
private const val EXPORT_INCLUDE_SEPARATORS_KEY = "markdown_export_include_separators"
private const val EXPORT_REVERSE_NOTES_KEY = "markdown_export_reverse_notes"
private const val EXPORT_INCLUDE_DATES_KEY = "markdown_export_include_dates"
private const val EXPORT_HIDE_VOICE_MARKERS_KEY = "markdown_export_hide_voice_markers"
private val searchWord = Regex("[\\p{L}\\p{N}\\p{Co}][\\p{L}\\p{N}\\p{M}\\p{Co}]*")
