package com.jwxt.express.webview

import android.graphics.Bitmap
import android.os.Message
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import com.jwxt.express.data.AppConfig
import java.util.concurrent.atomic.AtomicBoolean

sealed interface JsDialogRequest {
    val message: String

    data class Alert(
        override val message: String,
        val onConfirm: () -> Unit,
    ) : JsDialogRequest

    data class Confirm(
        override val message: String,
        val onConfirm: () -> Unit,
        val onCancel: () -> Unit,
    ) : JsDialogRequest

    data class Prompt(
        override val message: String,
        val defaultValue: String,
        val onConfirm: (String) -> Unit,
        val onCancel: () -> Unit,
    ) : JsDialogRequest
}

/**
 * WebChromeClient bridging progress updates, page titles, and JS dialogs into Compose.
 * Tracks every pending [JsResult] so cancelling or destroying the WebView never leaves the
 * renderer thread blocked waiting for a callback.
 * Redirects `window.open()` / `target="_blank"` navigations into the main WebView.
 */
class JwxtWebChromeClient(
    private val onProgressChanged: (progress: Int) -> Unit,
    private val onTitleChanged: (title: String) -> Unit,
    private val onJsDialog: (request: JsDialogRequest) -> Unit,
    private val onNewWindowUrl: (url: String) -> Unit = {},
) : WebChromeClient() {

    private val pendingResults = linkedSetOf<PendingJsResult>()

    override fun onProgressChanged(view: WebView?, newProgress: Int) {
        onProgressChanged(newProgress.coerceIn(0, 100))
    }

    override fun onReceivedTitle(view: WebView?, title: String?) {
        onTitleChanged(title.orEmpty())
    }

    override fun onCreateWindow(
        view: WebView?,
        isDialog: Boolean,
        isUserGesture: Boolean,
        resultMsg: Message?,
    ): Boolean {
        val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
        val context = view?.context ?: return false
        val handled = AtomicBoolean(false)

        val tempWebView = WebView(context).apply {
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    childView: WebView?,
                    request: WebResourceRequest?,
                ): Boolean {
                    val targetUrl = request?.url?.toString().orEmpty()
                    dispatchOnce(childView, targetUrl)
                    return true
                }

                override fun onPageStarted(
                    childView: WebView?,
                    url: String?,
                    favicon: Bitmap?,
                ) {
                    val targetUrl = url.orEmpty()
                    dispatchOnce(childView, targetUrl)
                }

                private fun dispatchOnce(childView: WebView?, targetUrl: String) {
                    if (!handled.compareAndSet(false, true)) return
                    if (AppConfig.isAllowedWebUrl(targetUrl)) {
                        onNewWindowUrl(targetUrl)
                    }
                    runCatching {
                        childView?.stopLoading()
                        childView?.destroy()
                    }
                }
            }
        }

        transport.webView = tempWebView
        resultMsg.sendToTarget()
        return true
    }

    override fun onJsAlert(
        view: WebView?,
        url: String?,
        message: String?,
        result: JsResult?,
    ): Boolean {
        if (result == null) return false
        val pending = register(result)
        onJsDialog(
            JsDialogRequest.Alert(
                message = message.orEmpty(),
                onConfirm = { pending.confirm() },
            ),
        )
        return true
    }

    override fun onJsConfirm(
        view: WebView?,
        url: String?,
        message: String?,
        result: JsResult?,
    ): Boolean {
        if (result == null) return false
        val pending = register(result)
        onJsDialog(
            JsDialogRequest.Confirm(
                message = message.orEmpty(),
                onConfirm = { pending.confirm() },
                onCancel = { pending.cancel() },
            ),
        )
        return true
    }

    override fun onJsPrompt(
        view: WebView?,
        url: String?,
        message: String?,
        defaultValue: String?,
        result: JsPromptResult?,
    ): Boolean {
        if (result == null) return false
        val pending = register(result)
        onJsDialog(
            JsDialogRequest.Prompt(
                message = message.orEmpty(),
                defaultValue = defaultValue.orEmpty(),
                onConfirm = { value -> pending.confirmPrompt(value) },
                onCancel = { pending.cancel() },
            ),
        )
        return true
    }

    /**
     * Cancels all unresolved JS dialogs so teardown cannot freeze the WebView JS thread.
     */
    fun cancelAllPending() {
        val snapshot = synchronized(pendingResults) {
            val copy = pendingResults.toList()
            pendingResults.clear()
            copy
        }
        snapshot.forEach { it.cancelWithoutRemoval() }
    }

    private fun register(result: JsResult): PendingJsResult {
        val entry = PendingJsResult(result) { target ->
            synchronized(pendingResults) {
                pendingResults.remove(target)
            }
        }
        synchronized(pendingResults) {
            pendingResults.add(entry)
        }
        return entry
    }

    private class PendingJsResult(
        private val result: JsResult,
        private val onResolved: (PendingJsResult) -> Unit,
    ) {
        private val resolved = AtomicBoolean(false)

        fun confirm() {
            if (!resolved.compareAndSet(false, true)) return
            runCatching { result.confirm() }
            onResolved(this)
        }

        fun confirmPrompt(value: String) {
            if (!resolved.compareAndSet(false, true)) return
            runCatching {
                if (result is JsPromptResult) {
                    result.confirm(value)
                } else {
                    result.confirm()
                }
            }
            onResolved(this)
        }

        fun cancel() {
            if (!resolved.compareAndSet(false, true)) return
            runCatching { result.cancel() }
            onResolved(this)
        }

        fun cancelWithoutRemoval() {
            if (!resolved.compareAndSet(false, true)) return
            runCatching { result.cancel() }
        }
    }
}
