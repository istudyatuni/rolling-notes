package io.github.istudyatuni.notes.voice

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import io.github.istudyatuni.notes.R
import io.github.istudyatuni.notes.data.DraftIntent
import io.github.istudyatuni.notes.data.NoteTimestamp
import io.github.istudyatuni.notes.data.VoiceDraft
import io.github.istudyatuni.notes.data.VoiceStorage
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal sealed interface RecordingState {
  data object Busy : RecordingState
  data object Idle : RecordingState
  data class Live(val accumulated: Long, val runningSince: Long?) : RecordingState {
    fun duration() = accumulated + (runningSince?.let { SystemClock.elapsedRealtime() - it } ?: 0L)
  }
  data class Interrupted(val duration: Long, val reason: String?) : RecordingState
  data class Failed(val reason: String) : RecordingState
}

// Process-scoped so activity recreation reattaches to the same service and pending operation.
// Commands and recorder callbacks run on the main thread. File work is serialized by VoiceStorage.
internal class RecordingController(private val context: Context, private val storage: VoiceStorage) {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private val mutableState = MutableStateFlow<RecordingState>(RecordingState.Busy)
  val state = mutableState.asStateFlow()
  val playback = VoicePlayback(storage.files, scope)
  private var current: VoiceDraft? = null
  private var service: RecordingService? = null
  private var waveform: RecordingWaveform? = null

  init { recover() }

  fun recover() {
    mutableState.value = RecordingState.Busy
    scope.launch {
      try {
        storage.exclusive { storage.collectOrphans() }
        for (draft in storage.drafts()) {
          if (current?.uuid != draft.uuid) waveform = null
          current = draft
          when (draft.intent) {
            DraftIntent.Record -> {
              showInterrupted(draft, null)
              return@launch
            }
            DraftIntent.Save -> storage.save(draft.uuid, waveform)
            DraftIntent.Discard -> storage.discard(draft.uuid)
          }
          current = null
          waveform = null
        }
        mutableState.value = RecordingState.Idle
      } catch (e: Exception) {
        val draft = current
        if (draft == null) failed(e) else showInterrupted(draft, reason(e))
      }
    }
  }

  fun start(groupId: Long, day: LocalDate, parentId: Long?) {
    if (mutableState.value != RecordingState.Idle) return
    val now = NoteTimestamp.now()
    waveform = null
    current = VoiceDraft(UUID.randomUUID().toString(), groupId, day, parentId, now.dateTime, now.zoneId)
    mutableState.value = RecordingState.Busy
    playback.stop()
    try {
      context.startForegroundService(Intent(context, RecordingService::class.java))
    } catch (e: Exception) { startFailed(e) }
  }

  fun attach(owner: RecordingService) {
    val draft = current
    if (service === owner) return
    if (draft == null || mutableState.value != RecordingState.Busy) {
      owner.stopSelf()
      return
    }
    service = owner
    scope.launch {
      try {
        storage.begin(draft)
      } catch (e: Exception) {
        closeService()
        startFailed(e)
        return@launch
      }
      if (service !== owner) {
        showInterrupted(draft, context.getString(R.string.voice_input_lost))
        return@launch
      }
      try {
        owner.open(storage.files.file(draft.uuid, "adts"))
        waveform = owner.waveform
        mutableState.value = RecordingState.Live(0, SystemClock.elapsedRealtime())
      } catch (e: Exception) {
        closeService()
        showInterrupted(draft, reason(e))
      }
    }
  }

  fun startFailed(e: Exception) {
    current = null
    failed(e)
  }

  fun togglePause() {
    val live = mutableState.value as? RecordingState.Live ?: return
    try {
      val owner = checkNotNull(service)
      mutableState.value = if (live.runningSince == null) {
        owner.resume()
        live.copy(runningSince = SystemClock.elapsedRealtime())
      } else {
        owner.pause()
        RecordingState.Live(live.duration(), null)
      }
    } catch (e: Exception) { interrupt(reason(e)) }
  }

  fun interrupt(message: String) {
    if (mutableState.value !is RecordingState.Live) return
    val draft = current ?: return
    mutableState.value = RecordingState.Busy
    closeService()
    scope.launch { showInterrupted(draft, message) }
  }

  fun detached(owner: RecordingService) {
    if (service !== owner) return
    service = null
    interrupt(context.getString(R.string.voice_input_lost))
  }

  fun finish(save: Boolean) {
    val draft = current ?: return
    val previous = mutableState.value
    if (previous !is RecordingState.Live && previous !is RecordingState.Interrupted) return
    mutableState.value = RecordingState.Busy
    scope.launch {
      try {
        storage.mark(draft.uuid, if (save) DraftIntent.Save else DraftIntent.Discard)
        closeService()
        if (save) storage.save(draft.uuid, waveform) else storage.discard(draft.uuid)
        current = null
        waveform = null
        recover()
      } catch (e: Exception) {
        closeService()
        showInterrupted(draft, reason(e))
      }
    }
  }

  private fun closeService() {
    val owner = service ?: return
    service = null
    // stop() may fail for a very short or interrupted capture. Keep any complete frames on disk.
    runCatching { owner.closeMic() }
    owner.stopForeground(Service.STOP_FOREGROUND_REMOVE)
    owner.stopSelf()
  }

  private suspend fun showInterrupted(draft: VoiceDraft, message: String?) {
    try {
      val duration = storage.exclusive { storage.files.recordedMs(draft.uuid) }
      mutableState.value = RecordingState.Interrupted(duration, message)
    } catch (e: Exception) { failed(e) }
  }

  private fun reason(e: Exception) = e.localizedMessage ?: e.javaClass.simpleName
  private fun failed(e: Exception) { mutableState.value = RecordingState.Failed(reason(e)) }
}
