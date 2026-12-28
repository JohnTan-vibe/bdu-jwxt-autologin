package com.jwxt.express.webview

import android.content.Context
import android.webkit.WebView

/**
 * Loads and caches `assets/autologin.js` and provides safe injection helpers for [WebView].
 */
object AutoLoginScriptLoader {
    const val ASSET_PATH = "autologin.js"

    @Volatile
    private var cachedScript: String? = null

    fun load(context: Context): String {
        cachedScript?.let { return it }
        synchronized(this) {
            cachedScript?.let { return it }
            val loaded = context.applicationContext.assets.open(ASSET_PATH).bufferedReader(Charsets.UTF_8).use {
                it.readText()
            }
            cachedScript = loaded
            return loaded
        }
    }

    fun wrapForInjection(context: Context): String = wrapForInjection(load(context))

    fun wrapForInjection(rawScript: String): String {
        return """
            (function() {
              try {
                $rawScript
              } catch (e) {
                if (typeof console !== 'undefined' && console.warn) {
                  console.warn('[JwxtAutoLogin] injection error', e);
                }
              }
            })();
        """.trimIndent()
    }

    fun inject(webView: WebView, context: Context) {
        webView.evaluateJavascript(wrapForInjection(context), null)
    }

    fun rerunOnCurrentPage(webView: WebView, context: Context) {
        val raw = load(context)
        val script = wrapForInjection(
            """
            if (typeof window.__jwxtAutoLoginResetAndRun === 'function') {
              window.__jwxtAutoLoginResetAndRun();
            } else {
              $raw
            }
            """.trimIndent()
        )
        webView.evaluateJavascript(script, null)
    }
}
