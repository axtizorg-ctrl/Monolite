package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.example.ui.WeeklyDayUi
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.MutedAsh
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.PureLumen
import com.example.ui.theme.SilverText

@Composable
fun WeeklyXpSmoothCurveChart(
    days: List<WeeklyDayUi>,
    modifier: Modifier = Modifier
) {
    val safeDays = if (days.size == 7) days else defaultWeeklyDays()

    val defaultSelected = safeDays.indexOfFirst { it.isToday }.takeIf { it >= 0 } ?: 0
    var selectedIdx by rememberSaveable { mutableIntStateOf(defaultSelected) }
    val selectedDay = safeDays.getOrElse(selectedIdx) { safeDays.first() }

    val maxXp = (safeDays.maxOfOrNull { it.xpGained } ?: 0).coerceAtLeast(100)
    val animProgress by animateFloatAsState(
        targetValue = 1f,
        animationSpec = tween(durationMillis = 850, easing = FastOutSlowInEasing),
        label = "curve_reveal"
    )

    Column(modifier = modifier.fillMaxWidth()) {
        // Selected Day Callout
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(ObsidianVoid)
                .border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = if (selectedDay.isToday) "${selectedDay.shortLabel.uppercase()} • TODAY" else selectedDay.shortLabel.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MutedAsh
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${selectedDay.tasksCompleted} tasks completed",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SilverText
                )
            }
            Text(
                text = "+${selectedDay.xpGained} XP",
                style = MaterialTheme.typography.titleLarge.copy(fontFamily = MonoFontFamily),
                color = PureLumen
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Smooth cubic Bezier curve Canvas
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(168.dp)
        ) {
            val w = size.width
            val h = size.height
            val padX = 16.dp.toPx()
            val padTop = 16.dp.toPx()
            val padBottom = 16.dp.toPx()
            val usableW = (w - padX * 2f).coerceAtLeast(1f)
            val usableH = (h - padTop - padBottom).coerceAtLeast(1f)

            // Subtle horizontal guide lines
            val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 8f), 0f)
            listOf(0.25f, 0.5f, 0.75f, 1f).forEach { frac ->
                val y = padTop + usableH * (1f - frac)
                drawLine(
                    color = Color(0xFF23232E),
                    start = Offset(padX, y),
                    end = Offset(w - padX, y),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = if (frac < 1f) dashEffect else null
                )
            }

            val points = safeDays.mapIndexed { idx, day ->
                val x = padX + (usableW * (idx / 6f))
                val normY = (day.xpGained.toFloat() / maxXp.toFloat()).coerceIn(0f, 1f) * animProgress
                val y = padTop + usableH * (1f - normY)
                Offset(x, y)
            }

            if (points.size >= 2) {
                val curvePath = Path().apply {
                    moveTo(points[0].x, points[0].y)
                    for (i in 0 until points.lastIndex) {
                        val p0 = points[i]
                        val p1 = points[i + 1]
                        val midX = (p0.x + p1.x) / 2f
                        cubicTo(
                            midX, p0.y,
                            midX, p1.y,
                            p1.x, p1.y
                        )
                    }
                }

                val fillPath = Path().apply {
                    addPath(curvePath)
                    lineTo(points.last().x, padTop + usableH)
                    lineTo(points.first().x, padTop + usableH)
                    close()
                }

                // Soft luminous gradient below curve
                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            PureLumen.copy(alpha = 0.24f),
                            PureLumen.copy(alpha = 0.06f),
                            Color.Transparent
                        ),
                        startY = padTop,
                        endY = padTop + usableH
                    )
                )

                // Outer glow pass for smooth curve
                drawPath(
                    path = curvePath,
                    color = PureLumen.copy(alpha = 0.22f),
                    style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round)
                )

                // Crisp luminous white smooth curve
                drawPath(
                    path = curvePath,
                    color = PureLumen,
                    style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
                )
            }

            // Day data nodes along curve
            points.forEachIndexed { idx, pt ->
                val isSelected = idx == selectedIdx
                val isToday = safeDays[idx].isToday
                if (isSelected) {
                    drawCircle(
                        color = PureLumen.copy(alpha = 0.25f),
                        radius = 11.dp.toPx(),
                        center = pt
                    )
                }
                drawCircle(
                    color = ObsidianCard,
                    radius = if (isSelected || isToday) 5.5.dp.toPx() else 4.dp.toPx(),
                    center = pt
                )
                drawCircle(
                    color = PureLumen,
                    radius = if (isSelected || isToday) 5.5.dp.toPx() else 4.dp.toPx(),
                    center = pt,
                    style = Stroke(width = if (isSelected) 2.5.dp.toPx() else 1.8.dp.toPx())
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Interactive Day Selector Row (Sun .. Sat)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            safeDays.forEachIndexed { idx, day ->
                val isSelected = idx == selectedIdx
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isSelected) PureLumen else Color.Transparent)
                        .clickable { selectedIdx = idx }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = day.shortLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isSelected) ObsidianVoid else if (day.isToday) PureLumen else MutedAsh
                    )
                    Text(
                        text = "${day.tasksCompleted}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                        color = if (isSelected) ObsidianVoid else SilverText
                    )
                }
            }
        }
    }
}

