package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.example.data.RoutineEntity
import com.example.data.RoutineFolderEntity
import com.example.data.RoutineScheduleHelper
import com.example.data.TaskEntity
import com.example.ui.XpBottleState
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.MutedAsh
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.PureLumen
import com.example.ui.theme.SilverText
import java.util.Calendar
import java.util.Locale

@Composable
private fun monoliteFieldColors() = OutlinedTextFieldDefaults.colors(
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WeekdaySchedulePicker(
    weekdaysMask: Int,
    onMaskChange: (Int) -> Unit,
    label: String = "Appears On Days"
) {
    val cleanMask = weekdaysMask and RoutineScheduleHelper.EVERY_DAY_MASK
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = SilverText
            )
            Text(
                text = RoutineScheduleHelper.formatDaysSummary(cleanMask),
                style = MaterialTheme.typography.labelSmall,
                color = MutedAsh
            )
        }

        // Quick schedule presets
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                RoutineScheduleHelper.EVERY_DAY_MASK to "Every day",
                31 to "Weekdays",
                96 to "Weekends"
            ).forEach { (presetMask, presetLabel) ->
                val selected = cleanMask == presetMask
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected) PureLumen else ObsidianElevated)
                        .border(1.dp, if (selected) PureLumen else ObsidianBorder, RoundedCornerShape(10.dp))
                        .clickable { onMaskChange(presetMask) }
                        .padding(horizontal = 6.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = presetLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) ObsidianVoid else SilverText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Individual Mon..Sun chips (accessible 48.dp touch target)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            RoutineScheduleHelper.SINGLE_CHAR_DAY_LABELS.forEachIndexed { idx, dayChar ->
                val bit = 1 shl idx
                val active = (cleanMask and bit) != 0
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .heightIn(min = 48.dp)
                        .testTag("schedule_day_chip_$idx")
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (active) PureLumen else ObsidianElevated)
                        .border(1.dp, if (active) PureLumen else ObsidianBorder, RoundedCornerShape(10.dp))
                        .clickable {
                            val next = if (active) cleanMask and bit.inv() else cleanMask or bit
                            // Prevent leaving zero days accidentally unless user explicitly wants none; keep >= 1 day or allow toggling cleanly
                            onMaskChange(if (next == 0) bit else next)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = dayChar,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (active) ObsidianVoid else SilverText
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RoutineEditorDialog(
    existingRoutine: RoutineEntity? = null,
    folders: List<RoutineFolderEntity> = emptyList(),
    initialFolderId: Long? = existingRoutine?.folderId,
    onCreateFolderInline: ((name: String, weekdaysMask: Int) -> Unit)? = null,
    onDismiss: () -> Unit,
    onConfirm: (title: String, subtitle: String, artKey: String, folderId: Long?, weekdaysMask: Int) -> Unit
) {
    var title by remember { mutableStateOf(existingRoutine?.title ?: "") }
    var subtitle by remember { mutableStateOf(existingRoutine?.subtitle ?: "") }
    var artKey by remember { mutableStateOf(existingRoutine?.defaultArtKey ?: "mountain") }
    var selectedFolderId by remember { mutableStateOf<Long?>(initialFolderId) }
    var weekdaysMask by remember {
        mutableIntStateOf(existingRoutine?.weekdaysMask ?: RoutineScheduleHelper.EVERY_DAY_MASK)
    }
    var showQuickFolderDialog by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier
            .padding(horizontal = 24.dp)
            .widthIn(max = 460.dp),
        containerColor = ObsidianCard,
        titleContentColor = PureLumen,
        textContentColor = SilverText,
        shape = RoundedCornerShape(24.dp),
        title = {
            Text(
                text = if (existingRoutine == null) "Create Routine" else "Edit Routine",
                style = MaterialTheme.typography.titleLarge
            )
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
                    label = { Text("Routine Name") },
                    placeholder = { Text("e.g. Night Protocol") },
                    singleLine = true,
                    colors = monoliteFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("routine_title_input")
                )
                OutlinedTextField(
                    value = subtitle,
                    onValueChange = { subtitle = it },
                    label = { Text("Focus Note (Optional)") },
                    placeholder = { Text("e.g. 21:00 • Recovery & Prep") },
                    singleLine = true,
                    colors = monoliteFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("routine_subtitle_input")
                )

                // Folder selector
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Folder",
                            style = MaterialTheme.typography.labelMedium,
                            color = SilverText
                        )
                        if (onCreateFolderInline != null) {
                            TextButton(
                                onClick = { showQuickFolderDialog = true },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Add,
                                    contentDescription = null,
                                    tint = PureLumen,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("New Folder", color = PureLumen, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val unscheduledSelected = selectedFolderId == null
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .heightIn(min = 48.dp)
                                .testTag("folder_chip_none")
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (unscheduledSelected) PureLumen else ObsidianElevated)
                                .border(1.dp, if (unscheduledSelected) PureLumen else ObsidianBorder, RoundedCornerShape(12.dp))
                                .clickable { selectedFolderId = null }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Unscheduled",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (unscheduledSelected) ObsidianVoid else SilverText
                            )
                        }

                        folders.forEach { folder ->
                            val isSelected = selectedFolderId == folder.id
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .heightIn(min = 48.dp)
                                    .testTag("folder_chip_${folder.id}")
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isSelected) PureLumen else ObsidianElevated)
                                    .border(1.dp, if (isSelected) PureLumen else ObsidianBorder, RoundedCornerShape(12.dp))
                                    .clickable { selectedFolderId = folder.id }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = folder.name,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isSelected) ObsidianVoid else PureLumen,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                // Weekday scheduling selector
                WeekdaySchedulePicker(
                    weekdaysMask = weekdaysMask,
                    onMaskChange = { weekdaysMask = it },
                    label = "Routine Schedule Days"
                )

                if (existingRoutine == null) {
                    Text(
                        text = "Default Monochrome Cover (you can upload any photo later)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MutedAsh
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        listOf("mountain" to "Alpine Peak", "monolith" to "Monolith").forEach { (key, label) ->
                            val selected = artKey == key
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (selected) PureLumen else ObsidianElevated)
                                    .border(1.dp, if (selected) PureLumen else ObsidianBorder, RoundedCornerShape(12.dp))
                                    .clickable { artKey = key }
                                    .padding(vertical = 10.dp, horizontal = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) ObsidianVoid else PureLumen
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            MonolitePillButton(
                text = if (existingRoutine == null) "Create" else "Save",
                filled = true,
                onClick = {
                    if (title.isNotBlank()) {
                        onConfirm(
                            title.trim(),
                            subtitle.trim(),
                            artKey,
                            selectedFolderId,
                            weekdaysMask
                        )
                    }
                },
                modifier = Modifier.testTag("confirm_routine_button")
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = SilverText)
            }
        }
    )

    if (showQuickFolderDialog && onCreateFolderInline != null) {
        RoutineFolderEditorDialog(
            onDismiss = { showQuickFolderDialog = false },
            onConfirm = { name, mask ->
                onCreateFolderInline(name, mask)
                showQuickFolderDialog = false
            }
        )
    }
}

