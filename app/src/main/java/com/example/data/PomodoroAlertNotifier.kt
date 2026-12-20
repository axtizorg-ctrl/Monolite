package com.example.data

import android.Manifest
import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.blocker.BlockShieldActivity
import com.example.blocker.PomodoroAlarmActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

enum class AlarmSoundMode(val label: String) {
    PHONE_ALARM("Phone Alarm"),
    PHONE_RINGTONE("Phone Ringtone"),
    BUILTIN_CHIME("Monolite Chime"),
    CUSTOM_URI("Custom Sound")
}

data class AlarmSoundPreference(
    val mode: AlarmSoundMode = AlarmSoundMode.PHONE_ALARM,
    val customUri: String? = null,
    val customTitle: String = "Default Alarm"
)

data class PomodoroAlarmPayload(
    val isBreakFinished: Boolean,
    val title: String,
    val body: String,
    val completedTitle: String,
    val focusedMinutes: Int,
    val grantedSeconds: Long,
    val restMinutes: Int,
    val skippedBlockedAppsDuringRest: Boolean,
    val noiseWasStopped: Boolean,
    val triggeredAtWallMs: Long
)

object PomodoroAlertNotifier {
    internal const val CHANNEL_ID = "monolite_timer_complete_v2"
    internal const val NOTIFICATION_ID = 4109
    private const val REQUEST_CODE_FULL_SCREEN = 4110
    private const val REQUEST_CODE_ACCEPT = 4111
    private const val PREFS_NAME = "monolite_alarm_prefs"
    private const val KEY_SOUND_MODE = "alarm_sound_mode"
    private const val KEY_CUSTOM_URI = "alarm_custom_uri"
    private const val KEY_CUSTOM_TITLE = "alarm_custom_title"
    private const val MAX_ALARM_DURATION_MS = 180_000L