@Composable
fun WeeklyFocusHoursSmoothCurveChart(
    days: List<WeeklyDayUi>,
    modifier: Modifier = Modifier
) {
    val safeDays = if (days.size == 7) days else defaultWeeklyDays()
    val defaultSelected = safeDays.indexOfFirst { it.isToday }.takeIf { it >= 0 } ?: 0
    var selectedIdx by rememberSaveable { mutableIntStateOf(defaultSelected) }
    val selectedDay = safeDays.getOrElse(selectedIdx) { safeDays.first() }

    val maxFocusSeconds = (safeDays.maxOfOrNull { it.focusSeconds } ?: 0L).coerceAtLeast(3600L)
    val animProgress by animateFloatAsState(
        targetValue = 1f,
        animationSpec = tween(durationMillis = 850, easing = FastOutSlowInEasing),
        label = "focus_hours_curve_reveal"
    )

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(ObsidianVoid)
                .border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = if (selectedDay.isToday) "${selectedDay.shortLabel.uppercase()} • TODAY" else selectedDay.shortLabel.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MutedAsh
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = if (selectedDay.focusSeconds > 0L) "${formatCompactDuration(selectedDay.focusSeconds)} deep focus" else "No focus logged",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SilverText
                )
            }
            Text(
                text = formatFocusHoursLabel(selectedDay.focusSeconds),
                style = MaterialTheme.typography.titleLarge.copy(fontFamily = MonoFontFamily),
                color = PureLumen
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        SmoothCurveCanvas(
            values = safeDays.map { it.focusSeconds.toFloat() / maxFocusSeconds.toFloat() },
            todayFlags = safeDays.map { it.isToday },
            selectedIdx = selectedIdx,
            animProgress = animProgress
        )

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            safeDays.forEachIndexed { idx, day ->
                val isSelected = idx == selectedIdx
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isSelected) PureLumen else Color.Transparent)
                        .clickable { selectedIdx = idx }
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = day.shortLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isSelected) ObsidianVoid else if (day.isToday) PureLumen else MutedAsh
                    )
                    Text(
                        text = formatShortHoursChip(day.focusSeconds),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                        color = if (isSelected) ObsidianVoid else SilverText
                    )
                }
            }
        }
    }
}

@Composable
fun WeeklyPersonalActivityChart(
    days: List<WeeklyDayUi>,
    modifier: Modifier = Modifier
) {
    val safeDays = if (days.size == 7) days else defaultWeeklyDays()
    val defaultSelected = safeDays.indexOfFirst { it.isToday }.takeIf { it >= 0 } ?: 0
    var selectedIdx by rememberSaveable { mutableIntStateOf(defaultSelected) }
    val selectedDay = safeDays.getOrElse(selectedIdx) { safeDays.first() }

    val maxPersonalTasks = (safeDays.maxOfOrNull { it.personalTasksCompleted } ?: 0).coerceAtLeast(3)
    val animProgress by animateFloatAsState(
        targetValue = 1f,
        animationSpec = tween(durationMillis = 850, easing = FastOutSlowInEasing),
        label = "personal_activity_curve_reveal"
    )

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(ObsidianVoid)
                .border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = if (selectedDay.isToday) "${selectedDay.shortLabel.uppercase()} • TODAY" else selectedDay.shortLabel.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MutedAsh
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${selectedDay.personalTasksCompleted} standalone activities",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SilverText
                )
            }
            Text(
                text = "+${selectedDay.personalXpGained} XP",
                style = MaterialTheme.typography.titleLarge.copy(fontFamily = MonoFontFamily),
                color = PureLumen
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        SmoothCurveCanvas(
            values = safeDays.map { it.personalTasksCompleted.toFloat() / maxPersonalTasks.toFloat() },
            todayFlags = safeDays.map { it.isToday },
            selectedIdx = selectedIdx,
            animProgress = animProgress
        )

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            safeDays.forEachIndexed { idx, day ->
                val isSelected = idx == selectedIdx
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isSelected) PureLumen else Color.Transparent)
                        .clickable { selectedIdx = idx }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = day.shortLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isSelected) ObsidianVoid else if (day.isToday) PureLumen else MutedAsh
                    )
                    Text(
                        text = "${day.personalTasksCompleted}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                        color = if (isSelected) ObsidianVoid else SilverText
                    )
                }
            }
        }
    }
}

