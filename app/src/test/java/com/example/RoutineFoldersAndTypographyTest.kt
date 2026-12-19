package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.font.FontListFontFamily
import androidx.compose.ui.text.font.ResourceFont
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.MonoliteDatabase
import com.example.data.MonoliteRepository
import com.example.data.RoutineEntity
import com.example.data.RoutineFolderEntity
import com.example.data.RoutineScheduleHelper
import com.example.data.TaskEntity
import com.example.ui.MonoliteUiState
import com.example.ui.RoutineFolderGroupUi
import com.example.ui.RoutineProgress
import com.example.ui.XpBottleState
import com.example.ui.components.RoutineEditorDialog
import com.example.ui.components.styledNumbers
import com.example.ui.screens.RoutinesScreen
import com.example.ui.theme.BodyFontFamily
import com.example.ui.theme.DisplayFontFamily
import com.example.ui.theme.MonoliteTheme
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.NumberFontFamily
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Calendar
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RoutineFoldersAndTypographyTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private fun createTempDbFile(): File {
        val name = "mig11_12_test_${UUID.randomUUID()}.db"
        return context.getDatabasePath(name).apply {
            parentFile?.mkdirs()
            delete()
        }
    }

    @Test
    fun migration11To12_createsRoutineFoldersAndPreservesRoutinesAndTasks() = runBlocking {
        val dbFile = createTempDbFile()
        val helper = object : SQLiteOpenHelper(context, dbFile.absolutePath, null, 11) {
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
                db.execSQL("CREATE TABLE IF NOT EXISTS `app_state_kv` (`key` TEXT NOT NULL, `value` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`key`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `completed_action_ledger` (`actionKey` TEXT NOT NULL, `actionType` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`actionKey`))")
            }

            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        val sqlite = helper.writableDatabase
        sqlite.execSQL("INSERT INTO routines (`id`, `title`, `subtitle`, `photoPath`, `defaultArtKey`, `createdAt`) VALUES (42, 'Dawn Protocol', '05:30 • Cold & Breath', NULL, 'mountain', 1700000000000)")
        sqlite.execSQL("INSERT INTO tasks (`id`, `routineId`, `title`, `xp`, `scheduledTime`, `recordedFocusSeconds`, `isCompleted`, `completedAt`, `createdAt`) VALUES (101, 42, 'Cold Immersion', 150, '05:45 AM', 0, 1, 1700000000100, 1700000000000)")
        sqlite.close()
        helper.close()

        val roomDb = Room.databaseBuilder(context, MonoliteDatabase::class.java, dbFile.name)
            .addMigrations(MonoliteDatabase.MIGRATION_11_12)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = roomDb.monoliteDao()
            val routine = dao.getRoutineById(42L)
            assertNotNull(routine)
            assertEquals("Dawn Protocol", routine?.title)
            assertNull(routine?.folderId)
            assertEquals(RoutineScheduleHelper.EVERY_DAY_MASK, routine?.weekdaysMask)

            val tasks = dao.getAllTasksOnce()
            assertEquals(1, tasks.size)
            assertEquals("Cold Immersion", tasks[0].title)
            assertEquals(42L, tasks[0].routineId)

            val folderId = dao.insertRoutineFolder(
                RoutineFolderEntity(name = "Morning", weekdaysMask = 31)
            )
            assertTrue(folderId > 0L)
            assertEquals("Morning", dao.getRoutineFolderById(folderId)?.name)
        } finally {
            roomDb.close()
        }
    }

    @Test
    fun repositoryFolderCrudAndDayScheduleFiltering_preserveRoutinesWhenFolderDeleted() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, MonoliteDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val clock = TestMonoliteClock().apply {
            setDateTime(2026, Calendar.DECEMBER, 18, 9, 0, 0)
        }
        val repo = MonoliteRepository(
            context = context,
            dao = db.monoliteDao(),
            clock = clock,
            prefsName = "folder_repo_test_${UUID.randomUUID()}",
            database = db
        )
        try {
            // Monday (0) + Wednesday (2) + Friday (4) -> mask = 1 + 4 + 16 = 21
            val folderId = repo.createRoutineFolder("Morning", weekdaysMask = 21)
            val dailyRoutineId = repo.createRoutine(
                title = "Sunlight & Water",
                subtitle = "06:00",
                artKey = "mountain",
                folderId = folderId,
                weekdaysMask = RoutineScheduleHelper.EVERY_DAY_MASK
            )
            // Tuesday-only routine (bit 1 = 2) inside Monday-Wednesday-Friday folder -> never matches together unless both allow day
            val wednesdayOnlyId = repo.createRoutine(
                title = "Midweek Review",
                subtitle = "07:00",
                artKey = "monolith",
                folderId = folderId,
                weekdaysMask = 4 // Wednesday
            )

            val folder = db.monoliteDao().getRoutineFolderById(folderId)!!
            val dailyRoutine = db.monoliteDao().getRoutineById(dailyRoutineId)!!
            val wedRoutine = db.monoliteDao().getRoutineById(wednesdayOnlyId)!!

            // Monday (0): Folder matches, dailyRoutine matches, wedRoutine does NOT match
            assertTrue(RoutineScheduleHelper.isRoutineScheduledOnDay(dailyRoutine, folder, 0))
            assertFalse(RoutineScheduleHelper.isRoutineScheduledOnDay(wedRoutine, folder, 0))

            // Tuesday (1): Folder does NOT match -> hides dailyRoutine too
            assertFalse(RoutineScheduleHelper.isRoutineScheduledOnDay(dailyRoutine, folder, 1))

            // Wednesday (2): Both folder and wedRoutine match
            assertTrue(RoutineScheduleHelper.isRoutineScheduledOnDay(dailyRoutine, folder, 2))
            assertTrue(RoutineScheduleHelper.isRoutineScheduledOnDay(wedRoutine, folder, 2))

            // Deleting the folder keeps both routines as ungrouped (folderId = null)
            repo.deleteRoutineFolder(folderId)
            assertNull(db.monoliteDao().getRoutineFolderById(folderId))
            assertNull(db.monoliteDao().getRoutineById(dailyRoutineId)?.folderId)
            assertNull(db.monoliteDao().getRoutineById(wednesdayOnlyId)?.folderId)
            assertEquals(2, repo.routines.first().size)
        } finally {
            db.close()
        }
    }

    @Test
    fun typographyUsesJetBrainsMonoForTextAndKeepsSpaceGroteskForNumbers() {
        val displayFonts = (DisplayFontFamily as FontListFontFamily).fonts.map { (it as ResourceFont).resId }
        val bodyFonts = (BodyFontFamily as FontListFontFamily).fonts.map { (it as ResourceFont).resId }
        val monoFonts = (MonoFontFamily as FontListFontFamily).fonts.map { (it as ResourceFont).resId }
        val numberFonts = (NumberFontFamily as FontListFontFamily).fonts.map { (it as ResourceFont).resId }

        assertTrue(displayFonts.all { it == R.font.jetbrains_mono })
        assertTrue(bodyFonts.all { it == R.font.jetbrains_mono })
        assertTrue(monoFonts.all { it == R.font.space_grotesk })
        assertTrue(numberFonts.all { it == R.font.space_grotesk })

        val annotated = styledNumbers("350 XP • 23%")
        assertEquals("350 XP • 23%", annotated.text)
        // Two numeric spans ("350" and "23") styled with Space Grotesk (MonoFontFamily)
        assertEquals(2, annotated.spanStyles.size)
        assertEquals(0, annotated.spanStyles[0].start)
        assertEquals(3, annotated.spanStyles[0].end)
        assertEquals(MonoFontFamily, annotated.spanStyles[0].item.fontFamily)
        assertEquals(9, annotated.spanStyles[1].start)
        assertEquals(11, annotated.spanStyles[1].end)
        assertEquals(MonoFontFamily, annotated.spanStyles[1].item.fontFamily)
    }

    @Test
    @Config(qualifiers = "w320dp-h720dp-xhdpi", fontScale = 1.3f)
    fun routinesScreen_filtersTodayVsAllAndCollapsesFoldersCleanly() {
        val morningFolder = RoutineFolderEntity(id = 1L, name = "Morning", weekdaysMask = 127)
        val sundayOnlyFolder = RoutineFolderEntity(id = 2L, name = "Sunday Reset", weekdaysMask = 64)
        val morningRoutine = RoutineProgress(
            routine = RoutineEntity(id = 10L, folderId = 1L, title = "Morning Ascent", subtitle = "06:00 • Clarity", weekdaysMask = 127),
            tasks = listOf(TaskEntity(id = 100L, routineId = 10L, title = "Hydrate", xp = 100, isCompleted = true)),
            earnedXp = 100,
            totalXp = 100,
            completionFraction = 1f,
            completionPercent = 100,
            completionPercentFormatted = "100%",
            completedCount = 1,
            folderName = "Morning",
            scheduleSummary = "Every day",
            isScheduledToday = true
        )
        val sundayRoutine = RoutineProgress(
            routine = RoutineEntity(id = 20L, folderId = 2L, title = "Weekly Planning", subtitle = "18:00 • Review", weekdaysMask = 64),
            tasks = emptyList(),
            earnedXp = 0,
            totalXp = 0,
            completionFraction = 0f,
            completionPercent = 0,
            completionPercentFormatted = "0%",
            completedCount = 0,
            folderName = "Sunday Reset",
            scheduleSummary = "Sun",
            isScheduledToday = false
        )

        val state = MonoliteUiState(
            isLoading = false,
            todayDateKey = "2026-12-18", // Friday
            routineFolders = listOf(morningFolder, sundayOnlyFolder),
            routines = listOf(morningRoutine, sundayRoutine),
            todayRoutineGroups = listOf(
                RoutineFolderGroupUi(folder = morningFolder, routines = listOf(morningRoutine), isScheduledToday = true, scheduleSummary = "Every day")
            ),
            allRoutineGroups = listOf(
                RoutineFolderGroupUi(folder = morningFolder, routines = listOf(morningRoutine), isScheduledToday = true, scheduleSummary = "Every day"),
                RoutineFolderGroupUi(folder = sundayOnlyFolder, routines = listOf(sundayRoutine), isScheduledToday = false, scheduleSummary = "Sun")
            ),
            bottle = XpBottleState(100, 100, 1f, 100, 1, 1, "MONOLITH", "Solid")
        )

        composeRule.setContent {
            MonoliteTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    RoutinesScreen(
                        uiState = state,
                        onOpenRoutine = {},
                        onCreateRoutineClick = {},
                        onCreateFolder = { _, _ -> },
                        onUpdateFolder = { _, _, _ -> },
                        onDeleteFolder = {},
                        onOpenBottle = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // Main "Today" tab shows Morning + Morning Ascent, hides Sunday Reset + Weekly Planning
        composeRule.onNodeWithText("Morning").assertIsDisplayed()
        composeRule.onNodeWithText("Morning Ascent").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("Weekly Planning").fetchSemanticsNodes().isEmpty())

        // Collapsing Morning folder hides Morning Ascent; tapping again expands it
        composeRule.onNodeWithTag("routine_folder_header_folder_1").performClick()
        composeRule.waitForIdle()
        assertTrue(composeRule.onAllNodesWithText("Morning Ascent").fetchSemanticsNodes().isEmpty())

        composeRule.onNodeWithTag("routine_folder_header_folder_1").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Morning Ascent").assertIsDisplayed()

        // Switching to "All Routines" reveals Sunday Reset & Weekly Planning as well
        composeRule.onNodeWithTag("routines_subtab_all").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Sunday Reset").assertIsDisplayed()
        composeRule.onNodeWithText("Weekly Planning").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w320dp-h720dp-xhdpi", fontScale = 1.3f)
    fun routineEditorDialog_selectsFolderAndWeekdaysOnNarrowScreen() {
        var confirmedFolderId: Long? = -99L
        var confirmedMask = -1
        val folders = listOf(
            RoutineFolderEntity(id = 5L, name = "Morning"),
            RoutineFolderEntity(id = 6L, name = "Evening")
        )

        composeRule.setContent {
            MonoliteTheme {
                RoutineEditorDialog(
                    folders = folders,
                    onDismiss = {},
                    onConfirm = { _, _, _, folderId, mask ->
                        confirmedFolderId = folderId
                        confirmedMask = mask
                    }
                )
            }
        }
        composeRule.waitForIdle()

        // Select folder 5 ("Morning") and toggle off Monday (bit 0) -> mask becomes 126
        composeRule.onNodeWithTag("routine_title_input").performTextInput("Focus Ignition")
        composeRule.onNodeWithTag("folder_chip_5").performScrollTo().performClick()
        composeRule.onNodeWithTag("schedule_day_chip_0").performScrollTo().performClick()
        composeRule.onNodeWithTag("confirm_routine_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(5L, confirmedFolderId)
        assertEquals(126, confirmedMask)
    }
}
