package com.jwxt.express

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.WindowCompat
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.jwxt.express.data.AppConfig
import com.jwxt.express.data.ConfigCodec
import com.jwxt.express.data.ConfigRepository
import com.jwxt.express.data.PasswordGroup
import com.jwxt.express.ui.settings.AppUpdateUiState
import com.jwxt.express.ui.settings.SettingsScreen
import com.jwxt.express.ui.settings.SettingsUiState
import com.jwxt.express.ui.theme.JwxtExpressTheme
import com.jwxt.express.update.ApkInstaller
import com.jwxt.express.update.AppUpdateClient
import com.jwxt.express.update.UpdateCheckResult
import com.jwxt.express.update.UpdateManifest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File

class SettingsActivity : ComponentActivity() {

    private lateinit var configRepository: ConfigRepository
    private val snackbarHostState = SnackbarHostState()
    private val updateClient: AppUpdateClient by lazy {
        AppUpdateClient.forGitHubRepo(
            owner = BuildConfig.UPDATE_REPO_OWNER,
            repo = BuildConfig.UPDATE_REPO_NAME,
        )
    }

    private var uiState by mutableStateOf(SettingsUiState())
    private var cookiesCleared = false
    private var autoLoginChanged = false
    private var shouldReloadOnReturn = false
    private var updateJob: Job? = null
    private var pendingInstallApk: File? = null
    private var pendingInstallManifest: UpdateManifest? = null

