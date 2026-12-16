package io.github.istudyatuni.notes.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.istudyatuni.notes.article.ArticleOption
import io.github.istudyatuni.notes.voice.RecordingController
import io.github.istudyatuni.notes.voice.RecordingState
import io.github.istudyatuni.notes.voice.RecordingWaveform
import io.github.istudyatuni.notes.voice.VoiceFiles
import io.github.istudyatuni.notes.voice.publishFixture
import io.github.istudyatuni.notes.voice.writeSilentAdts
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.TimeZone
import java.util.UUID
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import uniffi.rolling_notes_ffi.BackupFormat
import uniffi.rolling_notes_ffi.NotesStore
import uniffi.rolling_notes_ffi.StoreException
import uniffi.rolling_notes_ffi.m4aDurationMs

@RunWith(AndroidJUnit4::class)
class RustNotesRepositoryTest {
  private val context = ApplicationProvider.getApplicationContext<Context>()
  private val databaseName = "test-notes-${UUID.randomUUID()}.db"
  private val day = LocalDate.of(2026, 11, 23)
  private val instant = Instant.parse("2026-11-26T22:23:00Z")
  private val created = NoteTimestamp.now(Clock.fixed(instant, ZoneId.of("Europe/Moscow")))
  private lateinit var session: StoreSession
  private lateinit var repository: RustNotesRepository
  private lateinit var group: Group

  @Before
  fun openDatabase() = runBlocking {
    openRepository()
    group = withTimeout(5_000) { repository.observeGroups().first().single() }
  }

  @After
  fun deleteDatabase() {
    session.close()
    context.deleteDatabase(databaseName)
    context.deleteSharedPreferences(databaseName)
    repository.voice.files.directory.deleteRecursively()
  }

  @Test
  fun seedsDefaultGroupOnce() = runBlocking {
    assertNull(group.name)
    assertEquals("user", group.iconKey)
    assertEquals(1L, group.sortOrder)
    assertTrue(notes().isEmpty())

    session.close()
    openRepository()

    assertEquals(listOf(group), withTimeout(5_000) { repository.observeGroups().first() })
  }

  @Test
  fun searchOnTagTapDefaultsToEnabledAndPersistsAcrossReopens() {
    assertTrue(repository.searchOnTagTap.value)
    repository.setSearchOnTagTap(false)
    session.close()
    openRepository()
    assertFalse(repository.searchOnTagTap.value)
    repository.setSearchOnTagTap(true)
    session.close()
    openRepository()
    assertTrue(repository.searchOnTagTap.value)
  }

  @Test
  fun articleTabSizeDefaultsToFourAndPersistsAcrossReopens() {
    assertEquals(4, repository.articleTabSize.value)
    repository.setArticleTabSize(2)
    assertEquals(2, repository.articleTabSize.value)
    session.close()
    openRepository()
    assertEquals(2, repository.articleTabSize.value)
  }

  @Test
  fun articleSettingsPersistAcrossReopens() {
    val defaults = repository.articleSettings.value
    for (option in ArticleOption.entries) assertEquals(option.default, defaults[option])
    val changes = ArticleOption.entries.associateWith {
      if (it == ArticleOption.QualityMin) it.range.first else it.range.last
    }
    repository.setArticleSettings(checkNotNull(defaults.updated(changes)))
    session.close()
    openRepository()
    for ((option, value) in changes) assertEquals(value, repository.articleSettings.value[option])
  }

  @Test
  fun persistsPrivateModeWhenReopeningRepository() {
    assertFalse(repository.privateMode.value)
    repository.setPrivateMode(true)
    session.close()
    openRepository()
    assertTrue(repository.privateMode.value)

    repository.setPrivateMode(false)
    session.close()
    openRepository()
    assertFalse(repository.privateMode.value)
  }

  @Test
  fun persistsMarkdownExportOptionsWhenReopeningRepository() {
    val defaults = MarkdownExportOptions(includeHeader = true, includeSeparators = true, reverseNotes = false, includeDates = true)
    assertEquals(defaults, repository.markdownExportOptions.value)

    repository.updateMarkdownExportOptions { it.copy(includeHeader = false) }
    repository.updateMarkdownExportOptions { it.copy(includeSeparators = false) }
    repository.updateMarkdownExportOptions { it.copy(reverseNotes = true) }
    repository.updateMarkdownExportOptions { it.copy(includeDates = false) }
    repository.updateMarkdownExportOptions { it.copy(hideVoiceMarkers = true) }
    val saved = MarkdownExportOptions(includeHeader = false, includeSeparators = false, reverseNotes = true, includeDates = false, hideVoiceMarkers = true)
    assertEquals(saved, repository.markdownExportOptions.value)

    session.close()
    openRepository()
    assertEquals(saved, repository.markdownExportOptions.value)
  }

