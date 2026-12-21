package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.res.stringResource
import com.example.R
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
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
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.AlarmSoundMode
import com.example.data.AlarmSoundPreference
import com.example.data.BlockedDomainEntity
import com.example.data.DomainMatcher
import com.example.data.OemCompatibilityHelper
import com.example.data.PomodoroAlertNotifier
import com.example.data.PomodoroPresetEntity
import com.example.data.PomodoroSessionEntity
import com.example.data.ScreenAllowanceSnapshot
import com.example.data.ScreenExchangeMode
import com.example.data.TaskEntity
import com.example.data.WhiteNoiseProfile
import com.example.data.WhiteNoiseUiState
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
import kotlin.math.roundToInt

private data class LinkableTaskOption(
    val task: TaskEntity,
    val sourceLabel: String
)

@Composable
fun FocusScreen(
    uiState: MonoliteUiState,
    openFocusTrigger: Int = 0,
    onSelectPreset: (PomodoroPresetEntity) -> Unit,
    onCreateCustomPreset: (name: String, focusMinutes: Int, restMinutes: Int) -> Unit,
    onDeleteCustomPreset: (Long) -> Unit,
    onSelectLinkedTask: (TaskEntity?, String?) -> Unit,
    onToggleRunning: () -> Unit,
    onResetPomodoro: () -> Unit,
    onSkipRest: () -> Unit = {},
    onCompleteTaskViaPomodoro: () -> Unit,
    onToggleWhiteNoise: () -> Unit = {},
    onSetWhiteNoiseAutoPlay: (Boolean) -> Unit = {},
    onSetWhiteNoiseVolume: (Float) -> Unit = {},
    onSetWhiteNoiseProfile: (WhiteNoiseProfile) -> Unit = {},
    onSelectAlarmSoundMode: (AlarmSoundMode) -> Unit = {},
    onSetCustomAlarmSound: (uri: String, title: String?) -> Unit = { _, _ -> },
    onTogglePreviewAlarmSound: () -> Unit = {},
    onAcceptActiveAlarm: () -> Unit = {},
    onToggleBlockedApp: (InstalledAppInfo, Boolean) -> Unit,
    onSetExchangeMode: (ScreenExchangeMode) -> Unit,
    onSetCustomRatio: (focusUnits: Int, appUnits: Int) -> Unit = { _, _ -> },
    onSpendStackedMinutes: (Int) -> Unit,
    onSpendStackedSeconds: (Long) -> Unit,
    onLockBlockedAppsNow: () -> Unit,
    onReloadInstalledApps: () -> Unit = {},
    onResolveAppIcon: suspend (String) -> ImageBitmap? = { null },
    onTogglePredefinedDomain: (domain: String, displayName: String, enabled: Boolean) -> Unit = { _, _, _ -> },
    onAddCustomDomain: (rawInput: String, includeSubdomains: Boolean) -> Boolean = { _, _ -> false },
    onSetDomainEnabled: (BlockedDomainEntity, Boolean) -> Unit = { _, _ -> },
    onSetDomainIncludeSubdomains: (BlockedDomainEntity, Boolean) -> Unit = { _, _ -> },
    onRemoveBlockedDomain: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val focusState = uiState.focusBlocker
    val allowance = focusState.allowance

    var selectedSubTab by rememberSaveable { mutableIntStateOf(0) } // 0 = Pomodoro, 1 = Blocker
    var blockerModeTab by rememberSaveable { mutableIntStateOf(0) } // 0 = Apps, 1 = Websites
    var showTaskPicker by remember { mutableStateOf(false) }
    var showCustomPresetDialog by remember { mutableStateOf(false) }
    var showCustomRatioDialog by remember { mutableStateOf(false) }
    var showSpendBankDialog by remember { mutableStateOf(false) }
    var showAccessibilityDisclosure by remember { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var customDomainInput by rememberSaveable { mutableStateOf("") }
    var customIncludeSubdomains by rememberSaveable { mutableStateOf(true) }
    var customDomainError by rememberSaveable { mutableStateOf<String?>(null) }
    var hasNotificationPermission by remember {
        mutableStateOf(PomodoroAlertNotifier.hasNotificationPermission(context))
    }
    var promptedNotifOnce by remember { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPermission = granted || PomodoroAlertNotifier.hasNotificationPermission(context)
    }

    val ringtonePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            @Suppress("DEPRECATION")
            val pickedUri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            } else {
                result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            }
            if (pickedUri != null) {
                val title = PomodoroAlertNotifier.resolveRingtoneTitle(context, pickedUri.toString())
                onSetCustomAlarmSound(pickedUri.toString(), title)
            } else {
                onSelectAlarmSoundMode(AlarmSoundMode.BUILTIN_CHIME)
            }
        }
    }

    val audioFilePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val displayName = resolveDocumentAudioName(context, uri)
            onSetCustomAlarmSound(uri.toString(), displayName)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasNotificationPermission = PomodoroAlertNotifier.hasNotificationPermission(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(openFocusTrigger) {
        if (openFocusTrigger > 0) {
            selectedSubTab = 0
        }
    }

    // Only Daily Tasks (standalone Tasks tab, e.g. "Study Science") — never Routine tasks
    val linkableTasks = remember(uiState.normalTasks) {
        uiState.normalTasks
            .filter { !it.isCompleted }
            .map { task -> LinkableTaskOption(task = task, sourceLabel = "Daily Task") }
    }

    val openAccessibilitySettings = {
        if (focusState.isAccessibilityEnabled) {
            OemCompatibilityHelper.openAccessibilitySettingsSafely(context)
        } else {
            showAccessibilityDisclosure = true
        }
    }

    val openAppInfoSettings = {
        OemCompatibilityHelper.openAppInfoSettingsSafely(context)
    }

    val openBatterySettings = {
        OemCompatibilityHelper.openBatterySettingsSafely(context)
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
                        .minimumInteractiveComponentSize()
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
                        .padding(horizontal = 14.dp, vertical = 10.dp)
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

            // Stacked Screentime Bank & Active App Pass Card
            val isUnlockedNow = !allowance.isFocusSessionActive && allowance.remainingUnlockSeconds > 0L
            Column(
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
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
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
                                allowance.remainingUnlockSeconds > 0L -> "ACTIVE PASS • ${formatMmSs(allowance.remainingUnlockSeconds)}"
                                else -> "STACKED BANK • ${formatCompactDuration(allowance.bankedVaultSeconds)}"
                            }
                            Text(
                                text = statusLabel,
                                style = MaterialTheme.typography.labelLarge.copy(fontFamily = MonoFontFamily),
                                color = PureLumen
                            )
                            Text(
                                text = if (allowance.remainingUnlockSeconds > 0L) {
                                    "Banked: ${formatCompactDuration(allowance.bankedVaultSeconds)} • Ratio ${allowance.ratioShortLabel}"
                                } else {
                                    val enabledSitesCount = focusState.blockedDomains.count { it.isEnabled }
                                    "${focusState.blockedApps.size} apps • $enabledSitesCount sites • Ratio ${allowance.ratioSummaryLabel}"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = SilverText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (!allowance.isFocusSessionActive && allowance.bankedVaultSeconds > 0L) {
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("open_spend_bank_dialog")
                                    .clip(RoundedCornerShape(50))
                                    .background(PureLumen)
                                    .clickable { showSpendBankDialog = true }
                                    .padding(horizontal = 12.dp, vertical = 9.dp)
                            ) {
                                Text(
                                    text = "Spend",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ObsidianVoid
                                )
                            }
                        }

                        if (isUnlockedNow) {
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("lock_apps_now_button")
                                    .clip(RoundedCornerShape(50))
                                    .background(ObsidianElevated)
                                    .border(1.dp, ObsidianBorder, RoundedCornerShape(50))
                                    .clickable(onClick = onLockBlockedAppsNow)
                                    .padding(horizontal = 11.dp, vertical = 9.dp)
                            ) {
                                Text(
                                    text = "Re-Bank",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = PureLumen
                                )
                            }
                        }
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
                    label = "Blocker (${focusState.blockedApps.size + focusState.blockedDomains.count { it.isEnabled }})",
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
                        hasNotificationPermission = hasNotificationPermission,
                        onRequestNotificationPermission = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                runCatching {
                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            }
                        },
                        onOpenAppNotificationSettings = openAppInfoSettings,
                        onOpenTaskPicker = { showTaskPicker = true },
                        onOpenCustomPreset = { showCustomPresetDialog = true },
                        onOpenCustomRatio = { showCustomRatioDialog = true },
                        onSelectExchangeMode = onSetExchangeMode,
                        onSelectPreset = onSelectPreset,
                        onDeleteCustomPreset = onDeleteCustomPreset,
                        onToggleRunning = {
                            if (!focusState.pomodoro.isRunning &&
                                !hasNotificationPermission &&
                                !promptedNotifOnce &&
                                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                            ) {
                                promptedNotifOnce = true
                                runCatching {
                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            }
                            onToggleRunning()
                        },
                        onResetPomodoro = onResetPomodoro,
                        onSkipRest = onSkipRest,
                        onCompleteTaskViaPomodoro = onCompleteTaskViaPomodoro,
                        onToggleWhiteNoise = onToggleWhiteNoise,
                        onSetWhiteNoiseAutoPlay = onSetWhiteNoiseAutoPlay,
                        onSetWhiteNoiseVolume = onSetWhiteNoiseVolume,
                        onSetWhiteNoiseProfile = onSetWhiteNoiseProfile,
                        onSelectAlarmSoundMode = onSelectAlarmSoundMode,
                        onOpenPhoneSoundPicker = {
                            val existingUri = focusState.alarmSound.customUri?.let {
                                runCatching { Uri.parse(it) }.getOrNull()
                            } ?: PomodoroAlertNotifier.resolveAlarmUri(context, focusState.alarmSound)
                            val pickerIntent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                                putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALL)
                                putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Choose Pomodoro Alarm Sound")
                                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                                if (existingUri != null) {
                                    putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, existingUri)
                                }
                            }
                            runCatching { ringtonePickerLauncher.launch(pickerIntent) }
                        },
                        onPickAudioFile = {
                            runCatching { audioFilePickerLauncher.launch(arrayOf("audio/*")) }
                        },
                        onTogglePreviewAlarmSound = onTogglePreviewAlarmSound,
                        onAcceptActiveAlarm = onAcceptActiveAlarm,
                        onOpenFullScreenIntentSettings = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                                val intent = Intent(
                                    Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                                    Uri.parse("package:${context.packageName}")
                                )
                                runCatching { context.startActivity(intent) }.onFailure { openAppInfoSettings() }
                            }
                        },
                        onOpenExactAlarmSettings = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                val intent = Intent(
                                    Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                    Uri.parse("package:${context.packageName}")
                                )
                                runCatching { context.startActivity(intent) }.onFailure { openAppInfoSettings() }
                            }
                        }
                    )
                } else {
                    AppBlockerTabContent(
                        uiState = uiState,
                        blockerModeTab = blockerModeTab,
                        onSelectBlockerMode = { blockerModeTab = it },
                        hasNotificationPermission = hasNotificationPermission,
                        onRequestNotificationPermission = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                runCatching {
                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            }
                        },
                        searchQuery = searchQuery,
                        onSearchQueryChange = { searchQuery = it },
                        customDomainInput = customDomainInput,
                        onCustomDomainInputChange = {
                            customDomainInput = it
                            customDomainError = null
                        },
                        customIncludeSubdomains = customIncludeSubdomains,
                        onCustomIncludeSubdomainsChange = { customIncludeSubdomains = it },
                        customDomainError = customDomainError,
                        onCustomDomainErrorChange = { customDomainError = it },
                        onOpenAccessibilitySettings = openAccessibilitySettings,
                        onOpenAppInfoSettings = openAppInfoSettings,
                        onOpenBatterySettings = openBatterySettings,
                        onReloadApps = onReloadInstalledApps,
                        onToggleBlockedApp = onToggleBlockedApp,
                        onTogglePredefinedDomain = onTogglePredefinedDomain,
                        onAddCustomDomain = onAddCustomDomain,
                        onSetDomainEnabled = onSetDomainEnabled,
                        onSetDomainIncludeSubdomains = onSetDomainIncludeSubdomains,
                        onRemoveBlockedDomain = onRemoveBlockedDomain,
                        onSetExchangeMode = onSetExchangeMode,
                        onOpenCustomRatio = { showCustomRatioDialog = true },
                        onResolveAppIcon = onResolveAppIcon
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

    if (showCustomPresetDialog) {
        CustomPomodoroDialog(
            initialFocus = focusState.pomodoro.targetMinutes,
            initialRest = focusState.pomodoro.restMinutes,
            onDismiss = { showCustomPresetDialog = false },
            onConfirm = { name, focusMins, restMins ->
                onCreateCustomPreset(name, focusMins, restMins)
                showCustomPresetDialog = false
            }
        )
    }

    if (showCustomRatioDialog) {
        CustomRatioDialog(
            initialFocusUnits = allowance.ratioFocusUnits,
            initialAppUnits = allowance.ratioAppUnits,
            onDismiss = { showCustomRatioDialog = false },
            onConfirm = { focusUnits, appUnits ->
                onSetCustomRatio(focusUnits, appUnits)
                showCustomRatioDialog = false
            }
        )
    }

    if (showSpendBankDialog) {
        SpendStackedTimeDialog(
            bankedSeconds = allowance.bankedVaultSeconds,
            onDismiss = { showSpendBankDialog = false },
            onSpendMinutes = { mins ->
                onSpendStackedMinutes(mins)
                showSpendBankDialog = false
            },
            onSpendExactSeconds = { secs ->
                onSpendStackedSeconds(secs)
                showSpendBankDialog = false
            }
        )
    }

    if (showAccessibilityDisclosure) {
        AlertDialog(
            onDismissRequest = { showAccessibilityDisclosure = false },
            containerColor = ObsidianElevated,
            titleContentColor = PureLumen,
            textContentColor = SilverText,
            title = {
                Text(
                    text = stringResource(R.string.accessibility_disclosure_title),
                    style = MaterialTheme.typography.titleMedium
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.accessibility_disclosure_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = SilverText
                )
            },
            dismissButton = {
                TextButton(
                    onClick = { showAccessibilityDisclosure = false },
                    modifier = Modifier.testTag("accessibility_disclosure_decline_button")
                ) {
                    Text(
                        text = stringResource(R.string.accessibility_disclosure_decline),
                        color = SilverText
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showAccessibilityDisclosure = false
                        OemCompatibilityHelper.openAccessibilitySettingsSafely(context)
                    },
                    modifier = Modifier.testTag("accessibility_disclosure_agree_button")
                ) {
                    Text(
                        text = stringResource(R.string.accessibility_disclosure_agree),
                        color = PureLumen
                    )
                }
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
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(50))
            .background(if (selected) PureLumen else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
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
    hasNotificationPermission: Boolean,
    onRequestNotificationPermission: () -> Unit,
    onOpenAppNotificationSettings: () -> Unit,
    onOpenTaskPicker: () -> Unit,
    onOpenCustomPreset: () -> Unit,
    onOpenCustomRatio: () -> Unit,
    onSelectExchangeMode: (ScreenExchangeMode) -> Unit,
    onSelectPreset: (PomodoroPresetEntity) -> Unit,
    onDeleteCustomPreset: (Long) -> Unit,
    onToggleRunning: () -> Unit,
    onResetPomodoro: () -> Unit,
    onSkipRest: () -> Unit,
    onCompleteTaskViaPomodoro: () -> Unit,
    onToggleWhiteNoise: () -> Unit,
    onSetWhiteNoiseAutoPlay: (Boolean) -> Unit,
    onSetWhiteNoiseVolume: (Float) -> Unit,
    onSetWhiteNoiseProfile: (WhiteNoiseProfile) -> Unit,
    onSelectAlarmSoundMode: (AlarmSoundMode) -> Unit,
    onOpenPhoneSoundPicker: () -> Unit,
    onPickAudioFile: () -> Unit,
    onTogglePreviewAlarmSound: () -> Unit,
    onAcceptActiveAlarm: () -> Unit,
    onOpenFullScreenIntentSettings: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit
) {
    val pom = uiState.focusBlocker.pomodoro
    val presets = uiState.focusBlocker.presets
    val sessions = uiState.focusBlocker.pomodoroSessions
    val whiteNoise = uiState.focusBlocker.whiteNoise
    val allowance = uiState.focusBlocker.allowance
    val alarmSound = uiState.focusBlocker.alarmSound
    val isAlarmRinging = uiState.focusBlocker.isAlarmRinging
    val isAlarmPreviewPlaying = uiState.focusBlocker.isAlarmPreviewPlaying
    val canUseFullScreenAlarm = uiState.focusBlocker.canUseFullScreenAlarm
    val canScheduleExactAlarms = uiState.focusBlocker.canScheduleExactAlarms

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (!hasNotificationPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("enable_timer_notifications_banner")
                        .clip(RoundedCornerShape(16.dp))
                        .background(ObsidianElevated)
                        .border(1.dp, PureLumen.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                        .clickable { onRequestNotificationPermission() }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.NotificationsActive,
                            contentDescription = "Enable timer alerts",
                            tint = PureLumen,
                            modifier = Modifier.size(18.dp)
                        )
                        Column {
                            Text(
                                text = "Allow Timer Completion Alerts",
                                style = MaterialTheme.typography.labelLarge,
                                color = PureLumen
                            )
                            Text(
                                text = "Tap to allow notifications when focus or rest ends",
                                style = MaterialTheme.typography.labelSmall,
                                color = SilverText
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(50))
                            .background(PureLumen)
                            .clickable(onClick = onRequestNotificationPermission)
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = "Enable",
                            style = MaterialTheme.typography.labelSmall,
                            color = ObsidianVoid
                        )
                    }
                }
            }
        }
        item {
            // Daily Task Link Selector Pill (Strictly Daily Tasks like "Study Science")
            val canChangeLinkedTask = !pom.isRunning && !pom.isBreakPhase && pom.elapsedSeconds == 0L
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("link_task_selector")
                    .clip(RoundedCornerShape(16.dp))
                    .background(ObsidianCard)
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(16.dp))
                    .clickable(enabled = canChangeLinkedTask, onClick = onOpenTaskPicker)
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
                        contentDescription = "Link daily task",
                        tint = if (canChangeLinkedTask) PureLumen else MutedAsh,
                        modifier = Modifier.size(18.dp)
                    )
                    Column {
                        Text(
                            text = pom.linkedTaskTitle ?: "Free Focus (No Daily Task Linked)",
                            style = MaterialTheme.typography.titleMedium,
                            color = PureLumen,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = when {
                                !canChangeLinkedTask -> "Task locked while timer session is in progress"
                                pom.linkedTaskSource != null -> "Recording time for ${pom.linkedTaskSource}"
                                else -> "Tap to link a Daily Task (e.g. Study Science)"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = SilverText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Text(
                    text = when {
                        !canChangeLinkedTask -> "Locked"
                        pom.linkedTaskId != null -> "Change"
                        else -> "Link"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (canChangeLinkedTask) PureLumen else MutedAsh
                )
            }
        }

        item {
            // 5 Default Standard Pomos + User-created Custom Pomos + "+ Custom" builder
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(presets, key = { it.id }) { preset ->
                    val selected = !pom.isBreakPhase &&
                        pom.targetMinutes == preset.focusMinutes &&
                        pom.restMinutes == preset.restMinutes &&
                        pom.presetName == preset.name
                    PomodoroPresetChip(
                        preset = preset,
                        selected = selected,
                        enabled = !pom.isRunning,
                        onClick = { onSelectPreset(preset) },
                        onDelete = if (!preset.isDefault && !pom.isRunning) {
                            { onDeleteCustomPreset(preset.id) }
                        } else null,
                        modifier = Modifier.testTag("preset_chip_${preset.id}")
                    )
                }
                item {
                    Row(
                        modifier = Modifier
                            .heightIn(min = 50.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(ObsidianElevated)
                            .border(1.dp, ObsidianBorder, RoundedCornerShape(16.dp))
                            .clickable(enabled = !pom.isRunning, onClick = onOpenCustomPreset)
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                            .testTag("create_custom_pomo_button"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = "Create custom Pomodoro",
                            tint = if (!pom.isRunning) PureLumen else MutedAsh,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Custom",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (!pom.isRunning) PureLumen else MutedAsh
                        )
                    }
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
                        pom.isBreakPhase -> "REST PHASE • ${pom.restMinutes}M"
                        pom.isRunning -> "FOCUSING • APPS LOCKED"
                        else -> "${pom.presetName.uppercase(Locale.US)} • ${pom.targetMinutes}M / ${pom.restMinutes}M REST"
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
                                pom.isBreakPhase -> "Start Rest"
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
                            .clickable(onClick = if (pom.isBreakPhase && !pom.isRunning) onSkipRest else onResetPomodoro)
                            .padding(horizontal = 20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = if (pom.isBreakPhase && !pom.isRunning) "Skip Rest" else "Reset timer",
                                tint = PureLumen,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = if (pom.isBreakPhase && !pom.isRunning) "Skip Rest" else "Reset",
                                style = MaterialTheme.typography.labelLarge,
                                color = PureLumen
                            )
                        }
                    }
                }
            }

        if (pom.isBreakPhase) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rest_discipline_card")
                        .clip(RoundedCornerShape(16.dp))
                        .background(ObsidianElevated)
                        .border(1.dp, PureLumen.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = if (pom.usedBlockedAppDuringBreak) {
                            "REST PHASE • BLOCKED APP USED"
                        } else {
                            "REST DISCIPLINE BONUS (+${pom.restMinutes}M)"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = PureLumen
                    )
                    Text(
                        text = if (pom.usedBlockedAppDuringBreak) {
                            "You watched a blocked app during this rest timer, so no rest bonus will stack this cycle. Your earned bank time stays available."
                        } else {
                            "Skip YouTube & blocked apps while this ${pom.restMinutes}m rest timer runs to stack +${pom.restMinutes}m bonus — or tap Spend above / open a blocked app to watch now."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = SilverText
                    )
                }
            }
        }

        item {
            FocusRatioSelectorCard(
                allowance = allowance,
                onSelectMode = onSelectExchangeMode,
                onOpenCustomRatio = onOpenCustomRatio
            )
        }

        if (pom.elapsedSeconds > 0L && !pom.isBreakPhase) {
            item {
                val actionTitle = if (pom.linkedTaskId != null) {
                    "Complete Task & Stack Time (${formatMmSs(pom.elapsedSeconds)})"
                } else {
                    "Finish & Stack Time (${formatMmSs(pom.elapsedSeconds)})"
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("complete_task_pomodoro_button")
                        .heightIn(min = 50.dp)
                        .clip(RoundedCornerShape(50))
                        .background(ObsidianElevated)
                        .border(1.dp, PureLumen.copy(alpha = 0.7f), RoundedCornerShape(50))
                        .clickable(onClick = onCompleteTaskViaPomodoro)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = "Complete and stack focus time",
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
            WhiteNoisePlayerCard(
                whiteNoise = whiteNoise,
                onToggleManual = onToggleWhiteNoise,
                onSetAutoPlay = onSetWhiteNoiseAutoPlay,
                onSetVolume = onSetWhiteNoiseVolume,
                onSetProfile = onSetWhiteNoiseProfile
            )
        }

        item {
            LockScreenAlarmCard(
                alarmSound = alarmSound,
                isAlarmRinging = isAlarmRinging,
                isPreviewPlaying = isAlarmPreviewPlaying,
                canUseFullScreenAlarm = canUseFullScreenAlarm,
                canScheduleExactAlarms = canScheduleExactAlarms,
                onSelectMode = onSelectAlarmSoundMode,
                onChoosePhoneSound = onOpenPhoneSoundPicker,
                onChooseAudioFile = onPickAudioFile,
                onTogglePreview = onTogglePreviewAlarmSound,
                onAcceptActiveAlarm = onAcceptActiveAlarm,
                onOpenFullScreenSettings = onOpenFullScreenIntentSettings,
                onOpenExactAlarmSettings = onOpenExactAlarmSettings
            )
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
                        text = "No focus records yet. Complete a timer or linked daily task to stack distracting-app minutes into your bank.",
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
private fun PomodoroPresetChip(
    preset: PomodoroPresetEntity,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    onDelete: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .heightIn(min = 50.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) PureLumen else ObsidianCard)
            .border(
                width = 1.dp,
                color = if (selected) PureLumen else ObsidianBorder,
                shape = RoundedCornerShape(16.dp)
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column {
            Text(
                text = preset.name,
                style = MaterialTheme.typography.labelMedium,
                color = when {
                    selected -> ObsidianVoid
                    enabled -> PureLumen
                    else -> MutedAsh
                }
            )
            Text(
                text = "${preset.focusMinutes}m • ${preset.restMinutes}m rest",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = MonoFontFamily,
                    fontSize = 10.sp
                ),
                color = when {
                    selected -> ObsidianVoid.copy(alpha = 0.78f)
                    enabled -> SilverText
                    else -> MutedAsh
                }
            )
        }
        if (onDelete != null) {
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(CircleShape)
                    .clickable(onClick = onDelete)
                    .padding(6.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Delete custom preset",
                    tint = if (selected) ObsidianVoid.copy(alpha = 0.75f) else MutedAsh,
                    modifier = Modifier.size(15.dp)
                )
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

    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        val adaptiveSize = minOf(maxWidth * 0.72f, 236.dp).coerceAtLeast(168.dp)
        Box(
            modifier = Modifier
                .size(adaptiveSize)
                .padding(6.dp),
            contentAlignment = Alignment.Center
        ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = 15.dp.toPx()
            val diameter = size.minDimension - strokePx * 1.4f
            val topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
            val arcSize = Size(diameter, diameter)

            drawArc(
                color = Color(0xFF050507),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx + 6.dp.toPx())
            )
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
                drawArc(
                    color = PureLumen.copy(alpha = 0.22f),
                    startAngle = -90f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx + 10.dp.toPx(), cap = StrokeCap.Round)
                )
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
}

@Composable
private fun WhiteNoisePlayerCard(
    whiteNoise: WhiteNoiseUiState,
    onToggleManual: () -> Unit,
    onSetAutoPlay: (Boolean) -> Unit,
    onSetVolume: (Float) -> Unit,
    onSetProfile: (WhiteNoiseProfile) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("white_noise_card")
            .clip(RoundedCornerShape(18.dp))
            .background(ObsidianCard)
            .border(
                width = 1.dp,
                color = if (whiteNoise.isPlaying) PureLumen.copy(alpha = 0.45f) else ObsidianBorderSubtle,
                shape = RoundedCornerShape(18.dp)
            )
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(if (whiteNoise.isPlaying) PureLumen else ObsidianElevated)
                        .border(1.dp, ObsidianBorder, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (whiteNoise.isPlaying) {
                            Icons.Outlined.GraphicEq
                        } else {
                            Icons.AutoMirrored.Outlined.VolumeOff
                        },
                        contentDescription = "White noise status",
                        tint = if (whiteNoise.isPlaying) ObsidianVoid else PureLumen,
                        modifier = Modifier.size(18.dp)
                    )
                }

                Column {
                    Text(
                        text = "AMBIENT WHITE NOISE",
                        style = MaterialTheme.typography.labelSmall,
                        color = MutedAsh
                    )
                    Text(
                        text = if (whiteNoise.isPlaying) {
                            "Playing • ${whiteNoise.profile.label}"
                        } else {
                            "Off • ${whiteNoise.profile.label}"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = PureLumen
                    )
                }
            }

            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("white_noise_toggle_button")
                    .clip(RoundedCornerShape(50))
                    .background(if (whiteNoise.isPlaying) ObsidianElevated else PureLumen)
                    .border(1.dp, PureLumen.copy(alpha = 0.45f), RoundedCornerShape(50))
                    .clickable(onClick = onToggleManual)
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (whiteNoise.isPlaying) {
                            Icons.AutoMirrored.Outlined.VolumeOff
                        } else {
                            Icons.AutoMirrored.Outlined.VolumeUp
                        },
                        contentDescription = if (whiteNoise.isPlaying) "Turn white noise off" else "Turn white noise on",
                        tint = if (whiteNoise.isPlaying) PureLumen else ObsidianVoid,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (whiteNoise.isPlaying) "Turn Off" else "Turn On",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (whiteNoise.isPlaying) PureLumen else ObsidianVoid
                    )
                }
            }
        }

        // Tone profile chips
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            WhiteNoiseProfile.entries.forEach { profile ->
                val selected = whiteNoise.profile == profile
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("white_noise_profile_${profile.name.lowercase()}")
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) PureLumen else ObsidianElevated)
                        .border(
                            width = 1.dp,
                            color = if (selected) PureLumen else ObsidianBorder,
                            shape = RoundedCornerShape(12.dp)
                        )
                        .clickable { onSetProfile(profile) }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = profile.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) ObsidianVoid else PureLumen
                    )
                }
            }
        }

        // Volume slider
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.VolumeUp,
                contentDescription = "White noise volume",
                tint = SilverText,
                modifier = Modifier.size(18.dp)
            )
            Slider(
                value = whiteNoise.volume.coerceIn(0.05f, 1f),
                onValueChange = onSetVolume,
                valueRange = 0.05f..1f,
                colors = SliderDefaults.colors(
                    thumbColor = PureLumen,
                    activeTrackColor = PureLumen,
                    inactiveTrackColor = ObsidianBorder
                ),
                modifier = Modifier
                    .weight(1f)
                    .testTag("white_noise_volume_slider")
            )
            Text(
                text = "${(whiteNoise.volume * 100f).roundToInt()}%",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                color = SilverText
            )
        }

        // Auto-play with Focus Timer toggle (default ON)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(ObsidianElevated)
                .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(12.dp))
                .toggleable(
                    value = whiteNoise.autoPlayWithTimer,
                    role = Role.Switch,
                    onValueChange = onSetAutoPlay
                )
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Auto-play with Focus Timer",
                    style = MaterialTheme.typography.labelLarge,
                    color = PureLumen
                )
                Text(
                    text = "Turns on automatically when you start focusing",
                    style = MaterialTheme.typography.labelSmall,
                    color = SilverText
                )
            }
            Switch(
                checked = whiteNoise.autoPlayWithTimer,
                onCheckedChange = null,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = ObsidianVoid,
                    checkedTrackColor = PureLumen,
                    uncheckedThumbColor = SilverText,
                    uncheckedTrackColor = ObsidianVoid,
                    uncheckedBorderColor = ObsidianBorder
                ),
                modifier = Modifier.testTag("white_noise_auto_switch")
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LockScreenAlarmCard(
    alarmSound: AlarmSoundPreference,
    isAlarmRinging: Boolean,
    isPreviewPlaying: Boolean,
    canUseFullScreenAlarm: Boolean,
    canScheduleExactAlarms: Boolean,
    onSelectMode: (AlarmSoundMode) -> Unit,
    onChoosePhoneSound: () -> Unit,
    onChooseAudioFile: () -> Unit,
    onTogglePreview: () -> Unit,
    onAcceptActiveAlarm: () -> Unit,
    onOpenFullScreenSettings: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("pomodoro_alarm_card")
            .clip(RoundedCornerShape(18.dp))
            .background(ObsidianCard)
            .border(
                width = 1.dp,
                color = if (isAlarmRinging || isPreviewPlaying) PureLumen.copy(alpha = 0.55f) else ObsidianBorderSubtle,
                shape = RoundedCornerShape(18.dp)
            )
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(if (isAlarmRinging || isPreviewPlaying) PureLumen else ObsidianElevated)
                        .border(1.dp, ObsidianBorder, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Alarm,
                        contentDescription = "Lock screen alarm status",
                        tint = if (isAlarmRinging || isPreviewPlaying) ObsidianVoid else PureLumen,
                        modifier = Modifier.size(18.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "LOCK-SCREEN ALARM",
                        style = MaterialTheme.typography.labelSmall,
                        color = MutedAsh
                    )
                    Text(
                        text = alarmSound.customTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = PureLumen,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("alarm_selected_sound_title")
                    )
                    Text(
                        text = "Stops white/brown noise first before ringing",
                        style = MaterialTheme.typography.labelSmall,
                        color = SilverText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("alarm_preview_button")
                    .clip(RoundedCornerShape(50))
                    .background(if (isPreviewPlaying) PureLumen else ObsidianElevated)
                    .border(1.dp, PureLumen.copy(alpha = 0.45f), RoundedCornerShape(50))
                    .clickable(onClick = onTogglePreview)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (isPreviewPlaying) "Stop" else "Test Ring",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isPreviewPlaying) ObsidianVoid else PureLumen
                )
            }
        }

        if (isAlarmRinging) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag("alarm_inline_accept_button")
                    .clip(RoundedCornerShape(12.dp))
                    .background(PureLumen)
                    .clickable(onClick = onAcceptActiveAlarm)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Alarm Ringing • Tap to Accept & Stop",
                    style = MaterialTheme.typography.labelLarge,
                    color = ObsidianVoid
                )
            }
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                AlarmSoundMode.PHONE_ALARM to "Phone Alarm",
                AlarmSoundMode.PHONE_RINGTONE to "Ringtone",
                AlarmSoundMode.BUILTIN_CHIME to "Monolite Chime"
            ).forEach { (mode, label) ->
                val selected = alarmSound.mode == mode
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("alarm_mode_${mode.name.lowercase()}")
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) PureLumen else ObsidianElevated)
                        .border(
                            width = 1.dp,
                            color = if (selected) PureLumen else ObsidianBorder,
                            shape = RoundedCornerShape(12.dp)
                        )
                        .clickable { onSelectMode(mode) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) ObsidianVoid else PureLumen,
                        maxLines = 1
                    )
                }
            }

            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("alarm_choose_phone_sound")
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (alarmSound.mode == AlarmSoundMode.CUSTOM_URI) PureLumen else ObsidianElevated)
                    .border(
                        width = 1.dp,
                        color = if (alarmSound.mode == AlarmSoundMode.CUSTOM_URI) PureLumen else ObsidianBorder,
                        shape = RoundedCornerShape(12.dp)
                    )
                    .clickable(onClick = onChoosePhoneSound)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.MusicNote,
                        contentDescription = null,
                        tint = if (alarmSound.mode == AlarmSoundMode.CUSTOM_URI) ObsidianVoid else PureLumen,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "Phone Sounds",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (alarmSound.mode == AlarmSoundMode.CUSTOM_URI) ObsidianVoid else PureLumen,
                        maxLines = 1
                    )
                }
            }

            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("alarm_pick_audio_file")
                    .clip(RoundedCornerShape(12.dp))
                    .background(ObsidianElevated)
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(12.dp))
                    .clickable(onClick = onChooseAudioFile)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Pick Audio File",
                    style = MaterialTheme.typography.labelMedium,
                    color = PureLumen,
                    maxLines = 1
                )
            }
        }

        if (!canUseFullScreenAlarm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(12.dp))
                    .background(ObsidianElevated)
                    .border(1.dp, PureLumen.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                    .clickable(onClick = onOpenFullScreenSettings)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Allow Lock-Screen Full-Screen Alarm",
                    style = MaterialTheme.typography.labelMedium,
                    color = PureLumen,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "Grant",
                    style = MaterialTheme.typography.labelSmall,
                    color = SilverText
                )
            }
        }

        if (!canScheduleExactAlarms && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(12.dp))
                    .background(ObsidianElevated)
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(12.dp))
                    .clickable(onClick = onOpenExactAlarmSettings)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Allow Exact Alarms for zero Doze delay",
                    style = MaterialTheme.typography.labelMedium,
                    color = SilverText,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "Allow",
                    style = MaterialTheme.typography.labelSmall,
                    color = PureLumen
                )
            }
        }
    }
}

