package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.DonutLarge
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DonutLarge
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.RoutineEntity
import com.example.data.RoutineFolderEntity
import com.example.data.TaskEntity
import com.example.ui.RoutineProgress
import com.example.ui.components.LuminousProgressRing
import com.example.ui.components.MonolitePillButton
import com.example.ui.components.RoutineEditorDialog
import com.example.ui.components.TaskChecklistCard
import com.example.ui.components.TaskEditorDialog
import com.example.ui.components.styledNumbers
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.MutedAsh
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianBorderSubtle
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.PureLumen
import com.example.ui.theme.SilverText

enum class RoutineDetailTab {
    RING,
    TASKS
}

@Composable
fun RoutineDetailScreen(
    routineProgress: RoutineProgress?,
    folders: List<RoutineFolderEntity> = emptyList(),
    onCreateFolder: (String, Int) -> Unit = { _, _ -> },
    onBack: () -> Unit,
    onUploadPhoto: (Long, android.net.Uri) -> Unit,
    onRemovePhoto: (RoutineEntity) -> Unit,
    onUpdateRoutine: (RoutineEntity, String, String, Long?, Int) -> Unit,
    onDeleteRoutine: (RoutineEntity) -> Unit,
    onAddTask: (Long, String, Int, String) -> Unit,
    onUpdateTask: (TaskEntity, String, Int, String) -> Unit,
    onToggleTask: (TaskEntity) -> Unit,
    onDeleteTask: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    if (routineProgress == null) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            MonolitePillButton(text = "Back to Routines", onClick = onBack)
        }
        return
    }

    val routine = routineProgress.routine
    val haptic = LocalHapticFeedback.current
    var activeTab by rememberSaveable { mutableStateOf(RoutineDetailTab.RING) }
    var showAddTaskDialog by remember { mutableStateOf(false) }
    var editingTask by remember { mutableStateOf<TaskEntity?>(null) }
    var showEditRoutineDialog by remember { mutableStateOf(false) }
    var showDeleteRoutineConfirm by remember { mutableStateOf(false) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri ->
            if (uri != null) {
                onUploadPhoto(routine.id, uri)
            }
        }
    )

    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Header bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 680.dp)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("routine_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = PureLumen
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = routine.title,
                    style = MaterialTheme.typography.titleLarge,
                    color = PureLumen,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (routine.subtitle.isNotBlank()) {
                    Text(
                        text = styledNumbers(routine.subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MutedAsh,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                val folderLabel = routineProgress.folderName ?: "Unscheduled"
                Text(
                    text = "$folderLabel • ${routineProgress.scheduleSummary}",
                    style = MaterialTheme.typography.labelSmall,
                    color = SilverText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(onClick = { showEditRoutineDialog = true }) {
                Icon(
                    imageVector = Icons.Outlined.Edit,
                    contentDescription = "Edit routine",
                    tint = SilverText
                )
            }
            IconButton(onClick = { showDeleteRoutineConfirm = true }) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = "Delete routine",
                    tint = MutedAsh
                )
            }
        }

        // Main switching content between Percentage Ring + Photo and Checklist Tasks
        AnimatedContent(
            targetState = activeTab,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            transitionSpec = {
                val forward = targetState == RoutineDetailTab.TASKS
                (fadeIn(tween(340, easing = FastOutSlowInEasing)) +
                    slideInHorizontally(tween(340, easing = FastOutSlowInEasing)) { if (forward) it / 5 else -it / 5 } +
                    scaleIn(initialScale = 0.96f, animationSpec = tween(340))) togetherWith
                    (fadeOut(tween(220)) +
                        slideOutHorizontally(tween(240)) { if (forward) -it / 5 else it / 5 } +
                        scaleOut(targetScale = 0.96f, animationSpec = tween(220)))
            },
            label = "routine_tab_transition"
        ) { tab ->
            when (tab) {
                RoutineDetailTab.RING -> {
                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val adaptiveRingSize = minOf(maxWidth - 48.dp, 290.dp).coerceAtLeast(180.dp)
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 24.dp, vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            LuminousProgressRing(
                                tasks = routineProgress.tasks,
                                earnedXp = routineProgress.earnedXp,
                                totalXp = routineProgress.totalXp,
                                completedTasksCount = routineProgress.completedCount,
                                totalTasksCount = routineProgress.tasks.size,
                                ringSize = adaptiveRingSize,
                                ringStrokeWidth = 15.dp,
                                showPhoto = true,
                                photoPath = routine.photoPath,
                                defaultArtKey = routine.defaultArtKey,
                                onPhotoClick = {
                                    runCatching {
                                        photoPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    }
                                },
                                animationTriggerKey = tab
                            )

                        if (routine.photoPath != null) {
                            Spacer(modifier = Modifier.height(6.dp))
                            TextButton(onClick = { onRemovePhoto(routine) }) {
                                Text(
                                    text = "Reset to Monochrome Default",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MutedAsh
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(22.dp))

                        // Stat summary bar
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 520.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .background(ObsidianCard)
                                .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(20.dp))
                                .padding(horizontal = 18.dp, vertical = 16.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            RoutineStatColumn(
                                label = "TASKS",
                                value = "${routineProgress.completedCount}/${routineProgress.tasks.size}"
                            )
                            RoutineStatColumn(
                                label = "EARNED XP",
                                value = "${routineProgress.earnedXp}"
                            )
                            RoutineStatColumn(
                                label = "REMAINING",
                                value = "${(routineProgress.totalXp - routineProgress.earnedXp).coerceAtLeast(0)} XP"
                            )
                        }

                        Spacer(modifier = Modifier.height(20.dp))

                        MonolitePillButton(
                            text = "Open Checklist →",
                            onClick = { activeTab = RoutineDetailTab.TASKS },
                            modifier = Modifier.testTag("switch_to_tasks_pill")
                        )
                    }
                    }
                }

                RoutineDetailTab.TASKS -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .widthIn(max = 680.dp),
                            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 96.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            item {
                                // Live XP progress summary bar in Tasks tab
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(20.dp))
                                        .background(ObsidianCard)
                                        .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(20.dp))
                                        .padding(16.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "ROUTINE PROGRESS",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MutedAsh
                                        )
                                        Text(
                                            text = styledNumbers("${routineProgress.completionPercent}% • ${routineProgress.earnedXp}/${routineProgress.totalXp} XP"),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = PureLumen
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(4.dp)
                                            .clip(RoundedCornerShape(50))
                                            .background(ObsidianElevated)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth(routineProgress.completionFraction.coerceIn(0f, 1f))
                                                .height(4.dp)
                                                .clip(RoundedCornerShape(50))
                                                .background(PureLumen)
                                        )
                                    }
                                }
                            }

                            if (routineProgress.tasks.isEmpty()) {
                                item {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(20.dp))
                                            .background(ObsidianCard)
                                            .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(20.dp))
                                            .padding(28.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Text(
                                            text = stringResource(R.string.no_tasks_yet),
                                            style = MaterialTheme.typography.titleMedium,
                                            color = PureLumen
                                        )
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            text = "Add tasks and define their XP to divide this routine into 100%.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MutedAsh
                                        )
                                    }
                                }
                            } else {
                                items(
                                    items = routineProgress.tasks,
                                    key = { it.id }
                                ) { task ->
                                    TaskChecklistCard(
                                        task = task,
                                        totalGroupXp = routineProgress.totalXp,
                                        onToggle = {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            onToggleTask(task)
                                        },
                                        onEdit = { editingTask = task },
                                        onDelete = { onDeleteTask(task.id) },
                                        modifier = Modifier.animateItem()
                                    )
                                }
                            }
                        }

                        // Floating Add Task button inside Tasks tab
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 20.dp, bottom = 16.dp)
                                .heightIn(min = 48.dp)
                                .testTag("add_routine_task_button")
                                .clip(RoundedCornerShape(50))
                                .background(PureLumen)
                                .clickable { showAddTaskDialog = true }
                                .padding(horizontal = 18.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Add,
                                contentDescription = null,
                                tint = ObsidianVoid,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = stringResource(R.string.new_task),
                                style = MaterialTheme.typography.labelLarge,
                                color = ObsidianVoid
                            )
                        }
                    }
                }
            }
        }

        // Dedicated Bottom Task Bar on Routine View to switch between Ring (%) and Tasks
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(ObsidianSurface.copy(alpha = 0.96f))
                .border(1.dp, ObsidianBorderSubtle)
                .windowInsetsPadding(
                    WindowInsets.navigationBars.union(
                        WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)
                    )
                )
                .padding(horizontal = 20.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 460.dp)
                    .clip(RoundedCornerShape(50))
                    .background(ObsidianCard)
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(50))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                RoutineSwitcherItem(
                    label = "${stringResource(R.string.tab_progress)} (${routineProgress.completionPercentFormatted})",
                    selected = activeTab == RoutineDetailTab.RING,
                    icon = if (activeTab == RoutineDetailTab.RING) Icons.Filled.DonutLarge else Icons.Outlined.DonutLarge,
                    onClick = { activeTab = RoutineDetailTab.RING },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("routine_bottom_tab_ring")
                )
                RoutineSwitcherItem(
                    label = "${stringResource(R.string.tab_checklist)} (${routineProgress.completedCount}/${routineProgress.tasks.size})",
                    selected = activeTab == RoutineDetailTab.TASKS,
                    icon = if (activeTab == RoutineDetailTab.TASKS) Icons.Filled.Checklist else Icons.Outlined.Checklist,
                    onClick = { activeTab = RoutineDetailTab.TASKS },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("routine_bottom_tab_tasks")
                )
            }
        }
    }

    if (showAddTaskDialog) {
        TaskEditorDialog(
            showScheduledTime = true,
            onDismiss = { showAddTaskDialog = false },
            onConfirm = { title, xp, scheduledTime ->
                onAddTask(routine.id, title, xp, scheduledTime)
                showAddTaskDialog = false
            }
        )
    }

    editingTask?.let { task ->
        TaskEditorDialog(
            existingTask = task,
            showScheduledTime = true,
            onDismiss = { editingTask = null },
            onConfirm = { title, xp, scheduledTime ->
                onUpdateTask(task, title, xp, scheduledTime)
                editingTask = null
            }
        )
    }

    if (showEditRoutineDialog) {
        RoutineEditorDialog(
            existingRoutine = routine,
            folders = folders,
            initialFolderId = routine.folderId,
            onCreateFolderInline = onCreateFolder,
            onDismiss = { showEditRoutineDialog = false },
            onConfirm = { title, subtitle, _, folderId, weekdaysMask ->
                onUpdateRoutine(routine, title, subtitle, folderId, weekdaysMask)
                showEditRoutineDialog = false
            }
        )
    }

    if (showDeleteRoutineConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteRoutineConfirm = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
            modifier = Modifier
                .padding(horizontal = 20.dp)
                .widthIn(max = 460.dp),
            containerColor = ObsidianCard,
            titleContentColor = PureLumen,
            textContentColor = SilverText,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Delete Routine?") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text("This deletes \"${routine.title}\" and its tasks.")
                }
            },
            confirmButton = {
                MonolitePillButton(
                    text = "Delete",
                    filled = true,
                    onClick = {
                        showDeleteRoutineConfirm = false
                        onDeleteRoutine(routine)
                        onBack()
                    }
                )
            },
            dismissButton = {
                TextButton(
                    onClick = { showDeleteRoutineConfirm = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel", color = SilverText)
                }
            }
        )
    }
}

@Composable
private fun RoutineStatColumn(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MutedAsh
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFontFamily),
            color = PureLumen
        )
    }
}

@Composable
private fun RoutineSwitcherItem(
    label: String,
    selected: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(50))
            .background(if (selected) PureLumen else ObsidianCard)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) ObsidianVoid else SilverText,
            modifier = Modifier.size(17.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = styledNumbers(label),
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) ObsidianVoid else SilverText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