  @Test
  fun persistsGroupNameIconOrderAndSelection() = runBlocking {
    val selectedId = repository.addGroup("Work", "star")
    val otherId = repository.addGroup("  Home ", "home")
    repository.updateGroup(group.id, null, "favorite")
    repository.updateGroup(selectedId, " Work & projects  ", "list")
    repository.moveGroup(otherId, -2)
    repository.selectGroup(selectedId)
    repository.addNote(otherId, day, "  Keeps  its\n group\n", created)

    session.close()
    openRepository()

    val groups = withTimeout(5_000) { repository.observeGroupsWithNoteStatus().first() }
    assertEquals(listOf(otherId, group.id, selectedId), groups.map { it.group.id })
    assertEquals(listOf(1L, 2L, 3L), groups.map { it.group.sortOrder })
    assertEquals(listOf(true, false, false), groups.map { it.hasNotes })
    assertEquals(listOf("Home", null, "Work & projects"), groups.map { it.group.name })
    assertEquals(listOf("home", "favorite", "list"), groups.map { it.group.iconKey })
    assertEquals(selectedId, repository.selectedGroupId.value)

    assertEquals(GroupDeletionResult.Deleted, repository.deleteGroup(selectedId))
    assertEquals(otherId, repository.selectedGroupId.value)
    repository.moveGroup(group.id, -1)

    session.close()
    openRepository()

    assertEquals(otherId, repository.selectedGroupId.value)
    assertEquals("Keeps  its\n group", notes(groupId = otherId).single().note.text)
  }

  @Test
  fun preventsDeletingTheLastGroupOrGroupWithArchivedNotes() = runBlocking {
    assertEquals(GroupDeletionResult.LastGroup, repository.deleteGroup(group.id))
    val otherId = repository.addGroup("Other", "star")
    val noteId = repository.addNote(group.id, day.minusDays(10), "Archived note", created)
    assertEquals(GroupDeletionResult.HasNotes, repository.deleteGroup(group.id))
    repository.deleteNote(noteId)
    assertEquals(GroupDeletionResult.Deleted, repository.deleteGroup(group.id))
    assertEquals(listOf(otherId), withTimeout(5_000) { repository.observeGroups().first() }.map(Group::id))
  }

  @Test
  fun observesDistinctNoteDaysForOneGroup() = runBlocking {
    val workId = repository.addGroup("Work", "star")
    val archiveDay = day.minusMonths(1)
    val groupDays = repository.observeNoteDays(group.id)
    val first = repository.addNote(group.id, day, "First", created)
    val second = repository.addNote(group.id, day, "Second", created)
    repository.addChildNote(first, "Child", created)
    repository.addNote(group.id, archiveDay, "Archived", created)
    val workDay = day.minusDays(1)
    repository.addNote(workId, workDay, "Work note", created)

    assertEquals(setOf(day, archiveDay), groupDays.first())
    assertEquals(setOf(workDay), repository.observeNoteDays(workId).first())
    repository.deleteNote(second)
    assertEquals(setOf(day, archiveDay), groupDays.first())
    repository.deleteNote(first)
    assertEquals(setOf(archiveDay), groupDays.first())
  }

  @Test
  fun combinesTagAndTextFiltersWithoutCountingContext() = runBlocking {
    val root = repository.addNote(group.id, day, "Root", created)
    val child = repository.addChildNote(root, "Child", created)
    val sibling = repository.addChildNote(root, "Sibling", created)
    val one = repository.addTag("One", 0)
    val two = repository.addTag("Two", 0xffffff)
    repository.setNoteTags(root, setOf(one), emptyList())
    repository.setNoteTags(child, setOf(one, two), emptyList())
    val all = TagFilter.Selected(setOf(one, two))
    suspend fun search(filter: TagFilter, text: String = "") =
      repository.searchNotes(group.id, day, NoteSearch(text, filter)).first()
    assertEquals(NoteSearchResult(notes(), setOf(child)), search(all))
    assertEquals(emptySet<Long>(), search(all, "Root").matchedIds)
    assertEquals(setOf(root, child), search(all.copy(matchAny = true)).matchedIds)
    assertEquals(setOf(root), search(all.toggleExclusion(two)).matchedIds)
    assertEquals(setOf(sibling), search(all.toggleExclusion(two).toggleExclusion(one)).matchedIds)
    assertEquals(setOf(sibling), search(TagFilter.Untagged).matchedIds)
  }

  @Test
  fun browsesAndSearchesAllDaysWithinOneGroup() = runBlocking {
    val archive = day.minusDays(1)
    val first = repository.addNote(group.id, day, "Match one", created)
    val second = repository.addNote(group.id, day, "Match two", created)
    val older = repository.addNote(group.id, archive, "Archive", created)
    val child = repository.addChildNote(older, "Matching child", created)
    val otherGroup = repository.addGroup("Other", "star")
    repository.addNote(otherGroup, day, "Match in another group", created)

    val all = repository.observeNotes(group.id, null).first()
    assertEquals(listOf(second, first, older), all.map { it.note.id })
    assertEquals(listOf(child), all.last().children.map(Note::id))
    val hits = repository.searchNotes(group.id, null, NoteSearch("match")).first()
    assertEquals(all, hits.notes)
    assertEquals(setOf(first, second, child), hits.highlights.keys)
    assertEquals(listOf(0 until 5), hits.highlights.getValue(child).text)
    assertEquals(all.take(2), repository.searchNotes(group.id, day, NoteSearch("match")).first().notes)
  }

