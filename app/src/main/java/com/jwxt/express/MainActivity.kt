package com.jwxt.express

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.net.http.SslError
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.WindowCompat
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import com.jwxt.express.core.AutoLoginCoordinator
import com.jwxt.express.core.SslErrorFormatter
import com.jwxt.express.core.WebViewUserAgentSanitizer
import com.jwxt.express.data.AppConfig
import com.jwxt.express.data.ConfigRepository
import com.jwxt.express.ui.main.DiagnosticsBottomSheet
import com.jwxt.express.ui.main.JsDialogHost
import com.jwxt.express.ui.main.MainScreenUiState
import com.jwxt.express.ui.main.MainTestTags
import com.jwxt.express.ui.main.MainTopBar
import com.jwxt.express.ui.main.SslErrorConfirmDialog
import com.jwxt.express.ui.main.SslErrorDialogState
import com.jwxt.express.ui.main.UnconfiguredEmptyState
import com.jwxt.express.ui.main.WebLoadError
import com.jwxt.express.ui.main.WebLoadErrorState
import com.jwxt.express.ui.theme.JwxtExpressTheme
import com.jwxt.express.webview.AutoLoginJsBridge
import com.jwxt.express.webview.AutoLoginScriptLoader
import com.jwxt.express.webview.JsDialogRequest
import com.jwxt.express.webview.JwxtWebChromeClient
import com.jwxt.express.webview.JwxtWebViewClient
import kotlinx.coroutines.launch
import java.util.Locale

class MainActivity : ComponentActivity() {

    private lateinit var configRepository: ConfigRepository
    private lateinit var coordinator: AutoLoginCoordinator

    private val snackbarHostState = SnackbarHostState()

    private var currentConfig by mutableStateOf(AppConfig())
    private var currentUrl by mutableStateOf("")
    private var pageTitle by mutableStateOf("")
    private var activeUserAgent by mutableStateOf("")
    private var loadProgress by mutableIntStateOf(0)
    private var isLoading by mutableStateOf(false)
    private var canGoBack by mutableStateOf(false)
    private var loadError by mutableStateOf<WebLoadError?>(null)
    private var showDiagnostics by mutableStateOf(false)
    private var hasCommittedPage by mutableStateOf(false)
    private var hasLaunchedInitialSettings = false

    private var pendingLoadUrl: String? = null
    private var rendererTerminated by mutableStateOf(false)
    private var webViewGeneration by mutableIntStateOf(0)
    private var webViewInstance: WebView? = null
    private var webViewClient: JwxtWebViewClient? = null
    private var webChromeClient: JwxtWebChromeClient? = null

    private data class SslPendingEntry(
        val state: SslErrorDialogState,
        val handlers: MutableList<SslErrorHandler>,
    )

    private val pendingSslEntries = LinkedHashMap<String, SslPendingEntry>()
    private var activeSslDialog by mutableStateOf<SslErrorDialogState?>(null)
    private val pendingJsDialogs = mutableStateListOf<JsDialogRequest>()

