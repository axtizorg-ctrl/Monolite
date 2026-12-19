package com.example.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.example.data.MoneyAllocationEntity
import com.example.data.MoneyMath
import com.example.ui.MoneyUiState
import com.example.ui.MonoliteUiState
import com.example.ui.components.MonolitePillButton
import com.example.ui.components.styledNumbers
import com.example.ui.theme.DimGraphite
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.MutedAsh
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianBorderSubtle
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.PureLumen
import com.example.ui.theme.SilverText
import com.example.ui.theme.SoftLumen
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

private val AllocationLuminancePalette = listOf(
    PureLumen,
    Color(0xFFD4D4DE),
    Color(0xFFA2A2B2),
    Color(0xFF767686),
    Color(0xFF535362),
    Color(0xFF3E3E4B)
)

private fun sliceColorForIndex(index: Int): Color =
    AllocationLuminancePalette[index % AllocationLuminancePalette.size]

private fun formatMoney(amount: Double, symbol: String): String =
    MoneyMath.formatMoney(amount, symbol)

private fun isValidDecimalInput(input: String): Boolean =
    MoneyMath.isValidDecimalInput(input)

private fun formatEditableNumber(amount: Double): String =
    MoneyMath.formatEditableNumber(amount)

@Composable
fun MoneyScreen(
    uiState: MonoliteUiState,
    onSaveBudget: (totalAmount: Double, currencySymbol: String) -> Unit,
    onAddAllocation: (category: String, amount: Double, note: String) -> Unit,
    onUpdateAllocation: (MoneyAllocationEntity, category: String, amount: Double, note: String) -> Unit,
    onDeleteAllocation: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val money = uiState.money
    var showBudgetDialog by remember { mutableStateOf(false) }
    var showAddAllocationDialog by remember { mutableStateOf(false) }
    var editingAllocation by remember { mutableStateOf<MoneyAllocationEntity?>(null) }
    var pendingDeleteAllocation by remember { mutableStateOf<MoneyAllocationEntity?>(null) }
    var selectedSliceIndex by remember { mutableStateOf<Int?>(null) }

    Box(modifier = modifier.fillMaxSize()) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isWide = maxWidth >= 660.dp

            if (isWide) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp, vertical = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState())
                            .padding(bottom = 84.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        MoneyHeaderRow(
                            money = money,
                            onEditBudget = { showBudgetDialog = true }
                        )
                        CapitalSummaryCard(
                            money = money,
                            onEditBudget = { showBudgetDialog = true }
                        )
                        MoneyDistributionGraphCard(
                            money = money,
                            selectedIndex = selectedSliceIndex,
                            onSelectSlice = { idx ->
                                selectedSliceIndex = if (selectedSliceIndex == idx) null else idx
                            }
                        )
                    }

                    AllocationsColumn(
                        money = money,
                        selectedIndex = selectedSliceIndex,
                        onSelectSlice = { idx ->
                            selectedSliceIndex = if (selectedSliceIndex == idx) null else idx
                        },
                        onAddEmpty = { showAddAllocationDialog = true },
                        onEditAllocation = { editingAllocation = it },
                        onDeleteAllocation = { pendingDeleteAllocation = it },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 640.dp)
                        .align(Alignment.TopCenter),
                    contentPadding = PaddingValues(
                        start = 20.dp,
                        end = 20.dp,
                        top = 14.dp,
                        bottom = 110.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    item {
                        MoneyHeaderRow(
                            money = money,
                            onEditBudget = { showBudgetDialog = true }
                        )
                    }

                    item {
                        CapitalSummaryCard(
                            money = money,
                            onEditBudget = { showBudgetDialog = true }
                        )
                    }

                    item {
                        MoneyDistributionGraphCard(
                            money = money,
                            selectedIndex = selectedSliceIndex,
                            onSelectSlice = { idx ->
                                selectedSliceIndex = if (selectedSliceIndex == idx) null else idx
                            }
                        )
                    }

                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "YOUR ALLOCATIONS",
                                style = MaterialTheme.typography.labelSmall,
                                color = MutedAsh
                            )
                            Text(
                                text = styledNumbers("${money.allocations.size} buckets"),
                                style = MaterialTheme.typography.labelMedium,
                                color = SilverText
                            )
                        }
                    }

                    if (money.allocations.isEmpty()) {
                        item {
                            EmptyAllocationCard(onAdd = { showAddAllocationDialog = true })
                        }
                    } else {
                        val baseTotal = maxOf(money.totalAmount, money.allocatedTotal, 1.0)
                        itemsIndexed(
                            items = money.allocations,
                            key = { _, item -> item.id }
                        ) { idx, allocation ->
                            AllocationRowCard(
                                allocation = allocation,
                                currencySymbol = money.currencySymbol,
                                baseTotal = baseTotal,
                                swatchColor = sliceColorForIndex(idx),
                                isSelected = selectedSliceIndex == idx,
                                onSelect = {
                                    selectedSliceIndex = if (selectedSliceIndex == idx) null else idx
                                },
                                onEdit = { editingAllocation = allocation },
                                onDelete = { pendingDeleteAllocation = allocation }
                            )
                        }
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = { showAddAllocationDialog = true },
            containerColor = PureLumen,
            contentColor = ObsidianVoid,
            shape = RoundedCornerShape(50),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 20.dp, bottom = 20.dp)
                .testTag("add_allocation_button")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(imageVector = Icons.Filled.Add, contentDescription = null)
                Text(
                    text = "Allocate",
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }

    if (showBudgetDialog) {
        BudgetEditorDialog(
            initialAmount = money.totalAmount,
            initialCurrency = money.currencySymbol,
            onDismiss = { showBudgetDialog = false },
            onConfirm = { total, symbol ->
                onSaveBudget(total, symbol)
                showBudgetDialog = false
            }
        )
    }

    if (showAddAllocationDialog) {
        AllocationEditorDialog(
            currencySymbol = money.currencySymbol,
            remainingHint = money.remainingAmount,
            onDismiss = { showAddAllocationDialog = false },
            onConfirm = { category, amount, note ->
                onAddAllocation(category, amount, note)
                showAddAllocationDialog = false
            }
        )
    }

    editingAllocation?.let { target ->
        AllocationEditorDialog(
            existing = target,
            currencySymbol = money.currencySymbol,
            remainingHint = money.remainingAmount + target.amount,
            onDismiss = { editingAllocation = null },
            onConfirm = { category, amount, note ->
                onUpdateAllocation(target, category, amount, note)
                editingAllocation = null
            }
        )
    }

    pendingDeleteAllocation?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteAllocation = null },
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
                    text = "Delete Allocation?",
                    style = MaterialTheme.typography.titleLarge
                )
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        text = "Permanently remove \"${target.category}\" (${formatMoney(target.amount, money.currencySymbol)})?",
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
                        pendingDeleteAllocation = null
                        onDeleteAllocation(target.id)
                    },
                    modifier = Modifier.testTag("confirm_delete_allocation_button")
                )
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingDeleteAllocation = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel", color = SilverText)
                }
            }
        )
    }
}

