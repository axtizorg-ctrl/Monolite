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
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.InputMethodManager
import androidx.core.content.ContextCompat
import com.example.data.DomainMatcher
import com.example.data.MonoliteClock
import com.example.data.MonoliteDatabase
import com.example.data.PomodoroCompletionCoordinator
import com.example.data.PomodoroTimerStore
import com.example.data.ScreenAllowanceStore
import com.example.data.SystemMonoliteClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

class MonoliteBlockerService : AccessibilityService() {

    private val clock: MonoliteClock = SystemMonoliteClock
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private lateinit var websiteEngine: WebsiteBlockingEngine
    private val websiteTimerController = WebsiteSessionTimerController()

    @Volatile
    private var suppressShieldUntilElapsedMs: Long = 0L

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
    private var blockedAppsObserverJob: Job? = null
    private var blockedDomainsObserverJob: Job? = null
    private val tickerWakeChannel = Channel<Unit>(Channel.CONFLATED)
    private var screenReceiverRegistered = false
    private val evaluationMutex = Mutex()
    private val mainHandler = Handler(Looper.getMainLooper())

    private val shieldLaunchTracker = ShieldLaunchTracker(
        successCooldownMs = SHIELD_COOLDOWN_MS,
        failureBackoffMs = FAILED_LAUNCH_RETRY_BACKOFF_MS
    )
    private val closeSiteSuppression = CloseSiteSuppressionState()
    private var closeSiteBackRunnable: Runnable? = null
    private var closeSiteVerifyRunnable: Runnable? = null

