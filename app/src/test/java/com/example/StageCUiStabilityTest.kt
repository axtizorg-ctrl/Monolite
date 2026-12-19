package com.example

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import com.example.data.HabitScheduleEngine
import com.example.data.HabitType
import com.example.data.MilestoneRecordEntity
import com.example.data.MoneyAllocationEntity
import com.example.data.MoneyMath
import com.example.data.PomodoroSessionEntity
import com.example.ui.FocusBlockerUiState
import com.example.ui.MoneyUiState
import com.example.ui.MonoliteUiState
import com.example.ui.PomodoroUiState
import com.example.ui.components.PorscheMilestoneDriftOverlay
import com.example.ui.screens.FocusScreen
import com.example.ui.screens.MoneyScreen
import com.example.ui.screens.NormalTasksScreen
import com.example.ui.screens.PomodoroRecordCard
import com.example.ui.screens.computeSpendSliderSeconds
import com.example.ui.theme.MonoliteTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StageCUiStabilityTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    @Config(qualifiers = "w320dp-h720dp-xhdpi", fontScale = 1.3f)
    fun largeMoney20Billion_rendersWithoutOverflowOrVerticalAllottedWrapAndEditsExact() {
        var savedTotal: Double? = null
        var savedSymbol: String? = null
        val state = MonoliteUiState(
            isLoading = false,
            money = MoneyUiState(
                totalAmount = 20_000_000_000.0,
                currencySymbol = "₹",
                allocations = listOf(
                    MoneyAllocationEntity(
                        id = 1L,
                        category = "Treasury",
                        amount = 20_000_000_000.0,
                        note = "Long-term reserve"
                    )
                )
            )
        )

        composeRule.setContent {
            MonoliteTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    MoneyScreen(
                        uiState = state,
                        onSaveBudget = { total, symbol ->
                            savedTotal = total
                            savedSymbol = symbol
                        },
                        onAddAllocation = { _, _, _ -> },
                        onUpdateAllocation = { _, _, _, _ -> },
                        onDeleteAllocation = {}
                    )
                }
            }
        }

        val totalNode = composeRule.onNodeWithTag("capital_total_amount_text", useUnmergedTree = true)
        totalNode.assertIsDisplayed()
        val totalLayouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        totalNode.fetchSemanticsNode()
            .config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult]
            .action?.invoke(totalLayouts)
        assertTrue("Expected non-empty layout for total amount", totalLayouts.isNotEmpty())
        assertEquals(1, totalLayouts.first().lineCount)
        val layout = totalLayouts.first()
        assertTrue(
            "Expected ₹20,000,000,000 to fit full length without ellipsis: " +
                "ellipsized=${layout.isLineEllipsized(0)}, lineEnd=${layout.getLineEnd(0)}, " +
                "maxWidth=${layout.layoutInput.constraints.maxWidth}, fontSize=${layout.layoutInput.style.fontSize}",
            !layout.isLineEllipsized(0) &&
                layout.getLineEnd(0) == "₹20,000,000,000".length &&
                layout.layoutInput.constraints.maxWidth >= 400
        )

        val allottedNode = composeRule.onNodeWithText("100% allotted", useUnmergedTree = true)
        allottedNode.assertIsDisplayed()
        val allottedLayouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        allottedNode.fetchSemanticsNode()
            .config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult]
            .action?.invoke(allottedLayouts)
        assertTrue("Expected non-empty layout for '100% allotted'", allottedLayouts.isNotEmpty())
        assertEquals(1, allottedLayouts.first().lineCount)
        val allottedBounds = allottedNode.fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Expected single-line '100% allotted' height < 60px, got ${allottedBounds.height}",
            allottedBounds.height < 60f
        )

        // Open Total Money editor and verify 20000000000.00 is accepted and saved cleanly
        composeRule.onNodeWithTag("edit_total_money_button").performClick()
        composeRule.onNodeWithTag("budget_amount_input").performTextReplacement("20000000000.00")
        composeRule.onNodeWithTag("confirm_budget_button").performClick()

        assertEquals(20_000_000_000.0, savedTotal ?: 0.0, 0.01)
        assertEquals("₹", savedSymbol)
        assertEquals("₹20B", MoneyMath.formatCompactMoney(20_000_000_000.0, "₹"))
    }

    @Test
    fun restDisciplineBonusCard_displaysRestBonusInsteadOfFocusZeroSeconds() {
        val restBonus = PomodoroSessionEntity(
            id = 42L,
            taskId = null,
            taskTitle = "Rest Discipline",
            targetSeconds = 300L,
            actualFocusedSeconds = 0L,
            unlockSecondsEarned = 300L,
            completedTask = false,
            completedAt = 1_700_000_000_000L
        )

        composeRule.setContent {
            MonoliteTheme {
                PomodoroRecordCard(session = restBonus)
            }
        }

        composeRule.onAllNodesWithText("Rest Discipline Bonus", substring = true)
            .fetchSemanticsNodes()
            .let { assertTrue(it.isNotEmpty()) }
        composeRule.onNodeWithText("5m rest").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithText("Focus Session", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("0s").fetchSemanticsNodes().size)
    }

    @Test
    fun spendSlider_preservesTrailingRemainderSecondsNearMax() {
        assertEquals(125L, computeSpendSliderSeconds(125f, 125L))
        assertEquals(125L, computeSpendSliderSeconds(110f, 125L))
        assertEquals(60L, computeSpendSliderSeconds(60f, 125L))
        assertEquals(45L, computeSpendSliderSeconds(30f, 45L))
    }

    @Test
    fun habitEngineFormatValueWithUnit_roundsNearIntegersInsteadOfTruncating() {
        assertEquals(
            "20 pages",
            HabitScheduleEngine.formatValueWithUnit(19.99999, HabitType.QUANTITY.storageValue, "pages")
        )
        assertEquals(
            "30m",
            HabitScheduleEngine.formatValueWithUnit(1799.999, HabitType.TIME.storageValue, "sec")
        )
        assertEquals(
            "0 pages",
            HabitScheduleEngine.formatValueWithUnit(Double.NaN, HabitType.QUANTITY.storageValue, "pages")
        )
    }

    @Test
    fun milestoneDriftOverlay_scrollsOnShortViewportToDismissButton() {
        var dismissed = false
        val milestone = MilestoneRecordEntity(
            id = 1L,
            goalId = 7L,
            goalTitle = "Ship Monolite 2.0",
            periodType = "WEEKLY",
            periodKey = "2026-W51",
            achievedAt = 1_700_000_000_000L
        )

        composeRule.setContent {
            MonoliteTheme {
                Box(modifier = Modifier.size(320.dp, 420.dp)) {
                    PorscheMilestoneDriftOverlay(
                        milestone = milestone,
                        onDismiss = { dismissed = true }
                    )
                }
            }
        }

        composeRule.onNodeWithTag("dismiss_milestone_overlay")
            .performScrollTo()
            .performClick()
        assertTrue(dismissed)
    }

    @Test
    fun focusScreen_disablesLinkedTaskSelectorWhilePomodoroRunning() {
        val state = MonoliteUiState(
            isLoading = false,
            focusBlocker = FocusBlockerUiState(
                pomodoro = PomodoroUiState(
                    targetMinutes = 25,
                    restMinutes = 5,
                    remainingSeconds = 1200L,
                    elapsedSeconds = 300L,
                    isRunning = true,
                    linkedTaskTitle = "Study Physics"
                )
            )
        )

        composeRule.setContent {
            MonoliteTheme {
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

        composeRule.onNodeWithTag("link_task_selector").assertIsNotEnabled()
        composeRule.onNodeWithText("Locked").assertIsDisplayed()
    }

    @Test
    fun normalTasksScreen_switchesTabsCleanly() {
        val state = MonoliteUiState(isLoading = false)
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

        composeRule.onNodeWithTag("tasks_tab_daily").assertIsDisplayed()
        composeRule.onNodeWithTag("tasks_tab_weekly").performClick()
        composeRule.onNodeWithText("Weekly Goals").assertIsDisplayed()
        composeRule.onNodeWithTag("tasks_tab_monthly").performClick()
        composeRule.onNodeWithText("Monthly Goals").assertIsDisplayed()
    }
}
