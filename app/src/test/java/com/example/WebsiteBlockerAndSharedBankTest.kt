package com.example

import android.content.Context
import android.content.pm.PackageManager
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.blocker.AllowReason
import com.example.blocker.BlockShieldActivity
import com.example.blocker.BrowserNodeSnapshot
import com.example.blocker.BrowserSupportLevel
import com.example.blocker.BrowserUrlExtractionResult
import com.example.blocker.BrowserUrlExtractor
import com.example.blocker.WebsiteBlockingEngine
import com.example.blocker.WebsiteEvaluationResult
import com.example.data.BlockedDomainEntity
import com.example.data.DomainMatcher
import com.example.data.MonoliteDao
import com.example.data.MonoliteDatabase
import com.example.data.MonoliteRepository
import com.example.data.PomodoroTimerStore
import com.example.data.ScreenAllowanceStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.TimeZone
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WebsiteBlockerAndSharedBankTest {

    private lateinit var context: Context
    private lateinit var db: MonoliteDatabase
    private lateinit var dao: MonoliteDao
    private lateinit var clock: TestMonoliteClock
    private lateinit var timerStore: PomodoroTimerStore
    private lateinit var allowanceStore: ScreenAllowanceStore
    private lateinit var repo: MonoliteRepository
    private lateinit var originalTz: TimeZone
    private lateinit var suffix: String

    @Before
    fun setUp() {
        originalTz = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Kolkata"))
        context = ApplicationProvider.getApplicationContext()
        suffix = UUID.randomUUID().toString()
        clock = TestMonoliteClock()
        clock.setDateTime(2026, Calendar.DECEMBER, 15, 11, 0, 0, "Asia/Kolkata")

        db = Room.inMemoryDatabaseBuilder(context, MonoliteDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.monoliteDao()

        timerStore = PomodoroTimerStore(context, clock, "web_pomo_$suffix", scheduleAlarms = false)
        allowanceStore = ScreenAllowanceStore(context, clock, "web_allow_$suffix", timerStore)
        repo = MonoliteRepository(context, dao, clock, "web_repo_$suffix", allowanceStore)
    }

    @After
    fun tearDown() {
        db.close()
        context.deleteSharedPreferences("web_pomo_$suffix")
        context.deleteSharedPreferences("web_allow_$suffix")
        context.deleteSharedPreferences("web_repo_$suffix")
        context.deleteSharedPreferences("web_engine_$suffix")
        TimeZone.setDefault(originalTz)
    }

    @Test
    fun domainMatcher_normalizesInputsAndEnforcesStrictDomainBoundaries() {
        assertEquals("youtube.com", DomainMatcher.normalizeDomainInput("https://WWW.YouTube.com/watch?v=abc"))
        assertEquals("m.youtube.com", DomainMatcher.normalizeDomainInput("m.youtube.com:443/shorts"))
        assertEquals("youtube.com", DomainMatcher.normalizeDomainInput("https://youtube.com/@monolite"))
        assertNull(DomainMatcher.normalizeDomainInput("notadomain"))
        assertNull(DomainMatcher.normalizeDomainInput("192.168.1.1"))
        assertNull(DomainMatcher.normalizeDomainInput("   "))

        // Subdomain inclusion vs exact boundary
        assertTrue(DomainMatcher.matchesRule("youtube.com", "youtube.com", includeSubdomains = true))
        assertTrue(DomainMatcher.matchesRule("m.youtube.com", "youtube.com", includeSubdomains = true))
        assertTrue(DomainMatcher.matchesRule("www.youtube.com", "youtube.com", includeSubdomains = true))
        assertFalse(DomainMatcher.matchesRule("notyoutube.com", "youtube.com", includeSubdomains = true))
        assertFalse(DomainMatcher.matchesRule("youtube-example.com", "youtube.com", includeSubdomains = true))
        assertFalse(DomainMatcher.matchesRule("exampleyoutube.com", "youtube.com", includeSubdomains = true))
        assertFalse(DomainMatcher.matchesRule("m.youtube.com", "youtube.com", includeSubdomains = false))
    }

    @Test
    fun extractHttpUrl_handlesSchemesSubdomainsPortsHandlesAndRejectsUnsafeOrSpoofedInputs() {
        val full = DomainMatcher.extractHttpUrl("HTTPS://WWW.YouTube.com:443/watch?v=123#top")
        assertNotNull(full)
        assertEquals("https", full!!.scheme)
        assertEquals("www.youtube.com", full.host)
        assertEquals("youtube.com", full.matchHost)
        assertEquals(443, full.port)
        assertEquals("/watch", full.path)

        val mobile = DomainMatcher.extractHttpUrl("m.youtube.com/shorts/abc")
        assertNotNull(mobile)
        assertEquals("https", mobile!!.scheme)
        assertEquals("m.youtube.com", mobile.host)
        assertEquals("m.youtube.com", mobile.matchHost)

        val handle = DomainMatcher.extractHttpUrl("https://youtube.com/@veritasium")
        assertNotNull(handle)
        assertEquals("youtube.com", handle!!.host)
        assertEquals("/@veritasium", handle.path)

        val userinfo = DomainMatcher.extractHttpUrl("https://user:pass@sub.reddit.com/r/android")
        assertNotNull(userinfo)
        assertEquals("sub.reddit.com", userinfo!!.host)

        val trailingDot = DomainMatcher.extractHttpUrl("https://REDDIT.COM./r/all")
        assertNotNull(trailingDot)
        assertEquals("reddit.com", trailingDot!!.host)

        // Rejected unsupported schemes, malformed hosts, IPs, and search queries
        assertNull(DomainMatcher.extractHttpUrl("ftp://youtube.com/file"))
        assertNull(DomainMatcher.extractHttpUrl("javascript:alert('youtube.com')"))
        assertNull(DomainMatcher.extractHttpUrl("data:text/html,youtube.com"))
        assertNull(DomainMatcher.extractHttpUrl("file:///sdcard/youtube.com.html"))
        assertNull(DomainMatcher.extractHttpUrl("chrome://settings"))
        assertNull(DomainMatcher.extractHttpUrl("about:blank"))
        assertNull(DomainMatcher.extractHttpUrl("intent://youtube.com"))
        assertNull(DomainMatcher.extractHttpUrl("content://com.android.browser/youtube.com"))
        assertNull(DomainMatcher.extractHttpUrl("http://192.168.1.10/youtube.com"))
        assertNull(DomainMatcher.extractHttpUrl("http://[::1]:8080/"))
        assertNull(DomainMatcher.extractHttpUrl("localhost"))
        assertNull(DomainMatcher.extractHttpUrl("youtube.com review videos"))
        assertNull(DomainMatcher.extractHttpUrl("https://youtube.com:99999/"))
        assertNull(DomainMatcher.extractHttpUrl(""))

        // Strict hostname matching: never matches blocked domain inside path, query, or lookalike hostname
        val ytRule = BlockedDomainEntity("youtube.com", "YouTube", isEnabled = true, includeSubdomains = true)
        val exactYtRule = BlockedDomainEntity("youtube.com", "YouTube", isEnabled = true, includeSubdomains = false)
        assertTrue(DomainMatcher.matchesNormalizedUrl(full, ytRule))
        assertTrue(DomainMatcher.matchesNormalizedUrl(full, exactYtRule)) // www collapses cleanly
        assertTrue(DomainMatcher.matchesNormalizedUrl(mobile, ytRule))
        assertFalse(DomainMatcher.matchesNormalizedUrl(mobile, exactYtRule)) // m. respected when includeSubdomains=false

        val lookalikes = listOf(
            "https://notyoutube.com/watch",
            "https://youtube-example.com/",
            "https://exampleyoutube.com/",
            "https://example.com/youtube.com/page",
            "https://example.com/search?q=youtube.com&next=https://youtube.com",
            "https://example.com/#youtube.com"
        )
        lookalikes.forEach { urlStr ->
            val parsed = DomainMatcher.extractHttpUrl(urlStr)!!
            assertFalse("Should NOT match $urlStr", DomainMatcher.matchesNormalizedUrl(parsed, ytRule))
        }
    }

    @Test
    fun browserUrlExtractor_supportsMajorBrowsersExcludesPasswordsAndWebViewsAndFlagsMissingOrUnsupported() {
        // Chrome url_bar
        val chromeResult = BrowserUrlExtractor.extractUrlFromNodes(
            "com.android.chrome",
            listOf(
                BrowserNodeSnapshot("com.android.chrome:id/url_bar", "android.widget.EditText", "m.youtube.com/watch?v=1", null)
            )
        )
        assertTrue(chromeResult is BrowserUrlExtractionResult.Found)
        assertEquals("m.youtube.com", (chromeResult as BrowserUrlExtractionResult.Found).url.host)

        // Firefox mozac_browser_toolbar_url_view
        val fxResult = BrowserUrlExtractor.extractUrlFromNodes(
            "org.mozilla.firefox",
            listOf(
                BrowserNodeSnapshot("org.mozilla.firefox:id/mozac_browser_toolbar_url_view", "android.widget.TextView", "https://reddit.com/r/kotlin", null)
            )
        )
        assertTrue(fxResult is BrowserUrlExtractionResult.Found)
        assertEquals("reddit.com", (fxResult as BrowserUrlExtractionResult.Found).url.host)

        // Samsung Internet & DuckDuckGo & Brave
        val samsungResult = BrowserUrlExtractor.extractUrlFromNodes(
            "com.sec.android.app.sbrowser",
            listOf(
                BrowserNodeSnapshot("com.sec.android.app.sbrowser:id/location_bar_edit_text", "android.widget.EditText", "instagram.com", null)
            )
        )
        assertTrue(samsungResult is BrowserUrlExtractionResult.Found)
        val ddgResult = BrowserUrlExtractor.extractUrlFromNodes(
            "com.duckduckgo.mobile.android",
            listOf(
                BrowserNodeSnapshot("com.duckduckgo.mobile.android:id/omnibarTextInput", "android.widget.EditText", "tiktok.com/@user", null)
            )
        )
        assertTrue(ddgResult is BrowserUrlExtractionResult.Found)
        val braveResult = BrowserUrlExtractor.extractUrlFromNodes(
            "com.brave.browser",
            listOf(
                BrowserNodeSnapshot("com.brave.browser:id/url_bar", "android.widget.EditText", "x.com/home", null)
            )
        )
        assertTrue(braveResult is BrowserUrlExtractionResult.Found)

        // Excludes password fields & WebView nodes even if they contain blocked domain text
        val ignoredResult = BrowserUrlExtractor.extractUrlFromNodes(
            "com.android.chrome",
            listOf(
                BrowserNodeSnapshot("com.android.chrome:id/url_bar", "android.widget.EditText", "youtube.com", null, isPassword = true),
                BrowserNodeSnapshot("com.android.chrome:id/page_body", "android.webkit.WebView", "https://youtube.com", null),
                BrowserNodeSnapshot("com.android.chrome:id/random_text", "android.widget.TextView", "https://youtube.com", null)
            )
        )
        assertTrue(ignoredResult is BrowserUrlExtractionResult.MissingOrUnreadable)

        // Unsupported browser flagged explicitly, never silently verified safe
        val unsupported = BrowserUrlExtractor.extractUrlFromNodes(
            "com.heytap.browser",
            listOf(BrowserNodeSnapshot("com.heytap.browser:id/url_bar", "android.widget.EditText", "example.com", null))
        )
        assertTrue(unsupported is BrowserUrlExtractionResult.UnsupportedBrowser)
        assertEquals(BrowserSupportLevel.UNSUPPORTED, BrowserUrlExtractor.getProfile("com.heytap.browser")?.supportLevel)

        // Non-browser app ignored
        val nonBrowser = BrowserUrlExtractor.extractUrlFromNodes("com.example.calculator", emptyList())
        assertTrue(nonBrowser is BrowserUrlExtractionResult.NotABrowser)
    }

    @Test
    fun websiteBlockingEngine_handlesRulesSchedulesTempPassExpiryDuplicatesAndExclusions() {
        val prefs = context.getSharedPreferences("web_engine_$suffix", Context.MODE_PRIVATE)
        var scheduleActive = true
        val engine = WebsiteBlockingEngine(
            ownPackageName = context.packageName,
            clock = clock,
            scheduleActivePredicate = { _, _ -> scheduleActive },
            prefs = prefs,
            shieldCooldownMs = 1_200L,
            duplicateEventWindowMs = 1_000L
        )

        val ytRule = BlockedDomainEntity("youtube.com", "YouTube", isEnabled = true, includeSubdomains = true)
        engine.updateRules(listOf(ytRule))

        val ytFound = BrowserUrlExtractionResult.Found(
            DomainMatcher.extractHttpUrl("https://m.youtube.com/shorts/1")!!,
            "https://m.youtube.com/shorts/1",
            "com.android.chrome:id/url_bar"
        )
        val safeFound = BrowserUrlExtractionResult.Found(
            DomainMatcher.extractHttpUrl("https://developer.android.com/docs")!!,
            "https://developer.android.com/docs",
            "com.android.chrome:id/url_bar"
        )

        // Own app & BlockShieldActivity strictly excluded
        assertEquals(
            WebsiteEvaluationResult.Allow(AllowReason.OwnAppExcluded),
            engine.evaluate(context.packageName, ytFound, canOpenBlockedNow = false)
        )
        assertEquals(
            WebsiteEvaluationResult.Allow(AllowReason.OwnAppExcluded),
            engine.evaluate("com.android.chrome", ytFound, canOpenBlockedNow = false, className = BlockShieldActivity::class.java.name)
        )

        // Allowed safe URL
        val safeEval = engine.evaluate("com.android.chrome", safeFound, canOpenBlockedNow = false)
        assertTrue(safeEval is WebsiteEvaluationResult.Allow && safeEval.reason == AllowReason.NoMatchingRule)

        // Missing URL never classified as safe
        val missingEval = engine.evaluate(
            "com.android.chrome",
            BrowserUrlExtractionResult.MissingOrUnreadable("Google Chrome", BrowserSupportLevel.FULL),
            canOpenBlockedNow = false
        )
        assertTrue(missingEval is WebsiteEvaluationResult.UnverifiedMissingUrl)

        // Blocked URL triggers Block & increments persisted daily counter
        val block1 = engine.evaluate("com.android.chrome", ytFound, canOpenBlockedNow = false)
        assertTrue(block1 is WebsiteEvaluationResult.Block)
        assertEquals(1, engine.getBlockedCountToday())

        // Duplicate consecutive event within cooldown suppressed
        clock.advanceMillis(300L)
        val dupEval = engine.evaluate("com.android.chrome", ytFound, canOpenBlockedNow = false)
        assertTrue(dupEval is WebsiteEvaluationResult.Allow && dupEval.reason == AllowReason.DuplicateSuppressed)
        assertEquals(1, engine.getBlockedCountToday())

        // Schedule inactive allows access while preserving rule
        scheduleActive = false
        clock.advanceSeconds(2)
        val schedOffEval = engine.evaluate("com.android.chrome", ytFound, canOpenBlockedNow = false)
        assertTrue(schedOffEval is WebsiteEvaluationResult.Allow && schedOffEval.reason == AllowReason.ScheduleInactive)
        assertEquals(1, engine.activeRuleCount())

        // Schedule active again + temporary pass active allows access without removing Room rule
        scheduleActive = true
        val passEval = engine.evaluate("com.android.chrome", ytFound, canOpenBlockedNow = true)
        assertTrue(passEval is WebsiteEvaluationResult.Allow && passEval.reason == AllowReason.TemporaryPassActive)
        assertEquals(1, engine.activeRuleCount())

        // Temporary pass expires (canOpenBlockedNow = false) -> immediately blocks again
        val expiredEval = engine.evaluate("com.android.chrome", ytFound, canOpenBlockedNow = false)
        assertTrue(expiredEval is WebsiteEvaluationResult.Block)
        assertEquals(2, engine.getBlockedCountToday())

        // Day rollover resets daily counter cleanly
        clock.setDateTime(2026, Calendar.DECEMBER, 16, 8, 0, 0, "Asia/Kolkata")
        assertEquals(0, engine.getBlockedCountToday())

        // Updating rules invalidates duplicate cache so newly enabled rule blocks open tab immediately
        engine.updateRules(emptyList())
        assertTrue(engine.evaluate("com.android.chrome", ytFound, canOpenBlockedNow = false) is WebsiteEvaluationResult.Allow)
        engine.updateRules(listOf(ytRule))
        assertTrue(engine.evaluate("com.android.chrome", ytFound, canOpenBlockedNow = false) is WebsiteEvaluationResult.Block)
    }

    @Test
    fun manifest_containsZeroVpnServicesOrVpnPermissions() {
        val pkgInfo = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_SERVICES or PackageManager.GET_PERMISSIONS
        )
        val permissions = pkgInfo.requestedPermissions?.toSet().orEmpty()
        assertFalse("FOREGROUND_SERVICE should be removed", permissions.contains("android.permission.FOREGROUND_SERVICE"))
        assertFalse("FOREGROUND_SERVICE_SPECIAL_USE should be removed", permissions.contains("android.permission.FOREGROUND_SERVICE_SPECIAL_USE"))
        assertFalse("BIND_VPN_SERVICE should not be requested", permissions.contains("android.permission.BIND_VPN_SERVICE"))

        val services = pkgInfo.services.orEmpty()
        assertTrue(
            "No MonoliteDnsVpnService or BIND_VPN_SERVICE service may exist",
            services.none { svc ->
                svc.name.contains("Vpn", ignoreCase = true) ||
                    svc.permission == "android.permission.BIND_VPN_SERVICE"
            }
        )
        assertTrue(
            "MonoliteBlockerService must remain declared with BIND_ACCESSIBILITY_SERVICE",
            services.any { svc ->
                svc.name == "com.example.blocker.MonoliteBlockerService" &&
                    svc.permission == "android.permission.BIND_ACCESSIBILITY_SERVICE"
            }
        )
    }

    @Test
    fun sharedScreentimeBank_deductsOncePerSecondAcrossAppAndWebsitesAndForfeitsRestBonus() {
        // Stack 120 seconds, spend 30 seconds on an active pass
        allowanceStore.grantFocusReward(120L)
        allowanceStore.spendFromBank(30L)
        assertEquals(30L, allowanceStore.readSnapshot().remainingUnlockSeconds)

        // Simulate App Blocker + Website Blocker both ticking inside the SAME real second
        clock.advanceSeconds(1)
        val tick1 = allowanceStore.consumeSharedScreenSecondIfNeeded()
        val tick2 = allowanceStore.consumeSharedScreenSecondIfNeeded()
        assertEquals(29L, tick1)
        assertEquals(29L, tick2) // No double deduction!

        // Start a rest timer, then access a blocked website -> rest bonus must be forfeited
        timerStore.selectPreset(25, 10, "Custom")
        timerStore.start()
        clock.advanceMinutes(25)
        timerStore.claimExpiredInterval()
        timerStore.start()

        allowanceStore.recordBlockedWebsiteAccess("youtube.com")
        clock.advanceMinutes(10)
        val restClaim = timerStore.claimExpiredInterval()!!
        assertTrue(restClaim.completedSnapshot.usedBlockedAppDuringBreak)
    }

    @Test
    fun repositoryBlockedDomains_persistsPredefinedCustomSubdomainsAndRemoval() = runBlocking {
        repo.togglePredefinedBlockedDomain("youtube.com", "YouTube", enabled = true)
        repo.addCustomBlockedDomain("HTTPS://News.YCombinator.com/top", includeSubdomains = false)

        val all = dao.observeBlockedDomains().first()
        assertEquals(2, all.size)
        val custom = all.first { it.domain == "news.ycombinator.com" }
        assertFalse(custom.includeSubdomains)
        assertFalse(custom.isPredefined)

        repo.setBlockedDomainEnabled(BlockedDomainEntity("youtube.com", "YouTube", isEnabled = true, isPredefined = true), false)
        assertEquals(1, dao.getEnabledBlockedDomainsOnce().size)

        repo.removeBlockedDomain("news.ycombinator.com")
        assertNull(dao.getBlockedDomainByName("news.ycombinator.com"))
    }

    @Test
    fun websiteBrowserSession_persistsPast30sWithoutFreshQueriesAndClearsOnExitOrLock() {
        allowanceStore.grantFocusReward(600L)
        allowanceStore.spendFromBank(300L)
        allowanceStore.recordBlockedWebsiteAccess("youtube.com")

        // Advance well past 30s window
        clock.advanceSeconds(95)
        assertEquals("youtube.com", allowanceStore.getActiveWebsiteBrowserSessionDomain())
        assertEquals("youtube.com", allowanceStore.getRecentBlockedWebsiteDomain())

        // Consuming shared seconds continues cleanly beyond 30s
        val remaining = allowanceStore.consumeSharedScreenSecondIfNeeded()
        assertEquals(299L, remaining)

        // Switching out of the browser clears the active website session
        allowanceStore.clearActiveWebsiteBrowserSession()
        assertNull(allowanceStore.getActiveWebsiteBrowserSessionDomain())

        // Re-entering and returning pass to bank also clears cleanly
        allowanceStore.recordBlockedWebsiteAccess("reddit.com")
        allowanceStore.returnActivePassToBank()
        assertNull(allowanceStore.getActiveWebsiteBrowserSessionDomain())
        assertEquals(0L, allowanceStore.readSnapshot().remainingUnlockSeconds)
    }
}