@Composable
private fun MoneyHeaderRow(
    money: MoneyUiState,
    onEditBudget: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column {
            Text(
                text = "MONEY MANAGEMENT",
                style = MaterialTheme.typography.labelSmall,
                color = MutedAsh
            )
            Text(
                text = "Capital Allocation",
                style = MaterialTheme.typography.headlineMedium,
                color = PureLumen
            )
        }
        Row(
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(50))
                .background(ObsidianElevated)
                .border(1.dp, ObsidianBorder, RoundedCornerShape(50))
                .clickable(onClick = onEditBudget)
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .testTag("edit_total_money_button"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.AccountBalanceWallet,
                contentDescription = "Set total money",
                tint = PureLumen,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = if (money.totalAmount > 0.0) "Edit Total" else "Set Total",
                style = MaterialTheme.typography.labelMedium,
                color = PureLumen
            )
        }
    }
}

@Composable
private fun CapitalSummaryCard(
    money: MoneyUiState,
    onEditBudget: () -> Unit
) {
    val allocatedPct = MoneyMath.computePercentageInt(money.allocatedTotal, money.totalAmount)
    val formattedTotal = formatMoney(money.totalAmount, money.currencySymbol)
    val density = androidx.compose.ui.platform.LocalDensity.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(ObsidianCard)
            .border(1.dp, ObsidianBorder, RoundedCornerShape(22.dp))
            .clickable(onClick = onEditBudget)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val fontScale = density.fontScale.coerceAtLeast(1f)
            val useStackedAllotted = formattedTotal.length >= 12 || maxWidth < 260.dp
            val reservedForBadgeDp = if (useStackedAllotted) 0f else 108f
            val availableTotalDp = (maxWidth.value - reservedForBadgeDp).coerceAtLeast(120f)
            val charCount = formattedTotal.length.coerceAtLeast(1)
            val maxScaledSp = (availableTotalDp / (charCount * 0.82f * fontScale)).coerceIn(13f, 30f)
            val targetSp = when {
                formattedTotal.length >= 12 -> minOf(maxScaledSp, 24f)
                else -> minOf(maxScaledSp, 30f)
            }
            val totalStyle = MaterialTheme.typography.displaySmall.copy(
                fontFamily = MonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = targetSp.sp,
                lineHeight = (targetSp + 6f).sp,
                letterSpacing = if (targetSp < 24f) (-0.2).sp else (-0.6).sp
            )

            if (useStackedAllotted) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "TOTAL AVAILABLE MONEY",
                            style = MaterialTheme.typography.labelSmall,
                            color = MutedAsh,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (money.totalAmount > 0.0) "$allocatedPct% allotted" else "Tap to set",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (money.isOverAllocated) PureLumen else SilverText,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = formattedTotal,
                        style = totalStyle,
                        color = PureLumen,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("capital_total_amount_text")
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "TOTAL AVAILABLE MONEY",
                            style = MaterialTheme.typography.labelSmall,
                            color = MutedAsh,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = formattedTotal,
                            style = totalStyle,
                            color = PureLumen,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("capital_total_amount_text")
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = styledNumbers(if (money.totalAmount > 0.0) "$allocatedPct% allotted" else "Tap to set"),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (money.isOverAllocated) PureLumen else SilverText,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SummaryMetricTile(
                label = "ALLOCATED",
                value = formatMoney(money.allocatedTotal, money.currencySymbol),
                highlighted = false,
                modifier = Modifier.weight(1f)
            )
            SummaryMetricTile(
                label = if (money.isOverAllocated) "OVER BUDGET" else "UNALLOCATED",
                value = if (money.isOverAllocated) {
                    formatMoney(abs(money.remainingAmount), money.currencySymbol)
                } else {
                    formatMoney(money.remainingAmount.coerceAtLeast(0.0), money.currencySymbol)
                },
                highlighted = money.isOverAllocated,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun SummaryMetricTile(
    label: String,
    value: String,
    highlighted: Boolean,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(ObsidianVoid)
            .border(
                width = 1.dp,
                color = if (highlighted) PureLumen.copy(alpha = 0.7f) else ObsidianBorderSubtle,
                shape = RoundedCornerShape(14.dp)
            )
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (highlighted) PureLumen else MutedAsh
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFontFamily),
            color = PureLumen,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MoneyDistributionGraphCard(
    money: MoneyUiState,
    selectedIndex: Int?,
    onSelectSlice: (Int) -> Unit
) {
    val allocations = money.allocations
    val totalBase = maxOf(
        MoneyMath.sanitizeAmount(money.totalAmount),
        MoneyMath.sanitizeAmount(money.allocatedTotal)
    )
    val unallocated = (MoneyMath.sanitizeAmount(money.totalAmount) - MoneyMath.sanitizeAmount(money.allocatedTotal))
        .coerceAtLeast(0.0)

    val sweepProgress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        sweepProgress.animateTo(1f, tween(700, easing = FastOutSlowInEasing))
    }

    val selectedAlloc = selectedIndex?.let { allocations.getOrNull(it) }
    val centerTitle = selectedAlloc?.category ?: "ALLOCATED"
    val centerAmount = selectedAlloc?.let { MoneyMath.formatCompactMoney(it.amount, money.currencySymbol) }
        ?: MoneyMath.formatCompactMoney(money.allocatedTotal, money.currencySymbol)
    val centerSub = if (selectedAlloc != null && totalBase > 0.0) {
        "${MoneyMath.computePercentageInt(selectedAlloc.amount, totalBase)}% of money"
    } else if (money.totalAmount > 0.0) {
        "${MoneyMath.computePercentageInt(money.allocatedTotal, money.totalAmount)}% of total"
    } else {
        "${allocations.size} items"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(ObsidianCard)
            .border(1.dp, ObsidianBorder, RoundedCornerShape(22.dp))
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "WHERE YOUR MONEY GOES",
                    style = MaterialTheme.typography.labelSmall,
                    color = MutedAsh
                )
                Text(
                    text = "Allocation Graph",
                    style = MaterialTheme.typography.titleLarge,
                    color = PureLumen
                )
            }
            if (selectedAlloc != null) {
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(50))
                        .background(ObsidianElevated)
                        .clickable { onSelectSlice(selectedIndex) }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Clear focus",
                        style = MaterialTheme.typography.labelMedium,
                        color = SilverText,
                        maxLines = 1
                    )
                }
            }
        }

        if (totalBase <= 0.0 || allocations.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(176.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.size(152.dp)) {
                    drawArc(
                        color = DimGraphite.copy(alpha = 0.5f),
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        style = Stroke(width = 22.dp.toPx(), cap = StrokeCap.Butt)
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = formatMoney(0.0, money.currencySymbol),
                        style = MaterialTheme.typography.titleLarge.copy(fontFamily = MonoFontFamily),
                        color = SilverText
                    )
                    Text(
                        text = "Add money & allocations",
                        style = MaterialTheme.typography.labelSmall,
                        color = MutedAsh
                    )
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp),
                contentAlignment = Alignment.Center
            ) {
                val sliceAmounts = remember(allocations) { allocations.map { it.amount } }
                Canvas(
                    modifier = Modifier
                        .size(186.dp)
                        .pointerInput(sliceAmounts, totalBase, selectedIndex) {
                            detectTapGestures { tapOffset ->
                                val hit = hitTestDonutSliceIndex(
                                    tapX = tapOffset.x,
                                    tapY = tapOffset.y,
                                    canvasWidth = size.width.toFloat(),
                                    canvasHeight = size.height.toFloat(),
                                    sliceAmounts = sliceAmounts,
                                    totalBase = totalBase,
                                    innerRadiusFraction = 0.42f,
                                    outerRadiusFraction = 1.0f
                                )
                                if (hit != null) {
                                    onSelectSlice(hit)
                                } else if (selectedIndex != null) {
                                    onSelectSlice(selectedIndex)
                                }
                            }
                        }
                ) {
                    val strokePx = 24.dp.toPx()
                    val selectedStrokePx = 30.dp.toPx()
                    val pad = selectedStrokePx / 2f + 2.dp.toPx()
                    val arcSize = Size(size.width - pad * 2f, size.height - pad * 2f)
                    val topLeft = Offset(pad, pad)

                    // Base ring
                    drawArc(
                        color = ObsidianElevated,
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx)
                    )

                    var currentAngle = -90f
                    val gapDegrees = if (allocations.size > 1 || unallocated > 0.0) 2.5f else 0f

                    allocations.forEachIndexed { idx, alloc ->
                        val rawSweep = (MoneyMath.computeFractionFloat(alloc.amount, totalBase) * 360f) * sweepProgress.value
                        val drawSweep = rawSweep - gapDegrees
                        if (drawSweep > 0.25f) {
                            val isSel = selectedIndex == idx
                            val alpha = if (selectedIndex == null || isSel) 1f else 0.34f
                            drawArc(
                                color = sliceColorForIndex(idx).copy(alpha = alpha),
                                startAngle = currentAngle,
                                sweepAngle = drawSweep,
                                useCenter = false,
                                topLeft = topLeft,
                                size = arcSize,
                                style = Stroke(
                                    width = if (isSel) selectedStrokePx else strokePx,
                                    cap = StrokeCap.Butt
                                )
                            )
                        }
                        currentAngle += rawSweep
                    }

                    if (unallocated > 0.0 && totalBase > 0.0) {
                        val rawSweep = (MoneyMath.computeFractionFloat(unallocated, totalBase) * 360f) * sweepProgress.value
                        val drawSweep = rawSweep - gapDegrees
                        if (drawSweep > 0.25f) {
                            drawArc(
                                color = DimGraphite.copy(alpha = 0.5f),
                                startAngle = currentAngle,
                                sweepAngle = drawSweep,
                                useCenter = false,
                                topLeft = topLeft,
                                size = arcSize,
                                style = Stroke(width = strokePx * 0.72f, cap = StrokeCap.Butt)
                            )
                        }
                    }
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(horizontal = 32.dp)
                ) {
                    Text(
                        text = centerTitle.uppercase(Locale.US),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = MutedAsh,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = centerAmount,
                        style = MaterialTheme.typography.titleLarge.copy(fontFamily = MonoFontFamily),
                        color = PureLumen,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = styledNumbers(centerSub),
                        style = MaterialTheme.typography.labelSmall,
                        color = SilverText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Proportional distribution bar list
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                allocations.forEachIndexed { idx, alloc ->
                    val fraction = MoneyMath.computeFractionFloat(alloc.amount, totalBase)
                    val animatedFrac by animateFloatAsState(
                        targetValue = fraction,
                        animationSpec = tween(600, easing = FastOutSlowInEasing),
                        label = "bar_$idx"
                    )
                    val pct = MoneyMath.computePercentageInt(alloc.amount, totalBase)
                    val isSel = selectedIndex == idx

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onSelectSlice(idx) }
                            .padding(vertical = 2.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(9.dp)
                                        .clip(CircleShape)
                                        .background(sliceColorForIndex(idx))
                                )
                                Text(
                                    text = alloc.category,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (isSel || selectedIndex == null) PureLumen else SilverText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "${formatMoney(alloc.amount, money.currencySymbol)} • $pct%",
                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                                color = SilverText,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(50))
                                .background(ObsidianVoid)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(animatedFrac)
                                    .clip(RoundedCornerShape(50))
                                    .background(sliceColorForIndex(idx))
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AllocationsColumn(
    money: MoneyUiState,
    selectedIndex: Int?,
    onSelectSlice: (Int) -> Unit,
    onAddEmpty: () -> Unit,
    onEditAllocation: (MoneyAllocationEntity) -> Unit,
    onDeleteAllocation: (MoneyAllocationEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val baseTotal = maxOf(money.totalAmount, money.allocatedTotal, 1.0)
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(top = 4.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (money.allocations.isEmpty()) {
            item { EmptyAllocationCard(onAdd = onAddEmpty) }
        } else {
            itemsIndexed(
                items = money.allocations,
                key = { _, item -> item.id }
            ) { idx, item ->
                AllocationRowCard(
                    allocation = item,
                    currencySymbol = money.currencySymbol,
                    baseTotal = baseTotal,
                    swatchColor = sliceColorForIndex(idx),
                    isSelected = selectedIndex == idx,
                    onSelect = { onSelectSlice(idx) },
                    onEdit = { onEditAllocation(item) },
                    onDelete = { onDeleteAllocation(item) }
                )
            }
        }
    }
}

@Composable
private fun AllocationRowCard(
    allocation: MoneyAllocationEntity,
    currencySymbol: String,
    baseTotal: Double,
    swatchColor: Color,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val pct = MoneyMath.computePercentageInt(allocation.amount, baseTotal)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(if (isSelected) ObsidianElevated else ObsidianCard)
            .border(
                width = 1.dp,
                color = if (isSelected) PureLumen.copy(alpha = 0.65f) else ObsidianBorderSubtle,
                shape = RoundedCornerShape(18.dp)
            )
            .clickable(onClick = onSelect)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag("allocation_card_${allocation.id}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(12.dp)
                .clip(CircleShape)
                .background(swatchColor)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = allocation.category,
                style = MaterialTheme.typography.titleMedium,
                color = PureLumen,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "${formatMoney(allocation.amount, currencySymbol)} ($pct%)",
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                    color = SoftLumen,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (allocation.note.isNotBlank()) Modifier.weight(1f, fill = false) else Modifier
                )
                if (allocation.note.isNotBlank()) {
                    Text(
                        text = "• ${allocation.note}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MutedAsh,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
            }
        }
        IconButton(onClick = onEdit) {
            Icon(
                imageVector = Icons.Outlined.Edit,
                contentDescription = "Edit allocation",
                tint = SilverText,
                modifier = Modifier.size(18.dp)
            )
        }
        IconButton(
            onClick = onDelete,
            modifier = Modifier.testTag("allocation_delete_button_${allocation.id}")
        ) {
            Icon(
                imageVector = Icons.Outlined.DeleteOutline,
                contentDescription = "Delete allocation",
                tint = MutedAsh,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun EmptyAllocationCard(onAdd: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(ObsidianCard)
            .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(20.dp))
            .clickable(onClick = onAdd)
            .padding(22.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "No allocations yet",
            style = MaterialTheme.typography.titleMedium,
            color = PureLumen
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Set how much money you have and allot portions to your own categories like Rent, Savings, Food, or Gear.",
            style = MaterialTheme.typography.bodyMedium,
            color = MutedAsh
        )
    }
}

@Composable
private fun moneyDialogFieldColors() = OutlinedTextFieldDefaults.colors(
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
private fun BudgetEditorDialog(
    initialAmount: Double,
    initialCurrency: String,
    onDismiss: () -> Unit,
    onConfirm: (Double, String) -> Unit
) {
    var amountText by rememberSaveable(initialAmount) {
        mutableStateOf(formatEditableNumber(initialAmount))
    }
    var currency by rememberSaveable(initialCurrency) { mutableStateOf(initialCurrency) }
    val parsed = MoneyMath.parseValidAmount(amountText)
    val valid = parsed != null && parsed >= 0.0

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
            Text(
                text = "Set Total Money",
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
                Text(
                    text = "Enter how much total money you have to allocate across your categories.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SilverText
                )
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { input ->
                        if (isValidDecimalInput(input)) {
                            amountText = input
                        }
                    },
                    label = { Text("Total Amount ($currency)") },
                    placeholder = { Text("e.g. 2500") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    colors = moneyDialogFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("budget_amount_input")
                )
                Text(
                    text = "Currency",
                    style = MaterialTheme.typography.labelSmall,
                    color = MutedAsh
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("$", "₹", "€", "£").forEach { sym ->
                        val selected = currency == sym
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) PureLumen else ObsidianElevated)
                                .border(1.dp, if (selected) PureLumen else ObsidianBorder, RoundedCornerShape(10.dp))
                                .clickable { currency = sym }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = sym,
                                style = MaterialTheme.typography.titleMedium,
                                color = if (selected) ObsidianVoid else PureLumen
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            MonolitePillButton(
                text = "Save",
                filled = valid,
                onClick = {
                    if (parsed != null && parsed >= 0.0) {
                        onConfirm(parsed, currency)
                    }
                },
                modifier = Modifier.testTag("confirm_budget_button")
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
private fun AllocationEditorDialog(
    existing: MoneyAllocationEntity? = null,
    currencySymbol: String,
    remainingHint: Double,
    onDismiss: () -> Unit,
    onConfirm: (category: String, amount: Double, note: String) -> Unit
) {
    val draftKey = existing?.id ?: -1L
    var category by rememberSaveable(draftKey) { mutableStateOf(existing?.category ?: "") }
    var amountText by rememberSaveable(draftKey) {
        mutableStateOf(existing?.let { formatEditableNumber(it.amount) } ?: "")
    }
    var note by rememberSaveable(draftKey) { mutableStateOf(existing?.note ?: "") }
    val parsedAmount = MoneyMath.parseValidAmount(amountText) ?: 0.0
    val valid = category.isNotBlank() && parsedAmount > 0.0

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
            Text(
                text = if (existing == null) "Allocate Money" else "Edit Allocation",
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
                    value = category,
                    onValueChange = { category = it },
                    label = { Text("Category Name") },
                    placeholder = { Text("e.g. Savings, Rent, Food, Travel") },
                    singleLine = true,
                    colors = moneyDialogFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("allocation_category_input")
                )
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { input ->
                        if (isValidDecimalInput(input)) {
                            amountText = input
                        }
                    },
                    label = { Text("Amount ($currencySymbol)") },
                    placeholder = {
                        Text(
                            if (remainingHint > 0.0) {
                                "Available: ${formatMoney(remainingHint, currencySymbol)}"
                            } else "e.g. 500"
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    colors = moneyDialogFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("allocation_amount_input")
                )
                if (remainingHint > 0.0) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Remaining: ${formatMoney(remainingHint, currencySymbol)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MutedAsh,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(50))
                                .background(ObsidianElevated)
                                .border(1.dp, ObsidianBorder, RoundedCornerShape(50))
                                .clickable {
                                    amountText = formatEditableNumber(remainingHint)
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .testTag("fill_remaining_allocation_button")
                        ) {
                            Text(
                                text = "Fill Remaining",
                                style = MaterialTheme.typography.labelSmall,
                                color = PureLumen,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Note (Optional)") },
                    placeholder = { Text("e.g. Monthly reserve") },
                    singleLine = true,
                    colors = moneyDialogFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            MonolitePillButton(
                text = if (existing == null) "Add" else "Save",
                filled = valid,
                onClick = {
                    if (valid) {
                        onConfirm(category.trim(), parsedAmount, note.trim())
                    }
                },
                modifier = Modifier.testTag("confirm_allocation_button")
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

internal fun hitTestDonutSliceIndex(
    tapX: Float,
    tapY: Float,
    canvasWidth: Float,
    canvasHeight: Float,
    sliceAmounts: List<Double>,
    totalBase: Double,
    innerRadiusFraction: Float = 0.42f,
    outerRadiusFraction: Float = 1.0f
): Int? {
    if (sliceAmounts.isEmpty() || !totalBase.isFinite() || totalBase <= 0.0 || canvasWidth <= 0f || canvasHeight <= 0f) {
        return null
    }
    val cx = canvasWidth / 2f
    val cy = canvasHeight / 2f
    val maxRadius = minOf(cx, cy)
    val dx = tapX - cx
    val dy = tapY - cy
    val dist = hypot(dx, dy)
    if (dist < maxRadius * innerRadiusFraction || dist > maxRadius * outerRadiusFraction) {
        return null
    }
    // Convert angle so 0° is at 12 o'clock (-90° canvas angle) and increases clockwise in [0, 360).
    var angleFromTop = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())) + 90.0
    if (angleFromTop < 0.0) angleFromTop += 360.0
    if (angleFromTop >= 360.0) angleFromTop -= 360.0

    var cursor = 0.0
    sliceAmounts.forEachIndexed { idx, amount ->
        if (!amount.isFinite() || amount <= 0.0) return@forEachIndexed
        val sweep = (amount / totalBase) * 360.0
        if (angleFromTop >= cursor && angleFromTop < cursor + sweep) {
            return idx
        }
        cursor += sweep
    }
    return null
}
