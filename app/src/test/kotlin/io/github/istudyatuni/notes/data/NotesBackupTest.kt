package io.github.istudyatuni.notes.data

import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class NotesBackupTest {
  @Test
  fun readsLegacyNullsAndOmitsThemOnExport() {
    val legacy = """
      {
        "version":1,
        "groups":[{"id":1,"name":null,"iconKey":"star","sortOrder":0}],
        "notes":[{
          "id":1,"text":"note","createdAt":"2026-12-01T10:00Z","createdZoneId":"UTC",
          "updatedAt":null,"updatedZoneId":null,"groupId":1,"parentId":null,"day":"2026-12-01","sortOrder":0
        }]
      }
    """.trimIndent()

    val backup = NotesBackup.readFrom(legacy.byteInputStream())
    val output = ByteArrayOutputStream()
    backup.writeTo(output)

    assertFalse(output.toString(Charsets.UTF_8.name()).contains(":null"))
    assertEquals(backup, NotesBackup.readFrom(output.toByteArray().inputStream()))
  }
}
