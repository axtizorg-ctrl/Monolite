package com.example.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.random.Random

enum class WhiteNoiseProfile(val label: String) {
    SOFT_WHITE("Soft White"),
    DEEP_BROWN("Deep Brown")
}

data class WhiteNoiseUiState(
    val isPlaying: Boolean = false,
    val autoPlayWithTimer: Boolean = true,
    val volume: Float = 0.45f,
    val profile: WhiteNoiseProfile = WhiteNoiseProfile.SOFT_WHITE
)

/**
 * Generates seamless, zero-permission offline ambient white/brown noise via Android AudioTrack.
 * Handles audio focus changes (including transient pause/resume), headphone unplugging, and hardware init failures safely.
 */
class WhiteNoisePlayer(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(
        "monolite_noise_prefs",
        Context.MODE_PRIVATE
    )
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    // Single-threaded dispatcher guarantees sequential track.stop()/release() before starting a new AudioTrack.
    private val audioExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "monolite-white-noise").apply { isDaemon = true }
    }
    private val audioDispatcher = audioExecutor.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + audioDispatcher)
    private var playJob: Job? = null

    private val _state = MutableStateFlow(loadInitialState())
    val state: StateFlow<WhiteNoiseUiState> = _state.asStateFlow()

    @Volatile
    private var activeVolume: Float = _state.value.volume

    @Volatile
    private var activeProfile: WhiteNoiseProfile = _state.value.profile

    @Volatile
    private var duckMultiplier: Float = 1f

    @Volatile
    private var pausedForTransientFocusLoss: Boolean = false

    @Volatile
    private var startedByFocusTimer: Boolean = false

    private var focusRequestObj: Any? = null
    private var noisyReceiverRegistered = false

    private val trackLock = Any()

    @Volatile
    private var activeTrack: AudioTrack? = null

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                stop()
            }
        }
    }

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        handleAudioFocusChange(focusChange)
    }

    internal fun handleAudioFocusChange(focusChange: Int) {
        var shouldStop = false
        synchronized(this) {
            when (focusChange) {
                AudioManager.AUDIOFOCUS_LOSS -> {
                    pausedForTransientFocusLoss = false
                    shouldStop = true
                }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                    if (_state.value.isPlaying) {
                        pausedForTransientFocusLoss = true
                        playJob?.cancel()
                        playJob = null
                        _state.value = _state.value.copy(isPlaying = false)
                    }
                }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> duckMultiplier = 0.25f
                AudioManager.AUDIOFOCUS_GAIN -> {
                    duckMultiplier = 1f
                    if (pausedForTransientFocusLoss) {
                        pausedForTransientFocusLoss = false
                        _state.value = _state.value.copy(isPlaying = true)
                        launchAudioLoop()
                    }
                }
            }
        }
        if (shouldStop) {
            stop()
        }
    }

    internal fun isPausedForTransientLoss(): Boolean = pausedForTransientFocusLoss

    private fun loadInitialState(): WhiteNoiseUiState {
        val autoPlay = prefs.getBoolean(KEY_AUTO_PLAY, true)
        val volume = prefs.getFloat(KEY_VOLUME, 0.45f).coerceIn(0.05f, 1f)
        val profileName = prefs.getString(KEY_PROFILE, WhiteNoiseProfile.SOFT_WHITE.name)
        val profile = runCatching { WhiteNoiseProfile.valueOf(profileName ?: "") }
            .getOrDefault(WhiteNoiseProfile.SOFT_WHITE)
        return WhiteNoiseUiState(
            isPlaying = false,
            autoPlayWithTimer = autoPlay,
            volume = volume,
            profile = profile
        )
    }

    @Synchronized
    fun startFromFocusTimer() {
        startedByFocusTimer = true
        start()
    }

    @Synchronized
    fun stopIfAutoStartedByFocus() {
        if (startedByFocusTimer) {
            stop()
        }
    }

    @Synchronized
    fun start() {
        if (_state.value.isPlaying && playJob?.isActive == true) return
        pausedForTransientFocusLoss = false
        if (!requestAudioFocusCompat()) {
            _state.value = _state.value.copy(isPlaying = false)
            return
        }
        duckMultiplier = 1f
        registerNoisyReceiverIfNeeded()
        _state.value = _state.value.copy(isPlaying = true)
        launchAudioLoop()
    }

    fun stop() {
        val job: Job?
        val focusReqToAbandon: Any?
        synchronized(this) {
            pausedForTransientFocusLoss = false
            startedByFocusTimer = false
            job = playJob
            playJob = null
            focusReqToAbandon = focusRequestObj
            focusRequestObj = null
            unregisterNoisyReceiverIfNeeded()
            duckMultiplier = 1f
            if (_state.value.isPlaying) {
                _state.value = _state.value.copy(isPlaying = false)
            }
        }
        pauseAndStopActiveTrack()
        job?.cancel()
        abandonAudioFocusCompat(focusReqToAbandon)
    }

    private fun pauseAndStopActiveTrack() {
        synchronized(trackLock) {
            runCatching {
                activeTrack?.let { track ->
                    if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                        track.pause()
                        track.flush()
                        track.stop()
                    }
                }
            }
        }
    }

    /**
     * Stops brown/white noise synchronously and waits briefly for the audio thread to finish unwinding
     * before launching an alarm ringtone, preventing audio-focus collision or overlap.
     */
    fun stopBlocking(timeoutMs: Long = 350L) {
        val jobToJoin: Job?
        synchronized(this) {
            jobToJoin = playJob
        }
        stop()
        if (Looper.myLooper() == Looper.getMainLooper()) {
            // Never block the UI thread with runBlocking; stop() already paused the track and cancelled the job.
            return
        }
        if (jobToJoin != null && !jobToJoin.isCompleted) {
            runCatching {
                kotlinx.coroutines.runBlocking {
                    kotlinx.coroutines.withTimeoutOrNull(timeoutMs) {
                        jobToJoin.join()
                    }
                }
            }
        }
    }

    @Synchronized
    fun toggleManual() {
        startedByFocusTimer = false
        if (_state.value.isPlaying) stop() else start()
    }

    @Synchronized
    fun setAutoPlayWithTimer(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_PLAY, enabled).apply()
        _state.value = _state.value.copy(autoPlayWithTimer = enabled)
    }

    @Synchronized
    fun setVolume(volume: Float) {
        val clamped = volume.coerceIn(0.05f, 1f)
        activeVolume = clamped
        prefs.edit().putFloat(KEY_VOLUME, clamped).apply()
        _state.value = _state.value.copy(volume = clamped)
    }

    fun setProfile(profile: WhiteNoiseProfile) {
        val wasPlaying: Boolean
        val oldJob: Job?
        synchronized(this) {
            if (activeProfile == profile) return
            activeProfile = profile
            prefs.edit().putString(KEY_PROFILE, profile.name).apply()
            pausedForTransientFocusLoss = false
            wasPlaying = _state.value.isPlaying
            oldJob = playJob
            if (wasPlaying) {
                playJob = null
            }
            _state.value = _state.value.copy(profile = profile)
        }
        if (wasPlaying) {
            pauseAndStopActiveTrack()
            oldJob?.cancel()
            synchronized(this) {
                if (_state.value.isPlaying) {
                    launchAudioLoop()
                }
            }
        }
    }

    fun release() {
        stop()
        scope.cancel()
        runCatching { audioDispatcher.close() }
        runCatching { audioExecutor.shutdownNow() }
    }

    private fun requestAudioFocusCompat(): Boolean {
        val am = audioManager ?: return false
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(attrs)
                    .setAcceptsDelayedFocusGain(false)
                    .setWillPauseWhenDucked(false)
                    .setOnAudioFocusChangeListener(audioFocusListener)
                    .build()
                val granted = am.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
                focusRequestObj = if (granted) req else null
                granted
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(
                    audioFocusListener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN
                ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            }
        }.onFailure {
            focusRequestObj = null
        }.getOrDefault(false)
    }

    private fun abandonAudioFocusCompat(explicitRequest: Any? = null) {
        val am = audioManager ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = explicitRequest ?: focusRequestObj.also { focusRequestObj = null }
                (req as? AudioFocusRequest)?.let { am.abandonAudioFocusRequest(it) }
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(audioFocusListener)
            }
        }
    }

    private fun registerNoisyReceiverIfNeeded() {
        if (noisyReceiverRegistered) return
        runCatching {
            ContextCompat.registerReceiver(
                appContext,
                noisyReceiver,
                IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            noisyReceiverRegistered = true
        }
    }

    private fun unregisterNoisyReceiverIfNeeded() {
        if (!noisyReceiverRegistered) return
        runCatching { appContext.unregisterReceiver(noisyReceiver) }
        noisyReceiverRegistered = false
    }

    private fun launchAudioLoop() {
        playJob?.cancel()
        val chosenProfile = activeProfile
        playJob = scope.launch {
            val sampleRate = 22050
            val minBufBytes = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBufBytes <= 0) {
                val reqToAbandon: Any?
                synchronized(this@WhiteNoisePlayer) {
                    unregisterNoisyReceiverIfNeeded()
                    reqToAbandon = focusRequestObj
                    focusRequestObj = null
                    _state.value = _state.value.copy(isPlaying = false)
                }
                abandonAudioFocusCompat(reqToAbandon)
                return@launch
            }
            val bufferBytes = minBufBytes.coerceAtLeast(16384) * 2

            val track = runCatching {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(bufferBytes)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            }.getOrNull()

            if (track == null || track.state != AudioTrack.STATE_INITIALIZED) {
                runCatching { track?.release() }
                val reqToAbandon: Any?
                synchronized(this@WhiteNoisePlayer) {
                    unregisterNoisyReceiverIfNeeded()
                    reqToAbandon = focusRequestObj
                    focusRequestObj = null
                    _state.value = _state.value.copy(isPlaying = false)
                }
                abandonAudioFocusCompat(reqToAbandon)
                return@launch
            }
            synchronized(trackLock) {
                activeTrack = track
            }

            var exitedDueToFailure = false
            try {
                val loopSamples = buildSeamlessLoopBuffer(sampleRate = sampleRate, profile = chosenProfile)
                val chunkSamples = 4096
                val chunk = ShortArray(chunkSamples)
                var cursor = 0
                var fadeProgress = 0f
                val fadeSamples = (sampleRate * 0.12f).toInt().coerceAtLeast(1)

                track.play()
                while (isActive) {
                    val vol = activeVolume * duckMultiplier
                    for (i in 0 until chunkSamples) {
                        val raw = loopSamples[cursor]
                        cursor = (cursor + 1) % loopSamples.size
                        val fadeGain = if (fadeProgress < 1f) {
                            fadeProgress = (fadeProgress + 1f / fadeSamples).coerceAtMost(1f)
                            fadeProgress
                        } else 1f
                        val scaled = (raw * vol * fadeGain).toInt()
                            .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                        chunk[i] = scaled.toShort()
                    }
                    val written = track.write(chunk, 0, chunkSamples)
                    if (written < 0) {
                        exitedDueToFailure = true
                        break
                    }
                }
            } catch (_: kotlinx.coroutines.CancellationException) {
                // Normal coroutine cancellation from stop() / transient focus loss
            } catch (_: Throwable) {
                exitedDueToFailure = true
            } finally {
                synchronized(trackLock) {
                    if (activeTrack === track) {
                        activeTrack = null
                    }
                    runCatching {
                        if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                            track.pause()
                            track.flush()
                            track.stop()
                        }
                    }
                    runCatching { track.release() }
                }
                if (exitedDueToFailure) {
                    var reqToAbandon: Any? = null
                    synchronized(this@WhiteNoisePlayer) {
                        if (!pausedForTransientFocusLoss) {
                            unregisterNoisyReceiverIfNeeded()
                            reqToAbandon = focusRequestObj
                            focusRequestObj = null
                        }
                        _state.value = _state.value.copy(isPlaying = false)
                    }
                    if (reqToAbandon != null) {
                        abandonAudioFocusCompat(reqToAbandon)
                    }
                }
            }
        }
    }

    companion object {
        private const val KEY_AUTO_PLAY = "auto_play_with_timer"
        private const val KEY_VOLUME = "noise_volume"
        private const val KEY_PROFILE = "noise_profile"

        @Volatile
        private var INSTANCE: WhiteNoisePlayer? = null

        fun getInstance(context: Context): WhiteNoisePlayer {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: WhiteNoisePlayer(context.applicationContext).also { INSTANCE = it }
            }
        }

        internal fun buildSeamlessLoopBuffer(
            sampleRate: Int,
            profile: WhiteNoiseProfile,
            seconds: Int = 4
        ): ShortArray {
            val totalSamples = sampleRate * seconds
            val crossfadeSamples = (sampleRate * 0.15f).toInt().coerceAtMost(totalSamples / 4)
            val floats = FloatArray(totalSamples + crossfadeSamples)
            val rng = Random(42_137)

            var prev = 0f
            var brown = 0f
            for (i in floats.indices) {
                val white = rng.nextFloat() * 2f - 1f
                val sample = when (profile) {
                    WhiteNoiseProfile.SOFT_WHITE -> {
                        prev = prev * 0.62f + white * 0.38f
                        prev * 0.55f
                    }
                    WhiteNoiseProfile.DEEP_BROWN -> {
                        brown = (brown + 0.035f * white).coerceIn(-1f, 1f)
                        brown *= 0.996f
                        brown * 1.45f
                    }
                }
                floats[i] = sample.coerceIn(-0.95f, 0.95f)
            }

            val out = ShortArray(totalSamples)
            for (i in 0 until totalSamples) {
                val value = if (i < crossfadeSamples) {
                    val t = i.toFloat() / crossfadeSamples.toFloat()
                    val fadeIn = 0.5f * (1f - kotlin.math.cos(PI * t).toFloat())
                    val fadeOut = 1f - fadeIn
                    floats[i] * fadeIn + floats[totalSamples + i] * fadeOut
                } else {
                    floats[i]
                }
                out[i] = (value * Short.MAX_VALUE * 0.8f).toInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    .toShort()
            }
            return out
        }
    }
}
