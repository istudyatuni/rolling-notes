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
import uniffi.rolling_notes_ffi.TextMatch

class TagsTest {
  @get:Rule val folder = TemporaryFolder()

  @Test
  fun cyclingTagIncludesThenExcludesThenRemovesOnlyThatTag() {
    val initial = TagFilter.Selected(setOf(1, 2), matchAny = true, excludedIds = setOf(2))
    val included = initial.cycle(3)
    assertEquals(initial.copy(ids = setOf(1, 2, 3)), included)
    val excluded = included.cycle(3)
    assertEquals(initial.copy(ids = setOf(1, 2, 3), excludedIds = setOf(2, 3)), excluded)
    assertEquals(initial, excluded.cycle(3))
    assertEquals(TagFilter.None, TagFilter.Untagged.cycle(1).cycle(1).cycle(1))
  }

  @Test
  fun excludingTagsKeepsSelectionAndRestoresMatchModeWhenIncludedAgain() {
    val both = TagFilter.Selected(setOf(1, 2), matchAny = true)
    val mixed = both.toggleExclusion(1)
    assertEquals(setOf(2L), mixed.includedIds)
    assertEquals(setOf(1L), mixed.excludedIds)
    assertTrue(!mixed.canChooseMode)
    assertEquals(both, mixed.toggleExclusion(1))
    val excluded = mixed.toggleExclusion(2)
    assertTrue(NoteSearch(filter = excluded).active)
    assertTrue(excluded.includedIds.isEmpty())
    assertEquals(mixed, excluded.toggleExclusion(2))
    assertEquals(TagFilter.Selected(setOf(2), matchAny = true), mixed.toggle(1))
    assertEquals(mixed.toggle(1), mixed.retain(setOf(2)))
    assertEquals(excluded.toggle(2), excluded.retain(setOf(1)))
    assertEquals(TagFilter.None, excluded.toggle(1).toggle(2))
    assertEquals(TagFilter.None, excluded.retain(emptySet()))
  }

  @Test
  fun searchPassesTagConditionsAndDirectHitsAcrossUniFFI() {
    val created = StoreTimestamp("2026-12-01T10:00Z", "UTC")
    NotesStore(folder.newFile().path, folder.newFolder().path).use { store ->
      val root = store.addNote(1, "2026-12-01", "Root", created)
      val child = store.addChildNote(root, "Child", created)
      val sibling = store.addChildNote(root, "Other", created)
      val one = store.addTag("One", 0x001234)
      val two = store.addTag("Two", 0xffffff)
      store.setNoteTags(root, listOf(one), emptyList())
      store.setNoteTags(child, listOf(one, two), emptyList())
      val selected = TagFilter.Selected(setOf(one, two))
      val both = NoteSearch(filter = selected).toStoreFilters()
      val result = store.searchNotes(1, null, "", both)
      assertEquals(listOf(child), result.matchedIds)
      assertTrue(result.highlights.isEmpty())
      val text = store.searchNotes(1, null, "Hil", both)
      assertEquals(listOf(child), text.matchedIds)
      assertEquals(setOf(child), text.highlights.keys)
      assertEquals(listOf(TextMatch(1, 4)), text.highlights.getValue(child).text)
      assertEquals(listOf(child), store.searchNotes(1, null, "IL", both).matchedIds)
      assertEquals(store.notes(1, null), result.trees)
      assertTrue(store.searchNotes(1, null, "Root", both).trees.isEmpty())
      val either = NoteSearch(filter = selected.copy(matchAny = true)).toStoreFilters()
      assertEquals(listOf(root, child), store.searchNotes(1, null, "", either).matchedIds)
      val withoutTwo = NoteSearch(filter = selected.toggle(one).cycle(two)).toStoreFilters()
      assertEquals(listOf(root, sibling), store.searchNotes(1, null, "", withoutTwo).matchedIds)
      val onlyOne = NoteSearch(filter = selected.toggleExclusion(two), hasArticles = false).toStoreFilters()
      assertEquals(listOf(root), store.searchNotes(1, null, "", onlyOne).matchedIds)
      val untagged = NoteSearch(filter = TagFilter.Untagged).toStoreFilters()
      assertEquals(listOf(sibling), store.searchNotes(1, null, "oth", untagged).matchedIds)
      assertTrue(store.searchNotes(1, null, "", NoteSearch(hasArticles = true).toStoreFilters()).trees.isEmpty())
      assertTrue(store.searchNotes(1, null, "", NoteSearch(withAudio = true).toStoreFilters()).trees.isEmpty())
      assertEquals(listOf(root), store.searchNotes(1, null, "ro", null).matchedIds)
    }
  }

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
