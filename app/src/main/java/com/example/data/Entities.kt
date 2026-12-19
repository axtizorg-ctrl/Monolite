package com.example.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "routine_folders")
data class RoutineFolderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val weekdaysMask: Int = 127, // bit 0 = Mon .. bit 6 = Sun; 127 = Every day
    val isExpandedByDefault: Boolean = true,
    val sortOrder: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "routines",
    indices = [Index(value = ["folderId"])]
)
data class RoutineEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val folderId: Long? = null,
    val title: String,
    val subtitle: String = "",
    val photoPath: String? = null,
    val defaultArtKey: String = "mountain",
    val weekdaysMask: Int = 127, // bit 0 = Mon .. bit 6 = Sun; 127 = Every day
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "tasks",
    foreignKeys = [
        ForeignKey(
            entity = RoutineEntity::class,
            parentColumns = ["id"],
            childColumns = ["routineId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["routineId"])]
)
data class TaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val routineId: Long? = null,
    val title: String,
    val xp: Int,
    val scheduledTime: String = "",
    val recordedFocusSeconds: Long = 0L,
    val isCompleted: Boolean = false,
    val completedAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "daily_evaluations",
    indices = [Index(value = ["dateKey"], unique = true)]
)
data class DailyEvaluationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val dateKey: String,
    val earnedXp: Int,
    val totalPlannedXp: Int,
    val completionPercent: Int,
    val completedTasksCount: Int,
    val totalTasksCount: Int,
    val rankTitle: String,
    val note: String = "",
    val evaluatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "weekly_day_records",
    indices = [Index(value = ["dateKey"], unique = true)]
)
data class WeeklyDayRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val dateKey: String,
    val weekKey: String,
    val dayOfWeekIndex: Int, // 0 = Mon .. 6 = Sun
    val xpGained: Int,
    val tasksCompleted: Int,
    val focusSeconds: Long = 0L
)

@Entity(tableName = "missed_tasks")
data class MissedTaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val weekKey: String,
    val dateKey: String,
    val title: String,
    val sourceLabel: String,
    val xp: Int,
    val missedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "blocked_apps")
data class BlockedAppEntity(
    @PrimaryKey val packageName: String,
    val appName: String,
    val addedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "pomodoro_sessions")
data class PomodoroSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val taskId: Long? = null,
    val taskTitle: String,
    val targetSeconds: Long,
    val actualFocusedSeconds: Long,
    val unlockSecondsEarned: Long,
    val completedTask: Boolean,
    val completedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "money_budget")
data class MoneyBudgetEntity(
    @PrimaryKey val id: Int = 1,
    val totalAmount: Double = 0.0,
    val currencySymbol: String = "$"
)

@Entity(tableName = "money_allocations")
data class MoneyAllocationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val category: String,
    val amount: Double,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "goals")
data class GoalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val periodType: String, // "WEEKLY" or "MONTHLY"
    val periodKey: String,
    val targetNote: String = "",
    val isCompleted: Boolean = false,
    val completedAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "milestone_records")
data class MilestoneRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val goalId: Long,
    val goalTitle: String,
    val periodType: String,
    val periodKey: String,
    val achievedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "month_end_reviews")
data class MonthEndReviewEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val monthKey: String,
    val completedCount: Int,
    val totalCount: Int,
    val failedTitlesSummary: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "pomodoro_presets")
data class PomodoroPresetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val focusMinutes: Int,
    val restMinutes: Int,
    val isDefault: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "task_archives",
    indices = [Index(value = ["dateKey"]), Index(value = ["weekKey"])]
)
data class TaskArchiveEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val originalTaskId: Long,
    val dateKey: String,
    val weekKey: String,
    val title: String,
    val sourceLabel: String,
    val xp: Int,
    val recordedFocusSeconds: Long = 0L,
    val completedAt: Long? = null,
    val archivedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "habits",
    indices = [Index(value = ["isArchived", "isDeleted"])]
)
data class HabitEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val description: String = "",
    val habitType: String, // "QUANTITY" or "TIME"
    val expectedValue: Double, // numeric quantity or duration seconds
    val unitLabel: String, // e.g. "pages", "ml", "sec"
    val maxXp: Int,
    val scheduleType: String, // "DAILY", "WEEKDAYS", "INTERVAL"
    val weekdaysMask: Int = 127, // bit 0 = Mon .. bit 6 = Sun
    val intervalDays: Int = 1,
    val startDateKey: String,
    val endDateKey: String? = null,
    val isPaused: Boolean = false,
    val pausedAtDateKey: String? = null,
    val isArchived: Boolean = false,
    val archivedAtDateKey: String? = null,
    val isDeleted: Boolean = false,
    val deletedAtDateKey: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * Stores one authoritative daily snapshot/progress row per (habitId, dateKey).
 * Deliberately decoupled from CASCADE deletes so archiving or deleting a habit
 * never silently destroys historical XP or completion records.
 */
@Entity(
    tableName = "habit_occurrences",
    indices = [
        Index(value = ["habitId", "dateKey"], unique = true),
        Index(value = ["dateKey"])
    ]
)
data class HabitOccurrenceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val habitId: Long,
    val dateKey: String,
    val habitTitleSnapshot: String,
    val habitTypeSnapshot: String,
    val expectedValueSnapshot: Double,
    val unitLabelSnapshot: String,
    val maxXpSnapshot: Int,
    val actualValue: Double = 0.0,
    val earnedXp: Int = 0,
    val isCompleted: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "habit_progress_entries",
    indices = [Index(value = ["habitId", "dateKey"])]
)
data class HabitProgressEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val habitId: Long,
    val dateKey: String,
    val deltaValue: Double,
    val note: String = "",
    val loggedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "habit_time_sessions",
    indices = [Index(value = ["habitId", "dateKey"])]
)
data class HabitTimeSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val habitId: Long,
    val dateKey: String,
    val durationSeconds: Long,
    val source: String = "TIMER", // "TIMER" or "MANUAL"
    val startedAt: Long,
    val endedAt: Long
)

@Entity(tableName = "blocked_domains")
data class BlockedDomainEntity(
    @PrimaryKey val domain: String,
    val displayName: String,
    val isEnabled: Boolean = true,
    val includeSubdomains: Boolean = true,
    val isPredefined: Boolean = false,
    val addedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "habit_pause_intervals",
    indices = [Index(value = ["habitId", "pausedStartDateKey"])]
)
data class HabitPauseIntervalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val habitId: Long,
    val pausedStartDateKey: String,
    val resumedDateKey: String? = null
)

@Entity(tableName = "app_state_kv")
data class AppStateEntryEntity(
    @PrimaryKey val key: String,
    val value: String,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "completed_action_ledger")
data class CompletedActionLedgerEntity(
    @PrimaryKey val actionKey: String,
    val actionType: String,
    val createdAt: Long = System.currentTimeMillis()
)
