package com.jwxt.express.ui.settings

import androidx.compose.runtime.Immutable
import com.jwxt.express.data.PasswordGroup
import com.jwxt.express.update.UpdateManifest

@Immutable
sealed interface AppUpdateUiState {
    data object Idle : AppUpdateUiState
    data object Checking : AppUpdateUiState
    data class UpToDate(
        val latestVersionName: String,
        val sourceLabel: String = "",
        val latencyMs: Long? = null,
    ) : AppUpdateUiState
    data class Available(val manifest: UpdateManifest) : AppUpdateUiState
    data class Downloading(
        val manifest: UpdateManifest,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val verifying: Boolean = false,
        val sourceLabel: String = "",
        val latencyMs: Long? = null,
        val probing: Boolean = false,
    ) : AppUpdateUiState
    data class ReadyToInstall(
        val manifest: UpdateManifest,
        val apkPath: String,
    ) : AppUpdateUiState
    data class NeedsInstallPermission(
        val manifest: UpdateManifest,
        val apkPath: String,
    ) : AppUpdateUiState
    data class Error(val message: String) : AppUpdateUiState
}

@Immutable
data class SettingsUiState(
    val entryUrlInput: String = "",
    val entryUrlError: String? = null,
    val autoLoginEnabled: Boolean = true,
    val autoEnterTargetInput: String = "",
    val autoDismissPopups: Boolean = true,
    val passwordGroups: List<PasswordGroup> = emptyList(),
    val isFirstLaunch: Boolean = false,
    val hasUnsavedChanges: Boolean = false,
    val editingGroup: PasswordGroup? = null,
    val showGroupEditor: Boolean = false,
    val showClearCookiesDialog: Boolean = false,
    val appVersionName: String = "",
    val appVersionCode: Int = 0,
    val updateState: AppUpdateUiState = AppUpdateUiState.Idle,
    val showUpdateDialog: Boolean = false,
)

object SettingsTestTags {
    const val BTN_BACK = "btn_settings_back"
    const val INPUT_ENTRY_URL = "input_entry_url"
    const val BTN_CLEAR_URL = "btn_clear_url"
    const val SWITCH_AUTO_LOGIN = "switch_auto_login"
    const val SWITCH_AUTO_DISMISS_POPUPS = "switch_auto_dismiss_popups"
    const val INPUT_AUTO_ENTER_TARGET = "input_auto_enter_target"
    const val BTN_CLEAR_AUTO_ENTER = "btn_clear_auto_enter"
    const val BTN_ADD_GROUP = "btn_add_group"
    const val BTN_ADD_FIRST_GROUP = "btn_add_first_group"

    fun btnMoveUp(index: Int): String = "btn_move_up_$index"
    fun btnMoveDown(index: Int): String = "btn_move_down_$index"
    fun btnEdit(index: Int): String = "btn_edit_$index"
    fun btnDelete(index: Int): String = "btn_delete_$index"

    const val INPUT_GROUP_NAME = "input_group_name"
    const val INPUT_GROUP_USERNAME = "input_group_username"
    const val INPUT_GROUP_PASSWORD = "input_group_password"
    const val BTN_TOGGLE_PASSWORD = "btn_toggle_password_visibility"
    const val BTN_TOGGLE_SELECTORS = "btn_toggle_selectors"
    const val INPUT_SELECTOR_USERNAME = "input_selector_username"
    const val INPUT_SELECTOR_PASSWORD = "input_selector_password"
    const val INPUT_SELECTOR_SUBMIT = "input_selector_submit"
    const val BTN_SAVE_GROUP = "btn_save_group"
    const val BTN_CANCEL_GROUP = "btn_cancel_group"

    const val BTN_CLEAR_COOKIES = "btn_clear_cookies"
    const val BTN_CONFIRM_CLEAR_COOKIES = "btn_confirm_clear_cookies"
    const val BTN_CANCEL_CLEAR_COOKIES = "btn_cancel_clear_cookies"
    const val BTN_CHECK_UPDATE = "btn_check_update"
    const val BTN_OPEN_RELEASES = "btn_open_releases"
    const val BTN_START_UPDATE_DOWNLOAD = "btn_start_update_download"
    const val BTN_CANCEL_UPDATE_DOWNLOAD = "btn_cancel_update_download"
    const val BTN_DISMISS_UPDATE_DIALOG = "btn_dismiss_update_dialog"
    const val BTN_SAVE_CONFIG = "btn_save_config"
}

fun hasCustomSelectors(group: PasswordGroup): Boolean =
    group.usernameSelector.isNotBlank() ||
        group.passwordSelector.isNotBlank() ||
        group.submitSelector.isNotBlank()
