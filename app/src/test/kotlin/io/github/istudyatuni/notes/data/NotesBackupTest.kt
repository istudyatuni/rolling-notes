package io.github.istudyatuni.notes.data

import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import uniffi.rolling_notes_ffi.MediaValidator
import uniffi.rolling_notes_ffi.NotesStore

class NotesBackupTest {
  @get:Rule val folder = TemporaryFolder()

  @Test
  fun readsLegacyNullsAndOmitsThemOnExport() {
    val legacy = folder.newFile("legacy.json")
    checkNotNull(javaClass.getResourceAsStream("/legacy.json")).use { source ->
      legacy.outputStream().use { source.copyTo(it) }
    }
    val exported = folder.newFile("export.json")
    val validator = object : MediaValidator {
      override fun isValidZone(zoneId: String) = runCatching { ZoneId.of(zoneId) }.isSuccess
      override fun audioDurationMs(path: String): Long? = error("Unexpected audio in JSON backup")
    }
    NotesStore(folder.root.resolve("notes.db").path, folder.newFolder("audio").path).use { store ->
      store.importBackup(legacy.path, validator)
      val before = store.notes(7, null)
      assertEquals("Расписание", before.single().children.single().text)
      store.exportBackup(exported.path, false)
      assertFalse(exported.readText().contains(":null"))
      store.importBackup(exported.path, validator)
      assertEquals(before, store.notes(7, null))
    }
  }
}
