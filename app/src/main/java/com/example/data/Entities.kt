package com.example.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "routines")
data class RoutineEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val subtitle: String = "",
    val photoPath: String? = null,
    val defaultArtKey: String = "mountain",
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
    val excludeFromFocusCharts: Boolean = false,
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
    val dayOfWeekIndex: Int, // 0 = Sun .. 6 = Sat
    val xpGained: Int,
    val tasksCompleted: Int,
    val focusSeconds: Long = 0L,
    val personalTasksCompleted: Int = 0,
    val personalXpGained: Int = 0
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

