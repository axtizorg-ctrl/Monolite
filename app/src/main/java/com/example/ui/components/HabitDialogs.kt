package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.example.data.CycleResetHelper
import com.example.data.HabitEntity
import com.example.data.HabitScheduleEngine
import com.example.data.HabitScheduleType
import com.example.data.HabitType
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.MutedAsh
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.PureLumen
import com.example.ui.theme.SilverText
import kotlin.math.roundToLong

@Composable
private fun habitFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = PureLumen,
    unfocusedTextColor = PureLumen,
    focusedBorderColor = PureLumen,
    unfocusedBorderColor = ObsidianBorder,
    focusedLabelColor = PureLumen,
    unfocusedLabelColor = SilverText,
    cursorColor = PureLumen,
    focusedContainerColor = ObsidianVoid,
    unfocusedContainerColor = ObsidianVoid
)

@Composable
fun HabitEditorDialog(
    existingHabit: HabitEntity? = null,
    onDismiss: () -> Unit,
    onConfirm: (
        title: String,
        description: String,
        habitType: HabitType,
        expectedValue: Double,
        unitLabel: String,
        maxXp: Int,
        scheduleType: HabitScheduleType,
        weekdaysMask: Int,
        intervalDays: Int,
        startDateKey: String,
        endDateKey: String?
    ) -> Unit
) {
    val isEditing = existingHabit != null
    val draftKey = existingHabit?.id ?: -1L
    val initialType = if (existingHabit?.habitType == HabitType.TIME.storageValue) HabitType.TIME else HabitType.QUANTITY

    var title by rememberSaveable(draftKey) { mutableStateOf(existingHabit?.title ?: "") }
    var description by rememberSaveable(draftKey) { mutableStateOf(existingHabit?.description ?: "") }
    var habitType by rememberSaveable(draftKey) { mutableStateOf(initialType) }

    // Quantity target
    var expectedQtyText by rememberSaveable(draftKey) {
        mutableStateOf(
            if (initialType == HabitType.QUANTITY) {
                val v = existingHabit?.expectedValue ?: 20.0
                val rounded = v.roundToLong()
                if (kotlin.math.abs(v - rounded) < 1e-4) rounded.toString() else v.toString()
            } else {
                "20"
            }
        )
    }
    var unitLabel by rememberSaveable(draftKey) { mutableStateOf(existingHabit?.unitLabel?.takeIf { it != "sec" } ?: "pages") }

    // Time target (hours, minutes & exact seconds -> stored in seconds)
    val initialTotalSec = if (initialType == HabitType.TIME) {
        (existingHabit?.expectedValue?.roundToLong() ?: 1800L).coerceAtLeast(1L)
    } else {
        1800L
    }
    val initialHrs = initialTotalSec / 3600L
    val initialMins = (initialTotalSec % 3600L) / 60L
    val initialSecs = initialTotalSec % 60L
    var hoursText by rememberSaveable(draftKey) { mutableStateOf(initialHrs.toString()) }
    var minutesText by rememberSaveable(draftKey) { mutableStateOf(initialMins.toString()) }
    var secondsText by rememberSaveable(draftKey) { mutableStateOf(initialSecs.toString()) }
    val showSecondsField = isEditing && initialSecs > 0L

    var maxXpText by rememberSaveable(draftKey) { mutableStateOf((existingHabit?.maxXp ?: 50).toString()) }
    var scheduleType by rememberSaveable(draftKey) {
        mutableStateOf(
            when (existingHabit?.scheduleType) {
                HabitScheduleType.WEEKDAYS.storageValue -> HabitScheduleType.WEEKDAYS
                HabitScheduleType.INTERVAL.storageValue -> HabitScheduleType.INTERVAL
                else -> HabitScheduleType.DAILY
            }
        )
    }
    var weekdaysMask by rememberSaveable(draftKey) { mutableIntStateOf(existingHabit?.weekdaysMask ?: 127) }
    var intervalDaysText by rememberSaveable(draftKey) { mutableStateOf((existingHabit?.intervalDays ?: 2).toString()) }
    var startDateKey by rememberSaveable(draftKey) {
        mutableStateOf(
            existingHabit?.startDateKey ?: CycleResetHelper.currentDayKey(com.example.data.SystemMonoliteClock.nowMillis())
        )
    }
    var endDateKey by rememberSaveable(draftKey) { mutableStateOf(existingHabit?.endDateKey ?: "") }

    val parsedExpected: Double? = if (habitType == HabitType.QUANTITY) {
        expectedQtyText.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }
    } else {
        val hrs = if (hoursText.isBlank()) 0L else hoursText.toLongOrNull()?.takeIf { it >= 0L }
        val mins = if (minutesText.isBlank()) 0L else minutesText.toLongOrNull()?.takeIf { it >= 0L }
        val secs = if (!showSecondsField || secondsText.isBlank()) 0L else secondsText.toLongOrNull()?.takeIf { it in 0L..59L }
        if (hrs != null && mins != null && secs != null) {
            val totalSec = hrs * 3600L + mins * 60L + secs
            if (totalSec > 0L) totalSec.toDouble() else null
        } else null
    }
    val parsedMaxXp = maxXpText.toIntOrNull()?.takeIf { it in 1..10_000 }
    val parsedInterval = intervalDaysText.toIntOrNull()?.takeIf { it in 1..365 }
    val intervalValid = scheduleType != HabitScheduleType.INTERVAL || parsedInterval != null
    val startValid = HabitScheduleEngine.toDayNumber(startDateKey.trim()) != null
    val cleanEnd = endDateKey.trim().takeIf { it.isNotEmpty() }
    val endValid = if (cleanEnd == null) {
        true
    } else {
        val sDay = HabitScheduleEngine.toDayNumber(startDateKey.trim())
        val eDay = HabitScheduleEngine.toDayNumber(cleanEnd)
        sDay != null && eDay != null && eDay >= sDay
    }
    val weekdayValid = scheduleType != HabitScheduleType.WEEKDAYS || (weekdaysMask and 127) != 0
    val isFormValid = title.isNotBlank() &&
        parsedExpected != null &&
        parsedMaxXp != null &&
        intervalValid &&
        startValid &&
        endValid &&
        weekdayValid

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier
            .padding(horizontal = 20.dp)
            .widthIn(max = 500.dp),
        containerColor = ObsidianCard,
        titleContentColor = PureLumen,
        textContentColor = SilverText,
        shape = RoundedCornerShape(24.dp),
        title = {
            Column {
                Text(
                    text = if (isEditing) "Edit Habit (Forward-Only)" else "Create Habit",
                    style = MaterialTheme.typography.titleLarge
                )
                if (isEditing) {
                    Text(
                        text = "Updates apply from today onward. Past historical logs remain untouched.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MutedAsh
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Habit Name") },
                    placeholder = { Text("e.g. Read 20 pages, Strength Training") },
                    singleLine = true,
                    colors = habitFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("habit_title_input")
                )

                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Notes / Purpose (Optional)") },
                    placeholder = { Text("Why this habit matters") },
                    singleLine = true,
                    colors = habitFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                // Habit Type selector (Quantity vs Time)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = if (isEditing) "HABIT TYPE (LOCKED)" else "HABIT TYPE",
                        style = MaterialTheme.typography.labelSmall,
                        color = MutedAsh
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HabitType.entries.forEach { t ->
                            val selected = habitType == t
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("habit_type_${t.name.lowercase()}")
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (selected) PureLumen else ObsidianElevated)
                                    .border(1.dp, if (selected) PureLumen else ObsidianBorder, RoundedCornerShape(12.dp))
                                    .clickable(enabled = !isEditing) { habitType = t }
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (t == HabitType.QUANTITY) "Quantity Target" else "Timed Habit",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) ObsidianVoid else if (isEditing) MutedAsh else PureLumen
                                )
                            }
                        }
                    }
                }

                if (habitType == HabitType.QUANTITY) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = expectedQtyText,
                            onValueChange = { input ->
                                expectedQtyText = sanitizeDecimalInput(input, maxLen = 8)
                            },
                            label = { Text("Daily Target") },
                            placeholder = { Text("20") },
                            isError = expectedQtyText.isNotEmpty() && parsedExpected == null,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            colors = habitFieldColors(),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("habit_expected_qty_input")
                        )
                        OutlinedTextField(
                            value = unitLabel,
                            onValueChange = { unitLabel = it.take(18) },
                            label = { Text("Unit") },
                            placeholder = { Text("pages / ml / reps") },
                            singleLine = true,
                            colors = habitFieldColors(),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("habit_unit_input")
                        )
                    }
                    if (expectedQtyText.isNotEmpty() && parsedExpected == null) {
                        Text(
                            text = "Enter a valid number greater than 0.",
                            style = MaterialTheme.typography.labelSmall,
                            color = PureLumen
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = hoursText,
                            onValueChange = { hoursText = it.filter(Char::isDigit).take(2) },
                            label = { Text("Hours") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            colors = habitFieldColors(),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("habit_target_hours_input")
                        )
                        OutlinedTextField(
                            value = minutesText,
                            onValueChange = { minutesText = it.filter(Char::isDigit).take(3) },
                            label = { Text("Minutes") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            colors = habitFieldColors(),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("habit_target_minutes_input")
                        )
                        if (showSecondsField) {
                            OutlinedTextField(
                                value = secondsText,
                                onValueChange = { secondsText = it.filter(Char::isDigit).take(2) },
                                label = { Text("Sec") },
                                isError = secondsText.isNotEmpty() && (secondsText.toLongOrNull() !in 0L..59L),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                colors = habitFieldColors(),
                                modifier = Modifier
                                    .weight(0.8f)
                                    .testTag("habit_target_seconds_input")
                            )
                        }
                    }
                    if (parsedExpected == null) {
                        Text(
                            text = if (showSecondsField && secondsText.isNotEmpty() && (secondsText.toLongOrNull() !in 0L..59L)) {
                                "Seconds must be between 0 and 59."
                            } else {
                                "Set a target duration greater than 0."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = PureLumen
                        )
                    }
                }

                // Separate Habit XP
                OutlinedTextField(
                    value = maxXpText,
                    onValueChange = { maxXpText = it.filter(Char::isDigit).take(5) },
                    label = { Text("Max Daily Habit XP (Separate from Bottle)") },
                    isError = maxXpText.isNotEmpty() && parsedMaxXp == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    colors = habitFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("habit_max_xp_input")
                )
                if (maxXpText.isNotEmpty() && parsedMaxXp == null) {
                    Text(
                        text = "Max Daily Habit XP must be between 1 and 10,000.",
                        style = MaterialTheme.typography.labelSmall,
                        color = PureLumen
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(25, 50, 100, 150).forEach { preset ->
                        val selected = parsedMaxXp == preset
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) PureLumen else ObsidianElevated)
                                .border(1.dp, if (selected) PureLumen else ObsidianBorder, RoundedCornerShape(10.dp))
                                .clickable { maxXpText = preset.toString() }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "+$preset",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) ObsidianVoid else PureLumen
                            )
                        }
                    }
                }

                // Schedule picker
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "REPEAT SCHEDULE",
                        style = MaterialTheme.typography.labelSmall,
                        color = MutedAsh
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        HabitScheduleType.entries.forEach { st ->
                            val selected = scheduleType == st
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("habit_schedule_${st.name.lowercase()}")
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (selected) PureLumen else ObsidianElevated)
                                    .border(1.dp, if (selected) PureLumen else ObsidianBorder, RoundedCornerShape(12.dp))
                                    .clickable { scheduleType = st }
                                    .padding(horizontal = 4.dp, vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = st.displayLabel,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                    color = if (selected) ObsidianVoid else PureLumen,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    if (scheduleType == HabitScheduleType.WEEKDAYS) {
                        val dayNames = listOf("M", "T", "W", "T", "F", "S", "S")
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            dayNames.forEachIndexed { idx, label ->
                                val active = (weekdaysMask and (1 shl idx)) != 0
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("habit_weekday_$idx")
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (active) PureLumen else ObsidianElevated)
                                        .border(1.dp, if (active) PureLumen else ObsidianBorder, RoundedCornerShape(10.dp))
                                        .clickable {
                                            weekdaysMask = weekdaysMask xor (1 shl idx)
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (active) ObsidianVoid else SilverText
                                    )
                                }
                            }
                        }
                        if ((weekdaysMask and 127) == 0) {
                            Text(
                                text = "Select at least one weekday.",
                                style = MaterialTheme.typography.labelSmall,
                                color = PureLumen
                            )
                        }
                    }

                    if (scheduleType == HabitScheduleType.INTERVAL) {
                        OutlinedTextField(
                            value = intervalDaysText,
                            onValueChange = { intervalDaysText = it.filter(Char::isDigit).take(3) },
                            label = { Text("Repeat every N days (1–365)") },
                            isError = !intervalValid,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            colors = habitFieldColors(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("habit_interval_days_input")
                        )
                        if (!intervalValid) {
                            Text(
                                text = "Interval must be between 1 and 365 days.",
                                style = MaterialTheme.typography.labelSmall,
                                color = PureLumen
                            )
                        }
                    }
                }

                // Start Date & Optional End Date
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = startDateKey,
                        onValueChange = { startDateKey = it.take(10) },
                        label = { Text("Start (YYYY-MM-DD)") },
                        isError = !startValid,
                        singleLine = true,
                        colors = habitFieldColors(),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("habit_start_date_input")
                    )
                    OutlinedTextField(
                        value = endDateKey,
                        onValueChange = { endDateKey = it.take(10) },
                        label = { Text("End (Optional)") },
                        placeholder = { Text("YYYY-MM-DD") },
                        isError = !endValid,
                        singleLine = true,
                        colors = habitFieldColors(),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("habit_end_date_input")
                    )
                }
                if (!startValid || !endValid) {
                    Text(
                        text = if (!startValid) {
                            "Start date must use YYYY-MM-DD format."
                        } else {
                            "End date must use YYYY-MM-DD format and be on or after start date."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = PureLumen
                    )
                }
            }
        },
        confirmButton = {
            MonolitePillButton(
                text = if (isEditing) "Save Changes" else "Create Habit",
                filled = isFormValid,
                enabled = isFormValid,
                onClick = {
                    val safeInterval = parsedInterval ?: 1
                    if (isFormValid) {
                        onConfirm(
                            title.trim(),
                            description.trim(),
                            habitType,
                            parsedExpected,
                            unitLabel.trim().ifBlank { "units" },
                            parsedMaxXp,
                            scheduleType,
                            weekdaysMask,
                            safeInterval,
                            startDateKey.trim(),
                            cleanEnd
                        )
                    }
                },
                modifier = Modifier.testTag("confirm_habit_button")
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = SilverText)
            }
        }
    )
}

