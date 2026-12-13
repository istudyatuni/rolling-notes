package io.github.istudyatuni.notes.data

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import io.github.istudyatuni.notes.ui.tagBackground
import io.github.istudyatuni.notes.ui.tagContentColor
import io.github.istudyatuni.notes.ui.tagPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import uniffi.rolling_notes_ffi.NewTag as StoreNewTag
import uniffi.rolling_notes_ffi.NotesStore
import uniffi.rolling_notes_ffi.StoreTag
import uniffi.rolling_notes_ffi.StoreTimestamp

class TagsTest {
  @get:Rule val folder = TemporaryFolder()

  @Test
  fun readsSharedTagsAfterReopeningAndUpdatesOnlyAssignedNotes() {
    val db = folder.newFile("notes.db").path
    val audio = folder.newFolder("audio").path
    val created = StoreTimestamp("2026-12-01T10:00Z", "UTC")
    NotesStore(db, audio).use { store ->
      val root = store.addNote(1, "2026-12-01", "Root", created)
      val child = store.addChildNote(root, "Child", created)
      val shared = store.addTag("Shared", 0x001234)
      store.setNoteTags(root, listOf(shared), emptyList())
      store.setNoteTags(child, listOf(shared), listOf(StoreNewTag("Новое", 0xff0110)))
    }
    NotesStore(db, audio).use { store ->
      val usage = store.tags().single { it.tag.name == "Shared" }
      assertEquals(2L, usage.noteCount)
      assertEquals(0x001234, usage.tag.color)
      val id = usage.tag.id
      store.updateTag(id, "Renamed", 0xff0000)
      val tree = store.notes(1, null).single()
      assertEquals(listOf(StoreTag(id, "Renamed", 0xff0000)), tree.note.tags)
      assertEquals(listOf("Renamed", "Новое"), tree.children.single().tags.map { it.name })
      store.setNoteTags(tree.note.id, emptyList(), emptyList())
      assertEquals(1L, store.tags().single { it.tag.id == id }.noteCount)
      store.deleteTag(id)
      val after = store.notes(1, null).single()
      assertTrue(after.note.tags.isEmpty())
      assertEquals("Новое", after.children.single().tags.single().name)
    }
  }

  @Test
  fun chipTextMeetsMinimumContrastForPresetsAndGrayscale() {
    val colors = tagPalette + (0..255).map { it * 0x010101 }
    for (rgb in colors) {
      val background = tagBackground(rgb)
      assertEquals(1f, background.alpha, 0f)
      val foreground = tagContentColor(background)
      val luminance = background.luminance()
      val contrast = if (foreground == Color.White) 1.05f / (luminance + 0.05f) else (luminance + 0.05f) / 0.05f
      assertTrue("Contrast for #${rgb.toString(16)} was $contrast", contrast >= 4.5f)
    }
  }
}