@Composable
fun RoutineFolderEditorDialog(
    existingFolder: RoutineFolderEntity? = null,
    onDismiss: () -> Unit,
    onConfirm: (name: String, weekdaysMask: Int) -> Unit,
    onDelete: (() -> Unit)? = null
) {
    var name by remember { mutableStateOf(existingFolder?.name ?: "") }
    var weekdaysMask by remember {
        mutableIntStateOf(existingFolder?.weekdaysMask ?: RoutineScheduleHelper.EVERY_DAY_MASK)
    }
    var confirmDelete by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier
            .padding(horizontal = 24.dp)
            .widthIn(max = 460.dp),
        containerColor = ObsidianCard,
        titleContentColor = PureLumen,
        textContentColor = SilverText,
        shape = RoundedCornerShape(24.dp),
        title = {
            Text(
                text = if (existingFolder == null) "New Routine Folder" else "Edit Folder",
                style = MaterialTheme.typography.titleLarge
            )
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
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Folder Name") },
                    placeholder = { Text("e.g. Morning, Training, Study") },
                    singleLine = true,
                    colors = monoliteFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("folder_name_input")
                )

                WeekdaySchedulePicker(
                    weekdaysMask = weekdaysMask,
                    onMaskChange = { weekdaysMask = it },
                    label = "Folder Appears On Days"
                )

                Text(
                    text = "On days outside this schedule, routines inside this folder stay hidden on the Today tab and remain visible under All Routines.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MutedAsh
                )

                if (existingFolder != null && onDelete != null) {
                    if (!confirmDelete) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(ObsidianElevated)
                                .border(1.dp, ObsidianBorder, RoundedCornerShape(12.dp))
                                .clickable { confirmDelete = true }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = null,
                                tint = SilverText,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Delete Folder (Keep Routines)",
                                style = MaterialTheme.typography.labelMedium,
                                color = SilverText
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            MonolitePillButton(
                                text = "Cancel",
                                onClick = { confirmDelete = false },
                                modifier = Modifier.weight(1f)
                            )
                            MonolitePillButton(
                                text = "Remove Folder",
                                filled = true,
                                onClick = {
                                    onDelete()
                                    onDismiss()
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("confirm_delete_folder_button")
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            MonolitePillButton(
                text = if (existingFolder == null) "Create Folder" else "Save Folder",
                filled = name.isNotBlank(),
                onClick = {
                    if (name.isNotBlank()) {
                        onConfirm(name.trim(), weekdaysMask)
                    }
                },
                modifier = Modifier.testTag("confirm_folder_button")
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = SilverText)
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskEditorDialog(
    existingTask: TaskEntity? = null,
    showScheduledTime: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (title: String, xp: Int, scheduledTime: String) -> Unit
) {
    var title by remember { mutableStateOf(existingTask?.title ?: "") }
    var xpText by remember { mutableStateOf((existingTask?.xp ?: 25).toString()) }
    var scheduledTime by remember { mutableStateOf(existingTask?.scheduledTime ?: "") }
    var showTimePickerDialog by remember { mutableStateOf(false) }
    val parsedXp = xpText.toIntOrNull() ?: 0
    val isValid = title.isNotBlank() && parsedXp > 0

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier
            .padding(horizontal = 24.dp)
            .widthIn(max = 460.dp),
        containerColor = ObsidianCard,
        titleContentColor = PureLumen,
        textContentColor = SilverText,
        shape = RoundedCornerShape(24.dp),
        title = {
            Text(
                text = if (existingTask == null) "Add Task" else "Edit Task",
                style = MaterialTheme.typography.titleLarge
            )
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
                    label = { Text("Task Name") },
                    placeholder = { Text("e.g. 45-Min Focus Sprint") },
                    singleLine = true,
                    colors = monoliteFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("task_title_input")
                )
                OutlinedTextField(
                    value = xpText,
                    onValueChange = { input ->
                        if (input.length <= 5 && input.all { it.isDigit() }) {
                            xpText = input
                        }
                    },
                    label = { Text("Task XP Weight") },
                    placeholder = { Text("e.g. 50") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    colors = monoliteFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("task_xp_input")
                )
                Text(
                    text = "Quick XP presets (total XP divides into 100% of ring):",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MutedAsh
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(10, 25, 50, 100).forEach { preset ->
                        val selected = parsedXp == preset
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) PureLumen else ObsidianElevated)
                                .border(1.dp, if (selected) PureLumen else ObsidianBorder, RoundedCornerShape(10.dp))
                                .clickable { xpText = preset.toString() }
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

                if (showScheduledTime) {
                    OutlinedTextField(
                        value = scheduledTime,
                        onValueChange = { scheduledTime = it },
                        label = { Text("Time (e.g. 06:30 AM)") },
                        placeholder = { Text("Tap Pick Time or enter time") },
                        singleLine = true,
                        colors = monoliteFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("task_time_input")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(10.dp))
                                .background(ObsidianElevated)
                                .border(1.dp, ObsidianBorder, RoundedCornerShape(10.dp))
                                .clickable { showTimePickerDialog = true }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Pick Time",
                                style = MaterialTheme.typography.labelMedium,
                                color = PureLumen
                            )
                        }
                        if (scheduledTime.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(ObsidianElevated)
                                    .border(1.dp, ObsidianBorder, RoundedCornerShape(10.dp))
                                    .clickable { scheduledTime = "" }
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Clear",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = SilverText
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            MonolitePillButton(
                text = if (existingTask == null) "Add Task" else "Save",
                filled = isValid,
                onClick = {
                    if (isValid) {
                        onConfirm(title.trim(), parsedXp, scheduledTime.trim())
                    }
                },
                modifier = Modifier.testTag("confirm_task_button")
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = SilverText)
            }
        }
    )

    if (showTimePickerDialog) {
        val cal = remember { Calendar.getInstance() }
        val timePickerState = rememberTimePickerState(
            initialHour = cal.get(Calendar.HOUR_OF_DAY),
            initialMinute = cal.get(Calendar.MINUTE),
            is24Hour = false
        )
        AlertDialog(
            onDismissRequest = { showTimePickerDialog = false },
            containerColor = ObsidianCard,
            titleContentColor = PureLumen,
            textContentColor = SilverText,
            shape = RoundedCornerShape(24.dp),
            title = {
                Text("Select Time", style = MaterialTheme.typography.titleLarge)
            },
            text = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    contentAlignment = Alignment.Center
                ) {
                    TimePicker(
                        state = timePickerState,
                        colors = TimePickerDefaults.colors(
                            clockDialColor = ObsidianElevated,
                            selectorColor = PureLumen,
                            containerColor = ObsidianCard,
                            clockDialSelectedContentColor = ObsidianVoid,
                            clockDialUnselectedContentColor = PureLumen,
                            periodSelectorBorderColor = ObsidianBorder,
                            periodSelectorSelectedContainerColor = PureLumen,
                            periodSelectorUnselectedContainerColor = ObsidianVoid,
                            periodSelectorSelectedContentColor = ObsidianVoid,
                            periodSelectorUnselectedContentColor = SilverText,
                            timeSelectorSelectedContainerColor = PureLumen,
                            timeSelectorUnselectedContainerColor = ObsidianElevated,
                            timeSelectorSelectedContentColor = ObsidianVoid,
                            timeSelectorUnselectedContentColor = PureLumen
                        )
                    )
                }
            },
            confirmButton = {
                MonolitePillButton(
                    text = "Set Time",
                    filled = true,
                    onClick = {
                        val hourOfDay = timePickerState.hour
                        val minute = timePickerState.minute
                        val amPm = if (hourOfDay >= 12) "PM" else "AM"
                        val h12 = when {
                            hourOfDay == 0 -> 12
                            hourOfDay > 12 -> hourOfDay - 12
                            else -> hourOfDay
                        }
                        scheduledTime = String.format(Locale.US, "%02d:%02d %s", h12, minute, amPm)
                        showTimePickerDialog = false
                    }
                )
            },
            dismissButton = {
                TextButton(onClick = { showTimePickerDialog = false }) {
                    Text("Cancel", color = SilverText)
                }
            }
        )
    }
}