@Composable
fun LogQuantityHabitDialog(
    habitTitle: String,
    currentTotal: Double,
    targetValue: Double,
    unitLabel: String,
    onDismiss: () -> Unit,
    onAddDelta: (Double) -> Unit,
    onSetExactTotal: (Double) -> Unit
) {
    var inputAmount by rememberSaveable(habitTitle) { mutableStateOf("5") }
    var replaceMode by rememberSaveable(habitTitle) { mutableStateOf(false) }
    val parsed = inputAmount.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
    val isValid = parsed != null && (replaceMode || parsed > 0.0)

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier
            .padding(horizontal = 20.dp)
            .widthIn(max = 460.dp),
        containerColor = ObsidianCard,
        titleContentColor = PureLumen,
        textContentColor = SilverText,
        shape = RoundedCornerShape(24.dp),
        title = {
            Text(text = "Log $habitTitle", style = MaterialTheme.typography.titleLarge)
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Today: ${HabitScheduleEngine.formatValueWithUnit(currentTotal, HabitType.QUANTITY.storageValue, unitLabel)} / ${HabitScheduleEngine.formatValueWithUnit(targetValue, HabitType.QUANTITY.storageValue, unitLabel)}",
                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFontFamily),
                    color = PureLumen
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(false to "Add Progress", true to "Set Exact Total").forEach { (isReplace, label) ->
                        val selected = replaceMode == isReplace
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) PureLumen else ObsidianElevated)
                                .border(1.dp, if (selected) PureLumen else ObsidianBorder, RoundedCornerShape(10.dp))
                                .clickable {
                                    replaceMode = isReplace
                                    if (isReplace) {
                                        val rounded = currentTotal.roundToLong()
                                        inputAmount = if (kotlin.math.abs(currentTotal - rounded) < 1e-4) {
                                            rounded.toString()
                                        } else currentTotal.toString()
                                    } else {
                                        inputAmount = "5"
                                    }
                                }
                                .padding(horizontal = 4.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) ObsidianVoid else PureLumen,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = inputAmount,
                    onValueChange = { raw ->
                        inputAmount = sanitizeDecimalInput(raw, maxLen = 8)
                    },
                    label = { Text(if (replaceMode) "New Total ($unitLabel)" else "Add ($unitLabel)") },
                    isError = inputAmount.isNotEmpty() && !isValid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    colors = habitFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("habit_log_amount_input")
                )
                if (inputAmount.isNotEmpty() && !isValid) {
                    Text(
                        text = if (replaceMode) "Enter a valid number of 0 or more." else "Enter a valid number greater than 0.",
                        style = MaterialTheme.typography.labelSmall,
                        color = PureLumen
                    )
                }

                if (!replaceMode) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(1, 5, 10, 25).forEach { q ->
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(ObsidianElevated)
                                    .border(1.dp, ObsidianBorder, RoundedCornerShape(10.dp))
                                    .clickable { inputAmount = q.toString() }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("+$q", style = MaterialTheme.typography.labelMedium, color = PureLumen)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            MonolitePillButton(
                text = if (replaceMode) "Set Total" else "Log +",
                filled = isValid,
                enabled = isValid,
                onClick = {
                    if (isValid) {
                        if (replaceMode) onSetExactTotal(parsed) else onAddDelta(parsed)
                    }
                },
                modifier = Modifier.testTag("confirm_habit_log_button")
            )
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Cancel", color = SilverText)
            }
        }
    )
}

