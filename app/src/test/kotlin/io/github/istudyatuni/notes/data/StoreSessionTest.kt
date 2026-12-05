package io.github.istudyatuni.notes.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import uniffi.rolling_notes_ffi.NotesStore

class StoreSessionTest {
  @get:Rule val folder = TemporaryFolder()

  @Test fun committedChangeReachesObserverWhenWriterIsCancelled() = runBlocking {
    val database = folder.root.resolve("notes.db")
    val audio = folder.newFolder("audio")
    val open = { NotesStore(database.absolutePath, audio.absolutePath) }
    StoreSession(open).use { session ->
      withTimeout(10_000) {
        val firstSnapshot = CompletableDeferred<Unit>()
        val snapshots = async {
          session.observe { groups().map { it.name } }
            .onEach { firstSnapshot.complete(Unit) }.take(2).toList()
        }
        firstSnapshot.await()
        val writer = launch {
          val caller = currentCoroutineContext().job
          session.write {
            addGroup("New group", "folder")
            caller.cancel()
          }
        }
        writer.join()
        assertTrue(writer.isCancelled)
        val (before, after) = snapshots.await()
        assertFalse("New group" in before)
        assertEquals(1, after.count { it == "New group" })
      }
    }
    StoreSession(open).use { reopened ->
      assertTrue(reopened.read { groups().any { it.name == "New group" } })
    }
  }
}
