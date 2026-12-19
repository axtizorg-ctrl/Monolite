package com.example

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.data.HabitEntity
import com.example.data.HabitOccurrenceEntity
import com.example.data.HabitOccurrenceStatus
import com.example.data.HabitPauseIntervalEntity
import com.example.data.HabitScheduleType
import com.example.data.HabitStreakSummary
import com.example.data.HabitType
import com.example.data.PomodoroAlertNotifier
import com.example.data.PomodoroPresetEntity
import com.example.data.ScreenAllowanceSnapshot
import com.example.data.WhiteNoisePlayer
import com.example.ui.FocusBlockerUiState
import com.example.ui.HabitCardItemUi
import com.example.ui.HabitsUiState
import com.example.ui.MonoliteUiState
import com.example.ui.components.computeNormalizedChartXFraction
import com.example.ui.screens.FocusScreen
import com.example.ui.screens.HabitDetailScreen
import com.example.ui.screens.HabitsScreen
import com.example.ui.screens.buildRecentCalendarCells
import com.example.ui.theme.MonoliteTheme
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AudioChartsAndUiFixTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun whiteNoisePlayer_transientAudioFocusLossPausesAndResumesWhilePermanentLossStops() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val player = WhiteNoisePlayer(context)
        try {
            player.startFromFocusTimer()
            assertTrue(player.state.value.isPlaying)

            player.handleAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
            assertFalse(player.state.value.isPlaying)
            assertTrue(player.isPausedForTransientLoss())

            player.handleAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
            assertTrue(player.state.value.isPlaying)
            assertFalse(player.isPausedForTransientLoss())

            // Permanent loss must clear transient pause state and stop cleanly
            player.handleAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
            assertTrue(player.isPausedForTransientLoss())
            player.handleAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS)
            assertFalse(player.state.value.isPlaying)
            assertFalse(player.isPausedForTransientLoss())

            // Auto-started focus playback stops when focus ends, even if paused transiently
            player.startFromFocusTimer()
            player.handleAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
            player.stopIfAutoStartedByFocus()
            assertFalse(player.isPausedForTransientLoss())
            player.handleAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
            assertFalse(player.state.value.isPlaying)
        } finally {
            player.release()
        }
    }

    @Test
    fun pomodoroAlertNotifier_usesSilentChannelToPreventDoubleSoundOverlap() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        PomodoroAlertNotifier.ensureChannel(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = nm.getNotificationChannel(PomodoroAlertNotifier.CHANNEL_ID)
        assertEquals("monolite_timer_complete_v2", PomodoroAlertNotifier.CHANNEL_ID)
        assertNotNull(channel)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, channel!!.importance)
        assertNull(channel.sound)
        assertFalse(channel.shouldVibrate())
    }

    @Test
    fun weeklyCurveChart_normalizedXFraction_spreadsBucketsEvenlyAcrossCanvas() {
        assertEquals(0.5f, computeNormalizedChartXFraction(0, 1), 0.0001f)

        assertEquals(0f, computeNormalizedChartXFraction(0, 3), 0.0001f)
        assertEquals(0.5f, computeNormalizedChartXFraction(1, 3), 0.0001f)
        assertEquals(1f, computeNormalizedChartXFraction(2, 3), 0.0001f)

        assertEquals(0f, computeNormalizedChartXFraction(0, 4), 0.0001f)
        assertEquals(1f / 3f, computeNormalizedChartXFraction(1, 4), 0.0001f)
        assertEquals(2f / 3f, computeNormalizedChartXFraction(2, 4), 0.0001f)
        assertEquals(1f, computeNormalizedChartXFraction(3, 4), 0.0001f)

        for (i in 0..6) {
            assertEquals(i / 6f, computeNormalizedChartXFraction(i, 7), 0.0001f)
        }
    }

    @Test
    fun habitDetailCalendar_respectsPauseIntervalsAndStatusPrecedence() {
        // Mon/Wed/Fri = bits 0, 2, 4 = 21
        val habit = HabitEntity(
            id = 5L,
            title = "Strength",
            habitType = HabitType.QUANTITY.storageValue,
            expectedValue = 3.0,
            unitLabel = "sets",
            maxXp = 60,
            scheduleType = HabitScheduleType.WEEKDAYS.storageValue,
            weekdaysMask = 21,
            startDateKey = "2026-12-14", // Mon
            isPaused = true,
            pausedAtDateKey = "2026-12-18" // Fri
        )
        val pauseIntervals = listOf(
            HabitPauseIntervalEntity(id = 1L, habitId = 5L, pausedStartDateKey = "2026-12-16", resumedDateKey = "2026-12-18"),
            HabitPauseIntervalEntity(id = 2L, habitId = 5L, pausedStartDateKey = "2026-12-18", resumedDateKey = null)
        )
        val occurrences = listOf(
            HabitOccurrenceEntity(
                habitId = 5L,
                dateKey = "2026-12-14",
                habitTitleSnapshot = "Strength",
                habitTypeSnapshot = HabitType.QUANTITY.storageValue,
                expectedValueSnapshot = 3.0,
                unitLabelSnapshot = "sets",
                maxXpSnapshot = 60,
                actualValue = 3.0,
                earnedXp = 60,
                isCompleted = true
            ),
            // Completed on a paused scheduled day -> COMPLETED wins over PAUSED
            HabitOccurrenceEntity(
                habitId = 5L,
                dateKey = "2026-12-18",
                habitTitleSnapshot = "Strength",
                habitTypeSnapshot = HabitType.QUANTITY.storageValue,
                expectedValueSnapshot = 3.0,
                unitLabelSnapshot = "sets",
                maxXpSnapshot = 60,
                actualValue = 3.0,
                earnedXp = 60,
                isCompleted = true
            )
        )
        // Today = Mon 2026-12-21 (unlogged while paused since Fri Dec 18)
        val cells = buildRecentCalendarCells(
            habit = habit,
            occurrences = occurrences,
            pauseIntervals = pauseIntervals,
            todayDateKey = "2026-12-21",
            daysCount = 8
        ).associateBy { it.dateKey }

        assertEquals(HabitOccurrenceStatus.COMPLETED, cells["2026-12-14"]?.status) // Mon completed
        assertEquals(HabitOccurrenceStatus.UNSCHEDULED, cells["2026-12-15"]?.status) // Tue rest
        assertEquals(HabitOccurrenceStatus.PAUSED, cells["2026-12-16"]?.status) // Wed closed pause
        assertEquals(HabitOccurrenceStatus.UNSCHEDULED, cells["2026-12-17"]?.status) // Thu rest inside pause
        assertEquals(HabitOccurrenceStatus.COMPLETED, cells["2026-12-18"]?.status) // Fri completed overrides pause
        assertEquals(HabitOccurrenceStatus.UNSCHEDULED, cells["2026-12-19"]?.status) // Sat rest while paused
        assertEquals(HabitOccurrenceStatus.PAUSED, cells["2026-12-21"]?.status) // Mon open pause

        // Without pause intervals, an unpaused past scheduled day shows MISSED
        val unpausedHabit = habit.copy(isPaused = false, pausedAtDateKey = null)
        val unpausedCells = buildRecentCalendarCells(
            habit = unpausedHabit,
            occurrences = emptyList(),
            pauseIntervals = emptyList(),
            todayDateKey = "2026-12-21",
            daysCount = 8
        ).associateBy { it.dateKey }
        assertEquals(HabitOccurrenceStatus.MISSED, unpausedCells["2026-12-16"]?.status)
        assertEquals(HabitOccurrenceStatus.PENDING_TODAY, unpausedCells["2026-12-21"]?.status)
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    fun habitDetailScreen_compactHeader_displaysFullLongTitleAndAllActionButtons() {
        val longTitle = "Morning Mobility & Posture Conditioning Session"
        val habit = HabitEntity(
            id = 20L,
            title = longTitle,
            habitType = HabitType.QUANTITY.storageValue,
            expectedValue = 1.0,
            unitLabel = "session",
            maxXp = 50,
            scheduleType = HabitScheduleType.DAILY.storageValue,
            startDateKey = "2026-12-01"
        )
        val item = HabitCardItemUi(
            habit = habit,
            todayOccurrence = null,
            actualToday = 0.0,
            expectedToday = 1.0,
            earnedXpToday = 0,
            maxXpToday = 50,
            progressFraction = 0f,
            isCompletedToday = false,
            isScheduledToday = true,
            hasMissedRecent = false,
            missedDateKey = null,
            nextScheduledDateKey = null,
            scheduleSummary = "Every day",
            streak = HabitStreakSummary(20L, longTitle, "Every day", 0, 0, 0, 0, 0, 0)
        )
        composeRule.setContent {
            MonoliteTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    HabitDetailScreen(
                        item = item,
                        occurrences = emptyList(),
                        progressEntries = emptyList(),
                        timeSessions = emptyList(),
                        todayDateKey = "2026-12-16",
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
        composeRule.onNodeWithText(longTitle).assertIsDisplayed()
        listOf("habit_edit_button", "habit_pause_button", "habit_archive_button", "habit_delete_button").forEach { tag ->
            composeRule.onNodeWithTag(tag).assertIsDisplayed()
            val touch = composeRule.onNodeWithTag(tag).fetchSemanticsNode().touchBoundsInRoot
            with(composeRule.density) {
                assertTrue(
                    "Expected $tag touch target >= 48dp, got ${touch.width.toDp()} x ${touch.height.toDp()}",
                    touch.width.toDp() >= 47.9.dp && touch.height.toDp() >= 47.9.dp
                )
            }
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    fun habitsScreen_liveTimeHabit_updatesEarnedXpAndCompletionDisplay() {
        val timedHabit = HabitEntity(
            id = 33L,
            title = "Deep Reading",
            habitType = HabitType.TIME.storageValue,
            expectedValue = 600.0,
            unitLabel = "sec",
            maxXp = 40,
            scheduleType = HabitScheduleType.DAILY.storageValue,
            startDateKey = "2026-12-01"
        )
        val item = HabitCardItemUi(
            habit = timedHabit,
            todayOccurrence = null,
            actualToday = 0.0,
            expectedToday = 600.0,
            earnedXpToday = 0,
            maxXpToday = 40,
            progressFraction = 0f,
            isCompletedToday = false,
            isScheduledToday = true,
            hasMissedRecent = false,
            missedDateKey = null,
            nextScheduledDateKey = null,
            scheduleSummary = "Every day",
            streak = HabitStreakSummary(33L, "Deep Reading", "Every day", 0, 0, 0, 0, 0, 0)
        )
        val state = MonoliteUiState(
            isLoading = false,
            todayDateKey = "2026-12-16",
            habits = HabitsUiState(
                todayItems = listOf(item),
                allActiveItems = listOf(item),
                allItemsById = mapOf(33L to item),
                activeTimerHabitId = 33L,
                activeTimerIsRunning = true,
                activeTimerElapsedSeconds = 600L
            )
        )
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
        composeRule.onNodeWithText("+40/40 H-XP").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    fun focusScreen_customDialogs_rejectOutOfRangeInputsInlineInsteadOfCoercing() {
        val state = MonoliteUiState(
            isLoading = false,
            todayDateKey = "2026-12-16",
            focusBlocker = FocusBlockerUiState(
                presets = listOf(
                    PomodoroPresetEntity(id = 1L, name = "Classic", focusMinutes = 25, restMinutes = 5, isDefault = true)
                ),
                allowance = ScreenAllowanceSnapshot(bankedVaultSeconds = 600L)
            )
        )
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

        // Custom ratio dialog: 10:20 must show inline error and disable confirm button
        composeRule.onAllNodes(hasScrollToNodeAction())
            .onFirst()
            .performScrollToNode(hasTestTag("custom_ratio_button"))
        composeRule.onNodeWithTag("custom_ratio_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("custom_ratio_focus_input").performTextClearance()
        composeRule.onNodeWithTag("custom_ratio_focus_input").performTextInput("10")
        composeRule.onNodeWithTag("custom_ratio_app_input").performTextClearance()
        composeRule.onNodeWithTag("custom_ratio_app_input").performTextInput("20")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("App units must be between 1 and 10 (≤ Focus).").assertIsDisplayed()
        composeRule.onNodeWithTag("confirm_custom_ratio_button").assertIsNotEnabled()
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.waitForIdle()

        // Custom Pomodoro dialog: focus = 250 must show inline error and disable confirm button
        composeRule.onAllNodes(hasScrollToNodeAction())
            .onFirst()
            .performScrollToNode(hasTestTag("create_custom_pomo_button"))
        composeRule.onNodeWithTag("create_custom_pomo_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("custom_pomo_focus_input").performTextClearance()
        composeRule.onNodeWithTag("custom_pomo_focus_input").performTextInput("250")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Focus must be between 1 and 180 minutes.").assertIsDisplayed()
        composeRule.onNodeWithTag("confirm_custom_pomo_button").assertIsNotEnabled()

        composeRule.onNodeWithTag("custom_pomo_focus_input").performTextClearance()
        composeRule.onNodeWithTag("custom_pomo_focus_input").performTextInput("45")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("confirm_custom_pomo_button").assertIsEnabled()
    }
}