  @Test
  fun restoresGroupsNotesAndSearchFromCompactJson() = runBlocking {
    val workId = repository.addGroup("Работа", "star")
    repository.moveGroup(workId, -1)
    val archiveDay = day.minusDays(10)
    val rootId = repository.addNote(workId, archiveDay, "Архив\nЕщё строка", created)
    val childId = repository.addChildNote(rootId, "Черновик", created)
    val updated = NoteTimestamp.now(Clock.fixed(instant.plusSeconds(60), ZoneId.of("Asia/Tokyo")))
    repository.updateNote(childId, "Критерий поиска", updated)
    repository.addNote(group.id, day, "Личная заметка", created)

    val backup = backupJson()
    assertTrue('\n' !in backup)
    val decoded = JSONObject(backup)
    val notes = decoded.getJSONArray("notes")
    decoded.put("notes", JSONArray((notes.length() - 1 downTo 0).map { notes.getJSONObject(it) }))

    repository.updateNote(childId, "Временная запись", created)
    repository.addNote(workId, archiveDay, "Временная заметка", created)
    repository.addGroup("Временная группа", "home")
    repository.importBackup(decoded.toString().byteInputStream())

    assertEquals(backup, backupJson())
    val matches = repository.searchNotes(workId, archiveDay, NoteSearch("крит")).first().notes
    assertEquals(rootId, matches.single().note.id)
    assertEquals(childId, matches.single().children.single().id)
    assertTrue(repository.searchNotes(workId, archiveDay, NoteSearch("врем")).first().notes.isEmpty())
  }

  @Test
  fun keepsExistingDataAndSearchWhenBackupInsertFails() = runBlocking {
    repository.addNote(group.id, day, "Original", created)
    val backup = backupJson()
    val invalid = JSONObject(backup)
    val notes = invalid.getJSONArray("notes")
    val first = notes.getJSONObject(0).put("text", "Replacement")
    notes.put(JSONObject(first.toString()).put("id", first.getLong("id") + 1))

    val failure = runCatching { repository.importBackup(invalid.toString().byteInputStream()) }.exceptionOrNull()

    assertTrue(failure is StoreException)
    assertEquals(backup, backupJson())
    assertEquals("Original", repository.searchNotes(group.id, day, NoteSearch("Original")).first().notes.single().note.text)
    assertTrue(repository.searchNotes(group.id, day, NoteSearch("Replacement")).first().notes.isEmpty())
  }

  @Test
  fun allocatesOrderIndependentlyPerDayGroupAndParent() = runBlocking {
    val workId = repository.addGroup("Work", "star")
    val first = repository.addNote(group.id, day, "First", created)
    val second = repository.addNote(group.id, day, "Second", created)
    val anotherDay = day.plusDays(1)
    val forAnotherDay = repository.addNote(group.id, anotherDay, "Another day", created)
    val forAnotherGroup = repository.addNote(workId, day, "Another group", created)

    val firstChild = repository.addChildNote(first, "First child", created)
    val secondChild = repository.addChildNote(first, "Second child", created)
    val onlyChild = repository.addChildNote(second, "Only child", created)

    val result = notes()
    assertEquals(listOf(second to 2L, first to 1L), result.map { it.note.id to it.note.sortOrder })
    assertEquals(listOf(onlyChild to 1L), result[0].children.map { it.id to it.sortOrder })
    assertEquals(
      listOf(secondChild to 2L, firstChild to 1L),
      result[1].children.map { it.id to it.sortOrder },
    )
    val otherDayNote = notes(selectedDay = anotherDay).single().note
    assertEquals(forAnotherDay to 1L, otherDayNote.id to otherDayNote.sortOrder)
    val otherGroupNote = notes(groupId = workId).single().note
    assertEquals(forAnotherGroup to 1L, otherGroupNote.id to otherGroupNote.sortOrder)
  }

  @Test
  fun allocatesDistinctPositionsForConcurrentInserts() = runBlocking {
    val ids = (1..8).map { number ->
      async { repository.addNote(group.id, day, "Note $number", created) }
    }.awaitAll()

    val notes = notes().map(NoteWithChildren::note)
    assertEquals(ids.toSet(), notes.map(Note::id).toSet())
    assertEquals((8L downTo 1L).toList(), notes.map(Note::sortOrder))
  }

