package io.github.istudyatuni.notes.ui.main

import android.Manifest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso.pressBack
import androidx.test.platform.app.InstrumentationRegistry
import io.github.istudyatuni.notes.MainActivity
import io.github.istudyatuni.notes.NotesApplication
import io.github.istudyatuni.notes.R
import io.github.istudyatuni.notes.data.NoteTimestamp
import io.github.istudyatuni.notes.data.durationLabel
import io.github.istudyatuni.notes.voice.RecordingState
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import uniffi.rolling_notes_ffi.m4aDurationMs

class RecordingSessionTest {
  @get:Rule val ui = createAndroidComposeRule<MainActivity>()

  private val app by lazy { ui.activity.application as NotesApplication }
  private val controller get() = app.recording
  private fun button(label: Int) = ui.onNodeWithContentDescription(app.getString(label))
  private fun action(label: Int) = ui.onNodeWithText(app.getString(label))

  @Before
  fun allowRecording() {
    InstrumentationRegistry.getInstrumentation().uiAutomation
      .grantRuntimePermission(app.packageName, Manifest.permission.RECORD_AUDIO)
    ui.waitUntil(5_000) { controller.state.value == RecordingState.Idle }
  }

  @Test
  fun backDialogAndActivityRecreationPreserveLiveAndPausedSession() {
    button(R.string.voice_add).performClick()
    try {
      ui.waitUntil(10_000) { controller.state.value is RecordingState.Live }
      val live = controller.state.value as RecordingState.Live
      assertNotNull(live.runningSince)
      button(R.string.voice_recording).assertIsDisplayed()
      val draft = runBlocking { app.voice.drafts().single() }
      pressBack()
      action(R.string.voice_return).assertIsDisplayed()
      ui.activityRule.scenario.recreate()
      action(R.string.voice_return).assertIsDisplayed().performClick()
      assertEquals(live, controller.state.value)
      button(R.string.voice_pause).performClick()
      val paused = controller.state.value as RecordingState.Live
      assertNull(paused.runningSince)
      assertEquals(0, paused.peak.value)
      button(R.string.voice_recording).assertTextEquals(durationLabel(paused.accumulated))
      pressBack()
      ui.activityRule.scenario.recreate()
      action(R.string.voice_return).assertIsDisplayed()
      assertEquals(paused.accumulated, (controller.state.value as RecordingState.Live).duration())
      assertEquals(draft, runBlocking { app.voice.drafts().single() })
      action(R.string.voice_return).performClick()
      button(R.string.voice_recording).assertTextEquals(durationLabel(paused.accumulated))
      button(R.string.voice_resume).performClick()
      button(R.string.voice_pause).assertIsDisplayed()
      pressBack()
      action(R.string.voice_delete).performClick()
      ui.waitUntil(5_000) { controller.state.value == RecordingState.Idle }
      button(R.string.voice_recording).assertDoesNotExist()
      runBlocking {
        assertTrue(app.voice.drafts().isEmpty())
        val roots = app.notesRepository.observeNotes(draft.groupId, draft.day).first()
        assertFalse(roots.any { entry -> entry.audio.values.any { it.uuid == draft.uuid } })
      }
    } finally {
      // Release the microphone if an assertion failed while the service was recording.
      ui.runOnUiThread { controller.finish(false) }
    }
  }

  @Test
  fun savesPausedRecordingIntoItsOriginalSubnoteFromBackDialog() {
    val repo = app.notesRepository
    val day = LocalDate.of(2025, 1, 10)
    val group = runBlocking { repo.observeGroups().first().first() }
    val parent = runBlocking { repo.addNote(group.id, day, "Voice test", NoteTimestamp.now()) }
    try {
      ui.runOnUiThread { controller.start(group.id, day, parent) }
      ui.waitUntil(10_000) {
        val live = controller.state.value as? RecordingState.Live
        live != null && live.duration() >= 1500
      }
      val draft = runBlocking { app.voice.drafts().single() }
      button(R.string.voice_pause).performClick()
      pressBack()
      action(R.string.save_note).performClick()
      ui.waitUntil(10_000) { controller.state.value == RecordingState.Idle }
      val entry = runBlocking { repo.observeNotes(group.id, day).first().single { it.note.id == parent } }
      val child = entry.children.single()
      val audio = entry.audio.getValue(child.id)
      assertEquals("", child.text)
      assertEquals(draft.createdAt, child.createdAt)
      assertEquals(draft.uuid, audio.uuid)
      assertTrue(audio.durationMs > 0)
      assertEquals(64, audio.waveform?.size)
      assertEquals(audio.durationMs, m4aDurationMs(app.voice.files.file(audio.uuid, "m4a").path))
    } finally {
      ui.runOnUiThread { controller.finish(false) }
      ui.waitUntil(10_000) { controller.state.value == RecordingState.Idle }
      runBlocking { repo.deleteNote(parent) }
    }
  }
}
