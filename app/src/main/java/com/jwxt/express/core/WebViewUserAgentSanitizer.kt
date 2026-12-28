package com.jwxt.express.core

/**
 * Strips the WebView marker token (`; wv` / `;wv`, case-insensitive) from User-Agent strings
 * so portals that discriminate against embedded WebViews render standard mobile/desktop views.
 */
object WebViewUserAgentSanitizer {
    private val WV_TOKEN_REGEX = Regex(";\\s*wv\\b", RegexOption.IGNORE_CASE)
    private val MULTI_SEMICOLON_REGEX = Regex("\\s*;\\s*;+")
    private val SPACE_BEFORE_CLOSE_PAREN_REGEX = Regex("\\s+\\)")
    private val MULTI_SPACE_REGEX = Regex(" {2,}")

    fun sanitize(userAgent: String?): String {
        if (userAgent.isNullOrBlank()) return ""
        return userAgent
            .replace(WV_TOKEN_REGEX, "")
            .replace(MULTI_SEMICOLON_REGEX, ";")
            .replace(SPACE_BEFORE_CLOSE_PAREN_REGEX, ")")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
    }
}
