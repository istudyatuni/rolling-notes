package io.github.istudyatuni.notes.data

import java.io.Closeable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import uniffi.rolling_notes_ffi.NotesStore

internal class StoreSession(open: () -> NotesStore) : Closeable {
  private val store = lazy(LazyThreadSafetyMode.NONE, open)
  private val revision = MutableStateFlow(0L)
  private var closed = false
  // Restoring a backup can reuse a note ID while an article is downloading.
  @Volatile internal var restoreGeneration = 0L

  suspend fun <T> read(block: NotesStore.() -> T): T = withContext(Dispatchers.IO) {
    synchronized(this@StoreSession) {
      ensureActive()
      check(!closed) { "Store session is closed" }
      store.value.block()
    }
  }

  // Publish inside the IO block so cancellation on return to the caller cannot hide a commit.
  suspend fun <T> write(block: NotesStore.() -> T): T = read {
    block().also { revision.value += 1 }
  }

  fun <T> observe(block: NotesStore.() -> T): Flow<T> =
    revision.map { read(block) }.distinctUntilChanged()

  @Synchronized
  override fun close() {
    if (closed) return
    closed = true
    if (store.isInitialized()) store.value.close()
  }
}
