package com.example.data

import android.content.Context
import android.content.SharedPreferences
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
 * assigns deterministic per-session tokens persisted atomically with session state,
 * and uses single-commit pending+active updates + peek/ack semantics so crashes or
 * DB write failures never lose or duplicate logged time.
 * Independent from PomodoroTimerStore.
 */
class HabitTimerStore(
    context: Context,
    private val clock: MonoliteClock = SystemMonoliteClock,
    prefsName: String = "monolite_habit_timer_prefs",
    prefsOverride: SharedPreferences? = null
) {
    private val prefs = prefsOverride
        ?: context.applicationContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)

    companion object {
        private const val KEY_HABIT_ID = "habit_id"
        private const val KEY_DATE_KEY = "date_key"
        private const val KEY_IS_RUNNING = "is_running"
        private const val KEY_BASE_ELAPSED_SEC = "base_elapsed_sec"
        private const val KEY_STARTED_ELAPSED_MS = "started_elapsed_ms"
        private const val KEY_STARTED_WALL_MS = "started_wall_ms"
        private const val KEY_ACTIVE_TOKEN = "active_session_token"
        private const val KEY_PENDING_SESSIONS = "pending_rollover_sessions"

        @Volatile
        private var INSTANCE: HabitTimerStore? = null

        fun getInstance(context: Context): HabitTimerStore {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: HabitTimerStore(context).also { INSTANCE = it }
            }
        }

        private fun deterministicSessionId(
            habitId: Long,
            dateKey: String,
            sessionToken: String
        ): String = "${habitId}_${dateKey}_${sessionToken}"
    }

    private fun readOrInitializeActiveToken(): Pair<String, Boolean> {
        val existing = prefs.getString(KEY_ACTIVE_TOKEN, null)
        if (!existing.isNullOrBlank()) return existing to false
        val generated = UUID.randomUUID().toString().replace("-", "").take(12)
        prefs.edit().putString(KEY_ACTIVE_TOKEN, generated).commit()
        return generated to true
    }

    @Synchronized
    fun readSnapshot(nowMillis: Long = clock.nowMillis()): HabitTimerSnapshot {
        val habitIdRaw = prefs.getLong(KEY_HABIT_ID, -1L)
        if (habitIdRaw <= 0L) return HabitTimerSnapshot()
        val storedDateKey = prefs.getString(KEY_DATE_KEY, null) ?: CycleResetHelper.currentDayKey(nowMillis)
        val isRunning = prefs.getBoolean(KEY_IS_RUNNING, false)
        val baseElapsed = prefs.getLong(KEY_BASE_ELAPSED_SEC, 0L).coerceAtLeast(0L)
        val (activeToken, _) = readOrInitializeActiveToken()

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
                endedAtMillis = nowMillis,
                sessionToken = activeToken
            )
            val priorSlices = split.filter { it.dateKey < todayKey }
            val todaySliceSec = split.firstOrNull { it.dateKey == todayKey }?.durationSeconds ?: 0L
            if (priorSlices.isNotEmpty()) {
                val combinedPending = mergePendingSessions(priorSlices)
                // Single atomic commit of both queued prior slices AND today's active rollover cursor
                val committed = prefs.edit()
                    .putString(KEY_PENDING_SESSIONS, encodePendingSessions(combinedPending))
                    .putString(KEY_DATE_KEY, todayKey)
                    .putLong(KEY_BASE_ELAPSED_SEC, todaySliceSec)
                    .putLong(KEY_STARTED_ELAPSED_MS, elapsedNow)
                    .putLong(KEY_STARTED_WALL_MS, nowMillis)
                    .putString(KEY_ACTIVE_TOKEN, activeToken)
                    .commit()
                if (committed) {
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

        val existingToken = prefs.getString(KEY_ACTIVE_TOKEN, null)?.takeIf { it.isNotBlank() }
        val newToken = UUID.randomUUID().toString().replace("-", "").take(12)

        if (current.activeHabitId == habitId) {
            if (current.dateKey != null && current.dateKey != dateKey) {
                val editor = prefs.edit()
                if (current.elapsedSeconds > 0L) {
                    val sliceToken = existingToken ?: newToken
                    val endedAt = nowWall.coerceAtLeast(0L)
                    val startedAt = (endedAt - current.elapsedSeconds * 1000L).coerceAtLeast(0L)
                    val slice = ClaimedHabitSession(
                        habitId = habitId,
                        dateKey = current.dateKey,
                        durationSeconds = current.elapsedSeconds,
                        startedAt = startedAt,
                        endedAt = endedAt,
                        sessionId = deterministicSessionId(habitId, current.dateKey, sliceToken)
                    )
                    val combinedPending = mergePendingSessions(listOf(slice))
                    editor.putString(KEY_PENDING_SESSIONS, encodePendingSessions(combinedPending))
                }
                val nextToken = UUID.randomUUID().toString().replace("-", "").take(12)
                val committed = editor
                    .putLong(KEY_HABIT_ID, habitId)
                    .putString(KEY_DATE_KEY, dateKey)
                    .putBoolean(KEY_IS_RUNNING, true)
                    .putLong(KEY_BASE_ELAPSED_SEC, 0L)
                    .putLong(KEY_STARTED_ELAPSED_MS, elapsedNow)
                    .putLong(KEY_STARTED_WALL_MS, nowWall)
                    .putString(KEY_ACTIVE_TOKEN, nextToken)
                    .commit()
                if (!committed) {
                    // Never discard previous-day elapsed time if persistence failed
                    return current
                }
                return readSnapshot(nowWall)
            } else {
                val keepToken = existingToken ?: newToken
                val committed = prefs.edit()
                    .putLong(KEY_HABIT_ID, habitId)
                    .putString(KEY_DATE_KEY, dateKey)
                    .putBoolean(KEY_IS_RUNNING, true)
                    .putLong(KEY_BASE_ELAPSED_SEC, current.elapsedSeconds)
                    .putLong(KEY_STARTED_ELAPSED_MS, elapsedNow)
                    .putLong(KEY_STARTED_WALL_MS, nowWall)
                    .putString(KEY_ACTIVE_TOKEN, keepToken)
                    .commit()
                if (!committed) return current
                return readSnapshot(nowWall)
            }
        } else {
            val committed = prefs.edit()
                .putLong(KEY_HABIT_ID, habitId)
                .putString(KEY_DATE_KEY, dateKey)
                .putBoolean(KEY_IS_RUNNING, true)
                .putLong(KEY_BASE_ELAPSED_SEC, 0L)
                .putLong(KEY_STARTED_ELAPSED_MS, elapsedNow)
                .putLong(KEY_STARTED_WALL_MS, nowWall)
                .putString(KEY_ACTIVE_TOKEN, newToken)
                .commit()
            if (!committed) return current
            return readSnapshot(nowWall)
        }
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
     * Atomically queues the active session into the pending queue AND clears the active timer
     * in a single SharedPreferences commit() using the session's stable deterministic ID.
     * If commit() fails, active timer state is retained intact.
     * Callers MUST call [ackPendingRolloverSessions] for each session only after DB commit.
     */
    @Synchronized
    fun stopAndQueueSessions(): List<ClaimedHabitSession> {
        val nowWall = clock.nowMillis()
        val snap = readSnapshot(nowWall)
        val habitId = snap.activeHabitId
        val duration = snap.elapsedSeconds
        val dateKey = snap.dateKey ?: CycleResetHelper.currentDayKey(nowWall)
        val (activeToken, _) = readOrInitializeActiveToken()

        val editor = prefs.edit()
        if (habitId != null && duration > 0L) {
            val startedAt = (nowWall - duration * 1000L).coerceAtLeast(0L)
            val activeSession = ClaimedHabitSession(
                habitId = habitId,
                dateKey = dateKey,
                durationSeconds = duration,
                startedAt = startedAt,
                endedAt = nowWall,
                sessionId = deterministicSessionId(habitId, dateKey, activeToken)
            )
            val combinedPending = mergePendingSessions(listOf(activeSession))
            editor.putString(KEY_PENDING_SESSIONS, encodePendingSessions(combinedPending))
        }

        val committed = editor
            .remove(KEY_HABIT_ID)
            .remove(KEY_DATE_KEY)
            .remove(KEY_IS_RUNNING)
            .remove(KEY_BASE_ELAPSED_SEC)
            .remove(KEY_STARTED_ELAPSED_MS)
            .remove(KEY_STARTED_WALL_MS)
            .remove(KEY_ACTIVE_TOKEN)
            .commit()

        if (!committed) {
            return peekPendingRolloverSessions()
        }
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
            .remove(KEY_ACTIVE_TOKEN)
            .commit()
    }

    private fun mergePendingSessions(sessions: List<ClaimedHabitSession>): List<ClaimedHabitSession> {
        val existing = decodePendingSessions(prefs.getString(KEY_PENDING_SESSIONS, null).orEmpty())
        if (sessions.isEmpty()) return existing
        val existingIds = existing.map { it.sessionId }.toSet()
        return existing + sessions.filterNot { it.sessionId in existingIds }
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
        endedAtMillis: Long,
        sessionToken: String = "legacy"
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
                    sessionId = deterministicSessionId(habitId, initialDateKey, sessionToken)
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
                            sessionId = deterministicSessionId(habitId, currentDayKey, sessionToken)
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
                            sessionId = deterministicSessionId(habitId, sliceDateKey, sessionToken)
                        )
                    )
                    remainingSeconds -= dur
                }
            }
            guardDays++
        }

        // Preserve any remainder on currentDayKey if clock skewed strangely
        if (remainingSeconds > 0L) {
            val sAt = (endedAtMillis - remainingSeconds * 1000L).coerceAtLeast(0L)
            results.add(
                ClaimedHabitSession(
                    habitId = habitId,
                    dateKey = currentDayKey,
                    durationSeconds = remainingSeconds,
                    startedAt = sAt,
                    endedAt = endedAtMillis,
                    sessionId = deterministicSessionId(habitId, currentDayKey, sessionToken)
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
