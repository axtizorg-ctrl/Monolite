package com.example

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import com.example.data.BlockedAppEntity
import com.example.data.BlockedDomainEntity
import com.example.data.HabitEntity
import com.example.data.HabitScheduleType
import com.example.data.HabitStreakSummary
import com.example.data.HabitType
import com.example.data.MoneyAllocationEntity
import com.example.data.OemCompatibilityGuidance
import com.example.data.OemFamily
import com.example.data.PomodoroPresetEntity
import com.example.data.ScreenAllowanceSnapshot
import com.example.data.TaskEntity
import com.example.ui.FocusBlockerUiState
import com.example.ui.HabitCardItemUi
import com.example.ui.HabitsUiState
import com.example.ui.InstalledAppInfo
import com.example.ui.MoneyUiState
import com.example.ui.MonoliteUiState
import com.example.ui.StreakUiState
import com.example.ui.WeeklyDayUi
import com.example.ui.XpBottleState
import com.example.ui.screens.BottleScreen
import com.example.ui.screens.FocusScreen
import com.example.ui.screens.HabitDetailScreen
import com.example.ui.screens.HabitsScreen
import com.example.ui.screens.MoneyScreen
import com.example.ui.screens.NormalTasksScreen
import com.example.ui.screens.StreakScreen
import com.example.ui.theme.MonoliteTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Automated Adaptive & Accessibility UI compatibility tests across Compact (320dp),
 * Landscape Short (760x360dp), Expanded Tablet (840x900dp), and Large Font Scaling (1.75x).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AdaptiveUiCompatibilityTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleUiState(): MonoliteUiState {
        val sampleHabit = HabitEntity(
            id = 10L,
            title = "Read Technical Book",
            description = "Deep reading",
            habitType = HabitType.QUANTITY.storageValue,
            expectedValue = 20.0,
            unitLabel = "pages",
            maxXp = 40,
            scheduleType = HabitScheduleType.DAILY.storageValue,
            startDateKey = "2026-12-01"
        )
        val sampleHabitStreak = HabitStreakSummary(
            habitId = 10L,
            habitTitle = "Read Technical Book",
            scheduleSummary = "Every day",
            currentStreak = 5,
            longestStreak = 7,
            completedOccurrences = 10,
            scheduledOccurrences = 15,
            completionPercent = 67,
            totalEarnedXp = 420
        )
        val sampleHabitCard = HabitCardItemUi(
            habit = sampleHabit,
            todayOccurrence = null,
            actualToday = 10.0,
            expectedToday = 20.0,
            earnedXpToday = 20,
            maxXpToday = 40,
            progressFraction = 0.5f,
            isCompletedToday = false,
            isScheduledToday = true,
            hasMissedRecent = false,
            missedDateKey = null,
            nextScheduledDateKey = "2026-12-17",
            scheduleSummary = "Every day",
            streak = sampleHabitStreak
        )
        return MonoliteUiState(
            isLoading = false,
            normalTasks = listOf(
                TaskEntity(id = 1L, routineId = null, title = "Study Physics", xp = 100, isCompleted = false)
            ),
            habits = HabitsUiState(
                todayItems = listOf(sampleHabitCard),
                allActiveItems = listOf(sampleHabitCard),
                allItemsById = mapOf(10L to sampleHabitCard),
                todayCompletedCount = 0,
                todayScheduledCount = 1,
                todayHabitXpEarned = 20,
                todayHabitXpTarget = 40,
                totalHistoricalHabitXp = 420
            ),
            bottle = XpBottleState(
                earnedXpToday = 200,
                totalPlannedXpToday = 400,
                fillFraction = 0.5f,
                completionPercent = 50,
                completedTasksCount = 2,
                totalTasksCount = 4,
                rankTitle = "MOMENTUM",
                rankVerdict = "Solid output."
            ),
            streak = StreakUiState(
                weekKey = "2026-12-14",
                days = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").mapIndexed { idx, label ->
                    WeeklyDayUi(idx, label, xpGained = idx * 50, tasksCompleted = idx, isToday = idx == 2)
                },
                totalWeeklyXp = 500,
                totalWeeklyTasks = 10,
                currentStreakDays = 4,
                longestStreakDays = 9,
                activeDaysCount = 4,
                habitStreaks = listOf(sampleHabitStreak)
            ),
            focusBlocker = FocusBlockerUiState(
                presets = listOf(
                    PomodoroPresetEntity(id = 1L, name = "Classic", focusMinutes = 25, restMinutes = 5, isDefault = true),
                    PomodoroPresetEntity(id = 2L, name = "Deep 50", focusMinutes = 50, restMinutes = 10, isDefault = true)
                ),
                allowance = ScreenAllowanceSnapshot(bankedVaultSeconds = 1200L),
                blockedApps = listOf(BlockedAppEntity("com.google.android.youtube", "YouTube")),
                blockedDomains = listOf(
                    BlockedDomainEntity(domain = "youtube.com", displayName = "YouTube", isEnabled = true, isPredefined = true)
                ),
                installedApps = listOf(InstalledAppInfo("com.google.android.youtube", "YouTube", isBlocked = true)),
                isAccessibilityEnabled = false,
                isLoadingApps = false,
                oemGuidance = OemCompatibilityGuidance(
                    oemFamily = OemFamily.SAMSUNG,
                    title = "Samsung One UI Setup Check",
                    summary = "Enable Focus Shield on your Samsung One UI device.",
                    steps = listOf("Open Battery Settings -> set Monolite to Unrestricted."),
                    needsRestrictedSettingsNote = true,
                    isIgnoringBatteryOptimizations = false,
                    hasNotificationPermission = false
                )
            ),
            money = MoneyUiState(
                totalAmount = 10000.0,
                currencySymbol = "₹",
                allocations = listOf(
                    MoneyAllocationEntity(id = 1L, category = "Savings", amount = 4000.0, note = "Reserve")
                )
            ),
            todayDateKey = "2026-12-16"
        )
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-mdpi", fontScale = 1.75f)
    fun focusScreen_compactNarrowAndLargeFont_rendersControlsWith48dpTargets() {
        val state = sampleUiState()
        composeRule.setContent {
            MonoliteTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    FocusScreen(
                        uiState = state,
                        onSelectPreset = {},
                        onCreateCustomPreset = { _, _, _ -> },
                        onDeleteCustomPreset = {},
                        onSelectLinkedTask = { _, _ -> },
                        onToggleRunning = {},
                        onResetPomodoro = {},
                        onCompleteTaskViaPomodoro = {},
                        onToggleBlockedApp = { _, _ -> },
                        onSetExchangeMode = {},
                        onSpendStackedMinutes = {},
                        onSpendStackedSeconds = {},
                        onLockBlockedAppsNow = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("subtab_pomodoro")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag("subtab_app_blocker")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)

        composeRule.onAllNodes(hasScrollToNodeAction())
            .onFirst()
            .performScrollToNode(hasTestTag("pomodoro_start_pause_button"))
        composeRule.onNodeWithTag("pomodoro_start_pause_button")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)

        // Switch to Blocker sub-tab (pinned above LazyColumn) and verify OEM Setup Check card is rendered
        composeRule.onNodeWithTag("subtab_app_blocker").performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodes(hasScrollToNodeAction())
            .onFirst()
            .performScrollToNode(hasTestTag("oem_compatibility_setup_card"))
        composeRule.onNodeWithTag("oem_compatibility_setup_card").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w840dp-h900dp-xhdpi")
    fun tabletExpanded_moneyScreenRendersTwoPaneLayoutWith48dpFab() {
        val state = sampleUiState()
        composeRule.setContent {
            MonoliteTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    MoneyScreen(
                        uiState = state,
                        onSaveBudget = { _, _ -> },
                        onAddAllocation = { _, _, _ -> },
                        onUpdateAllocation = { _, _, _, _ -> },
                        onDeleteAllocation = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("edit_total_money_button").assertIsDisplayed()
        composeRule.onNodeWithTag("add_allocation_button")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
    }

    @Test
    @Config(qualifiers = "w760dp-h360dp-xhdpi")
    fun bottleScreen_landscapeShortLayout_rendersCoreElementsAndActions() {
        val state = sampleUiState()
        composeRule.setContent {
            MonoliteTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    BottleScreen(
                        uiState = state,
                        onEvaluateDay = { _, _ -> },
                        onResetCheckboxes = {},
                        onDeleteEvaluation = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("auto_reset_schedule_pill").assertIsDisplayed()
        composeRule.onNodeWithTag("evaluate_day_button")
            .performScrollTo()
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
    }

    @Test
    @Config(qualifiers = "w840dp-h900dp-xhdpi")
    fun normalTasksScreen_expandedWidth_rendersAddTaskButtonAndTabs() {
        val state = sampleUiState()
        composeRule.setContent {
            MonoliteTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    NormalTasksScreen(
                        uiState = state,
                        onAddTask = { _, _ -> },
                        onUpdateTask = { _, _, _ -> },
                        onToggleTask = {},
                        onDeleteTask = {},
                        onAddGoal = { _, _, _ -> },
                        onUpdateGoal = { _, _, _ -> },
                        onToggleGoal = {},
                        onDeleteGoal = {},
                        onReplayMilestone = {},
                        onDeleteMilestone = {},
                        onTriggerMonthEndCheck = {},
                        onReplayMonthEndReview = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("add_normal_task_button")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
    }

    @Test
    @Config(qualifiers = "w340dp-h640dp-xhdpi")
    fun streakScreen_compactWidth_displaysFocusChartsAndHabitStreaks() {
        val state = sampleUiState()
        composeRule.setContent {
            MonoliteTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    StreakScreen(uiState = state)
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onAllNodes(hasScrollToNodeAction())
            .onFirst()
            .performScrollToNode(hasTestTag("weekly_focus_hours_card"))
        composeRule.onNodeWithTag("weekly_focus_hours_card").assertIsDisplayed()
        composeRule.onAllNodes(hasScrollToNodeAction())
            .onFirst()
            .performScrollToNode(hasTestTag("habit_streaks_card"))
        composeRule.onNodeWithTag("habit_streaks_card").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-xhdpi", fontScale = 1.75f)
    fun taskEditorDialog_largeFont_remainsScrollableAndConfirmVisible() {
        val state = sampleUiState()
        composeRule.setContent {
            MonoliteTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    NormalTasksScreen(
                        uiState = state,
                        onAddTask = { _, _ -> },
                        onUpdateTask = { _, _, _ -> },
                        onToggleTask = {},
                        onDeleteTask = {},
                        onAddGoal = { _, _, _ -> },
                        onUpdateGoal = { _, _, _ -> },
                        onToggleGoal = {},
                        onDeleteGoal = {},
                        onReplayMilestone = {},
                        onDeleteMilestone = {},
                        onTriggerMonthEndCheck = {},
                        onReplayMonthEndReview = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("add_normal_task_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("task_title_input").assertIsDisplayed()
        composeRule.onNodeWithTag("confirm_task_button").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    fun habitsScreen_compactWidth_rendersFabSummaryAndHabitCards() {
        val state = sampleUiState()
        composeRule.setContent {
            MonoliteTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    HabitsScreen(
                        uiState = state,
                        onOpenHabitDetail = {},
                        onCreateHabit = { _, _, _, _, _, _, _, _, _, _, _ -> },
                        onLogQuantityDelta = { _, _ -> },
                        onSetQuantityExact = { _, _ -> },
                        onStartTimer = {},
                        onPauseTimer = {},
                        onStopAndSaveTimer = {},
                        onDiscardTimer = {},
                        onLogManualDuration = { _, _ -> },
                        onTogglePaused = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("add_habit_fab")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
        composeRule.onAllNodes(hasScrollToNodeAction())
            .onFirst()
            .performScrollToNode(hasTestTag("habit_card_10"))
        composeRule.onNodeWithTag("habit_card_10")
            .assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    fun habitDetailScreen_compactWidth_rendersChartsAndSafeActions() {
        val state = sampleUiState()
        val item = state.habits.allItemsById[10L]!!
        composeRule.setContent {
            MonoliteTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    HabitDetailScreen(
                        item = item,
                        occurrences = emptyList(),
                        progressEntries = emptyList(),
                        timeSessions = emptyList(),
                        todayDateKey = state.todayDateKey,
                        onBack = {},
                        onUpdateForwardOnly = { _, _, _, _, _, _, _, _, _, _, _ -> },
                        onTogglePaused = {},
                        onToggleArchived = {},
                        onDeletePreserveHistory = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("habit_edit_button").assertIsDisplayed()
        composeRule.onNodeWithTag("habit_delete_button").assertIsDisplayed()
        val editTouch = composeRule.onNodeWithTag("habit_edit_button").fetchSemanticsNode().touchBoundsInRoot
        val deleteTouch = composeRule.onNodeWithTag("habit_delete_button").fetchSemanticsNode().touchBoundsInRoot
        with(composeRule.density) {
            assertTrue(editTouch.width.toDp() >= 47.9.dp && editTouch.height.toDp() >= 47.9.dp)
            assertTrue(deleteTouch.width.toDp() >= 47.9.dp && deleteTouch.height.toDp() >= 47.9.dp)
        }
        composeRule.onAllNodes(hasScrollToNodeAction())
            .onFirst()
            .performScrollToNode(hasTestTag("habit_analytics_weekly"))
        composeRule.onNodeWithTag("habit_analytics_weekly")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    fun focusScreen_websitesBlockerTab_rendersShieldCardAndLimitationsNotice() {
        val state = sampleUiState()
        composeRule.setContent {
            MonoliteTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    FocusScreen(
                        uiState = state,
                        onSelectPreset = {},
                        onCreateCustomPreset = { _, _, _ -> },
                        onDeleteCustomPreset = {},
                        onSelectLinkedTask = { _, _ -> },
                        onToggleRunning = {},
                        onResetPomodoro = {},
                        onCompleteTaskViaPomodoro = {},
                        onToggleBlockedApp = { _, _ -> },
                        onSetExchangeMode = {},
                        onSpendStackedMinutes = {},
                        onSpendStackedSeconds = {},
                        onLockBlockedAppsNow = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("subtab_app_blocker").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("blocker_mode_websites").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("website_shield_status_card").assertIsDisplayed()
        composeRule.onAllNodes(hasScrollToNodeAction())
            .onFirst()
            .performScrollToNode(hasTestTag("website_blocker_limitations_card"))
        composeRule.onNodeWithTag("website_blocker_limitations_card").assertIsDisplayed()
    }
}