  @Test
  fun promotesChildImmediatelyAboveItsParentInTheSameGroupAndDay() = runBlocking {
    val below = repository.addNote(group.id, day, "Below", created)
    val parent = repository.addNote(group.id, day, "Parent", created)
    val above = repository.addNote(group.id, day, "Above", created)
    val sibling = repository.addChildNote(parent, "Sibling", created)
    val child = repository.addChildNote(parent, "Draft", created)
    repository.updateNote(child, "Promoted", created)
    val original = checkNotNull(visibleNote(child))

    repository.promoteChildNote(child)
    repository.promoteChildNote(child)
    session.close()
    openRepository()

    val entries = notes()
    assertEquals(listOf(above, child, parent, below), entries.map { it.note.id })
    assertEquals(original.copy(groupId = group.id, day = day, parentId = null, sortOrder = 3L), entries[1].note)
    assertEquals(listOf(sibling), entries[2].children.map(Note::id))
    assertEquals(listOf(entries[1]), repository.searchNotes(group.id, day, NoteSearch("Promoted")).first().notes)
  }

  @Test
  fun undoPromotionRestoresTheChildWhenItsOldPositionHasBeenReused() = runBlocking {
    val parent = repository.addNote(group.id, day, "Parent", created)
    val first = repository.addChildNote(parent, "First", created)
    val child = repository.addChildNote(parent, "Child", created)
    val original = checkNotNull(visibleNote(child))
    val promotion = checkNotNull(repository.promoteChildNote(child))
    val latest = repository.addChildNote(parent, "Latest", created)

    repository.undoPromotion(promotion)

    val entry = notes().single()
    assertEquals(parent, entry.note.id)
    assertEquals(listOf(latest, child, first), entry.children.map(Note::id))
    assertEquals(original, entry.children[1])
  }

  @Test
  fun transfersRootToTopOfSameDayWithAllChildren() = runBlocking {
    val destination = repository.addGroup("Work", "star")
    repository.addNote(destination, day, "Already here", created)
    val existing = notes(groupId = destination).single()
    val root = repository.addNote(group.id, day, "Parent", created)
    repository.addChildNote(root, "First child", created)
    repository.addChildNote(root, "Second child", created)
    val original = notes().single()

    repository.transferRootNote(root, group.id, day, destination, day)

    val moved = original.copy(note = original.note.copy(groupId = destination, sortOrder = 2L))
    assertTrue(notes().isEmpty())
    assertEquals(listOf(moved, existing), notes(groupId = destination))
    assertTrue(repository.searchNotes(group.id, day, NoteSearch("child")).first().notes.isEmpty())
    assertEquals(listOf(moved), repository.searchNotes(destination, day, NoteSearch("child")).first().notes)
  }

  @Test
  fun transfersRootToTopOfAnotherDayWithAllChildren() = runBlocking {
    val targetDay = day.minusDays(1)
    repository.addNote(group.id, targetDay, "Existing", created)
    val existing = notes(selectedDay = targetDay).single()
    val root = repository.addNote(group.id, day, "Parent", created)
    repository.addChildNote(root, "First child", created)
    repository.addChildNote(root, "Second child", created)
    val original = notes().single()

    repository.transferRootNote(root, group.id, day, group.id, targetDay)

    val moved = original.copy(note = original.note.copy(day = targetDay, sortOrder = 2L))
    assertTrue(notes().isEmpty())
    assertEquals(listOf(moved, existing), notes(selectedDay = targetDay))
    assertEquals(setOf(targetDay), repository.observeNoteDays(group.id).first())
    assertTrue(repository.searchNotes(group.id, day, NoteSearch("child")).first().notes.isEmpty())
    assertEquals(listOf(moved), repository.searchNotes(group.id, targetDay, NoteSearch("child")).first().notes)
  }

  @Test
  fun movesRootNotesAcrossGapsAndPersistsOnlyTheirPositions() = runBlocking {
    val workId = repository.addGroup("Work", "star")
    val anotherDay = day.minusDays(1)
    repository.addNote(workId, day, "Another group", created)
    repository.addNote(group.id, anotherDay, "Another day", created)
    val first = repository.addNote(group.id, day, "First", created)
    val gap = repository.addNote(group.id, day, "Deleted", created)
    val third = repository.addNote(group.id, day, "Third", created)
    val fourth = repository.addNote(group.id, day, "Fourth", created)
    repository.deleteNote(gap)
    val child = repository.addChildNote(first, "First child", created)
    repository.addChildNote(first, "Second child", created)
    val updated = NoteTimestamp.now(Clock.fixed(instant.plusSeconds(60), ZoneId.of("Asia/Tokyo")))
    repository.updateNote(first, "Edited first", updated)

    val otherGroup = notes(groupId = workId)
    val otherDay = notes(selectedDay = anotherDay)
    val original = notes().associateBy { it.note.id }
    repository.moveRootNote(first, -2)
    assertEquals(listOf(first, fourth, third), notes().map { it.note.id })

    repository.moveRootNote(fourth, 1)
    repository.moveRootNote(first, -1)
    repository.moveRootNote(fourth, 1)
    repository.moveRootNote(child, -1)

    session.close()
    openRepository()

    val expectedOrder = listOf(first to 4L, third to 3L, fourth to 1L)
    val expected = expectedOrder.map { (id, order) ->
      val entry = original.getValue(id)
      entry.copy(note = entry.note.copy(sortOrder = order))
    }
    assertEquals(expected, notes())
    assertEquals(otherGroup, notes(groupId = workId))
    assertEquals(otherDay, notes(selectedDay = anotherDay))

    val newest = repository.addNote(group.id, day, "Newest", created)
    assertEquals(listOf(newest, first, third, fourth), notes().map { it.note.id })
    assertEquals(5L, notes().first().note.sortOrder)
  }

