package com.example.data

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

data class HabitTimerSnapshot(
    val activeHabitId: Long? = null,
    val dateKey: String? = null,
    val isRunning: Boolean = false,
    val elapsedSeconds: Long = 0L
)

/**
 * Monotonic timer store for time-based Habits.
 * Uses elapsedRealtimeMillis() for accurate background/sleep timing, bridges across reboots,
 * and splits elapsed seconds accurately across local midnight boundaries.
 * Independent from PomodoroTimerStore.
 */
class HabitTimerStore(
    context: Context,
    private val clock: MonoliteClock = SystemMonoliteClock,
    prefsName: String = "monolite_habit_timer_prefs"
) {
    private val prefs = context.applicationContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)

    companion object {
        private const val KEY_HABIT_ID = "habit_id"
        private const val KEY_DATE_KEY = "date_key"
        private const val KEY_IS_RUNNING = "is_running"
        private const val KEY_BASE_ELAPSED_SEC = "base_elapsed_sec"
        private const val KEY_STARTED_ELAPSED_MS = "started_elapsed_ms"
        private const val KEY_STARTED_WALL_MS = "started_wall_ms"
        private const val KEY_PENDING_SESSIONS = "pending_rollover_sessions"

        @Volatile
        private var INSTANCE: HabitTimerStore? = null

        fun getInstance(context: Context): HabitTimerStore {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: HabitTimerStore(context).also { INSTANCE = it }
            }
        }
    }

    @Synchronized
    fun readSnapshot(nowMillis: Long = clock.nowMillis()): HabitTimerSnapshot {
        val habitIdRaw = prefs.getLong(KEY_HABIT_ID, -1L)
        if (habitIdRaw <= 0L) return HabitTimerSnapshot()
        val storedDateKey = prefs.getString(KEY_DATE_KEY, null) ?: CycleResetHelper.currentDayKey(nowMillis)
        val isRunning = prefs.getBoolean(KEY_IS_RUNNING, false)
        val baseElapsed = prefs.getLong(KEY_BASE_ELAPSED_SEC, 0L).coerceAtLeast(0L)

        if (!isRunning) {
            return HabitTimerSnapshot(
                activeHabitId = habitIdRaw,
                dateKey = storedDateKey,
                isRunning = false,
                elapsedSeconds = baseElapsed
            )
        }

        val startedElapsed = prefs.getLong(KEY_STARTED_ELAPSED_MS, -1L)
        val startedWall = prefs.getLong(KEY_STARTED_WALL_MS, nowMillis)
        val elapsedNow = clock.elapsedRealtimeMillis()

        val totalSeconds = if (startedElapsed >= 0L && elapsedNow >= startedElapsed) {
            val deltaSeconds = ((elapsedNow - startedElapsed) / 1000L).coerceAtLeast(0L)
            baseElapsed + deltaSeconds
        } else {
            val wallDelta = ((nowMillis - startedWall) / 1000L).coerceAtLeast(elapsedNow / 1000L).coerceAtLeast(0L)
            val updatedBase = baseElapsed + wallDelta
            prefs.edit()
                .putLong(KEY_BASE_ELAPSED_SEC, updatedBase)
                .putLong(KEY_STARTED_ELAPSED_MS, elapsedNow)
                .putLong(KEY_STARTED_WALL_MS, nowMillis)
                .apply()
            updatedBase
        }

        val todayKey = CycleResetHelper.currentDayKey(nowMillis)
        val storedDayNum = HabitScheduleEngine.toDayNumber(storedDateKey)
        val todayDayNum = HabitScheduleEngine.toDayNumber(todayKey)
        if (storedDayNum != null && todayDayNum != null && todayDayNum > storedDayNum && totalSeconds > 0L) {
            // Running session crossed midnight: split completed prior day slices into pending rollover queue
            val split = splitDurationAcrossMidnight(
                habitId = habitIdRaw,
                initialDateKey = storedDateKey,
                totalSeconds = totalSeconds,
                endedAtMillis = nowMillis
            )
            val priorSlices = split.filter { it.dateKey < todayKey }
            val todaySliceSec = split.firstOrNull { it.dateKey == todayKey }?.durationSeconds ?: 0L
            if (priorSlices.isNotEmpty()) {
                appendPendingSessions(priorSlices)
                prefs.edit()
                    .putString(KEY_DATE_KEY, todayKey)
                    .putLong(KEY_BASE_ELAPSED_SEC, todaySliceSec)
                    .putLong(KEY_STARTED_ELAPSED_MS, elapsedNow)
                    .putLong(KEY_STARTED_WALL_MS, nowMillis)
                    .apply()
                return HabitTimerSnapshot(
                    activeHabitId = habitIdRaw,
                    dateKey = todayKey,
                    isRunning = true,
                    elapsedSeconds = todaySliceSec
                )
            }
        }

        return HabitTimerSnapshot(
            activeHabitId = habitIdRaw,
            dateKey = storedDateKey,
            isRunning = true,
            elapsedSeconds = totalSeconds
        )
    }

    @Synchronized
    fun start(habitId: Long, dateKey: String = CycleResetHelper.currentDayKey(clock.nowMillis())): HabitTimerSnapshot {
        val nowWall = clock.nowMillis()
        val current = readSnapshot(nowWall)
        val elapsedNow = clock.elapsedRealtimeMillis()

        val baseSec = if (current.activeHabitId == habitId) {
            if (current.dateKey != null && current.dateKey != dateKey) {
                if (current.elapsedSeconds > 0L) {
                    val endedAt = nowWall.coerceAtLeast(0L)
                    appendPendingSessions(
                        listOf(
                            ClaimedHabitSession(
                                habitId = habitId,
                                dateKey = current.dateKey,
                                durationSeconds = current.elapsedSeconds,
                                startedAt = (endedAt - current.elapsedSeconds * 1000L).coerceAtLeast(0L),
                                endedAt = endedAt
                            )
                        )
                    )
                }
                0L
            } else {
                current.elapsedSeconds
            }
        } else {
            0L
        }

        prefs.edit()
            .putLong(KEY_HABIT_ID, habitId)
            .putString(KEY_DATE_KEY, dateKey)
            .putBoolean(KEY_IS_RUNNING, true)
            .putLong(KEY_BASE_ELAPSED_SEC, baseSec)
            .putLong(KEY_STARTED_ELAPSED_MS, elapsedNow)
            .putLong(KEY_STARTED_WALL_MS, nowWall)
            .apply()

        return readSnapshot(nowWall)
    }

    @Synchronized
    fun pause(): HabitTimerSnapshot {
        val snap = readSnapshot()
        if (snap.activeHabitId == null) return snap
        prefs.edit()
            .putBoolean(KEY_IS_RUNNING, false)
            .putLong(KEY_BASE_ELAPSED_SEC, snap.elapsedSeconds)
            .remove(KEY_STARTED_ELAPSED_MS)
            .apply()
        return readSnapshot()
    }

    @Synchronized
    fun claimPendingRolloverSessions(): List<ClaimedHabitSession> {
        val raw = prefs.getString(KEY_PENDING_SESSIONS, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        prefs.edit().remove(KEY_PENDING_SESSIONS).apply()
        return decodePendingSessions(raw)
    }

    @Synchronized
    fun stopAndClaimSessions(): List<ClaimedHabitSession> {
        val nowWall = clock.nowMillis()
        val snap = readSnapshot(nowWall)
        val pending = claimPendingRolloverSessions().toMutableList()
        val habitId = snap.activeHabitId
        val duration = snap.elapsedSeconds
        val dateKey = snap.dateKey ?: CycleResetHelper.currentDayKey(nowWall)
        clearActiveOnly()
        if (habitId != null && duration > 0L) {
            pending.add(
                ClaimedHabitSession(
                    habitId = habitId,
                    dateKey = dateKey,
                    durationSeconds = duration,
                    startedAt = (nowWall - duration * 1000L).coerceAtLeast(0L),
                    endedAt = nowWall
                )
            )
        }
        return pending
    }

    @Synchronized
    fun stopAndClaimSession(): ClaimedHabitSession? {
        return stopAndClaimSessions().lastOrNull()
    }

    @Synchronized
    fun discard(): HabitTimerSnapshot {
        clearActiveOnly()
        return HabitTimerSnapshot()
    }

    private fun clearActiveOnly() {
        prefs.edit()
            .remove(KEY_HABIT_ID)
            .remove(KEY_DATE_KEY)
            .remove(KEY_IS_RUNNING)
            .remove(KEY_BASE_ELAPSED_SEC)
            .remove(KEY_STARTED_ELAPSED_MS)
            .remove(KEY_STARTED_WALL_MS)
            .apply()
    }

    private fun appendPendingSessions(sessions: List<ClaimedHabitSession>) {
        if (sessions.isEmpty()) return
        val existing = decodePendingSessions(prefs.getString(KEY_PENDING_SESSIONS, null).orEmpty())
        val combined = existing + sessions
        val serialized = combined.joinToString("\n") { s ->
            "${s.habitId}|${s.dateKey}|${s.durationSeconds}|${s.startedAt}|${s.endedAt}"
        }
        prefs.edit().putString(KEY_PENDING_SESSIONS, serialized).apply()
    }

    private fun decodePendingSessions(raw: String): List<ClaimedHabitSession> {
        if (raw.isBlank()) return emptyList()
        return raw.lineSequence().mapNotNull { line ->
            val parts = line.split('|')
            if (parts.size != 5) return@mapNotNull null
            val habitId = parts[0].toLongOrNull() ?: return@mapNotNull null
            val dateKey = parts[1].takeIf { it.length == 10 } ?: return@mapNotNull null
            val duration = parts[2].toLongOrNull()?.takeIf { it > 0L } ?: return@mapNotNull null
            val startedAt = parts[3].toLongOrNull() ?: 0L
            val endedAt = parts[4].toLongOrNull() ?: startedAt
            ClaimedHabitSession(habitId, dateKey, duration, startedAt, endedAt)
        }.toList()
    }

    private fun splitDurationAcrossMidnight(
        habitId: Long,
        initialDateKey: String,
        totalSeconds: Long,
        endedAtMillis: Long
    ): List<ClaimedHabitSession> {
        val currentDayKey = CycleResetHelper.currentDayKey(endedAtMillis)
        val df = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }
        val startDayParsed = runCatching { df.parse(initialDateKey) }.getOrNull()
        val todayDayParsed = runCatching { df.parse(currentDayKey) }.getOrNull()
        if (startDayParsed == null || todayDayParsed == null) {
            return listOf(
                ClaimedHabitSession(
                    habitId = habitId,
                    dateKey = initialDateKey,
                    durationSeconds = totalSeconds,
                    startedAt = (endedAtMillis - totalSeconds * 1000L).coerceAtLeast(0L),
                    endedAt = endedAtMillis
                )
            )
        }
        val todayMidnightCal = Calendar.getInstance().apply {
            time = todayDayParsed
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val todayMidnightMs = todayMidnightCal.timeInMillis
        val sinceMidnightSec = ((endedAtMillis - todayMidnightMs) / 1000L).coerceIn(0L, totalSeconds)
        val beforeMidnightSec = (totalSeconds - sinceMidnightSec).coerceAtLeast(0L)
        val results = mutableListOf<ClaimedHabitSession>()
        if (beforeMidnightSec > 0L) {
            results.add(
                ClaimedHabitSession(
                    habitId = habitId,
                    dateKey = initialDateKey,
                    durationSeconds = beforeMidnightSec,
                    startedAt = (todayMidnightMs - beforeMidnightSec * 1000L).coerceAtLeast(0L),
                    endedAt = todayMidnightMs
                )
            )
        }
        if (sinceMidnightSec > 0L) {
            results.add(
                ClaimedHabitSession(
                    habitId = habitId,
                    dateKey = currentDayKey,
                    durationSeconds = sinceMidnightSec,
                    startedAt = todayMidnightMs,
                    endedAt = endedAtMillis
                )
            )
        }
        return results
    }
}

data class ClaimedHabitSession(
    val habitId: Long,
    val dateKey: String,
    val durationSeconds: Long,
    val startedAt: Long,
    val endedAt: Long
)
