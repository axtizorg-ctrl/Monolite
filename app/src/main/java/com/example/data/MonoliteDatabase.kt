package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        RoutineFolderEntity::class,
        RoutineEntity::class,
        TaskEntity::class,
        DailyEvaluationEntity::class,
        WeeklyDayRecordEntity::class,
        MissedTaskEntity::class,
        BlockedAppEntity::class,
        PomodoroSessionEntity::class,
        MoneyBudgetEntity::class,
        MoneyAllocationEntity::class,
        GoalEntity::class,
        MilestoneRecordEntity::class,
        MonthEndReviewEntity::class,
        PomodoroPresetEntity::class,
        TaskArchiveEntity::class,
        HabitEntity::class,
        HabitOccurrenceEntity::class,
        HabitProgressEntryEntity::class,
        HabitTimeSessionEntity::class,
        BlockedDomainEntity::class,
        HabitPauseIntervalEntity::class,
        AppStateEntryEntity::class,
        CompletedActionLedgerEntity::class
    ],
    version = 12,
    exportSchema = true
)
abstract class MonoliteDatabase : RoomDatabase() {
    abstract fun monoliteDao(): MonoliteDao

    companion object {
        @Volatile
        private var INSTANCE: MonoliteDatabase? = null

        internal val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN excludeFromFocusCharts INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE weekly_day_records ADD COLUMN focusSeconds INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE weekly_day_records ADD COLUMN personalTasksCompleted INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE weekly_day_records ADD COLUMN personalXpGained INTEGER NOT NULL DEFAULT 0")
            }
        }

        internal val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `money_budget` (`id` INTEGER NOT NULL, `totalAmount` REAL NOT NULL, `currencySymbol` TEXT NOT NULL, PRIMARY KEY(`id`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `money_allocations` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `category` TEXT NOT NULL, `amount` REAL NOT NULL, `note` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `goals` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `periodType` TEXT NOT NULL, `periodKey` TEXT NOT NULL, `targetNote` TEXT NOT NULL, `isCompleted` INTEGER NOT NULL, `completedAt` INTEGER, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `milestone_records` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `goalId` INTEGER NOT NULL, `goalTitle` TEXT NOT NULL, `periodType` TEXT NOT NULL, `periodKey` TEXT NOT NULL, `achievedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `month_end_reviews` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `monthKey` TEXT NOT NULL, `completedCount` INTEGER NOT NULL, `totalCount` INTEGER NOT NULL, `failedTitlesSummary` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
            }
        }

        internal val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `pomodoro_presets` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `focusMinutes` INTEGER NOT NULL, `restMinutes` INTEGER NOT NULL, `isDefault` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)")
            }
        }

        internal val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `task_archives` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `originalTaskId` INTEGER NOT NULL, `dateKey` TEXT NOT NULL, `weekKey` TEXT NOT NULL, `title` TEXT NOT NULL, `sourceLabel` TEXT NOT NULL, `xp` INTEGER NOT NULL, `recordedFocusSeconds` INTEGER NOT NULL DEFAULT 0, `excludeFromFocusCharts` INTEGER NOT NULL DEFAULT 0, `completedAt` INTEGER, `archivedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_task_archives_dateKey` ON `task_archives` (`dateKey`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_task_archives_weekKey` ON `task_archives` (`weekKey`)")
            }
        }

        internal val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 1. Rebuild `tasks` without legacy `excludeFromFocusCharts` while preserving every task row, ID & FK
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `tasks_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `routineId` INTEGER, `title` TEXT NOT NULL, `xp` INTEGER NOT NULL, `scheduledTime` TEXT NOT NULL, `recordedFocusSeconds` INTEGER NOT NULL, `isCompleted` INTEGER NOT NULL, `completedAt` INTEGER, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`routineId`) REFERENCES `routines`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)"
                )
                db.execSQL(
                    "INSERT INTO `tasks_new` (`id`, `routineId`, `title`, `xp`, `scheduledTime`, `recordedFocusSeconds`, `isCompleted`, `completedAt`, `createdAt`) SELECT `id`, `routineId`, `title`, `xp`, `scheduledTime`, `recordedFocusSeconds`, `isCompleted`, `completedAt`, `createdAt` FROM `tasks`"
                )
                db.execSQL("DROP TABLE `tasks`")
                db.execSQL("ALTER TABLE `tasks_new` RENAME TO `tasks`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_routineId` ON `tasks` (`routineId`)")

                // 2. Rebuild `weekly_day_records` without legacy personal Activity Tracker columns while preserving all XP, tasks & focusSeconds
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `weekly_day_records_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `dateKey` TEXT NOT NULL, `weekKey` TEXT NOT NULL, `dayOfWeekIndex` INTEGER NOT NULL, `xpGained` INTEGER NOT NULL, `tasksCompleted` INTEGER NOT NULL, `focusSeconds` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "INSERT INTO `weekly_day_records_new` (`id`, `dateKey`, `weekKey`, `dayOfWeekIndex`, `xpGained`, `tasksCompleted`, `focusSeconds`) SELECT `id`, `dateKey`, `weekKey`, `dayOfWeekIndex`, `xpGained`, `tasksCompleted`, `focusSeconds` FROM `weekly_day_records`"
                )
                db.execSQL("DROP TABLE `weekly_day_records`")
                db.execSQL("ALTER TABLE `weekly_day_records_new` RENAME TO `weekly_day_records`")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_weekly_day_records_dateKey` ON `weekly_day_records` (`dateKey`)")

                // 3. Rebuild `task_archives` without legacy `excludeFromFocusCharts` while preserving every archived task
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `task_archives_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `originalTaskId` INTEGER NOT NULL, `dateKey` TEXT NOT NULL, `weekKey` TEXT NOT NULL, `title` TEXT NOT NULL, `sourceLabel` TEXT NOT NULL, `xp` INTEGER NOT NULL, `recordedFocusSeconds` INTEGER NOT NULL, `completedAt` INTEGER, `archivedAt` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "INSERT INTO `task_archives_new` (`id`, `originalTaskId`, `dateKey`, `weekKey`, `title`, `sourceLabel`, `xp`, `recordedFocusSeconds`, `completedAt`, `archivedAt`) SELECT `id`, `originalTaskId`, `dateKey`, `weekKey`, `title`, `sourceLabel`, `xp`, `recordedFocusSeconds`, `completedAt`, `archivedAt` FROM `task_archives`"
                )
                db.execSQL("DROP TABLE `task_archives`")
                db.execSQL("ALTER TABLE `task_archives_new` RENAME TO `task_archives`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_task_archives_dateKey` ON `task_archives` (`dateKey`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_task_archives_weekKey` ON `task_archives` (`weekKey`)")

                // 4. Create dedicated Habits & Website Blocker tables
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `habits` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `description` TEXT NOT NULL, `habitType` TEXT NOT NULL, `expectedValue` REAL NOT NULL, `unitLabel` TEXT NOT NULL, `maxXp` INTEGER NOT NULL, `scheduleType` TEXT NOT NULL, `weekdaysMask` INTEGER NOT NULL, `intervalDays` INTEGER NOT NULL, `startDateKey` TEXT NOT NULL, `endDateKey` TEXT, `isPaused` INTEGER NOT NULL, `pausedAtDateKey` TEXT, `isArchived` INTEGER NOT NULL, `archivedAtDateKey` TEXT, `isDeleted` INTEGER NOT NULL, `deletedAtDateKey` TEXT, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_habits_isArchived_isDeleted` ON `habits` (`isArchived`, `isDeleted`)")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `habit_occurrences` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `habitId` INTEGER NOT NULL, `dateKey` TEXT NOT NULL, `habitTitleSnapshot` TEXT NOT NULL, `habitTypeSnapshot` TEXT NOT NULL, `expectedValueSnapshot` REAL NOT NULL, `unitLabelSnapshot` TEXT NOT NULL, `maxXpSnapshot` INTEGER NOT NULL, `actualValue` REAL NOT NULL, `earnedXp` INTEGER NOT NULL, `isCompleted` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)"
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_habit_occurrences_habitId_dateKey` ON `habit_occurrences` (`habitId`, `dateKey`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_habit_occurrences_dateKey` ON `habit_occurrences` (`dateKey`)")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `habit_progress_entries` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `habitId` INTEGER NOT NULL, `dateKey` TEXT NOT NULL, `deltaValue` REAL NOT NULL, `note` TEXT NOT NULL, `loggedAt` INTEGER NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_habit_progress_entries_habitId_dateKey` ON `habit_progress_entries` (`habitId`, `dateKey`)")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `habit_time_sessions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `habitId` INTEGER NOT NULL, `dateKey` TEXT NOT NULL, `durationSeconds` INTEGER NOT NULL, `source` TEXT NOT NULL, `startedAt` INTEGER NOT NULL, `endedAt` INTEGER NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_habit_time_sessions_habitId_dateKey` ON `habit_time_sessions` (`habitId`, `dateKey`)")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `blocked_domains` (`domain` TEXT NOT NULL, `displayName` TEXT NOT NULL, `isEnabled` INTEGER NOT NULL, `includeSubdomains` INTEGER NOT NULL, `isPredefined` INTEGER NOT NULL, `addedAt` INTEGER NOT NULL, PRIMARY KEY(`domain`))"
                )
            }
        }

        internal val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `habit_pause_intervals` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `habitId` INTEGER NOT NULL, `pausedStartDateKey` TEXT NOT NULL, `resumedDateKey` TEXT)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_habit_pause_intervals_habitId_pausedStartDateKey` ON `habit_pause_intervals` (`habitId`, `pausedStartDateKey`)"
                )
                // Preserve any active pause interval already recorded on v9 habits
                db.execSQL(
                    "INSERT INTO `habit_pause_intervals` (`habitId`, `pausedStartDateKey`, `resumedDateKey`) SELECT `id`, `pausedAtDateKey`, NULL FROM `habits` WHERE `isPaused` = 1 AND `pausedAtDateKey` IS NOT NULL"
                )
            }
        }

        internal val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `app_state_kv` (`key` TEXT NOT NULL, `value` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`key`))"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `completed_action_ledger` (`actionKey` TEXT NOT NULL, `actionType` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`actionKey`))"
                )
            }
        }

        internal val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `routine_folders` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `weekdaysMask` INTEGER NOT NULL, `isExpandedByDefault` INTEGER NOT NULL, `sortOrder` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)"
                )
                db.execSQL("ALTER TABLE `routines` ADD COLUMN `folderId` INTEGER")
                db.execSQL("ALTER TABLE `routines` ADD COLUMN `weekdaysMask` INTEGER NOT NULL DEFAULT 127")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_routines_folderId` ON `routines` (`folderId`)")
            }
        }

        fun getInstance(context: Context): MonoliteDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MonoliteDatabase::class.java,
                    "monolite.db"
                )
                    .addMigrations(
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_7_8,
                        MIGRATION_8_9,
                        MIGRATION_9_10,
                        MIGRATION_10_11,
                        MIGRATION_11_12
                    )
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
