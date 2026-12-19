package com.example.blocker

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.text.TextUtils
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager
import androidx.core.content.ContextCompat
import com.example.data.MonoliteClock
import com.example.data.MonoliteDatabase
import com.example.data.PomodoroCompletionCoordinator
import com.example.data.PomodoroTimerStore
import com.example.data.ScreenAllowanceStore
import com.example.data.SystemMonoliteClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class MonoliteBlockerService : AccessibilityService() {

    private val clock: MonoliteClock = SystemMonoliteClock
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var blockedApps: Map<String, String> = emptyMap()

    private val hasBlockedApps = MutableStateFlow(false)

    @Volatile
    private var currentForegroundPackage: String? = null

    @Volatile
    private var transientOverlayPackages: Set<String> = DEFAULT_TRANSIENT_PACKAGES

    @Volatile
    private var knownBrowserPackages: Set<String> = DEFAULT_BROWSER_PACKAGES

    private var monitorJob: Job? = null
    private val tickerWakeChannel = Channel<Unit>(Channel.CONFLATED)
    private var screenReceiverRegistered = false
    private val shieldLock = Any()

    @Volatile
    private var lastShieldLaunchAt = 0L

    @Volatile
    private var lastShieldPackage: String? = null

    @Volatile
    private var lastImeRefreshAt = 0L

    @Volatile
    private var lastBrowserRefreshAt = 0L

    private val screenStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_ON,
                Intent.ACTION_USER_PRESENT,
                Intent.ACTION_SCREEN_OFF -> tickerWakeChannel.trySend(Unit)
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        activeServiceInstance = this
        registerScreenStateReceiver()
        refreshImePackagesIfNeeded(force = true)
        refreshBrowserPackagesIfNeeded(force = true)
        val dao = MonoliteDatabase.getInstance(this).monoliteDao()
        serviceScope.launch {
            PomodoroCompletionCoordinator.completeExpiredIfNeeded(this@MonoliteBlockerService)
            dao.observeBlockedApps().collect { list ->
                val map = list.associate { it.packageName to it.appName }
                blockedApps = map
                hasBlockedApps.value = map.isNotEmpty()
                tickerWakeChannel.trySend(Unit)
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
        refreshBrowserPackagesIfNeeded()

        // Keep tracking underlying app across keyboards, OEM permission dialogs, & game overlays
        if (transientOverlayPackages.contains(pkg)) {
            return
        }

        // Never intercept Monolite itself (keep tracking if user is inside BlockShield or Focus)
        if (pkg == packageName) {
            if (currentForegroundPackage != pkg) {
                currentForegroundPackage = pkg
            }
            return
        }

        currentForegroundPackage = pkg
        synchronized(shieldLock) {
            if (pkg != lastShieldPackage) {
                lastShieldPackage = null
            }
        }

        if (!isPackageKnownBrowser(pkg)) {
            ScreenAllowanceStore.getInstance(this).clearActiveWebsiteBrowserSession()
        }

        if (blockedApps.containsKey(pkg)) {
            tickerWakeChannel.trySend(Unit)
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
        unregisterScreenStateReceiver()
        tickerWakeChannel.close()
        monitorJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun registerScreenStateReceiver() {
        if (screenReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        runCatching {
            ContextCompat.registerReceiver(this, screenStateReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            screenReceiverRegistered = true
        }
    }

    private fun unregisterScreenStateReceiver() {
        if (!screenReceiverRegistered) return
        runCatching { unregisterReceiver(screenStateReceiver) }
        screenReceiverRegistered = false
    }

    private fun refreshImePackagesIfNeeded(force: Boolean = false) {
        val now = clock.elapsedRealtimeMillis()
        if (!force && now - lastImeRefreshAt < 60_000L) return
        lastImeRefreshAt = now
        serviceScope.launch {
            runCatching {
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                val imePkgs = imm?.enabledInputMethodList?.mapNotNull { it.packageName }.orEmpty()
                transientOverlayPackages = DEFAULT_TRANSIENT_PACKAGES + imePkgs
            }
        }
    }

    private fun refreshBrowserPackagesIfNeeded(force: Boolean = false) {
        val now = clock.elapsedRealtimeMillis()
        if (!force && now - lastBrowserRefreshAt < 120_000L) return
        lastBrowserRefreshAt = now
        serviceScope.launch {
            runCatching {
                val discovered = discoverInstalledBrowserPackages(this@MonoliteBlockerService)
                knownBrowserPackages = DEFAULT_BROWSER_PACKAGES + discovered
            }
        }
    }

    private fun isPackageKnownBrowser(pkg: String): Boolean {
        return knownBrowserPackages.contains(pkg)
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
            val timerStore = PomodoroTimerStore.getInstance(this@MonoliteBlockerService)
            val allowance = ScreenAllowanceStore.getInstance(this@MonoliteBlockerService)
            while (isActive) {
                val fgPkg = currentForegroundPackage
                val shouldTrack = hasBlockedApps.value &&
                    isDeviceAwakeAndUnlocked() &&
                    fgPkg != null &&
                    blockedApps.containsKey(fgPkg)

                if (!shouldTrack) {
                    // Suspend at 0% CPU wake whenever screen is off/locked, no apps are blocked,
                    // or user is inside a non-blocked app.
                    tickerWakeChannel.receiveCatching().getOrNull() ?: break
                    continue
                }

                withTimeoutOrNull(1_000L) { tickerWakeChannel.receive() }

                val latestPkg = currentForegroundPackage ?: continue
                if (!blockedApps.containsKey(latestPkg) || !isDeviceAwakeAndUnlocked()) continue

                if (timerStore.readSnapshot().hasExpiredJustNow) {
                    PomodoroCompletionCoordinator.completeExpiredIfNeeded(this@MonoliteBlockerService)
                }

                allowance.refreshState()
                if (!allowance.canOpenBlockedAppNow()) {
                    launchShield(latestPkg, blockedApps[latestPkg] ?: latestPkg)
                } else {
                    val timerUi = timerStore.readSnapshot().uiState
                    if (timerUi.isBreakPhase && timerUi.isRunning) {
                        timerStore.markBlockedAppUsedDuringBreak()
                    }
                    val remainingAfterTick = allowance.consumeSharedScreenSecondIfNeeded()
                    if (remainingAfterTick <= 0L) {
                        launchShield(latestPkg, blockedApps[latestPkg] ?: latestPkg)
                    }
                }
            }
        }
    }

    private fun launchShield(blockedPkg: String, blockedName: String) {
        val now = clock.elapsedRealtimeMillis()
        synchronized(shieldLock) {
            if (blockedPkg == lastShieldPackage && now - lastShieldLaunchAt < 750L) return
            lastShieldLaunchAt = now
            lastShieldPackage = blockedPkg
        }

        val intent = Intent(this, BlockShieldActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION
            )
            putExtra(BlockShieldActivity.EXTRA_BLOCKED_APP_NAME, blockedName)
            putExtra(BlockShieldActivity.EXTRA_BLOCKED_PACKAGE, blockedPkg)
            putExtra(BlockShieldActivity.EXTRA_IS_WEBSITE, false)
        }
        runCatching { startActivity(intent) }
    }

    companion object {
        @Volatile
        private var activeServiceInstance: MonoliteBlockerService? = null

        fun markAppUnlockedInForeground(packageName: String?) {
            val service = activeServiceInstance ?: return
            if (!packageName.isNullOrBlank()) {
                service.currentForegroundPackage = packageName
                synchronized(service.shieldLock) {
                    service.lastShieldPackage = null
                }
                service.tickerWakeChannel.trySend(Unit)
            }
        }

        fun clearShieldCooldown() {
            val service = activeServiceInstance ?: return
            synchronized(service.shieldLock) {
                service.lastShieldPackage = null
            }
        }

        fun isAccessibilityActive(): Boolean = activeServiceInstance != null

        fun launchWebsiteShieldFromAccessibility(domain: String): Boolean {
            val service = activeServiceInstance ?: return false
            val intent = Intent(service, BlockShieldActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_NO_ANIMATION
                )
                putExtra(BlockShieldActivity.EXTRA_BLOCKED_APP_NAME, domain)
                putExtra(BlockShieldActivity.EXTRA_BLOCKED_PACKAGE, domain)
                putExtra(BlockShieldActivity.EXTRA_IS_WEBSITE, true)
            }
            return runCatching { service.startActivity(intent) }.isSuccess
        }

        fun isForegroundAppBrowser(): Boolean {
            val service = activeServiceInstance ?: return false
            val pkg = service.currentForegroundPackage ?: return false
            return service.isPackageKnownBrowser(pkg)
        }

        @Suppress("DEPRECATION")
        internal fun discoverInstalledBrowserPackages(context: Context): Set<String> {
            val pm = context.packageManager
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                PackageManager.MATCH_ALL
            } else {
                0
            }
            val results = LinkedHashSet<String>()
            val categoryBrowserIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_APP_BROWSER)
            }
            val viewHttpIntent = Intent(Intent.ACTION_VIEW, Uri.parse("http://monolite.invalid")).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
            }
            listOf(categoryBrowserIntent, viewHttpIntent).forEach { queryIntent ->
                runCatching {
                    val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        pm.queryIntentActivities(
                            queryIntent,
                            PackageManager.ResolveInfoFlags.of(flags.toLong())
                        )
                    } else {
                        pm.queryIntentActivities(queryIntent, flags)
                    }
                    resolved.forEach { info ->
                        val pkg = info.activityInfo?.packageName
                        if (!pkg.isNullOrBlank() && pkg != context.packageName) {
                            results.add(pkg)
                        }
                    }
                }
            }
            return results
        }

        internal val DEFAULT_BROWSER_PACKAGES = setOf(
            "com.android.chrome",
            "com.chrome.beta",
            "com.chrome.dev",
            "com.chrome.canary",
            "org.mozilla.firefox",
            "org.mozilla.firefox_beta",
            "org.mozilla.focus",
            "org.mozilla.fenix",
            "us.spotco.fennec_dos",
            "io.github.forkmaintainers.iceraven",
            "com.microsoft.emmx",
            "com.microsoft.emmx.beta",
            "com.microsoft.emmx.dev",
            "com.microsoft.emmx.canary",
            "com.brave.browser",
            "com.brave.browser_beta",
            "com.brave.browser_nightly",
            "com.opera.browser",
            "com.opera.mini.native",
            "com.opera.gx",
            "com.duckduckgo.mobile.android",
            "com.sec.android.app.sbrowser",
            "com.sec.android.app.sbrowser.beta",
            "com.vivaldi.browser",
            "com.kiwibrowser.browser",
            "org.bromite.bromite",
            "org.cromite.cromite",
            "org.torproject.torbrowser",
            "org.chromium.webview_shell",
            "mark.via.gp",
            "acr.browser.barebones",
            "com.yandex.browser",
            "com.mi.globalbrowser",
            "com.android.browser",
            "com.heytap.browser",
            "com.transsion.phoenix"
        )

        internal val DEFAULT_TRANSIENT_PACKAGES = setOf(
            "com.android.systemui",
            "android",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
            "com.android.packageinstaller",
            "com.google.android.packageinstaller",
            // Samsung One UI
            "com.samsung.android.permissioncontroller",
            "com.samsung.android.game.gametools",
            "com.samsung.android.app.smartcapture",
            // Xiaomi / Redmi / POCO (HyperOS & MIUI)
            "com.miui.securitycenter",
            "com.lbe.security.miui",
            "com.miui.securityadd",
            // OPPO / OnePlus / realme (ColorOS / OxygenOS / realme UI)
            "com.coloros.safecenter",
            "com.coloros.securitypermission",
            "com.oplus.safecenter",
            "com.oplus.securitypermission",
            "com.oneplus.security",
            // Vivo / iQOO (Funtouch OS & OriginOS)
            "com.vivo.permissionmanager",
            "com.iqoo.secure",
            // Motorola
            "com.motorola.gamemode",
            // Transsion (Infinix XOS & Tecno HiOS)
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