private fun resolveDocumentAudioName(context: android.content.Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) cursor.getString(idx) else null
            } else null
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')
}

@Composable
internal fun PomodoroRecordCard(session: PomodoroSessionEntity) {
    val timeFormatter = remember { SimpleDateFormat("h:mm a", Locale.getDefault()) }
    val isRestBonus = session.actualFocusedSeconds == 0L && session.unlockSecondsEarned > 0L
    val tag = when {
        session.completedTask -> "Daily Task Completed"
        isRestBonus -> "Rest Discipline Bonus"
        else -> "Focus Session"
    }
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
            Text(
                text = "$tag • ${timeFormatter.format(Date(session.completedAt))}",
                style = MaterialTheme.typography.labelSmall,
                color = SilverText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.width(10.dp))

        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = if (isRestBonus) {
                    "${formatCompactDuration(session.targetSeconds)} rest"
                } else {
                    formatCompactDuration(session.actualFocusedSeconds)
                },
                style = MaterialTheme.typography.labelLarge.copy(fontFamily = MonoFontFamily),
                color = PureLumen
            )
            Text(
                text = "+${formatCompactDuration(session.unlockSecondsEarned)} banked",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                color = MutedAsh
            )
        }
    }
}

@Composable
private fun AppBlockerTabContent(
    uiState: MonoliteUiState,
    blockerModeTab: Int,
    onSelectBlockerMode: (Int) -> Unit,
    hasNotificationPermission: Boolean,
    onRequestNotificationPermission: () -> Unit,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    customDomainInput: String,
    onCustomDomainInputChange: (String) -> Unit,
    customIncludeSubdomains: Boolean,
    onCustomIncludeSubdomainsChange: (Boolean) -> Unit,
    customDomainError: String?,
    onCustomDomainErrorChange: (String?) -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenAppInfoSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onReloadApps: () -> Unit,
    onToggleBlockedApp: (InstalledAppInfo, Boolean) -> Unit,
    onTogglePredefinedDomain: (String, String, Boolean) -> Unit,
    onAddCustomDomain: (String, Boolean) -> Boolean,
    onSetDomainEnabled: (BlockedDomainEntity, Boolean) -> Unit,
    onSetDomainIncludeSubdomains: (BlockedDomainEntity, Boolean) -> Unit,
    onRemoveBlockedDomain: (String) -> Unit,
    onSetExchangeMode: (ScreenExchangeMode) -> Unit,
    onOpenCustomRatio: () -> Unit,
    onResolveAppIcon: suspend (String) -> ImageBitmap?
) {
    val focusState = uiState.focusBlocker
    val allowance = focusState.allowance
    val guidance = focusState.oemGuidance
    val enabledSitesCount = focusState.blockedDomains.count { it.isEnabled }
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
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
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
                    label = "Apps (${focusState.blockedApps.size})",
                    icon = Icons.Outlined.Apps,
                    selected = blockerModeTab == 0,
                    onClick = { onSelectBlockerMode(0) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("blocker_mode_apps")
                )
                FocusSubTabButton(
                    label = "Websites ($enabledSitesCount)",
                    icon = Icons.Outlined.Language,
                    selected = blockerModeTab == 1,
                    onClick = { onSelectBlockerMode(1) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("blocker_mode_websites")
                )
            }
        }

        if (blockerModeTab == 0) {
            if (!focusState.isAccessibilityEnabled || guidance.steps.isNotEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("oem_compatibility_setup_card")
                            .clip(RoundedCornerShape(20.dp))
                            .background(ObsidianElevated)
                            .border(1.dp, PureLumen.copy(alpha = 0.55f), RoundedCornerShape(20.dp))
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = if (!focusState.isAccessibilityEnabled) {
                                "ENABLE MONOLITE FOCUS SHIELD"
                            } else {
                                guidance.title.uppercase(Locale.US)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MutedAsh
                        )
                        Text(
                            text = if (!focusState.isAccessibilityEnabled) {
                                guidance.summary.ifBlank {
                                    "Grant Accessibility Service permission so Monolite can detect when a blocked app opens and let you spend stacked minutes on it."
                                }
                            } else {
                                guidance.summary
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = PureLumen
                        )
                        if (!focusState.isAccessibilityEnabled) {
                            Text(
                                text = stringResource(R.string.accessibility_inline_disclosure),
                                style = MaterialTheme.typography.bodySmall,
                                color = SilverText
                            )
                        }
                        guidance.steps.forEachIndexed { idx, step ->
                            Text(
                                text = "${idx + 1}. $step",
                                style = MaterialTheme.typography.bodySmall,
                                color = SilverText
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        if (!focusState.isAccessibilityEnabled) {
                            MonolitePillButton(
                                text = "Open Accessibility Settings",
                                filled = true,
                                onClick = onOpenAccessibilitySettings,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("enable_accessibility_button")
                            )
                        } else if (!hasNotificationPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            MonolitePillButton(
                                text = "Allow Timer Notifications",
                                filled = true,
                                onClick = onRequestNotificationPermission,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("enable_notifications_oem_button")
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            MonolitePillButton(
                                text = "App Info",
                                filled = false,
                                onClick = onOpenAppInfoSettings,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("open_app_info_button")
                            )
                            MonolitePillButton(
                                text = "Battery",
                                filled = false,
                                onClick = onOpenBatterySettings,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("open_battery_settings_button")
                            )
                        }
                    }
                }
            }

            item {
                FocusRatioSelectorCard(
                    allowance = allowance,
                    onSelectMode = onSetExchangeMode,
                    onOpenCustomRatio = onOpenCustomRatio
                )
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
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
                            .weight(1f)
                            .testTag("search_blocked_apps_input")
                    )
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(ObsidianCard)
                            .border(1.dp, ObsidianBorder, RoundedCornerShape(16.dp))
                            .clickable(onClick = onReloadApps)
                            .testTag("refresh_installed_apps_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Refresh installed apps",
                            tint = PureLumen,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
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
                        onResolveAppIcon = onResolveAppIcon,
                        onToggle = { checked -> onToggleBlockedApp(app, checked) }
                    )
                }
            }
        } else {
            // WEBSITES BLOCKER TAB (Shared Screentime Bank + Event-Driven Accessibility Shield)
            item {
                val webStatus = focusState.websiteBlockerStatus
                val isA11yEnabled = focusState.isAccessibilityEnabled
                val enabledRuleCount = focusState.blockedDomains.count { it.isEnabled }
                val extractionState = webStatus.lastExtractionState
                val isUnverifiedWarning = isA11yEnabled && (
                    extractionState == com.example.blocker.UrlExtractionState.MISSING_OR_UNREADABLE ||
                        extractionState == com.example.blocker.UrlExtractionState.UNSUPPORTED_BROWSER
                    )
                val statusHeadline = when {
                    !isA11yEnabled -> "Paused • Enable Accessibility to block websites"
                    enabledRuleCount == 0 -> "Ready • Add or enable a website rule"
                    extractionState == com.example.blocker.UrlExtractionState.UNSUPPORTED_BROWSER ->
                        "Active • Last browser is unsupported"
                    extractionState == com.example.blocker.UrlExtractionState.MISSING_OR_UNREADABLE ->
                        "Active • URL bar unavailable in last browser"
                    else -> "Active • ${webStatus.blockedCountToday} blocked today"
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("website_shield_status_card")
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (isA11yEnabled) ObsidianElevated else ObsidianCard)
                        .border(
                            width = 1.dp,
                            color = if (isA11yEnabled && !isUnverifiedWarning) {
                                PureLumen.copy(alpha = 0.55f)
                            } else {
                                ObsidianBorder
                            },
                            shape = RoundedCornerShape(20.dp)
                        )
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(if (isA11yEnabled && !isUnverifiedWarning) PureLumen else ObsidianElevated)
                                    .border(1.dp, ObsidianBorder, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Language,
                                    contentDescription = "Accessibility website shield",
                                    tint = if (isA11yEnabled && !isUnverifiedWarning) ObsidianVoid else PureLumen,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Column {
                                Text(
                                    text = "ACCESSIBILITY WEBSITE SHIELD",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MutedAsh
                                )
                                Text(
                                    text = statusHeadline,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = PureLumen
                                )
                            }
                        }

                        if (!isA11yEnabled) {
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("website_shield_action_button")
                                    .clip(RoundedCornerShape(50))
                                    .background(PureLumen)
                                    .border(1.dp, PureLumen.copy(alpha = 0.45f), RoundedCornerShape(50))
                                    .clickable(onClick = onOpenAccessibilitySettings)
                                    .padding(horizontal = 14.dp, vertical = 10.dp)
                            ) {
                                Text(
                                    text = "Enable",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ObsidianVoid
                                )
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("website_shield_action_button")
                                    .clip(RoundedCornerShape(50))
                                    .background(ObsidianCard)
                                    .border(1.dp, PureLumen.copy(alpha = 0.35f), RoundedCornerShape(50))
                                    .clickable(onClick = onOpenAccessibilitySettings)
                                    .padding(horizontal = 14.dp, vertical = 10.dp)
                            ) {
                                Text(
                                    text = "Settings",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = PureLumen
                                )
                            }
                        }
                    }

                    Text(
                        text = if (isA11yEnabled) {
                            "Event-driven browser address bar detection — no VPN tunnel, no Private DNS conflicts, and zero browsing data leaves your device. Monitoring $enabledRuleCount active domain rule${if (enabledRuleCount == 1) "" else "s"}."
                        } else {
                            "Monolite blocks distracting websites by reading only the address bar URL of supported browsers via Accessibility Service — no VPN required."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = SilverText
                    )

                    if (isUnverifiedWarning) {
                        Text(
                            text = if (extractionState == com.example.blocker.UrlExtractionState.UNSUPPORTED_BROWSER) {
                                "The last browser used does not expose a supported address bar. Sites opened in it are treated as unverified — switch to a supported browser for enforcement."
                            } else {
                                "Monolite could not read the address bar URL in the last browser window (it may be hidden, scrolled, or private). Unreadable URLs are never assumed safe."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = PureLumen
                        )
                    }
                }
            }

            if (!focusState.isAccessibilityEnabled) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("website_a11y_warning_card")
                            .clip(RoundedCornerShape(18.dp))
                            .background(ObsidianElevated)
                            .border(1.dp, PureLumen.copy(alpha = 0.55f), RoundedCornerShape(18.dp))
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.WarningAmber,
                                contentDescription = "Accessibility required for website blocking",
                                tint = PureLumen,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "ACCESSIBILITY REQUIRED",
                                style = MaterialTheme.typography.labelSmall,
                                color = PureLumen
                            )
                        }
                        Text(
                            text = "Enable Monolite Focus Shield in Accessibility Settings to block selected websites, enforce your Focus lock, and count down timed website unlock passes accurately.",
                            style = MaterialTheme.typography.bodySmall,
                            color = SilverText
                        )
                        MonolitePillButton(
                            text = "Open Accessibility Settings",
                            filled = true,
                            onClick = onOpenAccessibilitySettings,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("website_enable_accessibility_button")
                        )
                    }
                }
            }

            item {
                FocusRatioSelectorCard(
                    allowance = allowance,
                    onSelectMode = onSetExchangeMode,
                    onOpenCustomRatio = onOpenCustomRatio
                )
            }

            item {
                Text(
                    text = "POPULAR DISTRACTING WEBSITES",
                    style = MaterialTheme.typography.labelSmall,
                    color = MutedAsh
                )
            }

            item {
                val rulesByDomain = remember(focusState.blockedDomains) {
                    focusState.blockedDomains.associateBy { it.domain }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(ObsidianCard)
                        .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(18.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DomainMatcher.PREDEFINED_WEBSITES.forEach { preset ->
                        val existingRule = rulesByDomain[preset.domain]
                        val enabled = existingRule?.isEnabled == true
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .toggleable(
                                    value = enabled,
                                    role = Role.Switch,
                                    onValueChange = { checked ->
                                        onTogglePredefinedDomain(preset.domain, preset.displayName, checked)
                                    }
                                )
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = preset.displayName,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = PureLumen
                                )
                                Text(
                                    text = "${preset.domain} • ${preset.categoryHint}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MutedAsh
                                )
                            }
                            Switch(
                                checked = enabled,
                                onCheckedChange = null,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = ObsidianVoid,
                                    checkedTrackColor = PureLumen,
                                    uncheckedThumbColor = SilverText,
                                    uncheckedTrackColor = ObsidianVoid,
                                    uncheckedBorderColor = ObsidianBorder
                                ),
                                modifier = Modifier.testTag("website_preset_${preset.domain}")
                            )
                        }
                    }
                }
            }

            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(ObsidianCard)
                        .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(18.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "ADD CUSTOM WEBSITE DOMAIN",
                        style = MaterialTheme.typography.labelSmall,
                        color = MutedAsh
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = customDomainInput,
                            onValueChange = onCustomDomainInputChange,
                            placeholder = { Text("e.g. news.ycombinator.com", color = MutedAsh) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = PureLumen,
                                unfocusedBorderColor = ObsidianBorder,
                                focusedTextColor = PureLumen,
                                unfocusedTextColor = PureLumen,
                                cursorColor = PureLumen
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("custom_domain_input")
                        )
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .heightIn(min = 52.dp)
                                .testTag("add_custom_domain_button")
                                .clip(RoundedCornerShape(14.dp))
                                .background(PureLumen)
                                .clickable {
                                    val added = onAddCustomDomain(customDomainInput, customIncludeSubdomains)
                                    if (added) {
                                        onCustomDomainInputChange("")
                                        onCustomDomainErrorChange(null)
                                    } else {
                                        onCustomDomainErrorChange("Enter a valid domain like example.com (not an IP).")
                                    }
                                }
                                .padding(horizontal = 16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Add",
                                style = MaterialTheme.typography.labelLarge,
                                color = ObsidianVoid
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .toggleable(
                                value = customIncludeSubdomains,
                                role = Role.Switch,
                                onValueChange = onCustomIncludeSubdomainsChange
                            ),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Also block subdomains (e.g. m., www.)",
                            style = MaterialTheme.typography.labelMedium,
                            color = SilverText,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = customIncludeSubdomains,
                            onCheckedChange = null,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = ObsidianVoid,
                                checkedTrackColor = PureLumen,
                                uncheckedThumbColor = SilverText,
                                uncheckedTrackColor = ObsidianVoid,
                                uncheckedBorderColor = ObsidianBorder
                            )
                        )
                    }

                    customDomainError?.let { errorText ->
                        Text(
                            text = errorText,
                            style = MaterialTheme.typography.labelSmall,
                            color = PureLumen
                        )
                    }
                }
            }

            if (focusState.blockedDomains.isNotEmpty()) {
                item {
                    Text(
                        text = "CONFIGURED DOMAIN RULES (${focusState.blockedDomains.size})",
                        style = MaterialTheme.typography.labelSmall,
                        color = MutedAsh
                    )
                }
                items(focusState.blockedDomains, key = { it.domain }) { rule ->
                    BlockedDomainRuleRow(
                        rule = rule,
                        onToggleEnabled = { checked -> onSetDomainEnabled(rule, checked) },
                        onToggleSubdomains = { checked -> onSetDomainIncludeSubdomains(rule, checked) },
                        onRemove = { onRemoveBlockedDomain(rule.domain) }
                    )
                }
            }

            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("website_blocker_limitations_card")
                        .clip(RoundedCornerShape(18.dp))
                        .background(ObsidianCard)
                        .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(18.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = "Technical limitations notice",
                            tint = PureLumen,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "SUPPORTED BROWSERS & LIMITATIONS",
                            style = MaterialTheme.typography.labelSmall,
                            color = PureLumen
                        )
                    }
                    Text(
                        text = "• Reactive blocking: Accessibility detects the address bar URL after navigation begins, so it cannot cancel network requests before a page starts loading.\n" +
                            "• Fully supported browsers: Chrome (stable/beta/dev/canary), Brave, Edge, Vivaldi, Kiwi, Bromite, Cromite, Firefox / Nightly / Focus / Fennec / Iceraven, Samsung Internet, and DuckDuckGo.\n" +
                            "• Partial support: Opera, Opera GX, Opera Mini, Tor Browser, Via, Yandex, Mi Browser, and AOSP Browser (view IDs or privacy hardening can hide the address bar).\n" +
                            "• Unsupported / not guaranteed: In-app WebViews, HeyTap, Phoenix, Lightning Browser, and custom browsers that hide address bar accessibility nodes.\n" +
                            "• Privacy: Only the address bar URL node is inspected on-device — never passwords, page body text, or off-device telemetry.",
                        style = MaterialTheme.typography.bodySmall,
                        color = SilverText
                    )
                }
            }
        }
    }
}