    private val settingsLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val cookiesCleared = result.data?.getBooleanExtra(SettingsActivity.EXTRA_COOKIES_CLEARED, false) == true
        val shouldReload = result.data?.getBooleanExtra(SettingsActivity.EXTRA_SHOULD_RELOAD, false) == true
        if (result.resultCode == Activity.RESULT_OK || cookiesCleared) {
            handleSettingsReturned(shouldReload = shouldReload || cookiesCleared, cookiesCleared = cookiesCleared)
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyEdgeToEdgeSystemBars()

        if (BuildConfig.DEBUG) {
            WebView.setWebContentsDebuggingEnabled(true)
        }

        hasLaunchedInitialSettings = savedInstanceState?.getBoolean(KEY_LAUNCHED_INITIAL_SETTINGS, false) == true
        configRepository = ConfigRepository(this)
        val initialConfig = configRepository.load()
        currentConfig = initialConfig
        coordinator = AutoLoginCoordinator(initialConfig)

        if (initialConfig.isConfigured()) {
            pendingLoadUrl = initialConfig.entryUrl
        } else if (!hasLaunchedInitialSettings) {
            hasLaunchedInitialSettings = true
            openSettings(firstLaunch = true)
        }

        setContent {
            JwxtExpressTheme {
                val status by coordinator.status.collectAsState()
                val steps by coordinator.steps.collectAsState()
                val popupDismissCount by coordinator.popupDismissCount.collectAsState()
                val autoEnterPending by coordinator.autoEnterPending.collectAsState()
                val autoEnterClaimed by coordinator.autoEnterClaimed.collectAsState()

                BackHandler(enabled = currentConfig.isConfigured() && canGoBack) {
                    webViewInstance?.goBack()
                }

                val uiState = MainScreenUiState(
                    isConfigured = currentConfig.isConfigured(),
                    entryUrl = currentConfig.entryUrl,
                    currentUrl = currentUrl,
                    pageTitle = pageTitle,
                    userAgent = activeUserAgent,
                    progress = loadProgress,
                    isLoading = isLoading,
                    canGoBack = canGoBack,
                    status = status,
                    steps = steps,
                    loadError = loadError,
                    showDiagnostics = showDiagnostics,
                    autoEnterTarget = currentConfig.autoEnterTarget,
                    autoEnterPending = autoEnterPending,
                    autoEnterClaimed = autoEnterClaimed,
                    popupDismissCount = popupDismissCount,
                )

                Scaffold(
                    modifier = Modifier
                        .fillMaxSize()
                        .semantics { testTagsAsResourceId = true },
                    containerColor = MaterialTheme.colorScheme.surface,
                    snackbarHost = {
                        SnackbarHost(
                            hostState = snackbarHostState,
                            modifier = Modifier.imePadding(),
                        )
                    },
                    topBar = {
                        MainTopBar(
                            status = uiState.status,
                            progress = uiState.progress,
                            isLoading = uiState.isLoading,
                            canGoBack = uiState.canGoBack,
                            isConfigured = uiState.isConfigured,
                            onBackClick = { webViewInstance?.goBack() },
                            onRefreshOrStopClick = ::handleRefreshOrStop,
                            onStatusPillClick = { showDiagnostics = true },
                            onRerunClick = ::handleManualRerun,
                            onSettingsClick = { openSettings(firstLaunch = false) },
                        )
                    },
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .consumeWindowInsets(innerPadding)
                            .imePadding(),
                    ) {
                        if (!uiState.isConfigured) {
                            UnconfiguredEmptyState(
                                onConfigureClick = { openSettings(firstLaunch = !hasLaunchedInitialSettings) },
                            )
                        } else {
                            Column(modifier = Modifier.fillMaxSize()) {
                                Box(modifier = Modifier.fillMaxSize()) {
                                    if (!rendererTerminated) {
                                        key(webViewGeneration) {
                                            AndroidView(
                                                factory = { ctx ->
                                                    createConfiguredWebView(ctx).also { created ->
                                                        webViewInstance = created
                                                        val initialUrl = pendingLoadUrl ?: currentConfig.entryUrl
                                                        pendingLoadUrl = null
                                                        if (AppConfig.isAllowedWebUrl(initialUrl)) {
                                                            created.loadUrl(initialUrl)
                                                        }
                                                    }
                                                },
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .semantics { testTag = MainTestTags.WEBVIEW_CONTAINER },
                                            )
                                        }
                                    }

                                    uiState.loadError?.let { error ->
                                        WebLoadErrorState(
                                            error = error,
                                            onRetryClick = ::retryCurrentOrEntry,
                                            onOpenSettingsClick = { openSettings(firstLaunch = false) },
                                        )
                                    }
                                }
                            }

                            LaunchedEffect(pendingLoadUrl, webViewInstance, rendererTerminated) {
                                if (rendererTerminated) return@LaunchedEffect
                                val targetUrl = pendingLoadUrl ?: return@LaunchedEffect
                                val webView = webViewInstance ?: return@LaunchedEffect
                                pendingLoadUrl = null
                                if (AppConfig.isAllowedWebUrl(targetUrl)) {
                                    webViewClient?.resetErrorState()
                                    loadError = null
                                    webView.loadUrl(targetUrl)
                                }
                            }
                        }
                    }
                }

                if (uiState.showDiagnostics) {
                    DiagnosticsBottomSheet(
                        uiState = uiState,
                        onDismiss = { showDiagnostics = false },
                        onCopyUrl = ::copyUrlToClipboard,
                        onRerun = {
                            showDiagnostics = false
                            handleManualRerun()
                        },
                        onOpenSettings = {
                            showDiagnostics = false
                            openSettings(firstLaunch = false)
                        },
                    )
                }

                activeSslDialog?.let { sslState ->
                    SslErrorConfirmDialog(
                        state = sslState,
                        onCancel = { resolveActiveSslDialog(proceed = false) },
                        onProceed = { resolveActiveSslDialog(proceed = true) },
                    )
                }

                pendingJsDialogs.firstOrNull()?.let { dialogRequest ->
                    JsDialogHost(
                        request = dialogRequest,
                        onDismiss = { pendingJsDialogs.remove(dialogRequest) },
                    )
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_LAUNCHED_INITIAL_SETTINGS, hasLaunchedInitialSettings)
    }

    override fun onResume() {
        super.onResume()
        syncSystemBarIcons()
    }

    override fun onPause() {
        super.onPause()
        runCatching { CookieManager.getInstance().flush() }
    }

    private fun applyEdgeToEdgeSystemBars() {
        val isDarkTheme = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val barStyle = if (isDarkTheme) {
            SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        } else {
            SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        }
        enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
        syncSystemBarIcons(isDarkTheme)
    }

    private fun syncSystemBarIcons(
        isDarkTheme: Boolean = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES,
    ) {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !isDarkTheme
            isAppearanceLightNavigationBars = !isDarkTheme
        }
    }

