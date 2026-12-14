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

    /**
     * Daily cycle resets every night after 12:00 AM (00:00).
     */
    fun currentDayKey(nowMillis: Long = System.currentTimeMillis()): String {
        return dateFormatter.format(Date(nowMillis))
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
        prefs.edit()
            .putBoolean("seeded_v2", true)
            .putString("last_day_key", todayKey)
            .putString("last_week_key", weekKey)
            .apply()

        syncTodayWeeklyRecordInternal()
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

        val lastDay = prefs.getString("last_day_key", null)
        val lastWeek = prefs.getString("last_week_key", null)

        var didDailyReset = false
        var didWeeklyReset = false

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

        syncTodayWeeklyRecordInternal(now)

        ResetOutcome(didDailyReset = didDailyReset, didWeeklyReset = didWeeklyReset)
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
}

data class ResetOutcome(
    val didDailyReset: Boolean,
    val didWeeklyReset: Boolean
)
