package io.github.istudyatuni.notes.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.platform.app.InstrumentationRegistry
import io.github.istudyatuni.notes.voice.VoiceFiles
import io.github.istudyatuni.notes.voice.writeLegacyM4a
import io.github.istudyatuni.notes.voice.writeSilentAdts
import java.io.File
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.rolling_notes_ffi.NotesStore
import uniffi.rolling_notes_ffi.m4aDurationMs

class NotesMigrationTest {
  private val instrumentation = InstrumentationRegistry.getInstrumentation()
  private val day = LocalDate.parse("2026-11-26")

  @Test
  fun upgradesV2WithAnIndexedSubnoteAndAcceptsItsFirstRecording() = runBlocking {
    withRoomDatabase(2, seed = {
      execSQL("""INSERT INTO notes(id, text, createdAt, createdZoneId, parentId, sortOrder)
        VALUES (12, 'Legacy subnote', '2026-11-26T12:01:00Z', 'UTC', 11, 1)""")
    }) { repository ->
      val hit = repository.searchNotes(1, day, NoteSearch("Legacy")).first().notes.single()
      assertEquals("Parent", hit.note.text)
      assertEquals(12L, hit.children.single().id)
      assertTrue(repository.voice.drafts().isEmpty())
      assertFalse(repository.backupAttachments.first().hasAudio)

      val uuid = UUID.randomUUID().toString()
      val created = NoteTimestamp.now()
      val draft = VoiceDraft(uuid, 1, day, 11, created.dateTime, created.zoneId)
      repository.voice.begin(draft).writeSilentAdts(10)
      repository.voice.mark(uuid, DraftIntent.Save)
      assertNull(repository.voice.recover())
      val tree = repository.observeNotes(1, day).first().single()
      assertEquals(2, tree.children.size)
      val audio = tree.audio.values.single()
      assertEquals(232L, audio.durationMs)
      assertEquals(uuid, audio.uuid)
      assertEquals(11L, tree.children.single { it.id == audio.noteId }.parentId)
    }
  }

  @Test
  fun opensV4WithExistingAudioAndFinishesAnInterruptedRecording() = runBlocking {
    val existing = UUID.randomUUID().toString()
    val interrupted = UUID.randomUUID().toString()
    val waveform = ByteArray(64) { (255 - it).toByte() }
    lateinit var existingFile: ByteArray
    withRoomDatabase(4, seed = { files ->
      val recording = files.file(existing, "m4a")
      recording.writeLegacyM4a(frames = 10)
      val duration = m4aDurationMs(recording.path)
      assertEquals(232L, duration)
      existingFile = recording.readBytes()
      execSQL("INSERT INTO audio(uuid, noteId, durationMs, waveform) VALUES (?, 11, ?, ?)",
        arrayOf(existing, duration, waveform))
      execSQL("""INSERT INTO voice_drafts(uuid, groupId, day, parentId, createdAt, createdZoneId, intent)
        VALUES (?, 1, '2026-11-26', 11, '2026-11-26T12:01:00Z', 'UTC', 'Record')""", arrayOf(interrupted))
      files.file(interrupted, "adts").writeSilentAdts(15, truncatedTail = true)
    }) { repository ->
      val voice = repository.voice
      voice.collectOrphans()
      val hit = repository.searchNotes(1, day, NoteSearch("Parent")).first().notes.single()
      assertEquals(VoiceAttachment(existing, 11, 232, waveform.map { it.toInt() and 255 }), hit.audio[11L])
      assertArrayEquals(existingFile, voice.files.file(existing, "m4a").readBytes())

      val draft = voice.drafts().single()
      assertEquals(interrupted, draft.uuid)
      assertEquals(DraftIntent.Record, draft.intent)
      assertEquals(11L, draft.parentId)
      assertEquals(348L, voice.recordedMs(interrupted))
      voice.mark(interrupted, DraftIntent.Save)
      assertNull(voice.recover())

      assertTrue(voice.drafts().isEmpty())
      val tree = repository.observeNotes(1, day).first().single()
      val childId = tree.children.single().id
      assertEquals(VoiceAttachment(interrupted, childId, 348), tree.audio[childId])
      assertTrue(voice.files.file(interrupted, "m4a").isFile)
      assertFalse(voice.files.file(interrupted, "adts").exists())
      assertArrayEquals(existingFile, voice.files.file(existing, "m4a").readBytes())
    }
  }

  private suspend fun withRoomDatabase(
    version: Int,
    seed: SQLiteDatabase.(VoiceFiles) -> Unit,
    verify: suspend (RustNotesRepository) -> Unit,
  ) {
    val context = instrumentation.targetContext
    val name = "migration-${UUID.randomUUID()}"
    val files = VoiceFiles(File(context.cacheDir, name))
    try {
      context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
        val schemaFile = "io.github.istudyatuni.notes.data.NotesDatabase/$version.json"
        val schema = instrumentation.context.assets.open(schemaFile).bufferedReader().use {
          JSONObject(it.readText()).getJSONObject("database")
        }
        val entities = schema.getJSONArray("entities")
        for (i in 0 until entities.length()) {
          val entity = entities.getJSONObject(i)
          val table = entity.getString("tableName")
          fun create(sql: String) = db.execSQL(sql.replace("\${TABLE_NAME}", table))
          create(entity.getString("createSql"))
          entity.optJSONArray("indices")?.let { indices ->
            for (j in 0 until indices.length()) create(indices.getJSONObject(j).getString("createSql"))
          }
          entity.optJSONArray("contentSyncTriggers")?.let { triggers ->
            for (j in 0 until triggers.length()) create(triggers.getString(j))
          }
        }
        val setup = schema.getJSONArray("setupQueries")
        for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
        db.version = version
        db.execSQL("INSERT INTO note_groups(id, name, iconKey, sortOrder) VALUES (1, 'Archive', 'star', 1)")
        db.execSQL("""INSERT INTO notes(id, text, createdAt, createdZoneId, groupId, day, sortOrder)
          VALUES (11, 'Parent', '2026-11-26T12:00:00Z', 'UTC', 1, '2026-11-26', 1)""")
        db.seed(files)
      }
      StoreSession { NotesStore(context.getDatabasePath(name).absolutePath, files.directory.absolutePath) }.use { session ->
        verify(RustNotesRepository(session, context.getSharedPreferences(name, Context.MODE_PRIVATE), VoiceStorage(session, files)))
      }
    } finally {
      context.deleteDatabase(name)
      context.deleteSharedPreferences(name)
      files.directory.deleteRecursively()
    }
  }
}
