package com.example.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.graphics.drawable.toBitmap
import com.example.data.PomodoroSessionEntity
import com.example.data.ScreenExchangeMode
import com.example.data.TaskEntity
import com.example.ui.InstalledAppInfo
import com.example.ui.MonoliteUiState
import com.example.ui.components.MonolitePillButton
import com.example.ui.components.formatCompactDuration
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.MutedAsh
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianBorderSubtle
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.PureLumen
import com.example.ui.theme.SilverText
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class LinkableTaskOption(
    val task: TaskEntity,
    val sourceLabel: String
)

@Composable
fun FocusScreen(
    uiState: MonoliteUiState,
    onSelectMinutes: (Int) -> Unit,
    onSelectLinkedTask: (TaskEntity?, String?) -> Unit,
    onToggleRunning: () -> Unit,
    onResetPomodoro: () -> Unit,
    onCompleteTaskViaPomodoro: () -> Unit,
    onToggleBlockedApp: (InstalledAppInfo, Boolean) -> Unit,
    onSetExchangeMode: (ScreenExchangeMode) -> Unit,
    onLockBlockedAppsNow: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val focusState = uiState.focusBlocker
    val allowance = focusState.allowance

    var selectedSubTab by remember { mutableIntStateOf(0) } // 0 = Pomodoro, 1 = App Blocker
    var showTaskPicker by remember { mutableStateOf(false) }
    var showCustomDurationDialog by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    val linkableTasks = remember(uiState.routines, uiState.normalTasks) {
        buildList {
            uiState.routines.forEach { rp ->
                rp.tasks.filter { !it.isCompleted && !it.excludeFromFocusCharts }.forEach { task ->
                    add(LinkableTaskOption(task = task, sourceLabel = rp.routine.title))
                }
            }
            uiState.normalTasks.filter { !it.isCompleted && !it.excludeFromFocusCharts }.forEach { task ->
                add(LinkableTaskOption(task = task, sourceLabel = "Tasks"))
            }
        }
    }

    val openAccessibilitySettings = {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
        Unit
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .padding(horizontal = 20.dp)
        ) {
            Spacer(modifier = Modifier.height(14.dp))

            // Header + Accessibility Shield status pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "FOCUS & BLOCKER",
                        style = MaterialTheme.typography.labelSmall,
                        color = MutedAsh
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Ascent Gate",
                        style = MaterialTheme.typography.headlineMedium,
                        color = PureLumen
                    )
                }

                Box(
                    modifier = Modifier
                        .testTag("accessibility_status_pill")
                        .clip(RoundedCornerShape(50))
                        .background(
                            if (focusState.isAccessibilityEnabled) ObsidianElevated else PureLumen
                        )
                        .border(
                            width = 1.dp,
                            color = if (focusState.isAccessibilityEnabled) PureLumen.copy(alpha = 0.4f) else PureLumen,
                            shape = RoundedCornerShape(50)
                        )
                        .clickable { openAccessibilitySettings() }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Shield,
                            contentDescription = "Accessibility shield status",
                            tint = if (focusState.isAccessibilityEnabled) PureLumen else ObsidianVoid,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (focusState.isAccessibilityEnabled) "Shield Active" else "Enable Shield",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (focusState.isAccessibilityEnabled) PureLumen else ObsidianVoid
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Live Screen Unlock Balance Card
            val isUnlockedNow = !allowance.isFocusSessionActive && allowance.remainingUnlockSeconds > 0L
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(ObsidianCard)
                    .border(
                        width = 1.dp,
                        color = if (isUnlockedNow) PureLumen.copy(alpha = 0.35f) else ObsidianBorderSubtle,
                        shape = RoundedCornerShape(18.dp)
                    )
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(if (isUnlockedNow) PureLumen else ObsidianElevated)
                            .border(1.dp, ObsidianBorder, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isUnlockedNow) Icons.Outlined.LockOpen else Icons.Filled.Lock,
                            contentDescription = "Lock balance state",
                            tint = if (isUnlockedNow) ObsidianVoid else PureLumen,
                            modifier = Modifier.size(17.dp)
                        )
                    }

                    Column {
                        val statusLabel = when {
                            allowance.isFocusSessionActive -> "LOCKED DURING FOCUS"
                            allowance.remainingUnlockSeconds > 0L -> "UNLOCKED • ${formatMmSs(allowance.remainingUnlockSeconds)}"
                            else -> "LOCKED • 00:00"
                        }
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelLarge.copy(fontFamily = MonoFontFamily),
                            color = PureLumen
                        )
                        Text(
                            text = "${focusState.blockedApps.size} blocked • ${allowance.exchangeMode.label}",
                            style = MaterialTheme.typography.labelSmall,
                            color = SilverText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (allowance.remainingUnlockSeconds > 0L && !allowance.isFocusSessionActive) {
                    Box(
                        modifier = Modifier
                            .testTag("lock_apps_now_button")
                            .clip(RoundedCornerShape(50))
                            .background(ObsidianElevated)
                            .border(1.dp, ObsidianBorder, RoundedCornerShape(50))
                            .clickable(onClick = onLockBlockedAppsNow)
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = "Lock Now",
                            style = MaterialTheme.typography.labelMedium,
                            color = PureLumen
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Sub-tab Switcher (Pomodoro | App Blocker)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(50))
                    .background(ObsidianCard)
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(50))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                FocusSubTabButton(
                    label = "Pomodoro",
                    icon = Icons.Outlined.Timer,
                    selected = selectedSubTab == 0,
                    onClick = { selectedSubTab = 0 },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("subtab_pomodoro")
                )
                FocusSubTabButton(
                    label = "App Blocker (${focusState.blockedApps.size})",
                    icon = Icons.Outlined.Apps,
                    selected = selectedSubTab == 1,
                    onClick = { selectedSubTab = 1 },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("subtab_app_blocker")
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            AnimatedContent(
                targetState = selectedSubTab,
                transitionSpec = {
                    fadeIn(tween(240)) togetherWith fadeOut(tween(180))
                },
                label = "focus_subtab_transition",
                modifier = Modifier.weight(1f)
            ) { tab ->
                if (tab == 0) {
                    PomodoroTabContent(
                        uiState = uiState,
                        onOpenTaskPicker = { showTaskPicker = true },
                        onOpenCustomDuration = { showCustomDurationDialog = true },
                        onSelectMinutes = onSelectMinutes,
                        onToggleRunning = onToggleRunning,
                        onResetPomodoro = onResetPomodoro,
                        onCompleteTaskViaPomodoro = onCompleteTaskViaPomodoro
                    )
                } else {
                    AppBlockerTabContent(
                        uiState = uiState,
                        searchQuery = searchQuery,
                        onSearchQueryChange = { searchQuery = it },
                        onOpenAccessibilitySettings = openAccessibilitySettings,
                        onToggleBlockedApp = onToggleBlockedApp,
                        onSetExchangeMode = onSetExchangeMode
                    )
                }
            }
        }
    }

    if (showTaskPicker) {
        LinkTaskPickerDialog(
            options = linkableTasks,
            selectedTaskId = focusState.pomodoro.linkedTaskId,
            onDismiss = { showTaskPicker = false },
            onSelect = { option ->
                onSelectLinkedTask(option?.task, option?.sourceLabel)
                showTaskPicker = false
            }
        )
    }

    if (showCustomDurationDialog) {
        CustomMinutesDialog(
            currentMinutes = focusState.pomodoro.targetMinutes,
            onDismiss = { showCustomDurationDialog = false },
            onConfirm = { mins ->
                onSelectMinutes(mins)
                showCustomDurationDialog = false
            }
        )
    }
}

