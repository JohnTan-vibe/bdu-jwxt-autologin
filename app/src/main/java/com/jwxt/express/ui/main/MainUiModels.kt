package com.jwxt.express.ui.main

import androidx.compose.runtime.Immutable
import com.jwxt.express.core.AutoLoginStatus
import com.jwxt.express.core.StepSnapshot

@Immutable
data class WebLoadError(
    val url: String,
    val errorCode: Int,
    val description: String,
)

@Immutable
data class SslErrorDialogState(
    val host: String,
    val url: String,
    val primaryErrorCode: Int,
    val errorDescription: String,
)

@Immutable
data class MainScreenUiState(
    val isConfigured: Boolean = false,
    val entryUrl: String = "",
    val currentUrl: String = "",
    val pageTitle: String = "",
    val userAgent: String = "",
    val progress: Int = 0,
    val isLoading: Boolean = false,
    val canGoBack: Boolean = false,
    val status: AutoLoginStatus = AutoLoginStatus.NeedsConfig,
    val steps: List<StepSnapshot> = emptyList(),
    val loadError: WebLoadError? = null,
    val showDiagnostics: Boolean = false,
    val autoEnterTarget: String = "",
    val autoEnterPending: Boolean = false,
    val autoEnterClaimed: Boolean = false,
    val popupDismissCount: Int = 0,
)

object MainTestTags {
    const val BTN_BACK = "btn_back"
    const val BTN_REFRESH = "btn_refresh"
    const val BTN_STATUS_PILL = "btn_status_pill"
    const val BTN_RERUN = "btn_rerun"
    const val BTN_SETTINGS = "btn_settings"
    const val WEBVIEW_CONTAINER = "webview_container"

    const val EMPTY_CONFIGURE_BTN = "empty_configure_btn"
    const val ERROR_RETRY_BTN = "error_retry_btn"
    const val ERROR_SETTINGS_BTN = "error_settings_btn"

    const val DIAGNOSTICS_SHEET = "diagnostics_sheet"
    const val BTN_COPY_URL = "btn_copy_url"
    const val BTN_DIAGNOSTICS_RERUN = "btn_diagnostics_rerun"
    const val BTN_DIAGNOSTICS_SETTINGS = "btn_diagnostics_settings"

    const val SSL_DIALOG_CANCEL = "ssl_dialog_cancel"
    const val SSL_DIALOG_PROCEED = "ssl_dialog_proceed"

    const val JS_DIALOG_CONFIRM = "js_dialog_confirm"
    const val JS_DIALOG_CANCEL = "js_dialog_cancel"
    const val JS_DIALOG_PROMPT_INPUT = "js_dialog_prompt_input"
}
