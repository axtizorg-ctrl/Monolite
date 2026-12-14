package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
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
        PomodoroPresetEntity::class
    ],
    version = 7,
    exportSchema = false
)
abstract class MonoliteDatabase : RoomDatabase() {
    abstract fun monoliteDao(): MonoliteDao

    companion object {
        @Volatile
        private var INSTANCE: MonoliteDatabase? = null

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN excludeFromFocusCharts INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE weekly_day_records ADD COLUMN focusSeconds INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE weekly_day_records ADD COLUMN personalTasksCompleted INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE weekly_day_records ADD COLUMN personalXpGained INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `money_budget` (`id` INTEGER NOT NULL, `totalAmount` REAL NOT NULL, `currencySymbol` TEXT NOT NULL, PRIMARY KEY(`id`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `money_allocations` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `category` TEXT NOT NULL, `amount` REAL NOT NULL, `note` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `goals` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `periodType` TEXT NOT NULL, `periodKey` TEXT NOT NULL, `targetNote` TEXT NOT NULL, `isCompleted` INTEGER NOT NULL, `completedAt` INTEGER, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `milestone_records` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `goalId` INTEGER NOT NULL, `goalTitle` TEXT NOT NULL, `periodType` TEXT NOT NULL, `periodKey` TEXT NOT NULL, `achievedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `month_end_reviews` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `monthKey` TEXT NOT NULL, `completedCount` INTEGER NOT NULL, `totalCount` INTEGER NOT NULL, `failedTitlesSummary` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
            }
        }

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `pomodoro_presets` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `focusMinutes` INTEGER NOT NULL, `restMinutes` INTEGER NOT NULL, `isDefault` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)")
            }
        }

        fun getInstance(context: Context): MonoliteDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MonoliteDatabase::class.java,
                    "monolite.db"
                )
                    .addMigrations(MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
