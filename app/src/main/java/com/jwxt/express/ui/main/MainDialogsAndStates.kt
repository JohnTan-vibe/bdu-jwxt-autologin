package com.jwxt.express.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextAlign
import com.jwxt.express.ui.theme.JwxtCornerShapes
import com.jwxt.express.ui.theme.jwxtTextStyles
import com.jwxt.express.ui.theme.spacing
import com.jwxt.express.webview.JsDialogRequest

@Composable
fun UnconfiguredEmptyState(
    onConfigureClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val spacing = MaterialTheme.spacing

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colorScheme.surface)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = spacing.xxl, vertical = spacing.xxxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(spacing.xxxl * 2)
                .background(colorScheme.primaryContainer, JwxtCornerShapes.card),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Key,
                contentDescription = null,
                tint = colorScheme.onPrimaryContainer,
                modifier = Modifier.size(spacing.xxxl),
            )
        }

        Spacer(modifier = Modifier.height(spacing.xl))

        Text(
            text = "尚未配置教务入口",
            style = MaterialTheme.typography.headlineSmall,
            color = colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(spacing.sm))

        Text(
            text = "填写校园网入口地址并按顺序添加密码组后，即可自动完成多层登录跳转。所有信息仅保存在本机。",
            style = MaterialTheme.typography.bodyMedium,
            color = colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(spacing.xxl))

        Button(
            onClick = onConfigureClick,
            shape = JwxtCornerShapes.field,
            modifier = Modifier
                .heightIn(min = spacing.minTouchTarget)
                .semantics { testTag = MainTestTags.EMPTY_CONFIGURE_BTN },
        ) {
            Icon(
                imageVector = Icons.Rounded.Settings,
                contentDescription = null,
                modifier = Modifier.size(spacing.iconSmall),
            )
            Spacer(modifier = Modifier.width(spacing.sm))
            Text(text = "前往配置")
        }
    }
}

