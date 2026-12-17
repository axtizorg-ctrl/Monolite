package com.example.blocker

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.provider.Settings
import android.text.TextUtils
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager
import com.example.data.MonoliteDatabase
import com.example.data.PomodoroCompletionCoordinator
import com.example.data.PomodoroTimerStore
import com.example.data.ScreenAllowanceStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class MonoliteBlockerService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var blockedApps: Map<String, String> = emptyMap()

    @Volatile
    private var currentForegroundPackage: String? = null

    @Volatile
    private var transientOverlayPackages: Set<String> = DEFAULT_TRANSIENT_PACKAGES

    private var monitorJob: Job? = null
    private var lastShieldLaunchAt = 0L
    private var lastShieldPackage: String? = null
    private var lastImeRefreshAt = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        activeServiceInstance = this
        refreshImePackagesIfNeeded(force = true)
        val dao = MonoliteDatabase.getInstance(this).monoliteDao()
        serviceScope.launch {
            PomodoroCompletionCoordinator.completeExpiredIfNeeded(this@MonoliteBlockerService)
            dao.observeBlockedApps().collect { list ->
                blockedApps = list.associate { it.packageName to it.appName }
            }
        }
        startForegroundUsageTicker()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val eventType = event.eventType
        if (eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            eventType != AccessibilityEvent.TYPE_WINDOWS_CHANGED
        ) {
            return
        }
        val pkg = event.packageName?.toString()?.takeIf { it.isNotBlank() } ?: return

        refreshImePackagesIfNeeded()

        // Keep tracking the underlying app when keyboards or transient system dialogs appear
        if (transientOverlayPackages.contains(pkg)) {
            return
        }

        // Never intercept Monolite itself (keep tracking if user is just passing through shield)
        if (pkg == packageName) {
            if (currentForegroundPackage != pkg) {
                currentForegroundPackage = pkg
            }
            return
        }

        currentForegroundPackage = pkg
        if (pkg != lastShieldPackage) {
            lastShieldPackage = null
        }

        if (blockedApps.containsKey(pkg)) {
            val timerStore = PomodoroTimerStore.getInstance(this)
            val allowance = ScreenAllowanceStore.getInstance(this)
            allowance.refreshState()
            if (timerStore.readSnapshot().hasExpiredJustNow) {
                serviceScope.launch {
                    PomodoroCompletionCoordinator.completeExpiredIfNeeded(this@MonoliteBlockerService)
                    allowance.refreshState()
                    if (!allowance.canOpenBlockedAppNow()) {
                        launchShield(pkg, blockedApps[pkg] ?: pkg)
                    }
                }
            } else if (!allowance.canOpenBlockedAppNow()) {
                launchShield(pkg, blockedApps[pkg] ?: pkg)
            }
        }
    }

    override fun onInterrupt() {
        // No-op
    }

    override fun onDestroy() {
        if (activeServiceInstance === this) {
            activeServiceInstance = null
        }
        monitorJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun refreshImePackagesIfNeeded(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastImeRefreshAt < 60_000L) return
        lastImeRefreshAt = now
        runCatching {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            val imePkgs = imm?.enabledInputMethodList?.mapNotNull { it.packageName }.orEmpty()
            transientOverlayPackages = DEFAULT_TRANSIENT_PACKAGES + imePkgs
        }
    }

    private fun isDeviceAwakeAndUnlocked(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        val isInteractive = pm?.isInteractive ?: true
        if (!isInteractive) return false
        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        return km?.isKeyguardLocked != true
    }

    private fun startForegroundUsageTicker() {
        monitorJob?.cancel()
        monitorJob = serviceScope.launch {
            while (isActive) {
                delay(1_000L)

                if (PomodoroTimerStore.getInstance(this@MonoliteBlockerService).readSnapshot().hasExpiredJustNow) {
                    PomodoroCompletionCoordinator.completeExpiredIfNeeded(this@MonoliteBlockerService)
                }

                if (!isDeviceAwakeAndUnlocked()) continue

                val pkg = currentForegroundPackage ?: continue
                if (!blockedApps.containsKey(pkg)) continue

                val allowance = ScreenAllowanceStore.getInstance(this@MonoliteBlockerService)
                allowance.refreshState()
                if (!allowance.canOpenBlockedAppNow()) {
                    launchShield(pkg, blockedApps[pkg] ?: pkg)
                } else {
                    val timerStore = PomodoroTimerStore.getInstance(this@MonoliteBlockerService)
                    val timerUi = timerStore.readSnapshot().uiState
                    if (timerUi.isBreakPhase && timerUi.isRunning) {
                        timerStore.markBlockedAppUsedDuringBreak()
                    }
                    val remainingAfterTick = allowance.consumeBlockedScreenSeconds(1L)
                    if (remainingAfterTick <= 0L) {
                        launchShield(pkg, blockedApps[pkg] ?: pkg)
                    }
                }
            }
        }
    }

    private fun launchShield(blockedPkg: String, blockedName: String) {
        val now = System.currentTimeMillis()
        if (blockedPkg == lastShieldPackage && now - lastShieldLaunchAt < 350L) return
        lastShieldLaunchAt = now
        lastShieldPackage = blockedPkg

        val intent = Intent(this, BlockShieldActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION
            )
            putExtra(BlockShieldActivity.EXTRA_BLOCKED_APP_NAME, blockedName)
            putExtra(BlockShieldActivity.EXTRA_BLOCKED_PACKAGE, blockedPkg)
        }
        startActivity(intent)
    }

    companion object {
        @Volatile
        private var activeServiceInstance: MonoliteBlockerService? = null

        fun markAppUnlockedInForeground(packageName: String?) {
            val service = activeServiceInstance ?: return
            if (!packageName.isNullOrBlank()) {
                service.currentForegroundPackage = packageName
                service.lastShieldPackage = null
            }
        }

        private val DEFAULT_TRANSIENT_PACKAGES = setOf(
            "com.android.systemui",
            "android",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
            "com.android.packageinstaller",
            "com.google.android.packageinstaller",
            "com.transsion.permissioncontroller"
        )
        fun isAccessibilityServiceEnabled(context: Context): Boolean {
            val expectedComponent = ComponentName(context, MonoliteBlockerService::class.java)
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val splitter = TextUtils.SimpleStringSplitter(':')
            splitter.setString(enabledServices)
            while (splitter.hasNext()) {
                val component = ComponentName.unflattenFromString(splitter.next())
                if (component == expectedComponent) {
                    return true
                }
            }
            return false
        }
    }
}