@Composable
fun EvaluateDayDialog(
    dateKey: String,
    bottle: XpBottleState,
    onDismiss: () -> Unit,
    onConfirm: (note: String, resetCheckboxes: Boolean) -> Unit
) {
    var note by remember { mutableStateOf("") }
    var resetAfter by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier
            .padding(horizontal = 24.dp)
            .widthIn(max = 460.dp),
        containerColor = ObsidianCard,
        titleContentColor = PureLumen,
        textContentColor = SilverText,
        shape = RoundedCornerShape(24.dp),
        title = {
            Column {
                Text(
                    text = styledNumbers("DAY EVALUATION • $dateKey"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MutedAsh
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = bottle.rankTitle,
                    style = MaterialTheme.typography.headlineMedium,
                    color = PureLumen
                )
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
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(ObsidianVoid)
                        .border(1.dp, ObsidianBorder, RoundedCornerShape(16.dp))
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = styledNumbers("${bottle.earnedXpToday} / ${bottle.totalPlannedXpToday} XP"),
                            style = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFontFamily),
                            color = PureLumen
                        )
                        Text(
                            text = styledNumbers("${bottle.completedTasksCount} of ${bottle.totalTasksCount} tasks done"),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MutedAsh
                        )
                    }
                    Text(
                        text = "${bottle.completionPercent}%",
                        style = MaterialTheme.typography.headlineMedium.copy(fontFamily = MonoFontFamily),
                        color = PureLumen
                    )
                }

                Text(
                    text = bottle.rankVerdict,
                    style = MaterialTheme.typography.bodyMedium,
                    color = SilverText
                )

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Daily Reflection (Optional)") },
                    placeholder = { Text("What defined today's output?") },
                    maxLines = 3,
                    colors = monoliteFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .toggleable(
                            value = resetAfter,
                            role = Role.Checkbox,
                            onValueChange = { resetAfter = it }
                        )
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = resetAfter,
                        onCheckedChange = null,
                        colors = CheckboxDefaults.colors(
                            checkedColor = PureLumen,
                            checkmarkColor = ObsidianVoid,
                            uncheckedColor = ObsidianBorder
                        )
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Reset all task checkboxes for next day",
                        style = MaterialTheme.typography.bodyMedium,
                        color = SilverText
                    )
                }
            }
        },
        confirmButton = {
            MonolitePillButton(
                text = "Log Evaluation",
                filled = true,
                onClick = { onConfirm(note, resetAfter) },
                modifier = Modifier.testTag("confirm_evaluate_day_button")
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = SilverText)
            }
        }
    )
}
