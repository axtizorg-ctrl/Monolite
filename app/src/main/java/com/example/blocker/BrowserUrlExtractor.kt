package com.example.blocker

import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import com.example.data.DomainMatcher
import com.example.data.NormalizedUrl
import java.util.Locale

enum class BrowserSupportLevel {
    FULL,
    PARTIAL,
    UNSUPPORTED
}

data class BrowserProfile(
    val packageName: String,
    val displayName: String,
    val supportLevel: BrowserSupportLevel,
    val urlBarViewIds: List<String>,
    val note: String = ""
)

data class BrowserNodeSnapshot(
    val viewIdResourceName: String?,
    val className: String?,
    val text: String?,
    val contentDescription: String?,
    val isPassword: Boolean = false,
    val isEditable: Boolean = false,
    val isVisibleToUser: Boolean = true
)

sealed interface BrowserUrlExtractionResult {
    data class Found(val url: NormalizedUrl, val rawText: String, val sourceViewId: String?) : BrowserUrlExtractionResult
    data class MissingOrUnreadable(val browserName: String, val supportLevel: BrowserSupportLevel) : BrowserUrlExtractionResult
    data class UnsupportedBrowser(val packageName: String, val browserName: String) : BrowserUrlExtractionResult
    data object NotABrowser : BrowserUrlExtractionResult
}

object BrowserUrlExtractor {

    private val CHROME_URL_IDS = listOf(
        "url_bar",
        "location_bar_text",
        "search_box_text"
    )

    private val FIREFOX_URL_IDS = listOf(
        "mozac_browser_toolbar_url_view",
        "mozac_browser_toolbar_edit_url_view",
        "url_bar_title",
        "display_url"
    )

    private val OPERA_URL_IDS = listOf(
        "url_field",
        "url_bar",
        "address_bar_url",
        "location_bar"
    )

    private val SAMSUNG_URL_IDS = listOf(
        "location_bar_edit_text",
        "url_bar",
        "location_bar"
    )

    private val DDG_URL_IDS = listOf(
        "omnibarTextInput",
        "url_bar"
    )

    private val GENERIC_ADDRESS_BAR_HINTS = listOf(
        "url_bar",
        "url_field",
        "url_view",
        "location_bar",
        "address_bar",
        "omnibar"
    )

    private val EXCLUDED_CLASS_FRAGMENTS = listOf(
        "webview",
        "geckoview",
        "button",
        "imageview",
        "checkbox",
        "switch"
    )