  @Test
  fun movesOnlyChildrenOfTheSelectedParentAndPreservesTheirPositionsAfterReopen() = runBlocking {
    val parent = repository.addNote(group.id, day, "Parent", created)
    val otherParent = repository.addNote(group.id, day, "Other parent", created)
    val otherChild = repository.addChildNote(otherParent, "Other first", created)
    repository.addChildNote(otherParent, "Other second", created)
    val first = repository.addChildNote(parent, "First", created)
    val gap = repository.addChildNote(parent, "Deleted", created)
    val third = repository.addChildNote(parent, "Third", created)
    val fourth = repository.addChildNote(parent, "Fourth", created)
    repository.deleteNote(gap)
    editBackupNotes { entries ->
      (0 until entries.length()).map(entries::getJSONObject).single { it.getLong("id") == first }
        .put("sortOrder", 0)
    }
    val original = notes()
    val originalChildren = original.single { it.note.id == parent }.children.associateBy(Note::id)

    repository.moveChildNote(parent, first, -2)
    assertEquals(listOf(first, fourth, third), notes().single { it.note.id == parent }.children.map(Note::id))

    repository.moveChildNote(parent, first, 1)
    repository.moveChildNote(parent, third, 1)
    repository.moveChildNote(parent, otherChild, -1)
    repository.moveChildNote(parent, parent, 1)

    session.close()
    openRepository()

    val expectedChildren = listOf(fourth to 4L, first to 3L, third to 0L).map { (id, order) ->
      originalChildren.getValue(id).copy(sortOrder = order)
    }
    val expected = original.map { entry ->
      if (entry.note.id == parent) entry.copy(children = expectedChildren) else entry
    }
    assertEquals(expected, notes())
  }

  @Test
  fun preservesArchiveDayAndRecordedTimesAcrossDeviceTimeZoneChange() = runBlocking {
    val originalZone = TimeZone.getDefault()
    try {
      val rootId = repository.addNote(group.id, day, "Archive note", created)
      val childId = repository.addChildNote(rootId, "\nArchive child  ", created)
      assertNull(notes().single().note.updatedAt)

      TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"))
      val updated = NoteTimestamp.now(Clock.fixed(instant.plusSeconds(3600), ZoneId.systemDefault()))
      repository.updateNote(rootId, "  Edited archive note\n", updated)
      repository.updateNote(rootId, "\tEdited archive note ", created)
      session.close()
      openRepository()

      val saved = notes().single()
      assertEquals("Edited archive note", saved.note.text)
      assertEquals(day, saved.note.day)
      assertEquals(created.dateTime, saved.note.createdAt)
      assertEquals(created.zoneId, saved.note.createdZoneId)
      assertEquals(updated.dateTime, saved.note.updatedAt)
      assertEquals(updated.zoneId, saved.note.updatedZoneId)
      assertEquals(1L, saved.note.sortOrder)
      val child = saved.children.single()
      assertEquals(childId, child.id)
      assertEquals("Archive child", child.text)
      assertNull(child.day)
      assertEquals(created.dateTime, child.createdAt)
      assertEquals(created.zoneId, child.createdZoneId)
      assertNull(child.updatedAt)
      assertNull(child.updatedZoneId)
      assertTrue(notes(selectedDay = created.dateTime.toLocalDate()).isEmpty())
    } finally {
      TimeZone.setDefault(originalZone)
    }
  }

  @Test
  fun rejectsAddingBelowChildAndCascadesDeletionThroughSubtree() = runBlocking {
    val rootId = repository.addNote(group.id, day, "Root", created)
    val childId = repository.addChildNote(rootId, "Child", created)
    val siblingId = repository.addChildNote(rootId, "Sibling", created)
    val failure = runCatching {
      repository.addChildNote(childId, "Unsupported in the app", created)
    }.exceptionOrNull()
    assertTrue(failure is StoreException)

    val grandchildId = siblingId + 1
    editBackupNotes { entries ->
      entries.put(JSONObject()
        .put("id", grandchildId)
        .put("text", "Deeper descendant")
        .put("createdAt", created.dateTime.toString())
        .put("createdZoneId", created.zoneId.id)
        .put("parentId", childId)
        .put("sortOrder", 1))
    }
    assertEquals(listOf(siblingId, childId), notes().single().children.map { it.id })

    assertEquals(GroupDeletionResult.HasNotes, repository.deleteGroup(group.id))

    repository.deleteNote(siblingId)
    assertNull(visibleNote(siblingId))
    assertEquals(rootId, notes().single().note.id)

    val keptRoot = repository.addNote(group.id, day, "Kept root", created)
    val selectedChild = repository.addChildNote(keptRoot, "Selected child", created)
    repository.deleteNotes(setOf(rootId, childId, selectedChild))

    val remaining = notes().single()
    assertEquals(keptRoot, remaining.note.id)
    assertTrue(remaining.children.isEmpty())
    val stored = JSONObject(backupJson()).getJSONArray("notes")
    assertEquals(1, stored.length())
    assertEquals(keptRoot, stored.getJSONObject(0).getLong("id"))
  }

