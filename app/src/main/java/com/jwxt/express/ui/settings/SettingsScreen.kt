package com.jwxt.express.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.jwxt.express.data.PasswordGroup
import com.jwxt.express.ui.theme.JwxtCornerShapes
import com.jwxt.express.ui.theme.jwxtTextStyles
import com.jwxt.express.ui.theme.semanticColors
import com.jwxt.express.ui.theme.spacing
import com.jwxt.express.ui.theme.tabular
import com.jwxt.express.update.UpdateManifestParser
import java.util.Locale

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SettingsScreen(
    uiState: SettingsUiState,
    snackbarHostState: SnackbarHostState,
    onBackClick: () -> Unit,
    onEntryUrlChange: (String) -> Unit,
    onClearEntryUrl: () -> Unit,
    onAutoLoginToggle: (Boolean) -> Unit,
    onAutoDismissPopupsToggle: (Boolean) -> Unit,
    onAutoEnterTargetChange: (String) -> Unit,
    onClearAutoEnterTarget: () -> Unit,
    onAddGroupClick: () -> Unit,
    onEditGroupClick: (PasswordGroup) -> Unit,
    onMoveGroupUp: (String) -> Unit,
    onMoveGroupDown: (String) -> Unit,
    onDeleteGroup: (PasswordGroup) -> Unit,
    onRequestClearCookies: () -> Unit,
    onDismissClearCookiesDialog: () -> Unit,
    onConfirmClearCookies: () -> Unit,
    onCheckUpdate: () -> Unit,
    onOpenReleasesPage: () -> Unit,
    onOpenUpdateDialog: () -> Unit,
    onStartDownloadUpdate: () -> Unit,
    onInstallDownloadedUpdate: () -> Unit,
    onRequestInstallPermission: () -> Unit,
    onCancelUpdateDownload: () -> Unit,
    onDismissUpdateDialog: () -> Unit,
    onDismissGroupEditor: () -> Unit,
    onSaveGroup: (PasswordGroup) -> Unit,
    onSaveAndEnter: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val spacing = MaterialTheme.spacing

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .semantics { testTagsAsResourceId = true },
        containerColor = colorScheme.surface,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            Surface(
                color = colorScheme.surfaceContainerLow,
                contentColor = colorScheme.onSurface,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.statusBarsPadding()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = spacing.topBarHeight)
                            .padding(horizontal = spacing.xs, vertical = spacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = onBackClick,
                            modifier = Modifier
                                .sizeIn(
                                    minWidth = spacing.minTouchTarget,
                                    minHeight = spacing.minTouchTarget,
                                )
                                .semantics { testTag = SettingsTestTags.BTN_BACK },
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "返回",
                            )
                        }
                        Spacer(modifier = Modifier.width(spacing.xs))
                        Text(
                            text = "登录配置",
                            style = MaterialTheme.typography.titleLarge,
                            color = colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    HorizontalDivider(
                        thickness = spacing.dividerThickness,
                        color = colorScheme.outlineVariant,
                    )
                }
            }
        },
        bottomBar = {
            Surface(
                color = colorScheme.surfaceContainerLow,
                contentColor = colorScheme.onSurface,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)),
                ) {
                    HorizontalDivider(
                        thickness = spacing.dividerThickness,
                        color = colorScheme.outlineVariant,
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = spacing.screenHorizontal, vertical = spacing.md),
                        contentAlignment = Alignment.Center,
                    ) {
                        Button(
                            onClick = onSaveAndEnter,
                            shape = JwxtCornerShapes.field,
                            modifier = Modifier
                                .widthIn(max = spacing.maxReadableWidth)
                                .fillMaxWidth()
                                .heightIn(min = spacing.minTouchTarget)
                                .semantics { testTag = SettingsTestTags.BTN_SAVE_CONFIG },
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                modifier = Modifier.size(spacing.iconSmall),
                            )
                            Spacer(modifier = Modifier.width(spacing.sm))
                            Text(text = "保存并进入教务系统")
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = spacing.maxReadableWidth)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = spacing.screenHorizontal, vertical = spacing.lg),
                verticalArrangement = Arrangement.spacedBy(spacing.sectionGap),
            ) {
                if (uiState.isFirstLaunch) {
                    FirstLaunchBanner()
                }

                // Section 1: 教务入口
                Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                    Text(
                        text = "教务入口",
                        style = MaterialTheme.jwxtTextStyles.sectionLabel,
                        color = colorScheme.primary,
                    )
                    OutlinedTextField(
                        value = uiState.entryUrlInput,
                        onValueChange = onEntryUrlChange,
                        label = { Text(text = "入口地址") },
                        placeholder = {
                            Text(
                                text = "https://jwxt.example.edu.cn",
                                style = MaterialTheme.jwxtTextStyles.monoUrl,
                            )
                        },
                        textStyle = MaterialTheme.jwxtTextStyles.monoUrl,
                        singleLine = true,
                        isError = uiState.entryUrlError != null,
                        trailingIcon = if (uiState.entryUrlInput.isNotEmpty()) {
                            {
                                IconButton(
                                    onClick = onClearEntryUrl,
                                    modifier = Modifier.semantics {
                                        testTag = SettingsTestTags.BTN_CLEAR_URL
                                    },
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Clear,
                                        contentDescription = "清空入口地址",
                                    )
                                }
                            }
                        } else {
                            null
                        },
                        supportingText = {
                            if (uiState.entryUrlError != null) {
                                InlineFieldError(message = uiState.entryUrlError)
                            } else {
                                Text(
                                    text = "支持校内 http:// 或 https:// 网址；未填协议时默认补全 http://。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colorScheme.onSurfaceVariant,
                                )
                            }
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Done,
                        ),
                        shape = JwxtCornerShapes.field,
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { testTag = SettingsTestTags.INPUT_ENTRY_URL },
                    )
                }

                // Section 2: 自动登录控制
                Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                    Text(
                        text = "自动登录控制",
                        style = MaterialTheme.jwxtTextStyles.sectionLabel,
                        color = colorScheme.primary,
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colorScheme.surfaceContainerLow, JwxtCornerShapes.container),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = spacing.lg, vertical = spacing.md),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(spacing.md),
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(spacing.xxs),
                            ) {
                                Text(
                                    text = "打开 App 自动按序执行登录",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colorScheme.onSurface,
                                )
                                Text(
                                    text = "改动立即生效；关闭后仍可在顶栏手动触发。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = uiState.autoLoginEnabled,
                                onCheckedChange = onAutoLoginToggle,
                                modifier = Modifier.semantics {
                                    testTag = SettingsTestTags.SWITCH_AUTO_LOGIN
                                },
                            )
                        }

                        HorizontalDivider(
                            thickness = spacing.dividerThickness,
                            color = colorScheme.outlineVariant,
                            modifier = Modifier.padding(horizontal = spacing.lg),
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = spacing.lg, vertical = spacing.md),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(spacing.md),
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(spacing.xxs),
                            ) {
                                Text(
                                    text = "自动关闭公众号二维码等干扰弹窗",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colorScheme.onSurface,
                                )
                                Text(
                                    text = "检测到关注公众号二维码弹窗时自动关闭，不影响登录。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = uiState.autoDismissPopups,
                                onCheckedChange = onAutoDismissPopupsToggle,
                                modifier = Modifier.semantics {
                                    testTag = SettingsTestTags.SWITCH_AUTO_DISMISS_POPUPS
                                },
                            )
                        }

                        HorizontalDivider(
                            thickness = spacing.dividerThickness,
                            color = colorScheme.outlineVariant,
                            modifier = Modifier.padding(horizontal = spacing.lg),
                        )

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = spacing.lg, vertical = spacing.md),
                            verticalArrangement = Arrangement.spacedBy(spacing.xs),
                        ) {
                            OutlinedTextField(
                                value = uiState.autoEnterTargetInput,
                                onValueChange = onAutoEnterTargetChange,
                                label = { Text(text = "登录后自动进入目标入口（选填）") },
                                placeholder = {
                                    Text(
                                        text = "例如：新教务系统-师生端",
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                },
                                singleLine = true,
                                trailingIcon = if (uiState.autoEnterTargetInput.isNotEmpty()) {
                                    {
                                        IconButton(
                                            onClick = onClearAutoEnterTarget,
                                            modifier = Modifier.semantics {
                                                testTag = SettingsTestTags.BTN_CLEAR_AUTO_ENTER
                                            },
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Clear,
                                                contentDescription = "清空目标入口",
                                            )
                                        }
                                    }
                                } else {
                                    null
                                },
                                supportingText = {
                                    Text(
                                        text = "WebVPN 登录后自动点击对应入口卡片（默认「新教务系统-师生端」，清空并保存则不跳转）。",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colorScheme.onSurfaceVariant,
                                    )
                                },
                                keyboardOptions = KeyboardOptions(
                                    imeAction = ImeAction.Done,
                                ),
                                shape = JwxtCornerShapes.field,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .semantics { testTag = SettingsTestTags.INPUT_AUTO_ENTER_TARGET },
                            )
                        }
                    }
                }

                // Section 3: 登录密码组（按序执行）
                Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                        ) {
                            Text(
                                text = "登录密码组（按序执行）",
                                style = MaterialTheme.jwxtTextStyles.sectionLabel,
                                color = colorScheme.primary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Box(
                                modifier = Modifier
                                    .background(
                                        colorScheme.surfaceContainerHighest,
                                        JwxtCornerShapes.stepBadge,
                                    )
                                    .padding(horizontal = spacing.sm, vertical = spacing.xxs),
                            ) {
                                Text(
                                    text = "${uiState.passwordGroups.size} 组",
                                    style = MaterialTheme.jwxtTextStyles.stepBadge,
                                    color = colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }

                        if (uiState.passwordGroups.isNotEmpty()) {
                            OutlinedButton(
                                onClick = onAddGroupClick,
                                shape = JwxtCornerShapes.field,
                                contentPadding = PaddingValues(
                                    horizontal = spacing.md,
                                    vertical = spacing.xs,
                                ),
                                modifier = Modifier
                                    .heightIn(min = spacing.minTouchTarget)
                                    .semantics { testTag = SettingsTestTags.BTN_ADD_GROUP },
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(spacing.iconSmall),
                                )
                                Spacer(modifier = Modifier.width(spacing.xs))
                                Text(text = "添加分组")
                            }
                        }
                    }

                    if (uiState.passwordGroups.isEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    colorScheme.surfaceContainerLow,
                                    JwxtCornerShapes.container,
                                )
                                .padding(horizontal = spacing.lg, vertical = spacing.xxl),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(spacing.sm),
                        ) {
                            Text(
                                text = "尚未添加密码组",
                                style = MaterialTheme.typography.titleMedium,
                                color = colorScheme.onSurface,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text = "按出现顺序添加各层凭证，如先网关、再教务。",
                                style = MaterialTheme.typography.bodySmall,
                                color = colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(modifier = Modifier.height(spacing.xs))
                            OutlinedButton(
                                onClick = onAddGroupClick,
                                shape = JwxtCornerShapes.field,
                                modifier = Modifier
                                    .heightIn(min = spacing.minTouchTarget)
                                    .semantics { testTag = SettingsTestTags.BTN_ADD_FIRST_GROUP },
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(spacing.iconSmall),
                                )
                                Spacer(modifier = Modifier.width(spacing.xs))
                                Text(text = "添加第 1 组")
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    colorScheme.surfaceContainerLow,
                                    JwxtCornerShapes.container,
                                ),
                        ) {
                            uiState.passwordGroups.forEachIndexed { index, group ->
                                PasswordGroupRow(
                                    index = index,
                                    totalCount = uiState.passwordGroups.size,
                                    group = group,
                                    onMoveUp = { onMoveGroupUp(group.id) },
                                    onMoveDown = { onMoveGroupDown(group.id) },
                                    onEdit = { onEditGroupClick(group) },
                                    onDelete = { onDeleteGroup(group) },
                                )
                                if (index < uiState.passwordGroups.lastIndex) {
                                    HorizontalDivider(
                                        thickness = spacing.dividerThickness,
                                        color = colorScheme.outlineVariant,
                                        modifier = Modifier.padding(horizontal = spacing.lg),
                                    )
                                }
                            }
                        }
                    }
                }

                // Section 4: 数据与会话
                Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                    Text(
                        text = "数据与会话",
                        style = MaterialTheme.jwxtTextStyles.sectionLabel,
                        color = colorScheme.primary,
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colorScheme.surfaceContainerLow, JwxtCornerShapes.container)
                            .padding(spacing.lg),
                        verticalArrangement = Arrangement.spacedBy(spacing.md),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .padding(top = spacing.xxs)
                                    .size(spacing.iconSmall),
                            )
                            Text(
                                text = "所有配置仅保存在本机应用私有目录中，不联网、不上传。",
                                style = MaterialTheme.typography.bodySmall,
                                color = colorScheme.onSurfaceVariant,
                            )
                        }

                        OutlinedButton(
                            onClick = onRequestClearCookies,
                            shape = JwxtCornerShapes.field,
                            border = BorderStroke(spacing.dividerThickness, colorScheme.error),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = colorScheme.error,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = spacing.minTouchTarget)
                                .semantics { testTag = SettingsTestTags.BTN_CLEAR_COOKIES },
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = null,
                                modifier = Modifier.size(spacing.iconSmall),
                            )
                            Spacer(modifier = Modifier.width(spacing.sm))
                            Text(text = "清除所有 Cookie")
                        }
                    }
                }

                // Section 5: 应用更新
                AppUpdateSection(
                    appVersionName = uiState.appVersionName,
                    appVersionCode = uiState.appVersionCode,
                    updateState = uiState.updateState,
                    onCheckUpdate = onCheckUpdate,
                    onOpenUpdateDialog = onOpenUpdateDialog,
                    onOpenReleasesPage = onOpenReleasesPage,
                )

                Spacer(modifier = Modifier.height(spacing.sm))
            }
        }
    }

    if (uiState.showGroupEditor) {
        PasswordGroupEditorSheet(
            initialGroup = uiState.editingGroup,
            onDismiss = onDismissGroupEditor,
            onSave = onSaveGroup,
        )
    }

    if (uiState.showUpdateDialog) {
        UpdateChannelDialog(
            updateState = uiState.updateState,
            onStartDownload = onStartDownloadUpdate,
            onInstall = onInstallDownloadedUpdate,
            onRequestPermission = onRequestInstallPermission,
            onCancelDownload = onCancelUpdateDownload,
            onOpenReleasesPage = onOpenReleasesPage,
            onDismiss = onDismissUpdateDialog,
        )
    }

    if (uiState.showClearCookiesDialog) {
        AlertDialog(
            onDismissRequest = onDismissClearCookiesDialog,
            shape = JwxtCornerShapes.dialog,
            containerColor = colorScheme.surfaceContainerHigh,
            icon = {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = null,
                    tint = colorScheme.error,
                )
            },
            title = {
                Text(
                    text = "清除所有 Cookie？",
                    style = MaterialTheme.typography.titleLarge,
                )
            },
            text = {
                Text(
                    text = "将退出登录会话并清除本地站点数据，已保存的入口和密码组不受影响。",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                Button(
                    onClick = onConfirmClearCookies,
                    shape = JwxtCornerShapes.field,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colorScheme.error,
                        contentColor = colorScheme.onError,
                    ),
                    modifier = Modifier
                        .heightIn(min = spacing.minTouchTarget)
                        .semantics {
                            testTagsAsResourceId = true
                            testTag = SettingsTestTags.BTN_CONFIRM_CLEAR_COOKIES
                        },
                ) {
                    Text(text = "确认清除")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = onDismissClearCookiesDialog,
                    modifier = Modifier
                        .heightIn(min = spacing.minTouchTarget)
                        .semantics {
                            testTagsAsResourceId = true
                            testTag = SettingsTestTags.BTN_CANCEL_CLEAR_COOKIES
                        },
                ) {
                    Text(text = "取消")
                }
            },
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun AppUpdateSection(
    appVersionName: String,
    appVersionCode: Int,
    updateState: AppUpdateUiState,
    onCheckUpdate: () -> Unit,
    onOpenUpdateDialog: () -> Unit,
    onOpenReleasesPage: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val semanticColors = MaterialTheme.semanticColors
    val spacing = MaterialTheme.spacing

    val isBusy = updateState is AppUpdateUiState.Checking || updateState is AppUpdateUiState.Downloading
    val hasPendingRelease = updateState is AppUpdateUiState.Available ||
        updateState is AppUpdateUiState.ReadyToInstall ||
        updateState is AppUpdateUiState.NeedsInstallPermission

    val statusText: String = when (updateState) {
        AppUpdateUiState.Idle -> "仅在手动点击时检查更新；自动并发测速路由 GitHub 本源与国内镜像，覆盖安装保留 Cookie 与配置。"
        AppUpdateUiState.Checking -> "正在并发测速 GitHub 本源与国内镜像…"
        is AppUpdateUiState.UpToDate -> {
            val viaSuffix = when {
                updateState.sourceLabel.isNotBlank() && updateState.latencyMs != null ->
                    "（${updateState.sourceLabel} · ${updateState.latencyMs} ms）"
                updateState.sourceLabel.isNotBlank() ->
                    "（${updateState.sourceLabel}）"
                else -> ""
            }
            "当前已是最新版本 v${updateState.latestVersionName}$viaSuffix。"
        }
        is AppUpdateUiState.Available -> "发现新版本 v${updateState.manifest.versionName}，点击查看更新说明并下载。"
        is AppUpdateUiState.Downloading -> when {
            updateState.probing -> "正在并发测速选最快的下载源…"
            updateState.verifying -> "正在校验安装包完整性（SHA-256）…"
            else -> {
                val done = UpdateManifestParser.formatFileSize(updateState.downloadedBytes)
                val total = if (updateState.totalBytes > 0L) {
                    " / ${UpdateManifestParser.formatFileSize(updateState.totalBytes)}"
                } else {
                    ""
                }
                val sourcePrefix = when {
                    updateState.sourceLabel.isNotBlank() && updateState.latencyMs != null ->
                        "${updateState.sourceLabel}（${updateState.latencyMs} ms）· "
                    updateState.sourceLabel.isNotBlank() ->
                        "${updateState.sourceLabel} · "
                    else -> ""
                }
                "${sourcePrefix}正在下载 v${updateState.manifest.versionName}：$done$total"
            }
        }
        is AppUpdateUiState.ReadyToInstall -> "v${updateState.manifest.versionName} 已下载并通过校验，可立即覆盖安装。"
        is AppUpdateUiState.NeedsInstallPermission -> "v${updateState.manifest.versionName} 已就绪，需先开启「安装未知应用」权限。"
        is AppUpdateUiState.Error -> updateState.message
    }

    val statusColor = when (updateState) {
        is AppUpdateUiState.UpToDate -> semanticColors.success
        is AppUpdateUiState.Error -> colorScheme.error
        else -> colorScheme.onSurfaceVariant
    }

    val buttonLabel = when (updateState) {
        AppUpdateUiState.Checking -> "正在检查…"
        is AppUpdateUiState.Available -> "查看新版本 v${updateState.manifest.versionName}"
        is AppUpdateUiState.Downloading -> "正在下载 v${updateState.manifest.versionName}…"
        is AppUpdateUiState.ReadyToInstall -> "继续安装 v${updateState.manifest.versionName}"
        is AppUpdateUiState.NeedsInstallPermission -> "授权并安装 v${updateState.manifest.versionName}"
        else -> "检查更新"
    }

    Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
        Text(
            text = "应用更新",
            style = MaterialTheme.jwxtTextStyles.sectionLabel,
            color = colorScheme.primary,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(colorScheme.surfaceContainerLow, JwxtCornerShapes.container)
                .padding(spacing.lg),
            verticalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.md),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(spacing.xxs),
                ) {
                    Text(
                        text = if (appVersionName.isNotBlank()) "保院教务系统 v$appVersionName" else "保院教务系统",
                        style = MaterialTheme.typography.titleSmall.tabular(),
                        color = colorScheme.onSurface,
                    )
                    Text(
                        text = "Build $appVersionCode · 全源并发测速自动路由",
                        style = MaterialTheme.typography.bodySmall.tabular(),
                        color = colorScheme.onSurfaceVariant,
                    )
                }

                when (updateState) {
                    is AppUpdateUiState.UpToDate -> {
                        Box(
                            modifier = Modifier
                                .background(semanticColors.successContainer, JwxtCornerShapes.stepBadge)
                                .padding(horizontal = spacing.sm, vertical = spacing.xxs),
                        ) {
                            Text(
                                text = "最新",
                                style = MaterialTheme.jwxtTextStyles.stepBadge,
                                color = semanticColors.onSuccessContainer,
                            )
                        }
                    }
                    is AppUpdateUiState.Available,
                    is AppUpdateUiState.ReadyToInstall,
                    is AppUpdateUiState.NeedsInstallPermission,
                    -> {
                        Box(
                            modifier = Modifier
                                .background(colorScheme.tertiaryContainer, JwxtCornerShapes.stepBadge)
                                .padding(horizontal = spacing.sm, vertical = spacing.xxs),
                        ) {
                            Text(
                                text = "有新版本",
                                style = MaterialTheme.jwxtTextStyles.stepBadge,
                                color = colorScheme.onTertiaryContainer,
                            )
                        }
                    }
                    else -> Unit
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                verticalAlignment = Alignment.Top,
            ) {
                Icon(
                    imageVector = Icons.Rounded.SystemUpdate,
                    contentDescription = null,
                    tint = statusColor,
                    modifier = Modifier
                        .padding(top = spacing.xxs)
                        .size(spacing.iconSmall),
                )
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = statusColor,
                )
            }

            OutlinedButton(
                onClick = if (hasPendingRelease) onOpenUpdateDialog else onCheckUpdate,
                enabled = !isBusy,
                shape = JwxtCornerShapes.field,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = spacing.minTouchTarget)
                    .semantics { testTag = SettingsTestTags.BTN_CHECK_UPDATE },
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(spacing.iconSmall),
                        strokeWidth = spacing.xxs,
                        color = colorScheme.primary,
                    )
                } else {
                    Icon(
                        imageVector = if (hasPendingRelease) Icons.Rounded.Download else Icons.Rounded.SystemUpdate,
                        contentDescription = null,
                        modifier = Modifier.size(spacing.iconSmall),
                    )
                }
                Spacer(modifier = Modifier.width(spacing.sm))
                Text(text = buttonLabel)
            }

            TextButton(
                onClick = onOpenReleasesPage,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = spacing.minTouchTarget)
                    .semantics { testTag = SettingsTestTags.BTN_OPEN_RELEASES },
            ) {
                Icon(
                    imageVector = Icons.Rounded.OpenInBrowser,
                    contentDescription = null,
                    modifier = Modifier.size(spacing.iconSmall),
                )
                Spacer(modifier = Modifier.width(spacing.xs))
                Text(text = "在浏览器中查看 GitHub 发布页")
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun UpdateChannelDialog(
    updateState: AppUpdateUiState,
    onStartDownload: () -> Unit,
    onInstall: () -> Unit,
    onRequestPermission: () -> Unit,
    onCancelDownload: () -> Unit,
    onOpenReleasesPage: () -> Unit,
    onDismiss: () -> Unit,
) {
    val manifest = when (updateState) {
        is AppUpdateUiState.Available -> updateState.manifest
        is AppUpdateUiState.Downloading -> updateState.manifest
        is AppUpdateUiState.ReadyToInstall -> updateState.manifest
        is AppUpdateUiState.NeedsInstallPermission -> updateState.manifest
        else -> return
    }

    val colorScheme = MaterialTheme.colorScheme
    val semanticColors = MaterialTheme.semanticColors
    val spacing = MaterialTheme.spacing
    val isDownloading = updateState is AppUpdateUiState.Downloading

    val metaLine = buildString {
        if (manifest.versionCode > 0) {
            append("Build ")
            append(manifest.versionCode)
        }
        if (manifest.sizeBytes > 0L) {
            if (isNotEmpty()) append(" · ")
            append(UpdateManifestParser.formatFileSize(manifest.sizeBytes))
        }
        if (manifest.sourceLabel.isNotBlank()) {
            if (isNotEmpty()) append(" · ")
            append("经由 ")
            append(manifest.sourceLabel)
            if (manifest.sourceLatencyMs != null) {
                append(" ")
                append(manifest.sourceLatencyMs)
                append(" ms")
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!isDownloading) onDismiss() },
        shape = JwxtCornerShapes.dialog,
        containerColor = colorScheme.surfaceContainerHigh,
        icon = {
            Icon(
                imageVector = Icons.Rounded.SystemUpdate,
                contentDescription = null,
                tint = colorScheme.primary,
            )
        },
        title = {
            Text(
                text = "发现新版本 v${manifest.versionName}",
                style = MaterialTheme.typography.titleLarge.tabular(),
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(spacing.md),
            ) {
                if (metaLine.isNotBlank()) {
                    Text(
                        text = metaLine,
                        style = MaterialTheme.typography.labelMedium.tabular(),
                        color = colorScheme.onSurfaceVariant,
                    )
                }

                if (manifest.changelog.isNotBlank()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colorScheme.surfaceContainer, JwxtCornerShapes.codeBlock)
                            .padding(spacing.md),
                        verticalArrangement = Arrangement.spacedBy(spacing.xs),
                    ) {
                        Text(
                            text = "更新内容",
                            style = MaterialTheme.typography.labelMedium,
                            color = colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = manifest.changelog,
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.onSurface,
                        )
                    }
                }

                Text(
                    text = "采用同签名原地覆盖升级，更新前会自动刷新会话，保留现有 Cookie 与登录配置。",
                    style = MaterialTheme.typography.bodySmall,
                    color = semanticColors.success,
                )

                when (updateState) {
                    is AppUpdateUiState.Downloading -> {
                        val hasTotal = updateState.totalBytes > 0L
                        val progress = if (hasTotal) {
                            (updateState.downloadedBytes.toFloat() / updateState.totalBytes.toFloat())
                                .coerceIn(0f, 1f)
                        } else {
                            null
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                            if (progress != null && !updateState.probing && !updateState.verifying) {
                                LinearProgressIndicator(
                                    progress = { progress },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(spacing.xs),
                                    color = colorScheme.primary,
                                    trackColor = colorScheme.surfaceContainerHighest,
                                )
                            } else {
                                LinearProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(spacing.xs),
                                    color = colorScheme.primary,
                                    trackColor = colorScheme.surfaceContainerHighest,
                                )
                            }
                            val progressLabel = when {
                                updateState.probing -> "正在并发测速选最快的下载源…"
                                updateState.verifying -> "正在校验 SHA-256 指纹…"
                                else -> {
                                    val done = UpdateManifestParser.formatFileSize(updateState.downloadedBytes)
                                    val sourcePrefix = when {
                                        updateState.sourceLabel.isNotBlank() && updateState.latencyMs != null ->
                                            "${updateState.sourceLabel}（${updateState.latencyMs} ms）· "
                                        updateState.sourceLabel.isNotBlank() ->
                                            "${updateState.sourceLabel} · "
                                        else -> ""
                                    }
                                    if (hasTotal) {
                                        val total = UpdateManifestParser.formatFileSize(updateState.totalBytes)
                                        val percent = (progress!! * 100f).toInt()
                                        "${sourcePrefix}已下载 $done / $total（$percent%）"
                                    } else {
                                        "${sourcePrefix}已下载 $done"
                                    }
                                }
                            }
                            Text(
                                text = progressLabel,
                                style = MaterialTheme.typography.bodySmall.tabular(),
                                color = colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    is AppUpdateUiState.NeedsInstallPermission -> {
                        Text(
                            text = "安装包已通过 SHA-256 校验。请在系统设置中允许「保院教务系统」安装未知应用，返回后将自动继续。",
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.tertiary,
                        )
                    }
                    is AppUpdateUiState.ReadyToInstall -> {
                        Text(
                            text = "安装包已下载并通过 SHA-256 校验，点击下方按钮立即拉起系统安装界面。",
                            style = MaterialTheme.typography.bodySmall,
                            color = semanticColors.success,
                        )
                    }
                    is AppUpdateUiState.Available -> Unit
                    else -> Unit
                }
            }
        },
        confirmButton = {
            when (updateState) {
                is AppUpdateUiState.Available -> {
                    Button(
                        onClick = onStartDownload,
                        shape = JwxtCornerShapes.field,
                        modifier = Modifier
                            .heightIn(min = spacing.minTouchTarget)
                            .semantics {
                                testTagsAsResourceId = true
                                testTag = SettingsTestTags.BTN_START_UPDATE_DOWNLOAD
                            },
                    ) {
                        Text(text = "下载并安装")
                    }
                }
                is AppUpdateUiState.ReadyToInstall -> {
                    Button(
                        onClick = onInstall,
                        shape = JwxtCornerShapes.field,
                        modifier = Modifier
                            .heightIn(min = spacing.minTouchTarget)
                            .semantics {
                                testTagsAsResourceId = true
                                testTag = SettingsTestTags.BTN_START_UPDATE_DOWNLOAD
                            },
                    ) {
                        Text(text = "立即安装")
                    }
                }
                is AppUpdateUiState.NeedsInstallPermission -> {
                    Button(
                        onClick = onRequestPermission,
                        shape = JwxtCornerShapes.field,
                        modifier = Modifier
                            .heightIn(min = spacing.minTouchTarget)
                            .semantics {
                                testTagsAsResourceId = true
                                testTag = SettingsTestTags.BTN_START_UPDATE_DOWNLOAD
                            },
                    ) {
                        Text(text = "去授权安装")
                    }
                }
                is AppUpdateUiState.Downloading -> {
                    TextButton(
                        onClick = onOpenReleasesPage,
                        modifier = Modifier.heightIn(min = spacing.minTouchTarget),
                    ) {
                        Text(text = "前往发布页")
                    }
                }
                else -> Unit
            }
        },
        dismissButton = {
            if (isDownloading) {
                TextButton(
                    onClick = onCancelDownload,
                    modifier = Modifier
                        .heightIn(min = spacing.minTouchTarget)
                        .semantics {
                            testTagsAsResourceId = true
                            testTag = SettingsTestTags.BTN_CANCEL_UPDATE_DOWNLOAD
                        },
                ) {
                    Text(text = "取消下载")
                }
            } else {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .heightIn(min = spacing.minTouchTarget)
                        .semantics {
                            testTagsAsResourceId = true
                            testTag = SettingsTestTags.BTN_DISMISS_UPDATE_DIALOG
                        },
                ) {
                    Text(text = "暂不更新")
                }
            }
        },
    )
}