@Composable
private fun FocusSubTabButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(50))
            .background(if (selected) PureLumen else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (selected) ObsidianVoid else SilverText,
            modifier = Modifier.size(17.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
            color = if (selected) ObsidianVoid else SilverText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun PomodoroTabContent(
    uiState: MonoliteUiState,
    onOpenTaskPicker: () -> Unit,
    onOpenCustomDuration: () -> Unit,
    onSelectMinutes: (Int) -> Unit,
    onToggleRunning: () -> Unit,
    onResetPomodoro: () -> Unit,
    onCompleteTaskViaPomodoro: () -> Unit
) {
    val pom = uiState.focusBlocker.pomodoro
    val sessions = uiState.focusBlocker.pomodoroSessions
    val presets = listOf(10, 15, 25, 45, 60)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            // Task Link Selector Pill
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("link_task_selector")
                    .clip(RoundedCornerShape(16.dp))
                    .background(ObsidianCard)
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(16.dp))
                    .clickable(onClick = onOpenTaskPicker)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Link,
                        contentDescription = "Link task",
                        tint = PureLumen,
                        modifier = Modifier.size(18.dp)
                    )
                    Column {
                        Text(
                            text = pom.linkedTaskTitle ?: "Free Focus (No Linked Task)",
                            style = MaterialTheme.typography.titleMedium,
                            color = PureLumen,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (pom.linkedTaskSource != null) {
                                "Recording time for ${pom.linkedTaskSource} task"
                            } else {
                                "Tap to link a task and record exact completion time"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = SilverText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Text(
                    text = if (pom.linkedTaskId != null) "Change" else "Link",
                    style = MaterialTheme.typography.labelMedium,
                    color = PureLumen
                )
            }
        }

        item {
            // Preset duration chips + Custom
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(presets) { mins ->
                    val selected = !pom.isBreakPhase && pom.targetMinutes == mins
                    DurationChip(
                        label = "${mins}m",
                        selected = selected,
                        enabled = !pom.isRunning,
                        onClick = { onSelectMinutes(mins) },
                        modifier = Modifier.testTag("preset_minutes_$mins")
                    )
                }
                item {
                    val isCustom = !pom.isBreakPhase && pom.targetMinutes !in presets
                    DurationChip(
                        label = if (isCustom) "${pom.targetMinutes}m" else "Custom",
                        selected = isCustom,
                        enabled = !pom.isRunning,
                        onClick = onOpenCustomDuration,
                        modifier = Modifier.testTag("preset_minutes_custom")
                    )
                }
            }
        }

        item {
            // Luminous Monochrome Pomodoro Ring
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                PomodoroCountdownRing(
                    progress = pom.progressFraction,
                    remainingText = formatMmSs(pom.remainingSeconds),
                    elapsedText = "ELAPSED ${formatMmSs(pom.elapsedSeconds)}",
                    phaseLabel = when {
                        pom.isBreakPhase -> "BREAK PHASE"
                        pom.isRunning -> "FOCUSING • APPS LOCKED"
                        else -> "READY • ${pom.targetMinutes}M TARGET"
                    }
                )
            }
        }

        item {
            // Start/Pause & Reset Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .testTag("pomodoro_start_pause_button")
                        .height(52.dp)
                        .clip(RoundedCornerShape(50))
                        .background(PureLumen)
                        .clickable(onClick = onToggleRunning),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (pom.isRunning) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (pom.isRunning) "Pause" else "Start Focus",
                            tint = ObsidianVoid,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = when {
                                pom.isRunning -> "Pause"
                                pom.elapsedSeconds > 0L -> "Resume Focus"
                                else -> "Start Focus"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = ObsidianVoid
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .testTag("pomodoro_reset_button")
                        .height(52.dp)
                        .clip(RoundedCornerShape(50))
                        .background(ObsidianCard)
                        .border(1.dp, ObsidianBorder, RoundedCornerShape(50))
                        .clickable(onClick = onResetPomodoro)
                        .padding(horizontal = 20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Reset timer",
                            tint = PureLumen,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Reset",
                            style = MaterialTheme.typography.labelLarge,
                            color = PureLumen
                        )
                    }
                }
            }
        }

        if (pom.elapsedSeconds > 0L && !pom.isBreakPhase) {
            item {
                val actionTitle = if (pom.linkedTaskId != null) {
                    "Complete Task & Save Time (${formatMmSs(pom.elapsedSeconds)})"
                } else {
                    "Finish & Claim Unlock (${formatMmSs(pom.elapsedSeconds)})"
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("complete_task_pomodoro_button")
                        .height(50.dp)
                        .clip(RoundedCornerShape(50))
                        .background(ObsidianElevated)
                        .border(1.dp, PureLumen.copy(alpha = 0.7f), RoundedCornerShape(50))
                        .clickable(onClick = onCompleteTaskViaPomodoro),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = "Complete and save focus time",
                            tint = PureLumen,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = actionTitle,
                            style = MaterialTheme.typography.labelLarge,
                            color = PureLumen
                        )
                    }
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "POMODORO TIME RECORDS",
                style = MaterialTheme.typography.labelSmall,
                color = MutedAsh
            )
        }

        if (sessions.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(ObsidianCard)
                        .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(18.dp))
                        .padding(18.dp)
                ) {
                    Text(
                        text = "No focus records yet. Complete a timer or linked task to log how long it took and unlock blocked apps 1:1.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = SilverText
                    )
                }
            }
        } else {
            items(sessions, key = { it.id }) { session ->
                PomodoroRecordCard(session = session)
            }
        }
    }
}

