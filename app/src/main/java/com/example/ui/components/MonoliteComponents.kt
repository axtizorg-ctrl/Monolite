package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.DeleteOutline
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.example.data.TaskEntity
import com.example.ui.RingPortionCalculator
import com.example.ui.XpPulseEvent
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.MutedAsh
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianBorderSubtle
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.PureLumen
import com.example.ui.theme.SilverText

@Composable
fun ObsidianAtmosphere(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.fillMaxSize()) {
        drawRect(color = ObsidianVoid)

        // Subtle orbital arcs echoing the reference editorial layout
        drawCircle(
            color = Color(0xFF1E1E28).copy(alpha = 0.55f),
            radius = size.width * 0.58f,
            center = Offset(size.width * 0.96f, size.height * 0.08f),
            style = Stroke(width = 1.dp.toPx())
        )
        drawCircle(
            color = Color(0xFF1A1A24).copy(alpha = 0.45f),
            radius = size.width * 0.65f,
            center = Offset(size.width * 0.04f, size.height * 0.94f),
            style = Stroke(width = 1.dp.toPx())
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    PureLumen.copy(alpha = 0.045f),
                    Color.Transparent
                ),
                center = Offset(size.width * 0.5f, size.height * 0.25f),
                radius = size.width * 0.75f
            ),
            radius = size.width * 0.75f,
            center = Offset(size.width * 0.5f, size.height * 0.25f)
        )
    }
}

@Composable
fun XpPulseBanner(
    event: XpPulseEvent?,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = event != null,
        enter = fadeIn() + slideInVertically { -it / 2 } + scaleIn(initialScale = 0.9f),
        exit = fadeOut() + slideOutVertically { -it / 2 } + scaleOut(targetScale = 0.9f),
        modifier = modifier
    ) {
        if (event != null) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(PureLumen)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(ObsidianVoid)
                )
                Text(
                    text = event.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = ObsidianVoid
                )
            }
        }
    }
}

