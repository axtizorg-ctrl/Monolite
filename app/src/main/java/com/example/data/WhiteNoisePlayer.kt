package com.example.data

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin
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
 */
class WhiteNoisePlayer(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        "monolite_noise_prefs",
        Context.MODE_PRIVATE
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var playJob: Job? = null

    private val _state = MutableStateFlow(loadInitialState())
    val state: StateFlow<WhiteNoiseUiState> = _state.asStateFlow()

    @Volatile
    private var activeVolume: Float = _state.value.volume

    @Volatile
    private var activeProfile: WhiteNoiseProfile = _state.value.profile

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
    fun start() {
        if (_state.value.isPlaying && playJob?.isActive == true) return
        _state.value = _state.value.copy(isPlaying = true)
        launchAudioLoop()
    }

    @Synchronized
    fun stop() {
        playJob?.cancel()
        playJob = null
        if (_state.value.isPlaying) {
            _state.value = _state.value.copy(isPlaying = false)
        }
    }

    @Synchronized
    fun toggleManual() {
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

    @Synchronized
    fun setProfile(profile: WhiteNoiseProfile) {
        if (activeProfile == profile) return
        activeProfile = profile
        prefs.edit().putString(KEY_PROFILE, profile.name).apply()
        val wasPlaying = _state.value.isPlaying
        _state.value = _state.value.copy(profile = profile)
        if (wasPlaying) {
            playJob?.cancel()
            launchAudioLoop()
        }
    }

    fun release() {
        stop()
        scope.cancel()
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
            ).coerceAtLeast(4096)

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
                    .setBufferSizeInBytes(minBufBytes * 2)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            }.getOrNull() ?: run {
                _state.value = _state.value.copy(isPlaying = false)
                return@launch
            }

            try {
                val loopSamples = buildSeamlessLoopBuffer(sampleRate = sampleRate, profile = chosenProfile)
                val chunkSamples = 2048
                val chunk = ShortArray(chunkSamples)
                var cursor = 0
                var fadeProgress = 0f
                val fadeSamples = (sampleRate * 0.12f).toInt().coerceAtLeast(1)

                track.play()
                while (isActive) {
                    val vol = activeVolume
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
                    if (written < 0) break
                }
            } catch (_: Throwable) {
                // Gracefully exit audio loop on device interruption
            } finally {
                runCatching {
                    track.pause()
                    track.flush()
                    track.stop()
                }
                runCatching { track.release() }
            }
        }
    }

    companion object {
        private const val KEY_AUTO_PLAY = "auto_play_with_timer"
        private const val KEY_VOLUME = "noise_volume"
        private const val KEY_PROFILE = "noise_profile"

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
                        // Gentle 1-pole low-pass keeps white noise soothing without harsh hiss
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

            // Crossfade tail into head for a seamless click-free loop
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
