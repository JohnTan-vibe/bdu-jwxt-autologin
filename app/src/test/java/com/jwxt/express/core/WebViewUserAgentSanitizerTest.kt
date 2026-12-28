package com.jwxt.express.core

import org.junit.Assert.assertEquals
import org.junit.Test

class WebViewUserAgentSanitizerTest {

    @Test
    fun stripsStandardWebViewToken() {
        val raw = "Mozilla/5.0 (Linux; Android 14; Pixel 8 Build/AP1A.240305.019.A1; wv) " +
            "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/123.0.6312.40 Mobile Safari/537.36"
        val expected = "Mozilla/5.0 (Linux; Android 14; Pixel 8 Build/AP1A.240305.019.A1) " +
            "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/123.0.6312.40 Mobile Safari/537.36"
        assertEquals(expected, WebViewUserAgentSanitizer.sanitize(raw))
    }

    @Test
    fun stripsCompactAndUppercaseVariants() {
        assertEquals(
            "Mozilla/5.0 (Linux; Android 13; SM-G9910) AppleWebKit/537.36",
            WebViewUserAgentSanitizer.sanitize("Mozilla/5.0 (Linux; Android 13; SM-G9910;wv) AppleWebKit/537.36"),
        )
        assertEquals(
            "Mozilla/5.0 (Linux; Android 13; SM-G9910) AppleWebKit/537.36",
            WebViewUserAgentSanitizer.sanitize("Mozilla/5.0 (Linux; Android 13; SM-G9910; WV) AppleWebKit/537.36"),
        )
        assertEquals(
            "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36",
            WebViewUserAgentSanitizer.sanitize("Mozilla/5.0 (Linux; Android 13; wv; Mobile) AppleWebKit/537.36"),
        )
        assertEquals(
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36",
            WebViewUserAgentSanitizer.sanitize("Mozilla/5.0 (Linux; Android 13; wv ) AppleWebKit/537.36"),
        )
    }

    @Test
    fun preservesAlreadySanitizedAndNonMarkerSubstrings() {
        val clean = "Mozilla/5.0 (Linux; Android 14; Pixel 8; awv; wvtest) Chrome/123.0.0.0 Mobile Safari/537.36"
        assertEquals(clean, WebViewUserAgentSanitizer.sanitize(clean))
    }

    @Test
    fun handlesNullAndBlank() {
        assertEquals("", WebViewUserAgentSanitizer.sanitize(null))
        assertEquals("", WebViewUserAgentSanitizer.sanitize(""))
        assertEquals("", WebViewUserAgentSanitizer.sanitize("   "))
    }
}
