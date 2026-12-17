package com.example.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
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
     * Weekly cycle resets every Sunday at 12:00 AM (00:00).
     * Returns the Sunday date string (yyyy-MM-dd) starting the current week.
     */
    fun currentWeekKey(nowMillis: Long = System.currentTimeMillis()): String {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val daysSinceSunday = cal.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY
        if (daysSinceSunday > 0) {
            cal.add(Calendar.DAY_OF_YEAR, -daysSinceSunday)
        }
        return dateFormatter.format(cal.time)
    }

    /**
     * Returns 0 for Sunday through 6 for Saturday.
     */
    fun dayOfWeekIndex(nowMillis: Long = System.currentTimeMillis()): Int {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        return (cal.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY).coerceIn(0, 6)
    }

    fun dayOfWeekIndexForDateKey(dateKey: String): Int {
        val parsed = runCatching { dateFormatter.parse(dateKey) }.getOrNull() ?: return dayOfWeekIndex()
        return dayOfWeekIndex(parsed.time)
    }

    fun weekKeyForDateKey(dateKey: String): String {
        val parsed = runCatching { dateFormatter.parse(dateKey) }.getOrNull() ?: return currentWeekKey()
        return currentWeekKey(parsed.time)
    }
}

class MonoliteRepository(
    private val context: Context,
    private val dao: MonoliteDao
) {
    private val prefs by lazy {
        context.getSharedPreferences("monolite_prefs", Context.MODE_PRIVATE)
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

    fun observeWeeklyRecords(weekKey: String): Flow<List<WeeklyDayRecordEntity>> =
        dao.observeWeeklyRecords(weekKey)

    fun observeMissedTasks(weekKey: String): Flow<List<MissedTaskEntity>> =
        dao.observeMissedTasks(weekKey)

    suspend fun seedStarterDataIfNeeded() = withContext(Dispatchers.IO) {
        if (prefs.getBoolean("seeded_v2", false)) return@withContext
        if (dao.countRoutines() == 0) {
            val morningId = dao.insertRoutine(
                RoutineEntity(
                    title = "Morning Ascent",
                    subtitle = "06:00 • Clarity & Momentum",
                    defaultArtKey = "mountain"
                )
            )
            val deepWorkId = dao.insertRoutine(
                RoutineEntity(
                    title = "Monolith Sprint",
                    subtitle = "09:00 • Deep Execution",
                    defaultArtKey = "monolith"
                )
            )
            dao.insertTasks(
                listOf(
                    TaskEntity(routineId = morningId, title = "Hydrate & Sunlight", xp = 100, scheduledTime = "06:00 AM", isCompleted = true, completedAt = System.currentTimeMillis()),
                    TaskEntity(routineId = morningId, title = "Breathwork & Mobility", xp = 150, scheduledTime = "06:20 AM"),
                    TaskEntity(routineId = morningId, title = "Zero-Distraction Plan", xp = 250, scheduledTime = "06:45 AM"),
                    TaskEntity(routineId = deepWorkId, title = "90-Min Architecture Block", xp = 200, scheduledTime = "09:00 AM", isCompleted = true, completedAt = System.currentTimeMillis()),
                    TaskEntity(routineId = deepWorkId, title = "Ship Core Deliverable", xp = 200, scheduledTime = "10:45 AM"),
                    TaskEntity(routineId = deepWorkId, title = "Inbox & Review Sweep", xp = 100, scheduledTime = "04:30 PM"),
                    TaskEntity(routineId = null, title = "Read 20 Pages", xp = 50, isCompleted = true, completedAt = System.currentTimeMillis()),
                    TaskEntity(routineId = null, title = "Evening Walk", xp = 150),
                    TaskEntity(routineId = null, title = "Digital Sunset at 10 PM", xp = 300)
                )
            )
        }

        val todayKey = CycleResetHelper.currentDayKey()
        val weekKey = CycleResetHelper.currentWeekKey()
        val monthKey = CycleResetHelper.currentMonthKey()
        prefs.edit()
            .putBoolean("seeded_v2", true)
            .putString("last_day_key", todayKey)
            .putString("last_week_key", weekKey)
            .putString("last_month_key", monthKey)
            .apply()

        syncTodayWeeklyRecordInternal()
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
     * Checks both daily (12:00 AM) and weekly (Sunday 12:00 AM) resets.
     * On daily 12:00 AM reset:
     * - Archives previous day's XP evaluation & weekly day record if needed
     * - Logs uncompleted tasks from the previous day as missed tasks
     * - DELETES all Normal Tasks (routineId == null)
     * - RESETS completion checkboxes ONLY for Routine Tasks (routineId != null)
     * On Sunday 12:00 AM weekly reset:
     * - Clears previous week's XP curve records and missed tasks
     */
    suspend fun checkAndPerformCycleResets(): ResetOutcome = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val currentDay = CycleResetHelper.currentDayKey(now)
        val currentWeek = CycleResetHelper.currentWeekKey(now)
        val currentMonth = CycleResetHelper.currentMonthKey(now)

        val lastDay = prefs.getString("last_day_key", null)
        val lastWeek = prefs.getString("last_week_key", null)
        val lastMonth = prefs.getString("last_month_key", null)

        var didDailyReset = false
        var didWeeklyReset = false
        var monthEndFailureReview: MonthEndReviewEntity? = null

        // 1. Check daily 12:00 AM reset
        if (lastDay == null) {
            prefs.edit().putString("last_day_key", currentDay).apply()
        } else if (lastDay != currentDay) {
            val tasks = dao.getAllTasksOnce()
            val focusTasks = tasks.filter { !it.excludeFromFocusCharts }
            val personalTasks = tasks.filter { it.excludeFromFocusCharts }
            val routineTitles = dao.getRoutinesOnce().associate { it.id to it.title }
            val completedFocusTasks = focusTasks.filter { it.isCompleted }
            val completedPersonalTasks = personalTasks.filter { it.isCompleted }
            val missedFocusTasks = focusTasks.filter { !it.isCompleted }

            val prevWeek = CycleResetHelper.weekKeyForDateKey(lastDay)
            val existingPrevRecord = dao.getWeeklyRecordByDate(lastDay)

            // Save weekly day record for the day that just ended
            val earned = completedFocusTasks.sumOf { it.xp }
            dao.upsertWeeklyDayRecord(
                WeeklyDayRecordEntity(
                    id = existingPrevRecord?.id ?: 0L,
                    dateKey = lastDay,
                    weekKey = prevWeek,
                    dayOfWeekIndex = CycleResetHelper.dayOfWeekIndexForDateKey(lastDay),
                    xpGained = earned,
                    tasksCompleted = completedFocusTasks.size,
                    focusSeconds = existingPrevRecord?.focusSeconds ?: 0L,
                    personalTasksCompleted = completedPersonalTasks.size,
                    personalXpGained = completedPersonalTasks.sumOf { it.xp }
                )
            )

            // Save daily evaluation for Focus & Study tasks if not manually logged and any XP was earned
            if (completedFocusTasks.isNotEmpty() && dao.getEvaluationByDate(lastDay) == null) {
                val totalPlanned = focusTasks.sumOf { it.xp }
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
                        completedTasksCount = completedFocusTasks.size,
                        totalTasksCount = focusTasks.size,
                        rankTitle = rank,
                        note = "Auto-logged at 12:00 AM reset",
                        evaluatedAt = now
                    )
                )
            }

            // Record missed Focus & Study tasks from that day (excluded personal tasks stay out of Focus stats)
            if (missedFocusTasks.isNotEmpty()) {
                dao.insertMissedTasks(
                    missedFocusTasks.map { task ->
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

            // Delete ONLY Normal Tasks (tasks portion), and reset ONLY Routine Tasks checkboxes
            dao.deleteAllNormalTasks()
            dao.resetRoutineTaskCompletions()

            prefs.edit().putString("last_day_key", currentDay).apply()
            didDailyReset = true
        }

        // 2. Check weekly Sunday 12:00 AM reset
        if (lastWeek == null) {
            prefs.edit().putString("last_week_key", currentWeek).apply()
        } else if (lastWeek != currentWeek) {
            dao.clearPreviousWeekRecords(currentWeek)
            dao.clearPreviousWeekMissedTasks(currentWeek)
            prefs.edit().putString("last_week_key", currentWeek).apply()
            didWeeklyReset = true
        }

        // 3. Check end-of-month rollover for Monthly Goals
        if (lastMonth == null) {
            prefs.edit().putString("last_month_key", currentMonth).apply()
        } else if (lastMonth != currentMonth) {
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
            prefs.edit().putString("last_month_key", currentMonth).apply()
        }

        syncTodayWeeklyRecordInternal(now)

        ResetOutcome(
            didDailyReset = didDailyReset,
            didWeeklyReset = didWeeklyReset,
            monthEndFailureReview = monthEndFailureReview
        )
    }

    private suspend fun syncTodayWeeklyRecordInternal(nowMillis: Long = System.currentTimeMillis()) {
        val tasks = dao.getAllTasksOnce()
        val focusCompleted = tasks.filter { !it.excludeFromFocusCharts && it.isCompleted }
        val personalCompleted = tasks.filter { it.excludeFromFocusCharts && it.isCompleted }
        val today = CycleResetHelper.currentDayKey(nowMillis)
        val week = CycleResetHelper.currentWeekKey(nowMillis)
        val existing = dao.getWeeklyRecordByDate(today)
        dao.upsertWeeklyDayRecord(
            WeeklyDayRecordEntity(
                id = existing?.id ?: 0L,
                dateKey = today,
                weekKey = week,
                dayOfWeekIndex = CycleResetHelper.dayOfWeekIndex(nowMillis),
                xpGained = focusCompleted.sumOf { it.xp },
                tasksCompleted = focusCompleted.size,
                focusSeconds = existing?.focusSeconds ?: 0L,
                personalTasksCompleted = personalCompleted.size,
                personalXpGained = personalCompleted.sumOf { it.xp }
            )
        )
    }

    suspend fun createRoutine(title: String, subtitle: String, artKey: String): Long {
        return dao.insertRoutine(
            RoutineEntity(
                title = title.trim(),
                subtitle = subtitle.trim(),
                defaultArtKey = artKey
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

    suspend fun deleteRoutine(routine: RoutineEntity) {
        PhotoStorage.deleteRoutinePhoto(routine.photoPath)
        dao.deleteRoutine(routine.id)
        syncTodayWeeklyRecordInternal()
    }

    suspend fun addTask(
        routineId: Long?,
        title: String,
        xp: Int,
        scheduledTime: String = "",
        excludeFromFocusCharts: Boolean = false
    ) {
        dao.insertTask(
            TaskEntity(
                routineId = routineId,
                title = title.trim(),
                xp = xp.coerceAtLeast(1),
                scheduledTime = scheduledTime.trim(),
                excludeFromFocusCharts = excludeFromFocusCharts
            )
        )
        syncTodayWeeklyRecordInternal()
    }

    suspend fun updateTask(task: TaskEntity) {
        dao.updateTask(task)
        syncTodayWeeklyRecordInternal()
    }

    suspend fun toggleTask(task: TaskEntity) {
        val nextCompleted = !task.isCompleted
        dao.updateTask(
            task.copy(
                isCompleted = nextCompleted,
                completedAt = if (nextCompleted) System.currentTimeMillis() else null
            )
        )
        syncTodayWeeklyRecordInternal()
    }

    suspend fun deleteTask(taskId: Long) {
        dao.deleteTask(taskId)
        syncTodayWeeklyRecordInternal()
    }

    suspend fun saveDailyEvaluation(evaluation: DailyEvaluationEntity) {
        dao.upsertDailyEvaluation(evaluation)
    }

    suspend fun deleteEvaluation(evaluationId: Long) {
        dao.deleteDailyEvaluation(evaluationId)
    }

    suspend fun resetTasksOnManualDayReset() {
        // Manual reset clears Normal Tasks and resets Routine checkboxes, matching daily reset behavior
        dao.deleteAllNormalTasks()
        dao.resetRoutineTaskCompletions()
        syncTodayWeeklyRecordInternal()
    }

    suspend fun setAppBlocked(packageName: String, appName: String, blocked: Boolean) {
        if (blocked) {
            dao.upsertBlockedApp(BlockedAppEntity(packageName = packageName, appName = appName))
        } else {
            dao.deleteBlockedApp(packageName)
        }
    }

    suspend fun recordPomodoroSession(
        taskId: Long?,
        sessionTitle: String,
        targetSeconds: Long,
        actualFocusedSeconds: Long,
        completeTask: Boolean
    ): Long {
        val allowance = ScreenAllowanceStore.getInstance(context)
        val grantedUnlockSeconds = allowance.grantFocusReward(actualFocusedSeconds)

        if (taskId != null) {
            val existing = dao.getTaskById(taskId)
            if (existing != null) {
                val updatedFocus = existing.recordedFocusSeconds + actualFocusedSeconds
                val nowCompleted = existing.isCompleted || completeTask
                dao.updateTask(
                    existing.copy(
                        recordedFocusSeconds = updatedFocus,
                        isCompleted = nowCompleted,
                        completedAt = if (nowCompleted) (existing.completedAt ?: System.currentTimeMillis()) else null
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
                unlockSecondsEarned = grantedUnlockSeconds,
                completedTask = completeTask && taskId != null
            )
        )

        val now = System.currentTimeMillis()
        val today = CycleResetHelper.currentDayKey(now)
        val week = CycleResetHelper.currentWeekKey(now)
        val existing = dao.getWeeklyRecordByDate(today)
        val tasks = dao.getAllTasksOnce()
        val focusCompleted = tasks.filter { !it.excludeFromFocusCharts && it.isCompleted }
        val personalCompleted = tasks.filter { it.excludeFromFocusCharts && it.isCompleted }
        dao.upsertWeeklyDayRecord(
            WeeklyDayRecordEntity(
                id = existing?.id ?: 0L,
                dateKey = today,
                weekKey = week,
                dayOfWeekIndex = CycleResetHelper.dayOfWeekIndex(now),
                xpGained = focusCompleted.sumOf { it.xp },
                tasksCompleted = focusCompleted.size,
                focusSeconds = (existing?.focusSeconds ?: 0L) + actualFocusedSeconds,
                personalTasksCompleted = personalCompleted.size,
                personalXpGained = personalCompleted.sumOf { it.xp }
            )
        )
        return grantedUnlockSeconds
    }

    suspend fun recordRestDisciplineBonus(restSeconds: Long): Long {
        if (restSeconds <= 0L) return 0L
        val allowance = ScreenAllowanceStore.getInstance(context)
        val granted = allowance.grantRestDisciplineBonus(restSeconds)
        if (granted > 0L) {
            dao.insertPomodoroSession(
                PomodoroSessionEntity(
                    taskId = null,
                    taskTitle = "Rest Bonus • Skipped Distractions",
                    targetSeconds = restSeconds,
                    actualFocusedSeconds = restSeconds,
                    unlockSecondsEarned = granted,
                    completedTask = false
                )
            )
        }
        return granted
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
        val now = System.currentTimeMillis()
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
                targetNote = targetNote.trim()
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
        val now = System.currentTimeMillis()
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
            failedTitlesSummary = failedTitlesSummary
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
            isDefault = false
        )
        val id = dao.upsertPomodoroPreset(entity)
        return entity.copy(id = id)
    }

    suspend fun deleteCustomPomodoroPreset(id: Long) {
        dao.deleteCustomPomodoroPreset(id)
    }
}

data class ResetOutcome(
    val didDailyReset: Boolean,
    val didWeeklyReset: Boolean,
    val monthEndFailureReview: MonthEndReviewEntity? = null
)