@Composable
private fun FirstLaunchBanner() {
    val colorScheme = MaterialTheme.colorScheme
    val spacing = MaterialTheme.spacing

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colorScheme.primaryContainer, JwxtCornerShapes.container)
            .padding(spacing.lg),
        horizontalArrangement = Arrangement.spacedBy(spacing.md),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = Icons.Rounded.Info,
            contentDescription = null,
            tint = colorScheme.onPrimaryContainer,
            modifier = Modifier
                .padding(top = spacing.xxs)
                .size(spacing.iconStandard),
        )
        Column(verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
            Text(
                text = "首次使用配置指引",
                style = MaterialTheme.typography.titleSmall,
                color = colorScheme.onPrimaryContainer,
            )
            Text(
                text = "填写入口地址并按序添加密码组（如网关 → 教务）。凭证仅存本机，不上传任何服务器。",
                style = MaterialTheme.typography.bodySmall,
                color = colorScheme.onPrimaryContainer,
            )
        }
    }
}

@Composable
private fun PasswordGroupRow(
    index: Int,
    totalCount: Int,
    group: PasswordGroup,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val spacing = MaterialTheme.spacing

    val accountSummary = if (group.username.isBlank()) {
        "纯密码验证（无账号）"
    } else {
        group.username
    }
    val selectorSummary = if (hasCustomSelectors(group)) "自定义选择器" else "智能识别"
    val canMoveUp = index > 0
    val canMoveDown = index < totalCount - 1

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = spacing.lg,
                end = spacing.xs,
                top = spacing.md,
                bottom = spacing.xs,
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = spacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            Box(
                modifier = Modifier
                    .sizeIn(minWidth = spacing.stepBadgeSize, minHeight = spacing.stepBadgeSize)
                    .background(colorScheme.primaryContainer, JwxtCornerShapes.stepBadge)
                    .padding(horizontal = spacing.xs, vertical = spacing.xxs),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = String.format(Locale.US, "%02d", index + 1),
                    style = MaterialTheme.jwxtTextStyles.stepBadge,
                    color = colorScheme.onPrimaryContainer,
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(spacing.xxs),
            ) {
                Text(
                    text = group.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "$accountSummary · $selectorSummary",
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = spacing.stepBadgeSize),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onMoveUp,
                    enabled = canMoveUp,
                    modifier = Modifier
                        .sizeIn(minWidth = spacing.minTouchTarget, minHeight = spacing.minTouchTarget)
                        .semantics { testTag = SettingsTestTags.btnMoveUp(index) },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowUpward,
                        contentDescription = "上移第 ${index + 1} 组",
                        modifier = Modifier.size(spacing.iconStandard),
                        tint = if (canMoveUp) {
                            colorScheme.onSurfaceVariant
                        } else {
                            colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                        },
                    )
                }
                IconButton(
                    onClick = onMoveDown,
                    enabled = canMoveDown,
                    modifier = Modifier
                        .sizeIn(minWidth = spacing.minTouchTarget, minHeight = spacing.minTouchTarget)
                        .semantics { testTag = SettingsTestTags.btnMoveDown(index) },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowDownward,
                        contentDescription = "下移第 ${index + 1} 组",
                        modifier = Modifier.size(spacing.iconStandard),
                        tint = if (canMoveDown) {
                            colorScheme.onSurfaceVariant
                        } else {
                            colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                        },
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onEdit,
                    modifier = Modifier
                        .sizeIn(minWidth = spacing.minTouchTarget, minHeight = spacing.minTouchTarget)
                        .semantics { testTag = SettingsTestTags.btnEdit(index) },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = "编辑 ${group.name}",
                        modifier = Modifier.size(spacing.iconStandard),
                        tint = colorScheme.primary,
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .sizeIn(minWidth = spacing.minTouchTarget, minHeight = spacing.minTouchTarget)
                        .semantics { testTag = SettingsTestTags.btnDelete(index) },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "删除 ${group.name}",
                        modifier = Modifier.size(spacing.iconStandard),
                        tint = colorScheme.error,
                    )
                }
            }
        }
    }
}
