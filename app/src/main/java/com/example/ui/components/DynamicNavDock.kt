package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.example.R
import com.example.ui.NAV_DOCK_PINNED_COUNT
import com.example.ui.NavDestinationSpec
import com.example.ui.NavDockConfig
import com.example.ui.theme.DimGraphite
import com.example.ui.theme.MutedAsh
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianBorderSubtle
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.PureLumen
import com.example.ui.theme.SilverText
import com.example.ui.theme.SoftLumen
import kotlinx.coroutines.delay

/**
 * Floating obsidian glass dock showing exactly 4 customizable pinned tabs
 * plus a dynamic 5th "More" slot that adapts to active overflow routes and
 * launches the floating destinations popup window.
 */
@Composable
fun DynamicFloatingNavDock(
    currentRoute: String,
    dockConfig: NavDockConfig,
    isMoreMenuOpen: Boolean,
    onNavigate: (String) -> Unit,
    onToggleMoreMenu: () -> Unit,
    onDismissMoreMenu: () -> Unit,
    onOpenCustomize: (preselectedSlotRoute: String?) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val pinnedDestinations = dockConfig.pinnedDestinations
    val moreDestinations = dockConfig.moreDestinations
    val activeMoreDestination = remember(currentRoute, moreDestinations) {
        moreDestinations.find { it.route == currentRoute }
    }

    val selectedIndex = remember(currentRoute, pinnedDestinations, isMoreMenuOpen) {
        if (isMoreMenuOpen) {
            NAV_DOCK_PINNED_COUNT
        } else {
            val pinnedIdx = pinnedDestinations.indexOfFirst { it.route == currentRoute }
            if (pinnedIdx >= 0) pinnedIdx else NAV_DOCK_PINNED_COUNT
        }
    }

    val totalSlots = NAV_DOCK_PINNED_COUNT + 1

    Box(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(
                WindowInsets.navigationBars.union(
                    WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)
                )
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        // Soft ambient bottom haze behind floating pill so content scrolls beneath cleanly
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
                .shadow(
                    elevation = 24.dp,
                    shape = RoundedCornerShape(32.dp),
                    ambientColor = PureLumen.copy(alpha = 0.08f),
                    spotColor = Color.Black.copy(alpha = 0.9f)
                )
                .clip(RoundedCornerShape(32.dp))
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            ObsidianElevated.copy(alpha = 0.95f),
                            ObsidianCard.copy(alpha = 0.97f),
                            ObsidianSurface.copy(alpha = 0.99f)
                        )
                    )
                )
                .border(
                    width = 1.dp,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            PureLumen.copy(alpha = 0.18f),
                            ObsidianBorder.copy(alpha = 0.85f),
                            ObsidianBorderSubtle
                        )
                    ),
                    shape = RoundedCornerShape(32.dp)
                )
                .drawBehind {
                    // Subtle specular sheen along top edge of the dock glass
                    drawLine(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                Color.Transparent,
                                PureLumen.copy(alpha = 0.22f),
                                Color.Transparent
                            )
                        ),
                        start = Offset(size.width * 0.18f, 1.dp.toPx()),
                        end = Offset(size.width * 0.82f, 1.dp.toPx()),
                        strokeWidth = 1.dp.toPx()
                    )
                }
                .padding(5.dp)
        ) {
            BoxWithConstraints(
                modifier = Modifier.fillMaxWidth()
            ) {
                val slotWidth = maxWidth / totalSlots
                val indicatorOffset by animateDpAsState(
                    targetValue = slotWidth * selectedIndex,
                    animationSpec = spring(
                        dampingRatio = 0.78f,
                        stiffness = Spring.StiffnessMediumLow
                    ),
                    label = "dock_active_pill_offset"
                )

                // Shared sliding PureLumen active pill behind the selected tab
                Box(
                    modifier = Modifier
                        .offset(x = indicatorOffset)
                        .width(slotWidth)
                        .height(54.dp)
                        .padding(horizontal = 2.dp)
                        .clip(RoundedCornerShape(26.dp))
                        .background(
                            Brush.verticalGradient(
                                colors = if (isMoreMenuOpen && activeMoreDestination == null) {
                                    listOf(ObsidianElevated, DimGraphite.copy(alpha = 0.9f))
                                } else {
                                    listOf(PureLumen, SoftLumen)
                                }
                            )
                        )
                        .border(
                            width = 1.dp,
                            color = if (isMoreMenuOpen && activeMoreDestination == null) {
                                PureLumen.copy(alpha = 0.35f)
                            } else {
                                PureLumen.copy(alpha = 0.9f)
                            },
                            shape = RoundedCornerShape(26.dp)
                        )
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    pinnedDestinations.forEachIndexed { index, dest ->
                        val selected = !isMoreMenuOpen && index == selectedIndex
                        val label = stringResource(dest.labelRes)
                        DockSlotButton(
                            label = label,
                            icon = if (selected) dest.selectedIcon else dest.unselectedIcon,
                            selected = selected,
                            onDarkPill = false,
                            showCornerDot = false,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onDismissMoreMenu()
                                onNavigate(dest.route)
                            },
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onDismissMoreMenu()
                                onOpenCustomize(dest.route)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag(dest.testTag)
                        )
                    }

                    // Dynamic 5th slot: morphs cleanly into the active "More" destination
                    // whenever the user is viewing an unpinned tab, or acts as "More" hub.
                    val isMoreSlotActive = isMoreMenuOpen || activeMoreDestination != null
                    val moreSlotLabel = activeMoreDestination?.let { stringResource(it.labelRes) }
                        ?: stringResource(R.string.nav_more)
                    val moreSlotIcon = when {
                        activeMoreDestination != null -> activeMoreDestination.selectedIcon
                        isMoreMenuOpen -> Icons.Rounded.GridView
                        else -> Icons.Outlined.MoreHoriz
                    }
                    val showDarkPillForMore = isMoreMenuOpen && activeMoreDestination == null

                    DockSlotButton(
                        label = moreSlotLabel,
                        icon = moreSlotIcon,
                        selected = isMoreSlotActive,
                        onDarkPill = showDarkPillForMore,
                        showCornerDot = activeMoreDestination != null && !isMoreMenuOpen,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleMoreMenu()
                        },
                        onLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onDismissMoreMenu()
                            onOpenCustomize(null)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("nav_tab_more")
                    )
                }
            }
        }

        // Dynamic floating popup window anchored smoothly above the dock
        MoreDestinationsPopup(
            visible = isMoreMenuOpen,
            currentRoute = currentRoute,
            moreDestinations = moreDestinations,
            onDismiss = onDismissMoreMenu,
            onSelectDestination = { route ->
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onDismissMoreMenu()
                onNavigate(route)
            },
            onCustomizeClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onDismissMoreMenu()
                onOpenCustomize(null)
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DockSlotButton(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onDarkPill: Boolean,
    showCornerDot: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.90f else 1f,
        animationSpec = spring(
            dampingRatio = 0.65f,
            stiffness = Spring.StiffnessHigh
        ),
        label = "dock_press_scale"
    )
    val iconScale by animateFloatAsState(
        targetValue = if (selected) 1.12f else 1.0f,
        animationSpec = spring(
            dampingRatio = 0.68f,
            stiffness = Spring.StiffnessMedium
        ),
        label = "dock_icon_scale"
    )
    val targetTint = when {
        selected && onDarkPill -> PureLumen
        selected -> ObsidianVoid
        else -> SilverText
    }
    val tint by animateColorAsState(
        targetValue = targetTint,
        animationSpec = tween(durationMillis = 190, easing = FastOutSlowInEasing),
        label = "dock_tint"
    )

    Column(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = 54.dp)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(RoundedCornerShape(26.dp))
            .combinedClickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(contentAlignment = Alignment.Center) {
            AnimatedContent(
                targetState = icon,
                transitionSpec = {
                    (fadeIn(tween(170)) + scaleIn(initialScale = 0.78f, animationSpec = spring(dampingRatio = 0.75f)))
                        .togetherWith(fadeOut(tween(120)) + scaleOut(targetScale = 0.78f))
                },
                label = "dock_icon_morph"
            ) { targetIcon ->
                Icon(
                    imageVector = targetIcon,
                    contentDescription = label,
                    tint = tint,
                    modifier = Modifier
                        .size(20.dp)
                        .graphicsLayer {
                            scaleX = iconScale
                            scaleY = iconScale
                        }
                )
            }

            if (showCornerDot) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 6.dp, y = (-3).dp)
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(ObsidianVoid)
                        .border(1.dp, ObsidianVoid.copy(alpha = 0.4f), CircleShape)
                )
            }
        }
        Spacer(modifier = Modifier.height(3.dp))
        AnimatedContent(
            targetState = label,
            transitionSpec = {
                fadeIn(tween(160)).togetherWith(fadeOut(tween(110)))
            },
            label = "dock_label_morph"
        ) { targetLabel ->
            Text(
                text = targetLabel,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    letterSpacing = 0.1.sp
                ),
                color = tint,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MoreDestinationsPopup(
    visible: Boolean,
    currentRoute: String,
    moreDestinations: List<NavDestinationSpec>,
    onDismiss: () -> Unit,
    onSelectDestination: (String) -> Unit,
    onCustomizeClick: () -> Unit
) {
    var keepPopupMounted by remember { mutableStateOf(visible) }
    var animateIn by remember { mutableStateOf(false) }

    LaunchedEffect(visible) {
        if (visible) {
            keepPopupMounted = true
            animateIn = true
        } else if (keepPopupMounted) {
            animateIn = false
            delay(200)
            keepPopupMounted = false
        }
    }

    if (!keepPopupMounted) return

    Popup(
        alignment = Alignment.BottomCenter,
        onDismissRequest = onDismiss,
        properties = PopupProperties(
            focusable = true,
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            clippingEnabled = false
        )
    ) {
        BackHandler(enabled = visible) { onDismiss() }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
                .windowInsetsPadding(
                    WindowInsets.navigationBars.union(
                        WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)
                    )
                )
                .padding(start = 14.dp, end = 14.dp, bottom = 86.dp),
            contentAlignment = Alignment.BottomEnd
        ) {
            // Subtle dim scrim behind the floating popup
            AnimatedVisibility(
                visible = animateIn,
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(160)),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(modifier = Modifier.fillMaxSize())
            }

            AnimatedVisibility(
                visible = animateIn,
                enter = fadeIn(tween(180)) +
                    scaleIn(
                        initialScale = 0.88f,
                        transformOrigin = TransformOrigin(0.86f, 1f),
                        animationSpec = spring(
                            dampingRatio = 0.78f,
                            stiffness = Spring.StiffnessMedium
                        )
                    ) +
                    slideInVertically(
                        animationSpec = spring(
                            dampingRatio = 0.80f,
                            stiffness = Spring.StiffnessMedium
                        )
                    ) { it / 5 },
                exit = fadeOut(tween(150)) +
                    scaleOut(
                        targetScale = 0.90f,
                        transformOrigin = TransformOrigin(0.86f, 1f),
                        animationSpec = tween(150, easing = FastOutSlowInEasing)
                    ) +
                    slideOutVertically(tween(150)) { it / 6 }
            ) {
                Surface(
                    shape = RoundedCornerShape(26.dp),
                    color = Color.Transparent,
                    shadowElevation = 28.dp,
                    modifier = Modifier
                        .widthIn(min = 272.dp, max = 356.dp)
                        .fillMaxWidth(0.92f)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {} // Swallow clicks inside popup card
                        )
                        .border(
                            width = 1.dp,
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    PureLumen.copy(alpha = 0.22f),
                                    ObsidianBorder.copy(alpha = 0.88f),
                                    ObsidianBorderSubtle
                                )
                            ),
                            shape = RoundedCornerShape(26.dp)
                        )
                        .clip(RoundedCornerShape(26.dp))
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    ObsidianElevated.copy(alpha = 0.98f),
                                    ObsidianCard.copy(alpha = 0.99f),
                                    ObsidianSurface
                                )
                            )
                        )
                        .testTag("nav_more_popup_window")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 14.dp)
                    ) {
                        // Header row: title + Customize pill
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(PureLumen.copy(alpha = 0.10f))
                                        .border(1.dp, PureLumen.copy(alpha = 0.18f), RoundedCornerShape(10.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Apps,
                                        contentDescription = null,
                                        tint = PureLumen,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                Text(
                                    text = stringResource(R.string.nav_more_title),
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        letterSpacing = (-0.1).sp
                                    ),
                                    color = PureLumen
                                )
                            }

                            Row(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(50))
                                    .clickable(onClick = onCustomizeClick)
                                    .padding(horizontal = 2.dp, vertical = 6.dp)
                                    .testTag("nav_more_customize_button"),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(PureLumen.copy(alpha = 0.10f))
                                        .border(1.dp, PureLumen.copy(alpha = 0.22f), RoundedCornerShape(50))
                                        .padding(horizontal = 12.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Tune,
                                        contentDescription = null,
                                        tint = PureLumen,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = stringResource(R.string.nav_customize_bar),
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        color = PureLumen
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))
                        HorizontalDivider(color = ObsidianBorderSubtle, thickness = 1.dp)
                        Spacer(modifier = Modifier.height(10.dp))

                        // Dynamic unpinned destination rows with staggered reveal
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            moreDestinations.forEachIndexed { index, dest ->
                                val isActive = currentRoute == dest.route
                                StaggeredPopupRow(
                                    index = index,
                                    visible = animateIn,
                                    destination = dest,
                                    isActive = isActive,
                                    onClick = { onSelectDestination(dest.route) }
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = stringResource(R.string.nav_more_hint),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            color = MutedAsh,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StaggeredPopupRow(
    index: Int,
    visible: Boolean,
    destination: NavDestinationSpec,
    isActive: Boolean,
    onClick: () -> Unit
) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(visible) {
        if (visible) {
            delay(index * 45L)
            progress.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = 0.80f,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        } else {
            progress.snapTo(0f)
        }
    }

    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessHigh),
        label = "popup_row_scale"
    )
    val label = stringResource(destination.labelRes)
    val desc = stringResource(destination.descriptionRes)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .graphicsLayer {
                alpha = progress.value
                translationY = (1f - progress.value) * 18f
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(RoundedCornerShape(18.dp))
            .background(
                if (isActive) {
                    PureLumen
                } else {
                    ObsidianSurface.copy(alpha = 0.90f)
                }
            )
            .border(
                width = 1.dp,
                color = if (isActive) PureLumen else ObsidianBorderSubtle,
                shape = RoundedCornerShape(18.dp)
            )
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick
            )
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag(destination.testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(
                    if (isActive) ObsidianVoid else ObsidianElevated
                )
                .border(
                    width = 1.dp,
                    color = if (isActive) ObsidianVoid else ObsidianBorder,
                    shape = RoundedCornerShape(12.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isActive) destination.selectedIcon else destination.unselectedIcon,
                contentDescription = label,
                tint = if (isActive) PureLumen else SoftLumen,
                modifier = Modifier.size(19.dp)
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = if (isActive) ObsidianVoid else PureLumen,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (isActive) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(ObsidianVoid.copy(alpha = 0.14f))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.nav_active_badge),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 9.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = ObsidianVoid
                        )
                    }
                }
            }
            Text(
                text = desc,
                style = MaterialTheme.typography.bodySmall,
                color = if (isActive) ObsidianVoid.copy(alpha = 0.72f) else SilverText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Icon(
            imageVector = if (isActive) Icons.Rounded.Check else Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = if (isActive) ObsidianVoid else MutedAsh,
            modifier = Modifier.size(18.dp)
        )
    }
}