@Composable
fun WebLoadErrorState(
    error: WebLoadError,
    onRetryClick: () -> Unit,
    onOpenSettingsClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val spacing = MaterialTheme.spacing

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colorScheme.surface)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = spacing.xxl, vertical = spacing.xxxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(spacing.xxxl * 2)
                .background(colorScheme.errorContainer, JwxtCornerShapes.card),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.CloudOff,
                contentDescription = null,
                tint = colorScheme.onErrorContainer,
                modifier = Modifier.size(spacing.xxxl),
            )
        }

        Spacer(modifier = Modifier.height(spacing.xl))

        Text(
            text = "页面加载失败",
            style = MaterialTheme.typography.headlineSmall,
            color = colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(spacing.sm))

        Text(
            text = error.description,
            style = MaterialTheme.typography.bodyMedium,
            color = colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )

        if (error.url.isNotBlank()) {
            Spacer(modifier = Modifier.height(spacing.md))
            Text(
                text = error.url,
                style = MaterialTheme.jwxtTextStyles.monoUrl,
                color = colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colorScheme.surfaceContainerLow, JwxtCornerShapes.codeBlock)
                    .padding(spacing.md),
            )
        }

        Spacer(modifier = Modifier.height(spacing.xxl))

        Button(
            onClick = onRetryClick,
            shape = JwxtCornerShapes.field,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = spacing.minTouchTarget)
                .semantics { testTag = MainTestTags.ERROR_RETRY_BTN },
        ) {
            Icon(
                imageVector = Icons.Rounded.Refresh,
                contentDescription = null,
                modifier = Modifier.size(spacing.iconSmall),
            )
            Spacer(modifier = Modifier.width(spacing.sm))
            Text(text = "重试加载")
        }

        Spacer(modifier = Modifier.height(spacing.sm))

        OutlinedButton(
            onClick = onOpenSettingsClick,
            shape = JwxtCornerShapes.field,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = spacing.minTouchTarget)
                .semantics { testTag = MainTestTags.ERROR_SETTINGS_BTN },
        ) {
            Icon(
                imageVector = Icons.Rounded.Settings,
                contentDescription = null,
                modifier = Modifier.size(spacing.iconSmall),
            )
            Spacer(modifier = Modifier.width(spacing.sm))
            Text(text = "前往设置")
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SslErrorConfirmDialog(
    state: SslErrorDialogState,
    onCancel: () -> Unit,
    onProceed: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val spacing = MaterialTheme.spacing

    AlertDialog(
        onDismissRequest = onCancel,
        shape = JwxtCornerShapes.dialog,
        containerColor = colorScheme.surfaceContainerHigh,
        icon = {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = colorScheme.error,
                modifier = Modifier.size(spacing.iconLarge),
            )
        },
        title = {
            Text(
                text = "HTTPS 证书存在风险",
                style = MaterialTheme.typography.headlineSmall,
                color = colorScheme.onSurface,
            )
        },
        text = {
            Column(
                modifier = Modifier.semantics { testTagsAsResourceId = true },
                verticalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                Text(
                    text = state.host,
                    style = MaterialTheme.jwxtTextStyles.monoUrl,
                    color = colorScheme.onSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colorScheme.surfaceContainer, JwxtCornerShapes.codeBlock)
                        .padding(spacing.sm),
                )
                Text(
                    text = state.errorDescription,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colorScheme.error,
                )
                Text(
                    text = "部分校园网内网或旧版教务系统使用自签名证书。仅在确认该地址属于学校可信服务时继续访问。",
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onCancel,
                shape = JwxtCornerShapes.field,
                modifier = Modifier
                    .heightIn(min = spacing.minTouchTarget)
                    .semantics {
                        testTagsAsResourceId = true
                        testTag = MainTestTags.SSL_DIALOG_CANCEL
                    },
            ) {
                Text(text = "取消访问")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onProceed,
                modifier = Modifier
                    .heightIn(min = spacing.minTouchTarget)
                    .semantics {
                        testTagsAsResourceId = true
                        testTag = MainTestTags.SSL_DIALOG_PROCEED
                    },
            ) {
                Text(
                    text = "继续访问",
                    color = colorScheme.error,
                )
            }
        },
    )
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun JsDialogHost(
    request: JsDialogRequest,
    onDismiss: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val spacing = MaterialTheme.spacing

    when (request) {
        is JsDialogRequest.Alert -> {
            AlertDialog(
                onDismissRequest = {
                    request.onConfirm()
                    onDismiss()
                },
                shape = JwxtCornerShapes.dialog,
                containerColor = colorScheme.surfaceContainerHigh,
                title = {
                    Text(
                        text = "页面提示",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                text = {
                    Text(
                        text = request.message,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            request.onConfirm()
                            onDismiss()
                        },
                        shape = JwxtCornerShapes.field,
                        modifier = Modifier
                            .heightIn(min = spacing.minTouchTarget)
                            .semantics {
                                testTagsAsResourceId = true
                                testTag = MainTestTags.JS_DIALOG_CONFIRM
                            },
                    ) {
                        Text(text = "确定")
                    }
                },
            )
        }

        is JsDialogRequest.Confirm -> {
            AlertDialog(
                onDismissRequest = {
                    request.onCancel()
                    onDismiss()
                },
                shape = JwxtCornerShapes.dialog,
                containerColor = colorScheme.surfaceContainerHigh,
                title = {
                    Text(
                        text = "请确认操作",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                text = {
                    Text(
                        text = request.message,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            request.onConfirm()
                            onDismiss()
                        },
                        shape = JwxtCornerShapes.field,
                        modifier = Modifier
                            .heightIn(min = spacing.minTouchTarget)
                            .semantics {
                                testTagsAsResourceId = true
                                testTag = MainTestTags.JS_DIALOG_CONFIRM
                            },
                    ) {
                        Text(text = "确定")
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            request.onCancel()
                            onDismiss()
                        },
                        modifier = Modifier
                            .heightIn(min = spacing.minTouchTarget)
                            .semantics {
                                testTagsAsResourceId = true
                                testTag = MainTestTags.JS_DIALOG_CANCEL
                            },
                    ) {
                        Text(text = "取消")
                    }
                },
            )
        }

        is JsDialogRequest.Prompt -> {
            var inputText by remember(request) { mutableStateOf(request.defaultValue) }
            AlertDialog(
                onDismissRequest = {
                    request.onCancel()
                    onDismiss()
                },
                shape = JwxtCornerShapes.dialog,
                containerColor = colorScheme.surfaceContainerHigh,
                title = {
                    Text(
                        text = "页面输入",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(spacing.md)) {
                        if (request.message.isNotBlank()) {
                            Text(
                                text = request.message,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        OutlinedTextField(
                            value = inputText,
                            onValueChange = { inputText = it },
                            singleLine = true,
                            shape = JwxtCornerShapes.field,
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics {
                                    testTagsAsResourceId = true
                                    testTag = MainTestTags.JS_DIALOG_PROMPT_INPUT
                                },
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            request.onConfirm(inputText)
                            onDismiss()
                        },
                        shape = JwxtCornerShapes.field,
                        modifier = Modifier
                            .heightIn(min = spacing.minTouchTarget)
                            .semantics {
                                testTagsAsResourceId = true
                                testTag = MainTestTags.JS_DIALOG_CONFIRM
                            },
                    ) {
                        Text(text = "确定")
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            request.onCancel()
                            onDismiss()
                        },
                        modifier = Modifier
                            .heightIn(min = spacing.minTouchTarget)
                            .semantics {
                                testTagsAsResourceId = true
                                testTag = MainTestTags.JS_DIALOG_CANCEL
                            },
                    ) {
                        Text(text = "取消")
                    }
                },
            )
        }
    }
}