  @Test
  fun deletingAudioKeepsCaptionsOnNotesAndSubnotes() = runBlocking {
    val parent = saveVoice()
    val child = saveVoice(parent.noteId)
    repository.updateNote(parent.noteId, "Parent caption", created)
    repository.updateNote(child.noteId, "Child caption", created)

    for (audio in listOf(parent, child)) {
      checkNotNull(repository.deleteAudio(audio, "[аудио удалено]", created)).close()
      assertFalse(repository.voice.files.file(audio.uuid, "m4a").exists())
    }
    val entry = notes().single()
    assertEquals("Parent caption", entry.note.text)
    assertEquals("Child caption", entry.children.single().text)
    assertTrue(entry.audio.isEmpty())
  }

  @Test
  fun deletingAudioDeletesUncaptionedLeafNotesAndSubnotes() = runBlocking {
    val root = saveVoice()
    val parent = repository.addNote(group.id, day, "Parent", created)
    val child = saveVoice(parent)

    for (audio in listOf(root, child)) {
      checkNotNull(repository.deleteAudio(audio, "[аудио удалено]", created)).close()
      assertNull(visibleNote(audio.noteId))
      assertFalse(repository.voice.files.file(audio.uuid, "m4a").exists())
    }
    assertEquals(parent, notes().single().note.id)
  }

  @Test
  fun deletingAudioFromUncaptionedParentPreservesChildRecording() = runBlocking {
    val parent = saveVoice()
    val child = saveVoice(parent.noteId)

    checkNotNull(repository.deleteAudio(parent, "[аудио удалено]", created)).close()
    val entry = notes().single()
    assertEquals(parent.noteId, entry.note.id)
    assertEquals("[аудио удалено]", entry.note.text)
    assertEquals(child.noteId, entry.children.single().id)
    assertEquals(mapOf(child.noteId to child), entry.audio)
    assertFalse(repository.voice.files.file(parent.uuid, "m4a").exists())
    assertTrue(repository.voice.files.file(child.uuid, "m4a").exists())
  }

  @Test
  fun undoAudioDeletionRestoresTheRecordingAndTheOriginalNoteTree() = runBlocking {
    val parent = saveVoice()
    val child = saveVoice(parent.noteId)
    val leaf = saveVoice()
    val updated = created.copy(dateTime = created.dateTime.plusMinutes(1))

    suspend fun deleteAndUndo(audio: VoiceAttachment) {
      val before = notes()
      val file = repository.voice.files.file(audio.uuid, "m4a")
      val bytes = file.readBytes()
      checkNotNull(repository.deleteAudio(audio, "[аудио удалено]", updated)).use { deletion ->
        assertFalse(file.exists())
        assertTrue(notes().none { audio in it.audio.values })
        repository.voice.collectOrphans()
        deletion.undo()
      }
      assertEquals(before, notes())
      assertArrayEquals(bytes, file.readBytes())
    }

    deleteAndUndo(parent)
    deleteAndUndo(child)
    deleteAndUndo(leaf)
    repository.updateNote(child.noteId, "Caption", created)
    deleteAndUndo(child)
  }

  @Test
  fun undoAudioDeletionKeepsNewerCaptionsAndNotesInReusedPositions() = runBlocking {
    val parent = saveVoice()
    val child = saveVoice(parent.noteId)
    checkNotNull(repository.deleteAudio(child, "[аудио удалено]", created)).use { deletion ->
      val sibling = repository.addChildNote(parent.noteId, "New child", created)
      deletion.undo()
      assertEquals(listOf(sibling, child.noteId), notes().single().children.map { it.id })
    }
    checkNotNull(repository.deleteAudio(parent, "[аудио удалено]", created)).use { deletion ->
      repository.updateNote(parent.noteId, "New caption", created)
      deletion.undo()
      assertEquals("New caption", notes().single().note.text)
      assertEquals(parent, notes().single().audio[parent.noteId])
    }
  }