@Composable
private fun PomodoroCountdownRing(
    progress: Float,
    remainingText: String,
    elapsedText: String,
    phaseLabel: String
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 450, easing = FastOutSlowInEasing),
        label = "pomodoro_ring_progress"
    )

    Box(
        modifier = Modifier
            .size(236.dp)
            .padding(6.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = 15.dp.toPx()
            val diameter = size.minDimension - strokePx * 1.4f
            val topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
            val arcSize = Size(diameter, diameter)

            // Outer obsidian bezel
            drawArc(
                color = Color(0xFF050507),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx + 6.dp.toPx())
            )
            // Subtle inner guide ring
            drawArc(
                color = ObsidianBorder,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = 1.5.dp.toPx())
            )

            val sweep = 360f * animatedProgress
            if (sweep > 0.5f) {
                // Soft outer white aura
                drawArc(
                    color = PureLumen.copy(alpha = 0.22f),
                    startAngle = -90f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx + 10.dp.toPx(), cap = StrokeCap.Round)
                )
                // Crisp luminous white progress arc
                drawArc(
                    color = PureLumen,
                    startAngle = -90f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx * 0.68f, cap = StrokeCap.Round)
                )
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 24.dp)
        ) {
            Text(
                text = phaseLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MutedAsh,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = remainingText,
                style = MaterialTheme.typography.displayMedium.copy(
                    fontFamily = MonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 44.sp
                ),
                color = PureLumen
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = elapsedText,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                color = SilverText
            )
        }
    }
}

