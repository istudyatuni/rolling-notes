package io.github.istudyatuni.notes.article

import io.github.istudyatuni.notes.R
import io.github.istudyatuni.notes.data.ArticlePreview
import io.github.istudyatuni.notes.data.Note
import io.github.istudyatuni.notes.data.StoreSession
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import uniffi.rolling_notes_ffi.ArticleImageMetadata
import uniffi.rolling_notes_ffi.SavedArticle
import uniffi.rolling_notes_ffi.ArticlePreview as StoreArticlePreview

internal class ArticleCache(
  private val session: StoreSession,
  val directory: File,
  downloader: ArticleDownloader? = null,
  val settings: StateFlow<ArticleSettings> = MutableStateFlow(ArticleSettings()),
  private val message: (Int) -> Unit,
) {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private val downloader by lazy { downloader ?: ArticleDownloader() }
  // Limit whole articles as well as requests so a bulk refresh bounds the number
  // of extracted pages and image queues held in memory.
  private val downloadSlots = Semaphore(2)
  val saved = session.observe { savedArticles() }
  private val active = MutableStateFlow<Set<Pair<Long, HttpUrl>>>(emptySet())
  val downloads = active.asStateFlow()
  private val pendingReports = MutableStateFlow<List<DownloadReport>>(emptyList())
  val reports = pendingReports.asStateFlow()

  fun dismissReport(report: DownloadReport) {
    pendingReports.value -= report
  }

  fun download(note: Note, url: HttpUrl, previous: ArticlePreview? = null) =
    download(note.id, note.text, url, previous?.uuid, previous?.storedUrl ?: url.toString())

  fun refresh(articles: List<SavedArticle>) {
    for (article in articles) {
      val stored = article.preview
      val url = stored.url.toHttpUrlOrNull()
      if (url == null) {
        pendingReports.value += DownloadReport(stored.url.safeImageUrl(), DownloadIssue(R.string.download_bad_url))
        continue
      }
      download(article.noteId, article.noteText, url, stored.uuid, stored.url)
    }
  }

  private fun download(noteId: Long, text: String, url: HttpUrl, previous: String?, storedUrl: String) {
    val options = settings.value
    val key = noteId to url
    if (key in active.value) return
    active.value += key
    val generation = session.restoreGeneration
    scope.launch {
      try {
        val article = downloadSlots.withPermit {
          stage { temp ->
            val images = previous?.let { uuid ->
              val metadata = session.read { articleImageMetadata(uuid) }
              if (metadata.any { it.compressedHash != null }) PreviousImages(File(directory, uuid), metadata) else null
            }
            val result = downloader.download(url, temp, images, options)
            val stored = StoreArticlePreview(
              UUID.randomUUID().toString(), storedUrl, result.title, result.size, result.hadDownloadErrors,
            )
            publish(temp, noteId, text, previous, stored, result.imageMetadata, generation)
            result
          }
        }
        if (article.hadDownloadErrors) {
          pendingReports.value += DownloadReport(url.displayUrl(), article = article)
        }
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        pendingReports.value += DownloadReport(url.displayUrl(), failure = e.downloadIssue())
      } finally {
        active.value -= key
      }
    }
  }

  suspend fun <T> stage(block: suspend (File) -> T): T = withContext(Dispatchers.IO) {
    val staging = Files.createDirectories(File(directory, "staging").toPath())
    val temp = Files.createTempDirectory(staging, "article").toFile()
    try {
      block(temp)
    } finally {
      temp.deleteRecursively()
    }
  }

  // Publish a complete new version. saveArticle checks that the note and the
  // previous article still match, then removes the old directory after commit.
  private suspend fun publish(
    temp: File, noteId: Long, text: String, previous: String?, stored: StoreArticlePreview,
    imageMetadata: List<ArticleImageMetadata>, generation: Long,
  ) {
    session.write {
      if (generation != session.restoreGeneration) throw DownloadFailure(DownloadIssue(R.string.download_restored))
      val target = File(directory, stored.uuid)
      Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
      try {
        saveArticle(noteId, text, previous, stored, imageMetadata)
      } catch (e: Exception) {
        target.deleteRecursively()
        throw e
      }
    }
  }

  suspend fun replaceImages(article: SavedArticle, replacements: Map<String, File>) {
    if (replacements.isEmpty()) return
    val generation = session.restoreGeneration
    val previous = article.preview
    stage { temp ->
      val original = File(directory, previous.uuid)
      val metadata = session.read { articleImageMetadata(previous.uuid) }.associateBy { it.index }.toMutableMap()
      val files = checkNotNull(original.listFiles())
      check(files.sumOf { it.length() } == previous.sizeBytes)
      check(replacements.all { (name, replacement) ->
        name.toIntOrNull() != null && replacement.length() in 1 until File(original, name).length()
      })
      var size = 0L
      for (file in files) {
        val replacement = replacements[file.name]
        val saved = (replacement ?: file).copyTo(File(temp, file.name))
        size += saved.length()
        if (replacement != null) {
          val index = file.name.toUByte()
          // For legacy downloads, capture the original before its first compression.
          val entry = metadata[index] ?: ArticleImageMetadata(
            index = index, urlHash = null, originalHash = file.readBytes().sha256(),
            compressedHash = null, etag = null, lastModified = null,
          )
          metadata[index] = entry.copy(compressedHash = saved.readBytes().sha256())
        }
      }
      check(size < previous.sizeBytes)
      val stored = previous.copy(uuid = UUID.randomUUID().toString(), sizeBytes = size)
      publish(temp, article.noteId, article.noteText, previous.uuid, stored, metadata.values.toList(), generation)
    }
  }

  fun delete(article: ArticlePreview) = delete(listOf(article.uuid))

  fun delete(uuids: List<String>) {
    scope.launch {
      try {
        session.write { deleteArticles(uuids) }
      } catch (e: CancellationException) {
        throw e
      } catch (_: Exception) {
        message(R.string.article_delete_failed)
      }
    }
  }
}
