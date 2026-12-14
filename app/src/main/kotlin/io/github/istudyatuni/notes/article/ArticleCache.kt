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
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import uniffi.rolling_notes_ffi.ArticlePreview as StoreArticlePreview

internal class ArticleCache(
  private val session: StoreSession,
  val directory: File,
  private val message: (Int) -> Unit,
) {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private val downloader by lazy { ArticleDownloader() }
  private val active = MutableStateFlow<Set<Pair<Long, HttpUrl>>>(emptySet())
  val downloads = active.asStateFlow()

  fun download(note: Note, url: HttpUrl, previous: ArticlePreview? = null) {
    val key = note.id to url
    if (key in active.value) return
    active.value += key
    val generation = session.restoreGeneration
    scope.launch {
      try {
        val incomplete = withContext(Dispatchers.IO) {
          val staging = File(directory, "staging")
          Files.createDirectories(staging.toPath())
          val temp = Files.createTempDirectory(staging.toPath(), "download").toFile()
          try {
            val result = downloader.download(url, temp)
            val uuid = UUID.randomUUID().toString()
            val target = File(directory, uuid)
            val stored = StoreArticlePreview(uuid, previous?.storedUrl ?: url.toString(), result.title, result.size)
            session.write {
              check(generation == session.restoreGeneration)
              Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
              try {
                saveArticle(note.id, note.text, previous?.uuid, stored)
              } catch (e: Exception) {
                target.deleteRecursively()
                throw e
              }
            }
            result.incomplete
          } finally {
            temp.deleteRecursively()
          }
        }
        if (incomplete) message(R.string.article_missing_images)
      } catch (e: CancellationException) {
        throw e
      } catch (_: Exception) {
        message(R.string.article_download_failed)
      } finally {
        active.value -= key
      }
    }
  }

  fun delete(article: ArticlePreview) {
    scope.launch {
      try {
        session.write { deleteArticles(listOf(article.uuid)) }
      } catch (e: CancellationException) {
        throw e
      } catch (_: Exception) {
        message(R.string.article_delete_failed)
      }
    }
  }
}
