package com.example.blocker

import com.example.data.BlockedDomainEntity
import com.example.data.DomainMatcher
import com.example.data.NormalizedUrl
import java.util.Locale

enum class WebsitePresenceState {
    IDLE,
    ON_BLOCKED_SITE,
    PAUSED_SAFE_SITE,
    PAUSED_LEFT_BROWSER,
    PAUSED_OWN_APP,
    PAUSED_DEVICE_LOCKED,
    PAUSED_NEW_TAB_OR_UNKNOWN
}

sealed interface BrowserSiteSnapshot {
    data object DeviceLockedOrOff : BrowserSiteSnapshot
    data object OwnAppForeground : BrowserSiteSnapshot
    data object TransientOverlay : BrowserSiteSnapshot
    data class OtherApp(val packageName: String) : BrowserSiteSnapshot
    data class UrlVisible(val browserPackage: String, val url: NormalizedUrl) : BrowserSiteSnapshot
    data class UrlHiddenButPresent(val browserPackage: String, val url: NormalizedUrl) : BrowserSiteSnapshot
    data class NoUrlInBrowser(val browserPackage: String) : BrowserSiteSnapshot
}

sealed interface WebsiteTimerTickAction {
    data object Idle : WebsiteTimerTickAction
    data class Pause(val state: WebsitePresenceState, val reasonDomain: String?) : WebsiteTimerTickAction
    data class TickConsumeOneSecond(
        val browserPackage: String,
        val matchedDomain: String,
        val displayHost: String
    ) : WebsiteTimerTickAction
    data class ReblockNow(
        val browserPackage: String,
        val matchedDomain: String,
        val displayHost: String
    ) : WebsiteTimerTickAction
}

/**
 * Stateful, pure JVM-testable 1-second session controller for blocked websites.
 *
 * Guarantees:
 * - While the user is actively on a blocked website (including subdomains like `m.youtube.com`
 *   matching `youtube.com`), the pass timer ticks once per second and immediately triggers
 *   [WebsiteTimerTickAction.ReblockNow] when the allowance reaches 0.
 * - The instant the user navigates to a safe site, a blank/new tab, another app, Monolite itself,
 *   or locks the screen, the timer pauses and consumes zero seconds.
 * - Tracks the active browser package across BlockShieldActivity transitions so returning from
 *   spending stacked time immediately resumes timing even without a new window-state event.
 */