@Composable
private fun SmoothCurveCanvas(
    values: List<Float>,
    todayFlags: List<Boolean>,
    selectedIdx: Int,
    animProgress: Float
) {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(152.dp)
    ) {
        val w = size.width
        val h = size.height
        val padX = 16.dp.toPx()
        val padTop = 16.dp.toPx()
        val padBottom = 16.dp.toPx()
        val usableW = (w - padX * 2f).coerceAtLeast(1f)
        val usableH = (h - padTop - padBottom).coerceAtLeast(1f)

        val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 8f), 0f)
        listOf(0.25f, 0.5f, 0.75f, 1f).forEach { frac ->
            val y = padTop + usableH * (1f - frac)
            drawLine(
                color = Color(0xFF23232E),
                start = Offset(padX, y),
                end = Offset(w - padX, y),
                strokeWidth = 1.dp.toPx(),
                pathEffect = if (frac < 1f) dashEffect else null
            )
        }

        val points = values.mapIndexed { idx, rawNorm ->
            val x = padX + (usableW * (idx / 6f))
            val normY = rawNorm.coerceIn(0f, 1f) * animProgress
            val y = padTop + usableH * (1f - normY)
            Offset(x, y)
        }

        if (points.size >= 2) {
            val curvePath = Path().apply {
                moveTo(points[0].x, points[0].y)
                for (i in 0 until points.lastIndex) {
                    val p0 = points[i]
                    val p1 = points[i + 1]
                    val midX = (p0.x + p1.x) / 2f
                    cubicTo(midX, p0.y, midX, p1.y, p1.x, p1.y)
                }
            }

            val fillPath = Path().apply {
                addPath(curvePath)
                lineTo(points.last().x, padTop + usableH)
                lineTo(points.first().x, padTop + usableH)
                close()
            }

            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        PureLumen.copy(alpha = 0.24f),
                        PureLumen.copy(alpha = 0.06f),
                        Color.Transparent
                    ),
                    startY = padTop,
                    endY = padTop + usableH
                )
            )
            drawPath(
                path = curvePath,
                color = PureLumen.copy(alpha = 0.22f),
                style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round)
            )
            drawPath(
                path = curvePath,
                color = PureLumen,
                style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
            )
        }

        points.forEachIndexed { idx, pt ->
            val isSelected = idx == selectedIdx
            val isToday = todayFlags.getOrElse(idx) { false }
            if (isSelected) {
                drawCircle(
                    color = PureLumen.copy(alpha = 0.25f),
                    radius = 11.dp.toPx(),
                    center = pt
                )
            }
            drawCircle(
                color = ObsidianCard,
                radius = if (isSelected || isToday) 5.5.dp.toPx() else 4.dp.toPx(),
                center = pt
            )
            drawCircle(
                color = PureLumen,
                radius = if (isSelected || isToday) 5.5.dp.toPx() else 4.dp.toPx(),
                center = pt,
                style = Stroke(width = if (isSelected) 2.5.dp.toPx() else 1.8.dp.toPx())
            )
        }
    }
}

private fun defaultWeeklyDays() = listOf(
    WeeklyDayUi(0, "Sun", 0, 0, 0L, 0, 0, false),
    WeeklyDayUi(1, "Mon", 0, 0, 0L, 0, 0, false),
    WeeklyDayUi(2, "Tue", 0, 0, 0L, 0, 0, false),
    WeeklyDayUi(3, "Wed", 0, 0, 0L, 0, 0, false),
    WeeklyDayUi(4, "Thu", 0, 0, 0L, 0, 0, false),
    WeeklyDayUi(5, "Fri", 0, 0, 0L, 0, 0, false),
    WeeklyDayUi(6, "Sat", 0, 0, 0L, 0, 0, false)
)

fun formatFocusHoursLabel(seconds: Long): String {
    val hours = seconds.coerceAtLeast(0L) / 3600.0
    return String.format(java.util.Locale.US, "%.1fh", hours)
}

private fun formatShortHoursChip(seconds: Long): String {
    val safe = seconds.coerceAtLeast(0L)
    return when {
        safe >= 3600L -> String.format(java.util.Locale.US, "%.1fh", safe / 3600.0)
        safe >= 60L -> "${safe / 60L}m"
        else -> "0m"
    }
}

