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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Loop
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Loop
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.platform.LocalDensity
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
import com.example.ui.screens.HabitDetailScreen
import com.example.ui.screens.HabitsScreen
import com.example.ui.screens.MoneyScreen
import com.example.ui.screens.MonoliteLogoMark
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
    const val HABITS = "habits"
    const val FOCUS = "focus"
    const val MONEY = "money"
    const val BOTTLE = "bottle"
    const val STREAK = "streak"
    const val ROUTINE_DETAIL = "routine_detail/{routineId}"
    const val HABIT_DETAIL = "habit_detail/{habitId}"

    fun routineDetail(routineId: Long): String = "routine_detail/$routineId"
    fun habitDetail(habitId: Long): String = "habit_detail/$habitId"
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
    var initialCreateRoutineFolderId by remember { mutableStateOf<Long?>(null) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    viewModel.setUiActive(true)
                    viewModel.checkAutoResetIfNeeded()
                    viewModel.refreshBlockerStatus()
                }
                Lifecycle.Event.ON_PAUSE -> {
                    viewModel.setUiActive(false)
                }
                else -> {}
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

    val showMainNav = currentRoute in setOf(
        MonoliteRoutes.ROUTINES,
        MonoliteRoutes.TASKS,
        MonoliteRoutes.HABITS,
        MonoliteRoutes.FOCUS,
        MonoliteRoutes.MONEY,
        MonoliteRoutes.BOTTLE,
        MonoliteRoutes.STREAK
    )

    val safeNavigate: (String) -> Unit = { route ->
        if (navController.currentBackStackEntry?.lifecycle?.currentState == Lifecycle.State.RESUMED) {
            navController.navigate(route)
        }
    }

    val safePopBackStack: () -> Unit = {
        val currentState = navController.currentBackStackEntry?.lifecycle?.currentState
        if (currentState == Lifecycle.State.RESUMED && navController.previousBackStackEntry != null) {
            navController.popBackStack()
        }
    }

    val navigateToTab: (String) -> Unit = { route ->
        if (currentRoute != route) {
            navController.navigate(route) {
                popUpTo(MonoliteRoutes.ROUTINES) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp
        val topAndSideCutout = WindowInsets.statusBars.union(
            WindowInsets.displayCutout.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
        )
        val scaffoldInsets = if (useNavRail && showMainNav) {
            topAndSideCutout.union(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom + WindowInsetsSides.Right))
        } else {
            topAndSideCutout
        }

        ObsidianAtmosphere()

        Row(modifier = Modifier.fillMaxSize()) {
            if (useNavRail && showMainNav) {
                MonoliteNavigationRail(
                    currentRoute = currentRoute,
                    onNavigate = navigateToTab
                )
            }

            Scaffold(
                modifier = Modifier.weight(1f),
                containerColor = Color.Transparent,
                contentWindowInsets = scaffoldInsets,
                bottomBar = {
                    if (showMainNav && !useNavRail) {
                        MonoliteMainBottomBar(
                            currentRoute = currentRoute,
                            onNavigate = navigateToTab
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
                                safeNavigate(MonoliteRoutes.routineDetail(id))
                            },
                            onCreateRoutineClick = { folderId ->
                                initialCreateRoutineFolderId = folderId
                                showCreateRoutineDialog = true
                            },
                            onCreateFolder = { name, weekdaysMask ->
                                viewModel.createRoutineFolder(name, weekdaysMask)
                            },
                            onUpdateFolder = { folder, name, weekdaysMask ->
                                viewModel.updateRoutineFolder(folder, name, weekdaysMask)
                            },
                            onDeleteFolder = { folderId ->
                                viewModel.deleteRoutineFolder(folderId)
                            },
                            onOpenBottle = {
                                navigateToTab(MonoliteRoutes.BOTTLE)
                            }
                        )
                    }

                    composable(MonoliteRoutes.TASKS) {
                        NormalTasksScreen(
                            uiState = uiState,
                            onAddTask = { title, xp -> viewModel.addTask(null, title, xp) },
                            onUpdateTask = { task, title, xp -> viewModel.updateTask(task, title, xp) },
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

                    composable(MonoliteRoutes.HABITS) {
                        HabitsScreen(
                            uiState = uiState,
                            onOpenHabitDetail = { habitId ->
                                safeNavigate(MonoliteRoutes.habitDetail(habitId))
                            },
                            onCreateHabit = { title, desc, type, expected, unit, maxXp, schedType, mask, interval, startKey, endKey ->
                                viewModel.createHabit(
                                    title = title,
                                    description = desc,
                                    habitType = type,
                                    expectedValue = expected,
                                    unitLabel = unit,
                                    maxXp = maxXp,
                                    scheduleType = schedType,
                                    weekdaysMask = mask,
                                    intervalDays = interval,
                                    startDateKey = startKey,
                                    endDateKey = endKey
                                )
                            },
                            onLogQuantityDelta = { habitId, delta -> viewModel.logHabitQuantityDelta(habitId, delta) },
                            onSetQuantityExact = { habitId, exact -> viewModel.setHabitDailyQuantityExact(habitId, exact) },
                            onStartTimer = { habitId -> viewModel.startHabitTimer(habitId) },
                            onPauseTimer = { viewModel.pauseHabitTimer() },
                            onStopAndSaveTimer = { viewModel.stopAndSaveHabitTimer() },
                            onDiscardTimer = { viewModel.discardHabitTimer() },
                            onLogManualDuration = { habitId, secs -> viewModel.logHabitManualDuration(habitId, secs) },
                            onTogglePaused = { habit -> viewModel.toggleHabitPaused(habit) }
                        )
                    }

                    composable(
                        route = MonoliteRoutes.HABIT_DETAIL,
                        arguments = listOf(navArgument("habitId") { type = NavType.LongType })
                    ) { entry ->
                        val habitId = entry.arguments?.getLong("habitId") ?: -1L
                        val item = uiState.habits.allItemsById[habitId]
                        val occurrences = uiState.habits.allOccurrencesByHabitId[habitId].orEmpty()
                        val pauseIntervals = uiState.habits.pauseIntervalsByHabitId[habitId].orEmpty()
                        val progressEntries by remember(habitId) {
                            viewModel.observeHabitProgressEntries(habitId)
                        }.collectAsStateWithLifecycle(initialValue = emptyList())
                        val timeSessions by remember(habitId) {
                            viewModel.observeHabitTimeSessions(habitId)
                        }.collectAsStateWithLifecycle(initialValue = emptyList())
                        HabitDetailScreen(
                            item = item,
                            occurrences = occurrences,
                            progressEntries = progressEntries,
                            timeSessions = timeSessions,
                            todayDateKey = uiState.todayDateKey,
                            onBack = safePopBackStack,
                            onUpdateForwardOnly = { existing, title, desc, expected, unit, maxXp, schedType, mask, interval, startKey, endKey ->
                                viewModel.updateHabitForwardOnly(
                                    existing = existing,
                                    title = title,
                                    description = desc,
                                    expectedValue = expected,
                                    unitLabel = unit,
                                    maxXp = maxXp,
                                    scheduleType = schedType,
                                    weekdaysMask = mask,
                                    intervalDays = interval,
                                    startDateKey = startKey,
                                    endDateKey = endKey
                                )
                            },
                            onTogglePaused = { habit -> viewModel.toggleHabitPaused(habit) },
                            onToggleArchived = { habit -> viewModel.toggleHabitArchived(habit) },
                            onDeletePreserveHistory = { id -> viewModel.deleteHabitPreserveHistory(id) },
                            pauseIntervals = pauseIntervals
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
                            onSelectAlarmSoundMode = { mode -> viewModel.selectAlarmSoundMode(mode) },
                            onSetCustomAlarmSound = { uri, title -> viewModel.setCustomAlarmSound(uri, title) },
                            onTogglePreviewAlarmSound = { viewModel.togglePreviewAlarmSound() },
                            onAcceptActiveAlarm = { viewModel.acceptActiveAlarm() },
                            onToggleBlockedApp = { app, blocked -> viewModel.toggleBlockedApp(app, blocked) },
                            onSetExchangeMode = { mode -> viewModel.setExchangeMode(mode) },
                            onSetCustomRatio = { focusUnits, appUnits ->
                                viewModel.setCustomExchangeRatio(focusUnits, appUnits)
                            },
                            onSpendStackedMinutes = { mins -> viewModel.spendStackedScreenMinutes(mins) },
                            onSpendStackedSeconds = { secs -> viewModel.spendStackedScreenSeconds(secs) },
                            onLockBlockedAppsNow = { viewModel.lockBlockedAppsNow() },
                            onReloadInstalledApps = { viewModel.reloadInstalledApps() },
                            onResolveAppIcon = { pkg -> viewModel.resolveAppIcon(pkg) },
                            onTogglePredefinedDomain = { domain, name, enabled ->
                                viewModel.togglePredefinedBlockedDomain(domain, name, enabled)
                            },
                            onAddCustomDomain = { raw, includeSubdomains ->
                                viewModel.addCustomBlockedDomain(raw, includeSubdomains)
                            },
                            onSetDomainEnabled = { rule, enabled ->
                                viewModel.setBlockedDomainEnabled(rule, enabled)
                            },
                            onSetDomainIncludeSubdomains = { rule, includeSubdomains ->
                                viewModel.setBlockedDomainIncludeSubdomains(rule, includeSubdomains)
                            },
                            onRemoveBlockedDomain = { domain ->
                                viewModel.removeBlockedDomain(domain)
                            },
                            onVpnConsentResult = { granted -> viewModel.onVpnConsentResult(granted) },
                            onStopWebsiteVpn = { viewModel.stopWebsiteVpn() }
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
                            folders = uiState.routineFolders,
                            onCreateFolder = { name, mask -> viewModel.createRoutineFolder(name, mask) },
                            onBack = safePopBackStack,
                            onUploadPhoto = { id, uri -> viewModel.uploadRoutinePhoto(id, uri) },
                            onRemovePhoto = { routine -> viewModel.removeRoutinePhoto(routine) },
                            onUpdateRoutine = { routine, title, subtitle, folderId, weekdaysMask ->
                                viewModel.updateRoutine(routine, title, subtitle, folderId, weekdaysMask)
                            },
                            onDeleteRoutine = { routine -> viewModel.deleteRoutine(routine) },
                            onAddTask = { id, title, xp, time -> viewModel.addTask(id, title, xp, time) },
                            onUpdateTask = { task, title, xp, time -> viewModel.updateTask(task, title, xp, time) },
                            onToggleTask = { task -> viewModel.toggleTask(task) },
                            onDeleteTask = { id -> viewModel.deleteTask(id) }
                        )
                    }
                }
            }
        }

        XpPulseBanner(
            event = xpPulse,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .windowInsetsPadding(topAndSideCutout)
                .padding(top = 12.dp, start = 16.dp, end = 16.dp)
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
            folders = uiState.routineFolders,
            initialFolderId = initialCreateRoutineFolderId,
            onCreateFolderInline = { name, mask -> viewModel.createRoutineFolder(name, mask) },
            onDismiss = { showCreateRoutineDialog = false },
            onConfirm = { title, subtitle, artKey, folderId, weekdaysMask ->
                showCreateRoutineDialog = false
                viewModel.createRoutine(title, subtitle, artKey, folderId, weekdaysMask) { newId ->
                    safeNavigate(MonoliteRoutes.routineDetail(newId))
                }
            }
        )
    }
}

private data class NavDestinationSpec(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val mainNavDestinations = listOf(
    NavDestinationSpec(MonoliteRoutes.ROUTINES, R.string.nav_routines, Icons.Filled.GridView, Icons.Outlined.GridView, "nav_tab_routines"),
    NavDestinationSpec(MonoliteRoutes.TASKS, R.string.nav_tasks, Icons.Filled.CheckCircle, Icons.Outlined.CheckCircle, "nav_tab_tasks"),
    NavDestinationSpec(MonoliteRoutes.HABITS, R.string.nav_habits, Icons.Filled.Loop, Icons.Outlined.Loop, "nav_tab_habits"),
    NavDestinationSpec(MonoliteRoutes.FOCUS, R.string.nav_focus, Icons.Filled.Timer, Icons.Outlined.Timer, "nav_tab_focus"),
    NavDestinationSpec(MonoliteRoutes.MONEY, R.string.nav_money, Icons.Filled.AccountBalanceWallet, Icons.Outlined.AccountBalanceWallet, "nav_tab_money"),
    NavDestinationSpec(MonoliteRoutes.BOTTLE, R.string.nav_bottle, Icons.Filled.Science, Icons.Outlined.Science, "nav_tab_bottle"),
    NavDestinationSpec(MonoliteRoutes.STREAK, R.string.nav_streak, Icons.AutoMirrored.Filled.ShowChart, Icons.AutoMirrored.Outlined.ShowChart, "nav_tab_streak")
)

@Composable
private fun MonoliteNavigationRail(
    currentRoute: String,
    onNavigate: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxHeight()
            .background(ObsidianSurface.copy(alpha = 0.96f))
            .border(1.dp, ObsidianBorderSubtle)
            .windowInsetsPadding(
                WindowInsets.statusBars
                    .union(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom + WindowInsetsSides.Left))
                    .union(WindowInsets.displayCutout.only(WindowInsetsSides.Left + WindowInsetsSides.Top))
            )
            .width(88.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        MonoliteLogoMark(modifier = Modifier.size(22.dp))
        Spacer(modifier = Modifier.height(6.dp))

        mainNavDestinations.forEach { dest ->
            val selected = currentRoute == dest.route
            val label = stringResource(dest.labelRes)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (selected) PureLumen else ObsidianCard)
                    .border(
                        width = 1.dp,
                        color = if (selected) PureLumen else ObsidianBorderSubtle,
                        shape = RoundedCornerShape(16.dp)
                    )
                    .clickable { onNavigate(dest.route) }
                    .padding(horizontal = 4.dp, vertical = 8.dp)
                    .testTag(dest.testTag),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                    contentDescription = label,
                    tint = if (selected) ObsidianVoid else SilverText,
                    modifier = Modifier.size(19.dp)
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = if (selected) ObsidianVoid else SilverText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
internal fun MonoliteMainBottomBar(
    currentRoute: String,
    onNavigate: (String) -> Unit
) {
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .background(ObsidianSurface.copy(alpha = 0.96f))
            .border(1.dp, ObsidianBorderSubtle)
            .windowInsetsPadding(
                WindowInsets.navigationBars.union(
                    WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)
                )
            )
            .padding(horizontal = 6.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        val fitAllWithoutScroll = maxWidth >= 368.dp && fontScale <= 1.15f
        if (fitAllWithoutScroll) {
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
                mainNavDestinations.forEach { dest ->
                    val selected = currentRoute == dest.route
                    val label = stringResource(dest.labelRes)
                    BottomNavTabItem(
                        label = label,
                        selected = selected,
                        icon = if (selected) dest.selectedIcon else dest.unselectedIcon,
                        onClick = { onNavigate(dest.route) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag(dest.testTag)
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(50))
                    .background(ObsidianCard)
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(50))
                    .horizontalScroll(rememberScrollState())
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                mainNavDestinations.forEach { dest ->
                    val selected = currentRoute == dest.route
                    val label = stringResource(dest.labelRes)
                    BottomNavTabItem(
                        label = label,
                        selected = selected,
                        icon = if (selected) dest.selectedIcon else dest.unselectedIcon,
                        onClick = { onNavigate(dest.route) },
                        modifier = Modifier
                            .widthIn(min = 52.dp)
                            .testTag(dest.testTag)
                    )
                }
            }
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
            .minimumInteractiveComponentSize()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(50))
            .background(if (selected) PureLumen else ObsidianCard)
            .clickable(onClick = onClick)
            .padding(horizontal = 3.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (selected) ObsidianVoid else SilverText,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 10.sp),
            color = if (selected) ObsidianVoid else SilverText,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}