@Composable
fun LogManualDurationDialog(
    habitTitle: String,
    onDismiss: () -> Unit,
    onConfirmSeconds: (Long) -> Unit
) {
    var hrsText by rememberSaveable(habitTitle) { mutableStateOf("0") }
    var minsText by rememberSaveable(habitTitle) { mutableStateOf("15") }
    val hrs = hrsText.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
    val mins = minsText.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
    val totalSeconds = hrs * 3600L + mins * 60L

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier
            .padding(horizontal = 20.dp)
            .widthIn(max = 460.dp),
        containerColor = ObsidianCard,
        titleContentColor = PureLumen,
        textContentColor = SilverText,
        shape = RoundedCornerShape(24.dp),
        title = { Text("Add Manual Time", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Log completed session duration for $habitTitle.",
                    style = MaterialTheme.typography.bodySmall,
                    color = SilverText
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = hrsText,
                        onValueChange = { hrsText = it.filter(Char::isDigit).take(2) },
                        label = { Text("Hours") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        colors = habitFieldColors(),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = minsText,
                        onValueChange = { minsText = it.filter(Char::isDigit).take(3) },
                        label = { Text("Minutes") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        colors = habitFieldColors(),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("habit_manual_minutes_input")
                    )
                }
            }
        },
        confirmButton = {
            MonolitePillButton(
                text = "Log Time",
                filled = totalSeconds > 0L,
                enabled = totalSeconds > 0L,
                onClick = {
                    if (totalSeconds > 0L) onConfirmSeconds(totalSeconds)
                },
                modifier = Modifier.testTag("confirm_habit_manual_time_button")
            )
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Cancel", color = SilverText)
            }
        }
    )
}

