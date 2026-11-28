package io.github.istudyatuni.notes.voice

import android.media.MediaPlayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class VoicePlayback(private val files: VoiceFiles) {
  private val active = MutableStateFlow<String?>(null)
  val playing = active.asStateFlow()
  private var loaded: String? = null
  private var player: MediaPlayer? = null

  fun toggle(uuid: String, onError: () -> Unit) {
    if (active.value == uuid) {
      pause(uuid)
      return
    }
    try {
      if (loaded == uuid) {
        checkNotNull(player).start()
      } else {
        stop()
        val media = MediaPlayer()
        player = media
        loaded = uuid
        media.setOnErrorListener { source, _, _ ->
          if (source === player) { stop(); onError() }
          true
        }
        media.setOnCompletionListener { if (it === player) stop() }
        media.setDataSource(files.file(uuid, "m4a").path)
        media.prepare()
        media.start()
      }
      active.value = uuid
    } catch (_: Exception) {
      stop()
      onError()
    }
  }

  fun pause(uuid: String) {
    if (active.value != uuid) return
    player?.pause()
    active.value = null
  }

  fun stop() {
    player?.release()
    player = null
    loaded = null
    active.value = null
  }
}