    private val installPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        val apkFile = pendingInstallApk
        val manifest = pendingInstallManifest
        if (apkFile != null && apkFile.isFile && manifest != null) {
            if (ApkInstaller.canInstallPackages(this)) {
                launchApkInstallWithFeedback(manifest, apkFile)
            } else {
                uiState = uiState.copy(
                    updateState = AppUpdateUiState.NeedsInstallPermission(manifest, apkFile.absolutePath),
                    showUpdateDialog = true,
                )
                showSnackbar("尚未授予「安装未知应用」权限，授权后可继续升级")
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyEdgeToEdgeSystemBars()

        configRepository = ConfigRepository(this)
        if (savedInstanceState != null) {
            val savedGroupsJson = savedInstanceState.getString(KEY_PASSWORD_GROUPS_JSON)
            val savedEditingJson = savedInstanceState.getString(KEY_EDITING_GROUP_JSON)
            val savedGroups = ConfigCodec.decode(savedGroupsJson).passwordGroups
            val savedEditingGroup = savedEditingJson
                ?.let { ConfigCodec.decode(it).passwordGroups.firstOrNull() }
            cookiesCleared = savedInstanceState.getBoolean(KEY_COOKIES_CLEARED, false)
            autoLoginChanged = savedInstanceState.getBoolean(KEY_AUTO_LOGIN_CHANGED, false)
            shouldReloadOnReturn = savedInstanceState.getBoolean(KEY_SHOULD_RELOAD, false)
            uiState = SettingsUiState(
                entryUrlInput = savedInstanceState.getString(KEY_ENTRY_URL_INPUT, ""),
                entryUrlError = savedInstanceState.getString(KEY_ENTRY_URL_ERROR),
                autoLoginEnabled = savedInstanceState.getBoolean(KEY_AUTO_LOGIN_ENABLED, true),
                autoEnterTargetInput = savedInstanceState.getString(KEY_AUTO_ENTER_TARGET_INPUT, ""),
                autoDismissPopups = savedInstanceState.getBoolean(KEY_AUTO_DISMISS_POPUPS, true),
                passwordGroups = savedGroups,
                isFirstLaunch = savedInstanceState.getBoolean(KEY_IS_FIRST_LAUNCH, false),
                hasUnsavedChanges = savedInstanceState.getBoolean(KEY_HAS_UNSAVED_CHANGES, false),
                editingGroup = savedEditingGroup,
                showGroupEditor = savedInstanceState.getBoolean(KEY_SHOW_GROUP_EDITOR, false),
                showClearCookiesDialog = savedInstanceState.getBoolean(KEY_SHOW_CLEAR_COOKIES_DIALOG, false),
                appVersionName = BuildConfig.VERSION_NAME,
                appVersionCode = BuildConfig.VERSION_CODE,
            )
            publishResult()
        } else {
            val storedConfig = configRepository.load()
            val isFirstLaunch = intent?.getBooleanExtra(EXTRA_FIRST_LAUNCH, false) == true
            uiState = SettingsUiState(
                entryUrlInput = storedConfig.entryUrl,
                autoLoginEnabled = storedConfig.autoLoginEnabled,
                autoEnterTargetInput = storedConfig.autoEnterTarget,
                autoDismissPopups = storedConfig.autoDismissPopups,
                passwordGroups = storedConfig.passwordGroups,
                isFirstLaunch = isFirstLaunch,
                appVersionName = BuildConfig.VERSION_NAME,
                appVersionCode = BuildConfig.VERSION_CODE,
            )
        }

        setContent {
            JwxtExpressTheme {
                SettingsScreen(
                    uiState = uiState,
                    snackbarHostState = snackbarHostState,
                    onBackClick = { finish() },
                    onEntryUrlChange = ::handleEntryUrlChange,
                    onClearEntryUrl = { handleEntryUrlChange("") },
                    onAutoLoginToggle = ::handleAutoLoginToggle,
                    onAutoDismissPopupsToggle = ::handleAutoDismissPopupsToggle,
                    onAutoEnterTargetChange = ::handleAutoEnterTargetChange,
                    onClearAutoEnterTarget = { handleAutoEnterTargetChange("") },
                    onAddGroupClick = {
                        uiState = uiState.copy(
                            editingGroup = null,
                            showGroupEditor = true,
                        )
                    },
                    onEditGroupClick = { group ->
                        uiState = uiState.copy(
                            editingGroup = group,
                            showGroupEditor = true,
                        )
                    },
                    onMoveGroupUp = ::handleMoveGroupUp,
                    onMoveGroupDown = ::handleMoveGroupDown,
                    onDeleteGroup = ::handleDeleteGroup,
                    onRequestClearCookies = {
                        uiState = uiState.copy(showClearCookiesDialog = true)
                    },
                    onDismissClearCookiesDialog = {
                        uiState = uiState.copy(showClearCookiesDialog = false)
                    },
                    onConfirmClearCookies = ::handleConfirmClearCookies,
                    onCheckUpdate = ::handleCheckUpdate,
                    onOpenReleasesPage = ::handleOpenReleasesPage,
                    onOpenUpdateDialog = {
                        uiState = uiState.copy(showUpdateDialog = true)
                    },
                    onStartDownloadUpdate = ::handleStartDownloadUpdate,
                    onInstallDownloadedUpdate = ::handleInstallDownloadedUpdate,
                    onRequestInstallPermission = ::handleRequestInstallPermission,
                    onCancelUpdateDownload = ::handleCancelUpdateDownload,
                    onDismissUpdateDialog = {
                        if (uiState.updateState !is AppUpdateUiState.Downloading) {
                            uiState = uiState.copy(showUpdateDialog = false)
                        }
                    },
                    onDismissGroupEditor = {
                        uiState = uiState.copy(
                            showGroupEditor = false,
                            editingGroup = null,
                        )
                    },
                    onSaveGroup = ::handleSaveGroup,
                    onSaveAndEnter = ::handleSaveAndEnter,
                )
            }
        }
    }

    private fun handleEntryUrlChange(newValue: String) {
        val error = if (newValue.isBlank()) {
            null
        } else if (AppConfig.normalizeEntryUrl(newValue) == null) {
            "地址格式无效或协议不受支持，请输入 http:// 或 https:// 网址"
        } else {
            null
        }
        uiState = uiState.copy(
            entryUrlInput = newValue,
            entryUrlError = error,
            hasUnsavedChanges = true,
        )
    }

    private fun handleAutoLoginToggle(enabled: Boolean) {
        configRepository.setAutoLoginEnabled(enabled)
        autoLoginChanged = true
        uiState = uiState.copy(autoLoginEnabled = enabled)
        publishResult()
    }

    private fun handleAutoDismissPopupsToggle(enabled: Boolean) {
        configRepository.setAutoDismissPopups(enabled)
        autoLoginChanged = true
        uiState = uiState.copy(autoDismissPopups = enabled)
        publishResult()
    }

    private fun handleAutoEnterTargetChange(newValue: String) {
        uiState = uiState.copy(
            autoEnterTargetInput = newValue,
            hasUnsavedChanges = true,
        )
    }

    private fun handleMoveGroupUp(groupId: String) {
        val updated = ConfigCodec.moveGroupUp(currentDraftConfig(), groupId)
        uiState = uiState.copy(
            passwordGroups = updated.passwordGroups,
            hasUnsavedChanges = true,
        )
    }

    private fun handleMoveGroupDown(groupId: String) {
        val updated = ConfigCodec.moveGroupDown(currentDraftConfig(), groupId)
        uiState = uiState.copy(
            passwordGroups = updated.passwordGroups,
            hasUnsavedChanges = true,
        )
    }

    private fun handleSaveGroup(group: PasswordGroup) {
        val current = currentDraftConfig()
        val updated = if (current.passwordGroups.any { it.id == group.id }) {
            ConfigCodec.updateGroup(current, group)
        } else {
            ConfigCodec.addGroup(current, group)
        }
        uiState = uiState.copy(
            passwordGroups = updated.passwordGroups,
            showGroupEditor = false,
            editingGroup = null,
            hasUnsavedChanges = true,
        )
    }

    private fun handleDeleteGroup(group: PasswordGroup) {
        val originalList = uiState.passwordGroups
        val removedIndex = originalList.indexOfFirst { it.id == group.id }
        if (removedIndex < 0) return

        val updatedList = originalList.filterNot { it.id == group.id }
        uiState = uiState.copy(
            passwordGroups = updatedList,
            hasUnsavedChanges = true,
        )

        lifecycleScope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            val result = snackbarHostState.showSnackbar(
                message = "已删除「${group.name}」",
                actionLabel = "撤销",
                duration = SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) {
                val restored = uiState.passwordGroups.toMutableList()
                val targetIndex = removedIndex.coerceIn(0, restored.size)
                restored.add(targetIndex, group)
                uiState = uiState.copy(
                    passwordGroups = restored,
                    hasUnsavedChanges = true,
                )
            }
        }
    }

