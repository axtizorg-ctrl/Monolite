package com.example.ui.screens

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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.TaskEntity
import com.example.ui.MonoliteUiState
import com.example.ui.components.LuminousProgressRing
import com.example.ui.components.TaskChecklistCard
import com.example.ui.components.TaskEditorDialog
import com.example.ui.theme.MutedAsh
import com.example.ui.theme.ObsidianBorderSubtle
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.PureLumen
import com.example.ui.theme.SilverText

@Composable
fun NormalTasksScreen(
    uiState: MonoliteUiState,
    onAddTask: (String, Int, Boolean) -> Unit,
    onUpdateTask: (TaskEntity, String, Int, Boolean) -> Unit,
    onToggleTask: (TaskEntity) -> Unit,
    onDeleteTask: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    var showAddDialog by remember { mutableStateOf(false) }
    var editingTask by remember { mutableStateOf<TaskEntity?>(null) }

    val completedCount = uiState.normalTasks.count { it.isCompleted }

    Box(modifier = modifier.fillMaxSize()) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isWide = maxWidth >= 660.dp

            if (isWide) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp, vertical = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = "NORMAL TASKS",
                            style = MaterialTheme.typography.labelSmall,
                            color = MutedAsh
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Daily Precision",
                            style = MaterialTheme.typography.headlineMedium,
                            color = PureLumen
                        )
                        Spacer(modifier = Modifier.height(18.dp))
                        LuminousProgressRing(
                            tasks = uiState.normalTasks,
                            earnedXp = uiState.normalTasksEarnedXp,
                            totalXp = uiState.normalTasksTotalXp,
                            completedTasksCount = completedCount,
                            totalTasksCount = uiState.normalTasks.size,
                            ringSize = 276.dp,
                            ringStrokeWidth = 15.dp,
                            showPhoto = false
                        )
                    }

                    NormalTasksChecklistColumn(
                        tasks = uiState.normalTasks,
                        totalXp = uiState.normalTasksTotalXp,
                        onToggleTask = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onToggleTask(it)
                        },
                        onEditTask = { editingTask = it },
                        onDeleteTask = onDeleteTask,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 640.dp)
                        .align(Alignment.TopCenter),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "NORMAL TASKS",
                                style = MaterialTheme.typography.labelSmall,
                                color = MutedAsh
                            )
                            Text(
                                text = "Daily Precision",
                                style = MaterialTheme.typography.headlineMedium,
                                color = PureLumen
                            )
                        }
                        Text(
                            text = "${uiState.normalTasksEarnedXp}/${uiState.normalTasksTotalXp} XP",
                            style = MaterialTheme.typography.labelMedium,
                            color = SilverText
                        )
                    }

                    // Photo-free Luminous Ring centered above checklist so every check animates it live
                    LuminousProgressRing(
                        tasks = uiState.normalTasks,
                        earnedXp = uiState.normalTasksEarnedXp,
                        totalXp = uiState.normalTasksTotalXp,
                        completedTasksCount = completedCount,
                        totalTasksCount = uiState.normalTasks.size,
                        ringSize = 224.dp,
                        ringStrokeWidth = 13.dp,
                        showPhoto = false
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    NormalTasksChecklistColumn(
                        tasks = uiState.normalTasks,
                        totalXp = uiState.normalTasksTotalXp,
                        onToggleTask = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onToggleTask(it)
                        },
                        onEditTask = { editingTask = it },
                        onDeleteTask = onDeleteTask,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                    )
                }
            }
        }

        FloatingActionButton(
            onClick = { showAddDialog = true },
            containerColor = PureLumen,
            contentColor = ObsidianVoid,
            shape = RoundedCornerShape(50),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 20.dp, bottom = 20.dp)
                .testTag("add_normal_task_button")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(imageVector = Icons.Filled.Add, contentDescription = null)
                Text(
                    text = stringResource(R.string.new_task),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }

    if (showAddDialog) {
        TaskEditorDialog(
            onDismiss = { showAddDialog = false },
            onConfirm = { title, xp, _, excludeFromFocus ->
                onAddTask(title, xp, excludeFromFocus)
                showAddDialog = false
            }
        )
    }

    editingTask?.let { task ->
        TaskEditorDialog(
            existingTask = task,
            onDismiss = { editingTask = null },
            onConfirm = { title, xp, _, excludeFromFocus ->
                onUpdateTask(task, title, xp, excludeFromFocus)
                editingTask = null
            }
        )
    }
}

@Composable
private fun NormalTasksChecklistColumn(
    tasks: List<TaskEntity>,
    totalXp: Int,
    onToggleTask: (TaskEntity) -> Unit,
    onEditTask: (TaskEntity) -> Unit,
    onDeleteTask: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(top = 4.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (tasks.isEmpty()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(ObsidianCard)
                        .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(20.dp))
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = stringResource(R.string.no_tasks_yet),
                        style = MaterialTheme.typography.titleMedium,
                        color = PureLumen
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Add standalone tasks with custom XP values to power this ring.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MutedAsh
                    )
                }
            }
        } else {
            items(
                items = tasks,
                key = { it.id }
            ) { task ->
                TaskChecklistCard(
                    task = task,
                    totalGroupXp = totalXp,
                    onToggle = { onToggleTask(task) },
                    onEdit = { onEditTask(task) },
                    onDelete = { onDeleteTask(task.id) },
                    modifier = Modifier.animateItem()
                )
            }
        }
    }
}