    override fun onStop() {
        super.onStop()
        runCatching { CookieManager.getInstance().flush() }
    }

    override fun onDestroy() {
        cancelAllSslHandlers()
        webChromeClient?.cancelAllPending()
        pendingJsDialogs.clear()
        destroyWebView()
        super.onDestroy()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createConfiguredWebView(context: Context): WebView {
        val client = JwxtWebViewClient(
            onPageStarted = { url ->
                currentUrl = url
                isLoading = true
                if (loadProgress == 100) loadProgress = 5
            },
            onPageFinished = { url, isErrorPage ->
                if (url.isNotBlank() && url != "about:blank") {
                    currentUrl = url
                }
                isLoading = false
                loadProgress = 100
                if (!isErrorPage && AppConfig.isAllowedWebUrl(url)) {
                    hasCommittedPage = true
                }
            },
            onPageCommitVisible = { url ->
                if (AppConfig.isAllowedWebUrl(url)) {
                    hasCommittedPage = true
                }
            },
            onHistoryChanged = { backAvailable ->
                canGoBack = backAvailable
            },
            onLoadError = { error ->
                loadError = error
                if (error != null) {
                    isLoading = false
                    loadProgress = 0
                }
            },
            onSslError = { error, handler ->
                enqueueSslError(error, handler)
            },
            onExternalScheme = { url ->
                showSnackbar("已阻止外部跳转：$url")
            },
            onRenderProcessGone = ::handleRenderProcessGone,
        )
        webViewClient = client

        val chromeClient = JwxtWebChromeClient(
            onProgressChanged = { newProgress ->
                loadProgress = newProgress
                isLoading = newProgress in 1..99
            },
            onTitleChanged = { title ->
                pageTitle = title
            },
            onJsDialog = { request ->
                pendingJsDialogs.add(request)
            },
            onNewWindowUrl = { targetUrl ->
                loadUrlOrRecreateWebView(targetUrl)
            },
        )
        webChromeClient = chromeClient

        return WebView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )

            settings.apply {
                // Campus portals and assets/autologin.js require JavaScript execution.
                javaScriptEnabled = true
                domStorageEnabled = true
                @Suppress("DEPRECATION")
                databaseEnabled = true
                useWideViewPort = true
                loadWithOverviewMode = true
                builtInZoomControls = true
                displayZoomControls = false
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                javaScriptCanOpenWindowsAutomatically = true
                setSupportMultipleWindows(true)

                val sanitizedUa = WebViewUserAgentSanitizer.sanitize(userAgentString)
                userAgentString = sanitizedUa
                activeUserAgent = sanitizedUa
            }

            val createdWebView = this
            CookieManager.getInstance().apply {
                setAcceptCookie(true)
                setAcceptThirdPartyCookies(createdWebView, true)
            }

            addJavascriptInterface(AutoLoginJsBridge(coordinator), AutoLoginJsBridge.JS_INTERFACE_NAME)
            webViewClient = client
            webChromeClient = chromeClient
        }
    }

    private fun handleSettingsReturned(shouldReload: Boolean, cookiesCleared: Boolean) {
        val updatedConfig = configRepository.load()
        currentConfig = updatedConfig
        coordinator.configure(updatedConfig)

        if (!updatedConfig.isConfigured()) {
            cancelAllSslHandlers()
            loadError = null
            currentUrl = ""
            pageTitle = ""
            hasCommittedPage = false
            destroyWebView()
            return
        }

        if (shouldReload) {
            cancelAllSslHandlers()
            hasCommittedPage = false
            loadUrlOrRecreateWebView(updatedConfig.entryUrl)
            if (cookiesCleared) {
                showSnackbar("已清除 Cookie 并重新加载入口")
            }
        }
    }

    private fun handleRefreshOrStop() {
        val webView = webViewInstance
        if (webView == null || rendererTerminated) {
            retryCurrentOrEntry()
            return
        }
        if (isLoading) {
            webView.stopLoading()
            isLoading = false
            loadProgress = 0
        } else {
            webViewClient?.resetErrorState()
            loadError = null
            if (AppConfig.isAllowedWebUrl(currentUrl)) {
                webView.reload()
            } else if (AppConfig.isAllowedWebUrl(currentConfig.entryUrl)) {
                webView.loadUrl(currentConfig.entryUrl)
            }
        }
    }

    private fun handleManualRerun() {
        if (!currentConfig.isConfigured()) {
            showSnackbar("请先配置教务入口和密码组")
            openSettings(firstLaunch = false)
            return
        }

        coordinator.onManualRerun()
        val webView = webViewInstance
        val urlOnView = webView?.url.orEmpty()
        if (webView == null || rendererTerminated || loadError != null || !AppConfig.isAllowedWebUrl(urlOnView)) {
            loadUrlOrRecreateWebView(currentConfig.entryUrl)
        } else {
            AutoLoginScriptLoader.rerunOnCurrentPage(webView, this)
        }
        showSnackbar("已重新触发自动登录")
    }

    private fun retryCurrentOrEntry() {
        val target = when {
            AppConfig.isAllowedWebUrl(loadError?.url) -> loadError!!.url
            AppConfig.isAllowedWebUrl(currentUrl) -> currentUrl
            else -> currentConfig.entryUrl
        }
        if (!AppConfig.isAllowedWebUrl(target)) {
            openSettings(firstLaunch = false)
            return
        }
        loadUrlOrRecreateWebView(target)
    }

    private fun loadUrlOrRecreateWebView(targetUrl: String) {
        webViewClient?.resetErrorState()
        loadError = null
        val existingWebView = webViewInstance
        if (existingWebView != null && !rendererTerminated) {
            existingWebView.loadUrl(targetUrl)
        } else {
            pendingLoadUrl = targetUrl
            rendererTerminated = false
            webViewGeneration += 1
        }
    }

    private fun handleRenderProcessGone(didCrash: Boolean) {
        cancelAllSslHandlers()
        webChromeClient?.cancelAllPending()
        pendingJsDialogs.clear()
        val lastUrl = currentUrl.ifBlank { currentConfig.entryUrl }
        destroyWebView()
        rendererTerminated = true
        isLoading = false
        loadProgress = 0
        canGoBack = false
        hasCommittedPage = false
        if (!isFinishing && !isDestroyed) {
            loadError = WebLoadError(
                url = lastUrl,
                errorCode = -1,
                description = if (didCrash) {
                    "网页渲染进程已崩溃，请点击重试"
                } else {
                    "网页渲染进程被系统回收，请点击重试"
                },
            )
        }
    }

    private fun enqueueSslError(error: SslError, handler: SslErrorHandler) {
        val rawUrl = error.url.orEmpty()
        val host = runCatching { Uri.parse(rawUrl).host?.lowercase(Locale.ROOT) }
            .getOrNull()
            .orEmpty()
            .ifBlank { rawUrl.ifBlank { "未知主机" } }

        val existing = pendingSslEntries[host]
        if (existing != null) {
            existing.handlers.add(handler)
            return
        }

        val state = SslErrorDialogState(
            host = host,
            url = rawUrl,
            primaryErrorCode = error.primaryError,
            errorDescription = SslErrorFormatter.formatPrimaryError(error.primaryError),
        )
        pendingSslEntries[host] = SslPendingEntry(
            state = state,
            handlers = mutableListOf(handler),
        )
        if (activeSslDialog == null) {
            activeSslDialog = state
        }
    }

    private fun resolveActiveSslDialog(proceed: Boolean) {
        val current = activeSslDialog ?: return
        val entry = pendingSslEntries.remove(current.host)
        if (entry != null) {
            entry.handlers.forEach { handler ->
                runCatching {
                    if (proceed) handler.proceed() else handler.cancel()
                }
            }
            if (!proceed && !hasCommittedPage && loadError == null) {
                loadError = WebLoadError(
                    url = entry.state.url.ifBlank { currentConfig.entryUrl },
                    errorCode = entry.state.primaryErrorCode,
                    description = "已取消访问存在证书风险的站点（${entry.state.errorDescription}）",
                )
                isLoading = false
                loadProgress = 0
            } else if (!proceed) {
                showSnackbar("已取消访问 ${entry.state.host}")
            }
        }
        activeSslDialog = pendingSslEntries.values.firstOrNull()?.state
    }

    private fun cancelAllSslHandlers() {
        val entries = pendingSslEntries.values.toList()
        pendingSslEntries.clear()
        activeSslDialog = null
        entries.forEach { entry ->
            entry.handlers.forEach { handler ->
                runCatching { handler.cancel() }
            }
        }
    }

    private fun destroyWebView() {
        val webView = webViewInstance ?: return
        webViewInstance = null
        webViewClient = null
        webChromeClient = null
        runCatching {
            webView.stopLoading()
            webView.removeJavascriptInterface(AutoLoginJsBridge.JS_INTERFACE_NAME)
            (webView.parent as? ViewGroup)?.removeView(webView)
            webView.destroy()
        }
    }

    private fun openSettings(firstLaunch: Boolean) {
        val intent = Intent(this, SettingsActivity::class.java).apply {
            putExtra(SettingsActivity.EXTRA_FIRST_LAUNCH, firstLaunch)
        }
        settingsLauncher.launch(intent)
    }

    private fun copyUrlToClipboard(url: String) {
        val manager = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        manager?.setPrimaryClip(ClipData.newPlainText("教务页面网址", url))
        showSnackbar("已复制当前网址")
    }

    private fun showSnackbar(message: String) {
        lifecycleScope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(
                message = message,
                duration = SnackbarDuration.Short,
            )
        }
    }

    companion object {
        private const val KEY_LAUNCHED_INITIAL_SETTINGS = "launched_initial_settings"
    }
}