@Composable
fun TaskChecklistCard(
    task: TaskEntity,
    totalGroupXp: Int,
    onToggle: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val portionPercent = RingPortionCalculator.taskPortionPercent(task.xp, totalGroupXp)
    val portionLabel = RingPortionCalculator.formatPercentLabel(portionPercent)
    var showDeleteConfirm by remember { mutableStateOf(false) }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(if (task.isCompleted) ObsidianCard.copy(alpha = 0.65f) else ObsidianCard)
            .border(
                width = 1.dp,
                color = if (task.isCompleted) PureLumen.copy(alpha = 0.28f) else ObsidianBorderSubtle,
                shape = RoundedCornerShape(18.dp)
            )
            .clickable(onClick = onToggle)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Custom monochrome check ring
        Box(
            modifier = Modifier
                .testTag("task_toggle_${task.id}")
                .size(28.dp)
                .clip(CircleShape)
                .background(if (task.isCompleted) PureLumen else ObsidianElevated)
                .border(
                    width = 1.5.dp,
                    color = if (task.isCompleted) PureLumen else ObsidianBorder,
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            if (task.isCompleted) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = "Completed",
                    tint = ObsidianVoid,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        Spacer(modifier = Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = task.title,
                    style = MaterialTheme.typography.titleMedium.copy(
                        textDecoration = if (task.isCompleted) TextDecoration.LineThrough else TextDecoration.None
                    ),
                    color = if (task.isCompleted) MutedAsh else PureLumen,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (task.scheduledTime.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(ObsidianElevated)
                            .border(1.dp, ObsidianBorder, RoundedCornerShape(50))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = styledNumbers(task.scheduledTime),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (task.isCompleted) MutedAsh else PureLumen,
                            maxLines = 1
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = styledNumbers("+${task.xp} XP"),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (task.isCompleted) SilverText else PureLumen
                )
                Text(
                    text = "→",
                    style = MaterialTheme.typography.labelSmall,
                    color = MutedAsh
                )
                Text(
                    text = styledNumbers("$portionLabel ring portion"),
                    style = MaterialTheme.typography.labelSmall,
                    color = SilverText
                )
                if (task.recordedFocusSeconds > 0L) {
                    Text(
                        text = "•",
                        style = MaterialTheme.typography.labelSmall,
                        color = MutedAsh
                    )
                    Text(
                        text = styledNumbers(formatCompactDuration(task.recordedFocusSeconds)),
                        style = MaterialTheme.typography.labelSmall,
                        color = PureLumen
                    )
                }
            }
        }

        IconButton(onClick = onEdit) {
            Icon(
                imageVector = Icons.Outlined.Edit,
                contentDescription = "Edit task",
                tint = SilverText,
                modifier = Modifier.size(18.dp)
            )
        }
        IconButton(
            onClick = { showDeleteConfirm = true },
            modifier = Modifier.testTag("task_delete_button_${task.id}")
        ) {
            Icon(
                imageVector = Icons.Outlined.DeleteOutline,
                contentDescription = "Delete task",
                tint = MutedAsh,
                modifier = Modifier.size(18.dp)
            )
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
            modifier = Modifier
                .padding(horizontal = 20.dp)
                .widthIn(max = 460.dp),
            containerColor = ObsidianCard,
            titleContentColor = PureLumen,
            textContentColor = SilverText,
            shape = RoundedCornerShape(24.dp),
            title = {
                Text(
                    text = "Delete Task?",
                    style = MaterialTheme.typography.titleLarge
                )
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        text = "Remove \"${task.title}\" permanently? Completed XP already logged to daily evaluations stays saved.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = SilverText
                    )
                }
            },
            confirmButton = {
                MonolitePillButton(
                    text = "Delete",
                    filled = true,
                    onClick = {
                        showDeleteConfirm = false
                        onDelete()
                    },
                    modifier = Modifier.testTag("confirm_delete_task_button")
                )
            },
            dismissButton = {
                TextButton(
                    onClick = { showDeleteConfirm = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel", color = SilverText)
                }
            }
        )
    }
}

@Composable
fun MonolitePillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    filled: Boolean = false,
    enabled: Boolean = true
) {
    val containerColor = when {
        !enabled -> ObsidianCard.copy(alpha = 0.6f)
        filled -> PureLumen
        else -> ObsidianCard
    }
    val borderColor = when {
        !enabled -> ObsidianBorderSubtle
        filled -> PureLumen
        else -> ObsidianBorder
    }
    val contentColor = when {
        !enabled -> MutedAsh
        filled -> ObsidianVoid
        else -> PureLumen
    }
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(50))
            .background(containerColor)
            .border(
                width = 1.dp,
                color = borderColor,
                shape = RoundedCornerShape(50)
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = contentColor
        )
    }
}

fun formatCompactDuration(seconds: Long): String {
    val safe = seconds.coerceAtLeast(0L)
    val hours = safe / 3600L
    val mins = (safe % 3600L) / 60L
    val secs = safe % 60L
    return when {
        hours > 0L && mins > 0L -> "${hours}h ${mins}m"
        hours > 0L -> "${hours}h"
        mins > 0L && secs > 0L -> "${mins}m ${secs}s"
        mins > 0L -> "${mins}m"
        else -> "${secs}s"
    }
}

private val NUMERIC_RUN_REGEX = Regex("""\d+(?:[.,:/]\d+)*""")

/**
 * Keeps numeric tokens in Space Grotesk (MonoFontFamily) while surrounding
 * words stay in JetBrains Mono (DisplayFontFamily/BodyFontFamily).
 */
fun styledNumbers(text: String): AnnotatedString = buildAnnotatedString {
    append(text)
    NUMERIC_RUN_REGEX.findAll(text).forEach { match ->
        addStyle(
            style = SpanStyle(fontFamily = MonoFontFamily),
            start = match.range.first,
            end = match.range.last + 1
        )
    }
}