    val SUPPORTED_BROWSERS: List<BrowserProfile> = listOf(
        BrowserProfile("com.android.chrome", "Google Chrome", BrowserSupportLevel.FULL, CHROME_URL_IDS),
        BrowserProfile("com.chrome.beta", "Chrome Beta", BrowserSupportLevel.FULL, CHROME_URL_IDS),
        BrowserProfile("com.chrome.dev", "Chrome Dev", BrowserSupportLevel.FULL, CHROME_URL_IDS),
        BrowserProfile("com.chrome.canary", "Chrome Canary", BrowserSupportLevel.FULL, CHROME_URL_IDS),
        BrowserProfile("com.brave.browser", "Brave", BrowserSupportLevel.FULL, CHROME_URL_IDS),
        BrowserProfile("com.brave.browser_beta", "Brave Beta", BrowserSupportLevel.FULL, CHROME_URL_IDS),
        BrowserProfile("com.brave.browser_nightly", "Brave Nightly", BrowserSupportLevel.FULL, CHROME_URL_IDS),
        BrowserProfile("com.microsoft.emmx", "Microsoft Edge", BrowserSupportLevel.FULL, CHROME_URL_IDS),
        BrowserProfile("com.microsoft.emmx.beta", "Edge Beta", BrowserSupportLevel.FULL, CHROME_URL_IDS),
        BrowserProfile("com.microsoft.emmx.dev", "Edge Dev", BrowserSupportLevel.FULL, CHROME_URL_IDS),
        BrowserProfile("com.microsoft.emmx.canary", "Edge Canary", BrowserSupportLevel.FULL, CHROME_URL_IDS),
        BrowserProfile("com.vivaldi.browser", "Vivaldi", BrowserSupportLevel.FULL, CHROME_URL_IDS),
        BrowserProfile("com.kiwibrowser.browser", "Kiwi Browser", BrowserSupportLevel.FULL, CHROME_URL_IDS),
        BrowserProfile("org.bromite.bromite", "Bromite", BrowserSupportLevel.FULL, CHROME_URL_IDS),
        BrowserProfile("org.cromite.cromite", "Cromite", BrowserSupportLevel.FULL, CHROME_URL_IDS),
        BrowserProfile("org.mozilla.firefox", "Firefox", BrowserSupportLevel.FULL, FIREFOX_URL_IDS),
        BrowserProfile("org.mozilla.firefox_beta", "Firefox Beta", BrowserSupportLevel.FULL, FIREFOX_URL_IDS),
        BrowserProfile("org.mozilla.fenix", "Firefox Nightly", BrowserSupportLevel.FULL, FIREFOX_URL_IDS),
        BrowserProfile("org.mozilla.focus", "Firefox Focus", BrowserSupportLevel.FULL, FIREFOX_URL_IDS),
        BrowserProfile("us.spotco.fennec_dos", "Fennec F-Droid", BrowserSupportLevel.FULL, FIREFOX_URL_IDS),
        BrowserProfile("io.github.forkmaintainers.iceraven", "Iceraven", BrowserSupportLevel.FULL, FIREFOX_URL_IDS),
        BrowserProfile("com.sec.android.app.sbrowser", "Samsung Internet", BrowserSupportLevel.FULL, SAMSUNG_URL_IDS),
        BrowserProfile("com.sec.android.app.sbrowser.beta", "Samsung Internet Beta", BrowserSupportLevel.FULL, SAMSUNG_URL_IDS),
        BrowserProfile("com.duckduckgo.mobile.android", "DuckDuckGo", BrowserSupportLevel.FULL, DDG_URL_IDS),
        BrowserProfile("com.opera.browser", "Opera", BrowserSupportLevel.PARTIAL, OPERA_URL_IDS, "Address bar IDs may vary by version"),
        BrowserProfile("com.opera.gx", "Opera GX", BrowserSupportLevel.PARTIAL, OPERA_URL_IDS, "Address bar IDs may vary by version"),
        BrowserProfile("com.opera.mini.native", "Opera Mini", BrowserSupportLevel.PARTIAL, OPERA_URL_IDS, "Server-compressed views may hide URL"),
        BrowserProfile("org.torproject.torbrowser", "Tor Browser", BrowserSupportLevel.PARTIAL, FIREFOX_URL_IDS, "Security hardening may suppress URL nodes"),
        BrowserProfile("mark.via.gp", "Via Browser", BrowserSupportLevel.PARTIAL, listOf("url", "url_bar", "edit"), "Minimal toolbar layout"),
        BrowserProfile("com.yandex.browser", "Yandex Browser", BrowserSupportLevel.PARTIAL, listOf("bro_omnibox_address_title_text", "bro_omnibox_url_bar", "url_bar"), "Bottom/top bar IDs vary"),
        BrowserProfile("com.mi.globalbrowser", "Mi Browser", BrowserSupportLevel.PARTIAL, listOf("url", "url_bar", "location_bar"), "OEM updates may change view IDs"),
        BrowserProfile("com.android.browser", "AOSP Browser", BrowserSupportLevel.PARTIAL, listOf("url", "url_bar"), "Legacy browser layout"),
        BrowserProfile("com.heytap.browser", "HeyTap Browser", BrowserSupportLevel.UNSUPPORTED, emptyList(), "Address bar node is not reliably exposed"),
        BrowserProfile("com.transsion.phoenix", "Phoenix Browser", BrowserSupportLevel.UNSUPPORTED, emptyList(), "Address bar node is not reliably exposed"),
        BrowserProfile("acr.browser.barebones", "Lightning Browser", BrowserSupportLevel.UNSUPPORTED, emptyList(), "Address bar node is not reliably exposed"),
        BrowserProfile("org.chromium.webview_shell", "WebView Shell", BrowserSupportLevel.UNSUPPORTED, emptyList(), "Test shell without standard omnibar")
    )

    private val profileByPackage: Map<String, BrowserProfile> =
        SUPPORTED_BROWSERS.associateBy { it.packageName }

    val SUPPORTED_PACKAGE_NAMES: Set<String> = profileByPackage.keys

    fun getProfile(packageName: String): BrowserProfile? = profileByPackage[packageName]

