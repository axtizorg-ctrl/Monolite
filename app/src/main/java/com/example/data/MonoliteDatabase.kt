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
        PomodoroSessionEntity::class
    ],
    version = 5,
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

        fun getInstance(context: Context): MonoliteDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MonoliteDatabase::class.java,
                    "monolite.db"
                )
                    .addMigrations(MIGRATION_4_5)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
