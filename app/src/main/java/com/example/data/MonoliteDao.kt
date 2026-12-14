package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface MonoliteDao {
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
}