/**
 * Interactive Tab Bar Studio modal dialog where users preview the live 4-tab + More dock,
 * reorder pinned tabs left/right, and swap any tab between the Dock and the More popup.
 */
@Composable
fun TabBarStudioDialog(
    dockConfig: NavDockConfig,
    initialSelectedPinnedRoute: String? = null,
    onUpdateConfig: (NavDockConfig) -> Unit,
    onDismiss: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    var selectedPinnedRoute by remember(initialSelectedPinnedRoute) {
        mutableStateOf(initialSelectedPinnedRoute)
    }
    var selectedMoreRoute by remember { mutableStateOf<String?>(null) }

    val pinnedDestinations = dockConfig.pinnedDestinations
    val moreDestinations = dockConfig.moreDestinations

    val selectedPinnedName = pinnedDestinations
        .find { it.route == selectedPinnedRoute }
        ?.let { stringResource(it.labelRes) }
    val selectedMoreName = moreDestinations
        .find { it.route == selectedMoreRoute }
        ?.let { stringResource(it.labelRes) }

    val hintText = when {
        selectedPinnedName != null -> stringResource(R.string.nav_swap_hint_selecting_slot, selectedPinnedName)
        selectedMoreName != null -> stringResource(R.string.nav_swap_hint_selecting_more, selectedMoreName)
        else -> stringResource(R.string.nav_customize_subtitle)
    }

    val isDefault = dockConfig.pinnedRoutes == NavDockConfig.DEFAULT_PINNED_ROUTES

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(ObsidianVoid.copy(alpha = 0.72f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp, vertical = 20.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = Color.Transparent,
                shadowElevation = 28.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 460.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .border(
                        width = 1.dp,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                PureLumen.copy(alpha = 0.24f),
                                ObsidianBorder,
                                ObsidianBorderSubtle
                            )
                        ),
                        shape = RoundedCornerShape(28.dp)
                    )
                    .clip(RoundedCornerShape(28.dp))
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                ObsidianElevated,
                                ObsidianCard,
                                ObsidianSurface
                            )
                        )
                    )
                    .testTag("nav_studio_dialog")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp, vertical = 18.dp)
                ) {
                    // Header
                    Row(
                        modifier = Modifier.fillMaxWidth(),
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
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(PureLumen)
                                    .padding(8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Tune,
                                    contentDescription = null,
                                    tint = ObsidianVoid,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Text(
                                text = stringResource(R.string.nav_customize_title),
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold
                                ),
                                color = PureLumen
                            )
                        }

                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("nav_studio_close_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = stringResource(R.string.nav_close_menu),
                                tint = SilverText,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Live interactive mini-dock preview
                    Text(
                        text = stringResource(R.string.nav_live_preview),
                        style = MaterialTheme.typography.labelSmall.copy(
                            letterSpacing = 0.8.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = MutedAsh
                    )
                    Spacer(modifier = Modifier.height(6.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(24.dp))
                            .background(ObsidianVoid)
                            .border(1.dp, ObsidianBorder, RoundedCornerShape(24.dp))
                            .padding(5.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        pinnedDestinations.forEachIndexed { idx, dest ->
                            val isSelectedSlot = selectedPinnedRoute == dest.route
                            val slotLabel = stringResource(dest.labelRes)
                            val bg by animateColorAsState(
                                targetValue = if (isSelectedSlot) PureLumen else ObsidianCard,
                                animationSpec = tween(180),
                                label = "preview_bg"
                            )
                            val fg by animateColorAsState(
                                targetValue = if (isSelectedSlot) ObsidianVoid else SilverText,
                                animationSpec = tween(180),
                                label = "preview_fg"
                            )
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .heightIn(min = 52.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(bg)
                                    .border(
                                        width = 1.dp,
                                        color = if (isSelectedSlot) PureLumen else ObsidianBorderSubtle,
                                        shape = RoundedCornerShape(18.dp)
                                    )
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        val pendingMore = selectedMoreRoute
                                        if (pendingMore != null) {
                                            onUpdateConfig(dockConfig.swapPinnedWithMore(dest.route, pendingMore))
                                            selectedMoreRoute = null
                                            selectedPinnedRoute = null
                                        } else {
                                            selectedPinnedRoute = if (isSelectedSlot) null else dest.route
                                        }
                                    }
                                    .padding(horizontal = 2.dp, vertical = 6.dp)
                                    .testTag("nav_studio_preview_slot_$idx"),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = if (isSelectedSlot) dest.selectedIcon else dest.unselectedIcon,
                                    contentDescription = slotLabel,
                                    tint = fg,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = slotLabel,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                    color = fg,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        // Fixed 5th More slot in preview
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 52.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(ObsidianElevated.copy(alpha = 0.65f))
                                .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(18.dp))
                                .padding(horizontal = 2.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.MoreHoriz,
                                contentDescription = stringResource(R.string.nav_more),
                                tint = MutedAsh,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = stringResource(R.string.nav_more),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                color = MutedAsh,
                                maxLines = 1
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Animated contextual swap hint banner
                    val hasSelection = selectedPinnedRoute != null || selectedMoreRoute != null
                    AnimatedContent(
                        targetState = Pair(hintText, hasSelection),
                        transitionSpec = { fadeIn(tween(150)).togetherWith(fadeOut(tween(120))) },
                        label = "studio_hint_anim"
                    ) { (text, active) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (active) PureLumen.copy(alpha = 0.12f) else ObsidianVoid.copy(alpha = 0.55f)
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (active) PureLumen.copy(alpha = 0.35f) else ObsidianBorderSubtle,
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = if (active) Icons.Rounded.SwapHoriz else Icons.Filled.GridView,
                                contentDescription = null,
                                tint = if (active) PureLumen else SilverText,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = text,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (active) PureLumen else SilverText
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // Section 1: Pinned in Dock (4)
                    Text(
                        text = stringResource(R.string.nav_section_pinned),
                        style = MaterialTheme.typography.labelSmall.copy(
                            letterSpacing = 0.8.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = SilverText
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        pinnedDestinations.forEachIndexed { index, dest ->
                            val isSelected = selectedPinnedRoute == dest.route
                            val label = stringResource(dest.labelRes)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(if (isSelected) PureLumen.copy(alpha = 0.12f) else ObsidianVoid.copy(alpha = 0.72f))
                                    .border(
                                        width = 1.dp,
                                        color = if (isSelected) PureLumen else ObsidianBorderSubtle,
                                        shape = RoundedCornerShape(16.dp)
                                    )
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        val pendingMore = selectedMoreRoute
                                        if (pendingMore != null) {
                                            onUpdateConfig(dockConfig.swapPinnedWithMore(dest.route, pendingMore))
                                            selectedMoreRoute = null
                                            selectedPinnedRoute = null
                                        } else {
                                            selectedPinnedRoute = if (isSelected) null else dest.route
                                        }
                                    }
                                    .padding(start = 10.dp, end = 2.dp, top = 4.dp, bottom = 4.dp)
                                    .testTag("nav_studio_pinned_${dest.route}"),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(if (isSelected) PureLumen else ObsidianElevated),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "${index + 1}",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = if (isSelected) ObsidianVoid else SoftLumen
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Icon(
                                    imageVector = dest.selectedIcon,
                                    contentDescription = label,
                                    tint = PureLumen,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.Medium
                                    ),
                                    color = PureLumen,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )

                                // Reorder controls (full 48.dp touch targets via unsized IconButton)
                                IconButton(
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onUpdateConfig(dockConfig.movePinned(dest.route, -1))
                                    },
                                    enabled = index > 0,
                                    modifier = Modifier.testTag("nav_studio_move_left_${dest.route}")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                                        contentDescription = stringResource(R.string.nav_move_left),
                                        tint = if (index > 0) SoftLumen else DimGraphite,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onUpdateConfig(dockConfig.movePinned(dest.route, +1))
                                    },
                                    enabled = index < pinnedDestinations.lastIndex,
                                    modifier = Modifier.testTag("nav_studio_move_right_${dest.route}")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                        contentDescription = stringResource(R.string.nav_move_right),
                                        tint = if (index < pinnedDestinations.lastIndex) SoftLumen else DimGraphite,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Section 2: Inside More Menu
                    Text(
                        text = stringResource(R.string.nav_section_more),
                        style = MaterialTheme.typography.labelSmall.copy(
                            letterSpacing = 0.8.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = SilverText
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        moreDestinations.forEach { dest ->
                            val isSelected = selectedMoreRoute == dest.route
                            val readyToSwap = selectedPinnedRoute != null
                            val label = stringResource(dest.labelRes)
                            val desc = stringResource(dest.descriptionRes)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 52.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(
                                        when {
                                            isSelected -> PureLumen.copy(alpha = 0.14f)
                                            readyToSwap -> ObsidianElevated
                                            else -> ObsidianVoid.copy(alpha = 0.52f)
                                        }
                                    )
                                    .border(
                                        width = 1.dp,
                                        color = when {
                                            isSelected -> PureLumen
                                            readyToSwap -> PureLumen.copy(alpha = 0.35f)
                                            else -> ObsidianBorderSubtle
                                        },
                                        shape = RoundedCornerShape(16.dp)
                                    )
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        val pendingPinned = selectedPinnedRoute
                                        if (pendingPinned != null) {
                                            onUpdateConfig(dockConfig.swapPinnedWithMore(pendingPinned, dest.route))
                                            selectedPinnedRoute = null
                                            selectedMoreRoute = null
                                        } else {
                                            selectedMoreRoute = if (isSelected) null else dest.route
                                        }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                                    .testTag("nav_studio_more_${dest.route}"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = dest.unselectedIcon,
                                    contentDescription = label,
                                    tint = if (isSelected || readyToSwap) PureLumen else SilverText,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontWeight = FontWeight.Medium
                                        ),
                                        color = PureLumen,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = desc,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MutedAsh,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(
                                            if (isSelected || readyToSwap) PureLumen else ObsidianElevated
                                        )
                                        .border(
                                            width = 1.dp,
                                            color = if (isSelected || readyToSwap) PureLumen else ObsidianBorder,
                                            shape = RoundedCornerShape(50)
                                        )
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.SwapHoriz,
                                            contentDescription = null,
                                            tint = if (isSelected || readyToSwap) ObsidianVoid else SilverText,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Text(
                                            text = stringResource(R.string.nav_swap_action),
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 11.sp
                                            ),
                                            color = if (isSelected || readyToSwap) ObsidianVoid else SilverText
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    // Footer actions: Reset + Done
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(50))
                                .background(ObsidianVoid.copy(alpha = 0.7f))
                                .border(1.dp, ObsidianBorder, RoundedCornerShape(50))
                                .clickable(enabled = !isDefault) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    selectedPinnedRoute = null
                                    selectedMoreRoute = null
                                    onUpdateConfig(NavDockConfig.resetToDefault())
                                }
                                .padding(horizontal = 18.dp, vertical = 12.dp)
                                .testTag("nav_studio_reset_button"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.RestartAlt,
                                contentDescription = null,
                                tint = if (isDefault) DimGraphite else SilverText,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(R.string.nav_reset_defaults),
                                style = MaterialTheme.typography.labelLarge,
                                color = if (isDefault) DimGraphite else SilverText
                            )
                        }

                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(50))
                                .background(PureLumen)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onDismiss()
                                }
                                .padding(horizontal = 18.dp, vertical = 12.dp)
                                .testTag("nav_studio_done_button"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = ObsidianVoid,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.nav_done),
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = ObsidianVoid
                            )
                        }
                    }
                }
            }
        }
    }
}
