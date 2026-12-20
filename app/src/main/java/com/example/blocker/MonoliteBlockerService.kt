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
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.TextUtils
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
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
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

class MonoliteBlockerService : AccessibilityService() {

    private val clock: MonoliteClock = SystemMonoliteClock
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private lateinit var websiteEngine: WebsiteBlockingEngine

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
    private val evaluationMutex = Mutex()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var lastShieldLaunchAt = 0L

    @Volatile
    private var lastShieldPackage: String? = null

    @Volatile
    private var lastImeRefreshAt = 0L

    @Volatile
    private var lastBrowserRefreshAt = 0L

    @Volatile
    private var lastContentCheckPkg: String? = null

    @Volatile
    private var lastContentCheckAt: Long = 0L

    @Volatile
    private var lastExtractionState: UrlExtractionState = UrlExtractionState.IDLE

    @Volatile
    private var lastForegroundBrowser: String? = null

    @Volatile
    private var lastBlockedWebsiteDomain: String? = null

    private val screenStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    if (::websiteEngine.isInitialized) {
                        websiteEngine.clearSessionState()
                    }
                    ScreenAllowanceStore.getInstance(this@MonoliteBlockerService).clearActiveWebsiteBrowserSession()
                    lastContentCheckPkg = null
                    lastContentCheckAt = 0L
                    tickerWakeChannel.trySend(Unit)
                }
                Intent.ACTION_USER_PRESENT -> {
                    tickerWakeChannel.trySend(Unit)
                    val pkg = currentForegroundPackage
                    if (pkg != null && isPackageKnownBrowser(pkg) && ::websiteEngine.isInitialized && websiteEngine.hasActiveRules()) {
                        evaluateForegroundBrowser(pkg, className = null, bypassThrottle = true)
                    }
                }
                Intent.ACTION_SCREEN_ON -> tickerWakeChannel.trySend(Unit)
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        websiteEngine = WebsiteBlockingEngine.createDefault(this, clock)
        activeServiceInstance = this
        registerScreenStateReceiver()
        refreshImePackagesIfNeeded(force = true)
        refreshBrowserPackagesIfNeeded(force = true)
        publishWebsiteStatus()

        val allowanceStore = ScreenAllowanceStore.getInstance(this)
        allowanceStore.setOnPassBecameLockedListener {
            handlePassBecameLocked()
        }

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
        serviceScope.launch {
            dao.observeBlockedDomains().collect { rules ->
                websiteEngine.updateRules(rules)
                publishWebsiteStatus()
                val fgPkg = currentForegroundPackage
                if (fgPkg != null && isPackageKnownBrowser(fgPkg) && isDeviceAwakeAndUnlocked() && websiteEngine.hasActiveRules()) {
                    mainHandler.post {
                        if (activeServiceInstance === this@MonoliteBlockerService &&
                            currentForegroundPackage == fgPkg &&
                            isDeviceAwakeAndUnlocked() &&
                            ::websiteEngine.isInitialized &&
                            websiteEngine.hasActiveRules()
                        ) {
                            evaluateForegroundBrowser(fgPkg, className = null, bypassThrottle = true)
                        }
                    }
                }
                tickerWakeChannel.trySend(Unit)
            }
        }
        startForegroundUsageTicker()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val eventType = event.eventType
        val isWindowSwitch = eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED
        val isContentChange = eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        if (!isWindowSwitch && !isContentChange) return

        val pkg = event.packageName?.toString()?.takeIf { it.isNotBlank() } ?: return
        val eventClassName = event.className?.toString()

        // Fast-path exit for content events so non-browser apps and idle states cost ~0 CPU
        if (isContentChange) {
            if (pkg == packageName || eventClassName == BlockShieldActivity::class.java.name) return
            if (transientOverlayPackages.contains(pkg)) return
            if (!::websiteEngine.isInitialized || !websiteEngine.hasActiveRules()) return
            if (!isPackageKnownBrowser(pkg)) return
            if (!isDeviceAwakeAndUnlocked()) return
            evaluateForegroundBrowser(pkg, eventClassName, bypassThrottle = false)
            return
        }

        refreshImePackagesIfNeeded()
        refreshBrowserPackagesIfNeeded()

        // Keep tracking underlying app across keyboards, OEM permission dialogs, & game overlays
        if (transientOverlayPackages.contains(pkg)) {
            return
        }

        // Never intercept Monolite itself or BlockShieldActivity
        if (pkg == packageName || eventClassName == BlockShieldActivity::class.java.name) {
            if (currentForegroundPackage != pkg) {
                currentForegroundPackage = pkg
            }
            return
        }

        val previousPkg = currentForegroundPackage
        currentForegroundPackage = pkg
        if (previousPkg != pkg) {
            synchronized(shieldLock) {
                if (pkg != lastShieldPackage) {
                    lastShieldPackage = null
                }
            }
        }

        val isBrowser = isPackageKnownBrowser(pkg)
        if (isBrowser) {
            lastForegroundBrowser = pkg
        } else {
            ScreenAllowanceStore.getInstance(this).clearActiveWebsiteBrowserSession()
            lastForegroundBrowser = null
        }

        // 1. Existing app-blocking check (unchanged behavior)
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
                return
            }
        }

        // 2. Event-driven website URL check when foreground app is a browser
        if (isBrowser && ::websiteEngine.isInitialized && websiteEngine.hasActiveRules() && isDeviceAwakeAndUnlocked()) {
            evaluateForegroundBrowser(pkg, eventClassName, bypassThrottle = previousPkg != pkg)
        }
    }

    private fun evaluateForegroundBrowser(
        browserPackage: String,
        className: String?,
        bypassThrottle: Boolean
    ) {
        val nowElapsed = clock.elapsedRealtimeMillis()
        if (!bypassThrottle &&
            browserPackage == lastContentCheckPkg &&
            nowElapsed - lastContentCheckAt < CONTENT_EVENT_THROTTLE_MS
        ) {
            return
        }
        lastContentCheckPkg = browserPackage
        lastContentCheckAt = nowElapsed

        val root = runCatching { rootInActiveWindow }.getOrNull()
        val extraction = try {
            if (root != null) {
                val rootPkg = root.packageName?.toString()
                if (!rootPkg.isNullOrBlank() && rootPkg != browserPackage) {
                    // Window switched underneath us; wait for the matching window event
                    return
                }
            }
            BrowserUrlExtractor.extractUrlFromRoot(
                packageName = browserPackage,
                root = root,
                isKnownBrowser = isPackageKnownBrowser(browserPackage)
            )
        } finally {
            if (root != null) {
                recycleNodeCompat(root)
            }
        }

        lastForegroundBrowser = browserPackage

        serviceScope.launch {
            evaluationMutex.withLock {
                val timerStore = PomodoroTimerStore.getInstance(this@MonoliteBlockerService)
                if (timerStore.readSnapshot().hasExpiredJustNow) {
                    PomodoroCompletionCoordinator.completeExpiredIfNeeded(this@MonoliteBlockerService)
                }
                val allowance = ScreenAllowanceStore.getInstance(this@MonoliteBlockerService)
                allowance.refreshState()
                val canOpenNow = allowance.canOpenBlockedAppNow()

                val result = websiteEngine.evaluate(
                    packageName = browserPackage,
                    extraction = extraction,
                    canOpenBlockedNow = canOpenNow,
                    className = className
                )

                when (result) {
                    is WebsiteEvaluationResult.Block -> {
                        lastExtractionState = UrlExtractionState.VERIFIED_URL
                        lastBlockedWebsiteDomain = result.rule.domain
                        allowance.clearActiveWebsiteBrowserSession()
                        launchWebsiteShieldInternal(result.rule.domain)
                    }
                    is WebsiteEvaluationResult.Allow -> {
                        when (result.reason) {
                            AllowReason.TemporaryPassActive -> {
                                lastExtractionState = UrlExtractionState.VERIFIED_URL
                                val host = result.url?.matchHost ?: result.url?.host
                                if (host != null) {
                                    allowance.recordBlockedWebsiteAccess(host)
                                    tickerWakeChannel.trySend(Unit)
                                }
                            }
                            AllowReason.NoMatchingRule,
                            AllowReason.ScheduleInactive -> {
                                lastExtractionState = UrlExtractionState.VERIFIED_URL
                                allowance.clearActiveWebsiteBrowserSession()
                            }
                            AllowReason.DuplicateSuppressed -> {
                                lastExtractionState = UrlExtractionState.VERIFIED_URL
                            }
                            AllowReason.NotABrowser,
                            AllowReason.OwnAppExcluded -> Unit
                        }
                    }
                    is WebsiteEvaluationResult.UnverifiedMissingUrl -> {
                        // Never silently classify missing/inaccessible URLs as verified safe
                        lastExtractionState = UrlExtractionState.MISSING_OR_UNREADABLE
                    }
                    is WebsiteEvaluationResult.UnsupportedBrowser -> {
                        lastExtractionState = UrlExtractionState.UNSUPPORTED_BROWSER
                    }
                }
                publishWebsiteStatus()
            }
        }
    }

    private fun handlePassBecameLocked() {
        if (::websiteEngine.isInitialized) {
            websiteEngine.clearShieldCooldown()
        }
        synchronized(shieldLock) {
            lastShieldPackage = null
        }
        val fgPkg = currentForegroundPackage ?: return
        if (!isDeviceAwakeAndUnlocked()) return

        if (blockedApps.containsKey(fgPkg)) {
            launchShield(fgPkg, blockedApps[fgPkg] ?: fgPkg)
            return
        }
        if (isPackageKnownBrowser(fgPkg) && ::websiteEngine.isInitialized && websiteEngine.hasActiveRules()) {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                evaluateForegroundBrowser(fgPkg, className = null, bypassThrottle = true)
            } else {
                mainHandler.post {
                    if (activeServiceInstance === this &&
                        currentForegroundPackage == fgPkg &&
                        isDeviceAwakeAndUnlocked() &&
                        ::websiteEngine.isInitialized &&
                        websiteEngine.hasActiveRules()
                    ) {
                        evaluateForegroundBrowser(fgPkg, className = null, bypassThrottle = true)
                    }
                }
            }
        }
    }

    private fun publishWebsiteStatus() {
        val activeRules = if (::websiteEngine.isInitialized) websiteEngine.activeRuleCount() else 0
        val blockedToday = if (::websiteEngine.isInitialized) websiteEngine.getBlockedCountToday() else 0
        _websiteBlockerStatus.value = WebsiteBlockerStatus(
            isAccessibilityEnabled = true,
            isServiceConnected = true,
            activeRuleCount = activeRules,
            blockedCountToday = blockedToday,
            lastForegroundBrowser = lastForegroundBrowser,
            lastExtractionState = lastExtractionState,
            lastBlockedDomain = lastBlockedWebsiteDomain
        )
    }

    override fun onInterrupt() {
        // No-op
    }

    override fun onDestroy() {
        runCatching {
            ScreenAllowanceStore.getInstance(this).setOnPassBecameLockedListener(null)
        }
        if (activeServiceInstance === this) {
            activeServiceInstance = null
        }
        _websiteBlockerStatus.value = WebsiteBlockerStatus(
            isAccessibilityEnabled = isAccessibilityServiceEnabled(this),
            isServiceConnected = false,
            activeRuleCount = if (::websiteEngine.isInitialized) websiteEngine.activeRuleCount() else 0,
            blockedCountToday = if (::websiteEngine.isInitialized) websiteEngine.getBlockedCountToday() else 0
        )
        mainHandler.removeCallbacksAndMessages(null)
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
                val activeWebDomain = allowance.getActiveWebsiteBrowserSessionDomain()
                val shouldTrackApp = hasBlockedApps.value &&
                    fgPkg != null &&
                    blockedApps.containsKey(fgPkg)
                val shouldTrackWeb = activeWebDomain != null &&
                    fgPkg != null &&
                    isPackageKnownBrowser(fgPkg)
                val shouldTrack = isDeviceAwakeAndUnlocked() && (shouldTrackApp || shouldTrackWeb)

                if (!shouldTrack) {
                    // Suspend at 0% CPU wake whenever screen is off/locked, no blocked app is open,
                    // and no active timed website unlock session is in progress.
                    tickerWakeChannel.receiveCatching().getOrNull() ?: break
                    continue
                }

                withTimeoutOrNull(1_000L) { tickerWakeChannel.receive() }

                val latestPkg = currentForegroundPackage ?: continue
                if (!isDeviceAwakeAndUnlocked()) continue
                val stillApp = blockedApps.containsKey(latestPkg)
                val stillWeb = isPackageKnownBrowser(latestPkg) &&
                    allowance.getActiveWebsiteBrowserSessionDomain() != null
                if (!stillApp && !stillWeb) continue

                if (timerStore.readSnapshot().hasExpiredJustNow) {
                    PomodoroCompletionCoordinator.completeExpiredIfNeeded(this@MonoliteBlockerService)
                }

                allowance.refreshState()
                if (!allowance.canOpenBlockedAppNow()) {
                    if (stillApp) {
                        launchShield(latestPkg, blockedApps[latestPkg] ?: latestPkg)
                    } else if (stillWeb) {
                        val domain = allowance.getActiveWebsiteBrowserSessionDomain()
                        if (domain != null) {
                            allowance.clearActiveWebsiteBrowserSession()
                            websiteEngine.clearShieldCooldown()
                            launchWebsiteShieldInternal(domain)
                        }
                    }
                } else {
                    val timerUi = timerStore.readSnapshot().uiState
                    if (timerUi.isBreakPhase && timerUi.isRunning) {
                        timerStore.markBlockedAppUsedDuringBreak()
                    }
                    val remainingAfterTick = allowance.consumeSharedScreenSecondIfNeeded()
                    if (remainingAfterTick <= 0L) {
                        if (stillApp) {
                            launchShield(latestPkg, blockedApps[latestPkg] ?: latestPkg)
                        } else if (stillWeb) {
                            val domain = allowance.getActiveWebsiteBrowserSessionDomain()
                            if (domain != null) {
                                allowance.clearActiveWebsiteBrowserSession()
                                websiteEngine.clearShieldCooldown()
                                launchWebsiteShieldInternal(domain)
                            }
                        }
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

    private fun launchWebsiteShieldInternal(domain: String): Boolean {
        val intent = Intent(this, BlockShieldActivity::class.java).apply {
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
        return runCatching { startActivity(intent) }.isSuccess
    }

    @Suppress("DEPRECATION")
    private fun recycleNodeCompat(node: AccessibilityNodeInfo) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            runCatching { node.recycle() }
        }
    }

    companion object {
        private const val CONTENT_EVENT_THROTTLE_MS = 250L

        @Volatile
        private var activeServiceInstance: MonoliteBlockerService? = null

        private val _websiteBlockerStatus = MutableStateFlow(WebsiteBlockerStatus())
        val websiteBlockerStatus: StateFlow<WebsiteBlockerStatus> = _websiteBlockerStatus.asStateFlow()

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

        fun markWebsiteUnlockedTemporarily(domain: String?) {
            val service = activeServiceInstance ?: return
            if (service::websiteEngine.isInitialized) {
                service.websiteEngine.markWebsiteUnlockedTemporarily(domain)
            }
            synchronized(service.shieldLock) {
                service.lastShieldPackage = null
            }
            service.tickerWakeChannel.trySend(Unit)
        }

        fun clearShieldCooldown() {
            val service = activeServiceInstance ?: return
            synchronized(service.shieldLock) {
                service.lastShieldPackage = null
            }
            if (service::websiteEngine.isInitialized) {
                service.websiteEngine.clearShieldCooldown()
            }
        }

        fun isAccessibilityActive(): Boolean = activeServiceInstance != null

        fun launchWebsiteShieldFromAccessibility(domain: String): Boolean {
            val service = activeServiceInstance ?: return false
            return service.launchWebsiteShieldInternal(domain)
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

        internal val DEFAULT_BROWSER_PACKAGES = BrowserUrlExtractor.SUPPORTED_PACKAGE_NAMES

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
