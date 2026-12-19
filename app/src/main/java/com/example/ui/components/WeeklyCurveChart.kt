package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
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
    val dayRolloverKey = safeDays.indexOfFirst { it.isToday }
    var selectedIdx by rememberSaveable(dayRolloverKey) { mutableIntStateOf(defaultSelected) }
    val safeSelectedIdx = selectedIdx.coerceIn(0, safeDays.lastIndex)
    val selectedDay = safeDays[safeSelectedIdx]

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
                val isSelected = idx == safeSelectedIdx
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

        // Interactive Day Selector Row (Mon .. Sun)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)
        ) {
            safeDays.forEachIndexed { idx, day ->
                val isSelected = idx == safeSelectedIdx
                Column(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .widthIn(min = 44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isSelected) PureLumen else Color.Transparent)
                        .clickable { selectedIdx = idx }
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = day.shortLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isSelected) ObsidianVoid else if (day.isToday) PureLumen else MutedAsh,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${day.tasksCompleted}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                        color = if (isSelected) ObsidianVoid else SilverText,
                        maxLines = 1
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
    val dayRolloverKey = safeDays.indexOfFirst { it.isToday }
    var selectedIdx by rememberSaveable(dayRolloverKey) { mutableIntStateOf(defaultSelected) }
    val safeSelectedIdx = selectedIdx.coerceIn(0, safeDays.lastIndex)
    val selectedDay = safeDays[safeSelectedIdx]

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
            selectedIdx = safeSelectedIdx,
            animProgress = animProgress
        )

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)
        ) {
            safeDays.forEachIndexed { idx, day ->
                val isSelected = idx == safeSelectedIdx
                Column(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .widthIn(min = 44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isSelected) PureLumen else Color.Transparent)
                        .clickable { selectedIdx = idx }
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = day.shortLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isSelected) ObsidianVoid else if (day.isToday) PureLumen else MutedAsh,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = formatShortHoursChip(day.focusSeconds),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                        color = if (isSelected) ObsidianVoid else SilverText,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

data class HabitAnalyticsPoint(
    val label: String,
    val actualValue: Double,
    val expectedValue: Double,
    val earnedXp: Int,
    val maxXp: Int,
    val isCurrent: Boolean = false
)

@Composable
fun HabitExpectedVsActualChart(
    points: List<HabitAnalyticsPoint>,
    isTimeHabit: Boolean,
    unitLabel: String,
    modifier: Modifier = Modifier
) {
    val safePoints = if (points.isNotEmpty()) points else listOf(
        HabitAnalyticsPoint("Today", 0.0, 1.0, 0, 10, true)
    )
    var selectedIdx by rememberSaveable(safePoints.size) {
        mutableIntStateOf((safePoints.indexOfFirst { it.isCurrent }.takeIf { it >= 0 } ?: safePoints.lastIndex).coerceAtLeast(0))
    }
    val safeIdx = selectedIdx.coerceIn(0, safePoints.lastIndex)
    val selected = safePoints[safeIdx]
    val maxVal = safePoints.maxOf { maxOf(it.actualValue, it.expectedValue) }.coerceAtLeast(1.0)
    val animProgress by animateFloatAsState(
        targetValue = 1f,
        animationSpec = tween(durationMillis = 750, easing = FastOutSlowInEasing),
        label = "habit_expected_actual_reveal"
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
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (selected.isCurrent) "${selected.label.uppercase()} • CURRENT" else selected.label.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MutedAsh
                )
                Spacer(modifier = Modifier.height(2.dp))
                val actualTxt = formatHabitMetricValue(selected.actualValue, isTimeHabit, unitLabel)
                val targetTxt = formatHabitMetricValue(selected.expectedValue, isTimeHabit, unitLabel)
                Text(
                    text = "Actual: $actualTxt  •  Target: $targetTxt",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SilverText
                )
            }
            val pct = if (selected.expectedValue > 0.0 && selected.expectedValue.isFinite() && selected.actualValue.isFinite()) {
                ((selected.actualValue / selected.expectedValue) * 100.0).roundToInt().coerceIn(0, 999)
            } else 0
            Text(
                text = "$pct%",
                style = MaterialTheme.typography.titleLarge.copy(fontFamily = MonoFontFamily),
                color = PureLumen
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(156.dp)
        ) {
            val w = size.width
            val h = size.height
            val padX = 16.dp.toPx()
            val padTop = 16.dp.toPx()
            val padBottom = 16.dp.toPx()
            val usableW = (w - padX * 2f).coerceAtLeast(1f)
            val usableH = (h - padTop - padBottom).coerceAtLeast(1f)
            val count = safePoints.size

            val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f)
            listOf(0.25f, 0.5f, 0.75f, 1f).forEach { frac ->
                val y = padTop + usableH * (1f - frac)
                drawLine(
                    color = Color(0xFF23232E),
                    start = Offset(padX, y),
                    end = Offset(w - padX, y),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = if (frac < 1f) dash else null
                )
            }

            fun xFor(idx: Int): Float {
                return if (count <= 1) padX + usableW / 2f else padX + usableW * (idx.toFloat() / (count - 1).toFloat())
            }

            val safeMax = if (maxVal.isFinite() && maxVal > 0.0) maxVal else 1.0
            val expectedPts = safePoints.mapIndexed { idx, p ->
                val rawNorm = if (p.expectedValue.isFinite()) (p.expectedValue / safeMax).toFloat() else 0f
                val norm = rawNorm.coerceIn(0f, 1f)
                Offset(xFor(idx), padTop + usableH * (1f - norm))
            }
            val actualPts = safePoints.mapIndexed { idx, p ->
                val rawNorm = if (p.actualValue.isFinite()) (p.actualValue / safeMax).toFloat() else 0f
                val norm = rawNorm.coerceIn(0f, 1f) * animProgress
                Offset(xFor(idx), padTop + usableH * (1f - norm))
            }

            if (expectedPts.size >= 2) {
                val expectedPath = Path().apply {
                    moveTo(expectedPts.first().x, expectedPts.first().y)
                    for (i in 1 until expectedPts.size) {
                        lineTo(expectedPts[i].x, expectedPts[i].y)
                    }
                }
                drawPath(
                    path = expectedPath,
                    color = SilverText.copy(alpha = 0.45f),
                    style = Stroke(width = 1.6.dp.toPx(), pathEffect = dash, cap = StrokeCap.Round)
                )
            }

            if (actualPts.size >= 2) {
                val curvePath = Path().apply {
                    moveTo(actualPts[0].x, actualPts[0].y)
                    for (i in 0 until actualPts.lastIndex) {
                        val p0 = actualPts[i]
                        val p1 = actualPts[i + 1]
                        val midX = (p0.x + p1.x) / 2f
                        cubicTo(midX, p0.y, midX, p1.y, p1.x, p1.y)
                    }
                }
                val fillPath = Path().apply {
                    addPath(curvePath)
                    lineTo(actualPts.last().x, padTop + usableH)
                    lineTo(actualPts.first().x, padTop + usableH)
                    close()
                }
                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(PureLumen.copy(alpha = 0.24f), PureLumen.copy(alpha = 0.05f), Color.Transparent),
                        startY = padTop,
                        endY = padTop + usableH
                    )
                )
                drawPath(
                    path = curvePath,
                    color = PureLumen,
                    style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                )
            }

            actualPts.forEachIndexed { idx, pt ->
                val isSel = idx == safeIdx
                if (isSel) {
                    drawCircle(color = PureLumen.copy(alpha = 0.22f), radius = 10.dp.toPx(), center = pt)
                }
                drawCircle(color = ObsidianCard, radius = if (isSel) 5.dp.toPx() else 3.5.dp.toPx(), center = pt)
                drawCircle(
                    color = PureLumen,
                    radius = if (isSel) 5.dp.toPx() else 3.5.dp.toPx(),
                    center = pt,
                    style = Stroke(width = if (isSel) 2.4.dp.toPx() else 1.5.dp.toPx())
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)
        ) {
            safePoints.forEachIndexed { idx, pt ->
                val isSel = idx == safeIdx
                Column(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .widthIn(min = 44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isSel) PureLumen else Color.Transparent)
                        .clickable { selectedIdx = idx }
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = pt.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isSel) ObsidianVoid else if (pt.isCurrent) PureLumen else MutedAsh,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun HabitXpTrendChart(
    points: List<HabitAnalyticsPoint>,
    modifier: Modifier = Modifier
) {
    val safePoints = if (points.isNotEmpty()) points else listOf(
        HabitAnalyticsPoint("Today", 0.0, 1.0, 0, 10, true)
    )
    var selectedIdx by rememberSaveable(safePoints.size) {
        mutableIntStateOf((safePoints.indexOfFirst { it.isCurrent }.takeIf { it >= 0 } ?: safePoints.lastIndex).coerceAtLeast(0))
    }
    val safeIdx = selectedIdx.coerceIn(0, safePoints.lastIndex)
    val selected = safePoints[safeIdx]
    val maxXp = safePoints.maxOf { maxOf(it.earnedXp, it.maxXp) }.coerceAtLeast(10)
    val animProgress by animateFloatAsState(
        targetValue = 1f,
        animationSpec = tween(durationMillis = 750, easing = FastOutSlowInEasing),
        label = "habit_xp_curve_reveal"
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
                    text = if (selected.isCurrent) "${selected.label.uppercase()} • TODAY" else "${selected.label.uppercase()} • HABIT XP",
                    style = MaterialTheme.typography.labelSmall,
                    color = MutedAsh
                )
                Text(
                    text = "Separate from XP Bottle",
                    style = MaterialTheme.typography.bodySmall,
                    color = SilverText
                )
            }
            Text(
                text = "+${selected.earnedXp} H-XP",
                style = MaterialTheme.typography.titleLarge.copy(fontFamily = MonoFontFamily),
                color = PureLumen
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        val safeMaxXp = if (maxXp > 0) maxXp.toFloat() else 10f
        val normalizedValues = safePoints.map {
            val raw = it.earnedXp.toFloat() / safeMaxXp
            if (raw.isFinite()) raw.coerceIn(0f, 1f) else 0f
        }

        SmoothCurveCanvas(
            values = normalizedValues,
            todayFlags = safePoints.map { it.isCurrent },
            selectedIdx = safeIdx.coerceIn(0, normalizedValues.lastIndex),
            animProgress = animProgress
        )

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)
        ) {
            safePoints.forEachIndexed { idx, pt ->
                val isSel = idx == safeIdx
                Column(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .widthIn(min = 44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isSel) PureLumen else Color.Transparent)
                        .clickable { selectedIdx = idx }
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = pt.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isSel) ObsidianVoid else if (pt.isCurrent) PureLumen else MutedAsh,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${pt.earnedXp}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                        color = if (isSel) ObsidianVoid else SilverText,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

private fun formatHabitMetricValue(value: Double, isTimeHabit: Boolean, unitLabel: String): String {
    return if (isTimeHabit) {
        formatCompactDuration(value.toLong().coerceAtLeast(0L))
    } else {
        val num = if (kotlin.math.abs(value - value.toLong()) < 1e-4) {
            value.toLong().toString()
        } else {
            String.format(java.util.Locale.US, "%.1f", value)
        }
        if (unitLabel.isBlank()) num else "$num $unitLabel"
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
            val xFraction = computeNormalizedChartXFraction(idx, values.size)
            val x = padX + (usableW * xFraction)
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
    WeeklyDayUi(0, "Mon", 0, 0, 0L, false),
    WeeklyDayUi(1, "Tue", 0, 0, 0L, false),
    WeeklyDayUi(2, "Wed", 0, 0, 0L, false),
    WeeklyDayUi(3, "Thu", 0, 0, 0L, false),
    WeeklyDayUi(4, "Fri", 0, 0, 0L, false),
    WeeklyDayUi(5, "Sat", 0, 0, 0L, false),
    WeeklyDayUi(6, "Sun", 0, 0, 0L, false)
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

internal fun computeNormalizedChartXFraction(index: Int, count: Int): Float {
    if (count <= 1) return 0.5f
    return (index.toFloat() / (count - 1).toFloat()).coerceIn(0f, 1f)
}

