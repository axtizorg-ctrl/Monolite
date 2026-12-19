package com.example.data

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.UUID

data class HabitTimerSnapshot(
    val activeHabitId: Long? = null,
    val dateKey: String? = null,
    val isRunning: Boolean = false,
    val elapsedSeconds: Long = 0L
)

/**
 * Monotonic timer store for time-based Habits.
 * Uses elapsedRealtimeMillis() for accurate background/sleep timing, bridges across reboots,
 * splits elapsed seconds accurately across one or more local midnight boundaries,
 * and persists pending rollover sessions with commit()+peek/ack semantics so crashes or
 * DB write failures never lose logged time.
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

        private fun newSessionId(
            habitId: Long,
            dateKey: String,
            startedAt: Long,
            endedAt: Long,
            durationSeconds: Long
        ): String = "${habitId}_${dateKey}_${startedAt}_${endedAt}_${durationSeconds}_${UUID.randomUUID().toString().take(8)}"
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
                .commit()
            updatedBase
        }

        val todayKey = CycleResetHelper.currentDayKey(nowMillis)
        val storedDayNum = HabitScheduleEngine.toDayNumber(storedDateKey)
        val todayDayNum = HabitScheduleEngine.toDayNumber(todayKey)
        if (storedDayNum != null && todayDayNum != null && todayDayNum > storedDayNum && totalSeconds > 0L) {
            val split = splitDurationAcrossMidnight(
                habitId = habitIdRaw,
                initialDateKey = storedDateKey,
                totalSeconds = totalSeconds,
                endedAtMillis = nowMillis
            )
            val priorSlices = split.filter { it.dateKey < todayKey }
            val todaySliceSec = split.firstOrNull { it.dateKey == todayKey }?.durationSeconds ?: 0L
            if (priorSlices.isNotEmpty()) {
                val queued = appendPendingSessions(priorSlices)
                if (queued) {
                    prefs.edit()
                        .putString(KEY_DATE_KEY, todayKey)
                        .putLong(KEY_BASE_ELAPSED_SEC, todaySliceSec)
                        .putLong(KEY_STARTED_ELAPSED_MS, elapsedNow)
                        .putLong(KEY_STARTED_WALL_MS, nowMillis)
                        .commit()
                    return HabitTimerSnapshot(
                        activeHabitId = habitIdRaw,
                        dateKey = todayKey,
                        isRunning = true,
                        elapsedSeconds = todaySliceSec
                    )
                }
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
                    val startedAt = (endedAt - current.elapsedSeconds * 1000L).coerceAtLeast(0L)
                    appendPendingSessions(
                        listOf(
                            ClaimedHabitSession(
                                habitId = habitId,
                                dateKey = current.dateKey,
                                durationSeconds = current.elapsedSeconds,
                                startedAt = startedAt,
                                endedAt = endedAt,
                                sessionId = newSessionId(habitId, current.dateKey, startedAt, endedAt, current.elapsedSeconds)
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
            .commit()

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
            .commit()
        return readSnapshot()
    }

    /**
     * Reads all pending rollover / stopped sessions without removing them.
     * Callers MUST call [ackPendingRolloverSessions] only after Room persistence succeeds.
     */
    @Synchronized
    fun peekPendingRolloverSessions(): List<ClaimedHabitSession> {
        val raw = prefs.getString(KEY_PENDING_SESSIONS, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return decodePendingSessions(raw)
    }

    /**
     * Removes only the acknowledged session IDs after successful durable persistence.
     */
    @Synchronized
    fun ackPendingRolloverSessions(sessionIds: Set<String>) {
        if (sessionIds.isEmpty()) return
        val existing = decodePendingSessions(prefs.getString(KEY_PENDING_SESSIONS, null).orEmpty())
        if (existing.isEmpty()) return
        val remaining = existing.filterNot { it.sessionId in sessionIds }
        val editor = prefs.edit()
        if (remaining.isEmpty()) {
            editor.remove(KEY_PENDING_SESSIONS)
        } else {
            editor.putString(KEY_PENDING_SESSIONS, encodePendingSessions(remaining))
        }
        editor.commit()
    }

    /**
     * Legacy helper kept for compatibility — peeks pending sessions and clears immediately.
     * Production callers should use [peekPendingRolloverSessions] + [ackPendingRolloverSessions].
     */
    @Synchronized
    fun claimPendingRolloverSessions(): List<ClaimedHabitSession> {
        val pending = peekPendingRolloverSessions()
        if (pending.isNotEmpty()) {
            ackPendingRolloverSessions(pending.map { it.sessionId }.toSet())
        }
        return pending
    }

    /**
     * Durably queues the active session into the pending queue FIRST via commit(),
     * clears the active timer only after the pending queue write succeeds, and returns
     * all pending sessions (including prior rollover slices) for DB persistence.
     * Callers MUST call [ackPendingRolloverSessions] for each session only after DB commit.
     */
    @Synchronized
    fun stopAndQueueSessions(): List<ClaimedHabitSession> {
        val nowWall = clock.nowMillis()
        val snap = readSnapshot(nowWall)
        val habitId = snap.activeHabitId
        val duration = snap.elapsedSeconds
        val dateKey = snap.dateKey ?: CycleResetHelper.currentDayKey(nowWall)

        if (habitId != null && duration > 0L) {
            val startedAt = (nowWall - duration * 1000L).coerceAtLeast(0L)
            val activeSession = ClaimedHabitSession(
                habitId = habitId,
                dateKey = dateKey,
                durationSeconds = duration,
                startedAt = startedAt,
                endedAt = nowWall,
                sessionId = newSessionId(habitId, dateKey, startedAt, nowWall, duration)
            )
            val queued = appendPendingSessions(listOf(activeSession))
            if (!queued) {
                return peekPendingRolloverSessions()
            }
        }
        clearActiveOnly()
        return peekPendingRolloverSessions()
    }

    @Synchronized
    fun stopAndClaimSessions(): List<ClaimedHabitSession> {
        val queued = stopAndQueueSessions()
        if (queued.isNotEmpty()) {
            ackPendingRolloverSessions(queued.map { it.sessionId }.toSet())
        }
        return queued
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
            .commit()
    }

    private fun appendPendingSessions(sessions: List<ClaimedHabitSession>): Boolean {
        if (sessions.isEmpty()) return true
        val existing = decodePendingSessions(prefs.getString(KEY_PENDING_SESSIONS, null).orEmpty())
        val existingIds = existing.map { it.sessionId }.toSet()
        val combined = existing + sessions.filterNot { it.sessionId in existingIds }
        return prefs.edit()
            .putString(KEY_PENDING_SESSIONS, encodePendingSessions(combined))
            .commit()
    }

    private fun encodePendingSessions(sessions: List<ClaimedHabitSession>): String {
        return sessions.joinToString("\n") { s ->
            "${s.habitId}|${s.dateKey}|${s.durationSeconds}|${s.startedAt}|${s.endedAt}|${s.sessionId}"
        }
    }

    private fun decodePendingSessions(raw: String): List<ClaimedHabitSession> {
        if (raw.isBlank()) return emptyList()
        return raw.lineSequence().mapNotNull { line ->
            val parts = line.split('|')
            if (parts.size != 5 && parts.size != 6) return@mapNotNull null
            val habitId = parts[0].toLongOrNull() ?: return@mapNotNull null
            val dateKey = parts[1].takeIf { it.length == 10 } ?: return@mapNotNull null
            val duration = parts[2].toLongOrNull()?.takeIf { it > 0L } ?: return@mapNotNull null
            val startedAt = parts[3].toLongOrNull() ?: 0L
            val endedAt = parts[4].toLongOrNull() ?: startedAt
            val sessionId = if (parts.size == 6 && parts[5].isNotBlank()) {
                parts[5]
            } else {
                // Stable deterministic key for legacy 5-field entries so retries stay idempotent
                "legacy_${habitId}_${dateKey}_${startedAt}_${endedAt}_${duration}"
            }
            ClaimedHabitSession(habitId, dateKey, duration, startedAt, endedAt, sessionId)
        }.toList()
    }

    internal fun splitDurationAcrossMidnight(
        habitId: Long,
        initialDateKey: String,
        totalSeconds: Long,
        endedAtMillis: Long
    ): List<ClaimedHabitSession> {
        if (totalSeconds <= 0L) return emptyList()
        val currentDayKey = CycleResetHelper.currentDayKey(endedAtMillis)
        val df = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }
        val startDayParsed = runCatching { df.parse(initialDateKey) }.getOrNull()
        val todayDayParsed = runCatching { df.parse(currentDayKey) }.getOrNull()
        if (startDayParsed == null || todayDayParsed == null || initialDateKey >= currentDayKey) {
            val startedAt = (endedAtMillis - totalSeconds * 1000L).coerceAtLeast(0L)
            return listOf(
                ClaimedHabitSession(
                    habitId = habitId,
                    dateKey = initialDateKey,
                    durationSeconds = totalSeconds,
                    startedAt = startedAt,
                    endedAt = endedAtMillis,
                    sessionId = newSessionId(habitId, initialDateKey, startedAt, endedAtMillis, totalSeconds)
                )
            )
        }

        val sessionStartMs = (endedAtMillis - totalSeconds * 1000L).coerceAtLeast(0L)
        val cursor = Calendar.getInstance().apply {
            time = startDayParsed
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val results = mutableListOf<ClaimedHabitSession>()
        var remainingSeconds = totalSeconds
        var guardDays = 0

        while (remainingSeconds > 0L && guardDays < 3660) {
            val sliceDateKey = df.format(cursor.time)
            val dayStartMs = cursor.timeInMillis
            cursor.add(Calendar.DAY_OF_YEAR, 1)
            cursor.set(Calendar.HOUR_OF_DAY, 0)
            cursor.set(Calendar.MINUTE, 0)
            cursor.set(Calendar.SECOND, 0)
            cursor.set(Calendar.MILLISECOND, 0)
            val nextMidnightMs = cursor.timeInMillis

            val segStartMs = maxOf(sessionStartMs, dayStartMs)
            val isLastDay = sliceDateKey >= currentDayKey
            val segEndMs = if (isLastDay) endedAtMillis else minOf(endedAtMillis, nextMidnightMs)

            if (isLastDay) {
                val dur = remainingSeconds
                if (dur > 0L) {
                    val sAt = segStartMs.coerceAtMost(segEndMs)
                    results.add(
                        ClaimedHabitSession(
                            habitId = habitId,
                            dateKey = currentDayKey,
                            durationSeconds = dur,
                            startedAt = sAt,
                            endedAt = segEndMs,
                            sessionId = newSessionId(habitId, currentDayKey, sAt, segEndMs, dur)
                        )
                    )
                }
                remainingSeconds = 0L
                break
            } else if (segEndMs > segStartMs) {
                val rawSliceSec = ((segEndMs - segStartMs) / 1000L).coerceAtLeast(0L)
                val dur = rawSliceSec.coerceAtMost(remainingSeconds)
                if (dur > 0L) {
                    results.add(
                        ClaimedHabitSession(
                            habitId = habitId,
                            dateKey = sliceDateKey,
                            durationSeconds = dur,
                            startedAt = segStartMs,
                            endedAt = segEndMs,
                            sessionId = newSessionId(habitId, sliceDateKey, segStartMs, segEndMs, dur)
                        )
                    )
                    remainingSeconds -= dur
                }
            }
            guardDays++
        }

        // Preserve any remainder on initialDateKey if clock skewed strangely
        if (remainingSeconds > 0L) {
            val sAt = (endedAtMillis - remainingSeconds * 1000L).coerceAtLeast(0L)
            results.add(
                ClaimedHabitSession(
                    habitId = habitId,
                    dateKey = currentDayKey,
                    durationSeconds = remainingSeconds,
                    startedAt = sAt,
                    endedAt = endedAtMillis,
                    sessionId = newSessionId(habitId, currentDayKey, sAt, endedAtMillis, remainingSeconds)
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
    val endedAt: Long,
    val sessionId: String = "${habitId}_${dateKey}_${startedAt}_${endedAt}_${durationSeconds}"
)

