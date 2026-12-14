package com.example.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Enforces strict focus-to-screen accounting:
 * - Never inflates focus time (e.g., 10 min focus NEVER grants 30 min screen time).
 * - Screen unlock allowance is strictly capped at 1:1 (<= actual focused seconds) or 2:1 (half).
 * - While a Pomodoro focus session is actively running, blocked apps stay locked.
 */
enum class ScreenExchangeMode(val label: String, val divisor: Int) {
    ONE_TO_ONE("1:1 Exact (10m focus = 10m screen)", 1),
    TWO_TO_ONE("2:1 Strict (10m focus = 5m screen)", 2)
}

data class ScreenAllowanceSnapshot(
    val remainingUnlockSeconds: Long = 0L,
    val focusedSecondsToday: Long = 0L,
    val earnedUnlockSecondsToday: Long = 0L,
    val isFocusSessionActive: Boolean = false,
    val exchangeMode: ScreenExchangeMode = ScreenExchangeMode.ONE_TO_ONE
)

object ScreenAllowanceMath {
    /**
     * Computes exact unlock seconds granted for actual focused seconds.
     * Strictly capped so unlockSeconds <= focusedSeconds (never 3x like 10m -> 30m).
     */
    fun computeGrantedUnlockSeconds(
        actualFocusedSeconds: Long,
        mode: ScreenExchangeMode
    ): Long {
        if (actualFocusedSeconds <= 0L) return 0L
        val safeDivisor = mode.divisor.coerceAtLeast(1)
        return (actualFocusedSeconds / safeDivisor).coerceAtMost(actualFocusedSeconds)
    }
}

class ScreenAllowanceStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        "monolite_allowance_prefs",
        Context.MODE_PRIVATE
    )

    companion object {
        private const val KEY_REMAINING = "remaining_unlock_seconds"
        private const val KEY_FOCUSED_TODAY = "focused_seconds_today"
        private const val KEY_EARNED_TODAY = "earned_unlock_seconds_today"
        private const val KEY_FOCUS_ACTIVE = "is_focus_session_active"
        private const val KEY_MODE = "exchange_mode"
        private const val KEY_DAY = "allowance_day_key"

        @Volatile
        private var INSTANCE: ScreenAllowanceStore? = null

        fun getInstance(context: Context): ScreenAllowanceStore {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: ScreenAllowanceStore(context).also { INSTANCE = it }
            }
        }
    }

    private val _state = MutableStateFlow(readSnapshot())
    val state: StateFlow<ScreenAllowanceSnapshot> = _state.asStateFlow()

    @Synchronized
    fun readSnapshot(): ScreenAllowanceSnapshot {
        val today = CycleResetHelper.currentDayKey()
        val storedDay = prefs.getString(KEY_DAY, null)
        if (storedDay != today) {
            prefs.edit()
                .putString(KEY_DAY, today)
                .putLong(KEY_REMAINING, 0L)
                .putLong(KEY_FOCUSED_TODAY, 0L)
                .putLong(KEY_EARNED_TODAY, 0L)
                .apply()
        }
        val modeName = prefs.getString(KEY_MODE, ScreenExchangeMode.ONE_TO_ONE.name)
        val mode = runCatching { ScreenExchangeMode.valueOf(modeName ?: "") }
            .getOrDefault(ScreenExchangeMode.ONE_TO_ONE)

        return ScreenAllowanceSnapshot(
            remainingUnlockSeconds = prefs.getLong(KEY_REMAINING, 0L).coerceAtLeast(0L),
            focusedSecondsToday = prefs.getLong(KEY_FOCUSED_TODAY, 0L).coerceAtLeast(0L),
            earnedUnlockSecondsToday = prefs.getLong(KEY_EARNED_TODAY, 0L).coerceAtLeast(0L),
            isFocusSessionActive = prefs.getBoolean(KEY_FOCUS_ACTIVE, false),
            exchangeMode = mode
        )
    }

    @Synchronized
    fun setFocusSessionActive(active: Boolean) {
        prefs.edit().putBoolean(KEY_FOCUS_ACTIVE, active).apply()
        _state.value = readSnapshot()
    }

    @Synchronized
    fun setExchangeMode(mode: ScreenExchangeMode) {
        prefs.edit().putString(KEY_MODE, mode.name).apply()
        _state.value = readSnapshot()
    }

    @Synchronized
    fun grantFocusReward(actualFocusedSeconds: Long): Long {
        val current = readSnapshot()
        val granted = ScreenAllowanceMath.computeGrantedUnlockSeconds(
            actualFocusedSeconds = actualFocusedSeconds,
            mode = current.exchangeMode
        )
        prefs.edit()
            .putLong(KEY_REMAINING, current.remainingUnlockSeconds + granted)
            .putLong(KEY_FOCUSED_TODAY, current.focusedSecondsToday + actualFocusedSeconds)
            .putLong(KEY_EARNED_TODAY, current.earnedUnlockSecondsToday + granted)
            .apply()
        _state.value = readSnapshot()
        return granted
    }

    @Synchronized
    fun consumeBlockedScreenSeconds(seconds: Long = 1L): Long {
        val current = readSnapshot()
        val next = (current.remainingUnlockSeconds - seconds).coerceAtLeast(0L)
        prefs.edit().putLong(KEY_REMAINING, next).apply()
        _state.value = readSnapshot()
        return next
    }

    @Synchronized
    fun lockAllImmediately() {
        prefs.edit().putLong(KEY_REMAINING, 0L).apply()
        _state.value = readSnapshot()
    }

    @Synchronized
    fun canOpenBlockedAppNow(): Boolean {
        val snap = readSnapshot()
        return !snap.isFocusSessionActive && snap.remainingUnlockSeconds > 0L
    }
}
