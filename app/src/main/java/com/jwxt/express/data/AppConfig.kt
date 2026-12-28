package com.jwxt.express.data

import java.net.URI
import java.util.Locale

/**
 * Root local-only configuration persisted on device.
 */
data class AppConfig(
    val entryUrl: String = "",
    val autoLoginEnabled: Boolean = true,
    val passwordGroups: List<PasswordGroup> = emptyList(),
    val autoEnterTarget: String = DEFAULT_AUTO_ENTER_TARGET,
    val autoDismissPopups: Boolean = true,
) {
    /**
     * Returns true when a valid web entry URL (`http`/`https`) and at least one password group exist.
     */
    fun isConfigured(): Boolean =
        entryUrl.isNotBlank() && isAllowedWebUrl(entryUrl) && passwordGroups.isNotEmpty()

    companion object {
        const val DEFAULT_AUTO_ENTER_TARGET = "新教务系统-师生端"
        private val SCHEME_PREFIX_REGEX = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*):(.*)$")
        private val ALLOWED_SCHEMES = setOf("http", "https")
        private val KNOWN_NON_WEB_SCHEMES = setOf(
            "javascript",
            "file",
            "content",
            "data",
            "about",
            "intent",
            "tel",
            "sms",
            "mailto",
            "blob",
            "ftp",
            "ws",
            "wss",
            "chrome",
            "market",
        )

        /**
         * Normalizes a user-supplied entry URL for WebView navigation.
         *
         * Behavior:
         * - Trims surrounding whitespace; `null` or blank input returns `""`.
         * - Rejects control characters and returns `null`.
         * - Preserves explicit `http://` and `https://` schemes (case-insensitive, lowercased output)
         *   provided the URL has a valid non-blank authority/host.
         * - Rejects explicit non-web schemes such as `javascript:`, `file:`, `content:`, `data:`,
         *   `about:`, `intent:`, `ftp:`, etc., returning `null`.
         * - Treats schemeless inputs (e.g. `jwxt.example.edu.cn/login`, `10.0.2.2:8080/portal`,
         *   `localhost:8080`) as `http://` campus portal URLs.
         * - Treats protocol-relative inputs (`//host/path`) as `http://host/path`.
         * - Returns `null` if the resulting URL is malformed.
         */
        fun normalizeEntryUrl(raw: String?): String? {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty()) return ""
            if (trimmed.any { it.isISOControl() }) return null

            val candidate = when {
                trimmed.startsWith("//") -> "http:$trimmed"
                else -> {
                    val match = SCHEME_PREFIX_REGEX.matchEntire(trimmed)
                    if (match != null) {
                        val scheme = match.groupValues[1].lowercase(Locale.ROOT)
                        val rest = match.groupValues[2]
                        when {
                            scheme in ALLOWED_SCHEMES -> {
                                if (!rest.startsWith("//")) return null
                                "$scheme:$rest"
                            }
                            scheme in KNOWN_NON_WEB_SCHEMES -> return null
                            looksLikeHostPort(trimmed, rest) -> "http://$trimmed"
                            else -> return null
                        }
                    } else {
                        "http://$trimmed"
                    }
                }
            }

            return validateHttpUrl(candidate)
        }

        /**
         * Returns true only for syntactically valid `http://` or `https://` URLs with a non-blank host.
         */
        fun isAllowedWebUrl(url: String?): Boolean {
            if (url.isNullOrBlank()) return false
            val trimmed = url.trim()
            if (trimmed.any { it.isISOControl() }) return false
            val lower = trimmed.lowercase(Locale.ROOT)
            if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
            return validateHttpUrl(trimmed) != null
        }

        private fun looksLikeHostPort(fullInput: String, afterColon: String): Boolean {
            if (afterColon.startsWith("//") || afterColon.isEmpty() || !afterColon[0].isDigit()) {
                return false
            }
            val authority = fullInput
                .substringBefore('/')
                .substringBefore('?')
                .substringBefore('#')
            val portString = authority.substringAfter(':', "")
            if (portString.isEmpty() || !portString.all { it.isDigit() }) {
                return false
            }
            val port = portString.toIntOrNull() ?: return false
            return port in 1..65535
        }

        private fun validateHttpUrl(url: String): String? {
            return try {
                val uri = URI(url)
                val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
                if (scheme !in ALLOWED_SCHEMES) return null
                val rawAuthority = uri.rawAuthority
                if (rawAuthority.isNullOrBlank() || rawAuthority.any { it.isWhitespace() }) {
                    return null
                }
                val host = uri.host
                if (host.isNullOrBlank()) {
                    // Fallback for intranet hostnames containing characters java.net.URI treats strictly (e.g. `_`).
                    val authorityNoUserInfo = rawAuthority.substringAfterLast('@')
                    val authorityHost = if (authorityNoUserInfo.startsWith('[')) {
                        if (!authorityNoUserInfo.contains(']')) return null
                        authorityNoUserInfo.substringBefore(']').removePrefix("[")
                    } else {
                        authorityNoUserInfo.substringBefore(':')
                    }
                    if (authorityHost.isBlank()) return null
                }
                url
            } catch (_: Exception) {
                null
            }
        }
    }
}
