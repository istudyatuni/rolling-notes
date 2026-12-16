package io.github.istudyatuni.notes.article

import io.github.istudyatuni.notes.data.StoreSession
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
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
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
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

  private fun fixture(
    http: OkHttpClient? = null,
    block: suspend (StoreSession, ArticleCache) -> Unit,
  ) = runBlocking {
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
          saveArticle(id, text, null, ArticlePreview(uuid, "https://example.org/$text", text, size, true), emptyList())
        }
      }
    }
    val client = http ?: OkHttpClient.Builder().addInterceptor { chain ->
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

  @Test fun refreshReusesCompressedFilesByValidatorAndDigestEvenAfterReordering() {
    val original = "RIFF0000WEBP-original-image".toByteArray()
    val compressed = "RIFF0000WEBP-small".toByteArray()
    val second = "RIFF0000WEBP-tiny".toByteArray()
    val changed = "RIFF0000WEBP-updated-image".toByteArray()
    val modified = "Wed, 21 Oct 2015 07:28:00 GMT"
    val requests = ConcurrentLinkedQueue<Request>()
    var paths = listOf("redirect", "dated", "plain", "other")
    var plain = original
    val client = OkHttpClient.Builder().addInterceptor { chain ->
      val request = chain.request()
      requests.add(request)
      val response = Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("Fixture")
        .code(200).body(original.toResponseBody())
      when (request.url.encodedPath) {
        "/child" -> {
          val images = paths.joinToString("") { """<img src="/$it">""" }
          val page = "<article><p>${"Article text. ".repeat(80)}</p>$images</article>"
          response.body(page.toResponseBody("text/html".toMediaType()))
        }
        "/redirect" -> response.code(302).header("Location", "https://cdn.example.org/photo")
        "/photo" -> {
          response.header("ETag", "\"v1\"").header("Last-Modified", modified)
          if (request.header("If-None-Match") == "\"v1\"") response.code(304).body("".toResponseBody())
        }
        "/dated" -> {
          response.header("Last-Modified", modified)
          if (request.header("If-Modified-Since") == modified) response.code(304).body("".toResponseBody())
        }
        "/plain", "/renamed" -> response.body(plain.toResponseBody())
        "/other" -> response.header("ETag", "\"other\"")
        else -> error("Unexpected request")
      }
      response.build()
    }.build()
    fixture(client) { session, cache ->
      suspend fun current() = cache.saved.first().single { it.noteText == "child" }
      suspend fun refresh(): File {
        requests.clear()
        cache.refresh(listOf(current()))
        cache.downloads.first { it.isEmpty() }
        assertTrue(cache.reports.value.isEmpty())
        val saved = current().preview
        val dir = cache.directory.resolve(saved.uuid)
        assertEquals(dir.listFiles()!!.sumOf(File::length), saved.sizeBytes)
        return dir
      }
      fun request(path: String) = requests.single { it.url.encodedPath == path }
      refresh()
      cache.stage { temp ->
        val firstPass = listOf("0", "1", "2").associateWith { temp.resolve(it).apply { writeBytes(compressed) } }
        cache.replaceImages(current(), firstPass)
        cache.replaceImages(current(), mapOf("2" to temp.resolve("2").apply { writeBytes(second) }))
      }
      paths = listOf("other", "plain", "redirect", "dated")
      val updated = refresh()
      assertEquals(null, request("/redirect").header("If-None-Match"))
      assertEquals("\"v1\"", request("/photo").header("If-None-Match"))
      assertEquals(modified, request("/dated").header("If-Modified-Since"))
      assertEquals(null, request("/other").header("If-None-Match"))
      assertArrayEquals(original, updated.resolve("0").readBytes())
      assertArrayEquals(second, updated.resolve("1").readBytes())
      assertArrayEquals(compressed, updated.resolve("2").readBytes())
      assertArrayEquals(compressed, updated.resolve("3").readBytes())
      val uuid = current().preview.uuid
      val metadata = session.read { articleImageMetadata(uuid) }
      assertEquals(original.sha256(), metadata[1].originalHash)
      assertEquals(second.sha256(), metadata[1].compressedHash)

      // The server changed the image at the same address. A stale copy must not win.
      plain = changed
      updated.resolve("2").writeText("damaged")
      val fresh = refresh()
      assertArrayEquals(changed, fresh.resolve("1").readBytes())
      assertEquals(null, request("/photo").header("If-None-Match"))
      assertArrayEquals(original, fresh.resolve("2").readBytes())
      assertArrayEquals(compressed, fresh.resolve("3").readBytes())
      // Only a digest can connect these different URLs.
      paths = listOf("renamed")
      plain = original
      assertArrayEquals(compressed, refresh().resolve("0").readBytes())
    }
  }

  @Test fun cancelKeepsOriginalAndCommitPublishesOnlySelectedImages() = fixture { session, cache ->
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
    assertTrue(session.read { articleImageMetadata(article.preview.uuid) }.isEmpty())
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
    val metadata = session.read { articleImageMetadata(newer.preview.uuid) }.single()
    assertEquals(null, metadata.urlHash)
    assertEquals("original".toByteArray().sha256(), metadata.originalHash)
    assertEquals("new".toByteArray().sha256(), metadata.compressedHash)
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
