package com.example.data

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

data class StreakSummary(
    val currentStreakDays: Int = 0,
    val longestStreakDays: Int = 0,
    val totalSuccessfulDays: Int = 0
)

data class HabitStreakSummary(
    val habitId: Long,
    val habitTitle: String,
    val scheduleSummary: String,
    val currentStreak: Int = 0,
    val longestStreak: Int = 0,
    val completedOccurrences: Int = 0,
    val scheduledOccurrences: Int = 0,
    val completionPercent: Int = 0,
    val totalEarnedXp: Int = 0,
    val isPaused: Boolean = false,
    val isArchived: Boolean = false
)

/**
 * Unified streak calculation engine across Monolite:
 * 1. Daily overall streak: xpGained > 0 OR tasksCompleted > 0 OR focusSeconds > 0.
 * 2. Scheduled habit streak: walks strictly across scheduled active dates for a habit.
 *    - Non-scheduled days (e.g. Tue/Thu for Mon/Wed/Fri) and paused spans never break streaks.
 *    - Requires 100% target completion (`isCompleted == true`) on scheduled days.
 */
object StreakCalculator {
    fun compute(
        records: List<WeeklyDayRecordEntity>,
        todayDateKey: String = CycleResetHelper.currentDayKey()
    ): StreakSummary {
        val successfulDateKeys = records
            .filter { isSuccessfulDay(it) }
            .mapNotNull { normalizeDateKey(it.dateKey) }
            .toSortedSet()

        if (successfulDateKeys.isEmpty()) {
            return StreakSummary()
        }

        val epochs = successfulDateKeys.mapNotNull { toDayNumber(it) }.sorted()
        if (epochs.isEmpty()) {
            return StreakSummary()
        }

        var longest = 1
        var run = 1
        for (i in 1 until epochs.size) {
            if (epochs[i] == epochs[i - 1] + 1L) {
                run++
                if (run > longest) longest = run
            } else {
                run = 1
            }
        }

        val todayEpoch = toDayNumber(todayDateKey) ?: epochs.last()
        val epochSet = epochs.toHashSet()
        var current = 0
        var probe = when {
            epochSet.contains(todayEpoch) -> todayEpoch
            epochSet.contains(todayEpoch - 1L) -> todayEpoch - 1L
            else -> Long.MIN_VALUE
        }
        while (probe != Long.MIN_VALUE && epochSet.contains(probe)) {
            current++
            probe -= 1L
        }

        return StreakSummary(
            currentStreakDays = current,
            longestStreakDays = maxOf(longest, current),
            totalSuccessfulDays = epochs.size
        )
    }

    fun computeScheduledHabitStreak(
        habit: HabitEntity,
        occurrences: List<HabitOccurrenceEntity>,
        todayDateKey: String = CycleResetHelper.currentDayKey(),
        pauseIntervals: List<HabitPauseIntervalEntity> = emptyList()
    ): HabitStreakSummary {
        val occByDate = occurrences.associateBy { it.dateKey }
        val startDay = HabitScheduleEngine.toDayNumber(habit.startDateKey)
        val todayDay = HabitScheduleEngine.toDayNumber(todayDateKey)
        if (startDay == null || todayDay == null) {
            return HabitStreakSummary(
                habitId = habit.id,
                habitTitle = habit.title,
                scheduleSummary = HabitScheduleEngine.formatScheduleSummary(habit),
                isPaused = habit.isPaused,
                isArchived = habit.isArchived
            )
        }

        val totalXp = occurrences.sumOf { it.earnedXp }
        val earliestOccDay = occurrences
            .mapNotNull { HabitScheduleEngine.toDayNumber(it.dateKey) }
            .minOrNull()
        val rawMinScanDay = minOf(startDay, earliestOccDay ?: startDay)
        val maxScanDay = todayDay
        val minScanDay = maxOf(rawMinScanDay, maxScanDay - 3650L)

        // Collect all scheduled or completed occurrence statuses in chronological order
        val scheduledStates = mutableListOf<Pair<String, Boolean>>()
        if (minScanDay <= maxScanDay) {
            for (day in minScanDay..maxScanDay) {
                val key = HabitScheduleEngine.fromDayNumber(day)
                val occ = occByDate[key]
                val completed = occ?.isCompleted == true
                val wasScheduled = HabitScheduleEngine.wasOriginallyScheduledOn(habit, key, pauseIntervals)
                if (completed || wasScheduled) {
                    scheduledStates.add(key to completed)
                }
            }
        }

        var longest = 0
        var run = 0
        var completedCount = 0
        scheduledStates.forEach { (_, done) ->
            if (done) {
                completedCount++
                run++
                if (run > longest) longest = run
            } else {
                run = 0
            }
        }

        // Current streak: today (if scheduled & not yet completed) does not break the streak from the previous scheduled day
        var current = 0
        val lastIdx = scheduledStates.lastIndex
        if (lastIdx >= 0) {
            val startProbeIdx = if (scheduledStates[lastIdx].first == todayDateKey && !scheduledStates[lastIdx].second) {
                lastIdx - 1
            } else {
                lastIdx
            }
            for (idx in startProbeIdx downTo 0) {
                if (scheduledStates[idx].second) {
                    current++
                } else {
                    break
                }
            }
        }

        val scheduledCount = scheduledStates.size
        val pct = if (scheduledCount > 0) ((completedCount * 100f) / scheduledCount.toFloat()).toInt().coerceIn(0, 100) else 0

        return HabitStreakSummary(
            habitId = habit.id,
            habitTitle = habit.title,
            scheduleSummary = HabitScheduleEngine.formatScheduleSummary(habit),
            currentStreak = current,
            longestStreak = maxOf(longest, current),
            completedOccurrences = completedCount,
            scheduledOccurrences = scheduledCount,
            completionPercent = pct,
            totalEarnedXp = totalXp,
            isPaused = habit.isPaused,
            isArchived = habit.isArchived
        )
    }

    fun isSuccessfulDay(record: WeeklyDayRecordEntity): Boolean {
        return record.xpGained > 0 || record.tasksCompleted > 0 || record.focusSeconds > 0L
    }

    private fun normalizeDateKey(raw: String): String? {
        val trimmed = raw.trim()
        return if (trimmed.length == 10 && toDayNumber(trimmed) != null) trimmed else null
    }

    private fun toDayNumber(dateKey: String): Long? {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            isLenient = false
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val parsed = runCatching { sdf.parse(dateKey) }.getOrNull() ?: return null
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            time = parsed
            set(Calendar.HOUR_OF_DAY, 12)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis / 86_400_000L
    }
}