@Composable
private fun DurationChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(40.dp)
            .clip(RoundedCornerShape(50))
            .background(if (selected) PureLumen else ObsidianCard)
            .border(
                width = 1.dp,
                color = if (selected) PureLumen else ObsidianBorder,
                shape = RoundedCornerShape(50)
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(fontFamily = MonoFontFamily),
            color = when {
                selected -> ObsidianVoid
                enabled -> PureLumen
                else -> MutedAsh
            }
        )
    }
}

@Composable
private fun PomodoroRecordCard(session: PomodoroSessionEntity) {
    val timeFormatter = remember { SimpleDateFormat("h:mm a", Locale.getDefault()) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(ObsidianCard)
            .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = session.taskTitle,
                style = MaterialTheme.typography.titleMedium,
                color = PureLumen,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            val tag = if (session.completedTask) "Task Completed" else "Focus Session"
            Text(
                text = "$tag • ${timeFormatter.format(Date(session.completedAt))}",
                style = MaterialTheme.typography.labelSmall,
                color = SilverText
            )
        }

        Spacer(modifier = Modifier.width(10.dp))

        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = formatCompactDuration(session.actualFocusedSeconds),
                style = MaterialTheme.typography.labelLarge.copy(fontFamily = MonoFontFamily),
                color = PureLumen
            )
            Text(
                text = "+${formatCompactDuration(session.unlockSecondsEarned)} screen",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                color = MutedAsh
            )
        }
    }
}

