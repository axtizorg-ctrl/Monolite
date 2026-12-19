package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface MonoliteDao {
    @Query("SELECT * FROM routine_folders ORDER BY sortOrder ASC, createdAt ASC")
    fun observeRoutineFolders(): Flow<List<RoutineFolderEntity>>

    @Query("SELECT * FROM routine_folders ORDER BY sortOrder ASC, createdAt ASC")
    suspend fun getRoutineFoldersOnce(): List<RoutineFolderEntity>

    @Query("SELECT * FROM routine_folders WHERE id = :folderId LIMIT 1")
    suspend fun getRoutineFolderById(folderId: Long): RoutineFolderEntity?

    @Query("SELECT COUNT(*) FROM routine_folders")
    suspend fun countRoutineFolders(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRoutineFolder(folder: RoutineFolderEntity): Long

    @Update
    suspend fun updateRoutineFolder(folder: RoutineFolderEntity)

    @Query("UPDATE routines SET folderId = NULL WHERE folderId = :folderId")
    suspend fun clearFolderFromRoutines(folderId: Long)

    @Query("UPDATE routines SET folderId = :folderId WHERE id = :routineId")
    suspend fun assignRoutineToFolder(routineId: Long, folderId: Long?)

    @Query("DELETE FROM routine_folders WHERE id = :folderId")
    suspend fun deleteRoutineFolder(folderId: Long)

    @Query("SELECT * FROM routines ORDER BY createdAt ASC")
    fun observeRoutines(): Flow<List<RoutineEntity>>

    @Query("SELECT * FROM routines")
    suspend fun getRoutinesOnce(): List<RoutineEntity>

    @Query("SELECT * FROM tasks ORDER BY isCompleted ASC, createdAt ASC")
    fun observeAllTasks(): Flow<List<TaskEntity>>

    @Query("SELECT * FROM daily_evaluations ORDER BY dateKey DESC")
    fun observeDailyEvaluations(): Flow<List<DailyEvaluationEntity>>

    @Query("SELECT * FROM weekly_day_records WHERE weekKey = :weekKey ORDER BY dayOfWeekIndex ASC")
    fun observeWeeklyRecords(weekKey: String): Flow<List<WeeklyDayRecordEntity>>

    @Query("SELECT * FROM missed_tasks WHERE weekKey = :weekKey ORDER BY missedAt DESC")
    fun observeMissedTasks(weekKey: String): Flow<List<MissedTaskEntity>>

    @Query("SELECT * FROM blocked_apps ORDER BY addedAt DESC")
    fun observeBlockedApps(): Flow<List<BlockedAppEntity>>

    @Query("SELECT packageName FROM blocked_apps")
    suspend fun getBlockedPackageNamesOnce(): List<String>

    @Query("SELECT * FROM pomodoro_sessions ORDER BY completedAt DESC LIMIT 50")
    fun observePomodoroSessions(): Flow<List<PomodoroSessionEntity>>

    @Query("SELECT COUNT(*) FROM routines")
    suspend fun countRoutines(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRoutine(routine: RoutineEntity): Long

    @Update
    suspend fun updateRoutine(routine: RoutineEntity)

    @Query("UPDATE routines SET photoPath = :photoPath WHERE id = :routineId")
    suspend fun updateRoutinePhoto(routineId: Long, photoPath: String?)

    @Query("DELETE FROM routines WHERE id = :routineId")
    suspend fun deleteRoutine(routineId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTask(task: TaskEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTasks(tasks: List<TaskEntity>)

    @Update
    suspend fun updateTask(task: TaskEntity)

    @Query("SELECT * FROM tasks WHERE id = :taskId LIMIT 1")
    suspend fun getTaskById(taskId: Long): TaskEntity?

    @Query("DELETE FROM tasks WHERE id = :taskId")
    suspend fun deleteTask(taskId: Long)

    @Query("DELETE FROM tasks WHERE routineId IS NULL")
    suspend fun deleteAllNormalTasks()

    @Query("UPDATE tasks SET isCompleted = 0, completedAt = NULL WHERE routineId IS NOT NULL")
    suspend fun resetRoutineTaskCompletions()

    @Query("UPDATE tasks SET isCompleted = 0, completedAt = NULL")
    suspend fun resetAllTaskCompletions()

    @Query("SELECT * FROM tasks")
    suspend fun getAllTasksOnce(): List<TaskEntity>

    @Query("SELECT * FROM daily_evaluations WHERE dateKey = :dateKey LIMIT 1")
    suspend fun getEvaluationByDate(dateKey: String): DailyEvaluationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDailyEvaluation(evaluation: DailyEvaluationEntity)

    @Query("DELETE FROM daily_evaluations WHERE id = :evaluationId")
    suspend fun deleteDailyEvaluation(evaluationId: Long)

    @Query("SELECT * FROM weekly_day_records WHERE dateKey = :dateKey LIMIT 1")
    suspend fun getWeeklyRecordByDate(dateKey: String): WeeklyDayRecordEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWeeklyDayRecord(record: WeeklyDayRecordEntity)

    @Query("DELETE FROM weekly_day_records WHERE weekKey != :currentWeekKey")
    suspend fun clearPreviousWeekRecords(currentWeekKey: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMissedTasks(items: List<MissedTaskEntity>)

    @Query("DELETE FROM missed_tasks WHERE weekKey != :currentWeekKey")
    suspend fun clearPreviousWeekMissedTasks(currentWeekKey: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBlockedApp(app: BlockedAppEntity)

    @Query("DELETE FROM blocked_apps WHERE packageName = :packageName")
    suspend fun deleteBlockedApp(packageName: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPomodoroSession(session: PomodoroSessionEntity)

    // --- Money Management ---

    @Query("SELECT * FROM money_budget WHERE id = 1 LIMIT 1")
    fun observeMoneyBudget(): Flow<MoneyBudgetEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMoneyBudget(budget: MoneyBudgetEntity)

    @Query("SELECT * FROM money_allocations ORDER BY amount DESC, createdAt ASC")
    fun observeMoneyAllocations(): Flow<List<MoneyAllocationEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMoneyAllocation(allocation: MoneyAllocationEntity): Long

    @Query("DELETE FROM money_allocations WHERE id = :id")
    suspend fun deleteMoneyAllocation(id: Long)

    // --- Weekly & Monthly Goals + Milestones ---

    @Query("SELECT * FROM goals ORDER BY isCompleted ASC, createdAt DESC")
    fun observeAllGoals(): Flow<List<GoalEntity>>

    @Query("SELECT * FROM goals")
    suspend fun getAllGoalsOnce(): List<GoalEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertGoal(goal: GoalEntity): Long

    @Update
    suspend fun updateGoal(goal: GoalEntity)

    @Query("DELETE FROM goals WHERE id = :goalId")
    suspend fun deleteGoal(goalId: Long)

    @Query("SELECT * FROM milestone_records ORDER BY achievedAt DESC")
    fun observeMilestoneRecords(): Flow<List<MilestoneRecordEntity>>

    @Query("SELECT * FROM milestone_records WHERE goalId = :goalId AND periodKey = :periodKey LIMIT 1")
    suspend fun getMilestoneForGoalAndPeriod(goalId: Long, periodKey: String): MilestoneRecordEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMilestoneRecord(record: MilestoneRecordEntity): Long

    @Query("DELETE FROM milestone_records WHERE id = :id")
    suspend fun deleteMilestoneRecord(id: Long)

    @Query("SELECT * FROM month_end_reviews ORDER BY createdAt DESC LIMIT 24")
    fun observeMonthEndReviews(): Flow<List<MonthEndReviewEntity>>

    @Query("SELECT * FROM month_end_reviews WHERE monthKey = :monthKey LIMIT 1")
    suspend fun getMonthEndReviewByMonth(monthKey: String): MonthEndReviewEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMonthEndReview(review: MonthEndReviewEntity)

    // --- Pomodoro Presets (5 Default + Custom) ---

    @Query("SELECT * FROM pomodoro_presets ORDER BY isDefault DESC, focusMinutes ASC, createdAt ASC")
    fun observePomodoroPresets(): Flow<List<PomodoroPresetEntity>>

    @Query("SELECT COUNT(*) FROM pomodoro_presets")
    suspend fun countPomodoroPresets(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPomodoroPresets(presets: List<PomodoroPresetEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPomodoroPreset(preset: PomodoroPresetEntity): Long

    @Query("DELETE FROM pomodoro_presets WHERE id = :id AND isDefault = 0")
    suspend fun deleteCustomPomodoroPreset(id: Long)

    // --- Task Archives & Full Historical Queries ---

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTaskArchives(items: List<TaskArchiveEntity>)

    @Query("SELECT * FROM task_archives WHERE weekKey = :weekKey ORDER BY archivedAt DESC")
    fun observeTaskArchives(weekKey: String): Flow<List<TaskArchiveEntity>>

    @Query("SELECT * FROM task_archives WHERE dateKey = :dateKey ORDER BY archivedAt DESC")
    suspend fun getTaskArchivesByDate(dateKey: String): List<TaskArchiveEntity>

    @Query("SELECT * FROM weekly_day_records ORDER BY dateKey ASC")
    suspend fun getAllWeeklyRecordsOnce(): List<WeeklyDayRecordEntity>

    @Query("SELECT * FROM weekly_day_records ORDER BY dateKey ASC")
    fun observeAllWeeklyRecords(): Flow<List<WeeklyDayRecordEntity>>

    @Query("SELECT * FROM daily_evaluations ORDER BY dateKey ASC")
    suspend fun getAllEvaluationsOnce(): List<DailyEvaluationEntity>

    // --- Dedicated Habits System ---

    @Query("SELECT * FROM habits WHERE isDeleted = 0 ORDER BY isArchived ASC, isPaused ASC, createdAt ASC")
    fun observeAllNonDeletedHabits(): Flow<List<HabitEntity>>

    @Query("SELECT * FROM habits ORDER BY createdAt ASC")
    fun observeAllHabitsIncludingDeleted(): Flow<List<HabitEntity>>

    @Query("SELECT * FROM habits WHERE isDeleted = 0")
    suspend fun getNonDeletedHabitsOnce(): List<HabitEntity>

    @Query("SELECT * FROM habits WHERE id = :habitId LIMIT 1")
    suspend fun getHabitById(habitId: Long): HabitEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHabit(habit: HabitEntity): Long

    @Update
    suspend fun updateHabit(habit: HabitEntity)

    @Query("SELECT * FROM habit_occurrences ORDER BY dateKey ASC")
    fun observeAllHabitOccurrences(): Flow<List<HabitOccurrenceEntity>>

    @Query("SELECT * FROM habit_occurrences WHERE habitId = :habitId ORDER BY dateKey ASC")
    fun observeHabitOccurrencesForHabit(habitId: Long): Flow<List<HabitOccurrenceEntity>>

    @Query("SELECT * FROM habit_occurrences WHERE habitId = :habitId AND dateKey = :dateKey LIMIT 1")
    suspend fun getHabitOccurrence(habitId: Long, dateKey: String): HabitOccurrenceEntity?

    @Query("SELECT * FROM habit_occurrences WHERE habitId = :habitId ORDER BY dateKey ASC")
    suspend fun getHabitOccurrencesOnce(habitId: Long): List<HabitOccurrenceEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHabitOccurrence(occurrence: HabitOccurrenceEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHabitProgressEntry(entry: HabitProgressEntryEntity): Long

    @Query("SELECT COALESCE(SUM(deltaValue), 0.0) FROM habit_progress_entries WHERE habitId = :habitId AND dateKey = :dateKey")
    suspend fun sumHabitProgressEntriesForDate(habitId: Long, dateKey: String): Double

    @Query("DELETE FROM habit_progress_entries WHERE habitId = :habitId AND dateKey = :dateKey")
    suspend fun deleteHabitProgressEntriesForDate(habitId: Long, dateKey: String)

    @Query("SELECT * FROM habit_progress_entries WHERE habitId = :habitId ORDER BY loggedAt DESC LIMIT 100")
    fun observeHabitProgressEntries(habitId: Long): Flow<List<HabitProgressEntryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHabitTimeSession(session: HabitTimeSessionEntity): Long

    @Query("SELECT COALESCE(SUM(durationSeconds), 0) FROM habit_time_sessions WHERE habitId = :habitId AND dateKey = :dateKey")
    suspend fun sumHabitTimeSessionsForDate(habitId: Long, dateKey: String): Long

    @Query("SELECT * FROM habit_time_sessions WHERE habitId = :habitId ORDER BY endedAt DESC LIMIT 100")
    fun observeHabitTimeSessions(habitId: Long): Flow<List<HabitTimeSessionEntity>>

    @Query("SELECT COUNT(*) FROM habit_occurrences WHERE habitId = :habitId AND (actualValue > 0.0 OR earnedXp > 0 OR isCompleted = 1)")
    suspend fun countLoggedHabitDays(habitId: Long): Int

    // --- Website Blocker Domains ---

    @Query("SELECT * FROM blocked_domains ORDER BY addedAt DESC")
    fun observeBlockedDomains(): Flow<List<BlockedDomainEntity>>

    @Query("SELECT * FROM blocked_domains WHERE isEnabled = 1")
    suspend fun getEnabledBlockedDomainsOnce(): List<BlockedDomainEntity>

    @Query("SELECT * FROM blocked_domains WHERE domain = :domain LIMIT 1")
    suspend fun getBlockedDomainByName(domain: String): BlockedDomainEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBlockedDomain(domain: BlockedDomainEntity)

    @Query("DELETE FROM blocked_domains WHERE domain = :domain")
    suspend fun deleteBlockedDomain(domain: String)

    // --- Habit Pause Intervals ---

    @Query("SELECT * FROM habit_pause_intervals ORDER BY habitId ASC, pausedStartDateKey ASC, id ASC")
    fun observeAllHabitPauseIntervals(): Flow<List<HabitPauseIntervalEntity>>

    @Query("SELECT * FROM habit_pause_intervals WHERE habitId = :habitId ORDER BY pausedStartDateKey ASC, id ASC")
    suspend fun getHabitPauseIntervalsOnce(habitId: Long): List<HabitPauseIntervalEntity>

    @Query("SELECT * FROM habit_pause_intervals WHERE habitId = :habitId AND resumedDateKey IS NULL ORDER BY id DESC LIMIT 1")
    suspend fun getOpenPauseIntervalForHabit(habitId: Long): HabitPauseIntervalEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHabitPauseInterval(interval: HabitPauseIntervalEntity): Long

    // --- Atomic App State KV & Idempotent Action Ledger ---

    @Query("SELECT * FROM routines WHERE id = :routineId LIMIT 1")
    suspend fun getRoutineById(routineId: Long): RoutineEntity?

    @Query("SELECT * FROM goals WHERE id = :goalId LIMIT 1")
    suspend fun getGoalById(goalId: Long): GoalEntity?

    @Query("SELECT value FROM app_state_kv WHERE `key` = :key LIMIT 1")
    suspend fun getAppStateValue(key: String): String?

    @Query("SELECT * FROM app_state_kv WHERE `key` LIKE :prefix || '%'")
    suspend fun getAppStateEntriesByPrefix(prefix: String): List<AppStateEntryEntity>

    @Query("DELETE FROM app_state_kv WHERE `key` = :key")
    suspend fun deleteAppStateEntry(key: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAppStateEntry(entry: AppStateEntryEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCompletedActionIgnore(entry: CompletedActionLedgerEntity): Long

    @Query("SELECT EXISTS(SELECT 1 FROM completed_action_ledger WHERE actionKey = :actionKey)")
    suspend fun hasCompletedAction(actionKey: String): Boolean
}