  @Test
  fun recoversPublishedAudioOnceAndKeepsItThroughPromotionAndTransfer() = runBlocking {
    val root = repository.addNote(group.id, day, "Parent", created)
    val uuid = beginVoiceDraft(root)
    val files = repository.voice.files
    repository.voice.mark(uuid, DraftIntent.Save)
    val duration = files.publishFixture(uuid)
    assertEquals(232L, duration)

    session.close()
    openRepository()
    assertEquals(RecordingState.Idle, recoveredController().state.value)
    assertNull(repository.voice.recover())
    assertTrue(repository.voice.drafts().isEmpty())
    assertFalse(files.file(uuid, "adts").exists())
    val entry = notes().single()
    val child = entry.children.single()
    assertEquals(VoiceAttachment(uuid, child.id, duration), entry.audio[child.id])
    repository.updateNote(child.id, " caption ", created)
    assertEquals(uuid, repository.searchNotes(group.id, day, NoteSearch("capt")).first().notes.single().audio[child.id]?.uuid)
    repository.updateNote(child.id, " ", created)
    repository.promoteChildNote(child.id)
    repository.transferRootNote(child.id, group.id, day, group.id, day.plusDays(1))
    assertEquals(uuid, notes(selectedDay = day.plusDays(1)).single().audio[child.id]?.uuid)

    val sibling = beginVoiceDraft(root)
    repository.voice.mark(sibling, DraftIntent.Save)
    assertNull(repository.voice.recover())
    repository.deleteNote(root)
    assertFalse(files.file(sibling, "m4a").exists())
    assertTrue(files.file(uuid, "m4a").exists())
  }

  @Test
  fun zipRestoreStagesNewFilesAndRollsBackOnDamage() = runBlocking {
    val uuid = beginVoiceDraft(null)
    repository.voice.mark(uuid, DraftIntent.Save)
    val waveform = RecordingWaveform().apply {
      add(100, 0)
      add(100, 32767)
    }
    assertNull(repository.voice.recover(uuid, waveform))
    val archive = ByteArrayOutputStream().also { repository.writeBackup(it, BackupFormat.ZIP) }.toByteArray()
    val original = notes().single()
    val originalBytes = repository.voice.files.file(uuid, "m4a").readBytes()
    session.close()
    assertTrue(context.deleteDatabase(databaseName))
    assertTrue(repository.voice.files.directory.deleteRecursively())
    openRepository()
    assertTrue(notes().isEmpty())
    repository.importBackup(archive.inputStream())
    val restored = notes().single()
    val attachment = restored.audio.values.single()
    assertEquals(List(32) { 0 } + List(32) { 255 }, attachment.waveform)
    assertEquals(original.note, restored.note)
    assertEquals(original.audio.values.single().copy(uuid = attachment.uuid), attachment)
    assertTrue(attachment.uuid != uuid)
    val files = repository.voice.files
    assertFalse(files.file(uuid, "m4a").exists())
    assertArrayEquals(originalBytes, files.file(attachment.uuid, "m4a").readBytes())

    // A complete manifest with unreadable AAC must leave the current database and its audio intact.
    val broken = ByteArrayOutputStream()
    java.util.zip.ZipOutputStream(broken).use { zip ->
      zip.putNextEntry(java.util.zip.ZipEntry("notes.json"))
      ZipInputStream(archive.inputStream()).use { originalZip ->
        assertEquals("notes.json", originalZip.nextEntry.name)
        originalZip.copyTo(zip)
      }
      zip.closeEntry()
      zip.putNextEntry(java.util.zip.ZipEntry("audio/$uuid.m4a"))
      zip.write(byteArrayOf(1, 2, 3))
      zip.closeEntry()
    }
    assertTrue(runCatching { repository.importBackup(broken.toByteArray().inputStream()) }.isFailure)
    assertEquals(restored, notes().single())
    assertEquals(listOf("${attachment.uuid}.m4a"), files.directory.list()?.filterNot { it == ".rolling-notes.lock" })
  }

  @Test
  fun failedMuxKeepsTheOriginalUntilRetryOrDiscard() = runBlocking {
    val uuid = beginVoiceDraft(null)
    val files = repository.voice.files
    val blockedOutput = files.file(uuid, "part")
    assertTrue(blockedOutput.mkdir())
    repository.voice.mark(uuid, DraftIntent.Save)
    val interrupted = checkNotNull(repository.voice.recover())
    assertEquals(uuid, interrupted.draft.uuid)
    assertTrue(interrupted.reason != null)
    assertEquals(232L, interrupted.durationMs)
    assertTrue(files.file(uuid, "adts").exists())
    assertEquals(DraftIntent.Save, repository.voice.drafts().single().intent)
    assertTrue(notes().isEmpty())
    assertTrue(blockedOutput.delete())
    repository.voice.mark(uuid, DraftIntent.Discard)
    session.close()
    openRepository()
    assertEquals(RecordingState.Idle, recoveredController().state.value)
    assertTrue(repository.voice.drafts().isEmpty())
    assertFalse(files.file(uuid, "adts").exists())
  }