    /**
     * Pure JVM-testable extraction from pre-collected [BrowserNodeSnapshot] objects.
     * Strictly inspects ONLY non-password address-bar/omnibar candidates — never page body text or WebViews.
     */
    fun extractUrlFromNodes(
        packageName: String,
        nodes: List<BrowserNodeSnapshot>,
        isKnownBrowser: Boolean = profileByPackage.containsKey(packageName)
    ): BrowserUrlExtractionResult {
        val profile = profileByPackage[packageName]
        if (profile == null && !isKnownBrowser) {
            return BrowserUrlExtractionResult.NotABrowser
        }
        if (profile != null && profile.supportLevel == BrowserSupportLevel.UNSUPPORTED) {
            return BrowserUrlExtractionResult.UnsupportedBrowser(packageName, profile.displayName)
        }

        val targetIds = profile?.urlBarViewIds.orEmpty()
        // 1. Targeted known view-ID match in priority order
        for (shortId in targetIds) {
            val fullId = "$packageName:id/$shortId"
            for (node in nodes) {
                if (!isEligibleUrlNode(node)) continue
                val resId = node.viewIdResourceName ?: continue
                if (resId == fullId || resId.endsWith(":id/$shortId")) {
                    val raw = node.text?.takeIf { it.isNotBlank() }
                        ?: node.contentDescription?.takeIf { it.isNotBlank() }
                        ?: continue
                    val parsed = DomainMatcher.extractHttpUrl(raw)
                    if (parsed != null) {
                        return BrowserUrlExtractionResult.Found(parsed, raw, resId)
                    }
                }
            }
        }

        // 2. Bounded address-bar hint match (never reads generic TextViews or WebViews)
        for (node in nodes) {
            if (!isEligibleUrlNode(node)) continue
            val resIdLower = node.viewIdResourceName?.lowercase(Locale.US) ?: continue
            if (GENERIC_ADDRESS_BAR_HINTS.none { resIdLower.contains(it) }) continue
            val raw = node.text?.takeIf { it.isNotBlank() } ?: continue
            val parsed = DomainMatcher.extractHttpUrl(raw)
            if (parsed != null) {
                return BrowserUrlExtractionResult.Found(parsed, raw, node.viewIdResourceName)
            }
        }

        return if (profile != null) {
            BrowserUrlExtractionResult.MissingOrUnreadable(profile.displayName, profile.supportLevel)
        } else {
            BrowserUrlExtractionResult.UnsupportedBrowser(packageName, packageName)
        }
    }

    /**
     * Reads only the address bar node from the active browser window.
     * Uses targeted `findAccessibilityNodeInfosByViewId` first to avoid walking the DOM tree.
     * Falls back to a shallow bounded scan (max depth 5, max 40 nodes) inspecting only
     * non-password address-bar nodes — never enters WebViews or page body containers.
     */
    fun extractUrlFromRoot(
        packageName: String,
        root: AccessibilityNodeInfo?,
        isKnownBrowser: Boolean = profileByPackage.containsKey(packageName)
    ): BrowserUrlExtractionResult {
        val profile = profileByPackage[packageName]
        if (profile == null && !isKnownBrowser) {
            return BrowserUrlExtractionResult.NotABrowser
        }
        if (profile != null && profile.supportLevel == BrowserSupportLevel.UNSUPPORTED) {
            return BrowserUrlExtractionResult.UnsupportedBrowser(packageName, profile.displayName)
        }
        if (root == null) {
            return if (profile != null) {
                BrowserUrlExtractionResult.MissingOrUnreadable(profile.displayName, profile.supportLevel)
            } else {
                BrowserUrlExtractionResult.UnsupportedBrowser(packageName, packageName)
            }
        }

        // 1. Zero-traversal targeted lookup by known address bar resource ID
        val ids = profile?.urlBarViewIds.orEmpty()
        for (shortId in ids) {
            val fullId = "$packageName:id/$shortId"
            val matches = runCatching { root.findAccessibilityNodeInfosByViewId(fullId) }.getOrNull().orEmpty()
            var found: BrowserUrlExtractionResult.Found? = null
            for (node in matches) {
                if (found == null) {
                    val snapshot = node.toSnapshot()
                    if (isEligibleUrlNode(snapshot)) {
                        val raw = snapshot.text?.takeIf { it.isNotBlank() }
                            ?: snapshot.contentDescription?.takeIf { it.isNotBlank() }
                        val parsed = DomainMatcher.extractHttpUrl(raw)
                        if (parsed != null && raw != null) {
                            found = BrowserUrlExtractionResult.Found(parsed, raw, snapshot.viewIdResourceName)
                        }
                    }
                }
                recycleCompat(node)
            }
            if (found != null) return found
        }

        // 2. Bounded shallow scan for browsers whose toolbar resource ID differs slightly
        val foundInShallowScan = shallowSearchAddressBar(root, maxDepth = 5, maxNodes = 40)
        if (foundInShallowScan != null) {
            return foundInShallowScan
        }

        return if (profile != null) {
            BrowserUrlExtractionResult.MissingOrUnreadable(profile.displayName, profile.supportLevel)
        } else {
            BrowserUrlExtractionResult.UnsupportedBrowser(packageName, packageName)
        }
    }

