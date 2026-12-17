package com.example

import com.example.data.CycleResetHelper
import com.example.data.MoneyAllocationEntity
import com.example.data.ScreenAllowanceMath
import com.example.data.ScreenExchangeMode
import com.example.data.TaskEntity
import com.example.ui.MoneyUiState
import com.example.ui.RingPortionCalculator
import com.example.ui.rankForPercent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class ExampleUnitTest {
    @Test
    fun ringPortionCalculator_convertsTaskXpTo100PercentPortionsAndSums() {
        val tasks = listOf(
            TaskEntity(id = 1, routineId = null, title = "A", xp = 50, isCompleted = true),
            TaskEntity(id = 2, routineId = null, title = "B", xp = 150, isCompleted = true),
            TaskEntity(id = 3, routineId = null, title = "C", xp = 300, isCompleted = false)
        )
        // Total XP = 500; 50 XP = 10%, 150 XP = 30%, sum = 40%
        assertEquals(10f, RingPortionCalculator.taskPortionPercent(50, 500), 0.01f)
        assertEquals(30f, RingPortionCalculator.taskPortionPercent(150, 500), 0.01f)
        assertEquals(40f, RingPortionCalculator.completedPercentSum(tasks), 0.01f)
    }

    @Test
    fun rankThresholds_matchDailyXpPercentage() {
        assertEquals("DORMANT", rankForPercent(0, hasTasks = true).first)
        assertEquals("SPARK", rankForPercent(25, hasTasks = true).first)
        assertEquals("MOMENTUM", rankForPercent(55, hasTasks = true).first)
        assertEquals("APEX", rankForPercent(75, hasTasks = true).first)
        assertEquals("MONOLITH", rankForPercent(95, hasTasks = true).first)
    }

    @Test
    fun dailyReset_switchesAfter12Am() {
        val beforeMidnight = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 13, 23, 59, 0)
        }.timeInMillis
        val afterMidnight = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 14, 0, 0, 1)
        }.timeInMillis

        val dayBefore = CycleResetHelper.currentDayKey(beforeMidnight)
        val dayAfter = CycleResetHelper.currentDayKey(afterMidnight)

        assertEquals("2026-12-13", dayBefore)
        assertEquals("2026-12-14", dayAfter)
        assertNotEquals(dayBefore, dayAfter)
    }

    @Test
    fun weeklyReset_switchesOnSunday12Am() {
        val saturdayNight = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 19, 23, 59, 0)
        }.timeInMillis
        val sundayMidnight = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 20, 0, 0, 1)
        }.timeInMillis

        val weekBefore = CycleResetHelper.currentWeekKey(saturdayNight)
        val weekAfter = CycleResetHelper.currentWeekKey(sundayMidnight)

        assertEquals("2026-12-13", weekBefore)
        assertEquals("2026-12-20", weekAfter)
        assertNotEquals(weekBefore, weekAfter)
    }

    @Test
    fun monthlyReset_switchesAtMonthBoundary() {
        val endOfDecember = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 31, 23, 59, 0)
        }.timeInMillis
        val startOfJanuary = Calendar.getInstance().apply {
            set(2027, Calendar.JANUARY, 1, 0, 0, 1)
        }.timeInMillis

        val decKey = CycleResetHelper.currentMonthKey(endOfDecember)
        val janKey = CycleResetHelper.currentMonthKey(startOfJanuary)

        assertEquals("2026-12", decKey)
        assertEquals("2027-01", janKey)
        assertNotEquals(decKey, janKey)
    }

    @Test
    fun moneyUiState_computesAllocatedRemainingAndOverAllocated() {
        val balanced = MoneyUiState(
            totalAmount = 2000.0,
            currencySymbol = "$",
            allocations = listOf(
                MoneyAllocationEntity(id = 1, category = "Rent", amount = 900.0),
                MoneyAllocationEntity(id = 2, category = "Savings", amount = 600.0)
            )
        )
        assertEquals(1500.0, balanced.allocatedTotal, 0.01)
        assertEquals(500.0, balanced.remainingAmount, 0.01)
        assertFalse(balanced.isOverAllocated)

        val over = balanced.copy(
            allocations = balanced.allocations + MoneyAllocationEntity(id = 3, category = "Travel", amount = 700.0)
        )
        assertEquals(2200.0, over.allocatedTotal, 0.01)
        assertEquals(-200.0, over.remainingAmount, 0.01)
        assertTrue(over.isOverAllocated)
    }

    @Test
    fun screenAllowanceMath_strictlyCapsUnlockTimeAndNeverInflatesFocus() {
        val tenMinutesSeconds = 10L * 60L // 600s
        val thirtyMinutesSeconds = 30L * 60L // 1800s

        // 1:1 Exact -> 10m focus unlocks 10m (600s), strictly NEVER 30m (1800s)
        val oneToOneGranted = ScreenAllowanceMath.computeGrantedUnlockSeconds(
            actualFocusedSeconds = tenMinutesSeconds,
            mode = ScreenExchangeMode.ONE_TO_ONE
        )
        assertEquals(tenMinutesSeconds, oneToOneGranted)
        assertNotEquals(thirtyMinutesSeconds, oneToOneGranted)
        assertTrue(oneToOneGranted <= tenMinutesSeconds)

        // 2:1 Strict -> 10m focus unlocks 5m (300s)
        val twoToOneGranted = ScreenAllowanceMath.computeGrantedUnlockSeconds(
            actualFocusedSeconds = tenMinutesSeconds,
            mode = ScreenExchangeMode.TWO_TO_ONE
        )
        assertEquals(5L * 60L, twoToOneGranted)
        assertTrue(twoToOneGranted <= tenMinutesSeconds)

        // Zero or negative focus grants 0s
        assertEquals(0L, ScreenAllowanceMath.computeGrantedUnlockSeconds(0L, ScreenExchangeMode.ONE_TO_ONE))
        assertEquals(0L, ScreenAllowanceMath.computeGrantedUnlockSeconds(-120L, ScreenExchangeMode.TWO_TO_ONE))
    }

    @Test
    fun excludedTasks_doNotMixWithFocusAndStudyTasks() {
        val studyTask = TaskEntity(id = 1, routineId = null, title = "Algorithms Study", xp = 100, excludeFromFocusCharts = false, isCompleted = true)
        val exerciseTask = TaskEntity(id = 2, routineId = null, title = "Exercise", xp = 150, excludeFromFocusCharts = true, isCompleted = true)
        val all = listOf(studyTask, exerciseTask)

        val focusOnly = all.filter { !it.excludeFromFocusCharts }
        val standaloneOnly = all.filter { it.excludeFromFocusCharts }

        assertEquals(1, focusOnly.size)
        assertEquals(100, focusOnly.sumOf { it.xp })
        assertEquals(1, standaloneOnly.size)
        assertEquals(150, standaloneOnly.sumOf { it.xp })
    }

    @Test
    fun screenAllowanceMath_oneToOne60MinutesAndStackedSpendCapping() {
        val sixtyMinutesSeconds = 60L * 60L // 3600s
        val earned = ScreenAllowanceMath.computeGrantedUnlockSeconds(
            actualFocusedSeconds = sixtyMinutesSeconds,
            mode = ScreenExchangeMode.ONE_TO_ONE
        )
        assertEquals(sixtyMinutesSeconds, earned)

        // Stacked 50m (3000s), user requests 10m (600s) -> spends 600s, leaving 2400s
        val fiftyMinutesSeconds = 50L * 60L
        val tenMinutesSeconds = 10L * 60L
        val spent = ScreenAllowanceMath.computeSpendableSeconds(
            requestedSeconds = tenMinutesSeconds,
            bankedVaultSeconds = fiftyMinutesSeconds
        )
        assertEquals(tenMinutesSeconds, spent)
        assertEquals(40L * 60L, fiftyMinutesSeconds - spent)

        // Requesting more than banked caps strictly to bankedVaultSeconds
        val overRequested = ScreenAllowanceMath.computeSpendableSeconds(
            requestedSeconds = 90L * 60L,
            bankedVaultSeconds = fiftyMinutesSeconds
        )
        assertEquals(fiftyMinutesSeconds, overRequested)
        assertEquals(0L, ScreenAllowanceMath.computeSpendableSeconds(600L, 0L))
        assertEquals(0L, ScreenAllowanceMath.computeSpendableSeconds(-60L, fiftyMinutesSeconds))
    }

    @Test
    fun whiteNoisePlayer_generatesValidSeamlessAudioBuffers() {
        val whiteBuffer = com.example.data.WhiteNoisePlayer.buildSeamlessLoopBuffer(
            sampleRate = 22050,
            profile = com.example.data.WhiteNoiseProfile.SOFT_WHITE,
            seconds = 1
        )
        val brownBuffer = com.example.data.WhiteNoisePlayer.buildSeamlessLoopBuffer(
            sampleRate = 22050,
            profile = com.example.data.WhiteNoiseProfile.DEEP_BROWN,
            seconds = 1
        )
        assertEquals(22050, whiteBuffer.size)
        assertEquals(22050, brownBuffer.size)
        assertTrue(whiteBuffer.any { it.toInt() != 0 })
        assertTrue(brownBuffer.any { it.toInt() != 0 })
    }

    @Test
    fun screenAllowanceMath_customRatiosComputeExactRewards() {
        val fiftyMinutesSeconds = 50L * 60L
        // Custom 50:10 ratio -> 50m focus earns 10m (600s)
        assertEquals(
            10L * 60L,
            ScreenAllowanceMath.computeGrantedUnlockSeconds(
                actualFocusedSeconds = fiftyMinutesSeconds,
                focusUnits = 50,
                appUnits = 10
            )
        )
        // 5:1 preset -> 50m focus earns 10m (600s)
        assertEquals(
            10L * 60L,
            ScreenAllowanceMath.computeGrantedUnlockSeconds(
                actualFocusedSeconds = fiftyMinutesSeconds,
                mode = ScreenExchangeMode.FIVE_TO_ONE
            )
        )
        // 3:1 preset -> 60m focus earns 20m (1200s)
        assertEquals(
            20L * 60L,
            ScreenAllowanceMath.computeGrantedUnlockSeconds(
                actualFocusedSeconds = 60L * 60L,
                mode = ScreenExchangeMode.THREE_TO_ONE
            )
        )
    }
}