    private val chimeExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "monolite-timer-alarm").apply { isDaemon = true }
    }
    private val timeoutScheduler = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "monolite-alarm-timeout").apply { isDaemon = true }
    }
    private val alarmGeneration = AtomicInteger(0)
    private val activeTrackRef = AtomicReference<AudioTrack?>(null)
    private val activePlayerRef = AtomicReference<MediaPlayer?>(null)
    private val alarmFocusReqRef = AtomicReference<Any?>(null)
    private val trackLock = Any()

    @Volatile
    private var prefsLoaded = false

    private val _soundPreference = MutableStateFlow(AlarmSoundPreference())
    val soundPreference: StateFlow<AlarmSoundPreference> = _soundPreference.asStateFlow()

    private val _isAlarmRinging = MutableStateFlow(false)
    val isAlarmRinging: StateFlow<Boolean> = _isAlarmRinging.asStateFlow()

    private val _isPreviewPlaying = MutableStateFlow(false)
    val isPreviewPlaying: StateFlow<Boolean> = _isPreviewPlaying.asStateFlow()

    private val _activeAlarmPayload = MutableStateFlow<PomodoroAlarmPayload?>(null)
    val activeAlarmPayload: StateFlow<PomodoroAlarmPayload?> = _activeAlarmPayload.asStateFlow()

    fun getSoundPreference(context: Context): AlarmSoundPreference {
        ensurePrefsLoaded(context.applicationContext)
        return _soundPreference.value
    }

    @Synchronized
    private fun ensurePrefsLoaded(appContext: Context) {
        if (prefsLoaded) return
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val rawMode = prefs.getString(KEY_SOUND_MODE, AlarmSoundMode.PHONE_ALARM.name)
        val mode = runCatching { AlarmSoundMode.valueOf(rawMode ?: "") }
            .getOrDefault(AlarmSoundMode.PHONE_ALARM)
        val customUri = prefs.getString(KEY_CUSTOM_URI, null)?.takeIf { it.isNotBlank() }
        val resolvedMode = if (mode == AlarmSoundMode.CUSTOM_URI && customUri == null) {
            AlarmSoundMode.PHONE_ALARM
        } else {
            mode
        }
        val customTitle = if (resolvedMode == AlarmSoundMode.CUSTOM_URI) {
            prefs.getString(KEY_CUSTOM_TITLE, null)?.takeIf { it.isNotBlank() }
                ?: defaultTitleForMode(resolvedMode)
        } else {
            defaultTitleForMode(resolvedMode)
        }
        _soundPreference.value = AlarmSoundPreference(
            mode = resolvedMode,
            customUri = customUri,
            customTitle = customTitle
        )
        prefsLoaded = true
    }

    private fun defaultTitleForMode(mode: AlarmSoundMode): String = when (mode) {
        AlarmSoundMode.PHONE_ALARM -> "Phone Default Alarm"
        AlarmSoundMode.PHONE_RINGTONE -> "Phone Default Ringtone"
        AlarmSoundMode.BUILTIN_CHIME -> "Monolite Resonance Bell"
        AlarmSoundMode.CUSTOM_URI -> "Selected Sound"
    }

    @Synchronized
    fun setSoundMode(context: Context, mode: AlarmSoundMode) {
        val appContext = context.applicationContext
        ensurePrefsLoaded(appContext)
        val current = _soundPreference.value
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedCustomTitle = prefs.getString(KEY_CUSTOM_TITLE, null)?.takeIf { it.isNotBlank() }
        val resolvedTitle = if (mode == AlarmSoundMode.CUSTOM_URI && current.customUri != null) {
            savedCustomTitle ?: current.customTitle
        } else {
            defaultTitleForMode(mode)
        }
        val updated = AlarmSoundPreference(
            mode = mode,
            customUri = current.customUri,
            customTitle = resolvedTitle
        )
        prefs.edit()
            .putString(KEY_SOUND_MODE, updated.mode.name)
            .apply()
        _soundPreference.value = updated
    }

    @Synchronized
    fun setCustomAlarmSound(context: Context, uriString: String, displayTitle: String?) {
        val appContext = context.applicationContext
        ensurePrefsLoaded(appContext)
        val resolvedTitle = displayTitle?.trim()?.takeIf { it.isNotEmpty() }
            ?: resolveRingtoneTitle(appContext, uriString)
            ?: "Custom Alarm"
        val updated = AlarmSoundPreference(
            mode = AlarmSoundMode.CUSTOM_URI,
            customUri = uriString,
            customTitle = resolvedTitle
        )
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SOUND_MODE, AlarmSoundMode.CUSTOM_URI.name)
            .putString(KEY_CUSTOM_URI, uriString)
            .putString(KEY_CUSTOM_TITLE, resolvedTitle)
            .apply()
        _soundPreference.value = updated
    }

    fun resolveRingtoneTitle(context: Context, uriString: String?): String? {
        if (uriString.isNullOrBlank()) return null
        return runCatching {
            val uri = Uri.parse(uriString)
            RingtoneManager.getRingtone(context.applicationContext, uri)
                ?.getTitle(context.applicationContext)
                ?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    internal fun resolveAlarmUri(context: Context, pref: AlarmSoundPreference): Uri? {
        return when (pref.mode) {
            AlarmSoundMode.BUILTIN_CHIME -> null
            AlarmSoundMode.CUSTOM_URI -> {
                pref.customUri?.let { runCatching { Uri.parse(it) }.getOrNull() }
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            }
            AlarmSoundMode.PHONE_ALARM -> {
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            }
            AlarmSoundMode.PHONE_RINGTONE -> {
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            }
        }
    }

    internal fun shouldPlaySound(ringerMode: Int, interruptionFilter: Int): Boolean {
        if (ringerMode != AudioManager.RINGER_MODE_NORMAL) return false
        return interruptionFilter == NotificationManager.INTERRUPTION_FILTER_ALL ||
            interruptionFilter == NotificationManager.INTERRUPTION_FILTER_UNKNOWN
    }

    internal fun shouldVibrate(ringerMode: Int, interruptionFilter: Int): Boolean {
        if (ringerMode == AudioManager.RINGER_MODE_SILENT) return false
        return interruptionFilter != NotificationManager.INTERRUPTION_FILTER_NONE
    }

    fun canUseFullScreenIntentCompat(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return true
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return true
        return nm.canUseFullScreenIntent()
    }

    fun canScheduleExactAlarmsCompat(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return true
        return am.canScheduleExactAlarms()
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return

        // Channel itself is silent because Monolite manages alarm audio & haptic loop directly
        // after synchronously turning off white/brown noise, preventing dual-audio overlap.
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Pomodoro Timer Alerts",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Lock-screen alarm & high-priority alert when a focus or rest timer finishes."
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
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
        ensurePrefsLoaded(appContext)
        ensureChannel(appContext)

        // 1. Strict ordering required by user: if brown/white noise is playing, turn it OFF FIRST
        // and release its audio focus cleanly BEFORE starting the alarm sound.
        val noisePlayer = WhiteNoisePlayer.getInstance(appContext)
        val noiseWasStopped = noisePlayer.state.value.isPlaying || noisePlayer.isPausedForTransientLoss()
        noisePlayer.stopBlocking()

        val title: String
        val body: String
        if (isBreakFinished) {
            if (skippedBlockedAppsDuringRest && grantedSeconds > 0L) {
                title = "Rest Over • +${formatAlertDuration(grantedSeconds)} Bonus Stacked"
                body = "You skipped distracting apps during your ${restMinutes}m rest. Ready for your next focus sprint."
            } else {
                title = "Rest Timer Over"
                body = "Your ${restMinutes}m rest finished. Tap Accept to silence and continue."
            }
        } else {
            val earnedText = formatAlertDuration(grantedSeconds)
            title = "Focus Over (${focusedMinutes}m) • +$earnedText Stacked"
            body = "$completedTitle complete. Take your ${restMinutes}m rest or spend stacked time."
        }

        val payload = PomodoroAlarmPayload(
            isBreakFinished = isBreakFinished,
            title = title,
            body = body,
            completedTitle = completedTitle,
            focusedMinutes = focusedMinutes,
            grantedSeconds = grantedSeconds,
            restMinutes = restMinutes,
            skippedBlockedAppsDuringRest = skippedBlockedAppsDuringRest,
            noiseWasStopped = noiseWasStopped,
            triggeredAtWallMs = SystemMonoliteClock.nowMillis()
        )
        _activeAlarmPayload.value = payload
        _isAlarmRinging.value = true
        _isPreviewPlaying.value = false

        // 2. Start alarm sound + repeating haptic waveform after white/brown noise is stopped.
        playCompletionAlarmAndVibrate(appContext, onAudioFinished)

        // 3. Build lock-screen full-screen intent & Accept dismiss action.
        val alarmActivityIntent = Intent(appContext, PomodoroAlarmActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val piFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val fullScreenPendingIntent = PendingIntent.getActivity(
            appContext,
            REQUEST_CODE_FULL_SCREEN,
            alarmActivityIntent,
            piFlags
        )

        val dismissIntent = Intent(appContext, PomodoroAlarmDismissReceiver::class.java).apply {
            action = PomodoroAlarmDismissReceiver.ACTION_DISMISS_ALARM
        }
        val dismissPendingIntent = PendingIntent.getBroadcast(
            appContext,
            REQUEST_CODE_ACCEPT,
            dismissIntent,
            piFlags
        )

        val tapIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(BlockShieldActivity.EXTRA_OPEN_FOCUS, true)
        }
        val contentPendingIntent = PendingIntent.getActivity(
            appContext,
            NOTIFICATION_ID,
            tapIntent,
            piFlags
        )

        // Bring up lock-screen alarm directly if locked/screen-off or already foregrounded;
        // Android also triggers fullScreenPendingIntent automatically via NotificationManager.
        val hasNotifPerm = hasNotificationPermission(appContext)
        val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val keyguardManager = appContext.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val isInteractive = powerManager?.isInteractive ?: true
        val isLocked = keyguardManager?.isKeyguardLocked ?: false
        var launchedActivity = false
        if (!isInteractive || isLocked || !hasNotifPerm) {
            launchedActivity = runCatching {
                appContext.startActivity(alarmActivityIntent)
            }.isSuccess
        }

        if (!hasNotifPerm) {
            if (!launchedActivity) {
                // No notification permission and activity launch failed — avoid leaving ringing state stuck with no UI.
                alarmGeneration.incrementAndGet()
                _isAlarmRinging.value = false
                _activeAlarmPayload.value = null
                stopAlarmAudioAndVibrator(appContext)
            }
            return
        }

        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_monolite)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setSilent(true)
            .setContentIntent(fullScreenPendingIntent)
            .setFullScreenIntent(fullScreenPendingIntent, true)
            .setDeleteIntent(dismissPendingIntent)
            .addAction(0, appContext.getString(R.string.alarm_accept), dismissPendingIntent)
            .addAction(0, "Open Focus", contentPendingIntent)
            .build()

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            try {
                NotificationManagerCompat.from(appContext).notify(NOTIFICATION_ID, notification)
            } catch (_: SecurityException) {
                if (!launchedActivity) {
                    alarmGeneration.incrementAndGet()
                    _isAlarmRinging.value = false
                    _activeAlarmPayload.value = null
                    stopAlarmAudioAndVibrator(appContext)
                }
            }
        }
    }

    /**
     * Stops the ringing alarm AND keeps brown/white noise stopped after user acceptance.
     */
    fun acceptAndStopAlarm(context: Context) {
        val appContext = context.applicationContext
        alarmGeneration.incrementAndGet()
        _isAlarmRinging.value = false
        _isPreviewPlaying.value = false
        _activeAlarmPayload.value = null

        stopAlarmAudioAndVibrator(appContext)
        runCatching { WhiteNoisePlayer.getInstance(appContext).stop() }
        runCatching { NotificationManagerCompat.from(appContext).cancel(NOTIFICATION_ID) }
    }

    fun previewAlarmSound(context: Context) {
        val appContext = context.applicationContext
        ensurePrefsLoaded(appContext)
        if (_isPreviewPlaying.value) {
            stopAlarmPreview(appContext)
            return
        }
        _isPreviewPlaying.value = true
        val pref = _soundPreference.value
        val myGen = alarmGeneration.incrementAndGet()
        chimeExecutor.execute {
            try {
                if (alarmGeneration.get() != myGen) return@execute
                // Always silence ambient brown/white noise off the main thread before ringing preview.
                WhiteNoisePlayer.getInstance(appContext).stopBlocking()
                if (alarmGeneration.get() != myGen) return@execute
                requestAlarmAudioFocus(appContext)
                val maxPreviewMs = 6_000L
                val startedUri = if (pref.mode != AlarmSoundMode.BUILTIN_CHIME) {
                    val uri = resolveAlarmUri(appContext, pref)
                    playMediaPlayerLoop(appContext, uri, myGen, maxDurationMs = maxPreviewMs, onStarted = {})
                } else {
                    false
                }
                if (!startedUri && alarmGeneration.get() == myGen) {
                    playMonoliteBellAlarmLoop(myGen, maxDurationMs = maxPreviewMs, onStarted = {})
                }
            } finally {
                if (alarmGeneration.get() == myGen) {
                    _isPreviewPlaying.value = false
                    abandonAlarmAudioFocus(appContext)
                }
            }
        }
    }

    fun stopAlarmPreview(context: Context) {
        val appContext = context.applicationContext
        alarmGeneration.incrementAndGet()
        _isPreviewPlaying.value = false
        stopAlarmAudioAndVibrator(appContext)
    }

    private fun stopAlarmAudioAndVibrator(appContext: Context) {
        val playerToStop: MediaPlayer?
        val trackToStop: AudioTrack?
        synchronized(trackLock) {
            playerToStop = activePlayerRef.getAndSet(null)
            trackToStop = activeTrackRef.getAndSet(null)
        }
        playerToStop?.let { player ->
            runCatching { if (player.isPlaying) player.stop() }
            runCatching { player.release() }
        }
        trackToStop?.let { track ->
            runCatching {
                if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    track.pause()
                    track.flush()
                    track.stop()
                }
            }
            runCatching { track.release() }
        }
        cancelVibration(appContext)
        abandonAlarmAudioFocus(appContext)
    }

    private fun playCompletionAlarmAndVibrate(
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

        val vibrate = shouldVibrate(ringerMode, interruptionFilter)
        val playSound = shouldPlaySound(ringerMode, interruptionFilter)
        if (vibrate) {
            triggerAlarmVibrationLoop(context)
        }
        if (playSound) {
            playAlarmLoopSerialized(context, onAudioFinished)
        } else {
            if (vibrate) {
                val myGen = alarmGeneration.incrementAndGet()
                val appContext = context.applicationContext
                runCatching {
                    timeoutScheduler.schedule(
                        {
                            if (alarmGeneration.get() == myGen) {
                                _isAlarmRinging.value = false
                                _activeAlarmPayload.value = null
                                cancelVibration(appContext)
                                runCatching {
                                    NotificationManagerCompat.from(appContext).cancel(NOTIFICATION_ID)
                                }
                            }
                        },
                        MAX_ALARM_DURATION_MS,
                        TimeUnit.MILLISECONDS
                    )
                }
            }
            onAudioFinished?.invoke()
        }
    }

    private fun triggerAlarmVibrationLoop(context: Context) {
        runCatching {
            val pattern = longArrayOf(0L, 420L, 280L, 420L, 800L)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator?.vibrate(VibrationEffect.createWaveform(pattern, 0))
            } else {
                @Suppress("DEPRECATION")
                val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator?.vibrate(VibrationEffect.createWaveform(pattern, 0))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator?.vibrate(pattern, 0)
                }
            }
        }
    }

    private fun cancelVibration(context: Context) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator?.cancel()
            } else {
                @Suppress("DEPRECATION")
                val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                vibrator?.cancel()
            }
        }
    }

    private fun playAlarmLoopSerialized(context: Context, onAudioStartedOrDone: (() -> Unit)?) {
        val myGen = alarmGeneration.incrementAndGet()
        val pref = _soundPreference.value
        val appContext = context.applicationContext
        val startElapsed = SystemMonoliteClock.elapsedRealtimeMillis()
        chimeExecutor.execute {
            var notifiedCallback = false
            fun signalOnce() {
                if (!notifiedCallback) {
                    notifiedCallback = true
                    onAudioStartedOrDone?.invoke()
                }
            }
            try {
                if (alarmGeneration.get() != myGen) {
                    signalOnce()
                    return@execute
                }
                requestAlarmAudioFocus(appContext)

                val usedSystemRingtone = if (pref.mode != AlarmSoundMode.BUILTIN_CHIME) {
                    val uri = resolveAlarmUri(appContext, pref)
                    playMediaPlayerLoop(
                        context = appContext,
                        uri = uri,
                        expectedGen = myGen,
                        maxDurationMs = MAX_ALARM_DURATION_MS,
                        onStarted = { signalOnce() }
                    )
                } else {
                    false
                }

                if (!usedSystemRingtone && alarmGeneration.get() == myGen) {
                    playMonoliteBellAlarmLoop(
                        expectedGen = myGen,
                        maxDurationMs = MAX_ALARM_DURATION_MS,
                        onStarted = { signalOnce() }
                    )
                }
            } finally {
                signalOnce()
                if (alarmGeneration.get() == myGen) {
                    abandonAlarmAudioFocus(appContext)
                    val elapsed = SystemMonoliteClock.elapsedRealtimeMillis() - startElapsed
                    if (elapsed >= MAX_ALARM_DURATION_MS) {
                        _isAlarmRinging.value = false
                        _activeAlarmPayload.value = null
                        cancelVibration(appContext)
                        runCatching { NotificationManagerCompat.from(appContext).cancel(NOTIFICATION_ID) }
                    } else {
                        val remainingMs = (MAX_ALARM_DURATION_MS - elapsed).coerceAtLeast(1_000L)
                        runCatching {
                            timeoutScheduler.schedule(
                                {
                                    if (alarmGeneration.get() == myGen) {
                                        _isAlarmRinging.value = false
                                        _activeAlarmPayload.value = null
                                        cancelVibration(appContext)
                                        runCatching {
                                            NotificationManagerCompat.from(appContext).cancel(NOTIFICATION_ID)
                                        }
                                    }
                                },
                                remainingMs,
                                TimeUnit.MILLISECONDS
                            )
                        }
                    }
                }
            }
        }
    }

    private fun playMediaPlayerLoop(
        context: Context,
        uri: Uri?,
        expectedGen: Int,
        maxDurationMs: Long,
        onStarted: () -> Unit
    ): Boolean {
        if (uri == null) return false
        var createdPlayer: MediaPlayer? = null
        return runCatching {
            val player = MediaPlayer()
            createdPlayer = player
            val errorFlag = AtomicBoolean(false)
            player.setOnErrorListener { _, _, _ ->
                errorFlag.set(true)
                true
            }
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            player.setDataSource(context, uri)
            player.isLooping = true
            // Prepare outside trackLock so acceptAndStopAlarm() never blocks behind slow I/O.
            player.prepare()

            var started = false
            val strayPlayer: MediaPlayer?
            synchronized(trackLock) {
                if (alarmGeneration.get() == expectedGen && !errorFlag.get()) {
                    strayPlayer = activePlayerRef.getAndSet(player)
                    player.start()
                    started = true
                } else {
                    strayPlayer = null
                }
            }
            strayPlayer?.let { stray ->
                runCatching { if (stray.isPlaying) stray.stop() }
                runCatching { stray.release() }
            }
            if (!started) {
                runCatching { player.release() }
                return false
            }

            onStarted()
            val deadline = SystemMonoliteClock.elapsedRealtimeMillis() + maxDurationMs
            while (alarmGeneration.get() == expectedGen &&
                !errorFlag.get() &&
                SystemMonoliteClock.elapsedRealtimeMillis() < deadline
            ) {
                Thread.sleep(100L)
            }
            val shouldRelease = synchronized(trackLock) {
                activePlayerRef.compareAndSet(player, null)
            }
            if (shouldRelease) {
                runCatching { if (player.isPlaying) player.stop() }
                runCatching { player.release() }
            }
            !errorFlag.get()
        }.getOrElse {
            createdPlayer?.let { player ->
                val owns = synchronized(trackLock) {
                    activePlayerRef.compareAndSet(player, null)
                }
                if (owns || activePlayerRef.get() !== player) {
                    runCatching { if (player.isPlaying) player.stop() }
                    runCatching { player.release() }
                }
            }
            false
        }
    }

    private fun playMonoliteBellAlarmLoop(
        expectedGen: Int,
        maxDurationMs: Long,
        onStarted: () -> Unit
    ) {
        var track: AudioTrack? = null
        var started = false
        try {
            val sampleRate = 22050
            val chimeDurationMs = 1200
            val totalSamples = (sampleRate * chimeDurationMs) / 1000
            val pcm = ShortArray(totalSamples)
            val split = (totalSamples * 0.35).toInt()

            for (i in 0 until totalSamples) {
                val sample = if (i < split) {
                    val t = i.toDouble() / sampleRate
                    val env = (1.0 - exp(-t * 50.0)) * exp(-t * 6.5)
                    val wave = 0.72 * sin(2.0 * PI * 587.33 * t) + 0.28 * sin(2.0 * PI * 1174.66 * t)
                    wave * env
                } else {
                    val t = (i - split).toDouble() / sampleRate
                    val env = (1.0 - exp(-t * 55.0)) * exp(-t * 5.0)
                    val wave = 0.72 * sin(2.0 * PI * 880.0 * t) + 0.28 * sin(2.0 * PI * 1760.0 * t)
                    wave * env
                }
                pcm[i] = (sample.coerceIn(-1.0, 1.0) * 24500.0).toInt().toShort()
            }

            val minBuffer = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(pcm.size * 2)

            val builtTrack = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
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
            track = builtTrack

            if (builtTrack.state != AudioTrack.STATE_INITIALIZED) {
                runCatching { builtTrack.release() }
                track = null
                return
            }

            val strayTrack: AudioTrack?
            synchronized(trackLock) {
                if (alarmGeneration.get() != expectedGen) {
                    strayTrack = null
                    runCatching { builtTrack.release() }
                    track = null
                    return
                }
                strayTrack = activeTrackRef.getAndSet(builtTrack)
            }
            strayTrack?.let { stray ->
                runCatching { stray.stop() }
                runCatching { stray.release() }
            }

            builtTrack.write(pcm, 0, pcm.size)
            val overallDeadline = SystemMonoliteClock.elapsedRealtimeMillis() + maxDurationMs
            while (alarmGeneration.get() == expectedGen &&
                SystemMonoliteClock.elapsedRealtimeMillis() < overallDeadline
            ) {
                val played = synchronized(trackLock) {
                    if (alarmGeneration.get() == expectedGen && activeTrackRef.get() === builtTrack) {
                        runCatching {
                            if (started) {
                                builtTrack.stop()
                                builtTrack.reloadStaticData()
                            }
                            builtTrack.play()
                            true
                        }.getOrDefault(false)
                    } else {
                        false
                    }
                }
                if (!played) break
                if (!started) {
                    started = true
                    onStarted()
                }
                val burstDeadline = SystemMonoliteClock.elapsedRealtimeMillis() + chimeDurationMs + 500L
                while (alarmGeneration.get() == expectedGen &&
                    SystemMonoliteClock.elapsedRealtimeMillis() < burstDeadline
                ) {
                    Thread.sleep(50L)
                }
            }
        } catch (_: Throwable) {
            // Best-effort alarm fallback; finally block releases resources and signals caller.
        } finally {
            track?.let { t ->
                val shouldRelease = synchronized(trackLock) {
                    activeTrackRef.compareAndSet(t, null)
                }
                if (shouldRelease) {
                    runCatching { t.stop() }
                    runCatching { t.release() }
                }
            }
            if (!started) {
                onStarted()
            }
        }
    }

    private fun requestAlarmAudioFocus(context: Context) {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .build()
                val granted = am.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
                if (granted) {
                    alarmFocusReqRef.set(req)
                }
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(null, AudioManager.STREAM_ALARM, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            }
        }
    }

    private fun abandonAlarmAudioFocus(context: Context) {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                (alarmFocusReqRef.getAndSet(null) as? AudioFocusRequest)?.let { am.abandonAudioFocusRequest(it) }
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(null)
            }
        }
    }

    private fun formatAlertDuration(seconds: Long): String {
        val mins = seconds / 60L
        return if (mins >= 1L) "${mins}m" else "${seconds}s"
    }
}

class PomodoroAlarmDismissReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_DISMISS_ALARM = "com.example.action.DISMISS_POMODORO_ALARM"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_DISMISS_ALARM) return
        PomodoroAlertNotifier.acceptAndStopAlarm(context.applicationContext)
    }
}
