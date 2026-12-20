package com.example.data

import java.util.Locale

data class PredefinedWebsiteSuggestion(
    val domain: String,
    val displayName: String,
    val categoryHint: String
)

data class NormalizedUrl(
    val scheme: String,
    val host: String,
    val matchHost: String,
    val port: Int? = null,
    val path: String = "",
    val canonicalUrl: String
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

    private const val MAX_URL_LENGTH = 2048
    private val IPV4_REGEX = Regex("""^\d{1,3}(\.\d{1,3}){3}$""")
    private val HOST_LABEL_REGEX = Regex("""^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?$""")
    private val PORT_DIGITS_REGEX = Regex("""^\d{1,5}$""")
    private val SCHEME_PREFIX_REGEX = Regex("""^([a-z][a-z0-9+.-]*):(.*)$""")
    private val ALLOWED_SCHEMES = setOf("http", "https")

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
     * Strictly parses a browser address-bar string into a [NormalizedUrl].
     *
     * Supports:
     * - Full `http://` and `https://` URLs
     * - Scheme-less address-bar hostnames/paths displayed by mobile browsers (e.g. `m.youtube.com/shorts/123`)
     * - Uppercase/mixed-case domains, trailing DNS dots, ports (1..65535), and authority `user@host`
     * - YouTube-style `@handle` paths without confusing them for authority userinfo
     *
     * Rejects:
     * - Unsupported schemes (`ftp://`, `javascript:`, `data:`, `file:`, `chrome://`, `about:`, `intent://`, `content://`, `mailto:`)
     * - Search queries containing whitespace or control characters
     * - Single-label hosts, malformed labels, numeric TLDs, 1-char TLDs, IPv4 and IPv6 literals
     * - Invalid ports or blank/oversized strings
     */
    fun extractHttpUrl(rawText: String?): NormalizedUrl? {
        if (rawText == null) return null
        val trimmed = rawText.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_URL_LENGTH) return null
        if (trimmed.any { it.isWhitespace() || it.isISOControl() }) return null

        val lower = trimmed.lowercase(Locale.US)
        val scheme: String
        val withoutScheme: String

        val schemeSepIdx = lower.indexOf("://")
        if (schemeSepIdx >= 0) {
            val rawScheme = lower.substring(0, schemeSepIdx)
            if (rawScheme !in ALLOWED_SCHEMES) return null
            scheme = rawScheme
            withoutScheme = trimmed.substring(schemeSepIdx + 3)
            if (withoutScheme.isEmpty() || withoutScheme.startsWith('/')) return null
        } else {
            val firstCut = lower.indexOfFirst { it == '/' || it == '?' || it == '#' }
            val head = if (firstCut >= 0) lower.substring(0, firstCut) else lower
            val colonIdx = head.indexOf(':')
            if (colonIdx >= 0) {
                val beforeColon = head.substring(0, colonIdx)
                val afterColon = head.substring(colonIdx + 1)
                val isHostPort = beforeColon.contains('.') &&
                    PORT_DIGITS_REGEX.matches(afterColon) &&
                    (afterColon.toIntOrNull()?.let { it in 1..65535 } == true)
                if (!isHostPort) {
                    val schemeMatch = SCHEME_PREFIX_REGEX.matches(head)
                    if (schemeMatch) return null
                    return null
                }
            }
            scheme = "https"
            withoutScheme = trimmed
        }

        // Split authority from path/query/fragment BEFORE checking '@'
        val pathStart = withoutScheme.indexOfFirst { it == '/' || it == '?' || it == '#' }
        val authorityRaw = if (pathStart >= 0) withoutScheme.substring(0, pathStart) else withoutScheme
        val pathAndRest = if (pathStart >= 0) withoutScheme.substring(pathStart) else ""
        if (authorityRaw.isEmpty()) return null

        // Only keep path (drop query/fragment from canonical URL comparison/storage)
        val queryOrFragment = pathAndRest.indexOfFirst { it == '?' || it == '#' }
        val pathOnly = if (queryOrFragment >= 0) pathAndRest.substring(0, queryOrFragment) else pathAndRest

        // Strip optional userinfo@ strictly within authority
        val atIdx = authorityRaw.lastIndexOf('@')
        val hostPortRaw = if (atIdx >= 0) authorityRaw.substring(atIdx + 1) else authorityRaw
        if (hostPortRaw.isEmpty() || hostPortRaw.startsWith('[')) return null

        // Parse optional port
        val portColonIdx = hostPortRaw.indexOf(':')
        val hostRaw: String
        val port: Int?
        if (portColonIdx >= 0) {
            if (hostPortRaw.indexOf(':', portColonIdx + 1) >= 0) return null
            hostRaw = hostPortRaw.substring(0, portColonIdx)
            val portStr = hostPortRaw.substring(portColonIdx + 1)
            if (!PORT_DIGITS_REGEX.matches(portStr)) return null
            val parsedPort = portStr.toIntOrNull() ?: return null
            if (parsedPort !in 1..65535) return null
            port = parsedPort
        } else {
            hostRaw = hostPortRaw
            port = null
        }

        val host = hostRaw.lowercase(Locale.US).trimEnd('.')
        if (host.startsWith('.') || host.contains("..")) return null
        if (host.length !in 3..253) return null
        if (IPV4_REGEX.matches(host)) return null

        val labels = host.split('.')
        if (labels.size < 2) return null
        if (labels.any { !HOST_LABEL_REGEX.matches(it) }) return null
        val tld = labels.last()
        if (tld.length < 2 || tld.all { it.isDigit() }) return null

        val matchHost = if (host.startsWith("www.") && host.length > 4) {
            host.removePrefix("www.")
        } else {
            host
        }

        val portSuffix = if (port != null) ":$port" else ""
        val canonical = "$scheme://$host$portSuffix$pathOnly"

        return NormalizedUrl(
            scheme = scheme,
            host = host,
            matchHost = matchHost,
            port = port,
            path = pathOnly,
            canonicalUrl = canonical
        )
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

    /**
     * Matches a parsed [NormalizedUrl] strictly against its hostname — never its path, query, or fragment.
     * Leading `www.` is collapsed only via [NormalizedUrl.matchHost] so exact rules like `youtube.com`
     * still catch `www.youtube.com` without matching unrelated subdomains like `m.youtube.com`
     * when `includeSubdomains` is false.
     */
    fun matchesNormalizedUrl(url: NormalizedUrl, rule: BlockedDomainEntity): Boolean {
        if (!rule.isEnabled) return false
        if (matchesRule(url.host, rule.domain, rule.includeSubdomains)) return true
        return url.matchHost != url.host &&
            matchesRule(url.matchHost, rule.domain, rule.includeSubdomains)
    }

    fun findMatchingRule(
        queryHost: String,
        rules: List<BlockedDomainEntity>
    ): BlockedDomainEntity? {
        return rules.firstOrNull { rule ->
            rule.isEnabled && matchesRule(queryHost, rule.domain, rule.includeSubdomains)
        }
    }

    fun findMatchingRuleForUrl(
        url: NormalizedUrl,
        rules: List<BlockedDomainEntity>
    ): BlockedDomainEntity? {
        return rules.firstOrNull { rule -> matchesNormalizedUrl(url, rule) }
    }
}
