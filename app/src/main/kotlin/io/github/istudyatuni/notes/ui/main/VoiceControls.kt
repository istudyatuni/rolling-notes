package io.github.istudyatuni.notes.ui.main

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.progressSemantics
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.istudyatuni.notes.NotesApplication
import io.github.istudyatuni.notes.R
import io.github.istudyatuni.notes.data.Note
import io.github.istudyatuni.notes.data.VoiceAttachment
import io.github.istudyatuni.notes.data.durationLabel
import io.github.istudyatuni.notes.voice.RecordingController
import io.github.istudyatuni.notes.voice.RecordingState
import io.github.istudyatuni.notes.voice.VoicePlayback
import java.io.Serializable
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map

private data class Destination(val group: Long, val day: LocalDate, val parent: Long?) : Serializable

@Composable
internal fun recordAction(controller: RecordingController, content: MainScreenUiState.Content): (Note?) -> Unit {
  val context = LocalContext.current
  var pending by rememberSaveable { mutableStateOf<Destination?>(null) }
  val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
    if (granted) pending?.let { controller.start(it.group, it.day, it.parent) }
    else Toast.makeText(context, R.string.voice_permission, Toast.LENGTH_LONG).show()
    pending = null
  }
  return { parent ->
    val day = content.day ?: parent?.day ?: content.today
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
      controller.start(content.group.id, day, parent?.id)
    } else {
      pending = Destination(content.group.id, day, parent?.id)
      permission.launch(Manifest.permission.RECORD_AUDIO)
    }
  }
}

@Composable
internal fun RecordingDialogs(state: RecordingState, controller: RecordingController) {
  var confirm by rememberSaveable { mutableStateOf(false) }
  BackHandler(state is RecordingState.Live || state == RecordingState.Busy) { confirm = true }
  when (state) {
    is RecordingState.Live -> if (confirm) {
      AlertDialog(onDismissRequest = { confirm = false }, title = { Text(stringResource(R.string.voice_recording)) },
        confirmButton = { TextButton(onClick = { confirm = false; controller.finish(true) }) { Text(stringResource(R.string.save_note)) } },
        dismissButton = {
          Column {
            TextButton(onClick = { confirm = false; controller.finish(false) }) { Text(stringResource(R.string.voice_delete)) }
            TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.voice_return)) }
          }
        })
    }
    is RecordingState.Interrupted -> AlertDialog(
      onDismissRequest = {}, title = { Text(stringResource(R.string.voice_interrupted)) },
      text = {
        Column {
          state.reason?.let { Text(it) }
          if (state.duration == 0L) Text(stringResource(R.string.voice_empty))
        }
      },
      confirmButton = {
        if (state.duration > 0) TextButton(onClick = { controller.finish(true) }) {
          Text(stringResource(R.string.voice_save_part, durationLabel(state.duration)))
        }
      },
      dismissButton = { TextButton(onClick = { controller.finish(false) }) { Text(stringResource(R.string.voice_delete)) } },
    )
    is RecordingState.Failed -> AlertDialog(onDismissRequest = {}, text = { Text(state.reason) },
      confirmButton = { TextButton(onClick = controller::recover) { Text(stringResource(R.string.voice_retry)) } })
    RecordingState.Idle -> LaunchedEffect(Unit) { confirm = false }
    RecordingState.Busy -> Unit
  }
}

@Composable
internal fun LiveControls(live: RecordingState.Live, controller: RecordingController) {
  val duration by produceState(live.duration(), live) {
    do {
      value = live.duration()
      if (live.runningSince == null) break
      delay(1000L - value % 1000)
    } while (true)
  }
  Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
    Surface(shape = MaterialTheme.shapes.small, tonalElevation = 4.dp) {
      Text(durationLabel(duration), modifier = Modifier.padding(8.dp))
    }
    FloatingActionButton(onClick = controller::togglePause) {
      if (live.runningSince == null) Icon(Icons.Filled.Mic, stringResource(R.string.voice_resume))
      else Icon(Icons.Filled.Pause, stringResource(R.string.voice_pause))
    }
    FloatingActionButton(onClick = { controller.finish(true) }) {
      Icon(Icons.Filled.Check, stringResource(R.string.save_note))
    }
  }
}

@Composable
internal fun NoteBody(note: Note, audio: VoiceAttachment?, hidden: Boolean, style: TextStyle, color: Color = Color.Unspecified) {
  if (note.text.isNotEmpty() || audio == null) {
    NotePreviewText(note.text, hidden, style, color)
  }
  if (audio == null) return

  if (hidden) {
    val label = stringResource(R.string.voice_hidden)
    VoicePlayerRow(
      duration = "••:••",
      levels = audio.waveform,
      modifier = Modifier.clearAndSetSemantics { contentDescription = label }
        .blur(8.dp, edgeTreatment = BlurredEdgeTreatment.Unbounded),
    ) {
      Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
        Icon(Icons.Filled.PlayArrow, contentDescription = null)
      }
    }
  } else {
    VoicePlayer(audio)
  }
}

