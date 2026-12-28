package com.jwxt.express.webview

import android.webkit.JavascriptInterface
import com.jwxt.express.core.AutoLoginBridgeHost

/**
 * Exposes the synchronous [AutoLoginBridgeHost] contract to WebView JavaScript
 * under [JS_INTERFACE_NAME] (`window.AndroidAutoLogin`).
 *
 * Every method catches unexpected exceptions so native bridge faults never crash
 * the host app or break target campus portal pages.
 */
class AutoLoginJsBridge(
    private val host: AutoLoginBridgeHost
) {
    @JavascriptInterface
    fun getStateJson(): String {
        return try {
            host.getStateJson()
        } catch (_: Throwable) {
            FALLBACK_STATE_JSON
        }
    }

    @JavascriptInterface
    fun claimStep(expectedStep: Int): Boolean {
        return try {
            host.claimStep(expectedStep)
        } catch (_: Throwable) {
            false
        }
    }

    @JavascriptInterface
    fun getRemainingDebounceMs(): Long {
        return try {
            host.getRemainingDebounceMs().coerceAtLeast(0L)
        } catch (_: Throwable) {
            0L
        }
    }

    @JavascriptInterface
    fun reportPageSettled(hasVisiblePasswordInput: Boolean) {
        try {
            host.reportPageSettled(hasVisiblePasswordInput)
        } catch (_: Throwable) {
            // Swallow to avoid propagating bridge errors back into JS.
        }
    }

    @JavascriptInterface
    fun claimAutoEnter(): Boolean {
        return try {
            host.claimAutoEnter()
        } catch (_: Throwable) {
            false
        }
    }

    @JavascriptInterface
    fun reportPopupDismissed() {
        try {
            host.reportPopupDismissed()
        } catch (_: Throwable) {
            // Swallow to avoid propagating bridge errors back into JS.
        }
    }

    companion object {
        const val JS_INTERFACE_NAME = "AndroidAutoLogin"
        private const val FALLBACK_STATE_JSON =
            """{"active":false,"currentStep":0,"totalSteps":0,"retryDelayMs":0,"autoEnterTarget":"","autoEnterPending":false,"autoDismissPopups":true,"group":null}"""
    }
}
