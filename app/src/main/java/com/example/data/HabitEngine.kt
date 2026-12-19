package com.example.data

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.floor
import kotlin.math.roundToLong

enum class HabitType(val storageValue: String, val displayLabel: String) {
    QUANTITY("QUANTITY", "Quantity"),
    TIME("TIME", "Timed")
}

enum class HabitScheduleType(val storageValue: String, val displayLabel: String) {
    DAILY("DAILY", "Every Day"),
    WEEKDAYS("WEEKDAYS", "Selected Days"),
    INTERVAL("INTERVAL", "Every N Days")
}

enum class HabitOccurrenceStatus {
    COMPLETED,
    PARTIAL,
    MISSED,
    PENDING_TODAY,
    UPCOMING,
    UNSCHEDULED,
    PAUSED,
    ARCHIVED
}

object HabitXpMath {
    /**
     * Exact specification formula:
     * Earned XP = floor(min(actual / expected, 1) * maxXP)
     * Always recomputed from authoritative daily total to avoid duplicate XP grants.
     */
    fun computeEarnedXp(
        actualValue: Double,
        expectedValue: Double,
        maxXp: Int
    ): Int {
        if (!actualValue.isFinite() || !expectedValue.isFinite() ||
            actualValue <= 0.0 || expectedValue <= 0.0 || maxXp <= 0
        ) return 0
        val ratio = (actualValue / expectedValue).coerceIn(0.0, 1.0)
        return floor(ratio * maxXp.toDouble()).toInt().coerceIn(0, maxXp)
    }

    /**
     * Mandatory rule: streak & full completion require 100% of scheduled target.
     */
    fun isTargetCompleted(actualValue: Double, expectedValue: Double): Boolean {
        return actualValue.isFinite() && expectedValue.isFinite() &&
            expectedValue > 0.0 && actualValue + 1e-6 >= expectedValue
    }

    fun completionFraction(actualValue: Double, expectedValue: Double): Float {
        if (!actualValue.isFinite() || !expectedValue.isFinite() ||
            expectedValue <= 0.0 || actualValue <= 0.0
        ) return 0f
        return (actualValue / expectedValue).toFloat().coerceIn(0f, 1f)
    }
}

object HabitScheduleEngine {

