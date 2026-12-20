package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.MonoliteDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID

/**
 * Isolated Stage A Room database migration verification (Scenario 29).
 * Uses disposable per-test database files — never touches real "monolite.db".
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RoomMigrationIntegrityTest {

    private lateinit var context: Context
    private val tempDbFiles = mutableListOf<File>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        tempDbFiles.forEach { file ->
            context.deleteDatabase(file.name)
            file.delete()
        }
        tempDbFiles.clear()
    }

    private fun createTempDbFile(name: String = "test_mig_${UUID.randomUUID()}.db"): File {
        return context.getDatabasePath(name).also {
            it.parentFile?.mkdirs()
            tempDbFiles.add(it)
        }
    }

    private fun seedV4Database(dbFile: File) {
        val helper = object : SQLiteOpenHelper(context, dbFile.absolutePath, null, 4) {
            override fun onCreate(db: SQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `routines` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `subtitle` TEXT NOT NULL, `photoPath` TEXT, `defaultArtKey` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `tasks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `routineId` INTEGER, `title` TEXT NOT NULL, `xp` INTEGER NOT NULL, `scheduledTime` TEXT NOT NULL, `recordedFocusSeconds` INTEGER NOT NULL, `isCompleted` INTEGER NOT NULL, `completedAt` INTEGER, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`routineId`) REFERENCES `routines`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_routineId` ON `tasks` (`routineId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `daily_evaluations` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `dateKey` TEXT NOT NULL, `earnedXp` INTEGER NOT NULL, `totalPlannedXp` INTEGER NOT NULL, `completionPercent` INTEGER NOT NULL, `completedTasksCount` INTEGER NOT NULL, `totalTasksCount` INTEGER NOT NULL, `rankTitle` TEXT NOT NULL, `note` TEXT NOT NULL, `evaluatedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_daily_evaluations_dateKey` ON `daily_evaluations` (`dateKey`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `weekly_day_records` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `dateKey` TEXT NOT NULL, `weekKey` TEXT NOT NULL, `dayOfWeekIndex` INTEGER NOT NULL, `xpGained` INTEGER NOT NULL, `tasksCompleted` INTEGER NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_weekly_day_records_dateKey` ON `weekly_day_records` (`dateKey`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `missed_tasks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `weekKey` TEXT NOT NULL, `dateKey` TEXT NOT NULL, `title` TEXT NOT NULL, `sourceLabel` TEXT NOT NULL, `xp` INTEGER NOT NULL, `missedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `blocked_apps` (`packageName` TEXT NOT NULL, `appName` TEXT NOT NULL, `addedAt` INTEGER NOT NULL, PRIMARY KEY(`packageName`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `pomodoro_sessions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `taskId` INTEGER, `taskTitle` TEXT NOT NULL, `targetSeconds` INTEGER NOT NULL, `actualFocusedSeconds` INTEGER NOT NULL, `unlockSecondsEarned` INTEGER NOT NULL, `completedTask` INTEGER NOT NULL, `completedAt` INTEGER NOT NULL)")
            }

            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }

        val sqlite = helper.writableDatabase
        sqlite.execSQL("INSERT INTO routines (`id`, `title`, `subtitle`, `photoPath`, `defaultArtKey`, `createdAt`) VALUES (10, 'Legacy Routine', 'Morning', NULL, 'mountain', 1700000000000)")
        sqlite.execSQL("INSERT INTO tasks (`id`, `routineId`, `title`, `xp`, `scheduledTime`, `recordedFocusSeconds`, `isCompleted`, `completedAt`, `createdAt`) VALUES (20, 10, 'Legacy Task', 125, '07:00', 900, 1, 1700000100000, 1700000000000)")
        sqlite.execSQL("INSERT INTO daily_evaluations (`id`, `dateKey`, `earnedXp`, `totalPlannedXp`, `completionPercent`, `completedTasksCount`, `totalTasksCount`, `rankTitle`, `note`, `evaluatedAt`) VALUES (30, '2026-12-01', 125, 250, 50, 1, 2, 'MOMENTUM', 'Preserved eval', 1700000200000)")
        sqlite.execSQL("INSERT INTO weekly_day_records (`id`, `dateKey`, `weekKey`, `dayOfWeekIndex`, `xpGained`, `tasksCompleted`) VALUES (40, '2026-12-01', '2026-11-29', 2, 125, 1)")
        sqlite.close()
        helper.close()
    }

    @Test
    fun scenario29a_migration4To7_preservesAllLegacyRowsIdsAndRelationships() = runBlocking {
        val dbFile = createTempDbFile()
        seedV4Database(dbFile)

        val roomDb = Room.databaseBuilder(context, MonoliteDatabase::class.java, dbFile.name)
            .addMigrations(
                MonoliteDatabase.MIGRATION_4_5,
                MonoliteDatabase.MIGRATION_5_6,
                MonoliteDatabase.MIGRATION_6_7,
                MonoliteDatabase.MIGRATION_7_8,
                MonoliteDatabase.MIGRATION_8_9,
                MonoliteDatabase.MIGRATION_9_10,
                MonoliteDatabase.MIGRATION_10_11,
                MonoliteDatabase.MIGRATION_11_12
            )
            .allowMainThreadQueries()
            .build()

        try {
            val dao = roomDb.monoliteDao()
            val routines = dao.getRoutinesOnce()
            assertEquals(1, routines.size)
            assertEquals(10L, routines[0].id)
            assertEquals("Legacy Routine", routines[0].title)

            val tasks = dao.getAllTasksOnce()
            assertEquals(1, tasks.size)
            assertEquals(20L, tasks[0].id)
            assertEquals(10L, tasks[0].routineId)
            assertEquals(900L, tasks[0].recordedFocusSeconds)

            val eval = dao.getEvaluationByDate("2026-12-01")
            assertNotNull(eval)
            assertEquals(30L, eval!!.id)
            assertEquals("Preserved eval", eval.note)

            val rec = dao.getWeeklyRecordByDate("2026-12-01")
            assertNotNull(rec)
            assertEquals(40L, rec!!.id)
            assertEquals(125, rec.xpGained)
        } finally {
            roomDb.close()
        }
    }

    @Test
    fun scenario29b_migration6To8_preservesExistingMoneyValuesAndGoals() = runBlocking {
        val dbFile = createTempDbFile()
        val helper = object : SQLiteOpenHelper(context, dbFile.absolutePath, null, 6) {
            override fun onCreate(db: SQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `routines` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `subtitle` TEXT NOT NULL, `photoPath` TEXT, `defaultArtKey` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `tasks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `routineId` INTEGER, `title` TEXT NOT NULL, `xp` INTEGER NOT NULL, `scheduledTime` TEXT NOT NULL, `recordedFocusSeconds` INTEGER NOT NULL, `excludeFromFocusCharts` INTEGER NOT NULL DEFAULT 0, `isCompleted` INTEGER NOT NULL, `completedAt` INTEGER, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`routineId`) REFERENCES `routines`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_routineId` ON `tasks` (`routineId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `daily_evaluations` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `dateKey` TEXT NOT NULL, `earnedXp` INTEGER NOT NULL, `totalPlannedXp` INTEGER NOT NULL, `completionPercent` INTEGER NOT NULL, `completedTasksCount` INTEGER NOT NULL, `totalTasksCount` INTEGER NOT NULL, `rankTitle` TEXT NOT NULL, `note` TEXT NOT NULL, `evaluatedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_daily_evaluations_dateKey` ON `daily_evaluations` (`dateKey`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `weekly_day_records` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `dateKey` TEXT NOT NULL, `weekKey` TEXT NOT NULL, `dayOfWeekIndex` INTEGER NOT NULL, `xpGained` INTEGER NOT NULL, `tasksCompleted` INTEGER NOT NULL, `focusSeconds` INTEGER NOT NULL DEFAULT 0, `personalTasksCompleted` INTEGER NOT NULL DEFAULT 0, `personalXpGained` INTEGER NOT NULL DEFAULT 0)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_weekly_day_records_dateKey` ON `weekly_day_records` (`dateKey`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `missed_tasks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `weekKey` TEXT NOT NULL, `dateKey` TEXT NOT NULL, `title` TEXT NOT NULL, `sourceLabel` TEXT NOT NULL, `xp` INTEGER NOT NULL, `missedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `blocked_apps` (`packageName` TEXT NOT NULL, `appName` TEXT NOT NULL, `addedAt` INTEGER NOT NULL, PRIMARY KEY(`packageName`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `pomodoro_sessions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `taskId` INTEGER, `taskTitle` TEXT NOT NULL, `targetSeconds` INTEGER NOT NULL, `actualFocusedSeconds` INTEGER NOT NULL, `unlockSecondsEarned` INTEGER NOT NULL, `completedTask` INTEGER NOT NULL, `completedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `money_budget` (`id` INTEGER NOT NULL, `totalAmount` REAL NOT NULL, `currencySymbol` TEXT NOT NULL, PRIMARY KEY(`id`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `money_allocations` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `category` TEXT NOT NULL, `amount` REAL NOT NULL, `note` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `goals` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `periodType` TEXT NOT NULL, `periodKey` TEXT NOT NULL, `targetNote` TEXT NOT NULL, `isCompleted` INTEGER NOT NULL, `completedAt` INTEGER, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `milestone_records` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `goalId` INTEGER NOT NULL, `goalTitle` TEXT NOT NULL, `periodType` TEXT NOT NULL, `periodKey` TEXT NOT NULL, `achievedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `month_end_reviews` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `monthKey` TEXT NOT NULL, `completedCount` INTEGER NOT NULL, `totalCount` INTEGER NOT NULL, `failedTitlesSummary` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
            }

            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        val sqlite = helper.writableDatabase
        sqlite.execSQL("INSERT INTO money_budget (`id`, `totalAmount`, `currencySymbol`) VALUES (1, 12345.67, '₹')")
        sqlite.execSQL("INSERT INTO money_allocations (`id`, `category`, `amount`, `note`, `createdAt`) VALUES (7, 'Emergency Fund', 4321.15, 'Vault', 1700000000000)")
        sqlite.close()
        helper.close()

        val roomDb = Room.databaseBuilder(context, MonoliteDatabase::class.java, dbFile.name)
            .addMigrations(
                MonoliteDatabase.MIGRATION_6_7,
                MonoliteDatabase.MIGRATION_7_8,
                MonoliteDatabase.MIGRATION_8_9,
                MonoliteDatabase.MIGRATION_9_10,
                MonoliteDatabase.MIGRATION_10_11,
                MonoliteDatabase.MIGRATION_11_12
            )
            .allowMainThreadQueries()
            .build()
        try {
            val dao = roomDb.monoliteDao()
            val budget = dao.observeMoneyBudget().first()!!
            assertEquals(12345.67, budget.totalAmount, 0.0)
            assertEquals("₹", budget.currencySymbol)

            val allocs = dao.observeMoneyAllocations().first()
            assertEquals(1, allocs.size)
            assertEquals(7L, allocs[0].id)
            assertEquals(4321.15, allocs[0].amount, 0.0)
        } finally {
            roomDb.close()
        }
    }

    @Test
    fun scenario29c_productionDatabase_mustNotEnableDestructiveMigrationFallback() {
        val dbSource = File("src/main/java/com/example/data/MonoliteDatabase.kt")
            .takeIf { it.exists() }
            ?: File("app/src/main/java/com/example/data/MonoliteDatabase.kt")
        val content = dbSource.readText()
        assertFalse(
            "Production MonoliteDatabase still contains fallbackToDestructiveMigration!",
            content.contains("fallbackToDestructiveMigration")
        )
    }

    @Test
    fun scenario29d_migration7To8_preservesAllDataAndCreatesTaskArchives() = runBlocking {
        val dbFile = createTempDbFile()
        val helper = object : SQLiteOpenHelper(context, dbFile.absolutePath, null, 7) {
            override fun onCreate(db: SQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `routines` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `subtitle` TEXT NOT NULL, `photoPath` TEXT, `defaultArtKey` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `tasks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `routineId` INTEGER, `title` TEXT NOT NULL, `xp` INTEGER NOT NULL, `scheduledTime` TEXT NOT NULL, `recordedFocusSeconds` INTEGER NOT NULL, `excludeFromFocusCharts` INTEGER NOT NULL DEFAULT 0, `isCompleted` INTEGER NOT NULL, `completedAt` INTEGER, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`routineId`) REFERENCES `routines`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_routineId` ON `tasks` (`routineId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `daily_evaluations` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `dateKey` TEXT NOT NULL, `earnedXp` INTEGER NOT NULL, `totalPlannedXp` INTEGER NOT NULL, `completionPercent` INTEGER NOT NULL, `completedTasksCount` INTEGER NOT NULL, `totalTasksCount` INTEGER NOT NULL, `rankTitle` TEXT NOT NULL, `note` TEXT NOT NULL, `evaluatedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_daily_evaluations_dateKey` ON `daily_evaluations` (`dateKey`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `weekly_day_records` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `dateKey` TEXT NOT NULL, `weekKey` TEXT NOT NULL, `dayOfWeekIndex` INTEGER NOT NULL, `xpGained` INTEGER NOT NULL, `tasksCompleted` INTEGER NOT NULL, `focusSeconds` INTEGER NOT NULL DEFAULT 0, `personalTasksCompleted` INTEGER NOT NULL DEFAULT 0, `personalXpGained` INTEGER NOT NULL DEFAULT 0)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_weekly_day_records_dateKey` ON `weekly_day_records` (`dateKey`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `missed_tasks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `weekKey` TEXT NOT NULL, `dateKey` TEXT NOT NULL, `title` TEXT NOT NULL, `sourceLabel` TEXT NOT NULL, `xp` INTEGER NOT NULL, `missedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `blocked_apps` (`packageName` TEXT NOT NULL, `appName` TEXT NOT NULL, `addedAt` INTEGER NOT NULL, PRIMARY KEY(`packageName`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `pomodoro_sessions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `taskId` INTEGER, `taskTitle` TEXT NOT NULL, `targetSeconds` INTEGER NOT NULL, `actualFocusedSeconds` INTEGER NOT NULL, `unlockSecondsEarned` INTEGER NOT NULL, `completedTask` INTEGER NOT NULL, `completedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `money_budget` (`id` INTEGER NOT NULL, `totalAmount` REAL NOT NULL, `currencySymbol` TEXT NOT NULL, PRIMARY KEY(`id`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `money_allocations` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `category` TEXT NOT NULL, `amount` REAL NOT NULL, `note` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `goals` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `periodType` TEXT NOT NULL, `periodKey` TEXT NOT NULL, `targetNote` TEXT NOT NULL, `isCompleted` INTEGER NOT NULL, `completedAt` INTEGER, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `milestone_records` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `goalId` INTEGER NOT NULL, `goalTitle` TEXT NOT NULL, `periodType` TEXT NOT NULL, `periodKey` TEXT NOT NULL, `achievedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `month_end_reviews` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `monthKey` TEXT NOT NULL, `completedCount` INTEGER NOT NULL, `totalCount` INTEGER NOT NULL, `failedTitlesSummary` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `pomodoro_presets` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `focusMinutes` INTEGER NOT NULL, `restMinutes` INTEGER NOT NULL, `isDefault` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)")
            }

            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }

        val sqlite = helper.writableDatabase
        sqlite.execSQL("INSERT INTO routines (`id`, `title`, `subtitle`, `photoPath`, `defaultArtKey`, `createdAt`) VALUES (1, 'Morning Craft', 'Core', '/tmp/photo.jpg', 'sunrise', 1700000000000)")
        sqlite.execSQL("INSERT INTO tasks (`id`, `routineId`, `title`, `xp`, `scheduledTime`, `recordedFocusSeconds`, `excludeFromFocusCharts`, `isCompleted`, `completedAt`, `createdAt`) VALUES (2, 1, 'Read Research', 150, '06:30', 1800, 0, 1, 1700000500000, 1700000000000)")
        sqlite.execSQL("INSERT INTO money_budget (`id`, `totalAmount`, `currencySymbol`) VALUES (1, 98765.43, '₹')")
        sqlite.execSQL("INSERT INTO money_allocations (`id`, `category`, `amount`, `note`, `createdAt`) VALUES (3, 'Index Fund', 25000.25, 'Long term', 1700000000000)")
        sqlite.execSQL("INSERT INTO pomodoro_presets (`id`, `name`, `focusMinutes`, `restMinutes`, `isDefault`, `createdAt`) VALUES (5, 'Deep 50', 50, 10, 0, 1700000000000)")
        sqlite.execSQL("INSERT INTO goals (`id`, `title`, `periodType`, `periodKey`, `targetNote`, `isCompleted`, `completedAt`, `createdAt`) VALUES (9, 'Ship Release', 'WEEKLY', '2026-12-14', 'Universal', 0, NULL, 1700000000000)")
        sqlite.close()
        helper.close()

        val roomDb = Room.databaseBuilder(context, MonoliteDatabase::class.java, dbFile.name)
            .addMigrations(
                MonoliteDatabase.MIGRATION_7_8,
                MonoliteDatabase.MIGRATION_8_9,
                MonoliteDatabase.MIGRATION_9_10,
                MonoliteDatabase.MIGRATION_10_11,
                MonoliteDatabase.MIGRATION_11_12
            )
            .allowMainThreadQueries()
            .build()
        try {
            val dao = roomDb.monoliteDao()
            assertEquals(1, dao.getRoutinesOnce().size)
            assertEquals("/tmp/photo.jpg", dao.getRoutinesOnce()[0].photoPath)
            assertEquals(1, dao.getAllTasksOnce().size)
            assertEquals(98765.43, dao.observeMoneyBudget().first()!!.totalAmount, 0.0)
            assertEquals(25000.25, dao.observeMoneyAllocations().first()[0].amount, 0.0)
            assertEquals(1, dao.observePomodoroPresets().first().size)
            assertEquals("Deep 50", dao.observePomodoroPresets().first()[0].name)
            assertEquals(1, dao.getAllGoalsOnce().size)

            // Verify task_archives table and indices created cleanly
            val archiveCount = dao.observeTaskArchives("2026-12-14").first().size
            assertEquals(0, archiveCount)
        } finally {
            roomDb.close()
        }
    }

    @Test
    fun scenario29e_migration8To9_dropsLegacyActivityColumnsCreatesHabitsAndWebsiteBlockerPreservesAllRows() = runBlocking {
        val dbFile = createTempDbFile()
        val helper = object : SQLiteOpenHelper(context, dbFile.absolutePath, null, 8) {
            override fun onCreate(db: SQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `routines` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `subtitle` TEXT NOT NULL, `photoPath` TEXT, `defaultArtKey` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `tasks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `routineId` INTEGER, `title` TEXT NOT NULL, `xp` INTEGER NOT NULL, `scheduledTime` TEXT NOT NULL, `recordedFocusSeconds` INTEGER NOT NULL, `excludeFromFocusCharts` INTEGER NOT NULL DEFAULT 0, `isCompleted` INTEGER NOT NULL, `completedAt` INTEGER, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`routineId`) REFERENCES `routines`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_routineId` ON `tasks` (`routineId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `daily_evaluations` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `dateKey` TEXT NOT NULL, `earnedXp` INTEGER NOT NULL, `totalPlannedXp` INTEGER NOT NULL, `completionPercent` INTEGER NOT NULL, `completedTasksCount` INTEGER NOT NULL, `totalTasksCount` INTEGER NOT NULL, `rankTitle` TEXT NOT NULL, `note` TEXT NOT NULL, `evaluatedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_daily_evaluations_dateKey` ON `daily_evaluations` (`dateKey`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `weekly_day_records` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `dateKey` TEXT NOT NULL, `weekKey` TEXT NOT NULL, `dayOfWeekIndex` INTEGER NOT NULL, `xpGained` INTEGER NOT NULL, `tasksCompleted` INTEGER NOT NULL, `focusSeconds` INTEGER NOT NULL DEFAULT 0, `personalTasksCompleted` INTEGER NOT NULL DEFAULT 0, `personalXpGained` INTEGER NOT NULL DEFAULT 0)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_weekly_day_records_dateKey` ON `weekly_day_records` (`dateKey`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `missed_tasks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `weekKey` TEXT NOT NULL, `dateKey` TEXT NOT NULL, `title` TEXT NOT NULL, `sourceLabel` TEXT NOT NULL, `xp` INTEGER NOT NULL, `missedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `blocked_apps` (`packageName` TEXT NOT NULL, `appName` TEXT NOT NULL, `addedAt` INTEGER NOT NULL, PRIMARY KEY(`packageName`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `pomodoro_sessions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `taskId` INTEGER, `taskTitle` TEXT NOT NULL, `targetSeconds` INTEGER NOT NULL, `actualFocusedSeconds` INTEGER NOT NULL, `unlockSecondsEarned` INTEGER NOT NULL, `completedTask` INTEGER NOT NULL, `completedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `money_budget` (`id` INTEGER NOT NULL, `totalAmount` REAL NOT NULL, `currencySymbol` TEXT NOT NULL, PRIMARY KEY(`id`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `money_allocations` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `category` TEXT NOT NULL, `amount` REAL NOT NULL, `note` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `goals` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `periodType` TEXT NOT NULL, `periodKey` TEXT NOT NULL, `targetNote` TEXT NOT NULL, `isCompleted` INTEGER NOT NULL, `completedAt` INTEGER, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `milestone_records` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `goalId` INTEGER NOT NULL, `goalTitle` TEXT NOT NULL, `periodType` TEXT NOT NULL, `periodKey` TEXT NOT NULL, `achievedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `month_end_reviews` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `monthKey` TEXT NOT NULL, `completedCount` INTEGER NOT NULL, `totalCount` INTEGER NOT NULL, `failedTitlesSummary` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `pomodoro_presets` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `focusMinutes` INTEGER NOT NULL, `restMinutes` INTEGER NOT NULL, `isDefault` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `task_archives` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `originalTaskId` INTEGER NOT NULL, `dateKey` TEXT NOT NULL, `weekKey` TEXT NOT NULL, `title` TEXT NOT NULL, `sourceLabel` TEXT NOT NULL, `xp` INTEGER NOT NULL, `recordedFocusSeconds` INTEGER NOT NULL DEFAULT 0, `excludeFromFocusCharts` INTEGER NOT NULL DEFAULT 0, `completedAt` INTEGER, `archivedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_task_archives_dateKey` ON `task_archives` (`dateKey`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_task_archives_weekKey` ON `task_archives` (`weekKey`)")
            }

            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }

        val sqlite = helper.writableDatabase
        sqlite.execSQL("INSERT INTO routines (`id`, `title`, `subtitle`, `photoPath`, `defaultArtKey`, `createdAt`) VALUES (11, 'Evening Study', 'Deep', NULL, 'ocean', 1700000000000)")
        sqlite.execSQL("INSERT INTO tasks (`id`, `routineId`, `title`, `xp`, `scheduledTime`, `recordedFocusSeconds`, `excludeFromFocusCharts`, `isCompleted`, `completedAt`, `createdAt`) VALUES (21, 11, 'Linear Algebra', 200, '19:00', 2400, 0, 1, 1700000500000, 1700000000000)")
        sqlite.execSQL("INSERT INTO tasks (`id`, `routineId`, `title`, `xp`, `scheduledTime`, `recordedFocusSeconds`, `excludeFromFocusCharts`, `isCompleted`, `completedAt`, `createdAt`) VALUES (22, NULL, 'Old Activity Task', 80, '', 0, 1, 1, 1700000600000, 1700000000000)")
        sqlite.execSQL("INSERT INTO weekly_day_records (`id`, `dateKey`, `weekKey`, `dayOfWeekIndex`, `xpGained`, `tasksCompleted`, `focusSeconds`, `personalTasksCompleted`, `personalXpGained`) VALUES (31, '2026-12-15', '2026-12-14', 1, 200, 1, 2400, 1, 80)")
        sqlite.execSQL("INSERT INTO task_archives (`id`, `originalTaskId`, `dateKey`, `weekKey`, `title`, `sourceLabel`, `xp`, `recordedFocusSeconds`, `excludeFromFocusCharts`, `completedAt`, `archivedAt`) VALUES (41, 22, '2026-12-14', '2026-12-14', 'Archived Study', 'Daily Task', 120, 600, 0, 1700000100000, 1700000200000)")
        sqlite.execSQL("INSERT INTO money_budget (`id`, `totalAmount`, `currencySymbol`) VALUES (1, 55000.75, '₹')")
        sqlite.execSQL("INSERT INTO blocked_apps (`packageName`, `appName`, `addedAt`) VALUES ('com.google.android.youtube', 'YouTube', 1700000000000)")
        sqlite.close()
        helper.close()

        val roomDb = Room.databaseBuilder(context, MonoliteDatabase::class.java, dbFile.name)
            .addMigrations(
                MonoliteDatabase.MIGRATION_8_9,
                MonoliteDatabase.MIGRATION_9_10,
                MonoliteDatabase.MIGRATION_10_11,
                MonoliteDatabase.MIGRATION_11_12
            )
            .allowMainThreadQueries()
            .build()
        try {
            val dao = roomDb.monoliteDao()
            assertEquals(1, dao.getRoutinesOnce().size)
            assertEquals(2, dao.getAllTasksOnce().size)
            assertEquals(21L, dao.getAllTasksOnce().first { it.title == "Linear Algebra" }.id)

            val rec = dao.getWeeklyRecordByDate("2026-12-15")!!
            assertEquals(200, rec.xpGained)
            assertEquals(2400L, rec.focusSeconds)

            val archives = dao.getTaskArchivesByDate("2026-12-14")
            assertEquals(1, archives.size)
            assertEquals("Archived Study", archives[0].title)
            assertEquals(55000.75, dao.observeMoneyBudget().first()!!.totalAmount, 0.0)
            assertEquals(listOf("com.google.android.youtube"), dao.getBlockedPackageNamesOnce())

            // Verify legacy Activity Tracker columns are completely removed from schema
            val sqliteAfter = roomDb.openHelper.readableDatabase
            val taskCols = mutableSetOf<String>()
            sqliteAfter.query("PRAGMA table_info(`tasks`)").use { c ->
                val nameIdx = c.getColumnIndex("name")
                while (c.moveToNext()) taskCols.add(c.getString(nameIdx))
            }
            assertFalse(taskCols.contains("excludeFromFocusCharts"))

            val weeklyCols = mutableSetOf<String>()
            sqliteAfter.query("PRAGMA table_info(`weekly_day_records`)").use { c ->
                val nameIdx = c.getColumnIndex("name")
                while (c.moveToNext()) weeklyCols.add(c.getString(nameIdx))
            }
            assertFalse(weeklyCols.contains("personalTasksCompleted"))
            assertFalse(weeklyCols.contains("personalXpGained"))

            // Verify all 5 new v9 tables exist and can store Habits & Blocked Domains cleanly
            assertEquals(0, dao.getNonDeletedHabitsOnce().size)
            assertEquals(0, dao.getEnabledBlockedDomainsOnce().size)
        } finally {
            roomDb.close()
        }
    }

    @Test
    fun scenario29f_migration9To10_createsPauseIntervalsAndBackfillsActivePauses() = runBlocking {
        val dbFile = createTempDbFile()
        val helper = object : SQLiteOpenHelper(context, dbFile.absolutePath, null, 9) {
            override fun onCreate(db: SQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `routines` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `subtitle` TEXT NOT NULL, `photoPath` TEXT, `defaultArtKey` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `tasks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `routineId` INTEGER, `title` TEXT NOT NULL, `xp` INTEGER NOT NULL, `scheduledTime` TEXT NOT NULL, `recordedFocusSeconds` INTEGER NOT NULL, `isCompleted` INTEGER NOT NULL, `completedAt` INTEGER, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`routineId`) REFERENCES `routines`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_routineId` ON `tasks` (`routineId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `daily_evaluations` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `dateKey` TEXT NOT NULL, `earnedXp` INTEGER NOT NULL, `totalPlannedXp` INTEGER NOT NULL, `completionPercent` INTEGER NOT NULL, `completedTasksCount` INTEGER NOT NULL, `totalTasksCount` INTEGER NOT NULL, `rankTitle` TEXT NOT NULL, `note` TEXT NOT NULL, `evaluatedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_daily_evaluations_dateKey` ON `daily_evaluations` (`dateKey`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `weekly_day_records` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `dateKey` TEXT NOT NULL, `weekKey` TEXT NOT NULL, `dayOfWeekIndex` INTEGER NOT NULL, `xpGained` INTEGER NOT NULL, `tasksCompleted` INTEGER NOT NULL, `focusSeconds` INTEGER NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_weekly_day_records_dateKey` ON `weekly_day_records` (`dateKey`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `missed_tasks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `weekKey` TEXT NOT NULL, `dateKey` TEXT NOT NULL, `title` TEXT NOT NULL, `sourceLabel` TEXT NOT NULL, `xp` INTEGER NOT NULL, `missedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `blocked_apps` (`packageName` TEXT NOT NULL, `appName` TEXT NOT NULL, `addedAt` INTEGER NOT NULL, PRIMARY KEY(`packageName`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `pomodoro_sessions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `taskId` INTEGER, `taskTitle` TEXT NOT NULL, `targetSeconds` INTEGER NOT NULL, `actualFocusedSeconds` INTEGER NOT NULL, `unlockSecondsEarned` INTEGER NOT NULL, `completedTask` INTEGER NOT NULL, `completedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `money_budget` (`id` INTEGER NOT NULL, `totalAmount` REAL NOT NULL, `currencySymbol` TEXT NOT NULL, PRIMARY KEY(`id`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `money_allocations` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `category` TEXT NOT NULL, `amount` REAL NOT NULL, `note` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `goals` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `periodType` TEXT NOT NULL, `periodKey` TEXT NOT NULL, `targetNote` TEXT NOT NULL, `isCompleted` INTEGER NOT NULL, `completedAt` INTEGER, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `milestone_records` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `goalId` INTEGER NOT NULL, `goalTitle` TEXT NOT NULL, `periodType` TEXT NOT NULL, `periodKey` TEXT NOT NULL, `achievedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `month_end_reviews` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `monthKey` TEXT NOT NULL, `completedCount` INTEGER NOT NULL, `totalCount` INTEGER NOT NULL, `failedTitlesSummary` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `pomodoro_presets` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `focusMinutes` INTEGER NOT NULL, `restMinutes` INTEGER NOT NULL, `isDefault` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `task_archives` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `originalTaskId` INTEGER NOT NULL, `dateKey` TEXT NOT NULL, `weekKey` TEXT NOT NULL, `title` TEXT NOT NULL, `sourceLabel` TEXT NOT NULL, `xp` INTEGER NOT NULL, `recordedFocusSeconds` INTEGER NOT NULL, `completedAt` INTEGER, `archivedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_task_archives_dateKey` ON `task_archives` (`dateKey`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_task_archives_weekKey` ON `task_archives` (`weekKey`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `habits` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `description` TEXT NOT NULL, `habitType` TEXT NOT NULL, `expectedValue` REAL NOT NULL, `unitLabel` TEXT NOT NULL, `maxXp` INTEGER NOT NULL, `scheduleType` TEXT NOT NULL, `weekdaysMask` INTEGER NOT NULL, `intervalDays` INTEGER NOT NULL, `startDateKey` TEXT NOT NULL, `endDateKey` TEXT, `isPaused` INTEGER NOT NULL, `pausedAtDateKey` TEXT, `isArchived` INTEGER NOT NULL, `archivedAtDateKey` TEXT, `isDeleted` INTEGER NOT NULL, `deletedAtDateKey` TEXT, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_habits_isArchived_isDeleted` ON `habits` (`isArchived`, `isDeleted`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `habit_occurrences` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `habitId` INTEGER NOT NULL, `dateKey` TEXT NOT NULL, `habitTitleSnapshot` TEXT NOT NULL, `habitTypeSnapshot` TEXT NOT NULL, `expectedValueSnapshot` REAL NOT NULL, `unitLabelSnapshot` TEXT NOT NULL, `maxXpSnapshot` INTEGER NOT NULL, `actualValue` REAL NOT NULL, `earnedXp` INTEGER NOT NULL, `isCompleted` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_habit_occurrences_habitId_dateKey` ON `habit_occurrences` (`habitId`, `dateKey`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_habit_occurrences_dateKey` ON `habit_occurrences` (`dateKey`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `habit_progress_entries` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `habitId` INTEGER NOT NULL, `dateKey` TEXT NOT NULL, `deltaValue` REAL NOT NULL, `note` TEXT NOT NULL, `loggedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_habit_progress_entries_habitId_dateKey` ON `habit_progress_entries` (`habitId`, `dateKey`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `habit_time_sessions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `habitId` INTEGER NOT NULL, `dateKey` TEXT NOT NULL, `durationSeconds` INTEGER NOT NULL, `source` TEXT NOT NULL, `startedAt` INTEGER NOT NULL, `endedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_habit_time_sessions_habitId_dateKey` ON `habit_time_sessions` (`habitId`, `dateKey`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `blocked_domains` (`domain` TEXT NOT NULL, `displayName` TEXT NOT NULL, `isEnabled` INTEGER NOT NULL, `includeSubdomains` INTEGER NOT NULL, `isPredefined` INTEGER NOT NULL, `addedAt` INTEGER NOT NULL, PRIMARY KEY(`domain`))")
            }

            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        val sqlite = helper.writableDatabase
        sqlite.execSQL("INSERT INTO habits (`id`, `title`, `description`, `habitType`, `expectedValue`, `unitLabel`, `maxXp`, `scheduleType`, `weekdaysMask`, `intervalDays`, `startDateKey`, `endDateKey`, `isPaused`, `pausedAtDateKey`, `isArchived`, `archivedAtDateKey`, `isDeleted`, `deletedAtDateKey`, `createdAt`, `updatedAt`) VALUES (77, 'Paused Habit', '', 'QUANTITY', 5.0, 'pages', 50, 'DAILY', 127, 1, '2026-12-10', NULL, 1, '2026-12-14', 0, NULL, 0, NULL, 1700000000000, 1700000000000)")
        sqlite.close()
        helper.close()

        val roomDb = Room.databaseBuilder(context, MonoliteDatabase::class.java, dbFile.name)
            .addMigrations(
                MonoliteDatabase.MIGRATION_9_10,
                MonoliteDatabase.MIGRATION_10_11,
                MonoliteDatabase.MIGRATION_11_12
            )
            .allowMainThreadQueries()
            .build()
        try {
            val dao = roomDb.monoliteDao()
            val intervals = dao.getHabitPauseIntervalsOnce(77L)
            assertEquals(1, intervals.size)
            assertEquals("2026-12-14", intervals[0].pausedStartDateKey)
            assertEquals(null, intervals[0].resumedDateKey)
        } finally {
            roomDb.close()
        }
    }

    @Test
    fun scenario29g_migration10To11_createsAtomicityTablesAndPreservesAllRows() = runBlocking {
        val dbFile = createTempDbFile()
        val helper = object : SQLiteOpenHelper(context, dbFile.absolutePath, null, 10) {
            override fun onCreate(db: SQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `routines` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `subtitle` TEXT NOT NULL, `photoPath` TEXT, `defaultArtKey` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `tasks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `routineId` INTEGER, `title` TEXT NOT NULL, `xp` INTEGER NOT NULL, `scheduledTime` TEXT NOT NULL, `recordedFocusSeconds` INTEGER NOT NULL, `isCompleted` INTEGER NOT NULL, `completedAt` INTEGER, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`routineId`) REFERENCES `routines`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_routineId` ON `tasks` (`routineId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `daily_evaluations` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `dateKey` TEXT NOT NULL, `earnedXp` INTEGER NOT NULL, `totalPlannedXp` INTEGER NOT NULL, `completionPercent` INTEGER NOT NULL, `completedTasksCount` INTEGER NOT NULL, `totalTasksCount` INTEGER NOT NULL, `rankTitle` TEXT NOT NULL, `note` TEXT NOT NULL, `evaluatedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_daily_evaluations_dateKey` ON `daily_evaluations` (`dateKey`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `weekly_day_records` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `dateKey` TEXT NOT NULL, `weekKey` TEXT NOT NULL, `dayOfWeekIndex` INTEGER NOT NULL, `xpGained` INTEGER NOT NULL, `tasksCompleted` INTEGER NOT NULL, `focusSeconds` INTEGER NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_weekly_day_records_dateKey` ON `weekly_day_records` (`dateKey`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `missed_tasks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `weekKey` TEXT NOT NULL, `dateKey` TEXT NOT NULL, `title` TEXT NOT NULL, `sourceLabel` TEXT NOT NULL, `xp` INTEGER NOT NULL, `missedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `blocked_apps` (`packageName` TEXT NOT NULL, `appName` TEXT NOT NULL, `addedAt` INTEGER NOT NULL, PRIMARY KEY(`packageName`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `pomodoro_sessions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `taskId` INTEGER, `taskTitle` TEXT NOT NULL, `targetSeconds` INTEGER NOT NULL, `actualFocusedSeconds` INTEGER NOT NULL, `unlockSecondsEarned` INTEGER NOT NULL, `completedTask` INTEGER NOT NULL, `completedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `money_budget` (`id` INTEGER NOT NULL, `totalAmount` REAL NOT NULL, `currencySymbol` TEXT NOT NULL, PRIMARY KEY(`id`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `money_allocations` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `category` TEXT NOT NULL, `amount` REAL NOT NULL, `note` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `goals` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `periodType` TEXT NOT NULL, `periodKey` TEXT NOT NULL, `targetNote` TEXT NOT NULL, `isCompleted` INTEGER NOT NULL, `completedAt` INTEGER, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `milestone_records` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `goalId` INTEGER NOT NULL, `goalTitle` TEXT NOT NULL, `periodType` TEXT NOT NULL, `periodKey` TEXT NOT NULL, `achievedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `month_end_reviews` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `monthKey` TEXT NOT NULL, `completedCount` INTEGER NOT NULL, `totalCount` INTEGER NOT NULL, `failedTitlesSummary` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `pomodoro_presets` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `focusMinutes` INTEGER NOT NULL, `restMinutes` INTEGER NOT NULL, `isDefault` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `task_archives` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `originalTaskId` INTEGER NOT NULL, `dateKey` TEXT NOT NULL, `weekKey` TEXT NOT NULL, `title` TEXT NOT NULL, `sourceLabel` TEXT NOT NULL, `xp` INTEGER NOT NULL, `recordedFocusSeconds` INTEGER NOT NULL, `completedAt` INTEGER, `archivedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_task_archives_dateKey` ON `task_archives` (`dateKey`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_task_archives_weekKey` ON `task_archives` (`weekKey`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `habits` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `description` TEXT NOT NULL, `habitType` TEXT NOT NULL, `expectedValue` REAL NOT NULL, `unitLabel` TEXT NOT NULL, `maxXp` INTEGER NOT NULL, `scheduleType` TEXT NOT NULL, `weekdaysMask` INTEGER NOT NULL, `intervalDays` INTEGER NOT NULL, `startDateKey` TEXT NOT NULL, `endDateKey` TEXT, `isPaused` INTEGER NOT NULL, `pausedAtDateKey` TEXT, `isArchived` INTEGER NOT NULL, `archivedAtDateKey` TEXT, `isDeleted` INTEGER NOT NULL, `deletedAtDateKey` TEXT, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_habits_isArchived_isDeleted` ON `habits` (`isArchived`, `isDeleted`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `habit_occurrences` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `habitId` INTEGER NOT NULL, `dateKey` TEXT NOT NULL, `habitTitleSnapshot` TEXT NOT NULL, `habitTypeSnapshot` TEXT NOT NULL, `expectedValueSnapshot` REAL NOT NULL, `unitLabelSnapshot` TEXT NOT NULL, `maxXpSnapshot` INTEGER NOT NULL, `actualValue` REAL NOT NULL, `earnedXp` INTEGER NOT NULL, `isCompleted` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_habit_occurrences_habitId_dateKey` ON `habit_occurrences` (`habitId`, `dateKey`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_habit_occurrences_dateKey` ON `habit_occurrences` (`dateKey`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `habit_progress_entries` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `habitId` INTEGER NOT NULL, `dateKey` TEXT NOT NULL, `deltaValue` REAL NOT NULL, `note` TEXT NOT NULL, `loggedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_habit_progress_entries_habitId_dateKey` ON `habit_progress_entries` (`habitId`, `dateKey`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `habit_time_sessions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `habitId` INTEGER NOT NULL, `dateKey` TEXT NOT NULL, `durationSeconds` INTEGER NOT NULL, `source` TEXT NOT NULL, `startedAt` INTEGER NOT NULL, `endedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_habit_time_sessions_habitId_dateKey` ON `habit_time_sessions` (`habitId`, `dateKey`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `habit_pause_intervals` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `habitId` INTEGER NOT NULL, `pausedStartDateKey` TEXT NOT NULL, `resumedDateKey` TEXT)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_habit_pause_intervals_habitId_pausedStartDateKey` ON `habit_pause_intervals` (`habitId`, `pausedStartDateKey`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `blocked_domains` (`domain` TEXT NOT NULL, `displayName` TEXT NOT NULL, `isEnabled` INTEGER NOT NULL, `includeSubdomains` INTEGER NOT NULL, `isPredefined` INTEGER NOT NULL, `addedAt` INTEGER NOT NULL, PRIMARY KEY(`domain`))")
            }

            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        val sqlite = helper.writableDatabase
        sqlite.execSQL("INSERT INTO habits (`id`, `title`, `description`, `habitType`, `expectedValue`, `unitLabel`, `maxXp`, `scheduleType`, `weekdaysMask`, `intervalDays`, `startDateKey`, `endDateKey`, `isPaused`, `pausedAtDateKey`, `isArchived`, `archivedAtDateKey`, `isDeleted`, `deletedAtDateKey`, `createdAt`, `updatedAt`) VALUES (88, 'Evening Walk', 'Daily steps', 'TIME', 1800.0, 'min', 100, 'DAILY', 127, 1, '2026-12-01', NULL, 0, NULL, 0, NULL, 0, NULL, 1700000000000, 1700000000000)")
        sqlite.execSQL("INSERT INTO money_allocations (`id`, `category`, `amount`, `note`, `createdAt`) VALUES (12, 'Reserve', 2500.0, 'Keep', 1700000000000)")
        sqlite.close()
        helper.close()

        val roomDb = Room.databaseBuilder(context, MonoliteDatabase::class.java, dbFile.name)
            .addMigrations(MonoliteDatabase.MIGRATION_10_11, MonoliteDatabase.MIGRATION_11_12)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = roomDb.monoliteDao()
            assertEquals("Evening Walk", dao.getHabitById(88L)?.title)
            assertEquals(1, dao.observeMoneyAllocations().first().size)
            assertEquals(null, dao.getAppStateValue("last_day_key"))
            assertFalse(dao.hasCompletedAction("POMO:missing"))
            dao.upsertAppStateEntry(
                com.example.data.AppStateEntryEntity("last_day_key", "2026-12-19", 1700000000000)
            )
            assertEquals("2026-12-19", dao.getAppStateValue("last_day_key"))
            val inserted = dao.insertCompletedActionIgnore(
                com.example.data.CompletedActionLedgerEntity("POMO:tok1", "POMODORO", 1700000000000)
            )
            val duplicate = dao.insertCompletedActionIgnore(
                com.example.data.CompletedActionLedgerEntity("POMO:tok1", "POMODORO", 1700000000000)
            )
            assertTrue(inserted > 0L)
            assertEquals(-1L, duplicate)
            assertTrue(dao.hasCompletedAction("POMO:tok1"))
        } finally {
            roomDb.close()
        }
    }
}