@Composable
private fun BlockedDomainRuleRow(
    rule: BlockedDomainEntity,
    onToggleEnabled: (Boolean) -> Unit,
    onToggleSubdomains: (Boolean) -> Unit,
    onRemove: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("website_rule_${rule.domain}")
            .clip(RoundedCornerShape(16.dp))
            .background(if (rule.isEnabled) ObsidianElevated else ObsidianCard)
            .border(
                width = 1.dp,
                color = if (rule.isEnabled) PureLumen.copy(alpha = 0.35f) else ObsidianBorderSubtle,
                shape = RoundedCornerShape(16.dp)
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = rule.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    color = PureLumen,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (rule.includeSubdomains) "${rule.domain} (+subdomains)" else "${rule.domain} (exact only)",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                    color = MutedAsh,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onRemove) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = "Remove domain rule",
                        tint = MutedAsh
                    )
                }
                Switch(
                    checked = rule.isEnabled,
                    onCheckedChange = onToggleEnabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = ObsidianVoid,
                        checkedTrackColor = PureLumen,
                        uncheckedThumbColor = SilverText,
                        uncheckedTrackColor = ObsidianVoid,
                        uncheckedBorderColor = ObsidianBorder
                    )
                )
            }
        }
        Box(
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(50))
                .background(ObsidianCard)
                .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(50))
                .clickable { onToggleSubdomains(!rule.includeSubdomains) }
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Text(
                text = if (rule.includeSubdomains) "Subdomains: Included" else "Subdomains: Excluded",
                style = MaterialTheme.typography.labelSmall,
                color = SilverText
            )
        }
    }
}

