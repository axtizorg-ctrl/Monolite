package com.example.blocker

import android.content.Context
import android.content.SharedPreferences
import com.example.data.BlockedDomainEntity
import com.example.data.DomainMatcher
import com.example.data.MonoliteClock
import com.example.data.NormalizedUrl
import com.example.data.SystemMonoliteClock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class UrlExtractionState {
    IDLE,
    VERIFIED_URL,
    MISSING_OR_UNREADABLE,
    UNSUPPORTED_BROWSER
}

data class WebsiteBlockerStatus(
    val isAccessibilityEnabled: Boolean = false,
    val isServiceConnected: Boolean = false,
    val activeRuleCount: Int = 0,
    val blockedCountToday: Int = 0,
    val lastForegroundBrowser: String? = null,
    val lastExtractionState: UrlExtractionState = UrlExtractionState.IDLE,
    val lastBlockedDomain: String? = null
)

sealed interface AllowReason {
    data object NotABrowser : AllowReason
    data object OwnAppExcluded : AllowReason
    data object NoMatchingRule : AllowReason
    data object ScheduleInactive : AllowReason
    data object TemporaryPassActive : AllowReason
    data object DuplicateSuppressed : AllowReason
}

sealed interface WebsiteEvaluationResult {
    data class Allow(val reason: AllowReason, val url: NormalizedUrl? = null) : WebsiteEvaluationResult
    data class Block(val rule: BlockedDomainEntity, val url: NormalizedUrl) : WebsiteEvaluationResult
    data class UnverifiedMissingUrl(val browserPackage: String, val browserName: String) : WebsiteEvaluationResult
    data class UnsupportedBrowser(val browserPackage: String, val browserName: String) : WebsiteEvaluationResult
}

/**
 * Pure, thread-safe, in-memory website blocking engine powered by Accessibility URL events.
 *
 * - Zero per-event database queries (maintains an immutable `@Volatile` snapshot updated from Room Flow).
 * - Strict exclusion of Monolite's own package and BlockShieldActivity.
 * - Schedule-aware via injectable [scheduleActivePredicate].
 * - Suppresses duplicate consecutive events and shield reopen loops.
 * - Never classifies missing/unreadable URLs or unsupported browsers as verified safe.
 */
