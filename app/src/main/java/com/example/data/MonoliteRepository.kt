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
        private const val KEY_LAST_DAY = "last_day_key"
        private const val KEY_LAST_WEEK = "last_week_key"
        private const val KEY_LAST_MONTH = "last_month_key"
        private const val KEY_MANUAL_RESET_FLOOR_DATE = "manual_reset_floor_date"
        private const val KEY_MANUAL_RESET_FLOOR_XP = "manual_reset_floor_xp"
        private const val KEY_MANUAL_RESET_FLOOR_TASKS = "manual_reset_floor_tasks"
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
        if (prefs.getBoolean("seeded_v2", false)) return@withContext
        val now = clock.nowMillis()
        if (dao.countRoutines() == 0) {
            val morningId = dao.insertRoutine(
                RoutineEntity(
                    title = "Morning Ascent",
                    subtitle = "06:00 • Clarity & Momentum",
                    defaultArtKey = "mountain",
                    createdAt = now
                )
            )
            val deepWorkId = dao.insertRoutine(
                RoutineEntity(
                    title = "Monolith Sprint",
                    subtitle = "09:00 • Deep Execution",
                    defaultArtKey = "monolith",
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
        runInTransaction {
            dao.upsertAppStateEntry(AppStateEntryEntity(KEY_LAST_DAY, todayKey, now))
            dao.upsertAppStateEntry(AppStateEntryEntity(KEY_LAST_WEEK, weekKey, now))
            dao.upsertAppStateEntry(AppStateEntryEntity(KEY_LAST_MONTH, monthKey, now))
            syncTodayWeeklyRecordInternal(now)
        }
        prefs.edit()
            .putBoolean("seeded_v2", true)
            .putString(KEY_LAST_DAY, todayKey)
            .putString(KEY_LAST_WEEK, weekKey)
            .putString(KEY_LAST_MONTH, monthKey)
            .apply()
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
                    val earned = maxOf(prevFloorXp + completedTasks.sumOf { it.xp }, existingPrevRecord?.xpGained ?: 0)
                    val completedCount = maxOf(prevFloorTasks + completedTasks.size, existingPrevRecord?.tasksCompleted ?: 0)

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
                        val totalPlanned = tasks.sumOf { it.xp }.coerceAtLeast(earned)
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

                // 3. Check end-of-month rollover for Monthly Goals
                if (lastMonth == null) {
                    writeResetState(KEY_LAST_MONTH, currentMonth, now, prefsMirror)
                } else if (currentMonth > lastMonth) {
                    val allGoals = dao.getAllGoalsOnce()
                    val prevMonthlyGoals = allGoals.filter {
                        it.periodType == "MONTHLY" && it.periodKey == lastMonth
                    }
                    if (prevMonthlyGoals.isNotEmpty()) {
                        val failed = prevMonthlyGoals.filter { !it.isCompleted }
                        if (failed.isNotEmpty()) {
                            val existingReview = dao.getMonthEndReviewByMonth(lastMonth)
                            val review = MonthEndReviewEntity(
                                id = existingReview?.id ?: 0L,
                                monthKey = lastMonth,
                                completedCount = prevMonthlyGoals.size - failed.size,
                                totalCount = prevMonthlyGoals.size,
                                failedTitlesSummary = failed.joinToString(", ") { it.title },
                                createdAt = now
                            )
                            dao.insertMonthEndReview(review)
                            monthEndFailureReview = review
                        }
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
        val liveXp = floorXp + completed.sumOf { it.xp }
        val liveTasks = floorTasks + completed.size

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

    suspend fun createRoutine(title: String, subtitle: String, artKey: String): Long {
        return dao.insertRoutine(
            RoutineEntity(
                title = title.trim(),
                subtitle = subtitle.trim(),
                defaultArtKey = artKey,
                createdAt = clock.nowMillis()
            )
        )
    }

    suspend fun updateRoutine(routine: RoutineEntity) {
        dao.updateRoutine(routine)
    }

    suspend fun setRoutinePhoto(routineId: Long, uri: Uri): String? {
        val savedPath = PhotoStorage.saveRoutinePhoto(context, routineId, uri)
        if (savedPath != null) {
            dao.updateRoutinePhoto(routineId, savedPath)
        }
        return savedPath
    }

    suspend fun removeRoutinePhoto(routine: RoutineEntity) {
        PhotoStorage.deleteRoutinePhoto(routine.photoPath)
        dao.updateRoutinePhoto(routine.id, null)
    }

    suspend fun deleteRoutine(routine: RoutineEntity) = withContext(Dispatchers.IO) {
        runInTransaction {
            PhotoStorage.deleteRoutinePhoto(routine.photoPath)
            dao.deleteRoutine(routine.id)
            syncTodayWeeklyRecordInternal(clock.nowMillis())
        }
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

    suspend fun toggleTask(task: TaskEntity) = withContext(Dispatchers.IO) {
        runInTransaction {
            val now = clock.nowMillis()
            val nextCompleted = !task.isCompleted
            dao.updateTask(
                task.copy(
                    isCompleted = nextCompleted,
                    completedAt = if (nextCompleted) now else null
                )
            )
            syncTodayWeeklyRecordInternal(now)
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
        val newFloorXp = maxOf(prevFloorXp + completed.sumOf { it.xp }, existing?.xpGained ?: 0)
        val newFloorTasks = maxOf(prevFloorTasks + completed.size, existing?.tasksCompleted ?: 0)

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

    suspend fun recordPomodoroSession(
        taskId: Long?,
        sessionTitle: String,
        targetSeconds: Long,
        actualFocusedSeconds: Long,
        completeTask: Boolean,
        completionToken: String? = null
    ): Long = withContext(Dispatchers.IO) {
        val allowance = allowanceStoreOverride ?: ScreenAllowanceStore.getInstance(context)
        val snap = allowance.readSnapshot()
        val computedGranted = ScreenAllowanceMath.computeGrantedUnlockSeconds(
            actualFocusedSeconds = actualFocusedSeconds,
            focusUnits = snap.ratioFocusUnits,
            appUnits = snap.ratioAppUnits
        )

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
                    xpGained = maxOf(floorXp + completed.sumOf { it.xp }, existing?.xpGained ?: 0),
                    tasksCompleted = maxOf(floorTasks + completed.size, existing?.tasksCompleted ?: 0),
                    focusSeconds = (existing?.focusSeconds ?: 0L) + actualFocusedSeconds
                )
            )
            true
        }

        if (recordedNew) {
            allowance.grantFocusReward(actualFocusedSeconds)
        } else {
            0L
        }
    }

    suspend fun recordRestDisciplineBonus(
        restSeconds: Long,
        completionToken: String? = null
    ): Long = withContext(Dispatchers.IO) {
        if (restSeconds <= 0L) return@withContext 0L
        val allowance = allowanceStoreOverride ?: ScreenAllowanceStore.getInstance(context)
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
                    actualFocusedSeconds = restSeconds,
                    unlockSecondsEarned = restSeconds,
                    completedTask = false,
                    completedAt = now
                )
            )
            true
        }
        if (recordedNew) {
            allowance.grantRestDisciplineBonus(restSeconds)
        } else {
            0L
        }
    }

    // --- Money Management CRUD ---

    suspend fun saveMoneyBudget(totalAmount: Double, currencySymbol: String) {
        dao.upsertMoneyBudget(
            MoneyBudgetEntity(
                id = 1,
                totalAmount = totalAmount.coerceAtLeast(0.0),
                currencySymbol = currencySymbol.ifBlank { "$" }
            )
        )
    }

    suspend fun addMoneyAllocation(category: String, amount: Double, note: String) {
        if (category.isBlank() || amount <= 0.0) return
        dao.upsertMoneyAllocation(
            MoneyAllocationEntity(
                category = category.trim(),
                amount = amount,
                note = note.trim()
            )
        )
    }

    suspend fun updateMoneyAllocation(allocation: MoneyAllocationEntity, category: String, amount: Double, note: String) {
        if (category.isBlank() || amount <= 0.0) return
        dao.upsertMoneyAllocation(
            allocation.copy(
                category = category.trim(),
                amount = amount,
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

    suspend fun toggleGoalCompleted(goal: GoalEntity): MilestoneRecordEntity? {
        val nextCompleted = !goal.isCompleted
        val now = clock.nowMillis()
        dao.updateGoal(
            goal.copy(
                isCompleted = nextCompleted,
                completedAt = if (nextCompleted) now else null
            )
        )
        return if (nextCompleted) {
            val existing = dao.getMilestoneForGoalAndPeriod(goal.id, goal.periodKey)
            if (existing != null) {
                val updated = existing.copy(goalTitle = goal.title)
                if (updated != existing) {
                    dao.insertMilestoneRecord(updated)
                }
                updated
            } else {
                val record = MilestoneRecordEntity(
                    goalId = goal.id,
                    goalTitle = goal.title,
                    periodType = goal.periodType,
                    periodKey = goal.periodKey,
                    achievedAt = now
                )
                val insertedId = dao.insertMilestoneRecord(record)
                record.copy(id = insertedId)
            }
        } else {
            null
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
        val safeExpected = expectedValue.coerceAtLeast(1.0)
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
            val safeExpected = expectedValue.coerceAtLeast(1.0)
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
            val now = clock.nowMillis()
            val today = CycleResetHelper.currentDayKey(now)
            val current = dao.getHabitById(habit.id) ?: habit
            if (paused) {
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
                dao.updateHabit(
                    current.copy(
                        isPaused = true,
                        pausedAtDateKey = current.pausedAtDateKey ?: today,
                        updatedAt = now
                    )
                )
            } else {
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
                dao.updateHabit(
                    current.copy(
                        isPaused = false,
                        pausedAtDateKey = null,
                        updatedAt = now
                    )
                )
            }
        }
    }

    suspend fun setHabitArchived(habit: HabitEntity, archived: Boolean) = withContext(Dispatchers.IO) {
        runInTransaction {
            val now = clock.nowMillis()
            val today = CycleResetHelper.currentDayKey(now)
            val current = dao.getHabitById(habit.id) ?: habit
            dao.updateHabit(
                current.copy(
                    isArchived = archived,
                    archivedAtDateKey = if (archived) (current.archivedAtDateKey ?: today) else null,
                    updatedAt = now
                )
            )
        }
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
            dao.updateHabit(
                habit.copy(
                    isDeleted = true,
                    deletedAtDateKey = today,
                    isArchived = true,
                    archivedAtDateKey = habit.archivedAtDateKey ?: today,
                    isPaused = true,
                    pausedAtDateKey = habit.pausedAtDateKey ?: today,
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

            val totalActual = dao.sumHabitProgressEntriesForDate(habitId, dateKey).coerceAtLeast(0.0)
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
