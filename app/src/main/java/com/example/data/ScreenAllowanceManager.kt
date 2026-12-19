package com.example.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Enforces customizable focus-to-screen accounting with Screentime Stacking:
 * - Preset ratios (1:1, 2:1, 3:1, 5:1) or any custom Focus:App ratio (e.g. 50:10).
 * - Earned screen time stacks into `bankedVaultSeconds` instead of forcing immediate spend.
 * - Rest discipline bonus: skipping distracting apps during a Pomodoro rest timer stacks
 *   the full rest interval into the Screentime Bank.
 * - While a Pomodoro focus session is actively running, blocked apps stay locked.
 */
enum class ScreenExchangeMode(
    val label: String,
    val divisor: Int,
    val defaultFocusUnits: Int = divisor,
    val defaultAppUnits: Int = 1
) {
    ONE_TO_ONE("1:1 Ratio (60m focus = 60m app time)", 1, 1, 1),
    TWO_TO_ONE("2:1 Strict (60m focus = 30m app time)", 2, 2, 1),
    THREE_TO_ONE("3:1 Strict (60m focus = 20m app time)", 3, 3, 1),
    FIVE_TO_ONE("5:1 (50m focus = 10m app time)", 5, 5, 1),
    CUSTOM("Custom Ratio", 1, 1, 1)
}

data class ScreenAllowanceSnapshot(
    val bankedVaultSeconds: Long = 0L,
    val remainingUnlockSeconds: Long = 0L,
    val focusedSecondsToday: Long = 0L,
    val earnedUnlockSecondsToday: Long = 0L,
    val isFocusSessionActive: Boolean = false,
    val exchangeMode: ScreenExchangeMode = ScreenExchangeMode.ONE_TO_ONE,
    val ratioFocusUnits: Int = 1,
    val ratioAppUnits: Int = 1
) {
    val ratioShortLabel: String
        get() = "$ratioFocusUnits:$ratioAppUnits"

    val ratioSummaryLabel: String
        get() = when (exchangeMode) {
            ScreenExchangeMode.ONE_TO_ONE -> "1:1 (60m → 60m)"
            ScreenExchangeMode.TWO_TO_ONE -> "2:1 (60m → 30m)"
            ScreenExchangeMode.THREE_TO_ONE -> "3:1 (60m → 20m)"
            ScreenExchangeMode.FIVE_TO_ONE -> "5:1 (50m → 10m)"
            ScreenExchangeMode.CUSTOM -> "$ratioFocusUnits:$ratioAppUnits (${ratioFocusUnits}m → ${ratioAppUnits}m)"
        }
}

object ScreenAllowanceMath {
    /**
     * Computes exact unlock seconds granted for actual focused seconds using a preset mode.
     * Strictly capped so unlockSeconds <= focusedSeconds.
     */
    fun computeGrantedUnlockSeconds(
        actualFocusedSeconds: Long,
        mode: ScreenExchangeMode
    ): Long {
        return computeGrantedUnlockSeconds(
            actualFocusedSeconds = actualFocusedSeconds,
            focusUnits = mode.defaultFocusUnits,
            appUnits = mode.defaultAppUnits
        )
    }

