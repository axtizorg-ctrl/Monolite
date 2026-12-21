package com.example.data

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

object CycleResetHelper {
    private val dateFormatter
        get() = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    private val monthFormatter
        get() = SimpleDateFormat("yyyy-MM", Locale.US)

    /**
     * Daily cycle resets every night after 12:00 AM (00:00).
     */
    fun currentDayKey(nowMillis: Long = System.currentTimeMillis()): String {
        return dateFormatter.format(Date(nowMillis))
    }

    fun currentMonthKey(nowMillis: Long = System.currentTimeMillis()): String {
        return monthFormatter.format(Date(nowMillis))
    }

    /**
     * Weekly cycle resets every Monday at 12:00 AM (00:00).
     * Returns the Monday date string (yyyy-MM-dd) starting the current week.
     */
    fun currentWeekKey(nowMillis: Long = System.currentTimeMillis()): String {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val daysSinceMonday = dayOfWeekIndex(nowMillis)
        if (daysSinceMonday > 0) {
            cal.add(Calendar.DAY_OF_YEAR, -daysSinceMonday)
        }
        return dateFormatter.apply { isLenient = false }.format(cal.time)
    }

    /**
     * Returns 0 for Monday through 6 for Sunday.
     */
    fun dayOfWeekIndex(nowMillis: Long = System.currentTimeMillis()): Int {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        return ((cal.get(Calendar.DAY_OF_WEEK) - Calendar.MONDAY + 7) % 7).coerceIn(0, 6)
    }

    fun dayOfWeekIndexForDateKey(dateKey: String): Int {
        val df = dateFormatter.apply { isLenient = false }
        val parsed = runCatching { df.parse(dateKey) }.getOrNull() ?: return dayOfWeekIndex()
        return dayOfWeekIndex(parsed.time)
    }

    fun weekKeyForDateKey(dateKey: String): String {
        val df = dateFormatter.apply { isLenient = false }
        val parsed = runCatching { df.parse(dateKey) }.getOrNull() ?: return currentWeekKey()
        return currentWeekKey(parsed.time)
    }

    fun nextMonthKey(monthKey: String): String? {
        val mf = monthFormatter.apply { isLenient = false }
        val parsed = runCatching { mf.parse(monthKey) }.getOrNull() ?: return null
        val cal = Calendar.getInstance().apply {
            time = parsed
            set(Calendar.DAY_OF_MONTH, 1)
            add(Calendar.MONTH, 1)
        }
        return mf.format(cal.time)
    }
}

object RoutineScheduleHelper {
    const val EVERY_DAY_MASK = 127 // bits 0..6 = Mon..Sun

    val SHORT_DAY_LABELS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    val SINGLE_CHAR_DAY_LABELS = listOf("M", "T", "W", "T", "F", "S", "S")
    val FULL_DAY_LABELS = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")

    fun normalizeMask(mask: Int): Int {
        val masked = mask and EVERY_DAY_MASK
        return masked
    }

    fun isMaskScheduledOnDay(mask: Int, dayOfWeekIndex: Int): Boolean {
        val bit = 1 shl dayOfWeekIndex.coerceIn(0, 6)
        return (mask and bit) != 0
    }

    fun isRoutineScheduledOnDay(
        routine: RoutineEntity,
        folder: RoutineFolderEntity?,
        dayOfWeekIndex: Int
    ): Boolean {
        if (folder != null && !isMaskScheduledOnDay(folder.weekdaysMask, dayOfWeekIndex)) {
            return false
        }
        return isMaskScheduledOnDay(routine.weekdaysMask, dayOfWeekIndex)
    }

    fun formatDaysSummary(weekdaysMask: Int): String {
        val normalized = weekdaysMask and EVERY_DAY_MASK
        return when (normalized) {
            EVERY_DAY_MASK -> "Every day"
            31 -> "Weekdays"
            96 -> "Weekends"
            0 -> "No days"
            else -> (0..6)
                .filter { (normalized and (1 shl it)) != 0 }
                .joinToString(", ") { SHORT_DAY_LABELS[it] }
        }
    }
}

