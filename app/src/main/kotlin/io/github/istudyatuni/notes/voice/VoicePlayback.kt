package io.github.istudyatuni.notes.voice

import android.media.MediaPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal data class PlaybackState(val uuid: String, val positionMs: Long, val isPlaying: Boolean)

internal class VoicePlayback(private val files: VoiceFiles, private val scope: CoroutineScope) {
  private val active = MutableStateFlow<PlaybackState?>(null)
  val state = active.asStateFlow()
  private var player: MediaPlayer? = null
  private var positionUpdates: Job? = null

  fun toggle(uuid: String, onError: () -> Unit) {
    val current = active.value
    if (current?.uuid == uuid && current.isPlaying) {
      pause(uuid)
      return
    }
    try {
      val media = if (current?.uuid == uuid) {
        checkNotNull(player)
      } else {
        stop()
        val media = MediaPlayer()
        player = media
        media.setOnErrorListener { source, _, _ ->
          if (source === player) { stop(); onError() }
          true
        }
        media.setOnCompletionListener { if (it === player) stop() }
        media.setDataSource(files.file(uuid, "m4a").path)
        media.prepare()
        media
      }
      media.start()
      positionUpdates = scope.launch {
        while (true) {
          active.value = PlaybackState(uuid, media.currentPosition.toLong(), isPlaying = true)
          delay(100)
        }
      }
    } catch (_: Exception) {
      stop()
      onError()
    }
  }

  fun pause(uuid: String) {
    val current = active.value ?: return
    if (current.uuid != uuid || !current.isPlaying) return
    val media = checkNotNull(player)
    media.pause()
    positionUpdates?.cancel()
    active.value = current.copy(positionMs = media.currentPosition.toLong(), isPlaying = false)
  }

  fun stop() {
    positionUpdates?.cancel()
    positionUpdates = null
    player?.release()
    player = null
    active.value = null
  }
}
