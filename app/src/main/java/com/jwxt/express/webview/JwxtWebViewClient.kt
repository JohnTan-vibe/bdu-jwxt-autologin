package com.jwxt.express.webview

import android.graphics.Bitmap
import android.net.http.SslError
import android.os.Build
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import com.jwxt.express.data.AppConfig
import com.jwxt.express.ui.main.WebLoadError
import java.util.Locale

/**
 * WebViewClient tailored for multi-layer campus authentication flows:
 * - Flushes cookies and injects `assets/autologin.js` after successful main-frame loads.
 * - Reports main-frame transport errors without overwriting the recovery surface on follow-up callbacks.
 * - Blocks non-web schemes safely and delegates SSL errors to user confirmation.
 * - Recovers from renderer crashes/kills without terminating the host process.
 */
class JwxtWebViewClient(
    private val onPageStarted: (url: String) -> Unit,
    private val onPageFinished: (url: String, isErrorPage: Boolean) -> Unit,
    private val onPageCommitVisible: (url: String) -> Unit,
    private val onHistoryChanged: (canGoBack: Boolean) -> Unit,
    private val onLoadError: (error: WebLoadError?) -> Unit,
    private val onSslError: (error: SslError, handler: SslErrorHandler) -> Unit,
    private val onExternalScheme: (url: String) -> Unit,
    private val onRenderProcessGone: (didCrash: Boolean) -> Unit = {},
) : WebViewClient() {

    private var failedMainFrameUrl: String? = null

    fun resetErrorState() {
        failedMainFrameUrl = null
    }

    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
        val safeUrl = url.orEmpty()
        if (AppConfig.isAllowedWebUrl(safeUrl)) {
            failedMainFrameUrl = null
            onLoadError(null)
        }
        onHistoryChanged(view?.canGoBack() == true)
        onPageStarted(safeUrl)
    }

    override fun onPageCommitVisible(view: WebView?, url: String?) {
        onHistoryChanged(view?.canGoBack() == true)
        onPageCommitVisible(url.orEmpty())
    }

    override fun onPageFinished(view: WebView?, url: String?) {
        runCatching { CookieManager.getInstance().flush() }
        onHistoryChanged(view?.canGoBack() == true)

        val safeUrl = url.orEmpty()
        val isErrorPage = failedMainFrameUrl != null &&
            (safeUrl == failedMainFrameUrl || safeUrl == "about:blank" || safeUrl.isEmpty())

        if (!isErrorPage && view != null && AppConfig.isAllowedWebUrl(safeUrl)) {
            AutoLoginScriptLoader.inject(view, view.context)
        }
        onPageFinished(safeUrl, isErrorPage)
    }

    override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
        onHistoryChanged(view?.canGoBack() == true)
    }

    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
        val uri = request?.url ?: return true
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return true
        return when (scheme) {
            "http", "https" -> false
            "mailto", "tel", "sms" -> {
                onExternalScheme(uri.toString())
                true
            }
            else -> true
        }
    }

    override fun onReceivedError(
        view: WebView?,
        request: WebResourceRequest?,
        error: WebResourceError?,
    ) {
        if (request?.isForMainFrame != true) return
        val url = request.url?.toString().orEmpty()
        val code = error?.errorCode ?: ERROR_UNKNOWN
        val detail = formatMainFrameError(code, error?.description?.toString())
        failedMainFrameUrl = url
        onLoadError(
            WebLoadError(
                url = url,
                errorCode = code,
                description = detail,
            ),
        )
    }

    override fun onReceivedSslError(
        view: WebView?,
        handler: SslErrorHandler?,
        error: SslError?,
    ) {
        if (handler == null) return
        if (error == null) {
            handler.cancel()
            return
        }
        onSslError(error, handler)
    }

    override fun onRenderProcessGone(
        view: WebView?,
        detail: RenderProcessGoneDetail?,
    ): Boolean {
        val didCrash = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            detail?.didCrash() == true
        } else {
            false
        }
        onRenderProcessGone(didCrash)
        return true
    }

    private fun formatMainFrameError(errorCode: Int, rawDescription: String?): String {
        val mapped = when (errorCode) {
            ERROR_HOST_LOOKUP -> "无法解析服务器域名，请检查校园网或 VPN 连接状态"
            ERROR_CONNECT -> "无法连接到教务服务器，请确认网络或入口端口正确"
            ERROR_TIMEOUT -> "连接教务服务器超时，请稍后重试"
            ERROR_IO -> "网络读取中断，请检查当前网络稳定性"
            ERROR_BAD_URL -> "入口地址格式无效，请前往设置检查"
            ERROR_UNSUPPORTED_SCHEME -> "不支持的链接协议，仅允许 http 或 https"
            ERROR_FAILED_SSL_HANDSHAKE -> "HTTPS 安全握手失败，服务器证书或 TLS 配置异常"
            ERROR_TOO_MANY_REQUESTS -> "请求过于频繁，请稍后再试"
            else -> null
        }
        val cleanRaw = rawDescription?.trim().orEmpty()
        return when {
            mapped != null && cleanRaw.isNotEmpty() -> "$mapped（$cleanRaw）"
            mapped != null -> mapped
            cleanRaw.isNotEmpty() -> "页面加载失败（$cleanRaw）"
            else -> "页面加载失败，请检查网络连接或入口地址"
        }
    }
}