    private fun utcDateFormat(): SimpleDateFormat {
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            isLenient = false
            timeZone = TimeZone.getTimeZone("UTC")
        }
    }

    /**
     * Converts yyyy-MM-dd to an epoch day integer (UTC noon avoids DST shifts).
     */
    fun toDayNumber(dateKey: String): Long? {
        val trimmed = dateKey.trim()
        if (trimmed.length != 10) return null
        val parsed = runCatching { utcDateFormat().parse(trimmed) }.getOrNull() ?: return null
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            time = parsed
            set(Calendar.HOUR_OF_DAY, 12)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis / 86_400_000L
    }

    fun fromDayNumber(dayNumber: Long): String {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = dayNumber * 86_400_000L + 43_200_000L
        }
        return utcDateFormat().format(cal.time)
    }

    /**
     * Monday = 0 .. Sunday = 6
     */
    fun dayOfWeekIndex(dayNumber: Long): Int {
        // 1970-01-01 (day 0) was Thursday (index 3 in Mon=0..Sun=6)
        return (((dayNumber + 3L) % 7L + 7L) % 7L).toInt()
    }

    fun addDays(dateKey: String, deltaDays: Long): String? {
        val day = toDayNumber(dateKey) ?: return null
        return fromDayNumber(day + deltaDays)
    }

    fun dateRange(startDateKey: String, endDateKey: String, maxDays: Long = 3650L): List<String> {
        val start = toDayNumber(startDateKey) ?: return emptyList()
        val end = toDayNumber(endDateKey) ?: return emptyList()
        if (end < start) return emptyList()
        val clampedStart = maxOf(start, end - maxDays.coerceAtLeast(1L))
        return (clampedStart..end).map { fromDayNumber(it) }
    }

    fun matchesRuleWithinBounds(habit: HabitEntity, dateKey: String): Boolean {
        val targetDay = toDayNumber(dateKey) ?: return false
        val startDay = toDayNumber(habit.startDateKey) ?: return false
        if (targetDay < startDay) return false
        val endDay = habit.endDateKey?.takeIf { it.isNotBlank() }?.let { toDayNumber(it) }
        if (endDay != null && targetDay > endDay) return false

        return when (habit.scheduleType) {
            HabitScheduleType.DAILY.storageValue -> true
            HabitScheduleType.WEEKDAYS.storageValue -> {
                val dow = dayOfWeekIndex(targetDay)
                (habit.weekdaysMask and (1 shl dow)) != 0
            }
            HabitScheduleType.INTERVAL.storageValue -> {
                val interval = habit.intervalDays.coerceAtLeast(1).toLong()
                ((targetDay - startDay) % interval) == 0L
            }
            else -> true
        }
    }

    fun isDateInPauseInterval(
        habit: HabitEntity,
        pauseIntervals: List<HabitPauseIntervalEntity>,
        dateKey: String
    ): Boolean {
        val targetDay = toDayNumber(dateKey) ?: return false
        if (pauseIntervals.any { interval ->
                val start = toDayNumber(interval.pausedStartDateKey) ?: return@any false
                val end = interval.resumedDateKey?.takeIf { it.isNotBlank() }?.let { toDayNumber(it) }
                targetDay >= start && (end == null || targetDay < end)
            }
        ) {
            return true
        }
        val pausedDay = habit.pausedAtDateKey?.takeIf { habit.isPaused }?.let { toDayNumber(it) }
        return pausedDay != null && targetDay >= pausedDay && pauseIntervals.none { it.resumedDateKey == null }
    }

    fun isScheduledOn(habit: HabitEntity, dateKey: String): Boolean {
        if (habit.isDeleted || habit.isArchived || habit.isPaused) return false
        return matchesRuleWithinBounds(habit, dateKey)
    }

    /**
     * Checks whether a date was scheduled by rule & bounds while respecting historical
     * closed/open pause intervals as well as archive/delete transitions.
     */
    fun wasOriginallyScheduledOn(
        habit: HabitEntity,
        dateKey: String,
        pauseIntervals: List<HabitPauseIntervalEntity> = emptyList()
    ): Boolean {
        if (!matchesRuleWithinBounds(habit, dateKey)) return false
        val targetDay = toDayNumber(dateKey) ?: return false
        if (isDateInPauseInterval(habit, pauseIntervals, dateKey)) return false
        val archivedDay = habit.archivedAtDateKey?.takeIf { habit.isArchived }?.let { toDayNumber(it) }
        if (archivedDay != null && targetDay >= archivedDay) return false
        val deletedDay = habit.deletedAtDateKey?.takeIf { habit.isDeleted }?.let { toDayNumber(it) }
        if (deletedDay != null && targetDay >= deletedDay) return false
        return true
    }

    fun nextScheduledDateKey(
        habit: HabitEntity,
        afterDateKey: String,
        maxLookaheadDays: Int = 60
    ): String? {
        if (habit.isArchived || habit.isPaused || habit.isDeleted) return null
        val startProbe = (toDayNumber(afterDateKey) ?: return null) + 1L
        val habitStart = toDayNumber(habit.startDateKey) ?: return null
        val probeFrom = maxOf(startProbe, habitStart)
        val endBound = habit.endDateKey?.takeIf { it.isNotBlank() }?.let { toDayNumber(it) }
        for (offset in 0 until maxLookaheadDays) {
            val candidateDay = probeFrom + offset
            if (endBound != null && candidateDay > endBound) return null
            val candidateKey = fromDayNumber(candidateDay)
            if (isScheduledOn(habit, candidateKey)) return candidateKey
        }
        return null
    }

    fun hasMissedPriorScheduledDay(
        habit: HabitEntity,
        occurrencesByDate: Map<String, HabitOccurrenceEntity>,
        todayDateKey: String,
        lookbackDays: Int = 30,
        pauseIntervals: List<HabitPauseIntervalEntity> = emptyList()
    ): String? {
        if (habit.isArchived || habit.isPaused || habit.isDeleted) return null
        val todayDay = toDayNumber(todayDateKey) ?: return null
        val startDay = toDayNumber(habit.startDateKey) ?: return null
        val earliestDay = maxOf(startDay, todayDay - lookbackDays)
        for (day in (todayDay - 1L) downTo earliestDay) {
            val key = fromDayNumber(day)
            if (wasOriginallyScheduledOn(habit, key, pauseIntervals)) {
                val occ = occurrencesByDate[key]
                if (occ == null || !occ.isCompleted) {
                    return key
                }
            }
        }
        return null
    }

    fun formatScheduleSummary(habit: HabitEntity): String {
        return when (habit.scheduleType) {
            HabitScheduleType.DAILY.storageValue -> "Every day"
            HabitScheduleType.WEEKDAYS.storageValue -> {
                val labels = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
                val active = (0..6).filter { (habit.weekdaysMask and (1 shl it)) != 0 }.map { labels[it] }
                if (active.size == 7) "Every day" else if (active.isEmpty()) "No days selected" else active.joinToString(", ")
            }
            HabitScheduleType.INTERVAL.storageValue -> {
                val n = habit.intervalDays.coerceAtLeast(1)
                if (n == 1) "Every day" else "Every $n days"
            }
            else -> "Every day"
        }
    }

    fun formatValueWithUnit(value: Double, habitType: String, unitLabel: String): String {
        val safeValue = if (value.isFinite() && value >= 0.0) value else 0.0
        return if (habitType == HabitType.TIME.storageValue) {
            formatDurationBrief(safeValue.roundToLong().coerceAtLeast(0L))
        } else {
            val nearest = safeValue.roundToLong()
            val formattedNum = if (kotlin.math.abs(safeValue - nearest) < 1e-4) {
                nearest.toString()
            } else {
                String.format(Locale.US, "%.1f", safeValue)
            }
            if (unitLabel.isBlank()) formattedNum else "$formattedNum $unitLabel"
        }
    }

    fun formatDurationBrief(seconds: Long): String {
        val safe = seconds.coerceAtLeast(0L)
        val hrs = safe / 3600L
        val mins = (safe % 3600L) / 60L
        val secs = safe % 60L
        return when {
            hrs > 0L && mins > 0L -> "${hrs}h ${mins}m"
            hrs > 0L -> "${hrs}h"
            mins > 0L && secs > 0L -> "${mins}m ${secs}s"
            mins > 0L -> "${mins}m"
            else -> "${secs}s"
        }
    }
}