class MonoliteRepository(
    private val context: Context,
    private val dao: MonoliteDao,
    private val clock: MonoliteClock = SystemMonoliteClock,
    private val prefsName: String = "monolite_prefs",
    private val allowanceStoreOverride: ScreenAllowanceStore? = null,
    private val database: MonoliteDatabase? = null
) {
    companion object {
        private val cycleResetMutex = Mutex()
        private val rewardReconcileMutex = Mutex()
        private const val KEY_LAST_DAY = "last_day_key"
        private const val KEY_LAST_WEEK = "last_week_key"
        private const val KEY_LAST_MONTH = "last_month_key"
        private const val KEY_MANUAL_RESET_FLOOR_DATE = "manual_reset_floor_date"
        private const val KEY_MANUAL_RESET_FLOOR_XP = "manual_reset_floor_xp"
        private const val KEY_MANUAL_RESET_FLOOR_TASKS = "manual_reset_floor_tasks"
        internal const val PENDING_BANK_REWARD_PREFIX = "PENDING_BANK_REWARD:"
    }

    private val prefs by lazy {
        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    }

    private suspend fun <T> runInTransaction(block: suspend () -> T): T {
        val db = database
        return if (db != null) {
            db.withTransaction { block() }
        } else {
            block()
        }
    }

    private fun Iterable<TaskEntity>.safeXpSum(): Int {
        var total = 0L
        for (task in this) {
            if (task.xp > 0) {
                total += task.xp.toLong()
                if (total >= Int.MAX_VALUE.toLong()) return Int.MAX_VALUE
            }
        }
        return total.toInt()
    }

    private fun safeAddNonNegativeInt(a: Int, b: Int): Int {
        return (a.coerceAtLeast(0).toLong() + b.coerceAtLeast(0).toLong())
            .coerceAtMost(Int.MAX_VALUE.toLong())
            .toInt()
    }

    private suspend fun readResetState(key: String, nowMillis: Long): String? {
        val dbVal = dao.getAppStateValue(key)
        if (dbVal != null) return dbVal
        val legacyVal = prefs.getString(key, null)
        if (legacyVal != null) {
            dao.upsertAppStateEntry(AppStateEntryEntity(key = key, value = legacyVal, updatedAt = nowMillis))
        }
        return legacyVal
    }

    private suspend fun readResetInt(key: String, nowMillis: Long): Int {
        val dbVal = dao.getAppStateValue(key)?.toIntOrNull()
        if (dbVal != null) return dbVal
        if (prefs.contains(key)) {
            val legacyInt = prefs.getInt(key, 0)
            dao.upsertAppStateEntry(AppStateEntryEntity(key = key, value = legacyInt.toString(), updatedAt = nowMillis))
            return legacyInt
        }
        return 0
    }

    private suspend fun writeResetState(
        key: String,
        value: String,
        nowMillis: Long,
        prefsMirror: MutableMap<String, Any>
    ) {
        dao.upsertAppStateEntry(AppStateEntryEntity(key = key, value = value, updatedAt = nowMillis))
        prefsMirror[key] = value
    }

    private suspend fun writeResetInt(
        key: String,
        value: Int,
        nowMillis: Long,
        prefsMirror: MutableMap<String, Any>
    ) {
        dao.upsertAppStateEntry(AppStateEntryEntity(key = key, value = value.toString(), updatedAt = nowMillis))
        prefsMirror[key] = value
    }

    private fun flushPrefsMirror(prefsMirror: Map<String, Any>) {
        if (prefsMirror.isEmpty()) return
        val editor = prefs.edit()
        prefsMirror.forEach { (k, v) ->
            when (v) {
                is String -> editor.putString(k, v)
                is Int -> editor.putInt(k, v)
            }
        }
        editor.apply()
    }

    val routineFolders: Flow<List<RoutineFolderEntity>> = dao.observeRoutineFolders()
    val routines: Flow<List<RoutineEntity>> = dao.observeRoutines()
    val allTasks: Flow<List<TaskEntity>> = dao.observeAllTasks()
    val dailyEvaluations: Flow<List<DailyEvaluationEntity>> = dao.observeDailyEvaluations()
    val blockedApps: Flow<List<BlockedAppEntity>> = dao.observeBlockedApps()
    val pomodoroSessions: Flow<List<PomodoroSessionEntity>> = dao.observePomodoroSessions()
    val moneyBudget: Flow<MoneyBudgetEntity?> = dao.observeMoneyBudget()
    val moneyAllocations: Flow<List<MoneyAllocationEntity>> = dao.observeMoneyAllocations()
    val allGoals: Flow<List<GoalEntity>> = dao.observeAllGoals()
    val milestoneRecords: Flow<List<MilestoneRecordEntity>> = dao.observeMilestoneRecords()
    val monthEndReviews: Flow<List<MonthEndReviewEntity>> = dao.observeMonthEndReviews()
    val pomodoroPresets: Flow<List<PomodoroPresetEntity>> = dao.observePomodoroPresets()
    val allWeeklyRecords: Flow<List<WeeklyDayRecordEntity>> = dao.observeAllWeeklyRecords()
    val allHabits: Flow<List<HabitEntity>> = dao.observeAllNonDeletedHabits()
    val allHabitsIncludingDeleted: Flow<List<HabitEntity>> = dao.observeAllHabitsIncludingDeleted()
    val allHabitOccurrences: Flow<List<HabitOccurrenceEntity>> = dao.observeAllHabitOccurrences()
    val allHabitPauseIntervals: Flow<List<HabitPauseIntervalEntity>> = dao.observeAllHabitPauseIntervals()
    val blockedDomains: Flow<List<BlockedDomainEntity>> = dao.observeBlockedDomains()

    fun observeHabitOccurrences(habitId: Long): Flow<List<HabitOccurrenceEntity>> =
        dao.observeHabitOccurrencesForHabit(habitId)

    fun observeHabitProgressEntries(habitId: Long): Flow<List<HabitProgressEntryEntity>> =
        dao.observeHabitProgressEntries(habitId)

    fun observeHabitTimeSessions(habitId: Long): Flow<List<HabitTimeSessionEntity>> =
        dao.observeHabitTimeSessions(habitId)

    fun observeWeeklyRecords(weekKey: String): Flow<List<WeeklyDayRecordEntity>> =
        dao.observeWeeklyRecords(weekKey)

    fun observeMissedTasks(weekKey: String): Flow<List<MissedTaskEntity>> =
        dao.observeMissedTasks(weekKey)

    suspend fun seedStarterDataIfNeeded() = withContext(Dispatchers.IO) {
        val now = clock.nowMillis()
        if (!prefs.getBoolean("seeded_folders_v1", false)) {
            if (dao.countRoutineFolders() == 0) {
                dao.insertRoutineFolder(
                    RoutineFolderEntity(name = "Morning", weekdaysMask = 127, sortOrder = 0, createdAt = now)
                )
                dao.insertRoutineFolder(
                    RoutineFolderEntity(name = "Daytime", weekdaysMask = 127, sortOrder = 1, createdAt = now + 1L)
                )
                dao.insertRoutineFolder(
                    RoutineFolderEntity(name = "Evening", weekdaysMask = 127, sortOrder = 2, createdAt = now + 2L)
                )
            }
            prefs.edit().putBoolean("seeded_folders_v1", true).apply()
        }
        if (prefs.getBoolean("seeded_v2", false)) return@withContext
        if (dao.countRoutines() == 0) {
            val folders = dao.getRoutineFoldersOnce()
            val morningFolderId = folders.firstOrNull { it.name.equals("Morning", ignoreCase = true) }?.id
            val daytimeFolderId = folders.firstOrNull { it.name.equals("Daytime", ignoreCase = true) }?.id
            val morningId = dao.insertRoutine(
                RoutineEntity(
                    folderId = morningFolderId,
                    title = "Morning Ascent",
                    subtitle = "06:00 • Clarity & Momentum",
                    defaultArtKey = "mountain",
                    weekdaysMask = RoutineScheduleHelper.EVERY_DAY_MASK,
                    createdAt = now
                )
            )
            val deepWorkId = dao.insertRoutine(
                RoutineEntity(
                    folderId = daytimeFolderId,
                    title = "Monolith Sprint",
                    subtitle = "09:00 • Deep Execution",
                    defaultArtKey = "monolith",
                    weekdaysMask = RoutineScheduleHelper.EVERY_DAY_MASK,
                    createdAt = now
                )
            )
            dao.insertTasks(
                listOf(
                    TaskEntity(routineId = morningId, title = "Hydrate & Sunlight", xp = 100, scheduledTime = "06:00 AM", isCompleted = true, completedAt = now, createdAt = now),
                    TaskEntity(routineId = morningId, title = "Breathwork & Mobility", xp = 150, scheduledTime = "06:20 AM", createdAt = now),
                    TaskEntity(routineId = morningId, title = "Zero-Distraction Plan", xp = 250, scheduledTime = "06:45 AM", createdAt = now),
                    TaskEntity(routineId = deepWorkId, title = "90-Min Architecture Block", xp = 200, scheduledTime = "09:00 AM", isCompleted = true, completedAt = now, createdAt = now),
                    TaskEntity(routineId = deepWorkId, title = "Ship Core Deliverable", xp = 200, scheduledTime = "10:45 AM", createdAt = now),
                    TaskEntity(routineId = deepWorkId, title = "Inbox & Review Sweep", xp = 100, scheduledTime = "04:30 PM", createdAt = now),
                    TaskEntity(routineId = null, title = "Read 20 Pages", xp = 50, isCompleted = true, completedAt = now, createdAt = now),
                    TaskEntity(routineId = null, title = "Evening Walk", xp = 150, createdAt = now),
                    TaskEntity(routineId = null, title = "Digital Sunset at 10 PM", xp = 300, createdAt = now)
                )
            )
        }

        val todayKey = CycleResetHelper.currentDayKey(now)
        val weekKey = CycleResetHelper.currentWeekKey(now)
        val monthKey = CycleResetHelper.currentMonthKey(now)
        val (effectiveDay, effectiveWeek, effectiveMonth) = runInTransaction {
            val day = dao.getAppStateValue(KEY_LAST_DAY) ?: todayKey.also {
                dao.upsertAppStateEntry(AppStateEntryEntity(KEY_LAST_DAY, it, now))
            }
            val week = dao.getAppStateValue(KEY_LAST_WEEK) ?: weekKey.also {
                dao.upsertAppStateEntry(AppStateEntryEntity(KEY_LAST_WEEK, it, now))
            }
            val month = dao.getAppStateValue(KEY_LAST_MONTH) ?: monthKey.also {
                dao.upsertAppStateEntry(AppStateEntryEntity(KEY_LAST_MONTH, it, now))
            }
            syncTodayWeeklyRecordInternal(now)
            Triple(day, week, month)
        }
        prefs.edit()
            .putBoolean("seeded_v2", true)
            .putString(KEY_LAST_DAY, effectiveDay)
            .putString(KEY_LAST_WEEK, effectiveWeek)
            .putString(KEY_LAST_MONTH, effectiveMonth)
            .commit()
        ensureDefaultPomodoroPresetsIfNeeded()
    }

    suspend fun ensureDefaultPomodoroPresetsIfNeeded() = withContext(Dispatchers.IO) {
        if (dao.countPomodoroPresets() == 0) {
            dao.insertPomodoroPresets(
                listOf(
                    PomodoroPresetEntity(name = "Starter", focusMinutes = 15, restMinutes = 3, isDefault = true),
                    PomodoroPresetEntity(name = "Classic", focusMinutes = 25, restMinutes = 5, isDefault = true),
                    PomodoroPresetEntity(name = "Deep Work", focusMinutes = 50, restMinutes = 10, isDefault = true),
                    PomodoroPresetEntity(name = "52/17", focusMinutes = 52, restMinutes = 17, isDefault = true),
                    PomodoroPresetEntity(name = "Flow State", focusMinutes = 90, restMinutes = 20, isDefault = true)
                )
            )
        }
    }

    /**
     * Checks daily (12:00 AM), weekly (Monday 12:00 AM), and monthly rollovers atomically.
     * Forward-only: backward clock or timezone shifts never wipe active tasks or re-trigger resets.
     * Never deletes historical weekly_day_records, missed_tasks, daily_evaluations, or task_archives.
     */
    suspend fun checkAndPerformCycleResets(): ResetOutcome = withContext(Dispatchers.IO) {
        cycleResetMutex.withLock {
            val prefsMirror = LinkedHashMap<String, Any>()
            val outcome = runInTransaction {
                val now = clock.nowMillis()
                val currentDay = CycleResetHelper.currentDayKey(now)
                val currentWeek = CycleResetHelper.currentWeekKey(now)
                val currentMonth = CycleResetHelper.currentMonthKey(now)

                val lastDay = readResetState(KEY_LAST_DAY, now)
                val lastWeek = readResetState(KEY_LAST_WEEK, now)
                val lastMonth = readResetState(KEY_LAST_MONTH, now)

                var didDailyReset = false
                var didWeeklyReset = false
                var monthEndFailureReview: MonthEndReviewEntity? = null

                // 1. Check daily 12:00 AM reset (strictly forward date movement only)
                if (lastDay == null) {
                    writeResetState(KEY_LAST_DAY, currentDay, now, prefsMirror)
                } else if (currentDay > lastDay) {
                    val tasks = dao.getAllTasksOnce()
                    val routineTitles = dao.getRoutinesOnce().associate { it.id to it.title }
                    val completedTasks = tasks.filter { it.isCompleted }
                    val missedTasks = tasks.filter { !it.isCompleted }

                    val prevWeek = CycleResetHelper.weekKeyForDateKey(lastDay)
                    val existingPrevRecord = dao.getWeeklyRecordByDate(lastDay)
                    val prevFloorXp = manualFloorXpForDate(lastDay, now)
                    val prevFloorTasks = manualFloorTasksForDate(lastDay, now)

                    // Save weekly day record for the day that just ended (keep floor if already logged/reset)
                    val earned = maxOf(safeAddNonNegativeInt(prevFloorXp, completedTasks.safeXpSum()), existingPrevRecord?.xpGained ?: 0)
                    val completedCount = maxOf(safeAddNonNegativeInt(prevFloorTasks, completedTasks.size), existingPrevRecord?.tasksCompleted ?: 0)

                    dao.upsertWeeklyDayRecord(
                        WeeklyDayRecordEntity(
                            id = existingPrevRecord?.id ?: 0L,
                            dateKey = lastDay,
                            weekKey = prevWeek,
                            dayOfWeekIndex = CycleResetHelper.dayOfWeekIndexForDateKey(lastDay),
                            xpGained = earned,
                            tasksCompleted = completedCount,
                            focusSeconds = existingPrevRecord?.focusSeconds ?: 0L
                        )
                    )

                    // Save daily evaluation for Tasks & Routines if not manually logged and any XP/work existed
                    if (completedCount > 0 && dao.getEvaluationByDate(lastDay) == null) {
                        val totalPlanned = tasks.safeXpSum().coerceAtLeast(earned)
                        val percent = if (totalPlanned > 0) ((earned.toFloat() / totalPlanned.toFloat()) * 100f).roundToInt() else 0
                        val rank = when {
                            percent >= 90 -> "MONOLITH"
                            percent >= 70 -> "APEX"
                            percent >= 45 -> "MOMENTUM"
                            percent > 0 -> "SPARK"
                            else -> "DORMANT"
                        }
                        dao.upsertDailyEvaluation(
                            DailyEvaluationEntity(
                                dateKey = lastDay,
                                earnedXp = earned,
                                totalPlannedXp = totalPlanned,
                                completionPercent = percent,
                                completedTasksCount = completedCount,
                                totalTasksCount = tasks.size.coerceAtLeast(completedCount),
                                rankTitle = rank,
                                note = "Auto-logged at 12:00 AM reset",
                                evaluatedAt = now
                            )
                        )
                    }

                    // Archive completed Normal Tasks before deleting active Normal Tasks
                    val completedNormalTasks = tasks.filter { it.routineId == null && it.isCompleted }
                    if (completedNormalTasks.isNotEmpty()) {
                        dao.insertTaskArchives(
                            completedNormalTasks.map { task ->
                                TaskArchiveEntity(
                                    originalTaskId = task.id,
                                    dateKey = lastDay,
                                    weekKey = prevWeek,
                                    title = task.title,
                                    sourceLabel = "Normal Tasks",
                                    xp = task.xp,
                                    recordedFocusSeconds = task.recordedFocusSeconds,
                                    completedAt = task.completedAt,
                                    archivedAt = now
                                )
                            }
                        )
                    }

                    // Record missed Tasks from that day
                    if (missedTasks.isNotEmpty()) {
                        dao.insertMissedTasks(
                            missedTasks.map { task ->
                                MissedTaskEntity(
                                    weekKey = prevWeek,
                                    dateKey = lastDay,
                                    title = task.title,
                                    sourceLabel = task.routineId?.let { routineTitles[it] } ?: "Normal Tasks",
                                    xp = task.xp,
                                    missedAt = now
                                )
                            }
                        )
                    }

                    // Delete ONLY Normal Tasks, and reset ONLY Routine Tasks checkboxes
                    dao.deleteAllNormalTasks()
                    dao.resetRoutineTaskCompletions()

                    writeResetState(KEY_LAST_DAY, currentDay, now, prefsMirror)
                    didDailyReset = true
                }

                // 2. Check weekly Monday 12:00 AM rollover (preserve historical week records & missed tasks)
                if (lastWeek == null) {
                    writeResetState(KEY_LAST_WEEK, currentWeek, now, prefsMirror)
                } else if (currentWeek > lastWeek) {
                    writeResetState(KEY_LAST_WEEK, currentWeek, now, prefsMirror)
                    didWeeklyReset = true
                }

                // 3. Check end-of-month rollover for Monthly Goals across every missed month
                if (lastMonth == null) {
                    writeResetState(KEY_LAST_MONTH, currentMonth, now, prefsMirror)
                } else if (currentMonth > lastMonth) {
                    val allGoals = dao.getAllGoalsOnce()
                    var cursorMonth: String? = lastMonth
                    var guardMonths = 0
                    while (cursorMonth != null && cursorMonth < currentMonth && guardMonths < 120) {
                        val prevMonthlyGoals = allGoals.filter {
                            it.periodType == "MONTHLY" && it.periodKey == cursorMonth
                        }
                        if (prevMonthlyGoals.isNotEmpty()) {
                            val failed = prevMonthlyGoals.filter { !it.isCompleted }
                            if (failed.isNotEmpty()) {
                                val existingReview = dao.getMonthEndReviewByMonth(cursorMonth)
                                val review = MonthEndReviewEntity(
                                    id = existingReview?.id ?: 0L,
                                    monthKey = cursorMonth,
                                    completedCount = prevMonthlyGoals.size - failed.size,
                                    totalCount = prevMonthlyGoals.size,
                                    failedTitlesSummary = failed.joinToString(", ") { it.title },
                                    createdAt = now
                                )
                                dao.insertMonthEndReview(review)
                                monthEndFailureReview = review
                            }
                        }
                        cursorMonth = CycleResetHelper.nextMonthKey(cursorMonth)
                        guardMonths++
                    }
                    writeResetState(KEY_LAST_MONTH, currentMonth, now, prefsMirror)
                }

                syncTodayWeeklyRecordInternal(now, preserveFloor = true)

                ResetOutcome(
                    didDailyReset = didDailyReset,
                    didWeeklyReset = didWeeklyReset,
                    monthEndFailureReview = monthEndFailureReview
                )
            }
            // Mirror to legacy SharedPreferences strictly AFTER Room transaction commits
            flushPrefsMirror(prefsMirror)
            outcome
        }
    }

    private suspend fun manualFloorXpForDate(dateKey: String, nowMillis: Long = clock.nowMillis()): Int {
        return if (readResetState(KEY_MANUAL_RESET_FLOOR_DATE, nowMillis) == dateKey) {
            readResetInt(KEY_MANUAL_RESET_FLOOR_XP, nowMillis).coerceAtLeast(0)
        } else {
            0
        }
    }

    private suspend fun manualFloorTasksForDate(dateKey: String, nowMillis: Long = clock.nowMillis()): Int {
        return if (readResetState(KEY_MANUAL_RESET_FLOOR_DATE, nowMillis) == dateKey) {
            readResetInt(KEY_MANUAL_RESET_FLOOR_TASKS, nowMillis).coerceAtLeast(0)
        } else {
            0
        }
    }

    private suspend fun syncTodayWeeklyRecordInternal(
        nowMillis: Long = clock.nowMillis(),
        preserveFloor: Boolean = false
    ) {
        val tasks = dao.getAllTasksOnce()
        val completed = tasks.filter { it.isCompleted }
        val today = CycleResetHelper.currentDayKey(nowMillis)
        val week = CycleResetHelper.currentWeekKey(nowMillis)
        val existing = dao.getWeeklyRecordByDate(today)
        val floorXp = manualFloorXpForDate(today)
        val floorTasks = manualFloorTasksForDate(today)
        val liveXp = safeAddNonNegativeInt(floorXp, completed.safeXpSum())
        val liveTasks = safeAddNonNegativeInt(floorTasks, completed.size)

        dao.upsertWeeklyDayRecord(
            WeeklyDayRecordEntity(
                id = existing?.id ?: 0L,
                dateKey = today,
                weekKey = week,
                dayOfWeekIndex = CycleResetHelper.dayOfWeekIndex(nowMillis),
                xpGained = if (preserveFloor) maxOf(liveXp, existing?.xpGained ?: 0) else liveXp,
                tasksCompleted = if (preserveFloor) maxOf(liveTasks, existing?.tasksCompleted ?: 0) else liveTasks,
                focusSeconds = existing?.focusSeconds ?: 0L
            )
        )
    }

    suspend fun createRoutineFolder(
        name: String,
        weekdaysMask: Int = RoutineScheduleHelper.EVERY_DAY_MASK
    ): Long = withContext(Dispatchers.IO) {
        val cleanName = name.trim()
        val now = clock.nowMillis()
        runInTransaction {
            val nextSort = dao.countRoutineFolders()
            dao.insertRoutineFolder(
                RoutineFolderEntity(
                    name = cleanName,
                    weekdaysMask = RoutineScheduleHelper.normalizeMask(weekdaysMask),
                    isExpandedByDefault = true,
                    sortOrder = nextSort,
                    createdAt = now
                )
            )
        }
    }

    suspend fun updateRoutineFolder(folder: RoutineFolderEntity) = withContext(Dispatchers.IO) {
        dao.updateRoutineFolder(
            folder.copy(
                name = folder.name.trim(),
                weekdaysMask = RoutineScheduleHelper.normalizeMask(folder.weekdaysMask)
            )
        )
    }

    suspend fun deleteRoutineFolder(folderId: Long) = withContext(Dispatchers.IO) {
        runInTransaction {
            dao.clearFolderFromRoutines(folderId)
            dao.deleteRoutineFolder(folderId)
        }
    }

    suspend fun assignRoutineToFolder(routineId: Long, folderId: Long?) = withContext(Dispatchers.IO) {
        dao.assignRoutineToFolder(routineId, folderId)
    }

    suspend fun createRoutine(
        title: String,
        subtitle: String,
        artKey: String,
        folderId: Long? = null,
        weekdaysMask: Int = RoutineScheduleHelper.EVERY_DAY_MASK
    ): Long {
        return dao.insertRoutine(
            RoutineEntity(
                folderId = folderId,
                title = title.trim(),
                subtitle = subtitle.trim(),
                defaultArtKey = artKey,
                weekdaysMask = RoutineScheduleHelper.normalizeMask(weekdaysMask),
                createdAt = clock.nowMillis()
            )
        )
    }

    suspend fun updateRoutine(routine: RoutineEntity) {
        dao.updateRoutine(
            routine.copy(
                title = routine.title.trim(),
                subtitle = routine.subtitle.trim(),
                weekdaysMask = RoutineScheduleHelper.normalizeMask(routine.weekdaysMask)
            )
        )
    }

    suspend fun setRoutinePhoto(routineId: Long, uri: Uri): String? = withContext(Dispatchers.IO) {
        val savedPath = PhotoStorage.saveRoutinePhoto(context, routineId, uri) ?: return@withContext null
        val persisted = try {
            runInTransaction {
                if (dao.getRoutineById(routineId) == null) {
                    false
                } else {
                    dao.updateRoutinePhoto(routineId, savedPath)
                    true
                }
            }
        } catch (err: Throwable) {
            PhotoStorage.deleteRoutinePhoto(savedPath)
            throw err
        }
        if (!persisted) {
            PhotoStorage.deleteRoutinePhoto(savedPath)
            null
        } else {
            savedPath
        }
    }

    suspend fun removeRoutinePhoto(routine: RoutineEntity) = withContext(Dispatchers.IO) {
        val pathToDelete = runInTransaction {
            val current = dao.getRoutineById(routine.id)
            dao.updateRoutinePhoto(routine.id, null)
            current?.photoPath ?: routine.photoPath
        }
        PhotoStorage.deleteRoutinePhoto(pathToDelete)
    }

    suspend fun deleteRoutine(routine: RoutineEntity) = withContext(Dispatchers.IO) {
        val pathToDelete = runInTransaction {
            val current = dao.getRoutineById(routine.id)
            dao.deleteRoutine(routine.id)
            syncTodayWeeklyRecordInternal(clock.nowMillis())
            current?.photoPath ?: routine.photoPath
        }
        PhotoStorage.deleteRoutinePhoto(pathToDelete)
    }

    suspend fun addTask(
        routineId: Long?,
        title: String,
        xp: Int,
        scheduledTime: String = ""
    ) = withContext(Dispatchers.IO) {
        runInTransaction {
            val now = clock.nowMillis()
            dao.insertTask(
                TaskEntity(
                    routineId = routineId,
                    title = title.trim(),
                    xp = xp.coerceAtLeast(1),
                    scheduledTime = scheduledTime.trim(),
                    createdAt = now
                )
            )
            syncTodayWeeklyRecordInternal(now)
        }
    }

    suspend fun updateTask(task: TaskEntity) = withContext(Dispatchers.IO) {
        runInTransaction {
            dao.updateTask(task)
            syncTodayWeeklyRecordInternal(clock.nowMillis())
        }
    }

    suspend fun toggleTask(task: TaskEntity): TaskEntity? = withContext(Dispatchers.IO) {
        runInTransaction {
            val current = dao.getTaskById(task.id) ?: return@runInTransaction null
            val now = clock.nowMillis()
            val nextCompleted = !current.isCompleted
            val updated = current.copy(
                isCompleted = nextCompleted,
                completedAt = if (nextCompleted) now else null
            )
            dao.updateTask(updated)
            syncTodayWeeklyRecordInternal(now)
            updated
        }
    }

    suspend fun deleteTask(taskId: Long) = withContext(Dispatchers.IO) {
        runInTransaction {
            dao.deleteTask(taskId)
            syncTodayWeeklyRecordInternal(clock.nowMillis())
        }
    }

    suspend fun saveDailyEvaluation(evaluation: DailyEvaluationEntity) {
        dao.upsertDailyEvaluation(evaluation)
    }

    suspend fun deleteEvaluation(evaluationId: Long) {
        dao.deleteDailyEvaluation(evaluationId)
    }

    suspend fun evaluateDayAndOptionallyReset(
        evaluation: DailyEvaluationEntity,
        resetCheckboxesAfter: Boolean
    ) = withContext(Dispatchers.IO) {
        val prefsMirror = LinkedHashMap<String, Any>()
        runInTransaction {
            dao.upsertDailyEvaluation(evaluation)
            if (resetCheckboxesAfter) {
                resetTasksOnManualDayResetInternal(prefsMirror)
            }
        }
        flushPrefsMirror(prefsMirror)
    }

    suspend fun evaluateCurrentDayAuthoritative(
        note: String,
        resetCheckboxesAfter: Boolean
    ) = withContext(Dispatchers.IO) {
        val prefsMirror = LinkedHashMap<String, Any>()
        runInTransaction {
            val now = clock.nowMillis()
            val today = CycleResetHelper.currentDayKey(now)
            val tasks = dao.getAllTasksOnce()
            val totalPlannedXp = tasks.safeXpSum()
            val completed = tasks.filter { it.isCompleted }
            val earnedXp = completed.safeXpSum()
            val completionPercent = if (totalPlannedXp > 0) {
                ((completed.sumOf {
                    ((it.xp.toFloat() / totalPlannedXp.toFloat()) * 100f).toDouble()
                }).toFloat().coerceIn(0f, 100f)).roundToInt()
            } else 0
            val rankTitle = when {
                tasks.isEmpty() || completionPercent == 0 -> "DORMANT"
                completionPercent >= 90 -> "MONOLITH"
                completionPercent >= 70 -> "APEX"
                completionPercent >= 45 -> "MOMENTUM"
                else -> "SPARK"
            }
            dao.upsertDailyEvaluation(
                DailyEvaluationEntity(
                    dateKey = today,
                    earnedXp = earnedXp,
                    totalPlannedXp = totalPlannedXp,
                    completionPercent = completionPercent,
                    completedTasksCount = completed.size,
                    totalTasksCount = tasks.size,
                    rankTitle = rankTitle,
                    note = note.trim(),
                    evaluatedAt = now
                )
            )
            if (resetCheckboxesAfter) {
                resetTasksOnManualDayResetInternal(prefsMirror)
            }
        }
        flushPrefsMirror(prefsMirror)
    }

    suspend fun resetTasksOnManualDayReset() = withContext(Dispatchers.IO) {
        val prefsMirror = LinkedHashMap<String, Any>()
        runInTransaction {
            resetTasksOnManualDayResetInternal(prefsMirror)
        }
        flushPrefsMirror(prefsMirror)
    }

    private suspend fun resetTasksOnManualDayResetInternal(prefsMirror: MutableMap<String, Any>) {
        val now = clock.nowMillis()
        val today = CycleResetHelper.currentDayKey(now)
        val week = CycleResetHelper.currentWeekKey(now)
        val tasks = dao.getAllTasksOnce()
        val completed = tasks.filter { it.isCompleted }
        val existing = dao.getWeeklyRecordByDate(today)
        val prevFloorXp = manualFloorXpForDate(today, now)
        val prevFloorTasks = manualFloorTasksForDate(today, now)
        val newFloorXp = maxOf(safeAddNonNegativeInt(prevFloorXp, completed.safeXpSum()), existing?.xpGained ?: 0)
        val newFloorTasks = maxOf(safeAddNonNegativeInt(prevFloorTasks, completed.size), existing?.tasksCompleted ?: 0)

        writeResetState(KEY_MANUAL_RESET_FLOOR_DATE, today, now, prefsMirror)
        writeResetInt(KEY_MANUAL_RESET_FLOOR_XP, newFloorXp, now, prefsMirror)
        writeResetInt(KEY_MANUAL_RESET_FLOOR_TASKS, newFloorTasks, now, prefsMirror)

        val completedNormal = tasks.filter { it.routineId == null && it.isCompleted }
        if (completedNormal.isNotEmpty()) {
            dao.insertTaskArchives(
                completedNormal.map { task ->
                    TaskArchiveEntity(
                        originalTaskId = task.id,
                        dateKey = today,
                        weekKey = week,
                        title = task.title,
                        sourceLabel = "Normal Tasks",
                        xp = task.xp,
                        recordedFocusSeconds = task.recordedFocusSeconds,
                        completedAt = task.completedAt,
                        archivedAt = now
                    )
                }
            )
        }
        dao.deleteAllNormalTasks()
        dao.resetRoutineTaskCompletions()
        syncTodayWeeklyRecordInternal(now, preserveFloor = true)
    }

    suspend fun setAppBlocked(packageName: String, appName: String, blocked: Boolean) {
        if (blocked) {
            dao.upsertBlockedApp(BlockedAppEntity(packageName = packageName, appName = appName, addedAt = clock.nowMillis()))
        } else {
            dao.deleteBlockedApp(packageName)
        }
    }

    suspend fun reconcilePendingBankRewards(): Long = withContext(Dispatchers.IO) {
        val allowance = allowanceStoreOverride ?: ScreenAllowanceStore.getInstance(context)
        reconcilePendingBankRewardsInternal(allowance)
    }

    private suspend fun reconcilePendingBankRewardsInternal(allowance: ScreenAllowanceStore): Long {
        return rewardReconcileMutex.withLock {
            val entries = dao.getAppStateEntriesByPrefix(PENDING_BANK_REWARD_PREFIX)
            var totalCredited = 0L
            for (entry in entries) {
                val rewardId = entry.key.removePrefix(PENDING_BANK_REWARD_PREFIX)
                val parts = entry.value.split('|')
                val result = when (parts.firstOrNull()) {
                    "FOCUS" -> {
                        val granted = parts.getOrNull(1)?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                        val focused = parts.getOrNull(2)?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                        allowance.applyPendingFocusCredit(rewardId, granted, focused)
                    }
                    "REST" -> {
                        val restSec = parts.getOrNull(1)?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                        allowance.applyPendingRestCredit(rewardId, restSec)
                    }
                    else -> ScreenAllowanceStore.PendingCreditResult(0L, isDurableInPrefs = true)
                }
                if (result.isDurableInPrefs) {
                    dao.deleteAppStateEntry(entry.key)
                    totalCredited += result.creditedSeconds
                }
            }
            totalCredited
        }
    }

    suspend fun recordPomodoroSession(
        taskId: Long?,
        sessionTitle: String,
        targetSeconds: Long,
        actualFocusedSeconds: Long,
        completeTask: Boolean,
        completionToken: String? = null
    ): Long = withContext(Dispatchers.IO) {
        val allowance = allowanceStoreOverride ?: ScreenAllowanceStore.getInstance(context)
        reconcilePendingBankRewardsInternal(allowance)

        val snap = allowance.readSnapshot()
        val computedGranted = ScreenAllowanceMath.computeGrantedUnlockSeconds(
            actualFocusedSeconds = actualFocusedSeconds,
            focusUnits = snap.ratioFocusUnits,
            appUnits = snap.ratioAppUnits
        )
        val rewardId = completionToken?.takeIf { it.isNotBlank() }?.let { "POMO:$it" }
            ?: "POMO_AUTO:${UUID.randomUUID()}"

        val recordedNew = runInTransaction {
            val now = clock.nowMillis()
            if (!completionToken.isNullOrBlank()) {
                val ledgerKey = "POMO:$completionToken"
                val inserted = dao.insertCompletedActionIgnore(
                    CompletedActionLedgerEntity(
                        actionKey = ledgerKey,
                        actionType = "POMODORO",
                        createdAt = now
                    )
                )
                if (inserted == -1L) {
                    return@runInTransaction false
                }
            }

            if (taskId != null) {
                val existingTask = dao.getTaskById(taskId)
                if (existingTask != null) {
                    val updatedFocus = existingTask.recordedFocusSeconds + actualFocusedSeconds
                    val nowCompleted = existingTask.isCompleted || completeTask
                    dao.updateTask(
                        existingTask.copy(
                            recordedFocusSeconds = updatedFocus,
                            isCompleted = nowCompleted,
                            completedAt = if (nowCompleted) (existingTask.completedAt ?: now) else null
                        )
                    )
                }
            }

            dao.insertPomodoroSession(
                PomodoroSessionEntity(
                    taskId = taskId,
                    taskTitle = sessionTitle,
                    targetSeconds = targetSeconds,
                    actualFocusedSeconds = actualFocusedSeconds,
                    unlockSecondsEarned = computedGranted,
                    completedTask = completeTask && taskId != null,
                    completedAt = now
                )
            )

            val today = CycleResetHelper.currentDayKey(now)
            val week = CycleResetHelper.currentWeekKey(now)
            val existing = dao.getWeeklyRecordByDate(today)
            val tasks = dao.getAllTasksOnce()
            val completed = tasks.filter { it.isCompleted }
            val floorXp = manualFloorXpForDate(today, now)
            val floorTasks = manualFloorTasksForDate(today, now)
            dao.upsertWeeklyDayRecord(
                WeeklyDayRecordEntity(
                    id = existing?.id ?: 0L,
                    dateKey = today,
                    weekKey = week,
                    dayOfWeekIndex = CycleResetHelper.dayOfWeekIndex(now),
                    xpGained = maxOf(safeAddNonNegativeInt(floorXp, completed.safeXpSum()), existing?.xpGained ?: 0),
                    tasksCompleted = maxOf(safeAddNonNegativeInt(floorTasks, completed.size), existing?.tasksCompleted ?: 0),
                    focusSeconds = (existing?.focusSeconds ?: 0L) + actualFocusedSeconds
                )
            )

            // Persist pending bank reward atomically in the same Room transaction so crashes
            // before SharedPreferences flush can always recover the earned Screentime Bank credit.
            dao.upsertAppStateEntry(
                AppStateEntryEntity(
                    key = "$PENDING_BANK_REWARD_PREFIX$rewardId",
                    value = "FOCUS|$computedGranted|$actualFocusedSeconds",
                    updatedAt = now
                )
            )
            true
        }

        reconcilePendingBankRewardsInternal(allowance)
        if (recordedNew) computedGranted else 0L
    }

    suspend fun recordRestDisciplineBonus(
        restSeconds: Long,
        completionToken: String? = null
    ): Long = withContext(Dispatchers.IO) {
        if (restSeconds <= 0L) return@withContext 0L
        val allowance = allowanceStoreOverride ?: ScreenAllowanceStore.getInstance(context)
        reconcilePendingBankRewardsInternal(allowance)

        val rewardId = completionToken?.takeIf { it.isNotBlank() }?.let { "REST:$it" }
            ?: "REST_AUTO:${UUID.randomUUID()}"

        val recordedNew = runInTransaction {
            val now = clock.nowMillis()
            if (!completionToken.isNullOrBlank()) {
                val ledgerKey = "REST:$completionToken"
                val inserted = dao.insertCompletedActionIgnore(
                    CompletedActionLedgerEntity(
                        actionKey = ledgerKey,
                        actionType = "REST_BONUS",
                        createdAt = now
                    )
                )
                if (inserted == -1L) {
                    return@runInTransaction false
                }
            }
            dao.insertPomodoroSession(
                PomodoroSessionEntity(
                    taskId = null,
                    taskTitle = "Rest Bonus • Skipped Distractions",
                    targetSeconds = restSeconds,
                    actualFocusedSeconds = 0L,
                    unlockSecondsEarned = restSeconds,
                    completedTask = false,
                    completedAt = now
                )
            )
            dao.upsertAppStateEntry(
                AppStateEntryEntity(
                    key = "$PENDING_BANK_REWARD_PREFIX$rewardId",
                    value = "REST|$restSeconds|0",
                    updatedAt = now
                )
            )
            true
        }
        reconcilePendingBankRewardsInternal(allowance)
        if (recordedNew) restSeconds else 0L
    }

    // --- Money Management CRUD ---

    suspend fun saveMoneyBudget(totalAmount: Double, currencySymbol: String) {
        if (!totalAmount.isFinite() || totalAmount < 0.0) return
        val safeAmount = MoneyMath.sanitizeAmount(totalAmount)
        dao.upsertMoneyBudget(
            MoneyBudgetEntity(
                id = 1,
                totalAmount = safeAmount,
                currencySymbol = currencySymbol.ifBlank { "$" }
            )
        )
    }

    suspend fun addMoneyAllocation(category: String, amount: Double, note: String) {
        if (category.isBlank() || !amount.isFinite() || amount <= 0.0) return
        val safeAmount = MoneyMath.sanitizeAmount(amount)
        if (safeAmount <= 0.0) return
        dao.upsertMoneyAllocation(
            MoneyAllocationEntity(
                category = category.trim(),
                amount = safeAmount,
                note = note.trim()
            )
        )
    }

    suspend fun updateMoneyAllocation(allocation: MoneyAllocationEntity, category: String, amount: Double, note: String) {
        if (category.isBlank() || !amount.isFinite() || amount <= 0.0) return
        val safeAmount = MoneyMath.sanitizeAmount(amount)
        if (safeAmount <= 0.0) return
        dao.upsertMoneyAllocation(
            allocation.copy(
                category = category.trim(),
                amount = safeAmount,
                note = note.trim()
            )
        )
    }

    suspend fun deleteMoneyAllocation(id: Long) {
        dao.deleteMoneyAllocation(id)
    }

    // --- Weekly & Monthly Goals + Milestones ---

    suspend fun addGoal(title: String, periodType: String, targetNote: String) {
        if (title.isBlank()) return
        val now = clock.nowMillis()
        val key = if (periodType == "MONTHLY") {
            CycleResetHelper.currentMonthKey(now)
        } else {
            CycleResetHelper.currentWeekKey(now)
        }
        dao.insertGoal(
            GoalEntity(
                title = title.trim(),
                periodType = periodType,
                periodKey = key,
                targetNote = targetNote.trim(),
                createdAt = now
            )
        )
    }

    suspend fun updateGoal(goal: GoalEntity, title: String, targetNote: String) {
        if (title.isBlank()) return
        dao.updateGoal(
            goal.copy(
                title = title.trim(),
                targetNote = targetNote.trim()
            )
        )
    }

    suspend fun toggleGoalCompleted(goal: GoalEntity): MilestoneRecordEntity? = withContext(Dispatchers.IO) {
        runInTransaction {
            val current = dao.getGoalById(goal.id) ?: return@runInTransaction null
            val nextCompleted = !current.isCompleted
            val now = clock.nowMillis()
            dao.updateGoal(
                current.copy(
                    isCompleted = nextCompleted,
                    completedAt = if (nextCompleted) now else null
                )
            )
            if (nextCompleted) {
                val existing = dao.getMilestoneForGoalAndPeriod(current.id, current.periodKey)
                if (existing != null) {
                    val updated = existing.copy(goalTitle = current.title)
                    if (updated != existing) {
                        dao.insertMilestoneRecord(updated)
                    }
                    updated
                } else {
                    val record = MilestoneRecordEntity(
                        goalId = current.id,
                        goalTitle = current.title,
                        periodType = current.periodType,
                        periodKey = current.periodKey,
                        achievedAt = now
                    )
                    val insertedId = dao.insertMilestoneRecord(record)
                    record.copy(id = insertedId)
                }
            } else {
                null
            }
        }
    }

    suspend fun deleteGoal(goalId: Long) {
        dao.deleteGoal(goalId)
    }

    suspend fun deleteMilestoneRecord(id: Long) {
        dao.deleteMilestoneRecord(id)
    }

    suspend fun recordManualMonthEndReview(
        monthKey: String,
        completedCount: Int,
        totalCount: Int,
        failedTitlesSummary: String
    ): MonthEndReviewEntity {
        val existing = dao.getMonthEndReviewByMonth(monthKey)
        val review = MonthEndReviewEntity(
            id = existing?.id ?: 0L,
            monthKey = monthKey,
            completedCount = completedCount,
            totalCount = totalCount,
            failedTitlesSummary = failedTitlesSummary,
            createdAt = clock.nowMillis()
        )
        dao.insertMonthEndReview(review)
        return review
    }

    suspend fun saveCustomPomodoroPreset(name: String, focusMinutes: Int, restMinutes: Int): PomodoroPresetEntity {
        val safeFocus = focusMinutes.coerceIn(1, 180)
        val safeRest = restMinutes.coerceIn(1, 60)
        val safeName = name.trim().ifBlank { "$safeFocus/$safeRest" }
        val entity = PomodoroPresetEntity(
            name = safeName,
            focusMinutes = safeFocus,
            restMinutes = safeRest,
            isDefault = false,
            createdAt = clock.nowMillis()
        )
        val id = dao.upsertPomodoroPreset(entity)
        return entity.copy(id = id)
    }

    suspend fun deleteCustomPomodoroPreset(id: Long) {
        dao.deleteCustomPomodoroPreset(id)
    }

    // --- Dedicated Habits System ---

    suspend fun createHabit(
        title: String,
        description: String,
        habitType: HabitType,
        expectedValue: Double,
        unitLabel: String,
        maxXp: Int,
        scheduleType: HabitScheduleType,
        weekdaysMask: Int,
        intervalDays: Int,
        startDateKey: String,
        endDateKey: String?
    ): Long = withContext(Dispatchers.IO) {
        val now = clock.nowMillis()
        val cleanStart = startDateKey.takeIf { HabitScheduleEngine.toDayNumber(it) != null }
            ?: CycleResetHelper.currentDayKey(now)
        val cleanEnd = endDateKey?.takeIf { end ->
            val eDay = HabitScheduleEngine.toDayNumber(end)
            val sDay = HabitScheduleEngine.toDayNumber(cleanStart)
            eDay != null && sDay != null && eDay >= sDay
        }
        val safeExpected = if (expectedValue.isFinite()) expectedValue.coerceAtLeast(1.0) else 1.0
        val safeMaxXp = maxXp.coerceIn(1, 10_000)
        val safeUnit = if (habitType == HabitType.TIME) "sec" else unitLabel.trim().ifBlank { "units" }
        val safeMask = if (scheduleType == HabitScheduleType.WEEKDAYS && (weekdaysMask and 127) != 0) {
            weekdaysMask and 127
        } else {
            127
        }
        dao.insertHabit(
            HabitEntity(
                title = title.trim(),
                description = description.trim(),
                habitType = habitType.storageValue,
                expectedValue = safeExpected,
                unitLabel = safeUnit,
                maxXp = safeMaxXp,
                scheduleType = scheduleType.storageValue,
                weekdaysMask = safeMask,
                intervalDays = intervalDays.coerceIn(1, 365),
                startDateKey = cleanStart,
                endDateKey = cleanEnd,
                createdAt = now,
                updatedAt = now
            )
        )
    }

    /**
     * Forward-only edit: updates the habit definition without altering historical occurrences
     * from past dates. If today already has an occurrence, updates today's target/XP snapshot
     * and recalculates today's earned XP deterministically without disturbing prior days.
     */
    suspend fun updateHabitForwardOnly(
        existing: HabitEntity,
        title: String,
        description: String,
        expectedValue: Double,
        unitLabel: String,
        maxXp: Int,
        scheduleType: HabitScheduleType,
        weekdaysMask: Int,
        intervalDays: Int,
        startDateKey: String,
        endDateKey: String?
    ) = withContext(Dispatchers.IO) {
        runInTransaction {
            val now = clock.nowMillis()
            val today = CycleResetHelper.currentDayKey(now)
            val safeExpected = if (expectedValue.isFinite()) expectedValue.coerceAtLeast(1.0) else existing.expectedValue
            val safeMaxXp = maxXp.coerceIn(1, 10_000)
            val safeUnit = if (existing.habitType == HabitType.TIME.storageValue) {
                "sec"
            } else {
                unitLabel.trim().ifBlank { existing.unitLabel.ifBlank { "units" } }
            }
            val cleanStart = startDateKey.takeIf { HabitScheduleEngine.toDayNumber(it) != null } ?: existing.startDateKey
            val cleanEnd = endDateKey?.takeIf { end ->
                val eDay = HabitScheduleEngine.toDayNumber(end)
                val sDay = HabitScheduleEngine.toDayNumber(cleanStart)
                eDay != null && sDay != null && eDay >= sDay
            }
            val safeMask = if (scheduleType == HabitScheduleType.WEEKDAYS && (weekdaysMask and 127) != 0) {
                weekdaysMask and 127
            } else {
                127
            }

            val updated = existing.copy(
                title = title.trim(),
                description = description.trim(),
                expectedValue = safeExpected,
                unitLabel = safeUnit,
                maxXp = safeMaxXp,
                scheduleType = scheduleType.storageValue,
                weekdaysMask = safeMask,
                intervalDays = intervalDays.coerceIn(1, 365),
                startDateKey = cleanStart,
                endDateKey = cleanEnd,
                updatedAt = now
            )
            dao.updateHabit(updated)

            // Update ONLY today's occurrence if it exists (never rewrite past historical dates!)
            val todayOcc = dao.getHabitOccurrence(existing.id, today)
            if (todayOcc != null) {
                val newXp = HabitXpMath.computeEarnedXp(todayOcc.actualValue, safeExpected, safeMaxXp)
                val newCompleted = HabitXpMath.isTargetCompleted(todayOcc.actualValue, safeExpected)
                dao.upsertHabitOccurrence(
                    todayOcc.copy(
                        habitTitleSnapshot = updated.title,
                        expectedValueSnapshot = safeExpected,
                        unitLabelSnapshot = safeUnit,
                        maxXpSnapshot = safeMaxXp,
                        earnedXp = newXp,
                        isCompleted = newCompleted,
                        updatedAt = now
                    )
                )
            }
        }
    }

    suspend fun setHabitPaused(habit: HabitEntity, paused: Boolean) = withContext(Dispatchers.IO) {
        runInTransaction {
            val current = dao.getHabitById(habit.id) ?: return@runInTransaction
            setHabitPausedInternal(current, paused)
        }
    }

    suspend fun toggleHabitPaused(habitId: Long): HabitEntity? = withContext(Dispatchers.IO) {
        runInTransaction {
            val current = dao.getHabitById(habitId) ?: return@runInTransaction null
            setHabitPausedInternal(current, !current.isPaused)
        }
    }

    private suspend fun setHabitPausedInternal(current: HabitEntity, paused: Boolean): HabitEntity {
        val now = clock.nowMillis()
        val today = CycleResetHelper.currentDayKey(now)
        return if (paused) {
            val open = dao.getOpenPauseIntervalForHabit(current.id)
            if (open == null) {
                dao.upsertHabitPauseInterval(
                    HabitPauseIntervalEntity(
                        habitId = current.id,
                        pausedStartDateKey = today,
                        resumedDateKey = null
                    )
                )
            }
            val updated = current.copy(
                isPaused = true,
                pausedAtDateKey = current.pausedAtDateKey ?: today,
                updatedAt = now
            )
            dao.updateHabit(updated)
            updated
        } else {
            if (!current.isArchived) {
                val open = dao.getOpenPauseIntervalForHabit(current.id)
                if (open != null) {
                    dao.upsertHabitPauseInterval(open.copy(resumedDateKey = today))
                } else if (current.pausedAtDateKey != null) {
                    dao.upsertHabitPauseInterval(
                        HabitPauseIntervalEntity(
                            habitId = current.id,
                            pausedStartDateKey = current.pausedAtDateKey,
                            resumedDateKey = today
                        )
                    )
                }
            }
            val updated = current.copy(
                isPaused = false,
                pausedAtDateKey = null,
                updatedAt = now
            )
            dao.updateHabit(updated)
            updated
        }
    }

    suspend fun setHabitArchived(habit: HabitEntity, archived: Boolean) = withContext(Dispatchers.IO) {
        runInTransaction {
            val current = dao.getHabitById(habit.id) ?: return@runInTransaction
            setHabitArchivedInternal(current, archived)
        }
    }

    suspend fun toggleHabitArchived(habitId: Long): HabitEntity? = withContext(Dispatchers.IO) {
        runInTransaction {
            val current = dao.getHabitById(habitId) ?: return@runInTransaction null
            setHabitArchivedInternal(current, !current.isArchived)
        }
    }

    private suspend fun setHabitArchivedInternal(current: HabitEntity, archived: Boolean): HabitEntity {
        val now = clock.nowMillis()
        val today = CycleResetHelper.currentDayKey(now)
        if (archived) {
            if (dao.getOpenPauseIntervalForHabit(current.id) == null) {
                dao.upsertHabitPauseInterval(
                    HabitPauseIntervalEntity(
                        habitId = current.id,
                        pausedStartDateKey = current.archivedAtDateKey ?: current.pausedAtDateKey ?: today,
                        resumedDateKey = null
                    )
                )
            }
        } else if (!current.isPaused) {
            val open = dao.getOpenPauseIntervalForHabit(current.id)
            if (open != null) {
                dao.upsertHabitPauseInterval(open.copy(resumedDateKey = today))
            } else if (current.archivedAtDateKey != null) {
                dao.upsertHabitPauseInterval(
                    HabitPauseIntervalEntity(
                        habitId = current.id,
                        pausedStartDateKey = current.archivedAtDateKey,
                        resumedDateKey = today
                    )
                )
            }
        }
        val updated = current.copy(
            isArchived = archived,
            archivedAtDateKey = if (archived) (current.archivedAtDateKey ?: today) else null,
            updatedAt = now
        )
        dao.updateHabit(updated)
        return updated
    }

    /**
     * Soft-deletes the habit from active/archived Habit lists while preserving ALL historical
     * habit_occurrences, habit_progress_entries, habit_time_sessions, and pause intervals.
     */
    suspend fun deleteHabitPreserveHistory(habitId: Long) = withContext(Dispatchers.IO) {
        runInTransaction {
            val habit = dao.getHabitById(habitId) ?: return@runInTransaction
            val now = clock.nowMillis()
            val today = CycleResetHelper.currentDayKey(now)
            val pauseStart = habit.pausedAtDateKey ?: today
            if (dao.getOpenPauseIntervalForHabit(habit.id) == null) {
                dao.upsertHabitPauseInterval(
                    HabitPauseIntervalEntity(
                        habitId = habit.id,
                        pausedStartDateKey = pauseStart,
                        resumedDateKey = null
                    )
                )
            }
            dao.updateHabit(
                habit.copy(
                    isDeleted = true,
                    deletedAtDateKey = today,
                    isArchived = true,
                    archivedAtDateKey = habit.archivedAtDateKey ?: today,
                    isPaused = true,
                    pausedAtDateKey = pauseStart,
                    updatedAt = now
                )
            )
        }
    }

    /**
     * Logs a numeric quantity increment (positive or negative adjustment) for `dateKey`
     * and recomputes daily total & proportional earned XP atomically and deterministically.
     */
    suspend fun logHabitQuantityProgress(
        habitId: Long,
        deltaValue: Double,
        dateKey: String = CycleResetHelper.currentDayKey(clock.nowMillis()),
        note: String = ""
    ): HabitProgressUpdateResult? = withContext(Dispatchers.IO) {
        runInTransaction {
            if (!deltaValue.isFinite() || deltaValue == 0.0) return@runInTransaction null
            val habit = dao.getHabitById(habitId) ?: return@runInTransaction null
            if (habit.habitType != HabitType.QUANTITY.storageValue) return@runInTransaction null
            val previousEarnedXp = dao.getHabitOccurrence(habitId, dateKey)?.earnedXp ?: 0
            val now = clock.nowMillis()

            dao.insertHabitProgressEntry(
                HabitProgressEntryEntity(
                    habitId = habitId,
                    dateKey = dateKey,
                    deltaValue = deltaValue,
                    note = note.trim(),
                    loggedAt = now
                )
            )

            val rawSum = dao.sumHabitProgressEntriesForDate(habitId, dateKey)
            val totalActual = if (rawSum.isFinite()) rawSum.coerceAtLeast(0.0) else 0.0
            val newEarnedXp = upsertHabitOccurrenceFromTotal(habit, dateKey, totalActual, now)
            HabitProgressUpdateResult(
                dateKey = dateKey,
                previousEarnedXp = previousEarnedXp,
                newEarnedXp = newEarnedXp,
                actualTotal = totalActual
            )
        }
    }

    /**
     * Sets the exact daily quantity value for `dateKey` atomically by replacing that date's
     * entries cleanly, preserving past dates and recomputing earned XP deterministically.
     */
    suspend fun setHabitDailyQuantityExact(
        habitId: Long,
        exactValue: Double,
        dateKey: String = CycleResetHelper.currentDayKey(clock.nowMillis())
    ) = withContext(Dispatchers.IO) {
        runInTransaction {
            if (!exactValue.isFinite()) return@runInTransaction
            val habit = dao.getHabitById(habitId) ?: return@runInTransaction
            if (habit.habitType != HabitType.QUANTITY.storageValue) return@runInTransaction
            val safeValue = exactValue.coerceAtLeast(0.0)
            val now = clock.nowMillis()

            dao.deleteHabitProgressEntriesForDate(habitId, dateKey)
            if (safeValue > 0.0) {
                dao.insertHabitProgressEntry(
                    HabitProgressEntryEntity(
                        habitId = habitId,
                        dateKey = dateKey,
                        deltaValue = safeValue,
                        note = "Adjusted total",
                        loggedAt = now
                    )
                )
            }
            upsertHabitOccurrenceFromTotal(habit, dateKey, safeValue, now)
        }
    }

    suspend fun recordHabitTimeSession(
        habitId: Long,
        durationSeconds: Long,
        source: String = "TIMER",
        dateKey: String = CycleResetHelper.currentDayKey(clock.nowMillis()),
        startedAt: Long = clock.nowMillis() - durationSeconds.coerceAtLeast(0L) * 1000L,
        endedAt: Long = clock.nowMillis(),
        sessionId: String? = null
    ): Boolean = withContext(Dispatchers.IO) {
        runInTransaction {
            val safeDuration = durationSeconds.coerceAtLeast(0L)
            if (safeDuration <= 0L) return@runInTransaction false
            val habit = dao.getHabitById(habitId) ?: return@runInTransaction false
            if (habit.habitType != HabitType.TIME.storageValue) return@runInTransaction false

            if (!sessionId.isNullOrBlank()) {
                val inserted = dao.insertCompletedActionIgnore(
                    CompletedActionLedgerEntity(
                        actionKey = "HABIT_SESSION:$sessionId",
                        actionType = "HABIT_SESSION",
                        createdAt = endedAt
                    )
                )
                if (inserted == -1L) {
                    return@runInTransaction true // Already persisted idempotently
                }
            }

            dao.insertHabitTimeSession(
                HabitTimeSessionEntity(
                    habitId = habitId,
                    dateKey = dateKey,
                    durationSeconds = safeDuration,
                    source = source,
                    startedAt = startedAt,
                    endedAt = endedAt
                )
            )

            val totalSeconds = dao.sumHabitTimeSessionsForDate(habitId, dateKey).coerceAtLeast(0L)
            upsertHabitOccurrenceFromTotal(habit, dateKey, totalSeconds.toDouble(), endedAt)
            true
        }
    }

    private suspend fun upsertHabitOccurrenceFromTotal(
        habit: HabitEntity,
        dateKey: String,
        actualTotal: Double,
        nowMillis: Long
    ): Int {
        val existing = dao.getHabitOccurrence(habit.id, dateKey)
        val expected = existing?.expectedValueSnapshot ?: habit.expectedValue
        val maxXp = existing?.maxXpSnapshot ?: habit.maxXp
        val unitLabel = existing?.unitLabelSnapshot ?: habit.unitLabel
        val titleSnap = existing?.habitTitleSnapshot ?: habit.title
        val typeSnap = existing?.habitTypeSnapshot ?: habit.habitType

        val earnedXp = HabitXpMath.computeEarnedXp(actualTotal, expected, maxXp)
        val completed = HabitXpMath.isTargetCompleted(actualTotal, expected)

        dao.upsertHabitOccurrence(
            HabitOccurrenceEntity(
                id = existing?.id ?: 0L,
                habitId = habit.id,
                dateKey = dateKey,
                habitTitleSnapshot = titleSnap,
                habitTypeSnapshot = typeSnap,
                expectedValueSnapshot = expected,
                unitLabelSnapshot = unitLabel,
                maxXpSnapshot = maxXp,
                actualValue = actualTotal,
                earnedXp = earnedXp,
                isCompleted = completed,
                updatedAt = nowMillis
            )
        )
        return earnedXp
    }

    // --- Website Blocker Domain Rules ---

    suspend fun togglePredefinedBlockedDomain(
        domain: String,
        displayName: String,
        enabled: Boolean
    ) = withContext(Dispatchers.IO) {
        val normalized = DomainMatcher.normalizeDomainInput(domain) ?: return@withContext
        val existing = dao.getBlockedDomainByName(normalized)
        dao.upsertBlockedDomain(
            BlockedDomainEntity(
                domain = normalized,
                displayName = displayName.trim().ifBlank { normalized },
                isEnabled = enabled,
                includeSubdomains = existing?.includeSubdomains ?: true,
                isPredefined = true,
                addedAt = existing?.addedAt ?: clock.nowMillis()
            )
        )
    }

    suspend fun addCustomBlockedDomain(
        rawInput: String,
        includeSubdomains: Boolean = true
    ): BlockedDomainEntity? = withContext(Dispatchers.IO) {
        val normalized = DomainMatcher.normalizeDomainInput(rawInput) ?: return@withContext null
        val entity = BlockedDomainEntity(
            domain = normalized,
            displayName = normalized,
            isEnabled = true,
            includeSubdomains = includeSubdomains,
            isPredefined = DomainMatcher.PREDEFINED_WEBSITES.any { it.domain == normalized },
            addedAt = clock.nowMillis()
        )
        dao.upsertBlockedDomain(entity)
        entity
    }

    suspend fun setBlockedDomainEnabled(rule: BlockedDomainEntity, enabled: Boolean) = withContext(Dispatchers.IO) {
        dao.upsertBlockedDomain(rule.copy(isEnabled = enabled))
    }

    suspend fun setBlockedDomainIncludeSubdomains(rule: BlockedDomainEntity, includeSubdomains: Boolean) =
        withContext(Dispatchers.IO) {
            dao.upsertBlockedDomain(rule.copy(includeSubdomains = includeSubdomains))
        }

    suspend fun removeBlockedDomain(domain: String) = withContext(Dispatchers.IO) {
        dao.deleteBlockedDomain(domain)
    }
}

data class ResetOutcome(
    val didDailyReset: Boolean,
    val didWeeklyReset: Boolean,
    val monthEndFailureReview: MonthEndReviewEntity? = null
)

data class HabitProgressUpdateResult(
    val dateKey: String,
    val previousEarnedXp: Int,
    val newEarnedXp: Int,
    val actualTotal: Double
) {
    val earnedXpDelta: Int get() = (newEarnedXp - previousEarnedXp).coerceAtLeast(0)
}