@Composable
fun ConfirmHabitDeleteDialog(
    habitTitle: String,
    onDismiss: () -> Unit,
    onArchiveInstead: () -> Unit,
    onConfirmDeletePreserveHistory: () -> Unit
) {
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 20.dp)
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .clip(RoundedCornerShape(24.dp))
                .background(ObsidianCard)
                .border(1.dp, ObsidianBorder, RoundedCornerShape(24.dp))
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Delete \"$habitTitle\"?",
                style = MaterialTheme.typography.titleLarge,
                color = PureLumen
            )
            Text(
                text = "Your historical occurrences, earned Habit XP, and logged sessions will be preserved safely in your history ledger. Or you can archive it to keep viewing its analytics anytime.",
                style = MaterialTheme.typography.bodyMedium,
                color = SilverText
            )
            Spacer(modifier = Modifier.height(4.dp))
            MonolitePillButton(
                text = "Delete (Keep History)",
                filled = true,
                onClick = onConfirmDeletePreserveHistory,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("confirm_delete_habit_button")
            )
            MonolitePillButton(
                text = "Archive Instead",
                filled = false,
                onClick = onArchiveInstead,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("habit_delete_archive_instead_button")
            )
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                Text("Cancel", color = SilverText)
            }
        }
    }
}

internal fun sanitizeDecimalInput(raw: String, maxLen: Int = 8): String {
    val sb = StringBuilder()
    var seenDot = false
    for (ch in raw) {
        when {
            ch.isDigit() -> sb.append(ch)
            ch == '.' && !seenDot -> {
                seenDot = true
                sb.append(ch)
            }
        }
        if (sb.length >= maxLen) break
    }
    return sb.toString()
}
