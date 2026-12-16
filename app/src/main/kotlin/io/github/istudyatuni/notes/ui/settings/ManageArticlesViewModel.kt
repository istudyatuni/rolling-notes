package io.github.istudyatuni.notes.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.istudyatuni.notes.R
import io.github.istudyatuni.notes.article.ArticleCache
import io.github.istudyatuni.notes.article.ImageResult
import io.github.istudyatuni.notes.article.SavedImage
import io.github.istudyatuni.notes.article.compressImages
import io.github.istudyatuni.notes.article.inspectImages
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.rolling_notes_ffi.SavedArticle

internal class ManageArticlesViewModel(val cache: ArticleCache) : ViewModel() {
  val settings = cache.settings.value
  var articles by mutableStateOf<List<SavedArticle>?>(null)
    private set
  var loadFailed by mutableStateOf(false)
    private set
  var selected by mutableStateOf(emptySet<String>())
    private set
  var inspecting by mutableStateOf<SavedArticle?>(null)
    private set
  var images by mutableStateOf<List<SavedImage>?>(null)
    private set
  var results by mutableStateOf<List<ImageResult>?>(null)
    private set
  var error by mutableStateOf<Int?>(null)
    private set
  var compressing by mutableStateOf(false)
    private set
  var saving by mutableStateOf(false)
    private set
  private var work: Job? = null
  private var decision: CompletableDeferred<Set<String>>? = null

  init {
    viewModelScope.launch {
      cache.saved.catch { loadFailed = true }.collect { entries ->
        articles = entries
        val ids = entries.mapTo(hashSetOf()) { it.preview.uuid }
        selected = selected.intersect(ids)
        if (!saving && inspecting?.preview?.uuid?.let { it !in ids } == true) closeInspector()
      }
    }
  }

  fun select(ids: Set<String>) {
    selected = ids
  }

  fun inspect(article: SavedArticle) {
    inspecting = article
    work = viewModelScope.launch {
      try {
        images = withContext(Dispatchers.IO) { inspectImages(File(cache.directory, article.preview.uuid), settings) }
      } catch (e: CancellationException) {
        throw e
      } catch (_: Exception) {
        error = R.string.article_read_failed
      }
    }
  }

  fun closeInspector() {
    if (saving) return
    work?.cancel()
    inspecting = null
    images = null
    resetCompression()
  }

  private fun resetCompression() {
    results = null
    decision = null
    compressing = false
    error = null
  }

  fun cancelCompression() {
    if (saving) return
    work?.cancel()
    resetCompression()
  }

  fun compress(selected: List<SavedImage>, quality: Int) {
    val article = inspecting ?: return
    if (compressing || results != null || selected.isEmpty()) return
    error = null
    compressing = true
    work = viewModelScope.launch {
      try {
        // Keep the staging directory alive only while the user is comparing versions.
        // Cancellation, navigating away and errors all run the same cleanup.
        cache.stage { temp ->
          val candidates = compressImages(selected, temp, quality, settings)
          val keep = withContext(Dispatchers.Main.immediate) {
            compressing = false
            results = candidates
            CompletableDeferred<Set<String>>().also { decision = it }.await()
          }
          val replacements = candidates.mapNotNull { result ->
            val name = result.original.file.name
            result.compressed?.takeIf { name in keep }?.let { name to it }
          }.toMap()
          cache.replaceImages(article, replacements)
        }
        saving = false
        inspecting = null
        images = null
        resetCompression()
      } catch (e: CancellationException) {
        throw e
      } catch (_: Exception) {
        saving = false
        resetCompression()
        error = R.string.compression_failed
      }
    }
  }

  fun keep(names: Set<String>) {
    if (names.isNotEmpty() && decision?.complete(names) == true) saving = true
  }
}
