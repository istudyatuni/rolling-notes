package io.github.istudyatuni.notes.article

import io.github.istudyatuni.notes.data.StoreSession
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import uniffi.rolling_notes_ffi.ArticlePreview
import uniffi.rolling_notes_ffi.NotesStore
import uniffi.rolling_notes_ffi.StoreTimestamp

@OptIn(ExperimentalCoroutinesApi::class)
class ArticleCacheTest {
  @get:Rule val folder = TemporaryFolder()

  private fun fixture(block: suspend (StoreSession, ArticleCache) -> Unit) = runBlocking {
    val directory = folder.newFolder("articles")
    val session = StoreSession {
      NotesStore(folder.root.resolve("notes.db").path, folder.newFolder("audio").path).apply {
        attachArticles(directory.path)
        val time = StoreTimestamp("2026-12-01T10:00Z", "UTC")
        val root = addNote(groups().first().id, "2026-12-01", "root", time)
        val child = addChildNote(root, "child", time)
        for ((id, text) in listOf(root to "root", child to "child")) {
          val uuid = UUID.randomUUID().toString()
          val dir = directory.resolve(uuid).apply { mkdir() }
          dir.resolve("article.html").writeText("<p>$text</p>")
          dir.resolve("0").writeText("original")
          dir.resolve("4").writeText("unchanged")
          val size = dir.listFiles()!!.sumOf(File::length)
          saveArticle(id, text, null, ArticlePreview(uuid, "https://example.org/$text", text, size, true))
        }
      }
    }
    val client = OkHttpClient.Builder().addInterceptor { chain ->
      val request = chain.request()
      val html = "<title>Updated</title><article><p>${"Article text. ".repeat(80)}</p></article>"
      Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("Fixture")
        .code(if (request.url.encodedPath == "/root") 404 else 200)
        .body(html.toResponseBody("text/html".toMediaType())).build()
    }.build()
    Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { main ->
      Dispatchers.setMain(main)
      try {
        session.use {
          val cache = ArticleCache(session, directory, ArticleDownloader(client)) { error("Unexpected error $it") }
          withTimeout(10_000) { withContext(Dispatchers.Main) { block(session, cache) } }
        }
      } finally {
        Dispatchers.resetMain()
      }
    }
  }

  @Test fun listTracksSizeGroupTransfersBulkRefreshAndDeletion() = fixture { session, cache ->
    val before = cache.saved.first()
    val (child, root) = before
    assertEquals("child", child.noteText)
    assertTrue(child.preview.sizeBytes > root.preview.sizeBytes)
    assertEquals(null, child.groupName)
    session.write {
      val source = groups().first().id
      val target = addGroup("Work", "folder")
      transferRootNote(root.noteId, source, "2026-12-01", target, "2026-12-01")
    }
    val moved = cache.saved.first()
    assertEquals(listOf("Work", "Work"), moved.map { it.groupName })
    cache.refresh(moved)
    cache.downloads.first { it.isEmpty() }
    val after = cache.saved.first()
    val updated = after.first { it.noteId == child.noteId }
    assertEquals("Updated", updated.preview.title)
    assertFalse(updated.preview.hadDownloadErrors)
    assertFalse(cache.directory.resolve(child.preview.uuid).exists())
    assertEquals(root.preview, after.first { it.noteId == root.noteId }.preview)
    assertEquals(root.preview.url, cache.reports.value.single().url)
    cache.delete(after.map { it.preview.uuid })
    cache.saved.first { it.isEmpty() }
    assertTrue(after.none { cache.directory.resolve(it.preview.uuid).exists() })
    assertEquals(1, session.read { notes(groups().single { it.name == "Work" }.id, null).size })
  }

  @Test fun cancelKeepsOriginalAndCommitPublishesOnlySelectedImages() = fixture { _, cache ->
    val article = cache.saved.first().first()
    val old = cache.directory.resolve(article.preview.uuid)
    try {
      cache.stage { temp ->
        temp.resolve("0").writeText("new")
        throw CancellationException()
      }
    } catch (_: CancellationException) {
      // The inspector was closed without confirming.
    }
    assertTrue(cache.directory.resolve("staging").list()!!.isEmpty())
    assertEquals(article, cache.saved.first().first())
    assertEquals("original", old.resolve("0").readText())

    cache.stage { temp ->
      temp.resolve("4").writeText("ignored")
      cache.replaceImages(article, mapOf("0" to temp.resolve("0").apply { writeText("new") }))
    }
    val newer = cache.saved.first().single { it.noteId == article.noteId }
    assertNotEquals(article.preview.uuid, newer.preview.uuid)
    assertEquals(article.preview.sizeBytes - 5, newer.preview.sizeBytes)
    assertTrue(newer.preview.hadDownloadErrors)
    assertFalse(old.exists())
    val dir = cache.directory.resolve(newer.preview.uuid)
    assertEquals("new", dir.resolve("0").readText())
    assertEquals("unchanged", dir.resolve("4").readText())
    assertEquals("<p>child</p>", dir.resolve("article.html").readText())
    assertTrue(cache.directory.resolve("staging").list()!!.isEmpty())
  }

  @Test fun staleReplacementCannotOverwriteEditedNoteOrLeakFiles() = fixture { session, cache ->
    val before = cache.saved.first()
    val article = before.first()
    session.write { updateNote(article.noteId, "changed", StoreTimestamp("2026-12-01T11:00Z", "UTC")) }
    val original = cache.directory.list()!!.filterNot { it == "staging" }.toSet()
    cache.stage { temp ->
      val candidate = temp.resolve("0").apply { writeText("new") }
      val failure = runCatching { cache.replaceImages(article, mapOf("0" to candidate)) }.exceptionOrNull()
      assertTrue(failure is uniffi.rolling_notes_ffi.StoreException.Failed)
    }
    assertEquals(before.map { it.preview }, cache.saved.first().map { it.preview })
    assertEquals(original, cache.directory.list()!!.filterNot { it == "staging" }.toSet())
    assertTrue(cache.directory.resolve("staging").list()!!.isEmpty())
  }
}
