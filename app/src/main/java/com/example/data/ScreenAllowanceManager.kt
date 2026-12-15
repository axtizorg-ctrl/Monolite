package com.example.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Enforces strict focus-to-screen accounting with Screentime Stacking:
 * - 1:1 Ratio: 60 mins of focus earns 60 mins of distracting app time (never inflated like 10m -> 30m).
 * - 2:1 Strict: 60 mins of focus earns 30 mins of distracting app time.
 * - Earned screen time stacks into `bankedVaultSeconds` instead of forcing immediate spend.
 * - Users choose how much stacked time to activate (`spendFromBank`), keeping the rest stacked.
 * - While a Pomodoro focus session is actively running, blocked apps stay locked.
 */
enum class ScreenExchangeMode(val label: String, val divisor: Int) {
    ONE_TO_ONE("1:1 Ratio (60m focus = 60m app time)", 1),
    TWO_TO_ONE("2:1 Strict (60m focus = 30m app time)", 2)
}

data class ScreenAllowanceSnapshot(
    val bankedVaultSeconds: Long = 0L,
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

    /**
     * Computes how many seconds can be moved from stacked bank into active screen unlock.
     */
    fun computeSpendableSeconds(
        requestedSeconds: Long,
        bankedVaultSeconds: Long
    ): Long {
        if (requestedSeconds <= 0L || bankedVaultSeconds <= 0L) return 0L
        return requestedSeconds.coerceAtMost(bankedVaultSeconds)
    }
}

class ScreenAllowanceStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        "monolite_allowance_prefs",
        Context.MODE_PRIVATE
    )

    companion object {
        private const val KEY_BANKED_VAULT = "banked_vault_seconds"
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

    private val _state = MutableStateFlow(readSnapshotInternal(updateState = false))
    val state: StateFlow<ScreenAllowanceSnapshot> = _state.asStateFlow()

    @Synchronized
    fun readSnapshot(): ScreenAllowanceSnapshot = readSnapshotInternal(updateState = true)

    @Synchronized
    private fun readSnapshotInternal(updateState: Boolean): ScreenAllowanceSnapshot {
        val today = CycleResetHelper.currentDayKey()
        val storedDay = prefs.getString(KEY_DAY, null)
        var dayRolledOver = false
        if (storedDay != today) {
            val currentBanked = prefs.getLong(KEY_BANKED_VAULT, 0L).coerceAtLeast(0L)
            val leftoverActive = if (storedDay != null) {
                prefs.getLong(KEY_REMAINING, 0L).coerceAtLeast(0L)
            } else 0L
            prefs.edit()
                .putString(KEY_DAY, today)
                .putLong(KEY_BANKED_VAULT, currentBanked + leftoverActive)
                .putLong(KEY_REMAINING, 0L)
                .putLong(KEY_FOCUSED_TODAY, 0L)
                .putLong(KEY_EARNED_TODAY, 0L)
                .apply()
            dayRolledOver = true
        }
        val modeName = prefs.getString(KEY_MODE, ScreenExchangeMode.ONE_TO_ONE.name)
        val mode = runCatching { ScreenExchangeMode.valueOf(modeName ?: "") }
            .getOrDefault(ScreenExchangeMode.ONE_TO_ONE)

        val snapshot = ScreenAllowanceSnapshot(
            bankedVaultSeconds = prefs.getLong(KEY_BANKED_VAULT, 0L).coerceAtLeast(0L),
            remainingUnlockSeconds = prefs.getLong(KEY_REMAINING, 0L).coerceAtLeast(0L),
            focusedSecondsToday = prefs.getLong(KEY_FOCUSED_TODAY, 0L).coerceAtLeast(0L),
            earnedUnlockSecondsToday = prefs.getLong(KEY_EARNED_TODAY, 0L).coerceAtLeast(0L),
            isFocusSessionActive = prefs.getBoolean(KEY_FOCUS_ACTIVE, false),
            exchangeMode = mode
        )
        if (updateState && dayRolledOver) {
            _state.value = snapshot
        }
        return snapshot
    }

    @Synchronized
    fun refreshState(): ScreenAllowanceSnapshot {
        val snap = readSnapshotInternal(updateState = false)
        _state.value = snap
        return snap
    }

    @Synchronized
    fun setFocusSessionActive(active: Boolean) {
        prefs.edit().putBoolean(KEY_FOCUS_ACTIVE, active).apply()
        _state.value = readSnapshotInternal(updateState = false)
    }

    @Synchronized
    fun setExchangeMode(mode: ScreenExchangeMode) {
        prefs.edit().putString(KEY_MODE, mode.name).apply()
        _state.value = readSnapshot()
    }

    /**
     * Adds earned screen unlock seconds to the persistent stacked screentime bank.
     * Unused time stays stacked across breaks and subsequent study sessions.
     */
    @Synchronized
    fun grantFocusReward(actualFocusedSeconds: Long): Long {
        val current = readSnapshot()
        val granted = ScreenAllowanceMath.computeGrantedUnlockSeconds(
            actualFocusedSeconds = actualFocusedSeconds,
            mode = current.exchangeMode
        )
        prefs.edit()
            .putLong(KEY_BANKED_VAULT, current.bankedVaultSeconds + granted)
            .putLong(KEY_FOCUSED_TODAY, current.focusedSecondsToday + actualFocusedSeconds)
            .putLong(KEY_EARNED_TODAY, current.earnedUnlockSecondsToday + granted)
            .apply()
        _state.value = readSnapshot()
        return granted
    }

    /**
     * Moves a user-selected slice of stacked bank seconds into active unlock time.
     * Blocked apps remain accessible until this active slice runs out, while any
     * unspent balance stays safely stacked in the bank.
     */
    @Synchronized
    fun spendFromBank(requestedSeconds: Long): Long {
        val current = readSnapshot()
        if (current.isFocusSessionActive) return 0L
        val spend = ScreenAllowanceMath.computeSpendableSeconds(
            requestedSeconds = requestedSeconds,
            bankedVaultSeconds = current.bankedVaultSeconds
        )
        if (spend <= 0L) return 0L
        prefs.edit()
            .putLong(KEY_BANKED_VAULT, (current.bankedVaultSeconds - spend).coerceAtLeast(0L))
            .putLong(KEY_REMAINING, current.remainingUnlockSeconds + spend)
            .apply()
        _state.value = readSnapshot()
        return spend
    }

    /**
     * Returns any unused active pass seconds back into the stacked bank and locks apps immediately.
     */
    @Synchronized
    fun returnActivePassToBank() {
        val current = readSnapshot()
        val leftover = current.remainingUnlockSeconds.coerceAtLeast(0L)
        prefs.edit()
            .putLong(KEY_BANKED_VAULT, current.bankedVaultSeconds + leftover)
            .putLong(KEY_REMAINING, 0L)
            .apply()
        _state.value = readSnapshot()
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