@Composable
private fun VoicePlayer(audio: VoiceAttachment) {
  val context = LocalContext.current
  val controller = (context.applicationContext as NotesApplication).recording
  val player = controller.playback
  val playback by remember(player, audio.uuid) {
    player.state.map { it?.takeIf { session -> session.uuid == audio.uuid } }
  }.collectAsStateWithLifecycle(initialValue = null)
  val state by controller.state.collectAsStateWithLifecycle()
  val enabled = state == RecordingState.Idle
  val onError = { Toast.makeText(context, R.string.voice_play_error, Toast.LENGTH_SHORT).show() }
  var preview by remember(player, audio.uuid) { mutableStateOf<Long?>(null) }
  DisposableEffect(player, audio.uuid) { onDispose { player.pause(audio.uuid) } }
  val position = preview ?: playback?.positionMs?.coerceIn(0L, audio.durationMs)
  val progress = position?.let { it.toFloat() / audio.durationMs.coerceAtLeast(1L) }
  val seekLabel = stringResource(R.string.voice_seek)
  val seekModifier = if (enabled && audio.durationMs > 0) {
    Modifier.scrubWaveform(audio, player, onError) { preview = it }.semantics {
      contentDescription = seekLabel
      setProgress { fraction ->
        if (!player.beginScrub(audio.uuid, onError)) false else {
          player.finishScrub(audio.uuid, (fraction.coerceIn(0f, 1f) * audio.durationMs).roundToLong())
          true
        }
      }
    }
  } else Modifier
  VoicePlayerRow(
    duration = durationLabel(position ?: audio.durationMs),
    levels = audio.waveform,
    progress = progress,
    waveformModifier = seekModifier.progressSemantics(progress ?: 0f),
  ) {
    IconButton(enabled = enabled, onClick = { player.toggle(audio.uuid, onError) }) {
      if (playback?.isPlaying == true) Icon(Icons.Filled.Pause, stringResource(R.string.voice_pause))
      else Icon(Icons.Filled.PlayArrow, stringResource(R.string.voice_play))
    }
  }
}

@Composable
private fun VoicePlayerRow(
  duration: String,
  levels: List<Int>?,
  modifier: Modifier = Modifier,
  progress: Float? = null,
  waveformModifier: Modifier = Modifier,
  control: @Composable () -> Unit,
) {
  Row(
    modifier = modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(duration, style = MaterialTheme.typography.labelLarge)
    VoiceWaveform(
      levels, progress, MaterialTheme.colorScheme.primary,
      Modifier.weight(1f).height(48.dp).then(waveformModifier),
    )
    control()
  }
}

private val placeholderBars = floatArrayOf(0.2f, 0.5f, 0.8f, 0.4f, 0.65f, 0.3f, 0.9f)

@Composable
private fun VoiceWaveform(levels: List<Int>?, progress: Float?, tint: Color, modifier: Modifier) {
  val currentProgress by rememberUpdatedState(progress)
  Spacer(modifier.drawWithCache {
    val count = (size.width / 5.dp.toPx()).toInt().coerceIn(1, levels?.size ?: Int.MAX_VALUE)
    val spacing = size.width / count
    val maxHalfHeight = (if (levels == null) 12.dp else 20.dp).toPx()
    val heights = FloatArray(count) { index ->
      val level = if (levels == null) placeholderBars[index % placeholderBars.size] else {
        val from = index * levels.size / count
        val until = (index + 1) * levels.size / count
        val mean = levels.subList(from, until).average() / 255
        sqrt(mean).toFloat()
      }
      (maxHalfHeight * level).coerceAtLeast(0.5.dp.toPx())
    }
    val muted = tint.copy(alpha = 0.3f)
    onDrawBehind {
      val boundary = (currentProgress ?: 1f) * size.width
      heights.forEachIndexed { index, half ->
        val x = (index + 0.5f) * spacing
        drawLine(if (x <= boundary) tint else muted, Offset(x, center.y - half), Offset(x, center.y + half),
          2.dp.toPx(), StrokeCap.Round)
      }
    }
  })
}

private fun Modifier.scrubWaveform(
  audio: VoiceAttachment,
  player: VoicePlayback,
  onError: () -> Unit,
  onPreview: (Long?) -> Unit,
): Modifier = pointerInput(player, audio.uuid, audio.durationMs) {
  awaitEachGesture {
    val down = awaitFirstDown()
    if (!player.beginScrub(audio.uuid, onError)) return@awaitEachGesture
    down.consume()
    fun position(x: Float) = ((x / size.width).coerceIn(0f, 1f) * audio.durationMs).roundToLong()
    try {
      onPreview(position(down.position.x))
      var dragging = false
      while (true) {
        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
        if (change.isConsumed) break
        val offset = change.position - down.position
        if (!dragging && abs(offset.y) > viewConfiguration.touchSlop && abs(offset.y) > abs(offset.x)) break
        if (abs(offset.x) >= viewConfiguration.touchSlop) dragging = true
        val target = position(change.position.x)
        if (!change.pressed) {
          change.consume()
          player.finishScrub(audio.uuid, target)
          break
        }
        if (dragging) change.consume()
        onPreview(target)
      }
      player.cancelScrub(audio.uuid)
    } catch (e: CancellationException) {
      player.pause(audio.uuid)
      throw e
    } finally {
      onPreview(null)
    }
  }
}
