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
  private var onPlaybackError: (() -> Unit)? = null
  private var positionUpdates: Job? = null
  private var seekInFlight: Long? = null
  private var scrubbingFrom: PlaybackState? = null

  private fun prepare(uuid: String, onError: () -> Unit): Boolean {
    if (active.value?.uuid == uuid) return true
    stop()
    onPlaybackError = onError
    return try {
      val media = MediaPlayer()
      player = media
      media.setOnErrorListener { source, _, _ ->
        if (source === player) fail()
        true
      }
      media.setOnCompletionListener {
        if (it === player && active.value?.isPlaying == true && seekInFlight == null) stop()
      }
      media.setOnSeekCompleteListener { if (it === player) seekCompleted(it) }
      media.setDataSource(files.file(uuid, "m4a").path)
      media.prepare()
      active.value = PlaybackState(uuid, 0, isPlaying = false)
      true
    } catch (_: Exception) {
      fail()
      false
    }
  }

  fun toggle(uuid: String, onError: () -> Unit) {
    if (!prepare(uuid, onError) || scrubbingFrom != null) return
    val current = checkNotNull(active.value)
    if (current.isPlaying) pause(uuid) else resume()
  }

  private fun resume() {
    val current = checkNotNull(active.value).copy(isPlaying = true)
    active.value = current
    if (seekInFlight != null) return
    val media = checkNotNull(player)
    try {
      media.start()
    } catch (_: IllegalStateException) {
      fail()
      return
    }
    positionUpdates = scope.launch {
      while (true) {
        active.value = current.copy(positionMs = media.currentPosition.toLong())
        delay(100)
      }
    }
  }

  fun pause(uuid: String) {
    val current = active.value ?: return
    if (current.uuid != uuid) return
    scrubbingFrom = null
    if (!current.isPlaying) return
    positionUpdates?.cancel()
    val media = checkNotNull(player)
    val position = if (seekInFlight == null) {
      media.pause()
      media.currentPosition.toLong()
    } else current.positionMs
    active.value = current.copy(positionMs = position, isPlaying = false)
  }

  fun beginScrub(uuid: String, onError: () -> Unit): Boolean {
    if (!prepare(uuid, onError) || scrubbingFrom != null) return false
    val current = checkNotNull(active.value)
    pause(uuid)
    scrubbingFrom = current
    return true
  }

  fun finishScrub(uuid: String, positionMs: Long) {
    val previous = scrubbingFrom ?: return
    if (previous.uuid != uuid) return
    scrubbingFrom = null
    val media = checkNotNull(player)
    val target = positionMs.coerceIn(0L, media.duration.toLong())
    active.value = previous.copy(positionMs = target)
    if (seekInFlight == null) seek(media, target)
  }

  fun cancelScrub(uuid: String) {
    val previous = scrubbingFrom ?: return
    if (previous.uuid != uuid) return
    scrubbingFrom = null
    if (previous.isPlaying) resume()
  }

  private fun seek(media: MediaPlayer, target: Long) {
    seekInFlight = target
    try {
      media.seekTo(target, MediaPlayer.SEEK_CLOSEST)
    } catch (_: IllegalStateException) {
      fail()
    }
  }

  private fun seekCompleted(media: MediaPlayer) {
    val completed = seekInFlight ?: return
    seekInFlight = null
    val current = checkNotNull(active.value)
    // Android reports completion asynchronously. A newer gesture may already have chosen another position.
    if (current.positionMs != completed) seek(media, current.positionMs)
    else if (current.isPlaying) resume()
  }

  private fun fail() {
    val notify = onPlaybackError
    stop()
    notify?.invoke()
  }

  fun stop() {
    positionUpdates?.cancel()
    positionUpdates = null
    scrubbingFrom = null
    seekInFlight = null
    player?.release()
    player = null
    onPlaybackError = null
    active.value = null
  }
}