@Composable
private fun InstalledAppBlockerRow(
    app: InstalledAppInfo,
    onResolveAppIcon: suspend (String) -> ImageBitmap?,
    onToggle: (Boolean) -> Unit
) {
    var resolvedIcon by remember(app.packageName, app.iconBitmap) { mutableStateOf(app.iconBitmap) }
    LaunchedEffect(app.packageName, app.iconBitmap) {
        if (resolvedIcon == null) {
            resolvedIcon = onResolveAppIcon(app.packageName)
        }
    }
    val iconBitmap = resolvedIcon

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (app.isBlocked) ObsidianElevated else ObsidianCard)
            .border(
                width = 1.dp,
                color = if (app.isBlocked) PureLumen.copy(alpha = 0.35f) else ObsidianBorderSubtle,
                shape = RoundedCornerShape(16.dp)
            )
            .toggleable(
                value = app.isBlocked,
                role = Role.Switch,
                onValueChange = onToggle
            )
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
            onCheckedChange = null,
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
                .widthIn(max = 560.dp)
                .imePadding()
                .clip(RoundedCornerShape(24.dp))
                .background(ObsidianElevated)
                .border(1.dp, ObsidianBorder, RoundedCornerShape(24.dp))
                .padding(20.dp)
        ) {
            Text(
                text = "Link Daily Task",
                style = MaterialTheme.typography.titleLarge,
                color = PureLumen
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Pick a Daily Task (e.g. Study Science). Completing it logs the exact time taken and stacks your reward.",
                style = MaterialTheme.typography.bodySmall,
                color = SilverText
            )
            Spacer(modifier = Modifier.height(14.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 100.dp, max = 260.dp),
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
                                text = "Stack distracting-app minutes without linking a daily task",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isFree) ObsidianVoid.copy(alpha = 0.75f) else SilverText
                            )
                        }
                    }
                }

                if (options.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(ObsidianCard)
                                .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(14.dp))
                                .padding(14.dp)
                        ) {
                            Text(
                                text = "No incomplete Daily Tasks right now. Add one in the Tasks tab.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MutedAsh
                            )
                        }
                    }
                } else {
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
private fun CustomPomodoroDialog(
    initialFocus: Int,
    initialRest: Int,
    onDismiss: () -> Unit,
    onConfirm: (name: String, focusMinutes: Int, restMinutes: Int) -> Unit
) {
    var name by rememberSaveable { mutableStateOf("") }
    var focusText by rememberSaveable(initialFocus) { mutableStateOf(initialFocus.toString()) }
    var restText by rememberSaveable(initialRest) { mutableStateOf(initialRest.toString()) }

    val rawFocus = focusText.toIntOrNull()
    val rawRest = restText.toIntOrNull()
    val parsedFocus = rawFocus?.takeIf { it in 1..180 }
    val parsedRest = rawRest?.takeIf { it in 1..60 }
    val isValid = parsedFocus != null && parsedRest != null
    val validationMessage = when {
        focusText.isNotEmpty() && parsedFocus == null -> "Focus must be between 1 and 180 minutes."
        restText.isNotEmpty() && parsedRest == null -> "Rest must be between 1 and 60 minutes."
        else -> null
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = PureLumen,
        unfocusedBorderColor = ObsidianBorder,
        focusedTextColor = PureLumen,
        unfocusedTextColor = PureLumen,
        cursorColor = PureLumen
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .clip(RoundedCornerShape(24.dp))
                .background(ObsidianElevated)
                .border(1.dp, ObsidianBorder, RoundedCornerShape(24.dp))
                .padding(22.dp)
        ) {
            Text(
                text = "Create Custom Pomo",
                style = MaterialTheme.typography.titleLarge,
                color = PureLumen
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Set your own Focus (1–180m) and Rest (1–60m) lengths.",
                style = MaterialTheme.typography.bodySmall,
                color = SilverText
            )
            Spacer(modifier = Modifier.height(14.dp))

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Name (Optional)", color = SilverText) },
                placeholder = { Text("e.g. Science Block", color = MutedAsh) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = fieldColors,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("custom_pomo_name_input")
            )
            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = focusText,
                    onValueChange = { input -> focusText = input.filter { it.isDigit() }.take(3) },
                    label = { Text("Focus (min)", color = SilverText) },
                    isError = focusText.isNotEmpty() && parsedFocus == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = fieldColors,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("custom_pomo_focus_input")
                )
                OutlinedTextField(
                    value = restText,
                    onValueChange = { input -> restText = input.filter { it.isDigit() }.take(2) },
                    label = { Text("Rest (min)", color = SilverText) },
                    isError = restText.isNotEmpty() && parsedRest == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = fieldColors,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("custom_pomo_rest_input")
                )
            }

            if (validationMessage != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = validationMessage,
                    style = MaterialTheme.typography.labelSmall,
                    color = PureLumen
                )
            }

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
                    text = "Save Pomo",
                    filled = isValid,
                    enabled = isValid,
                    onClick = {
                        if (parsedFocus != null && parsedRest != null) {
                            onConfirm(name.trim(), parsedFocus, parsedRest)
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("confirm_custom_pomo_button")
                )
            }
        }
    }
}