class WebsiteBlockingEngine(
    private val ownPackageName: String,
    private val clock: MonoliteClock = SystemMonoliteClock,
    private val scheduleActivePredicate: (BlockedDomainEntity, Long) -> Boolean = { _, _ -> true },
    private val prefs: SharedPreferences? = null,
    private val shieldCooldownMs: Long = DEFAULT_SHIELD_COOLDOWN_MS,
    private val duplicateEventWindowMs: Long = DEFAULT_DUPLICATE_WINDOW_MS
) {
    @Volatile
    private var enabledRules: List<BlockedDomainEntity> = emptyList()

    private val stateLock = Any()
    private var lastBrowserPackage: String? = null
    private var lastCanonicalUrl: String? = null
    private var lastEventElapsedMs: Long = 0L
    private var lastBlockedDomain: String? = null
    private var lastShieldLaunchElapsedMs: Long = 0L
    private var temporarilyUnlockedDomain: String? = null

    private var cachedDayKey: String = currentDayKey()
    private var cachedBlockedToday: Int = loadPersistedBlockedCount(cachedDayKey)
    private var pendingBlockedAttemptDomain: String? = null
    private var pendingBlockedAttemptDayKey: String? = null

    fun updateRules(allRules: List<BlockedDomainEntity>) {
        val active = allRules.filter { it.isEnabled }
        enabledRules = active
        // Rule changes must invalidate duplicate-event suppression so a newly enabled rule
        // immediately triggers on an already-open browser tab.
        synchronized(stateLock) {
            lastCanonicalUrl = null
            lastEventElapsedMs = 0L
            lastBlockedDomain = null
            lastShieldLaunchElapsedMs = 0L
        }
    }

    fun activeRuleCount(): Int = enabledRules.size

    fun hasActiveRules(): Boolean = enabledRules.isNotEmpty()

    fun getActiveRules(): List<BlockedDomainEntity> = enabledRules

    fun getBlockedCountToday(): Int {
        synchronized(stateLock) {
            rolloverDayIfNeededLocked()
            return cachedBlockedToday
        }
    }

    fun markWebsiteUnlockedTemporarily(domain: String?) {
        val normalized = domain?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotBlank() } ?: return
        synchronized(stateLock) {
            temporarilyUnlockedDomain = normalized
            lastShieldLaunchElapsedMs = 0L
            lastBlockedDomain = null
        }
    }

    fun clearShieldCooldown() {
        synchronized(stateLock) {
            lastBlockedDomain = null
            lastShieldLaunchElapsedMs = 0L
            lastCanonicalUrl = null
            lastEventElapsedMs = 0L
        }
    }

    fun clearSessionState() {
        synchronized(stateLock) {
            lastBrowserPackage = null
            lastCanonicalUrl = null
            lastEventElapsedMs = 0L
            lastBlockedDomain = null
            lastShieldLaunchElapsedMs = 0L
            temporarilyUnlockedDomain = null
            pendingBlockedAttemptDomain = null
            pendingBlockedAttemptDayKey = null
        }
    }

    /**
     * Reconciles a Block evaluation result with the actual Android shield launch outcome:
     * - `launched == true`: confirms the block count & cooldown.
     * - `wasSkippedBeforeLaunch == true`: foreground changed or close-site suppression active;
     *   rolls back the tentative block count and clears cooldown so returning blocks immediately.
     * - `launched == false`: actual startActivity() failure; rolls back the tentative block count
     *   and keeps a bounded backoff delay to avoid tight launch loops.
     */
    fun onShieldLaunchOutcome(
        domain: String,
        launched: Boolean,
        wasSkippedBeforeLaunch: Boolean = false,
        failureBackoffMs: Long = DEFAULT_FAILURE_BACKOFF_MS
    ) {
        val normalized = domain.trim().lowercase(Locale.US)
        if (normalized.isBlank()) return
        synchronized(stateLock) {
            val matchesPending = pendingBlockedAttemptDomain == normalized
            if (launched) {
                if (matchesPending) {
                    pendingBlockedAttemptDomain = null
                    pendingBlockedAttemptDayKey = null
                }
                return
            }
            if (matchesPending) {
                if (pendingBlockedAttemptDayKey == cachedDayKey && cachedBlockedToday > 0) {
                    cachedBlockedToday -= 1
                    persistBlockedCountLocked(cachedDayKey, cachedBlockedToday)
                }
                pendingBlockedAttemptDomain = null
                pendingBlockedAttemptDayKey = null
            }
            if (wasSkippedBeforeLaunch) {
                if (lastBlockedDomain == normalized) {
                    lastBlockedDomain = null
                    lastShieldLaunchElapsedMs = 0L
                    lastCanonicalUrl = null
                    lastEventElapsedMs = 0L
                }
            } else {
                // Keep a short failure backoff relative to shieldCooldownMs without inflating stats.
                val nowElapsed = clock.elapsedRealtimeMillis()
                val offset = (shieldCooldownMs - failureBackoffMs.coerceAtLeast(0L)).coerceAtLeast(0L)
                lastBlockedDomain = normalized
                lastShieldLaunchElapsedMs = (nowElapsed - offset).coerceAtLeast(1L)
            }
        }
    }

    fun evaluate(
        packageName: String?,
        extraction: BrowserUrlExtractionResult,
        canOpenBlockedNow: Boolean,
        className: String? = null
    ): WebsiteEvaluationResult {
        if (packageName.isNullOrBlank()) {
            return WebsiteEvaluationResult.Allow(AllowReason.NotABrowser)
        }
        if (packageName == ownPackageName ||
            className == BlockShieldActivity::class.java.name
        ) {
            return WebsiteEvaluationResult.Allow(AllowReason.OwnAppExcluded)
        }

        val nowElapsed = clock.elapsedRealtimeMillis()
        val nowWall = clock.nowMillis()

        when (extraction) {
            BrowserUrlExtractionResult.NotABrowser -> {
                return WebsiteEvaluationResult.Allow(AllowReason.NotABrowser)
            }
            is BrowserUrlExtractionResult.UnsupportedBrowser -> {
                synchronized(stateLock) {
                    lastBrowserPackage = extraction.packageName
                }
                return WebsiteEvaluationResult.UnsupportedBrowser(
                    browserPackage = extraction.packageName,
                    browserName = extraction.browserName
                )
            }
            is BrowserUrlExtractionResult.MissingOrUnreadable -> {
                synchronized(stateLock) {
                    lastBrowserPackage = packageName
                }
                return WebsiteEvaluationResult.UnverifiedMissingUrl(
                    browserPackage = packageName,
                    browserName = extraction.browserName
                )
            }
            is BrowserUrlExtractionResult.Found -> {
                val url = extraction.url
                val rulesSnapshot = enabledRules

                // Duplicate-event check only suppresses identical URL events while no rule state changed
                val matchingRule = DomainMatcher.findMatchingRuleForUrl(url, rulesSnapshot)

                if (matchingRule == null) {
                    synchronized(stateLock) {
                        lastBrowserPackage = packageName
                        lastCanonicalUrl = url.canonicalUrl
                        lastEventElapsedMs = nowElapsed
                    }
                    return WebsiteEvaluationResult.Allow(AllowReason.NoMatchingRule, url)
                }

                // Respect schedule predicate (e.g. Focus / routine / time-window constraints)
                if (!scheduleActivePredicate(matchingRule, nowWall)) {
                    synchronized(stateLock) {
                        lastBrowserPackage = packageName
                        lastCanonicalUrl = url.canonicalUrl
                        lastEventElapsedMs = nowElapsed
                    }
                    return WebsiteEvaluationResult.Allow(AllowReason.ScheduleInactive, url)
                }

                // Respect active temporary Screentime Bank pass — keeps original Room rule intact!
                if (canOpenBlockedNow) {
                    synchronized(stateLock) {
                        lastBrowserPackage = packageName
                        lastCanonicalUrl = url.canonicalUrl
                        lastEventElapsedMs = nowElapsed
                        temporarilyUnlockedDomain = matchingRule.domain
                    }
                    return WebsiteEvaluationResult.Allow(AllowReason.TemporaryPassActive, url)
                }

                synchronized(stateLock) {
                    // Pass expired or locked -> clear marker and immediately enforce without duplicate suppression
                    val wasTemporarilyUnlocked = temporarilyUnlockedDomain != null
                    temporarilyUnlockedDomain = null

                    val sameRecentUrl = !wasTemporarilyUnlocked &&
                        packageName == lastBrowserPackage &&
                        url.canonicalUrl == lastCanonicalUrl &&
                        lastEventElapsedMs > 0L &&
                        nowElapsed - lastEventElapsedMs < duplicateEventWindowMs

                    val shieldRecentlyLaunched = !wasTemporarilyUnlocked &&
                        matchingRule.domain == lastBlockedDomain &&
                        lastShieldLaunchElapsedMs > 0L &&
                        nowElapsed - lastShieldLaunchElapsedMs < shieldCooldownMs

                    if (shieldRecentlyLaunched || (sameRecentUrl && matchingRule.domain == lastBlockedDomain)) {
                        return WebsiteEvaluationResult.Allow(AllowReason.DuplicateSuppressed, url)
                    }

                    lastBrowserPackage = packageName
                    lastCanonicalUrl = url.canonicalUrl
                    lastEventElapsedMs = nowElapsed
                    lastBlockedDomain = matchingRule.domain
                    lastShieldLaunchElapsedMs = nowElapsed

                    rolloverDayIfNeededLocked()
                    cachedBlockedToday += 1
                    pendingBlockedAttemptDomain = matchingRule.domain
                    pendingBlockedAttemptDayKey = cachedDayKey
                    persistBlockedCountLocked(cachedDayKey, cachedBlockedToday)
                }

                return WebsiteEvaluationResult.Block(matchingRule, url)
            }
        }
    }

    private fun currentDayKey(): String {
        val formatter = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        return formatter.format(Date(clock.nowMillis()))
    }

    private fun rolloverDayIfNeededLocked() {
        val today = currentDayKey()
        if (today != cachedDayKey) {
            cachedDayKey = today
            cachedBlockedToday = 0
            persistBlockedCountLocked(today, 0)
        }
    }

    private fun loadPersistedBlockedCount(dayKey: String): Int {
        val sp = prefs ?: return 0
        val savedDay = sp.getString(KEY_BLOCKED_DAY, null)
        return if (savedDay == dayKey) sp.getInt(KEY_BLOCKED_COUNT, 0) else 0
    }

    private fun persistBlockedCountLocked(dayKey: String, count: Int) {
        prefs?.edit()
            ?.putString(KEY_BLOCKED_DAY, dayKey)
            ?.putInt(KEY_BLOCKED_COUNT, count)
            ?.apply()
    }

    companion object {
        const val PREFS_NAME = "monolite_website_blocker_prefs"
        private const val KEY_BLOCKED_DAY = "blocked_day"
        private const val KEY_BLOCKED_COUNT = "blocked_count"
        const val DEFAULT_SHIELD_COOLDOWN_MS = 1_200L
        const val DEFAULT_FAILURE_BACKOFF_MS = 1_200L
        const val DEFAULT_DUPLICATE_WINDOW_MS = 1_000L

        fun createDefault(
            context: Context,
            clock: MonoliteClock = SystemMonoliteClock,
            scheduleActivePredicate: (BlockedDomainEntity, Long) -> Boolean = { _, _ -> true }
        ): WebsiteBlockingEngine {
            return WebsiteBlockingEngine(
                ownPackageName = context.packageName,
                clock = clock,
                scheduleActivePredicate = scheduleActivePredicate,
                prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            )
        }
    }
}