class WebsiteSessionTimerController(
    private val scheduleActivePredicate: (BlockedDomainEntity, Long) -> Boolean = { _, _ -> true }
) {
    private val lock = Any()
    private var trackedBrowserPackage: String? = null
    private var trackedBlockedDomain: String? = null
    private var lastPresenceState: WebsitePresenceState = WebsitePresenceState.IDLE
    private var isPaused: Boolean = false

    fun getTrackedBrowserPackage(): String? = synchronized(lock) { trackedBrowserPackage }

    fun getTrackedBlockedDomain(): String? = synchronized(lock) { trackedBlockedDomain }

    fun getPresenceState(): WebsitePresenceState = synchronized(lock) { lastPresenceState }

    fun isTimerPaused(): Boolean = synchronized(lock) { isPaused }

    fun onWebsiteSessionStarted(browserPackage: String?, ruleDomain: String?) {
        val cleanDomain = ruleDomain?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotBlank() }
        synchronized(lock) {
            if (!browserPackage.isNullOrBlank()) {
                trackedBrowserPackage = browserPackage
            }
            if (cleanDomain != null) {
                trackedBlockedDomain = cleanDomain
                isPaused = false
                lastPresenceState = WebsitePresenceState.ON_BLOCKED_SITE
            }
        }
    }

    fun clearSession() {
        synchronized(lock) {
            trackedBrowserPackage = null
            trackedBlockedDomain = null
            isPaused = false
            lastPresenceState = WebsitePresenceState.IDLE
        }
    }

    /**
     * Evaluates one 1-second watchdog check from Accessibility against active rules and allowance state.
     */
    fun onTick(
        snapshot: BrowserSiteSnapshot,
        enabledRules: List<BlockedDomainEntity>,
        canOpenBlockedNow: Boolean,
        nowWallMs: Long
    ): WebsiteTimerTickAction {
        synchronized(lock) {
            if (enabledRules.isEmpty()) {
                trackedBlockedDomain = null
                isPaused = false
                lastPresenceState = WebsitePresenceState.IDLE
                return WebsiteTimerTickAction.Idle
            }

            return when (snapshot) {
                BrowserSiteSnapshot.DeviceLockedOrOff -> {
                    val previousDomain = trackedBlockedDomain
                    trackedBlockedDomain = null
                    isPaused = previousDomain != null
                    lastPresenceState = WebsitePresenceState.PAUSED_DEVICE_LOCKED
                    WebsiteTimerTickAction.Pause(lastPresenceState, previousDomain)
                }
                BrowserSiteSnapshot.OwnAppForeground -> {
                    isPaused = trackedBlockedDomain != null
                    lastPresenceState = WebsitePresenceState.PAUSED_OWN_APP
                    WebsiteTimerTickAction.Pause(lastPresenceState, trackedBlockedDomain)
                }
                BrowserSiteSnapshot.TransientOverlay -> {
                    // Only continue ticking across transient IME/permission overlays when the user was
                    // actively unpaused on a confirmed blocked site — never after visiting a safe site,
                    // New Tab, Monolite, another app, or while the screen is locked.
                    val activeBrowser = trackedBrowserPackage
                    val activeDomain = trackedBlockedDomain
                    if (lastPresenceState == WebsitePresenceState.ON_BLOCKED_SITE &&
                        !isPaused &&
                        activeDomain != null &&
                        activeBrowser != null
                    ) {
                        if (canOpenBlockedNow) {
                            WebsiteTimerTickAction.TickConsumeOneSecond(
                                browserPackage = activeBrowser,
                                matchedDomain = activeDomain,
                                displayHost = activeDomain
                            )
                        } else {
                            WebsiteTimerTickAction.Pause(lastPresenceState, activeDomain)
                        }
                    } else if (lastPresenceState != WebsitePresenceState.IDLE) {
                        WebsiteTimerTickAction.Pause(lastPresenceState, activeDomain)
                    } else {
                        WebsiteTimerTickAction.Idle
                    }
                }
                is BrowserSiteSnapshot.OtherApp -> {
                    val previousDomain = trackedBlockedDomain
                    trackedBlockedDomain = null
                    isPaused = previousDomain != null
                    lastPresenceState = WebsitePresenceState.PAUSED_LEFT_BROWSER
                    WebsiteTimerTickAction.Pause(lastPresenceState, previousDomain)
                }
                is BrowserSiteSnapshot.NoUrlInBrowser -> {
                    // e.g. New Tab page, tab switcher, or unreadable toolbar with no hidden URL text.
                    // Never burn the user's stacked screentime when we cannot confirm they are on the blocked site.
                    trackedBrowserPackage = snapshot.browserPackage
                    val previousDomain = trackedBlockedDomain
                    trackedBlockedDomain = null
                    isPaused = previousDomain != null
                    lastPresenceState = WebsitePresenceState.PAUSED_NEW_TAB_OR_UNKNOWN
                    WebsiteTimerTickAction.Pause(lastPresenceState, previousDomain)
                }
                is BrowserSiteSnapshot.UrlVisible -> {
                    evaluateUrlLocked(
                        browserPackage = snapshot.browserPackage,
                        url = snapshot.url,
                        enabledRules = enabledRules,
                        canOpenBlockedNow = canOpenBlockedNow,
                        nowWallMs = nowWallMs
                    )
                }
                is BrowserSiteSnapshot.UrlHiddenButPresent -> {
                    // Chromium keeps the active tab's URL in `url_bar` even when scrolled down or fullscreen.
                    evaluateUrlLocked(
                        browserPackage = snapshot.browserPackage,
                        url = snapshot.url,
                        enabledRules = enabledRules,
                        canOpenBlockedNow = canOpenBlockedNow,
                        nowWallMs = nowWallMs
                    )
                }
            }
        }
    }

    private fun evaluateUrlLocked(
        browserPackage: String,
        url: NormalizedUrl,
        enabledRules: List<BlockedDomainEntity>,
        canOpenBlockedNow: Boolean,
        nowWallMs: Long
    ): WebsiteTimerTickAction {
        trackedBrowserPackage = browserPackage
        val matchedRule = DomainMatcher.findMatchingRuleForUrl(url, enabledRules)
        if (matchedRule == null || !scheduleActivePredicate(matchedRule, nowWallMs)) {
            // User navigated to a safe website (or schedule ended): clear stale blocked domain
            // and pause immediately so overlays/keyboards on safe pages can never burn allowance.
            val previousDomain = trackedBlockedDomain
            trackedBlockedDomain = null
            isPaused = true
            lastPresenceState = WebsitePresenceState.PAUSED_SAFE_SITE
            return WebsiteTimerTickAction.Pause(WebsitePresenceState.PAUSED_SAFE_SITE, previousDomain)
        }

        trackedBlockedDomain = matchedRule.domain
        lastPresenceState = WebsitePresenceState.ON_BLOCKED_SITE
        val displayHost = url.matchHost.ifBlank { matchedRule.domain }

        return if (canOpenBlockedNow) {
            isPaused = false
            WebsiteTimerTickAction.TickConsumeOneSecond(
                browserPackage = browserPackage,
                matchedDomain = matchedRule.domain,
                displayHost = displayHost
            )
        } else {
            isPaused = false
            WebsiteTimerTickAction.ReblockNow(
                browserPackage = browserPackage,
                matchedDomain = matchedRule.domain,
                displayHost = displayHost
            )
        }
    }
}