internal fun computeSpendSliderSeconds(rawSeconds: Float, safeBankedSeconds: Long): Long {
    if (safeBankedSeconds <= 0L || !rawSeconds.isFinite()) return 0L
    if (safeBankedSeconds < 60L) return safeBankedSeconds
    val clamped = rawSeconds.coerceIn(60f, safeBankedSeconds.toFloat())
    // Preserve exact remainder seconds when dragged near the maximum.
    if (clamped >= safeBankedSeconds - 30f) {
        return safeBankedSeconds
    }
    val roundedMinute = (clamped / 60f).roundToInt().coerceAtLeast(1)
    return (roundedMinute * 60L).coerceIn(60L, safeBankedSeconds)
}

@Composable
private fun SpendStackedTimeDialog(
    bankedSeconds: Long,
    onDismiss: () -> Unit,
    onSpendMinutes: (Int) -> Unit,
    onSpendExactSeconds: (Long) -> Unit
) {
    val safeBanked = bankedSeconds.coerceAtLeast(0L)
    val bankedMins = (safeBanked / 60L).toInt()
    val hasRemainder = (safeBanked % 60L) > 0L
    var selectedSecs by remember(safeBanked) {
        mutableLongStateOf(
            when {
                safeBanked <= 0L -> 0L
                bankedMins > 0 -> (bankedMins.coerceAtMost(10) * 60L).coerceAtMost(safeBanked)
                else -> safeBanked
            }
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .clip(RoundedCornerShape(24.dp))
                .background(ObsidianElevated)
                .border(1.dp, ObsidianBorder, RoundedCornerShape(24.dp))
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Spend Stacked Time",
                    style = MaterialTheme.typography.titleLarge,
                    color = PureLumen
                )
                Text(
                    text = formatCompactDuration(safeBanked),
                    style = MaterialTheme.typography.labelLarge.copy(fontFamily = MonoFontFamily),
                    color = PureLumen
                )
            }

            Text(
                text = "Choose how much of your stacked screentime to spend on blocked apps right now. Unused time stays stacked.",
                style = MaterialTheme.typography.bodySmall,
                color = SilverText
            )

            if (bankedMins >= 1) {
                val quickChoicesSecs = remember(safeBanked) {
                    (listOf(5, 10, 15, 30, 60)
                        .map { it * 60L }
                        .filter { it < safeBanked }
                        .takeLast(3) + safeBanked)
                        .distinct()
                }
                if (quickChoicesSecs.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        quickChoicesSecs.forEach { optionSecs ->
                            val selected = selectedSecs == optionSecs
                            val isAll = optionSecs == safeBanked
                            val label = when {
                                isAll && hasRemainder -> "All (${formatCompactDuration(safeBanked)})"
                                isAll -> "All (${bankedMins}m)"
                                else -> "${(optionSecs / 60L).toInt()}m"
                            }
                            Box(
                                modifier = Modifier
                                    .weight(if (isAll && hasRemainder) 1.35f else 1f)
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (selected) PureLumen else ObsidianCard)
                                    .border(
                                        width = 1.dp,
                                        color = if (selected) PureLumen else ObsidianBorder,
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .clickable { selectedSecs = optionSecs }
                                    .padding(horizontal = 4.dp, vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                                    color = if (selected) ObsidianVoid else PureLumen,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                if (bankedMins > 1) {
                    val sliderValueSeconds = selectedSecs.coerceIn(60L, safeBanked)
                    val sliderSteps = if (bankedMins in 2..120) bankedMins - 2 else 0
                    Slider(
                        value = sliderValueSeconds.toFloat(),
                        onValueChange = { raw ->
                            selectedSecs = computeSpendSliderSeconds(raw, safeBanked)
                        },
                        valueRange = 60f..safeBanked.toFloat(),
                        steps = sliderSteps,
                        colors = SliderDefaults.colors(
                            thumbColor = PureLumen,
                            activeTrackColor = PureLumen,
                            inactiveTrackColor = ObsidianBorder
                        )
                    )
                }

                val safeChosen = selectedSecs.coerceIn(1L, safeBanked)
                val remaining = (safeBanked - safeChosen).coerceAtLeast(0L)
                Text(
                    text = "Spending ${formatCompactDuration(safeChosen)} • ${formatCompactDuration(remaining)} stays stacked",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                    color = MutedAsh
                )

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
                        text = "Unlock ${formatCompactDuration(safeChosen)}",
                        filled = true,
                        onClick = {
                            if (safeChosen % 60L == 0L) {
                                onSpendMinutes((safeChosen / 60L).toInt())
                            } else {
                                onSpendExactSeconds(safeChosen)
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("confirm_spend_bank_button")
                    )
                }
            } else {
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
                        text = "Unlock ${safeBanked}s",
                        filled = true,
                        onClick = { onSpendExactSeconds(safeBanked) },
                        modifier = Modifier.weight(1f)
                    )
                }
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

@Composable
private fun FocusRatioSelectorCard(
    allowance: ScreenAllowanceSnapshot,
    onSelectMode: (ScreenExchangeMode) -> Unit,
    onOpenCustomRatio: () -> Unit
) {
    val presetModes = listOf(
        ScreenExchangeMode.ONE_TO_ONE to "1:1",
        ScreenExchangeMode.TWO_TO_ONE to "2:1",
        ScreenExchangeMode.THREE_TO_ONE to "3:1",
        ScreenExchangeMode.FIVE_TO_ONE to "5:1"
    )
    val isCustomActive = allowance.exchangeMode == ScreenExchangeMode.CUSTOM

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("focus_ratio_card")
            .clip(RoundedCornerShape(18.dp))
            .background(ObsidianCard)
            .border(1.dp, ObsidianBorderSubtle, RoundedCornerShape(18.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "FOCUS-TO-APP RATIO",
                    style = MaterialTheme.typography.labelSmall,
                    color = MutedAsh
                )
                Text(
                    text = allowance.ratioSummaryLabel,
                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFontFamily),
                    color = PureLumen
                )
            }
            Row(
                modifier = Modifier
                    .testTag("custom_ratio_button")
                    .height(48.dp)
                    .clip(RoundedCornerShape(50))
                    .background(if (isCustomActive) PureLumen else ObsidianElevated)
                    .border(
                        width = 1.dp,
                        color = if (isCustomActive) PureLumen else ObsidianBorder,
                        shape = RoundedCornerShape(50)
                    )
                    .clickable(onClick = onOpenCustomRatio)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Tune,
                    contentDescription = "Set custom ratio",
                    tint = if (isCustomActive) ObsidianVoid else PureLumen,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = if (isCustomActive) "Custom (${allowance.ratioShortLabel})" else "Custom",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isCustomActive) ObsidianVoid else PureLumen
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            presetModes.forEach { (mode, shortTitle) ->
                val selected = allowance.exchangeMode == mode
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("exchange_mode_${mode.name.lowercase()}")
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) PureLumen else ObsidianElevated)
                        .border(
                            width = 1.dp,
                            color = if (selected) PureLumen else ObsidianBorder,
                            shape = RoundedCornerShape(12.dp)
                        )
                        .clickable { onSelectMode(mode) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = shortTitle,
                        style = MaterialTheme.typography.labelLarge.copy(fontFamily = MonoFontFamily),
                        color = if (selected) ObsidianVoid else PureLumen
                    )
                }
            }
        }

        Text(
            text = "Earn ${allowance.ratioAppUnits}m app time per ${allowance.ratioFocusUnits}m focus. Plus skip blocked apps during rest to stack the full rest time!",
            style = MaterialTheme.typography.labelSmall,
            color = SilverText
        )
    }
}

