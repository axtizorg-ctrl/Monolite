package com.example.data

import java.util.Locale

data class PredefinedWebsiteSuggestion(
    val domain: String,
    val displayName: String,
    val categoryHint: String
)

object DomainMatcher {

    val PREDEFINED_WEBSITES = listOf(
        PredefinedWebsiteSuggestion("youtube.com", "YouTube", "Video & Shorts"),
        PredefinedWebsiteSuggestion("instagram.com", "Instagram", "Reels & Social"),
        PredefinedWebsiteSuggestion("facebook.com", "Facebook", "Social Feed"),
        PredefinedWebsiteSuggestion("reddit.com", "Reddit", "Forums & Feeds"),
        PredefinedWebsiteSuggestion("x.com", "X (Twitter)", "Microblogging"),
        PredefinedWebsiteSuggestion("twitter.com", "Twitter (Legacy Domain)", "Microblogging"),
        PredefinedWebsiteSuggestion("tiktok.com", "TikTok", "Short Video"),
        PredefinedWebsiteSuggestion("pinterest.com", "Pinterest", "Visual Feed"),
        PredefinedWebsiteSuggestion("twitch.tv", "Twitch", "Livestreams")
    )

    private val IPV4_REGEX = Regex("""^\d{1,3}(\.\d{1,3}){3}$""")
    private val HOST_LABEL_REGEX = Regex("""^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?$""")

    /**
     * Normalizes user-entered URLs or hostnames (e.g. "https://WWW.YouTube.com/watch?v=123" -> "youtube.com",
     * or preserves meaningful subdomains like "m.youtube.com").
     * Returns null if malformed, empty, single-label, or an IP literal.
     */
    fun normalizeDomainInput(raw: String, stripLeadingWww: Boolean = true): String? {
        var cleaned = raw.trim().lowercase(Locale.US)
        if (cleaned.isEmpty()) return null

        // Strip scheme if supplied
        val schemeIdx = cleaned.indexOf("://")
        if (schemeIdx >= 0) {
            cleaned = cleaned.substring(schemeIdx + 3)
        }
        // Strip leading slashes first
        cleaned = cleaned.trimStart('/')
        // Strip path, query, fragment BEFORE checking '@' so URLs like youtube.com/@handle
        // or reddit.com/r/sub?ref=@evil.com do not treat path/query '@' as userinfo.
        val cutIdx = cleaned.indexOfFirst { it == '/' || it == '?' || it == '#' }
        if (cutIdx >= 0) {
            cleaned = cleaned.substring(0, cutIdx)
        }
        // Strip optional userinfo@ strictly within the authority segment
        val atIdx = cleaned.indexOf('@')
        if (atIdx >= 0) {
            cleaned = cleaned.substring(atIdx + 1)
        }
        // Strip port
        val colonIdx = cleaned.indexOf(':')
        if (colonIdx >= 0) {
            cleaned = cleaned.substring(0, colonIdx)
        }
        // Trim trailing dots (DNS root dot)
        cleaned = cleaned.trim('.')
        if (stripLeadingWww && cleaned.startsWith("www.") && cleaned.length > 4) {
            cleaned = cleaned.removePrefix("www.")
        }

        if (cleaned.length !in 3..253) return null
        if (IPV4_REGEX.matches(cleaned)) return null

        val labels = cleaned.split('.')
        if (labels.size < 2) return null
        if (labels.any { !HOST_LABEL_REGEX.matches(it) }) return null
        // TLD cannot be purely numeric
        if (labels.last().all { it.isDigit() }) return null

        return cleaned
    }

    /**
     * Exact vs subdomain-boundary matching:
     * - "youtube.com" matches "youtube.com"
     * - With includeSubdomains = true, matches "m.youtube.com", "www.youtube.com"
     * - NEVER false-matches "notyoutube.com" or "fakeyoutube.com"
     */
    fun matchesRule(
        queryHost: String,
        ruleDomain: String,
        includeSubdomains: Boolean
    ): Boolean {
        val host = queryHost.trim().trim('.').lowercase(Locale.US)
        val target = ruleDomain.trim().trim('.').lowercase(Locale.US)
        if (host.isEmpty() || target.isEmpty()) return false
        if (host == target) return true
        return includeSubdomains && host.endsWith(".$target")
    }

    fun findMatchingRule(
        queryHost: String,
        rules: List<BlockedDomainEntity>
    ): BlockedDomainEntity? {
        return rules.firstOrNull { rule ->
            rule.isEnabled && matchesRule(queryHost, rule.domain, rule.includeSubdomains)
        }
    }
}
