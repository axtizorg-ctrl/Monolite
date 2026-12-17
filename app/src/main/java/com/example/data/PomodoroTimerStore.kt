package com.example.data

import android.content.Context
import com.example.ui.PomodoroUiState

data class LivePomodoroSnapshot(
    val uiState: PomodoroUiState,
    val hasExpiredJustNow: Boolean
)

data class ClaimedExpiredInterval(
    val completedSnapshot: PomodoroUiState,
    val nextUiState: PomodoroUiState
)

class PomodoroTimerStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(
        "monolite_pomodoro_prefs",
        Context.MODE_PRIVATE
    )

    companion object {
        private const val KEY_TARGET_MINUTES = "target_minutes"
        private const val KEY_REST_MINUTES = "rest_minutes"
        private const val KEY_PRESET_NAME = "preset_name"
        private const val KEY_IS_BREAK = "is_break_phase"
        private const val KEY_IS_RUNNING = "is_running"
        private const val KEY_RUNNING_STARTED_AT = "running_started_at"
        private const val KEY_BASE_REMAINING = "base_remaining_seconds"
        private const val KEY_BASE_ELAPSED = "base_elapsed_seconds"
        private const val KEY_USED_BLOCKED_DURING_BREAK = "used_blocked_during_break"
        private const val KEY_LINKED_TASK_ID = "linked_task_id"
        private const val KEY_LINKED_TASK_TITLE = "linked_task_title"
        private const val KEY_LINKED_TASK_SOURCE = "linked_task_source"

        @Volatile
        private var INSTANCE: PomodoroTimerStore? = null

        fun getInstance(context: Context): PomodoroTimerStore {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: PomodoroTimerStore(context).also { INSTANCE = it }
            }
        }
    }

    @Synchronized
    fun readSnapshot(nowMillis: Long = System.currentTimeMillis()): LivePomodoroSnapshot {
        val targetMinutes = prefs.getInt(KEY_TARGET_MINUTES, 25).coerceIn(1, 180)
        val restMinutes = prefs.getInt(KEY_REST_MINUTES, 5).coerceIn(1, 60)
        val presetName = prefs.getString(KEY_PRESET_NAME, "Classic") ?: "Classic"
        val isBreak = prefs.getBoolean(KEY_IS_BREAK, false)
        val isRunning = prefs.getBoolean(KEY_IS_RUNNING, false)
        val defaultRemaining = (if (isBreak) restMinutes else targetMinutes) * 60L
        val baseRemaining = prefs.getLong(KEY_BASE_REMAINING, defaultRemaining).coerceAtLeast(0L)
        val baseElapsed = prefs.getLong(KEY_BASE_ELAPSED, 0L).coerceAtLeast(0L)
        val startedAt = prefs.getLong(KEY_RUNNING_STARTED_AT, nowMillis)
        val usedBlockedDuringBreak = prefs.getBoolean(KEY_USED_BLOCKED_DURING_BREAK, false)

        val linkedIdRaw = prefs.getLong(KEY_LINKED_TASK_ID, -1L)
        val linkedTaskId = if (linkedIdRaw > 0L) linkedIdRaw else null
        val linkedTaskTitle = prefs.getString(KEY_LINKED_TASK_TITLE, null)
        val linkedTaskSource = prefs.getString(KEY_LINKED_TASK_SOURCE, null)

        return if (isRunning) {
            val deltaSeconds = ((nowMillis - startedAt) / 1000L).coerceAtLeast(0L)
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
                hasExpiredJustNow = expired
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
                hasExpiredJustNow = false
            )
        }
    }

    @Synchronized
    fun claimExpiredInterval(nowMillis: Long = System.currentTimeMillis()): ClaimedExpiredInterval? {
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
            nextUiState = next
        )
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
            .apply()
        PomodoroAlarmScheduler.cancel(appContext)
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
            .apply()
    }

    @Synchronized
    fun markBlockedAppUsedDuringBreak() {
        val snap = readSnapshot().uiState
        if (snap.isBreakPhase && snap.isRunning && !snap.usedBlockedAppDuringBreak) {
            prefs.edit().putBoolean(KEY_USED_BLOCKED_DURING_BREAK, true).apply()
        }
    }

    @Synchronized
    fun start(nowMillis: Long = System.currentTimeMillis()): PomodoroUiState {
        val snap = readSnapshot(nowMillis).uiState
        if (snap.isRunning) return snap
        val remaining = snap.remainingSeconds.coerceAtLeast(1L)
        prefs.edit()
            .putBoolean(KEY_IS_RUNNING, true)
            .putLong(KEY_RUNNING_STARTED_AT, nowMillis)
            .putLong(KEY_BASE_REMAINING, remaining)
            .putLong(KEY_BASE_ELAPSED, snap.elapsedSeconds)
            .apply {
                if (snap.isBreakPhase && snap.elapsedSeconds == 0L) {
                    putBoolean(KEY_USED_BLOCKED_DURING_BREAK, false)
                }
            }
            .apply()
        PomodoroAlarmScheduler.schedule(appContext, remaining)
        return readSnapshot(nowMillis).uiState
    }

    @Synchronized
    fun pause(nowMillis: Long = System.currentTimeMillis()): PomodoroUiState {
        val snap = readSnapshot(nowMillis).uiState
        prefs.edit()
            .putBoolean(KEY_IS_RUNNING, false)
            .putLong(KEY_BASE_REMAINING, snap.remainingSeconds)
            .putLong(KEY_BASE_ELAPSED, snap.elapsedSeconds)
            .apply()
        PomodoroAlarmScheduler.cancel(appContext)
        return readSnapshot(nowMillis).uiState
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
            .apply()
        PomodoroAlarmScheduler.cancel(appContext)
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
            .apply()
        PomodoroAlarmScheduler.cancel(appContext)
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
            .apply()
        PomodoroAlarmScheduler.cancel(appContext)
        return readSnapshot().uiState
    }
}
