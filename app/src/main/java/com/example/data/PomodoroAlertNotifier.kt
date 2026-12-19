package com.example.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.blocker.BlockShieldActivity
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

object PomodoroAlertNotifier {
    internal const val CHANNEL_ID = "monolite_timer_complete_v2"
    private const val NOTIFICATION_ID = 4109
    private val chimeExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "monolite-timer-chime").apply { isDaemon = true }
    }
    private val chimeGeneration = AtomicInteger(0)
    private val activeTrackRef = AtomicReference<AudioTrack?>(null)

    internal fun shouldPlaySound(ringerMode: Int, interruptionFilter: Int): Boolean {
        if (ringerMode != AudioManager.RINGER_MODE_NORMAL) return false
        return interruptionFilter == NotificationManager.INTERRUPTION_FILTER_ALL ||
            interruptionFilter == NotificationManager.INTERRUPTION_FILTER_UNKNOWN
    }

    internal fun shouldVibrate(ringerMode: Int, interruptionFilter: Int): Boolean {
        if (ringerMode == AudioManager.RINGER_MODE_SILENT) return false
        return interruptionFilter != NotificationManager.INTERRUPTION_FILTER_NONE
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return

        // Channel itself is silent because Monolite plays a single synthesized chime + haptic waveform,
        // preventing simultaneous system ringtone + custom chime overlap.
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Pomodoro Timer Alerts",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Visual heads-up alert paired with Monolite chime & vibration when a timer ends."
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }
        nm.createNotificationChannel(channel)
    }

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun notifyTimerCompleted(
        context: Context,
        isBreakFinished: Boolean,
        completedTitle: String,
        focusedMinutes: Int,
        grantedSeconds: Long,
        restMinutes: Int,
        skippedBlockedAppsDuringRest: Boolean,
        onAudioFinished: (() -> Unit)? = null
    ) {
        val appContext = context.applicationContext
        ensureChannel(appContext)
        playCompletionChimeAndVibrate(appContext, onAudioFinished)

        if (!hasNotificationPermission(appContext)) return

        val title: String
        val body: String
        if (isBreakFinished) {
            if (skippedBlockedAppsDuringRest && grantedSeconds > 0L) {
                title = "Rest Over • +${formatAlertDuration(grantedSeconds)} Bonus Stacked"
                body = "You skipped distracting apps during your ${restMinutes}m rest. Ready for your next focus sprint."
            } else {
                title = "Rest Timer Over"
                body = "Your ${restMinutes}m rest finished. Tap to start your next focus block."
            }
        } else {
            val earnedText = formatAlertDuration(grantedSeconds)
            title = "Focus Over (${focusedMinutes}m) • +$earnedText Stacked"
            body = "$completedTitle complete. Take your ${restMinutes}m rest (skip blocked apps to stack +${restMinutes}m) or spend stacked time."
        }

        val tapIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(BlockShieldActivity.EXTRA_OPEN_FOCUS, true)
        }
        val piFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pendingIntent = PendingIntent.getActivity(appContext, NOTIFICATION_ID, tapIntent, piFlags)

        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_monolite)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setSilent(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(appContext).notify(NOTIFICATION_ID, notification)
        }
    }

    private fun playCompletionChimeAndVibrate(
        context: Context,
        onAudioFinished: (() -> Unit)?
    ) {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        val ringerMode = audioManager?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL
        val interruptionFilter = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            nm?.currentInterruptionFilter ?: NotificationManager.INTERRUPTION_FILTER_ALL
        } else {
            NotificationManager.INTERRUPTION_FILTER_ALL
        }

        if (shouldVibrate(ringerMode, interruptionFilter)) {
            triggerHapticPulse(context)
        }
        if (shouldPlaySound(ringerMode, interruptionFilter)) {
            playSoftChimeSerialized(onAudioFinished)
        } else {
            onAudioFinished?.invoke()
        }
    }

    private fun triggerHapticPulse(context: Context) {
        runCatching {
            val pattern = longArrayOf(0L, 220L, 120L, 280L)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator?.vibrate(VibrationEffect.createWaveform(pattern, -1))
            } else {
                @Suppress("DEPRECATION")
                val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator?.vibrate(VibrationEffect.createWaveform(pattern, -1))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator?.vibrate(pattern, -1)
                }
            }
        }
    }

    private fun playSoftChimeSerialized(onAudioFinished: (() -> Unit)?) {
        val myGen = chimeGeneration.incrementAndGet()
        activeTrackRef.getAndSet(null)?.let { prev ->
            runCatching { prev.stop() }
            runCatching { prev.release() }
        }
        chimeExecutor.execute {
            try {
                if (chimeGeneration.get() != myGen) return@execute
                runCatching {
                    val sampleRate = 22050
                    val durationMs = 680
                    val totalSamples = (sampleRate * durationMs) / 1000
                    val pcm = ShortArray(totalSamples)
                    val split = (totalSamples * 0.42).toInt()

                    for (i in 0 until totalSamples) {
                        val sample = if (i < split) {
                            val t = i.toDouble() / sampleRate
                            val env = (1.0 - exp(-t * 45.0)) * exp(-t * 7.5)
                            val wave = 0.72 * sin(2.0 * PI * 587.33 * t) + 0.28 * sin(2.0 * PI * 1174.66 * t)
                            wave * env
                        } else {
                            val t = (i - split).toDouble() / sampleRate
                            val env = (1.0 - exp(-t * 50.0)) * exp(-t * 5.8)
                            val wave = 0.72 * sin(2.0 * PI * 880.0 * t) + 0.28 * sin(2.0 * PI * 1760.0 * t)
                            wave * env
                        }
                        pcm[i] = (sample.coerceIn(-1.0, 1.0) * 22000.0).toInt().toShort()
                    }

                    val minBuffer = AudioTrack.getMinBufferSize(
                        sampleRate,
                        AudioFormat.CHANNEL_OUT_MONO,
                        AudioFormat.ENCODING_PCM_16BIT
                    ).coerceAtLeast(pcm.size * 2)

                    val track = AudioTrack.Builder()
                        .setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build()
                        )
                        .setAudioFormat(
                            AudioFormat.Builder()
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(sampleRate)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                .build()
                        )
                        .setBufferSizeInBytes(minBuffer)
                        .setTransferMode(AudioTrack.MODE_STATIC)
                        .build()

                    activeTrackRef.set(track)
                    try {
                        if (chimeGeneration.get() == myGen && track.state == AudioTrack.STATE_INITIALIZED) {
                            track.write(pcm, 0, pcm.size)
                            track.play()
                            val deadline = SystemMonoliteClock.elapsedRealtimeMillis() + durationMs.toLong() + 120L
                            while (chimeGeneration.get() == myGen && SystemMonoliteClock.elapsedRealtimeMillis() < deadline) {
                                Thread.sleep(40L)
                            }
                        }
                    } finally {
                        activeTrackRef.compareAndSet(track, null)
                        runCatching { track.stop() }
                        runCatching { track.release() }
                    }
                }
            } finally {
                onAudioFinished?.invoke()
            }
        }
    }

    private fun formatAlertDuration(seconds: Long): String {
        val mins = seconds / 60L
        return if (mins >= 1L) "${mins}m" else "${seconds}s"
    }
}

