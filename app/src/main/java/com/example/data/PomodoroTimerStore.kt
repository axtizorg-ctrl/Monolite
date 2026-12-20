package com.example.data

import android.content.Context
import com.example.ui.PomodoroUiState

import java.util.UUID

data class LivePomodoroSnapshot(
    val uiState: PomodoroUiState,
    val hasExpiredJustNow: Boolean,
    val completionToken: String = ""
)

data class ClaimedExpiredInterval(
    val completedSnapshot: PomodoroUiState,
    val nextUiState: PomodoroUiState,
    val completionToken: String = ""
)

class PomodoroTimerStore(
    context: Context,
    private val clock: MonoliteClock = SystemMonoliteClock,
    prefsName: String = "monolite_pomodoro_prefs",
    private val scheduleAlarms: Boolean = true
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(
        prefsName,
        Context.MODE_PRIVATE
    )

    companion object {
        private const val KEY_TARGET_MINUTES = "target_minutes"
        private const val KEY_REST_MINUTES = "rest_minutes"
        private const val KEY_PRESET_NAME = "preset_name"
        private const val KEY_IS_BREAK = "is_break_phase"
        private const val KEY_IS_RUNNING = "is_running"
        private const val KEY_RUNNING_STARTED_AT = "running_started_at"
        private const val KEY_RUNNING_STARTED_ELAPSED = "running_started_elapsed"
        private const val KEY_BASE_REMAINING = "base_remaining_seconds"
        private const val KEY_BASE_ELAPSED = "base_elapsed_seconds"
        private const val KEY_USED_BLOCKED_DURING_BREAK = "used_blocked_during_break"
        private const val KEY_LINKED_TASK_ID = "linked_task_id"
        private const val KEY_LINKED_TASK_TITLE = "linked_task_title"
        private const val KEY_LINKED_TASK_SOURCE = "linked_task_source"
        private const val KEY_SESSION_TOKEN = "active_session_token"

        @Volatile
        private var INSTANCE: PomodoroTimerStore? = null

        fun getInstance(context: Context): PomodoroTimerStore {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: PomodoroTimerStore(context).also { INSTANCE = it }
            }
        }
    }

    @Synchronized
    fun readSnapshot(nowMillis: Long = clock.nowMillis()): LivePomodoroSnapshot {
        val targetMinutes = prefs.getInt(KEY_TARGET_MINUTES, 25).coerceIn(1, 180)
        val restMinutes = prefs.getInt(KEY_REST_MINUTES, 5).coerceIn(1, 60)
        val presetName = prefs.getString(KEY_PRESET_NAME, "Classic") ?: "Classic"
        val isBreak = prefs.getBoolean(KEY_IS_BREAK, false)
        val isRunning = prefs.getBoolean(KEY_IS_RUNNING, false)
        val defaultRemaining = (if (isBreak) restMinutes else targetMinutes) * 60L
        val baseRemaining = prefs.getLong(KEY_BASE_REMAINING, defaultRemaining).coerceAtLeast(0L)
        val baseElapsed = prefs.getLong(KEY_BASE_ELAPSED, 0L).coerceAtLeast(0L)
        val startedWall = prefs.getLong(KEY_RUNNING_STARTED_AT, nowMillis)
        val startedElapsed = prefs.getLong(KEY_RUNNING_STARTED_ELAPSED, -1L)
        val elapsedNow = clock.elapsedRealtimeMillis()
        val usedBlockedDuringBreak = prefs.getBoolean(KEY_USED_BLOCKED_DURING_BREAK, false)

        val linkedIdRaw = prefs.getLong(KEY_LINKED_TASK_ID, -1L)
        val linkedTaskId = if (linkedIdRaw > 0L) linkedIdRaw else null
        val linkedTaskTitle = prefs.getString(KEY_LINKED_TASK_TITLE, null)
        val linkedTaskSource = prefs.getString(KEY_LINKED_TASK_SOURCE, null)
        val sessionToken = prefs.getString(KEY_SESSION_TOKEN, null).orEmpty()

        return if (isRunning) {
            val deltaSeconds = if (startedElapsed >= 0L && elapsedNow >= startedElapsed) {
                // Normal running state: immune to manual wall-clock or timezone jumps
                ((elapsedNow - startedElapsed) / 1000L).coerceAtLeast(0L)
            } else {
                // Reboot detected (elapsedRealtime reset < startedElapsed) or legacy wall-clock entry:
                // bridge wall-clock delta across reboot and immediately re-anchor monotonic baseline
                val safeElapsed = elapsedNow.coerceAtLeast(0L)
                val rawWallDeltaMs = if (nowMillis >= startedWall) (nowMillis - startedWall) else 0L
                val maxDeltaMs = baseRemaining * 1000L
                val wallDeltaMs = rawWallDeltaMs.coerceAtLeast(safeElapsed).coerceAtMost(maxDeltaMs)
                val bridgedDeltaSeconds = (wallDeltaMs / 1000L).coerceAtLeast(0L)
                val bridgedAdded = bridgedDeltaSeconds.coerceAtMost(baseRemaining)
                val bridgedRemaining = (baseRemaining - bridgedDeltaSeconds).coerceAtLeast(0L)
                val bridgedElapsed = baseElapsed + bridgedAdded
                prefs.edit()
                    .putLong(KEY_BASE_REMAINING, bridgedRemaining)
                    .putLong(KEY_BASE_ELAPSED, bridgedElapsed)
                    .putLong(KEY_RUNNING_STARTED_ELAPSED, elapsedNow)
                    .putLong(KEY_RUNNING_STARTED_AT, nowMillis)
                    .commit()
                return LivePomodoroSnapshot(
                    uiState = PomodoroUiState(
                        targetMinutes = targetMinutes,
                        restMinutes = restMinutes,
                        presetName = presetName,
                        remainingSeconds = bridgedRemaining,
                        elapsedSeconds = bridgedElapsed,
                        isRunning = bridgedRemaining > 0L,
                        isBreakPhase = isBreak,
                        usedBlockedAppDuringBreak = usedBlockedDuringBreak,
                        linkedTaskId = linkedTaskId,
                        linkedTaskTitle = linkedTaskTitle,
                        linkedTaskSource = linkedTaskSource
                    ),
                    hasExpiredJustNow = bridgedRemaining <= 0L,
                    completionToken = sessionToken.ifBlank {
                        buildFallbackToken(isBreak, targetMinutes, restMinutes, startedWall)
                    }
                )
            }

            val remaining = (baseRemaining - deltaSeconds).coerceAtLeast(0L)
            val addedSeconds = deltaSeconds.coerceAtMost(baseRemaining)
            val elapsed = baseElapsed + addedSeconds
            val expired = baseRemaining - deltaSeconds <= 0L
            LivePomodoroSnapshot(
                uiState = PomodoroUiState(
                    targetMinutes = targetMinutes,
                    restMinutes = restMinutes,
                    presetName = presetName,
                    remainingSeconds = remaining,
                    elapsedSeconds = elapsed,
                    isRunning = !expired,
                    isBreakPhase = isBreak,
                    usedBlockedAppDuringBreak = usedBlockedDuringBreak,
                    linkedTaskId = linkedTaskId,
                    linkedTaskTitle = linkedTaskTitle,
                    linkedTaskSource = linkedTaskSource
                ),
                hasExpiredJustNow = expired,
                completionToken = sessionToken.ifBlank {
                    buildFallbackToken(isBreak, targetMinutes, restMinutes, startedWall)
                }
            )
        } else {
            LivePomodoroSnapshot(
                uiState = PomodoroUiState(
                    targetMinutes = targetMinutes,
                    restMinutes = restMinutes,
                    presetName = presetName,
                    remainingSeconds = baseRemaining,
                    elapsedSeconds = baseElapsed,
                    isRunning = false,
                    isBreakPhase = isBreak,
                    usedBlockedAppDuringBreak = usedBlockedDuringBreak,
                    linkedTaskId = linkedTaskId,
                    linkedTaskTitle = linkedTaskTitle,
                    linkedTaskSource = linkedTaskSource
                ),
                hasExpiredJustNow = false,
                completionToken = sessionToken
            )
        }
    }

    private fun buildFallbackToken(
        isBreak: Boolean,
        targetMinutes: Int,
        restMinutes: Int,
        startedWall: Long
    ): String = "pomo_${if (isBreak) "brk" else "foc"}_${targetMinutes}_${restMinutes}_$startedWall"

    /**
     * Reconciles active timer after device reboot, time change, or app update,
     * and reschedules the completion alarm if the interval is still running.
     */
    @JvmOverloads
    @Synchronized
    fun onDeviceBootOrTimeSync(nowMillis: Long = clock.nowMillis()): LivePomodoroSnapshot {
        val snap = readSnapshot(nowMillis)
        if (scheduleAlarms && snap.uiState.isRunning && !snap.hasExpiredJustNow) {
            PomodoroAlarmScheduler.schedule(appContext, snap.uiState.remainingSeconds, clock = clock)
        }
        return snap
    }

    @Synchronized
    fun claimExpiredInterval(nowMillis: Long = clock.nowMillis()): ClaimedExpiredInterval? {
        val snap = readSnapshot(nowMillis)
        if (!snap.hasExpiredJustNow) return null
        val completed = snap.uiState
        val next = if (completed.isBreakPhase) {
            resetToIdle()
        } else {
            enterBreakPhase()
        }
        return ClaimedExpiredInterval(
            completedSnapshot = completed,
            nextUiState = next,
            completionToken = snap.completionToken
        )
    }

    /**
     * Transitions the timer out of an expired interval only AFTER reward/record persistence succeeds.
     * Safe to call repeatedly; returns current state if already transitioned.
     */
    @Synchronized
    fun finalizeExpiredInterval(expectedToken: String, wasBreak: Boolean): PomodoroUiState {
        val current = readSnapshot()
        if (!current.hasExpiredJustNow || (expectedToken.isNotBlank() && current.completionToken != expectedToken)) {
            return current.uiState
        }
        return if (wasBreak) resetToIdle() else enterBreakPhase()
    }

    @Synchronized
    fun selectPreset(focusMinutes: Int, restMinutes: Int, presetName: String) {
        val current = readSnapshot().uiState
        if (current.isRunning) return
        val clampedFocus = focusMinutes.coerceIn(1, 180)
        val clampedRest = restMinutes.coerceIn(1, 60)
        prefs.edit()
            .putInt(KEY_TARGET_MINUTES, clampedFocus)
            .putInt(KEY_REST_MINUTES, clampedRest)
            .putString(KEY_PRESET_NAME, presetName.ifBlank { "${clampedFocus}/${clampedRest}" })
            .putBoolean(KEY_IS_BREAK, false)
            .putBoolean(KEY_IS_RUNNING, false)
            .putBoolean(KEY_USED_BLOCKED_DURING_BREAK, false)
            .putLong(KEY_BASE_REMAINING, clampedFocus * 60L)
            .putLong(KEY_BASE_ELAPSED, 0L)
            .remove(KEY_RUNNING_STARTED_AT)
            .remove(KEY_RUNNING_STARTED_ELAPSED)
            .remove(KEY_SESSION_TOKEN)
            .commit()
        if (scheduleAlarms) PomodoroAlarmScheduler.cancel(appContext)
    }

    @Synchronized
    fun selectTargetMinutes(minutes: Int) {
        val current = readSnapshot().uiState
        selectPreset(minutes, current.restMinutes, "${minutes}m Custom")
    }

    @Synchronized
    fun setLinkedTask(taskId: Long?, title: String?, source: String?) {
        prefs.edit()
            .putLong(KEY_LINKED_TASK_ID, taskId ?: -1L)
            .putString(KEY_LINKED_TASK_TITLE, title)
            .putString(KEY_LINKED_TASK_SOURCE, source)
            .commit()
    }

    @Synchronized
    fun markBlockedAppUsedDuringBreak() {
        val snap = readSnapshot().uiState
        if (snap.isBreakPhase && snap.isRunning && !snap.usedBlockedAppDuringBreak) {
            prefs.edit().putBoolean(KEY_USED_BLOCKED_DURING_BREAK, true).commit()
        }
    }

    @Synchronized
    fun start(nowMillis: Long = clock.nowMillis()): PomodoroUiState {
        val fullSnap = readSnapshot(nowMillis)
        // H3: never overwrite or restart a 1s timer when the interval has already expired (or reached 0s)
        if (fullSnap.hasExpiredJustNow || fullSnap.uiState.remainingSeconds <= 0L) {
            return fullSnap.uiState
        }
        val snap = fullSnap.uiState
        if (snap.isRunning) return snap
        val remaining = snap.remainingSeconds
        val elapsedNow = clock.elapsedRealtimeMillis()
        val rawStoredToken = prefs.getString(KEY_SESSION_TOKEN, null)
        val token = if (!rawStoredToken.isNullOrBlank()) {
            rawStoredToken
        } else {
            "pomo_${if (snap.isBreakPhase) "brk" else "foc"}_${UUID.randomUUID()}"
        }
        prefs.edit()
            .putBoolean(KEY_IS_RUNNING, true)
            .putLong(KEY_RUNNING_STARTED_AT, nowMillis)
            .putLong(KEY_RUNNING_STARTED_ELAPSED, elapsedNow)
            .putLong(KEY_BASE_REMAINING, remaining)
            .putLong(KEY_BASE_ELAPSED, snap.elapsedSeconds)
            .putString(KEY_SESSION_TOKEN, token)
            .apply {
                if (snap.isBreakPhase && snap.elapsedSeconds == 0L) {
                    putBoolean(KEY_USED_BLOCKED_DURING_BREAK, false)
                }
            }
            .commit()
        if (scheduleAlarms) PomodoroAlarmScheduler.schedule(appContext, remaining, clock = clock)
        return readSnapshot(nowMillis).uiState
    }

    @Synchronized
    fun pause(nowMillis: Long = clock.nowMillis()): PomodoroUiState {
        val fullSnap = readSnapshot(nowMillis)
        // H3: never erase hasExpiredJustNow by persisting isRunning=false, remaining=0
        if (fullSnap.hasExpiredJustNow) {
            return fullSnap.uiState
        }
        val snap = fullSnap.uiState
        prefs.edit()
            .putBoolean(KEY_IS_RUNNING, false)
            .putLong(KEY_BASE_REMAINING, snap.remainingSeconds)
            .putLong(KEY_BASE_ELAPSED, snap.elapsedSeconds)
            .remove(KEY_RUNNING_STARTED_AT)
            .remove(KEY_RUNNING_STARTED_ELAPSED)
            .commit()
        if (scheduleAlarms) PomodoroAlarmScheduler.cancel(appContext)
        return readSnapshot(nowMillis).uiState
    }

    @Synchronized
    fun ensureSessionToken(nowMillis: Long = clock.nowMillis()): String {
        val existing = prefs.getString(KEY_SESSION_TOKEN, null)
        if (!existing.isNullOrBlank()) return existing
        val generated = "pomo_manual_${nowMillis}_${UUID.randomUUID().toString().take(8)}"
        prefs.edit().putString(KEY_SESSION_TOKEN, generated).commit()
        return generated
    }

    @Synchronized
    fun resetToIdle(): PomodoroUiState {
        val targetMinutes = prefs.getInt(KEY_TARGET_MINUTES, 25).coerceIn(1, 180)
        prefs.edit()
            .putBoolean(KEY_IS_RUNNING, false)
            .putBoolean(KEY_IS_BREAK, false)
            .putBoolean(KEY_USED_BLOCKED_DURING_BREAK, false)
            .putLong(KEY_BASE_REMAINING, targetMinutes * 60L)
            .putLong(KEY_BASE_ELAPSED, 0L)
            .remove(KEY_RUNNING_STARTED_AT)
            .remove(KEY_RUNNING_STARTED_ELAPSED)
            .remove(KEY_SESSION_TOKEN)
            .commit()
        if (scheduleAlarms) PomodoroAlarmScheduler.cancel(appContext)
        return readSnapshot().uiState
    }

    @Synchronized
    fun clearTaskAndResetToIdle(): PomodoroUiState {
        val targetMinutes = prefs.getInt(KEY_TARGET_MINUTES, 25).coerceIn(1, 180)
        prefs.edit()
            .putBoolean(KEY_IS_RUNNING, false)
            .putBoolean(KEY_IS_BREAK, false)
            .putBoolean(KEY_USED_BLOCKED_DURING_BREAK, false)
            .putLong(KEY_BASE_REMAINING, targetMinutes * 60L)
            .putLong(KEY_BASE_ELAPSED, 0L)
            .putLong(KEY_LINKED_TASK_ID, -1L)
            .putString(KEY_LINKED_TASK_TITLE, null)
            .putString(KEY_LINKED_TASK_SOURCE, null)
            .remove(KEY_RUNNING_STARTED_AT)
            .remove(KEY_RUNNING_STARTED_ELAPSED)
            .remove(KEY_SESSION_TOKEN)
            .commit()
        if (scheduleAlarms) PomodoroAlarmScheduler.cancel(appContext)
        return readSnapshot().uiState
    }

    @Synchronized
    fun enterBreakPhase(): PomodoroUiState {
        val restMinutes = prefs.getInt(KEY_REST_MINUTES, 5).coerceIn(1, 60)
        prefs.edit()
            .putBoolean(KEY_IS_RUNNING, false)
            .putBoolean(KEY_IS_BREAK, true)
            .putBoolean(KEY_USED_BLOCKED_DURING_BREAK, false)
            .putLong(KEY_BASE_REMAINING, restMinutes * 60L)
            .putLong(KEY_BASE_ELAPSED, 0L)
            .putLong(KEY_LINKED_TASK_ID, -1L)
            .putString(KEY_LINKED_TASK_TITLE, null)
            .putString(KEY_LINKED_TASK_SOURCE, null)
            .remove(KEY_RUNNING_STARTED_AT)
            .remove(KEY_RUNNING_STARTED_ELAPSED)
            .remove(KEY_SESSION_TOKEN)
            .commit()
        if (scheduleAlarms) PomodoroAlarmScheduler.cancel(appContext)
        return readSnapshot().uiState
    }
}