    /**
     * Targeted fallback strictly for the 1-second active website timer watchdog.
     *
     * On Chromium and Firefox browsers, scrolling down or entering fullscreen video hides the
     * address bar (`isVisibleToUser == false`) while keeping the active tab's URL inside the
     * known address-bar view ID. Reading ONLY those known non-password view IDs lets Monolite
     * keep timing fullscreen YouTube without pausing improperly, and still never enters WebViews
     * or page body content.
     */
    fun extractHiddenUrlBarFallback(
        packageName: String,
        root: AccessibilityNodeInfo?
    ): NormalizedUrl? {
        if (root == null) return null
        val profile = profileByPackage[packageName] ?: return null
        if (profile.supportLevel == BrowserSupportLevel.UNSUPPORTED) return null

        for (shortId in profile.urlBarViewIds) {
            val fullId = "$packageName:id/$shortId"
            val matches = runCatching { root.findAccessibilityNodeInfosByViewId(fullId) }.getOrNull().orEmpty()
            var found: NormalizedUrl? = null
            for (node in matches) {
                if (found == null) {
                    val snapshot = node.toSnapshot()
                    val clsLower = snapshot.className?.lowercase(Locale.US).orEmpty()
                    val allowedClass = EXCLUDED_CLASS_FRAGMENTS.none { clsLower.contains(it) }
                    if (!snapshot.isPassword && allowedClass) {
                        val raw = snapshot.text?.takeIf { it.isNotBlank() }
                            ?: snapshot.contentDescription?.takeIf { it.isNotBlank() }
                        found = DomainMatcher.extractHttpUrl(raw)
                    }
                }
                recycleCompat(node)
            }
            if (found != null) return found
        }
        return null
    }

    private fun shallowSearchAddressBar(
        root: AccessibilityNodeInfo,
        maxDepth: Int,
        maxNodes: Int
    ): BrowserUrlExtractionResult.Found? {
        data class Entry(val node: AccessibilityNodeInfo, val depth: Int, val ownsNode: Boolean)
        val queue = ArrayDeque<Entry>()
        queue.add(Entry(root, 0, ownsNode = false))
        var visited = 0

        try {
            while (queue.isNotEmpty() && visited < maxNodes) {
                val (current, depth, owns) = queue.removeFirst()
                visited++
                try {
                    val clsLower = current.className?.toString()?.lowercase(Locale.US).orEmpty()
                    if (clsLower.contains("webview") || clsLower.contains("geckoview")) {
                        // Never descend into web page content!
                        continue
                    }

                    val snapshot = current.toSnapshot()
                    if (isEligibleUrlNode(snapshot)) {
                        val resIdLower = snapshot.viewIdResourceName?.lowercase(Locale.US).orEmpty()
                        if (GENERIC_ADDRESS_BAR_HINTS.any { resIdLower.contains(it) }) {
                            val raw = snapshot.text?.takeIf { it.isNotBlank() }
                            val parsed = DomainMatcher.extractHttpUrl(raw)
                            if (parsed != null && raw != null) {
                                return BrowserUrlExtractionResult.Found(parsed, raw, snapshot.viewIdResourceName)
                            }
                        }
                    }

                    if (depth < maxDepth) {
                        val count = current.childCount
                        for (i in 0 until count) {
                            if (visited + queue.size >= maxNodes) break
                            val child = current.getChild(i) ?: continue
                            queue.add(Entry(child, depth + 1, ownsNode = true))
                        }
                    }
                } finally {
                    if (owns) recycleCompat(current)
                }
            }
        } finally {
            while (queue.isNotEmpty()) {
                val entry = queue.removeFirst()
                if (entry.ownsNode) recycleCompat(entry.node)
            }
        }
        return null
    }

    private fun isEligibleUrlNode(node: BrowserNodeSnapshot): Boolean {
        if (!node.isVisibleToUser || node.isPassword) return false
        val clsLower = node.className?.lowercase(Locale.US).orEmpty()
        if (EXCLUDED_CLASS_FRAGMENTS.any { clsLower.contains(it) }) return false
        return true
    }

    private fun AccessibilityNodeInfo.toSnapshot(): BrowserNodeSnapshot {
        return BrowserNodeSnapshot(
            viewIdResourceName = viewIdResourceName,
            className = className?.toString(),
            text = text?.toString(),
            contentDescription = contentDescription?.toString(),
            isPassword = isPassword,
            isEditable = isEditable,
            isVisibleToUser = isVisibleToUser
        )
    }

    @Suppress("DEPRECATION")
    private fun recycleCompat(node: AccessibilityNodeInfo) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            runCatching { node.recycle() }
        }
    }
}