    private fun handleConfirmClearCookies() {
        uiState = uiState.copy(showClearCookiesDialog = false)
        cookiesCleared = true
        shouldReloadOnReturn = true
        publishResult()

        runCatching {
            val cookieManager = CookieManager.getInstance()
            cookieManager.removeAllCookies {
                runCatching { cookieManager.flush() }
            }
        }
        runCatching {
            WebStorage.getInstance().deleteAllData()
        }

        lifecycleScope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(
                message = "已清除所有 Cookie 与本地站点数据",
                duration = SnackbarDuration.Short,
            )
        }
    }

    private fun handleSaveAndEnter() {
        val rawUrl = uiState.entryUrlInput
        val normalizedUrl = AppConfig.normalizeEntryUrl(rawUrl)
        if (normalizedUrl.isNullOrBlank()) {
            uiState = uiState.copy(
                entryUrlError = if (rawUrl.isBlank()) {
                    "请输入教务系统入口地址"
                } else {
                    "地址格式无效或协议不受支持，请输入 http:// 或 https:// 网址"
                },
            )
            return
        }

        val configToSave = AppConfig(
            entryUrl = normalizedUrl,
            autoLoginEnabled = uiState.autoLoginEnabled,
            passwordGroups = uiState.passwordGroups,
            autoEnterTarget = uiState.autoEnterTargetInput.trim(),
            autoDismissPopups = uiState.autoDismissPopups,
        )
        configRepository.save(configToSave)

        if (configToSave.passwordGroups.isEmpty()) {
            uiState = uiState.copy(
                entryUrlInput = normalizedUrl,
                entryUrlError = null,
                autoEnterTargetInput = configToSave.autoEnterTarget,
                hasUnsavedChanges = false,
            )
            shouldReloadOnReturn = true
            publishResult()
            lifecycleScope.launch {
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarHostState.showSnackbar(
                    message = "已保存入口地址，请至少添加一组密码",
                    duration = SnackbarDuration.Short,
                )
            }
            return
        }

        shouldReloadOnReturn = true
        publishResult()
        finish()
    }

    private fun currentDraftConfig(): AppConfig = AppConfig(
        entryUrl = uiState.entryUrlInput,
        autoLoginEnabled = uiState.autoLoginEnabled,
        passwordGroups = uiState.passwordGroups,
        autoEnterTarget = uiState.autoEnterTargetInput.trim(),
        autoDismissPopups = uiState.autoDismissPopups,
    )

    private fun publishResult() {
        if (!cookiesCleared && !autoLoginChanged && !shouldReloadOnReturn) return
        val data = Intent().apply {
            putExtra(EXTRA_COOKIES_CLEARED, cookiesCleared)
            putExtra(EXTRA_SHOULD_RELOAD, shouldReloadOnReturn)
        }
        setResult(Activity.RESULT_OK, data)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_ENTRY_URL_INPUT, uiState.entryUrlInput)
        outState.putString(KEY_ENTRY_URL_ERROR, uiState.entryUrlError)
        outState.putBoolean(KEY_AUTO_LOGIN_ENABLED, uiState.autoLoginEnabled)
        outState.putString(KEY_AUTO_ENTER_TARGET_INPUT, uiState.autoEnterTargetInput)
        outState.putBoolean(KEY_AUTO_DISMISS_POPUPS, uiState.autoDismissPopups)
        outState.putString(
            KEY_PASSWORD_GROUPS_JSON,
            ConfigCodec.encode(AppConfig(passwordGroups = uiState.passwordGroups)),
        )
        outState.putBoolean(KEY_IS_FIRST_LAUNCH, uiState.isFirstLaunch)
        outState.putBoolean(KEY_HAS_UNSAVED_CHANGES, uiState.hasUnsavedChanges)
        outState.putBoolean(KEY_SHOW_GROUP_EDITOR, uiState.showGroupEditor)
        outState.putString(
            KEY_EDITING_GROUP_JSON,
            uiState.editingGroup?.let { ConfigCodec.encode(AppConfig(passwordGroups = listOf(it))) },
        )
        outState.putBoolean(KEY_SHOW_CLEAR_COOKIES_DIALOG, uiState.showClearCookiesDialog)
        outState.putBoolean(KEY_COOKIES_CLEARED, cookiesCleared)
        outState.putBoolean(KEY_AUTO_LOGIN_CHANGED, autoLoginChanged)
        outState.putBoolean(KEY_SHOULD_RELOAD, shouldReloadOnReturn)
    }

    private fun handleCheckUpdate() {
        val currentState = uiState.updateState
        if (currentState is AppUpdateUiState.Checking || currentState is AppUpdateUiState.Downloading) {
            return
        }
        updateJob?.cancel()
        uiState = uiState.copy(updateState = AppUpdateUiState.Checking)
        updateJob = lifecycleScope.launch {
            try {
                when (val result = updateClient.checkForUpdate(BuildConfig.VERSION_CODE, BuildConfig.VERSION_NAME)) {
                    is UpdateCheckResult.UpToDate -> {
                        uiState = uiState.copy(
                            updateState = AppUpdateUiState.UpToDate(
                                latestVersionName = result.latestVersionName,
                                sourceLabel = result.sourceLabel,
                                latencyMs = result.latencyMs,
                            ),
                            showUpdateDialog = false,
                        )
                        val viaSuffix = when {
                            result.sourceLabel.isNotBlank() && result.latencyMs != null ->
                                "（${result.sourceLabel} · ${result.latencyMs} ms）"
                            result.sourceLabel.isNotBlank() ->
                                "（${result.sourceLabel}）"
                            else -> ""
                        }
                        showSnackbar("当前已是最新版本 v${BuildConfig.VERSION_NAME}$viaSuffix")
                    }
                    is UpdateCheckResult.UpdateAvailable -> {
                        pendingInstallApk = null
                        pendingInstallManifest = result.manifest
                        uiState = uiState.copy(
                            updateState = AppUpdateUiState.Available(result.manifest),
                            showUpdateDialog = true,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = e.message?.takeIf { it.isNotBlank() } ?: "检查更新失败，请稍后重试"
                uiState = uiState.copy(
                    updateState = AppUpdateUiState.Error(message),
                    showUpdateDialog = false,
                )
                showSnackbar(message)
            }
        }
    }

    private fun handleStartDownloadUpdate() {
        val manifest = when (val state = uiState.updateState) {
            is AppUpdateUiState.Available -> state.manifest
            is AppUpdateUiState.ReadyToInstall -> state.manifest
            is AppUpdateUiState.NeedsInstallPermission -> state.manifest
            else -> return
        }
        updateJob?.cancel()
        pendingInstallManifest = manifest
        uiState = uiState.copy(
            updateState = AppUpdateUiState.Downloading(
                manifest = manifest,
                downloadedBytes = 0L,
                totalBytes = manifest.sizeBytes,
                sourceLabel = "正在并发测速选源…",
                probing = true,
            ),
            showUpdateDialog = true,
        )
        updateJob = lifecycleScope.launch {
            try {
                val updatesDir = ApkInstaller.updatesCacheDir(applicationContext)
                val downloadedFile = updateClient.downloadApk(
                    manifest = manifest,
                    updatesDir = updatesDir,
                ) { progress ->
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        val verifying = !progress.probing &&
                            progress.totalBytes > 0L &&
                            progress.downloadedBytes >= progress.totalBytes
                        uiState = uiState.copy(
                            updateState = AppUpdateUiState.Downloading(
                                manifest = manifest,
                                downloadedBytes = progress.downloadedBytes,
                                totalBytes = progress.totalBytes,
                                verifying = verifying,
                                sourceLabel = progress.sourceLabel,
                                latencyMs = progress.latencyMs,
                                probing = progress.probing,
                            ),
                        )
                    }
                }
                pendingInstallApk = downloadedFile
                pendingInstallManifest = manifest
                if (ApkInstaller.canInstallPackages(this@SettingsActivity)) {
                    launchApkInstallWithFeedback(manifest, downloadedFile)
                } else {
                    uiState = uiState.copy(
                        updateState = AppUpdateUiState.NeedsInstallPermission(
                            manifest = manifest,
                            apkPath = downloadedFile.absolutePath,
                        ),
                        showUpdateDialog = true,
                    )
                }
            } catch (e: CancellationException) {
                uiState = uiState.copy(
                    updateState = AppUpdateUiState.Available(manifest),
                    showUpdateDialog = true,
                )
                showSnackbar("已取消下载更新")
                throw e
            } catch (e: Exception) {
                val message = e.message?.takeIf { it.isNotBlank() } ?: "下载安装包失败，请稍后重试"
                uiState = uiState.copy(
                    updateState = AppUpdateUiState.Error(message),
                    showUpdateDialog = false,
                )
                showSnackbar(message)
            }
        }
    }

    private fun handleCancelUpdateDownload() {
        updateJob?.cancel()
    }

    private fun handleInstallDownloadedUpdate() {
        val state = uiState.updateState
        val (manifest, apkPath) = when (state) {
            is AppUpdateUiState.ReadyToInstall -> state.manifest to state.apkPath
            is AppUpdateUiState.NeedsInstallPermission -> state.manifest to state.apkPath
            else -> return
        }
        val apkFile = File(apkPath)
        if (!apkFile.isFile) {
            uiState = uiState.copy(
                updateState = AppUpdateUiState.Available(manifest),
                showUpdateDialog = true,
            )
            showSnackbar("安装包缓存已失效，请重新下载")
            return
        }
        pendingInstallApk = apkFile
        pendingInstallManifest = manifest
        if (ApkInstaller.canInstallPackages(this)) {
            launchApkInstallWithFeedback(manifest, apkFile)
        } else {
            uiState = uiState.copy(
                updateState = AppUpdateUiState.NeedsInstallPermission(manifest, apkFile.absolutePath),
                showUpdateDialog = true,
            )
        }
    }

    private fun handleRequestInstallPermission() {
        runCatching {
            installPermissionLauncher.launch(ApkInstaller.createInstallPermissionIntent(this))
        }.onFailure {
            showSnackbar("无法打开系统安装权限设置，请手动在系统设置中开启")
        }
    }

    private fun launchApkInstallWithFeedback(manifest: UpdateManifest, apkFile: File) {
        val launched = ApkInstaller.launchApkInstall(this, apkFile)
        uiState = uiState.copy(
            updateState = AppUpdateUiState.ReadyToInstall(manifest, apkFile.absolutePath),
            showUpdateDialog = true,
        )
        if (launched) {
            showSnackbar("已保存当前 Cookie，正在拉起系统安装界面")
        } else {
            showSnackbar("无法拉起系统安装器，请点击重试或前往发布页下载")
        }
    }

    private fun handleOpenReleasesPage() {
        val url = when (val state = uiState.updateState) {
            is AppUpdateUiState.Available -> state.manifest.releaseUrl
            is AppUpdateUiState.Downloading -> state.manifest.releaseUrl
            is AppUpdateUiState.ReadyToInstall -> state.manifest.releaseUrl
            is AppUpdateUiState.NeedsInstallPermission -> state.manifest.releaseUrl
            else -> updateClient.releasesPageUrl
        }
        if (!ApkInstaller.openExternalUrl(this, url)) {
            showSnackbar("未找到可打开链接的浏览器应用")
        }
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

    override fun onDestroy() {
        updateJob?.cancel()
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        syncSystemBarIcons()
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

    companion object {
        const val EXTRA_FIRST_LAUNCH = "com.jwxt.express.EXTRA_FIRST_LAUNCH"
        const val EXTRA_COOKIES_CLEARED = "com.jwxt.express.EXTRA_COOKIES_CLEARED"
        const val EXTRA_SHOULD_RELOAD = "com.jwxt.express.EXTRA_SHOULD_RELOAD"

        private const val KEY_ENTRY_URL_INPUT = "state_entry_url_input"
        private const val KEY_ENTRY_URL_ERROR = "state_entry_url_error"
        private const val KEY_AUTO_LOGIN_ENABLED = "state_auto_login_enabled"
        private const val KEY_AUTO_ENTER_TARGET_INPUT = "state_auto_enter_target_input"
        private const val KEY_AUTO_DISMISS_POPUPS = "state_auto_dismiss_popups"
        private const val KEY_PASSWORD_GROUPS_JSON = "state_password_groups_json"
        private const val KEY_IS_FIRST_LAUNCH = "state_is_first_launch"
        private const val KEY_HAS_UNSAVED_CHANGES = "state_has_unsaved_changes"
        private const val KEY_SHOW_GROUP_EDITOR = "state_show_group_editor"
        private const val KEY_EDITING_GROUP_JSON = "state_editing_group_json"
        private const val KEY_SHOW_CLEAR_COOKIES_DIALOG = "state_show_clear_cookies_dialog"
        private const val KEY_COOKIES_CLEARED = "state_cookies_cleared"
        private const val KEY_AUTO_LOGIN_CHANGED = "state_auto_login_changed"
        private const val KEY_SHOULD_RELOAD = "state_should_reload"
    }
}
