package io.github.istudyatuni.notes.voice

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import io.github.istudyatuni.notes.MainActivity
import io.github.istudyatuni.notes.NotesApplication
import io.github.istudyatuni.notes.R
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class RecordingService : Service() {
  private val controller get() = (application as NotesApplication).recording
  private var recorder: MediaRecorder? = null
  internal var waveform = RecordingWaveform()
    private set
  private val mutablePeak = MutableStateFlow(0)
  internal val peak = mutablePeak.asStateFlow()
  private val handler = Handler(Looper.getMainLooper())
  private var lastSampleAt: Long? = null
  private val sample = object : Runnable {
    override fun run() {
      readPeak()
      handler.postDelayed(this, 100L)
    }
  }

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    try {
      val manager = getSystemService(NotificationManager::class.java)
      val title = getString(R.string.voice_recording)
      manager.createNotificationChannel(NotificationChannel(CHANNEL, title, NotificationManager.IMPORTANCE_LOW))
      val openApp = PendingIntent.getActivity(this, 0,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
      val notification = Notification.Builder(this, CHANNEL).setContentTitle(title)
        .setSmallIcon(R.drawable.ic_microphone).setContentIntent(openApp).setOngoing(true).build()
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
      } else startForeground(1, notification)
      controller.attach(this)
    } catch (e: Exception) {
      controller.startFailed(e)
      stopSelf()
    }
    return START_NOT_STICKY
  }

  @Suppress("DEPRECATION")
  internal fun open(file: File) {
    val mic = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else MediaRecorder()
    recorder = mic
    mic.setOnErrorListener { source, what, extra ->
      if (source === recorder) controller.interrupt(getString(R.string.voice_recorder_error, what, extra))
    }
    mic.setOnInfoListener { source, what, _ ->
      if (source === recorder && (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED ||
          what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED)) {
        controller.interrupt(getString(R.string.voice_recording_limit))
      }
    }
    mic.setAudioSource(MediaRecorder.AudioSource.MIC)
    mic.setOutputFormat(MediaRecorder.OutputFormat.AAC_ADTS)
    mic.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
    mic.setAudioChannels(1)
    mic.setAudioSamplingRate(44100)
    mic.setAudioEncodingBitRate(96000)
    mic.setOutputFile(file)
    if (Build.VERSION.SDK_INT >= 29) {
      mic.registerAudioRecordingCallback(mainExecutor, object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>) {
          if (recorder === mic && configs.any { it.isClientSilenced }) {
            controller.interrupt(getString(R.string.voice_input_lost))
          }
        }
      })
    }
    mic.prepare()
    mic.start()
    waveform = RecordingWaveform()
    startSampling()
  }

  private fun startSampling() {
    // Discard the peak from before this active interval (the first read also arms the meter).
    peakAmplitude()
    lastSampleAt = SystemClock.elapsedRealtime()
    handler.postDelayed(sample, 100L)
  }

  private fun peakAmplitude(): Int? = try {
    recorder?.maxAmplitude
  } catch (_: IllegalStateException) {
    null // The microphone can be interrupted before the service receives its error callback.
  }

  private fun readPeak() {
    val previous = lastSampleAt ?: return
    val now = SystemClock.elapsedRealtime()
    peakAmplitude()?.let { amplitude ->
      waveform.add(now - previous, amplitude)
      mutablePeak.value = amplitude
    }
    lastSampleAt = now
  }

  private fun stopSampling() {
    handler.removeCallbacks(sample)
    readPeak()
    lastSampleAt = null
    mutablePeak.value = 0
  }

  internal fun pause() {
    stopSampling()
    checkNotNull(recorder).pause()
  }

  internal fun resume() {
    checkNotNull(recorder).resume()
    startSampling()
  }

  internal fun closeMic() {
    val mic = recorder ?: return
    stopSampling()
    recorder = null
    try {
      mic.stop()
    } finally {
      mic.release()
    }
  }

  override fun onDestroy() {
    runCatching { closeMic() }
    controller.detached(this)
    super.onDestroy()
  }

  private companion object { const val CHANNEL = "voice-recording" }
}