@Composable
private fun AppBlockerTabContent(
    uiState: MonoliteUiState,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onToggleBlockedApp: (InstalledAppInfo, Boolean) -> Unit,
    onSetExchangeMode: (ScreenExchangeMode) -> Unit
) {
    val focusState = uiState.focusBlocker
    val allowance = focusState.allowance
    val filteredApps = remember(focusState.installedApps, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) {
            focusState.installedApps
        } else {
            focusState.installedApps.filter {
                it.appName.lowercase().contains(q) || it.packageName.lowercase().contains(q)
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!focusState.isAccessibilityEnabled) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(ObsidianElevated)
                        .border(1.dp, PureLumen.copy(alpha = 0.55f), RoundedCornerShape(20.dp))
                        .padding(18.dp)
                ) {
                    Text(
                        text = "ENABLE MONOLITE FOCUS SHIELD",
                        style = MaterialTheme.typography.labelSmall,
                        color = MutedAsh
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Grant Accessibility Service permission so Monolite can intercept and lock your chosen apps until you focus.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = PureLumen
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    MonolitePillButton(
                        text = "Open Accessibility Settings",
                        filled = true,
                        onClick = onOpenAccessibilitySettings,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("enable_accessibility_button")
                    )
                }
            }
        }

        item {
            // Strict Screen Exchange Mode Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(ObsidianCard)
                    .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(18.dp))
                    .padding(16.dp)
            ) {
                Text(
                    text = "STRICT FOCUS-TO-SCREEN EXCHANGE",
                    style = MaterialTheme.typography.labelSmall,
                    color = MutedAsh
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Never inflates focus time: 10m focus unlocks at most 10m screen time (never 30m).",
                    style = MaterialTheme.typography.bodySmall,
                    color = SilverText
                )
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ScreenExchangeMode.entries.forEach { mode ->
                        val selected = allowance.exchangeMode == mode
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .testTag("exchange_mode_${mode.name.lowercase()}")
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (selected) PureLumen else ObsidianElevated)
                                .border(
                                    width = 1.dp,
                                    color = if (selected) PureLumen else ObsidianBorder,
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .clickable { onSetExchangeMode(mode) }
                                .padding(horizontal = 10.dp, vertical = 10.dp)
                        ) {
                            Column {
                                Text(
                                    text = if (mode == ScreenExchangeMode.ONE_TO_ONE) "1:1 Exact" else "2:1 Strict",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) ObsidianVoid else PureLumen
                                )
                                Text(
                                    text = if (mode == ScreenExchangeMode.ONE_TO_ONE) "10m → 10m max" else "10m → 5m max",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) ObsidianVoid.copy(alpha = 0.8f) else SilverText
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = { Text("Search installed apps to block...", color = MutedAsh) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.Search,
                        contentDescription = "Search apps",
                        tint = SilverText
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = PureLumen,
                    unfocusedBorderColor = ObsidianBorder,
                    focusedTextColor = PureLumen,
                    unfocusedTextColor = PureLumen,
                    cursorColor = PureLumen,
                    focusedContainerColor = ObsidianCard,
                    unfocusedContainerColor = ObsidianCard
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("search_blocked_apps_input")
            )
        }

        if (focusState.isLoadingApps) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = PureLumen, strokeWidth = 2.dp)
                }
            }
        } else if (filteredApps.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(ObsidianCard)
                        .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(18.dp))
                        .padding(20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No matching launcher apps found.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = SilverText
                    )
                }
            }
        } else {
            items(filteredApps, key = { it.packageName }) { app ->
                InstalledAppBlockerRow(
                    app = app,
                    onToggle = { checked -> onToggleBlockedApp(app, checked) }
                )
            }
        }
    }
}