@Composable
private fun CustomRatioDialog(
    initialFocusUnits: Int,
    initialAppUnits: Int,
    onDismiss: () -> Unit,
    onConfirm: (focusUnits: Int, appUnits: Int) -> Unit
) {
    var focusText by rememberSaveable(initialFocusUnits) { mutableStateOf(initialFocusUnits.coerceIn(1, 180).toString()) }
    var appText by rememberSaveable(initialAppUnits, initialFocusUnits) {
        mutableStateOf(initialAppUnits.coerceIn(1, initialFocusUnits.coerceAtLeast(1)).toString())
    }

    val rawFocus = focusText.toIntOrNull()
    val rawApp = appText.toIntOrNull()
    val parsedFocus = rawFocus?.takeIf { it in 1..180 }
    val parsedApp = rawApp?.takeIf { parsedFocus != null && it in 1..parsedFocus }
    val isValid = parsedFocus != null && parsedApp != null
    val validationError = when {
        focusText.isNotEmpty() && parsedFocus == null -> "Focus units must be between 1 and 180."
        appText.isNotEmpty() && parsedFocus != null && parsedApp == null ->
            "App units must be between 1 and $parsedFocus (≤ Focus)."
        appText.isNotEmpty() && parsedApp == null -> "App units must be at least 1."
        else -> null
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = PureLumen,
        unfocusedBorderColor = ObsidianBorder,
        focusedTextColor = PureLumen,
        unfocusedTextColor = PureLumen,
        cursorColor = PureLumen
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .clip(RoundedCornerShape(24.dp))
                .background(ObsidianElevated)
                .border(1.dp, ObsidianBorder, RoundedCornerShape(24.dp))
                .padding(22.dp)
        ) {
            Text(
                text = "Custom Focus : App Ratio",
                style = MaterialTheme.typography.titleLarge,
                color = PureLumen
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Choose how many focus minutes earn how many distracting-app minutes (e.g. 50 focus : 10 app).",
                style = MaterialTheme.typography.bodySmall,
                color = SilverText
            )
            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = focusText,
                    onValueChange = { input -> focusText = input.filter { it.isDigit() }.take(3) },
                    label = { Text("Focus (min)", color = SilverText) },
                    isError = focusText.isNotEmpty() && parsedFocus == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = fieldColors,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("custom_ratio_focus_input")
                )
                Text(
                    text = ":",
                    style = MaterialTheme.typography.headlineSmall.copy(fontFamily = MonoFontFamily),
                    color = PureLumen
                )
                OutlinedTextField(
                    value = appText,
                    onValueChange = { input -> appText = input.filter { it.isDigit() }.take(3) },
                    label = { Text("App (min)", color = SilverText) },
                    isError = appText.isNotEmpty() && parsedApp == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = fieldColors,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("custom_ratio_app_input")
                )
            }

            if (validationError != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = validationError,
                    style = MaterialTheme.typography.labelSmall,
                    color = PureLumen
                )
            } else if (parsedFocus != null && parsedApp != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Preview: ${parsedFocus}m focus → ${parsedApp}m stacked app time",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                    color = PureLumen
                )
            }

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
                    text = "Apply Ratio",
                    filled = isValid,
                    enabled = isValid,
                    onClick = {
                        if (parsedFocus != null && parsedApp != null) {
                            onConfirm(parsedFocus, parsedApp)
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("confirm_custom_ratio_button")
                )
            }
        }
    }
}
