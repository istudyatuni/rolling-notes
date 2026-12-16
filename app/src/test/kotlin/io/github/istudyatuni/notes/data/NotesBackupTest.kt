package io.github.istudyatuni.notes.data

import java.time.ZoneId
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import uniffi.rolling_notes_ffi.ArticlePreview as StoreArticlePreview
import uniffi.rolling_notes_ffi.BackupFormat
import uniffi.rolling_notes_ffi.NotesStore
import uniffi.rolling_notes_ffi.StoreTimestamp
import uniffi.rolling_notes_ffi.ZoneValidator

class NotesBackupTest {
  @get:Rule val folder = TemporaryFolder()
  private val validator = object : ZoneValidator {
    override fun isValidZone(zoneId: String) = runCatching { ZoneId.of(zoneId) }.isSuccess
  }

  @Test
  fun readsLegacyNullsAndOmitsThemOnExport() {
    val legacy = folder.newFile("legacy.json")
    checkNotNull(javaClass.getResourceAsStream("/legacy.json")).use { source ->
      legacy.outputStream().use { source.copyTo(it) }
    }
    val exported = folder.newFile("export.json")
    NotesStore(folder.root.resolve("notes.db").path, folder.newFolder("audio").path).use { store ->
      store.importBackup(legacy.path, validator)
      val before = store.notes(7, null)
      assertEquals("Расписание", before.single().children.single().text)
      store.exportBackup(exported.path, BackupFormat.JSON)
      assertFalse(exported.readText().contains(":null"))
      store.importBackup(exported.path, validator)
      assertEquals(before, store.notes(7, null))
    }
  }

  @Test
  fun choosesZipOnlyForIncludedAttachments() {
    for (include in listOf(false, true)) {
      assertEquals(BackupFormat.JSON, BackupAttachments(false, false).format(include))
      assertEquals(BackupFormat.ZIP, BackupAttachments(true, false).format(include))
    }
    assertEquals(BackupFormat.JSON, BackupAttachments(false, true).format(includeArticles = false))
    assertEquals(BackupFormat.ZIP, BackupAttachments(true, true).format(includeArticles = false))
    assertEquals(BackupFormat.ZIP_WITH_ARTICLES, BackupAttachments(false, true).format(includeArticles = true))
    assertEquals(BackupFormat.ZIP_WITH_ARTICLES, BackupAttachments(true, true).format(includeArticles = true))
  }

  @Test
  fun restoresAnOfflineArticleIntoAFreshStore() {
    val url = "https://example.org/news"
    val html = "<p>Новости</p>"
    val backup = folder.newFile("backup.zip")
    NotesStore(folder.root.resolve("notes.db").path, folder.newFolder("audio").path).use { store ->
      val articles = folder.newFolder("articles")
      store.attachArticles(articles.path)
      val id = store.addNote(store.groups().first().id, "2026-12-01", url, StoreTimestamp("2026-12-01T10:00Z", "UTC"))
      val uuid = UUID.randomUUID().toString()
      val page = articles.resolve(uuid).apply { mkdir() }.resolve("article.html")
      page.writeText(html)
      store.saveArticle(id, url, null, StoreArticlePreview(uuid, url, "События недели", page.length(), false), emptyList())
      val attachments = BackupAttachments(store.hasAudio(), store.hasArticles())
      store.exportBackup(backup.path, attachments.format(includeArticles = true))
    }

    NotesStore(folder.root.resolve("restored.db").path, folder.newFolder("more-audio").path).use { store ->
      val articles = folder.newFolder("restored-articles")
      store.attachArticles(articles.path)
      store.importBackup(backup.path, validator)
      assertTrue(store.hasArticles())
      val group = store.groups().first().id
      val article = store.notes(group, null).single().note.articles.single()
      val result = store.searchNotes(group, null, "событ", null)
      assertEquals(article, result.trees.single().note.articles.single())
      assertTrue(store.searchNotes(group, null, "Новости", null).trees.isEmpty())
      assertEquals(url, article.url)
      assertEquals(html, articles.resolve(article.uuid).resolve("article.html").readText())
    }
  }
}