    /**
     * Computes exact unlock seconds granted for actual focused seconds using custom Focus:App ratio.
     * Example: focusUnits=50, appUnits=10 -> 50m focus (3000s) earns 10m (600s).
     */
    fun computeGrantedUnlockSeconds(
        actualFocusedSeconds: Long,
        focusUnits: Int,
        appUnits: Int
    ): Long {
        if (actualFocusedSeconds <= 0L || focusUnits <= 0 || appUnits <= 0) return 0L
        val safeFocus = focusUnits.coerceIn(1, 180)
        val safeApp = appUnits.coerceIn(1, safeFocus)
        return ((actualFocusedSeconds * safeApp.toLong()) / safeFocus.toLong())
            .coerceAtMost(actualFocusedSeconds)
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

class ScreenAllowanceStore(
    context: Context,
    private val clock: MonoliteClock = SystemMonoliteClock,
    prefsName: String = "monolite_allowance_prefs",
    private val timerStoreOverride: PomodoroTimerStore? = null
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(
        prefsName,
        Context.MODE_PRIVATE
    )

    companion object {
        private const val KEY_BANKED_VAULT = "banked_vault_seconds"
        private const val KEY_REMAINING = "remaining_unlock_seconds"
        private const val KEY_FOCUSED_TODAY = "focused_seconds_today"
        private const val KEY_EARNED_TODAY = "earned_unlock_seconds_today"
        private const val KEY_FOCUS_ACTIVE = "is_focus_session_active"
        private const val KEY_MODE = "exchange_mode"
        private const val KEY_RATIO_FOCUS_UNITS = "ratio_focus_units"
        private const val KEY_RATIO_APP_UNITS = "ratio_app_units"
        private const val KEY_DAY = "allowance_day_key"

        @Volatile
        private var INSTANCE: ScreenAllowanceStore? = null

        fun getInstance(context: Context): ScreenAllowanceStore {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: ScreenAllowanceStore(context).also { INSTANCE = it }
            }
        }
    }

    private var lastConsumedMonotonicSecond: Long = Long.MIN_VALUE
    @Volatile
    private var lastWebsiteActivityElapsedMs: Long = Long.MIN_VALUE
    @Volatile
    private var lastActiveBlockedDomain: String? = null
    @Volatile
    private var activeWebsiteBrowserSessionDomain: String? = null

    private val _state = MutableStateFlow(readSnapshotInternal(updateState = false))
    val state: StateFlow<ScreenAllowanceSnapshot> = _state.asStateFlow()

    @Synchronized
    fun readSnapshot(): ScreenAllowanceSnapshot = readSnapshotInternal(updateState = true)

    @Synchronized
    private fun readSnapshotInternal(updateState: Boolean): ScreenAllowanceSnapshot {
        val today = CycleResetHelper.currentDayKey(clock.nowMillis())
        val storedDay = prefs.getString(KEY_DAY, null)
        var dayRolledOver = false
        if (storedDay == null) {
            prefs.edit().putString(KEY_DAY, today).apply()
            dayRolledOver = true
        } else if (today > storedDay) {
            // Decision 2 Option A: reset daily counters only; keep bankedVaultSeconds and any
            // already-paid active unlock pass running uninterrupted across midnight.
            prefs.edit()
                .putString(KEY_DAY, today)
                .putLong(KEY_FOCUSED_TODAY, 0L)
                .putLong(KEY_EARNED_TODAY, 0L)
                .apply()
            dayRolledOver = true
        }
        val modeName = prefs.getString(KEY_MODE, ScreenExchangeMode.ONE_TO_ONE.name)
        val mode = runCatching { ScreenExchangeMode.valueOf(modeName ?: "") }
            .getOrDefault(ScreenExchangeMode.ONE_TO_ONE)

        val focusUnits = if (mode == ScreenExchangeMode.CUSTOM) {
            prefs.getInt(KEY_RATIO_FOCUS_UNITS, 1).coerceIn(1, 180)
        } else {
            mode.defaultFocusUnits
        }
        val appUnits = if (mode == ScreenExchangeMode.CUSTOM) {
            prefs.getInt(KEY_RATIO_APP_UNITS, 1).coerceIn(1, focusUnits)
        } else {
            mode.defaultAppUnits
        }

        val snapshot = ScreenAllowanceSnapshot(
            bankedVaultSeconds = prefs.getLong(KEY_BANKED_VAULT, 0L).coerceAtLeast(0L),
            remainingUnlockSeconds = prefs.getLong(KEY_REMAINING, 0L).coerceAtLeast(0L),
            focusedSecondsToday = prefs.getLong(KEY_FOCUSED_TODAY, 0L).coerceAtLeast(0L),
            earnedUnlockSecondsToday = prefs.getLong(KEY_EARNED_TODAY, 0L).coerceAtLeast(0L),
            isFocusSessionActive = prefs.getBoolean(KEY_FOCUS_ACTIVE, false),
            exchangeMode = mode,
            ratioFocusUnits = focusUnits,
            ratioAppUnits = appUnits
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

    fun setFocusSessionActive(active: Boolean) {
        val shouldNotify = synchronized(this) {
            val wasLocked = !canOpenBlockedAppNow()
            prefs.edit().putBoolean(KEY_FOCUS_ACTIVE, active).apply()
            val snap = readSnapshotInternal(updateState = false)
            _state.value = snap
            active && !wasLocked
        }
        if (shouldNotify) {
            onPassBecameLocked?.invoke()
        }
    }

    @Synchronized
    fun setExchangeMode(mode: ScreenExchangeMode) {
        prefs.edit()
            .putString(KEY_MODE, mode.name)
            .apply {
                if (mode != ScreenExchangeMode.CUSTOM) {
                    putInt(KEY_RATIO_FOCUS_UNITS, mode.defaultFocusUnits)
                    putInt(KEY_RATIO_APP_UNITS, mode.defaultAppUnits)
                }
            }
            .apply()
        _state.value = readSnapshot()
    }

    @Synchronized
    fun setCustomRatio(focusUnits: Int, appUnits: Int) {
        val safeFocus = focusUnits.coerceIn(1, 180)
        val safeApp = appUnits.coerceIn(1, safeFocus)
        val matchedPreset = when {
            safeFocus == 1 && safeApp == 1 -> ScreenExchangeMode.ONE_TO_ONE
            safeFocus == 2 && safeApp == 1 -> ScreenExchangeMode.TWO_TO_ONE
            safeFocus == 3 && safeApp == 1 -> ScreenExchangeMode.THREE_TO_ONE
            safeFocus == 5 && safeApp == 1 -> ScreenExchangeMode.FIVE_TO_ONE
            else -> ScreenExchangeMode.CUSTOM
        }
        prefs.edit()
            .putString(KEY_MODE, matchedPreset.name)
            .putInt(KEY_RATIO_FOCUS_UNITS, safeFocus)
            .putInt(KEY_RATIO_APP_UNITS, safeApp)
            .apply()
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
            focusUnits = current.ratioFocusUnits,
            appUnits = current.ratioAppUnits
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
     * Stacks the full Pomodoro rest interval when the user skipped blocked apps and actually rested.
     */
    @Synchronized
    fun grantRestDisciplineBonus(restSeconds: Long): Long {
        if (restSeconds <= 0L) return 0L
        val current = readSnapshot()
        prefs.edit()
            .putLong(KEY_BANKED_VAULT, current.bankedVaultSeconds + restSeconds)
            .putLong(KEY_EARNED_TODAY, current.earnedUnlockSecondsToday + restSeconds)
            .apply()
        _state.value = readSnapshot()
        return restSeconds
    }

    /**
     * Moves a user-selected slice of stacked bank seconds into active unlock time.
     * Blocked apps and websites share this single unlock clock.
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

        val timerStore = timerStoreOverride ?: PomodoroTimerStore.getInstance(appContext)
        val timerUi = timerStore.readSnapshot(clock.nowMillis()).uiState
        if (timerUi.isBreakPhase && timerUi.isRunning) {
            timerStore.markBlockedAppUsedDuringBreak()
        }

        _state.value = readSnapshot()
        return spend
    }

    /**
     * Returns any unused active pass seconds back into the stacked bank and locks apps & websites immediately.
     */
    fun returnActivePassToBank() {
        synchronized(this) {
            val current = readSnapshot()
            val leftover = current.remainingUnlockSeconds.coerceAtLeast(0L)
            prefs.edit()
                .putLong(KEY_BANKED_VAULT, current.bankedVaultSeconds + leftover)
                .putLong(KEY_REMAINING, 0L)
                .apply()
            lastWebsiteActivityElapsedMs = Long.MIN_VALUE
            lastActiveBlockedDomain = null
            activeWebsiteBrowserSessionDomain = null
            _state.value = readSnapshot()
        }
        onPassBecameLocked?.invoke()
    }

    fun consumeBlockedScreenSeconds(seconds: Long = 1L): Long {
        val (next, becameLocked) = synchronized(this) {
            val current = readSnapshot()
            val nextVal = (current.remainingUnlockSeconds - seconds).coerceAtLeast(0L)
            prefs.edit().putLong(KEY_REMAINING, nextVal).apply()
            _state.value = readSnapshot()
            nextVal to (current.remainingUnlockSeconds > 0L && nextVal <= 0L)
        }
        if (becameLocked) {
            onPassBecameLocked?.invoke()
        }
        return next
    }

    /**
     * Single-clock atomic consumption shared between App Blocker and Website Blocker.
     * Deduplicates within the same monotonic elapsed second so overlapping App + Website use
     * never double-charges 2 seconds for 1 real elapsed second.
     */
    fun consumeSharedScreenSecondIfNeeded(): Long {
        val (next, becameLocked) = synchronized(this) {
            val current = readSnapshot()
            if (current.isFocusSessionActive || current.remainingUnlockSeconds <= 0L) {
                return 0L
            }
            val currentMonotonicSec = clock.elapsedRealtimeMillis() / 1000L
            if (currentMonotonicSec == lastConsumedMonotonicSecond) {
                return current.remainingUnlockSeconds
            }
            lastConsumedMonotonicSecond = currentMonotonicSec
            val nextVal = (current.remainingUnlockSeconds - 1L).coerceAtLeast(0L)
            prefs.edit().putLong(KEY_REMAINING, nextVal).apply()
            _state.value = readSnapshot()
            nextVal to (nextVal <= 0L)
        }
        if (becameLocked) {
            onPassBecameLocked?.invoke()
        }
        return next
    }

    @Synchronized
    fun recordBlockedWebsiteAccess(domain: String) {
        lastActiveBlockedDomain = domain
        lastWebsiteActivityElapsedMs = clock.elapsedRealtimeMillis()
        activeWebsiteBrowserSessionDomain = domain
        val timerStore = timerStoreOverride ?: PomodoroTimerStore.getInstance(appContext)
        val timerUi = timerStore.readSnapshot(clock.nowMillis()).uiState
        if (timerUi.isBreakPhase && timerUi.isRunning) {
            timerStore.markBlockedAppUsedDuringBreak()
        }
    }

    fun getActiveWebsiteBrowserSessionDomain(): String? = activeWebsiteBrowserSessionDomain

    fun clearActiveWebsiteBrowserSession() {
        activeWebsiteBrowserSessionDomain = null
    }

    fun getRecentBlockedWebsiteDomain(windowMs: Long = 30_000L): String? {
        val activeSessionDomain = activeWebsiteBrowserSessionDomain
        if (activeSessionDomain != null) return activeSessionDomain
        val recordedAt = lastWebsiteActivityElapsedMs
        if (recordedAt == Long.MIN_VALUE) return null
        val elapsed = clock.elapsedRealtimeMillis() - recordedAt
        return if (elapsed in 0L..windowMs) lastActiveBlockedDomain else null
    }

    fun clearRecentBlockedWebsiteActivity() {
        lastWebsiteActivityElapsedMs = Long.MIN_VALUE
        lastActiveBlockedDomain = null
        activeWebsiteBrowserSessionDomain = null
    }

    fun lockAllImmediately() {
        synchronized(this) {
            prefs.edit().putLong(KEY_REMAINING, 0L).apply()
            lastWebsiteActivityElapsedMs = Long.MIN_VALUE
            lastActiveBlockedDomain = null
            activeWebsiteBrowserSessionDomain = null
            _state.value = readSnapshot()
        }
        onPassBecameLocked?.invoke()
    }

    @Synchronized
    fun canOpenBlockedAppNow(): Boolean {
        val snap = readSnapshot()
        return !snap.isFocusSessionActive && snap.remainingUnlockSeconds > 0L
    }

    @Volatile
    private var onPassBecameLocked: (() -> Unit)? = null

    fun setOnPassBecameLockedListener(listener: (() -> Unit)?) {
        onPassBecameLocked = listener
    }
}