    private val imeRefreshThrottle = RefreshThrottleState(
        successIntervalMs = IME_REFRESH_INTERVAL_MS,
        failureBackoffMs = REFRESH_RETRY_BACKOFF_MS
    )
    private val browserRefreshThrottle = RefreshThrottleState(
        successIntervalMs = BROWSER_REFRESH_INTERVAL_MS,
        failureBackoffMs = REFRESH_RETRY_BACKOFF_MS
    )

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
                    websiteTimerController.clearSession()
                    ScreenAllowanceStore.getInstance(this@MonoliteBlockerService).clearActiveWebsiteBrowserSession()
                    lastContentCheckPkg = null
                    lastContentCheckAt = 0L
                    tickerWakeChannel.trySend(Unit)
                }
                Intent.ACTION_USER_PRESENT -> {
                    tickerWakeChannel.trySend(Unit)
                    val pkg = currentForegroundPackage
                    if (pkg != null && blockedApps.containsKey(pkg)) {
                        val timerStore = PomodoroTimerStore.getInstance(this@MonoliteBlockerService)
                        val allowance = ScreenAllowanceStore.getInstance(this@MonoliteBlockerService)
                        allowance.refreshState()
                        if (timerStore.readSnapshot().hasExpiredJustNow) {
                            serviceScope.launch {
                                PomodoroCompletionCoordinator.completeExpiredIfNeeded(this@MonoliteBlockerService)
                                allowance.refreshState()
                                if (shouldLaunchAppShield(
                                        blockedPkg = pkg,
                                        currentForegroundPkg = currentForegroundPackage,
                                        isBlockedRuleActive = blockedApps.containsKey(pkg),
                                        canOpenBlockedNow = allowance.canOpenBlockedAppNow(),
                                        isDeviceAwakeAndUnlocked = isDeviceAwakeAndUnlocked()
                                    )
                                ) {
                                    launchShield(pkg, blockedApps[pkg] ?: pkg)
                                }
                            }
                        } else if (!allowance.canOpenBlockedAppNow()) {
                            launchShield(pkg, blockedApps[pkg] ?: pkg)
                        }
                    } else if (pkg != null && isPackageKnownBrowser(pkg) && ::websiteEngine.isInitialized && websiteEngine.hasActiveRules()) {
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
        blockedAppsObserverJob?.cancel()
        blockedAppsObserverJob = serviceScope.launch {
            try {
                PomodoroCompletionCoordinator.completeExpiredIfNeeded(this@MonoliteBlockerService)
            } catch (err: CancellationException) {
                throw err
            } catch (err: Throwable) {
                Log.w(TAG, "Initial Pomodoro expiry reconciliation failed; continuing app observer", err)
            }
            observeWithRecovery(
                tag = "blocked_apps",
                flowProvider = { dao.observeBlockedApps() }
            ).collect { list ->
                val map = list.associate { it.packageName to it.appName }
                blockedApps = map
                hasBlockedApps.value = map.isNotEmpty()
                tickerWakeChannel.trySend(Unit)
            }
        }
        blockedDomainsObserverJob?.cancel()
        blockedDomainsObserverJob = serviceScope.launch {
            observeWithRecovery(
                tag = "blocked_domains",
                flowProvider = { dao.observeBlockedDomains() }
            ).collect { rules ->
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
            // Recover browser foreground tracking when returning from BlockShieldActivity without a window-state event.
            if (currentForegroundPackage != pkg && (currentForegroundPackage == null || currentForegroundPackage == packageName)) {
                currentForegroundPackage = pkg
                lastForegroundBrowser = pkg
                tickerWakeChannel.trySend(Unit)
            }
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
            tickerWakeChannel.trySend(Unit)
            return
        }

        val previousPkg = currentForegroundPackage
        currentForegroundPackage = pkg
        if (previousPkg != pkg) {
            shieldLaunchTracker.clearForPackageSwitch(pkg)
        }

        val isBrowser = isPackageKnownBrowser(pkg)
        if (isBrowser) {
            lastForegroundBrowser = pkg
        } else {
            websiteTimerController.clearSession()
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
                    val stillBlocked = shouldLaunchAppShield(
                        blockedPkg = pkg,
                        currentForegroundPkg = currentForegroundPackage,
                        isBlockedRuleActive = blockedApps.containsKey(pkg),
                        canOpenBlockedNow = allowance.canOpenBlockedAppNow(),
                        isDeviceAwakeAndUnlocked = isDeviceAwakeAndUnlocked()
                    )
                    if (stillBlocked) {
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

                if (clock.elapsedRealtimeMillis() < suppressShieldUntilElapsedMs) {
                    return@withLock
                }

                val result = websiteEngine.evaluate(
                    packageName = browserPackage,
                    extraction = extraction,
                    canOpenBlockedNow = canOpenNow,
                    className = className
                )

                when (result) {
                    is WebsiteEvaluationResult.Block -> {
                        val canLaunchNow = shouldLaunchWebsiteShield(
                            expectedBrowserPkg = browserPackage,
                            currentForegroundPkg = currentForegroundPackage,
                            isDeviceAwakeAndUnlocked = isDeviceAwakeAndUnlocked(),
                            suppressUntilElapsedMs = suppressShieldUntilElapsedMs,
                            nowElapsedMs = clock.elapsedRealtimeMillis(),
                            canOpenBlockedNow = allowance.canOpenBlockedAppNow()
                        )
                        if (!canLaunchNow) {
                            websiteEngine.onShieldLaunchOutcome(
                                domain = result.rule.domain,
                                launched = false,
                                wasSkippedBeforeLaunch = true
                            )
                            return@withLock
                        }
                        lastExtractionState = UrlExtractionState.VERIFIED_URL
                        lastBlockedWebsiteDomain = result.rule.domain
                        websiteTimerController.clearSession()
                        allowance.clearActiveWebsiteBrowserSession()
                        val launched = launchWebsiteShieldInternal(result.rule.domain, browserPackage)
                        websiteEngine.onShieldLaunchOutcome(
                            domain = result.rule.domain,
                            launched = launched,
                            wasSkippedBeforeLaunch = false,
                            failureBackoffMs = FAILED_LAUNCH_RETRY_BACKOFF_MS
                        )
                    }
                    is WebsiteEvaluationResult.Allow -> {
                        when (result.reason) {
                            AllowReason.TemporaryPassActive -> {
                                lastExtractionState = UrlExtractionState.VERIFIED_URL
                                val url = result.url
                                val matchedRuleDomain = if (url != null) {
                                    DomainMatcher.findMatchingRuleForUrl(url, websiteEngine.getActiveRules())?.domain
                                        ?: url.matchHost
                                } else {
                                    null
                                }
                                if (matchedRuleDomain != null) {
                                    websiteTimerController.onWebsiteSessionStarted(browserPackage, matchedRuleDomain)
                                    allowance.recordBlockedWebsiteAccess(matchedRuleDomain)
                                    tickerWakeChannel.trySend(Unit)
                                }
                            }
                            AllowReason.NoMatchingRule,
                            AllowReason.ScheduleInactive -> {
                                lastExtractionState = UrlExtractionState.VERIFIED_URL
                                result.url?.let { safeUrl ->
                                    websiteTimerController.onTick(
                                        snapshot = BrowserSiteSnapshot.UrlVisible(browserPackage, safeUrl),
                                        enabledRules = websiteEngine.getActiveRules(),
                                        canOpenBlockedNow = canOpenNow,
                                        nowWallMs = clock.nowMillis()
                                    )
                                }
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
        shieldLaunchTracker.clearAll()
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
        blockedAppsObserverJob?.cancel()
        blockedDomainsObserverJob?.cancel()
        cancelPendingCloseSiteCallbacks()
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
        if (!imeRefreshThrottle.tryStart(now, force)) return
        serviceScope.launch {
            var succeeded = false
            try {
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                    ?: throw IllegalStateException("InputMethodManager unavailable")
                val imePkgs = imm.enabledInputMethodList.mapNotNull { it.packageName }
                transientOverlayPackages = DEFAULT_TRANSIENT_PACKAGES + imePkgs
                succeeded = true
            } catch (err: CancellationException) {
                throw err
            } catch (err: Throwable) {
                Log.w(TAG, "Failed to refresh enabled IME packages; will retry after backoff", err)
            } finally {
                imeRefreshThrottle.finish(clock.elapsedRealtimeMillis(), succeeded)
            }
        }
    }

    private fun refreshBrowserPackagesIfNeeded(force: Boolean = false) {
        val now = clock.elapsedRealtimeMillis()
        if (!browserRefreshThrottle.tryStart(now, force)) return
        serviceScope.launch {
            var succeeded = false
            try {
                val discovered = discoverInstalledBrowserPackages(this@MonoliteBlockerService)
                knownBrowserPackages = DEFAULT_BROWSER_PACKAGES + discovered
                succeeded = true
            } catch (err: CancellationException) {
                throw err
            } catch (err: Throwable) {
                Log.w(TAG, "Failed to refresh installed browser packages; will retry after backoff", err)
            } finally {
                browserRefreshThrottle.finish(clock.elapsedRealtimeMillis(), succeeded)
            }
        }
    }

    private fun isPackageKnownBrowser(pkg: String): Boolean {
        return knownBrowserPackages.contains(pkg)
    }

    private fun isDeviceAwakeAndUnlocked(): Boolean {
        return try {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
            val isInteractive = pm?.isInteractive ?: true
            if (!isInteractive) return false
            val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            km?.isKeyguardLocked != true
        } catch (err: RuntimeException) {
            Log.w(TAG, "Unable to inspect power/keyguard state; assuming locked safely", err)
            false
        }
    }

    private fun startForegroundUsageTicker() {
        monitorJob?.cancel()
        monitorJob = serviceScope.launch {
            val timerStore = PomodoroTimerStore.getInstance(this@MonoliteBlockerService)
            val allowance = ScreenAllowanceStore.getInstance(this@MonoliteBlockerService)
            while (isActive) {
                val fgPkg = currentForegroundPackage
                val activeRules = if (::websiteEngine.isInitialized) websiteEngine.getActiveRules() else emptyList()
                val trackedBrowser = websiteTimerController.getTrackedBrowserPackage()
                    ?: lastForegroundBrowser
                    ?: fgPkg?.takeIf { isPackageKnownBrowser(it) }
                val shouldTrackApp = hasBlockedApps.value &&
                    fgPkg != null &&
                    blockedApps.containsKey(fgPkg)
                val shouldTrackWeb = activeRules.isNotEmpty() &&
                    trackedBrowser != null &&
                    (
                        websiteTimerController.getTrackedBlockedDomain() != null ||
                            allowance.getActiveWebsiteBrowserSessionDomain() != null ||
                            (fgPkg != null && isPackageKnownBrowser(fgPkg) && allowance.canOpenBlockedAppNow())
                        )
                val shouldTrack = isDeviceAwakeAndUnlocked() && (shouldTrackApp || shouldTrackWeb)

                if (!shouldTrack) {
                    // Suspend at 0% CPU wake whenever screen is off/locked, no blocked app is open,
                    // and no active website session needs 1-second verification.
                    tickerWakeChannel.receiveCatching().getOrNull() ?: break
                    continue
                }

                // Exact 1-second delay cadence while actively monitoring a blocked app or website session.
                withTimeoutOrNull(WEBSITE_CHECK_INTERVAL_MS) { tickerWakeChannel.receive() }

                if (!isDeviceAwakeAndUnlocked()) {
                    websiteTimerController.onTick(
                        snapshot = BrowserSiteSnapshot.DeviceLockedOrOff,
                        enabledRules = activeRules,
                        canOpenBlockedNow = false,
                        nowWallMs = clock.nowMillis()
                    )
                    allowance.clearActiveWebsiteBrowserSession()
                    continue
                }

                if (timerStore.readSnapshot().hasExpiredJustNow) {
                    PomodoroCompletionCoordinator.completeExpiredIfNeeded(this@MonoliteBlockerService)
                }

                allowance.refreshState()
                val latestPkg = currentForegroundPackage

                if (latestPkg != null && blockedApps.containsKey(latestPkg)) {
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
                    continue
                }

                // Website 1-second live verification: confirm via Accessibility whether user is actually
                // still on the blocked website right now. If not, PAUSE timer and consume 0 seconds.
                val liveBrowserPkg = websiteTimerController.getTrackedBrowserPackage()
                    ?: lastForegroundBrowser
                    ?: latestPkg?.takeIf { isPackageKnownBrowser(it) }
                    ?: continue
                if (!::websiteEngine.isInitialized || !websiteEngine.hasActiveRules()) continue
                if (clock.elapsedRealtimeMillis() < suppressShieldUntilElapsedMs) continue

                val siteSnapshot = readBrowserSiteSnapshotOnMain(liveBrowserPkg)
                val action = websiteTimerController.onTick(
                    snapshot = siteSnapshot,
                    enabledRules = websiteEngine.getActiveRules(),
                    canOpenBlockedNow = allowance.canOpenBlockedAppNow(),
                    nowWallMs = clock.nowMillis()
                )

                when (action) {
                    WebsiteTimerTickAction.Idle -> {
                        allowance.clearActiveWebsiteBrowserSession()
                    }
                    is WebsiteTimerTickAction.Pause -> {
                        // Paused off-site / New Tab / Monolite / other app: do NOT deduct any seconds!
                        if (action.state != WebsitePresenceState.PAUSED_OWN_APP) {
                            allowance.clearActiveWebsiteBrowserSession()
                        }
                        if (action.state == WebsitePresenceState.PAUSED_LEFT_BROWSER ||
                            action.state == WebsitePresenceState.PAUSED_DEVICE_LOCKED
                        ) {
                            websiteTimerController.clearSession()
                        }
                    }
                    is WebsiteTimerTickAction.TickConsumeOneSecond -> {
                        currentForegroundPackage = action.browserPackage
                        lastForegroundBrowser = action.browserPackage
                        allowance.recordBlockedWebsiteAccess(action.matchedDomain)
                        val timerUi = timerStore.readSnapshot().uiState
                        if (timerUi.isBreakPhase && timerUi.isRunning) {
                            timerStore.markBlockedAppUsedDuringBreak()
                        }
                        val remainingAfterTick = allowance.consumeSharedScreenSecondIfNeeded()
                        if (remainingAfterTick <= 0L && clock.elapsedRealtimeMillis() >= suppressShieldUntilElapsedMs) {
                            // Confirm user is still on the blocked site when the timer hits 0, then block again.
                            val verifySnapshot = readBrowserSiteSnapshotOnMain(action.browserPackage)
                            val recheck = websiteTimerController.onTick(
                                snapshot = verifySnapshot,
                                enabledRules = websiteEngine.getActiveRules(),
                                canOpenBlockedNow = false,
                                nowWallMs = clock.nowMillis()
                            )
                            if (recheck is WebsiteTimerTickAction.ReblockNow) {
                                allowance.clearActiveWebsiteBrowserSession()
                                websiteTimerController.clearSession()
                                websiteEngine.clearShieldCooldown()
                                launchWebsiteShieldInternal(recheck.matchedDomain, recheck.browserPackage)
                            }
                        }
                    }
                    is WebsiteTimerTickAction.ReblockNow -> {
                        if (clock.elapsedRealtimeMillis() >= suppressShieldUntilElapsedMs) {
                            currentForegroundPackage = action.browserPackage
                            lastForegroundBrowser = action.browserPackage
                            allowance.clearActiveWebsiteBrowserSession()
                            websiteTimerController.clearSession()
                            websiteEngine.clearShieldCooldown()
                            launchWebsiteShieldInternal(action.matchedDomain, action.browserPackage)
                        }
                    }
                }
            }
        }
    }

    private suspend fun readBrowserSiteSnapshotOnMain(expectedBrowserPkg: String): BrowserSiteSnapshot {
        val result = withTimeoutOrNull(250L) {
            suspendCancellableCoroutine<BrowserSiteSnapshot> { cont ->
                val posted = mainHandler.post {
                    val snapshot = runCatching {
                        inspectCurrentBrowserOnMainThread(expectedBrowserPkg)
                    }.getOrElse { BrowserSiteSnapshot.NoUrlInBrowser(expectedBrowserPkg) }
                    if (cont.isActive) cont.resume(snapshot)
                }
                if (!posted && cont.isActive) {
                    cont.resume(BrowserSiteSnapshot.NoUrlInBrowser(expectedBrowserPkg))
                }
            }
        }
        return result ?: BrowserSiteSnapshot.NoUrlInBrowser(expectedBrowserPkg)
    }

    private fun inspectCurrentBrowserOnMainThread(expectedBrowserPkg: String): BrowserSiteSnapshot {
        if (!isDeviceAwakeAndUnlocked()) return BrowserSiteSnapshot.DeviceLockedOrOff
        val root = runCatching { rootInActiveWindow }.getOrNull()
            ?: return BrowserSiteSnapshot.NoUrlInBrowser(expectedBrowserPkg)
        return try {
            val rootPkg = root.packageName?.toString()
            if (rootPkg == packageName) {
                return BrowserSiteSnapshot.OwnAppForeground
            }
            if (!rootPkg.isNullOrBlank() && transientOverlayPackages.contains(rootPkg)) {
                return BrowserSiteSnapshot.TransientOverlay
            }
            if (!rootPkg.isNullOrBlank() && rootPkg != expectedBrowserPkg && !isPackageKnownBrowser(rootPkg)) {
                return BrowserSiteSnapshot.OtherApp(rootPkg)
            }
            val activeBrowserPkg = if (!rootPkg.isNullOrBlank() && isPackageKnownBrowser(rootPkg)) {
                rootPkg
            } else {
                expectedBrowserPkg
            }
            when (
                val extraction = BrowserUrlExtractor.extractUrlFromRoot(
                    packageName = activeBrowserPkg,
                    root = root,
                    isKnownBrowser = true
                )
            ) {
                is BrowserUrlExtractionResult.Found -> BrowserSiteSnapshot.UrlVisible(activeBrowserPkg, extraction.url)
                is BrowserUrlExtractionResult.MissingOrUnreadable -> {
                    val hiddenUrl = BrowserUrlExtractor.extractHiddenUrlBarFallback(activeBrowserPkg, root)
                    if (hiddenUrl != null) {
                        BrowserSiteSnapshot.UrlHiddenButPresent(activeBrowserPkg, hiddenUrl)
                    } else {
                        BrowserSiteSnapshot.NoUrlInBrowser(activeBrowserPkg)
                    }
                }
                is BrowserUrlExtractionResult.UnsupportedBrowser -> BrowserSiteSnapshot.NoUrlInBrowser(activeBrowserPkg)
                BrowserUrlExtractionResult.NotABrowser -> BrowserSiteSnapshot.OtherApp(activeBrowserPkg)
            }
        } finally {
            recycleNodeCompat(root)
        }
    }

    private fun cancelPendingCloseSiteCallbacks() {
        closeSiteBackRunnable?.let { mainHandler.removeCallbacks(it) }
        closeSiteVerifyRunnable?.let { mainHandler.removeCallbacks(it) }
        closeSiteBackRunnable = null
        closeSiteVerifyRunnable = null
    }

    private fun scheduleCloseBlockedWebsite(domain: String?, browserPackage: String?) {
        val targetBrowser = browserPackage?.takeIf { it.isNotBlank() } ?: lastForegroundBrowser
        val normalizedDomain = domain?.trim()?.lowercase(java.util.Locale.US)?.takeIf { it.isNotBlank() }
        val token = closeSiteSuppression.beginClose(clock.elapsedRealtimeMillis(), CLOSE_SITE_SUPPRESS_MS)
        suppressShieldUntilElapsedMs = closeSiteSuppression.suppressUntilElapsedMs
        cancelPendingCloseSiteCallbacks()
        websiteTimerController.clearSession()
        ScreenAllowanceStore.getInstance(this).clearActiveWebsiteBrowserSession()
        if (::websiteEngine.isInitialized) {
            websiteEngine.clearShieldCooldown()
        }

        val backRunnable = Runnable {
            if (activeServiceInstance !== this || !closeSiteSuppression.isCurrentToken(token)) return@Runnable
            closeSiteBackRunnable = null
            val root = runCatching { rootInActiveWindow }.getOrNull()
            val activePkg = root?.packageName?.toString()
            if (root != null) recycleNodeCompat(root)

            val shouldSendBack = if (targetBrowser != null) {
                activePkg == targetBrowser
            } else {
                activePkg != null && isPackageKnownBrowser(activePkg)
            }
            if (shouldSendBack) {
                performGlobalAction(GLOBAL_ACTION_BACK)
                // Safety net: if a redirect loop or single-tab deep link keeps the blocked site open,
                // step out to Home so the user is never trapped on the blocked page.
                val verifyRunnable = Runnable {
                    if (activeServiceInstance !== this || !closeSiteSuppression.isCurrentToken(token)) return@Runnable
                    closeSiteVerifyRunnable = null
                    val checkPkg = targetBrowser ?: activePkg ?: run {
                        if (closeSiteSuppression.clearIfCurrent(token)) {
                            suppressShieldUntilElapsedMs = 0L
                        }
                        return@Runnable
                    }
                    val checkSnap = inspectCurrentBrowserOnMainThread(checkPkg)
                    val activeRules = if (::websiteEngine.isInitialized) websiteEngine.getActiveRules() else emptyList()
                    val stillBlocked = when (checkSnap) {
                        is BrowserSiteSnapshot.UrlVisible -> {
                            normalizedDomain != null &&
                                DomainMatcher.findMatchingRuleForUrl(checkSnap.url, activeRules)?.domain == normalizedDomain
                        }
                        is BrowserSiteSnapshot.UrlHiddenButPresent -> {
                            normalizedDomain != null &&
                                DomainMatcher.findMatchingRuleForUrl(checkSnap.url, activeRules)?.domain == normalizedDomain
                        }
                        else -> false
                    }
                    if (stillBlocked) {
                        performGlobalAction(GLOBAL_ACTION_HOME)
                    }
                    if (closeSiteSuppression.clearIfCurrent(token)) {
                        suppressShieldUntilElapsedMs = 0L
                    }
                }
                closeSiteVerifyRunnable = verifyRunnable
                mainHandler.postDelayed(verifyRunnable, CLOSE_SITE_VERIFY_DELAY_MS)
            } else {
                if (closeSiteSuppression.clearIfCurrent(token)) {
                    suppressShieldUntilElapsedMs = 0L
                }
            }
        }
        closeSiteBackRunnable = backRunnable
        mainHandler.postDelayed(backRunnable, CLOSE_SITE_BACK_DELAY_MS)
    }

    private fun launchShield(blockedPkg: String, blockedName: String) {
        val allowance = ScreenAllowanceStore.getInstance(this)
        val stillAllowedToLaunch = shouldLaunchAppShield(
            blockedPkg = blockedPkg,
            currentForegroundPkg = currentForegroundPackage,
            isBlockedRuleActive = blockedApps.containsKey(blockedPkg),
            canOpenBlockedNow = allowance.canOpenBlockedAppNow(),
            isDeviceAwakeAndUnlocked = isDeviceAwakeAndUnlocked()
        )
        if (!stillAllowedToLaunch) return

        val now = clock.elapsedRealtimeMillis()
        if (!shieldLaunchTracker.tryBeginLaunch(blockedPkg, now)) return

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
        val launched = try {
            startActivity(intent)
            true
        } catch (err: Throwable) {
            Log.w(TAG, "Failed to launch app shield for $blockedPkg; scheduling retry backoff", err)
            false
        }
        shieldLaunchTracker.completeLaunch(blockedPkg, clock.elapsedRealtimeMillis(), launched)
    }

    private fun launchWebsiteShieldInternal(domain: String, browserPackage: String? = lastForegroundBrowser): Boolean {
        val expectedBrowser = browserPackage?.takeIf { it.isNotBlank() }
        val allowance = ScreenAllowanceStore.getInstance(this)
        if (expectedBrowser != null && !shouldLaunchWebsiteShield(
                expectedBrowserPkg = expectedBrowser,
                currentForegroundPkg = currentForegroundPackage,
                isDeviceAwakeAndUnlocked = isDeviceAwakeAndUnlocked(),
                suppressUntilElapsedMs = suppressShieldUntilElapsedMs,
                nowElapsedMs = clock.elapsedRealtimeMillis(),
                canOpenBlockedNow = allowance.canOpenBlockedAppNow()
            )
        ) {
            return false
        }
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
            if (expectedBrowser != null) {
                putExtra(BlockShieldActivity.EXTRA_BROWSER_PACKAGE, expectedBrowser)
            }
        }
        return runCatching {
            startActivity(intent)
        }.onFailure { err ->
            Log.w(TAG, "Failed to launch website shield for $domain", err)
        }.isSuccess
    }

    @Suppress("DEPRECATION")
    private fun recycleNodeCompat(node: AccessibilityNodeInfo) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            runCatching { node.recycle() }
        }
    }

    companion object {
        private const val TAG = "MonoliteBlockerSvc"
        private const val CONTENT_EVENT_THROTTLE_MS = 250L
        private const val WEBSITE_CHECK_INTERVAL_MS = 1_000L
        private const val CLOSE_SITE_BACK_DELAY_MS = 180L
        private const val CLOSE_SITE_VERIFY_DELAY_MS = 380L
        private const val CLOSE_SITE_SUPPRESS_MS = 1_800L
        internal const val SHIELD_COOLDOWN_MS = 750L
        internal const val FAILED_LAUNCH_RETRY_BACKOFF_MS = 1_500L
        internal const val IME_REFRESH_INTERVAL_MS = 60_000L
        internal const val BROWSER_REFRESH_INTERVAL_MS = 120_000L
        internal const val REFRESH_RETRY_BACKOFF_MS = 5_000L
        internal const val OBSERVER_RETRY_BASE_DELAY_MS = 500L
        internal const val OBSERVER_RETRY_MAX_DELAY_MS = 30_000L

        internal fun shouldLaunchAppShield(
            blockedPkg: String,
            currentForegroundPkg: String?,
            isBlockedRuleActive: Boolean,
            canOpenBlockedNow: Boolean,
            isDeviceAwakeAndUnlocked: Boolean
        ): Boolean {
            return blockedPkg.isNotBlank() &&
                currentForegroundPkg == blockedPkg &&
                isBlockedRuleActive &&
                !canOpenBlockedNow &&
                isDeviceAwakeAndUnlocked
        }

        internal fun shouldLaunchWebsiteShield(
            expectedBrowserPkg: String,
            currentForegroundPkg: String?,
            isDeviceAwakeAndUnlocked: Boolean,
            suppressUntilElapsedMs: Long,
            nowElapsedMs: Long,
            canOpenBlockedNow: Boolean
        ): Boolean {
            return expectedBrowserPkg.isNotBlank() &&
                currentForegroundPkg == expectedBrowserPkg &&
                isDeviceAwakeAndUnlocked &&
                nowElapsedMs >= suppressUntilElapsedMs &&
                !canOpenBlockedNow
        }

        /**
         * Wraps a Room observation Flow with controlled exponential backoff recovery so transient
         * database exceptions never silently kill app- or website-blocking rule streams.
         * CancellationException always propagates immediately.
         */
        internal fun <T> observeWithRecovery(
            tag: String,
            flowProvider: () -> Flow<T>,
            baseDelayMs: Long = OBSERVER_RETRY_BASE_DELAY_MS,
            maxDelayMs: Long = OBSERVER_RETRY_MAX_DELAY_MS,
            onError: (Throwable, Long, Int) -> Unit = { err, backoffMs, attempt ->
                Log.w(TAG, "Observer '$tag' failed (attempt=$attempt); retrying in ${backoffMs}ms", err)
            }
        ): Flow<T> {
            var attempt = 0
            return flow<T> {
                emitAll(
                    flowProvider().onEach { attempt = 0 }
                )
            }.retryWhen { cause, _ ->
                if (cause is CancellationException) return@retryWhen false
                attempt = (attempt + 1).coerceAtLeast(1)
                val shift = (attempt - 1).coerceAtMost(10)
                val backoffMs = (baseDelayMs * (1L shl shift)).coerceAtMost(maxDelayMs)
                onError(cause, backoffMs, attempt)
                delay(backoffMs)
                true
            }
        }

        @Volatile
        private var activeServiceInstance: MonoliteBlockerService? = null

        private val _websiteBlockerStatus = MutableStateFlow(WebsiteBlockerStatus())
        val websiteBlockerStatus: StateFlow<WebsiteBlockerStatus> = _websiteBlockerStatus.asStateFlow()

        fun markAppUnlockedInForeground(packageName: String?) {
            val service = activeServiceInstance ?: return
            if (!packageName.isNullOrBlank()) {
                service.currentForegroundPackage = packageName
                service.shieldLaunchTracker.clearAll()
                service.tickerWakeChannel.trySend(Unit)
            }
        }

        fun markWebsiteUnlockedTemporarily(domain: String?, browserPackage: String? = null) {
            val service = activeServiceInstance ?: return
            val resolvedBrowser = browserPackage?.takeIf { it.isNotBlank() } ?: service.lastForegroundBrowser
            if (!resolvedBrowser.isNullOrBlank()) {
                service.currentForegroundPackage = resolvedBrowser
                service.lastForegroundBrowser = resolvedBrowser
            }
            service.closeSiteSuppression.cancelAll()
            service.cancelPendingCloseSiteCallbacks()
            service.suppressShieldUntilElapsedMs = 0L
            service.websiteTimerController.onWebsiteSessionStarted(resolvedBrowser, domain)
            if (service::websiteEngine.isInitialized) {
                service.websiteEngine.markWebsiteUnlockedTemporarily(domain)
            }
            service.shieldLaunchTracker.clearAll()
            service.tickerWakeChannel.trySend(Unit)
        }

        fun closeBlockedWebsiteAndLeaveTab(domain: String?, browserPackage: String? = null): Boolean {
            val service = activeServiceInstance ?: return false
            service.scheduleCloseBlockedWebsite(domain, browserPackage)
            return true
        }

        fun clearShieldCooldown() {
            val service = activeServiceInstance ?: return
            service.shieldLaunchTracker.clearAll()
            if (service::websiteEngine.isInitialized) {
                service.websiteEngine.clearShieldCooldown()
            }
        }

        fun isAccessibilityActive(): Boolean = activeServiceInstance != null

        fun launchWebsiteShieldFromAccessibility(domain: String, browserPackage: String? = null): Boolean {
            val service = activeServiceInstance ?: return false
            return service.launchWebsiteShieldInternal(domain, browserPackage)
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
            return try {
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
                false
            } catch (err: SecurityException) {
                Log.w(TAG, "Unable to read enabled accessibility services due to SecurityException", err)
                false
            } catch (err: RuntimeException) {
                Log.w(TAG, "Unable to inspect enabled accessibility services", err)
                false
            }
        }
    }

    /**
     * Tracks app-shield launch cooldown strictly after successful launches while keeping a brief
     * backoff on failed attempts to prevent rapid startActivity() failure loops (#6).
     */
    internal class ShieldLaunchTracker(
        private val successCooldownMs: Long = SHIELD_COOLDOWN_MS,
        private val failureBackoffMs: Long = FAILED_LAUNCH_RETRY_BACKOFF_MS
    ) {
        private val lock = Any()
        private var inFlightPackage: String? = null
        var lastShieldPackage: String? = null
            private set
        var lastShieldLaunchAt: Long = 0L
            private set
        var lastFailedPackage: String? = null
            private set
        var lastFailedAt: Long = 0L
            private set

        fun tryBeginLaunch(pkg: String, nowElapsedMs: Long): Boolean {
            synchronized(lock) {
                if (inFlightPackage == pkg) return false
                if (pkg == lastShieldPackage && nowElapsedMs - lastShieldLaunchAt < successCooldownMs) {
                    return false
                }
                if (pkg == lastFailedPackage && nowElapsedMs - lastFailedAt < failureBackoffMs) {
                    return false
                }
                inFlightPackage = pkg
                return true
            }
        }

        fun completeLaunch(pkg: String, completedAtElapsedMs: Long, succeeded: Boolean) {
            synchronized(lock) {
                if (inFlightPackage == pkg) {
                    inFlightPackage = null
                }
                if (succeeded) {
                    lastShieldPackage = pkg
                    lastShieldLaunchAt = completedAtElapsedMs
                    lastFailedPackage = null
                    lastFailedAt = 0L
                } else {
                    lastFailedPackage = pkg
                    lastFailedAt = completedAtElapsedMs
                }
            }
        }

        fun clearForPackageSwitch(newPkg: String) {
            synchronized(lock) {
                if (newPkg != lastShieldPackage) {
                    lastShieldPackage = null
                }
                if (newPkg != lastFailedPackage) {
                    lastFailedPackage = null
                    lastFailedAt = 0L
                }
            }
        }

        fun clearAll() {
            synchronized(lock) {
                lastShieldPackage = null
                lastShieldLaunchAt = 0L
                lastFailedPackage = null
                lastFailedAt = 0L
            }
        }
    }

    /**
     * Token-guarded suppression state so earlier Close site callbacks cannot clear
     * suppression while a newer close operation is still pending (#7).
     */
    internal class CloseSiteSuppressionState {
        private val lock = Any()
        private var activeToken: Long = 0L
        @Volatile
        var suppressUntilElapsedMs: Long = 0L
            private set

        fun beginClose(nowElapsedMs: Long, suppressDurationMs: Long): Long {
            synchronized(lock) {
                val nextToken = activeToken + 1L
                activeToken = nextToken
                suppressUntilElapsedMs = nowElapsedMs + suppressDurationMs
                return nextToken
            }
        }

        fun isCurrentToken(token: Long): Boolean = synchronized(lock) { token == activeToken && token > 0L }

        fun clearIfCurrent(token: Long): Boolean {
            synchronized(lock) {
                if (token != activeToken) return false
                suppressUntilElapsedMs = 0L
                return true
            }
        }

        fun cancelAll() {
            synchronized(lock) {
                activeToken += 1L
                suppressUntilElapsedMs = 0L
            }
        }
    }

    /**
     * Updates success timestamp only when refresh succeeds; failed attempts use a shorter
     * retry backoff instead of silently suppressing refreshes for the full interval (#8).
     */
    internal class RefreshThrottleState(
        private val successIntervalMs: Long,
        private val failureBackoffMs: Long
    ) {
        private val lock = Any()
        private var inFlight: Boolean = false
        var lastSuccessAtMs: Long = 0L
            private set
        var lastFailureAtMs: Long = 0L
            private set

        fun tryStart(nowElapsedMs: Long, force: Boolean = false): Boolean {
            synchronized(lock) {
                if (inFlight) return false
                if (!force) {
                    if (lastSuccessAtMs > 0L && nowElapsedMs - lastSuccessAtMs < successIntervalMs) {
                        return false
                    }
                    if (lastFailureAtMs > 0L && nowElapsedMs - lastFailureAtMs < failureBackoffMs) {
                        return false
                    }
                }
                inFlight = true
                return true
            }
        }

        fun finish(nowElapsedMs: Long, succeeded: Boolean) {
            synchronized(lock) {
                inFlight = false
                if (succeeded) {
                    lastSuccessAtMs = nowElapsedMs
                    lastFailureAtMs = 0L
                } else {
                    lastFailureAtMs = nowElapsedMs
                }
            }
        }
    }
}
