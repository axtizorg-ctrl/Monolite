package com.example.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.ShowChart
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.R
import com.example.ui.components.ObsidianAtmosphere
import com.example.ui.components.PorscheMilestoneDriftOverlay
import com.example.ui.components.PorscheMonthEndFailOverlay
import com.example.ui.components.RoutineEditorDialog
import com.example.ui.components.XpPulseBanner
import com.example.ui.screens.BottleScreen
import com.example.ui.screens.FocusScreen
import com.example.ui.screens.MoneyScreen
import com.example.ui.screens.NormalTasksScreen
import com.example.ui.screens.RoutineDetailScreen
import com.example.ui.screens.RoutinesScreen
import com.example.ui.screens.StreakScreen
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianBorderSubtle
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.PureLumen
import com.example.ui.theme.SilverText
import kotlinx.coroutines.delay

object MonoliteRoutes {
    const val ROUTINES = "routines"
    const val TASKS = "tasks"
    const val FOCUS = "focus"
    const val MONEY = "money"
    const val BOTTLE = "bottle"
    const val STREAK = "streak"
    const val ROUTINE_DETAIL = "routine_detail/{routineId}"

    fun routineDetail(routineId: Long): String = "routine_detail/$routineId"
}

@Composable
fun MonoliteApp(
    openFocusTrigger: Int = 0,
    viewModel: MonoliteViewModel = viewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val xpPulse by viewModel.xpPulse.collectAsStateWithLifecycle()
    val activeMilestoneCelebration by viewModel.activeMilestoneCelebration.collectAsStateWithLifecycle()
    val activeMonthEndFailOverlay by viewModel.activeMonthEndFailOverlay.collectAsStateWithLifecycle()
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: MonoliteRoutes.ROUTINES
    val lifecycleOwner = LocalLifecycleOwner.current

    var showCreateRoutineDialog by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.checkAutoResetIfNeeded()
                viewModel.refreshBlockerStatus()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(openFocusTrigger) {
        if (openFocusTrigger > 0) {
            navController.navigate(MonoliteRoutes.FOCUS) {
                popUpTo(MonoliteRoutes.ROUTINES) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    LaunchedEffect(xpPulse?.timestamp) {
        if (xpPulse != null) {
            delay(1800)
            viewModel.clearXpPulse()
        }
    }

    val showMainBottomBar = currentRoute in setOf(
        MonoliteRoutes.ROUTINES,
        MonoliteRoutes.TASKS,
        MonoliteRoutes.FOCUS,
        MonoliteRoutes.MONEY,
        MonoliteRoutes.BOTTLE,
        MonoliteRoutes.STREAK
    )

    Box(modifier = Modifier.fillMaxSize()) {
        ObsidianAtmosphere()

        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets.statusBars,
            bottomBar = {
                if (showMainBottomBar) {
                    MonoliteMainBottomBar(
                        currentRoute = currentRoute,
                        onNavigate = { route ->
                            if (currentRoute != route) {
                                navController.navigate(route) {
                                    popUpTo(MonoliteRoutes.ROUTINES) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            }
                        }
                    )
                }
            }
        ) { innerPadding ->
            NavHost(
                navController = navController,
                startDestination = MonoliteRoutes.ROUTINES,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                enterTransition = {
                    fadeIn(tween(320, easing = FastOutSlowInEasing)) +
                        scaleIn(initialScale = 0.96f, animationSpec = tween(320, easing = FastOutSlowInEasing)) +
                        slideInHorizontally(tween(320, easing = FastOutSlowInEasing)) { it / 12 }
                },
                exitTransition = {
                    fadeOut(tween(240, easing = FastOutSlowInEasing)) +
                        scaleOut(targetScale = 0.97f, animationSpec = tween(240))
                },
                popEnterTransition = {
                    fadeIn(tween(320, easing = FastOutSlowInEasing)) +
                        scaleIn(initialScale = 0.96f, animationSpec = tween(320, easing = FastOutSlowInEasing))
                },
                popExitTransition = {
                    fadeOut(tween(240, easing = FastOutSlowInEasing)) +
                        slideOutHorizontally(tween(260, easing = FastOutSlowInEasing)) { it / 10 }
                }
            ) {
                composable(MonoliteRoutes.ROUTINES) {
                    RoutinesScreen(
                        uiState = uiState,
                        onOpenRoutine = { id ->
                            navController.navigate(MonoliteRoutes.routineDetail(id))
                        },
                        onCreateRoutineClick = { showCreateRoutineDialog = true },
                        onOpenBottle = {
                            navController.navigate(MonoliteRoutes.BOTTLE) {
                                popUpTo(MonoliteRoutes.ROUTINES) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        }
                    )
                }

                composable(MonoliteRoutes.TASKS) {
                    NormalTasksScreen(
                        uiState = uiState,
                        onAddTask = { title, xp, exclude -> viewModel.addTask(null, title, xp, excludeFromFocusCharts = exclude) },
                        onUpdateTask = { task, title, xp, exclude -> viewModel.updateTask(task, title, xp, excludeFromFocusCharts = exclude) },
                        onToggleTask = { task -> viewModel.toggleTask(task) },
                        onDeleteTask = { id -> viewModel.deleteTask(id) },
                        onAddGoal = { title, period, note -> viewModel.addGoal(title, period, note) },
                        onUpdateGoal = { goal, title, note -> viewModel.updateGoal(goal, title, note) },
                        onToggleGoal = { goal -> viewModel.toggleGoal(goal) },
                        onDeleteGoal = { id -> viewModel.deleteGoal(id) },
                        onReplayMilestone = { record -> viewModel.replayMilestoneCelebration(record) },
                        onDeleteMilestone = { id -> viewModel.deleteMilestoneRecord(id) },
                        onTriggerMonthEndCheck = { viewModel.triggerManualMonthEndCheck() },
                        onReplayMonthEndReview = { review -> viewModel.replayMonthEndReview(review) }
                    )
                }

                composable(MonoliteRoutes.FOCUS) {
                    FocusScreen(
                        uiState = uiState,
                        openFocusTrigger = openFocusTrigger,
                        onSelectPreset = { preset -> viewModel.selectPomodoroPreset(preset) },
                        onCreateCustomPreset = { name, focusMins, restMins ->
                            viewModel.createCustomPomodoroPreset(name, focusMins, restMins)
                        },
                        onDeleteCustomPreset = { id -> viewModel.deleteCustomPomodoroPreset(id) },
                        onSelectLinkedTask = { task, source -> viewModel.selectLinkedTask(task, source) },
                        onToggleRunning = { viewModel.togglePomodoroRunning() },
                        onResetPomodoro = { viewModel.resetPomodoro() },
                        onSkipRest = { viewModel.skipRestToFocus() },
                        onCompleteTaskViaPomodoro = { viewModel.completeTaskViaPomodoro() },
                        onToggleWhiteNoise = { viewModel.toggleWhiteNoiseManual() },
                        onSetWhiteNoiseAutoPlay = { enabled -> viewModel.setWhiteNoiseAutoPlay(enabled) },
                        onSetWhiteNoiseVolume = { vol -> viewModel.setWhiteNoiseVolume(vol) },
                        onSetWhiteNoiseProfile = { profile -> viewModel.setWhiteNoiseProfile(profile) },
                        onToggleBlockedApp = { app, blocked -> viewModel.toggleBlockedApp(app, blocked) },
                        onSetExchangeMode = { mode -> viewModel.setExchangeMode(mode) },
                        onSetCustomRatio = { focusUnits, appUnits ->
                            viewModel.setCustomExchangeRatio(focusUnits, appUnits)
                        },
                        onSpendStackedMinutes = { mins -> viewModel.spendStackedScreenMinutes(mins) },
                        onSpendStackedSeconds = { secs -> viewModel.spendStackedScreenSeconds(secs) },
                        onLockBlockedAppsNow = { viewModel.lockBlockedAppsNow() },
                        onReloadInstalledApps = { viewModel.reloadInstalledApps() }
                    )
                }

                composable(MonoliteRoutes.MONEY) {
                    MoneyScreen(
                        uiState = uiState,
                        onSaveBudget = { total, symbol -> viewModel.saveMoneyBudget(total, symbol) },
                        onAddAllocation = { cat, amt, note -> viewModel.addMoneyAllocation(cat, amt, note) },
                        onUpdateAllocation = { alloc, cat, amt, note -> viewModel.updateMoneyAllocation(alloc, cat, amt, note) },
                        onDeleteAllocation = { id -> viewModel.deleteMoneyAllocation(id) }
                    )
                }

                composable(MonoliteRoutes.BOTTLE) {
                    BottleScreen(
                        uiState = uiState,
                        onEvaluateDay = { note, resetAfter -> viewModel.evaluateDay(note, resetAfter) },
                        onResetCheckboxes = { viewModel.resetDayCheckboxes() },
                        onDeleteEvaluation = { id -> viewModel.deleteEvaluation(id) }
                    )
                }

                composable(MonoliteRoutes.STREAK) {
                    StreakScreen(uiState = uiState)
                }

                composable(
                    route = MonoliteRoutes.ROUTINE_DETAIL,
                    arguments = listOf(navArgument("routineId") { type = NavType.LongType })
                ) { entry ->
                    val routineId = entry.arguments?.getLong("routineId") ?: -1L
                    val routineProgress = uiState.routines.find { it.routine.id == routineId }
                    RoutineDetailScreen(
                        routineProgress = routineProgress,
                        onBack = { navController.popBackStack() },
                        onUploadPhoto = { id, uri -> viewModel.uploadRoutinePhoto(id, uri) },
                        onRemovePhoto = { routine -> viewModel.removeRoutinePhoto(routine) },
                        onUpdateRoutine = { routine, title, subtitle -> viewModel.updateRoutine(routine, title, subtitle) },
                        onDeleteRoutine = { routine -> viewModel.deleteRoutine(routine) },
                        onAddTask = { id, title, xp, time, exclude -> viewModel.addTask(id, title, xp, time, exclude) },
                        onUpdateTask = { task, title, xp, time, exclude -> viewModel.updateTask(task, title, xp, time, exclude) },
                        onToggleTask = { task -> viewModel.toggleTask(task) },
                        onDeleteTask = { id -> viewModel.deleteTask(id) }
                    )
                }
            }
        }

        XpPulseBanner(
            event = xpPulse,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(top = 12.dp)
        )

        activeMilestoneCelebration?.let { milestone ->
            PorscheMilestoneDriftOverlay(
                milestone = milestone,
                onDismiss = { viewModel.dismissMilestoneCelebration() }
            )
        }

        activeMonthEndFailOverlay?.let { review ->
            PorscheMonthEndFailOverlay(
                review = review,
                onDismiss = { viewModel.dismissMonthEndFailOverlay() }
            )
        }
    }

    if (showCreateRoutineDialog) {
        RoutineEditorDialog(
            onDismiss = { showCreateRoutineDialog = false },
            onConfirm = { title, subtitle, artKey ->
                showCreateRoutineDialog = false
                viewModel.createRoutine(title, subtitle, artKey) { newId ->
                    navController.navigate(MonoliteRoutes.routineDetail(newId))
                }
            }
        )
    }
}

@Composable
private fun MonoliteMainBottomBar(
    currentRoute: String,
    onNavigate: (String) -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(ObsidianSurface.copy(alpha = 0.96f))
            .border(1.dp, ObsidianBorderSubtle)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 600.dp)
                .clip(RoundedCornerShape(50))
                .background(ObsidianCard)
                .border(1.dp, ObsidianBorder, RoundedCornerShape(50))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            BottomNavTabItem(
                label = stringResource(R.string.nav_routines),
                selected = currentRoute == MonoliteRoutes.ROUTINES,
                icon = if (currentRoute == MonoliteRoutes.ROUTINES) Icons.Filled.GridView else Icons.Outlined.GridView,
                onClick = { onNavigate(MonoliteRoutes.ROUTINES) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("nav_tab_routines")
            )
            BottomNavTabItem(
                label = stringResource(R.string.nav_tasks),
                selected = currentRoute == MonoliteRoutes.TASKS,
                icon = if (currentRoute == MonoliteRoutes.TASKS) Icons.Filled.CheckCircle else Icons.Outlined.CheckCircle,
                onClick = { onNavigate(MonoliteRoutes.TASKS) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("nav_tab_tasks")
            )
            BottomNavTabItem(
                label = stringResource(R.string.nav_focus),
                selected = currentRoute == MonoliteRoutes.FOCUS,
                icon = if (currentRoute == MonoliteRoutes.FOCUS) Icons.Filled.Timer else Icons.Outlined.Timer,
                onClick = { onNavigate(MonoliteRoutes.FOCUS) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("nav_tab_focus")
            )
            BottomNavTabItem(
                label = stringResource(R.string.nav_money),
                selected = currentRoute == MonoliteRoutes.MONEY,
                icon = if (currentRoute == MonoliteRoutes.MONEY) Icons.Filled.AccountBalanceWallet else Icons.Outlined.AccountBalanceWallet,
                onClick = { onNavigate(MonoliteRoutes.MONEY) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("nav_tab_money")
            )
            BottomNavTabItem(
                label = stringResource(R.string.nav_bottle),
                selected = currentRoute == MonoliteRoutes.BOTTLE,
                icon = if (currentRoute == MonoliteRoutes.BOTTLE) Icons.Filled.Science else Icons.Outlined.Science,
                onClick = { onNavigate(MonoliteRoutes.BOTTLE) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("nav_tab_bottle")
            )
            BottomNavTabItem(
                label = stringResource(R.string.nav_streak),
                selected = currentRoute == MonoliteRoutes.STREAK,
                icon = if (currentRoute == MonoliteRoutes.STREAK) Icons.Filled.ShowChart else Icons.Outlined.ShowChart,
                onClick = { onNavigate(MonoliteRoutes.STREAK) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("nav_tab_streak")
            )
        }
    }
}

@Composable
private fun BottomNavTabItem(
    label: String,
    selected: Boolean,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .height(50.dp)
            .clip(RoundedCornerShape(50))
            .background(if (selected) PureLumen else ObsidianCard)
            .clickable(onClick = onClick)
            .padding(horizontal = 2.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (selected) ObsidianVoid else SilverText,
            modifier = Modifier.size(17.dp)
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 9.5.sp),
            color = if (selected) ObsidianVoid else SilverText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
