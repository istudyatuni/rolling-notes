package io.github.istudyatuni.notes.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class NotesMigrationTest {
  private val instrumentation = InstrumentationRegistry.getInstrumentation()
  @get:Rule val migration = MigrationTestHelper(instrumentation, NotesDatabase::class.java)

  @Test
  fun upgradesV2WithAnIndexedSubnoteAndAcceptsItsFirstAttachment() = runBlocking {
    val name = "migration-${UUID.randomUUID()}.db"
    val context = instrumentation.targetContext
    try {
      migration.createDatabase(name, 2).use { db ->
        db.execSQL("INSERT INTO note_groups(id, name, iconKey, sortOrder) VALUES (1, 'Archive', 'star', 1)")
        db.execSQL("""INSERT INTO notes(id, text, createdAt, createdZoneId, groupId, day, sortOrder)
          VALUES (11, 'Parent', '2026-11-26T12:00:00Z', 'UTC', 1, '2026-11-26', 1)""")
        db.execSQL("""INSERT INTO notes(id, text, createdAt, createdZoneId, parentId, sortOrder)
          VALUES (12, 'Legacy subnote', '2026-11-26T12:01:00Z', 'UTC', 11, 1)""")
      }
      val database = NotesDatabase.open(context, name)
      try {
        val dao = database.notesDao()
        val root = requireNotNull(dao.findNote(11))
        assertEquals("Parent", root.text)
        assertEquals(11L, dao.findNote(12)?.parentId)
        assertTrue(dao.drafts().isEmpty())
        assertTrue(dao.listAudio().isEmpty())
        val audio = VoiceAttachment(UUID.randomUUID().toString(), 12, 232)
        dao.insertAudio(audio)
        val hit = dao.observeNoteMatches(1L, root.day, "Legacy").first().single()
        assertEquals(root, hit.parent?.note)
        assertEquals(audio, hit.matched.audio)
      } finally {
        database.close()
      }
    } finally {
      context.deleteDatabase(name)
    }
  }
}