  @Test
  fun importsLegacyJsonWithoutAnAudioFieldThroughTheBackupReader() = runBlocking {
    val json = """{
      "version":1,"groups":[{"id":7,"name":"Archive","iconKey":"star","sortOrder":1}],
      "notes":[{"id":42,"text":"Legacy","createdAt":"2026-11-23T12:00:00Z","createdZoneId":"UTC",
      "updatedAt":null,"updatedZoneId":null,"groupId":7,"parentId":null,"day":"2026-11-23","sortOrder":1}]
    }"""
    repository.importBackup(json.byteInputStream())
    val entry = notes(groupId = 7).single()
    assertEquals(42L, entry.note.id)
    assertEquals("Legacy", entry.note.text)
    assertTrue(entry.audio.isEmpty())
    assertEquals(entry, repository.searchNotes(7, day, NoteSearch("Legacy")).first().notes.single())
  }

  @Test
  fun restartAfterCommitRemovesLeftoverSourceAndKeepsOnePlayableAttachment() = runBlocking {
    val uuid = beginVoiceDraft(null)
    val raw = repository.voice.files.file(uuid, "adts")
    val bytes = raw.readBytes()
    repository.voice.mark(uuid, DraftIntent.Save)
    assertNull(repository.voice.recover())
    // Recreate the on-disk state between the database commit and unlinking the ADTS.
    raw.writeBytes(bytes)
    val committed = notes().single()
    session.close()
    openRepository()
    assertEquals(RecordingState.Idle, recoveredController().state.value)
    assertEquals(committed, notes().single())
    assertFalse(raw.exists())
    assertEquals(committed.audio.values.single().durationMs,
      m4aDurationMs(repository.voice.files.file(uuid, "m4a").path))
  }

  @Test
  fun recoveryOffersWholeFramesAndWaitsForExplicitSave() = runBlocking {
    val uuid = beginVoiceDraft(null)
    session.close()
    openRepository()
    val controller = recoveredController()
    assertEquals(RecordingState.Interrupted(232, null), controller.state.value)
    assertTrue(notes().isEmpty())
    withContext(Dispatchers.Main) { controller.finish(true) }
    withTimeout(5_000) { controller.state.first { it == RecordingState.Idle } }
    assertEquals(uuid, notes().single().audio.values.single().uuid)
  }

  @Test
  fun recoveryAllowsDiscardOfRecordingWithNoCompleteFrame() = runBlocking {
    val uuid = beginVoiceDraft(null)
    val raw = repository.voice.files.file(uuid, "adts")
    raw.writeBytes(byteArrayOf(-1, -15))
    val controller = recoveredController()
    assertEquals(RecordingState.Interrupted(0, null), controller.state.value)
    withContext(Dispatchers.Main) { controller.finish(false) }
    withTimeout(5_000) { controller.state.first { it == RecordingState.Idle } }
    assertTrue(notes().isEmpty())
    assertFalse(raw.exists())
  }

  private suspend fun recoveredController(): RecordingController {
    val controller = withContext(Dispatchers.Main) { RecordingController(context, repository.voice) }
    withTimeout(5_000) { controller.state.first { it != RecordingState.Busy } }
    return controller
  }

  private suspend fun saveVoice(parent: Long? = null): VoiceAttachment {
    val uuid = beginVoiceDraft(parent)
    repository.voice.mark(uuid, DraftIntent.Save)
    assertNull(repository.voice.recover())
    return notes().flatMap { it.audio.values }.single { it.uuid == uuid }
  }

  private suspend fun beginVoiceDraft(parent: Long?): String {
    val uuid = UUID.randomUUID().toString()
    repository.voice.begin(VoiceDraft(uuid, group.id, day, parent, created.dateTime, created.zoneId))
    repository.voice.files.file(uuid, "adts").writeSilentAdts(frames = 10, truncatedTail = true)
    return uuid
  }

  private fun openRepository() {
    val db = context.getDatabasePath(databaseName)
    val files = VoiceFiles(File(context.filesDir, "$databaseName-audio"))
    session = StoreSession {
      Files.createDirectories(db.parentFile!!.toPath())
      NotesStore(db.absolutePath, files.directory.absolutePath)
    }
    repository = RustNotesRepository(session, context.getSharedPreferences(databaseName, Context.MODE_PRIVATE), VoiceStorage(session, files))
  }

  // Seed legacy data through the app's SQLite build. Android's system SQLite may lack FTS5.
  private suspend fun editBackupNotes(edit: (JSONArray) -> Unit) {
    val backup = JSONObject(backupJson())
    edit(backup.getJSONArray("notes"))
    repository.importBackup(backup.toString().byteInputStream())
  }

  private suspend fun visibleNote(id: Long): Note? =
    notes().flatMap { listOf(it.note) + it.children }.find { it.id == id }

  private suspend fun backupJson() = ByteArrayOutputStream().also {
    repository.writeBackup(it, BackupFormat.JSON)
  }.toString(Charsets.UTF_8.name())

  private suspend fun notes(groupId: Long = group.id, selectedDay: LocalDate = day): List<NoteWithChildren> =
    withTimeout(5_000) { repository.observeNotes(groupId, selectedDay).first() }
}