@Composable
private fun InstalledAppBlockerRow(
    app: InstalledAppInfo,
    onToggle: (Boolean) -> Unit
) {
    val iconBitmap = remember(app.packageName) {
        runCatching { app.icon?.toBitmap(width = 96, height = 96)?.asImageBitmap() }.getOrNull()
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (app.isBlocked) ObsidianElevated else ObsidianCard)
            .border(
                width = 1.dp,
                color = if (app.isBlocked) PureLumen.copy(alpha = 0.35f) else ObsidianBorderSubtle,
                shape = RoundedCornerShape(16.dp)
            )
            .clickable { onToggle(!app.isBlocked) }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(ObsidianVoid)
                .border(1.dp, ObsidianBorder, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (iconBitmap != null) {
                Image(
                    bitmap = iconBitmap,
                    contentDescription = app.appName,
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(8.dp))
                )
            } else {
                Icon(
                    imageVector = Icons.Outlined.Apps,
                    contentDescription = app.appName,
                    tint = SilverText,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = app.appName,
                style = MaterialTheme.typography.titleMedium,
                color = PureLumen,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = app.packageName,
                style = MaterialTheme.typography.labelSmall,
                color = MutedAsh,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Switch(
            checked = app.isBlocked,
            onCheckedChange = onToggle,
            colors = SwitchDefaults.colors(
                checkedThumbColor = ObsidianVoid,
                checkedTrackColor = PureLumen,
                uncheckedThumbColor = SilverText,
                uncheckedTrackColor = ObsidianVoid,
                uncheckedBorderColor = ObsidianBorder
            ),
            modifier = Modifier.testTag("block_toggle_${app.packageName}")
        )
    }
}

@Composable
private fun LinkTaskPickerDialog(
    options: List<LinkableTaskOption>,
    selectedTaskId: Long?,
    onDismiss: () -> Unit,
    onSelect: (LinkableTaskOption?) -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(ObsidianElevated)
                .border(1.dp, ObsidianBorder, RoundedCornerShape(24.dp))
                .padding(20.dp)
        ) {
            Text(
                text = "Link Task to Pomodoro",
                style = MaterialTheme.typography.titleLarge,
                color = PureLumen
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "When you complete the task here, the Pomodoro records the exact time it took.",
                style = MaterialTheme.typography.bodySmall,
                color = SilverText
            )
            Spacer(modifier = Modifier.height(14.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(260.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    val isFree = selectedTaskId == null
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (isFree) PureLumen else ObsidianCard)
                            .border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp))
                            .clickable { onSelect(null) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(
                                text = "Free Focus Session",
                                style = MaterialTheme.typography.titleMedium,
                                color = if (isFree) ObsidianVoid else PureLumen
                            )
                            Text(
                                text = "Earn unlock time without linking a task",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isFree) ObsidianVoid.copy(alpha = 0.75f) else SilverText
                            )
                        }
                    }
                }

                items(options, key = { it.task.id }) { option ->
                    val selected = option.task.id == selectedTaskId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (selected) PureLumen else ObsidianCard)
                            .border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp))
                            .clickable { onSelect(option) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = option.task.title,
                                style = MaterialTheme.typography.titleMedium,
                                color = if (selected) ObsidianVoid else PureLumen,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${option.sourceLabel} • +${option.task.xp} XP",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) ObsidianVoid.copy(alpha = 0.75f) else SilverText
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            MonolitePillButton(
                text = "Close",
                filled = false,
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun CustomMinutesDialog(
    currentMinutes: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    var textValue by remember { mutableStateOf(currentMinutes.toString()) }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(ObsidianElevated)
                .border(1.dp, ObsidianBorder, RoundedCornerShape(24.dp))
                .padding(22.dp)
        ) {
            Text(
                text = "Custom Focus Duration",
                style = MaterialTheme.typography.titleLarge,
                color = PureLumen
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Choose any focus duration from 1 to 180 minutes.",
                style = MaterialTheme.typography.bodySmall,
                color = SilverText
            )
            Spacer(modifier = Modifier.height(14.dp))
            OutlinedTextField(
                value = textValue,
                onValueChange = { input -> textValue = input.filter { it.isDigit() }.take(3) },
                label = { Text("Minutes", color = SilverText) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = PureLumen,
                    unfocusedBorderColor = ObsidianBorder,
                    focusedTextColor = PureLumen,
                    unfocusedTextColor = PureLumen,
                    cursorColor = PureLumen
                ),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MonolitePillButton(
                    text = "Cancel",
                    filled = false,
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                )
                MonolitePillButton(
                    text = "Set Timer",
                    filled = true,
                    onClick = {
                        val parsed = textValue.toIntOrNull()?.coerceIn(1, 180) ?: currentMinutes
                        onConfirm(parsed)
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

private fun formatMmSs(totalSeconds: Long): String {
    val safe = totalSeconds.coerceAtLeast(0L)
    val mins = safe / 60L
    val secs = safe % 60L
    return String.format(Locale.US, "%02d:%02d", mins, secs)
}
