package com.jwxt.express.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.PauseCircleOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.ExperimentalComposeUiApi
import com.jwxt.express.core.AutoLoginStatus
import com.jwxt.express.core.StepSnapshot
import com.jwxt.express.core.StepState
import com.jwxt.express.ui.theme.JwxtCornerShapes
import com.jwxt.express.ui.theme.jwxtTextStyles
import com.jwxt.express.ui.theme.semanticColors
import com.jwxt.express.ui.theme.spacing
import com.jwxt.express.ui.theme.tabular
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun DiagnosticsBottomSheet(
    uiState: MainScreenUiState,
    onDismiss: () -> Unit,
    onCopyUrl: (String) -> Unit,
    onRerun: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val colorScheme = MaterialTheme.colorScheme
    val spacing = MaterialTheme.spacing
    val displayedUrl = uiState.currentUrl.ifBlank { uiState.entryUrl }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = JwxtCornerShapes.sheetTop,
        containerColor = colorScheme.surfaceContainerHigh,
        contentColor = colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .semantics {
                    testTagsAsResourceId = true
                    testTag = MainTestTags.DIAGNOSTICS_SHEET
                }
                .verticalScroll(rememberScrollState())
                .padding(horizontal = spacing.screenHorizontal)
                .padding(bottom = spacing.xl)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(spacing.lg),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                Text(
                    text = "自动登录诊断",
                    style = MaterialTheme.typography.titleLarge,
                    color = colorScheme.onSurface,
                )
                if (uiState.pageTitle.isNotBlank()) {
                    Text(
                        text = uiState.pageTitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            StatusSummaryBanner(status = uiState.status)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colorScheme.surfaceContainer, JwxtCornerShapes.container)
                    .padding(horizontal = spacing.lg, vertical = spacing.md),
                verticalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                val autoEnterLabel = when {
                    uiState.autoEnterTarget.isBlank() -> "自动进入目标：未设置"
                    uiState.autoEnterClaimed -> "自动进入目标：${uiState.autoEnterTarget}（已触发进入）"
                    uiState.autoEnterPending -> "自动进入目标：${uiState.autoEnterTarget}（等待页面匹配卡片）"
                    else -> "自动进入目标：${uiState.autoEnterTarget}（未启用）"
                }
                val autoEnterColor = when {
                    uiState.autoEnterClaimed -> MaterialTheme.semanticColors.success
                    uiState.autoEnterPending -> colorScheme.tertiary
                    else -> colorScheme.onSurfaceVariant
                }
                Text(
                    text = autoEnterLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = autoEnterColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (uiState.popupDismissCount > 0) {
                    Text(
                        text = "本次会话已自动关闭 ${uiState.popupDismissCount} 次干扰弹窗",
                        style = MaterialTheme.typography.bodySmall.tabular(),
                        color = MaterialTheme.semanticColors.success,
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                Text(
                    text = "当前页面",
                    style = MaterialTheme.jwxtTextStyles.sectionLabel,
                    color = colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colorScheme.surfaceContainer, JwxtCornerShapes.codeBlock)
                        .padding(start = spacing.md, top = spacing.sm, bottom = spacing.sm, end = spacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        SelectionContainer {
                            Text(
                                text = displayedUrl.ifBlank { "尚未加载页面" },
                                style = MaterialTheme.jwxtTextStyles.monoUrl,
                                color = colorScheme.onSurface,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    IconButton(
                        onClick = { if (displayedUrl.isNotBlank()) onCopyUrl(displayedUrl) },
                        enabled = displayedUrl.isNotBlank(),
                        modifier = Modifier
                            .sizeIn(
                                minWidth = spacing.minTouchTarget,
                                minHeight = spacing.minTouchTarget,
                            )
                            .semantics { testTag = MainTestTags.BTN_COPY_URL },
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "复制当前网址",
                            modifier = Modifier.size(spacing.iconStandard),
                            tint = if (displayedUrl.isNotBlank()) {
                                colorScheme.primary
                            } else {
                                colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                            },
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                Text(
                    text = "执行步骤（${uiState.steps.size} 组）",
                    style = MaterialTheme.jwxtTextStyles.sectionLabel.tabular(),
                    color = colorScheme.onSurfaceVariant,
                )
                if (uiState.steps.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colorScheme.surfaceContainer, JwxtCornerShapes.container)
                            .padding(spacing.lg),
                    ) {
                        Text(
                            text = "尚未配置密码组，请前往配置页添加。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colorScheme.surfaceContainer, JwxtCornerShapes.container),
                    ) {
                        uiState.steps.forEachIndexed { index, step ->
                            StepTimelineRow(step = step)
                            if (index < uiState.steps.lastIndex) {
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

            if (uiState.userAgent.isNotBlank()) {
                val wvStripped = !Regex(";\\s*wv\\b", RegexOption.IGNORE_CASE).containsMatchIn(uiState.userAgent)
                Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                    Text(
                        text = if (wvStripped) "浏览器标识 UA（已移除 ; wv）" else "浏览器标识 UA",
                        style = MaterialTheme.jwxtTextStyles.sectionLabel,
                        color = colorScheme.onSurfaceVariant,
                    )
                    SelectionContainer {
                        Text(
                            text = uiState.userAgent,
                            style = MaterialTheme.jwxtTextStyles.monoCode,
                            color = colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(colorScheme.surfaceContainer, JwxtCornerShapes.codeBlock)
                                .padding(spacing.md),
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                Button(
                    onClick = onRerun,
                    enabled = uiState.isConfigured,
                    shape = JwxtCornerShapes.field,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = spacing.minTouchTarget)
                        .semantics { testTag = MainTestTags.BTN_DIAGNOSTICS_RERUN },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(spacing.iconSmall),
                    )
                    Spacer(modifier = Modifier.width(spacing.sm))
                    Text(text = "重新执行自动登录")
                }

                OutlinedButton(
                    onClick = onOpenSettings,
                    shape = JwxtCornerShapes.field,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = spacing.minTouchTarget)
                        .semantics { testTag = MainTestTags.BTN_DIAGNOSTICS_SETTINGS },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = null,
                        modifier = Modifier.size(spacing.iconSmall),
                    )
                    Spacer(modifier = Modifier.width(spacing.sm))
                    Text(text = "打开配置页")
                }
            }
        }
    }
}

@Composable
private fun StatusSummaryBanner(status: AutoLoginStatus) {
    val colorScheme = MaterialTheme.colorScheme
    val semanticColors = MaterialTheme.semanticColors
    val spacing = MaterialTheme.spacing

    val icon: ImageVector
    val title: String
    val detail: String
    val containerColor: Color
    val contentColor: Color

    when (status) {
        AutoLoginStatus.Idle -> {
            icon = Icons.Rounded.Schedule
            title = "已就绪"
            detail = "检测到登录表单后将按顺序自动填充并提交。"
            containerColor = semanticColors.neutralContainer
            contentColor = semanticColors.onNeutralContainer
        }
        AutoLoginStatus.Disabled -> {
            icon = Icons.Rounded.PauseCircleOutline
            title = "手动模式"
            detail = "自动登录总开关已关闭。如需本次执行，可点击下方按钮手动触发。"
            containerColor = semanticColors.neutralContainer
            contentColor = semanticColors.onNeutralContainer
        }
        AutoLoginStatus.NeedsConfig -> {
            icon = Icons.Rounded.Tune
            title = "待配置"
            detail = "请先填写教务入口地址并至少添加一组密码。"
            containerColor = semanticColors.warningContainer
            contentColor = semanticColors.onWarningContainer
        }
        is AutoLoginStatus.Running -> {
            icon = Icons.Rounded.PlayArrow
            title = "自动登录 ${status.stepNumber}/${status.totalSteps}"
            detail = "当前层：${status.groupName}"
            containerColor = colorScheme.tertiaryContainer
            contentColor = colorScheme.onTertiaryContainer
        }
        is AutoLoginStatus.EnteringTarget -> {
            icon = Icons.Rounded.PlayArrow
            title = "正在进入目标"
            detail = "目标入口：${status.targetName}"
            containerColor = colorScheme.tertiaryContainer
            contentColor = colorScheme.onTertiaryContainer
        }
        is AutoLoginStatus.Completed -> {
            icon = Icons.Rounded.CheckCircle
            title = "已完成 ${status.totalSteps}/${status.totalSteps}"
            detail = "全部配置层已执行完毕，当前页面未检测到残留密码输入框。"
            containerColor = semanticColors.successContainer
            contentColor = semanticColors.onSuccessContainer
        }
        is AutoLoginStatus.StoppedAntiLockout -> {
            icon = Icons.Rounded.WarningAmber
            title = "已停手（防锁号保护）"
            detail = "已按序尝试全部 ${status.totalSteps} 层（最后一层：${status.lastGroupName}），但页面仍显示密码框。为避免误锁账号已自动停止重试，请核对密码或手动登录。"
            containerColor = colorScheme.errorContainer
            contentColor = colorScheme.onErrorContainer
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(containerColor, JwxtCornerShapes.container)
            .padding(spacing.lg),
        horizontalArrangement = Arrangement.spacedBy(spacing.md),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier
                .padding(top = spacing.xxs)
                .size(spacing.iconStandard),
        )
        Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.tabular(),
                color = contentColor,
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = contentColor,
            )
        }
    }
}

@Composable
private fun StepTimelineRow(step: StepSnapshot) {
    val colorScheme = MaterialTheme.colorScheme
    val semanticColors = MaterialTheme.semanticColors
    val spacing = MaterialTheme.spacing

    val timeFormatter = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    val timeLabel = remember(step.claimedAtMs) {
        step.claimedAtMs?.let { timeFormatter.format(Date(it)) }
    }

    val badgeContainer: Color
    val badgeContent: Color
    val stateIcon: ImageVector
    val stateLabel: String
    val stateColor: Color

    when (step.state) {
        StepState.PENDING -> {
            badgeContainer = colorScheme.surfaceContainerHighest
            badgeContent = colorScheme.onSurfaceVariant
            stateIcon = Icons.Rounded.Schedule
            stateLabel = "待执行"
            stateColor = colorScheme.onSurfaceVariant
        }
        StepState.ACTIVE -> {
            badgeContainer = colorScheme.tertiaryContainer
            badgeContent = colorScheme.onTertiaryContainer
            stateIcon = Icons.Rounded.PlayArrow
            stateLabel = "执行中"
            stateColor = colorScheme.tertiary
        }
        StepState.SUBMITTED -> {
            badgeContainer = semanticColors.successContainer
            badgeContent = semanticColors.onSuccessContainer
            stateIcon = Icons.Rounded.CheckCircle
            stateLabel = "已提交"
            stateColor = semanticColors.success
        }
        StepState.STOPPED -> {
            badgeContainer = colorScheme.errorContainer
            badgeContent = colorScheme.onErrorContainer
            stateIcon = Icons.Rounded.WarningAmber
            stateLabel = "已停手"
            stateColor = colorScheme.error
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.lg, vertical = spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        Box(
            modifier = Modifier
                .sizeIn(minWidth = spacing.stepBadgeSize, minHeight = spacing.stepBadgeSize)
                .background(badgeContainer, JwxtCornerShapes.stepBadge)
                .padding(horizontal = spacing.xs, vertical = spacing.xxs),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = String.format(Locale.US, "%02d", step.stepNumber),
                style = MaterialTheme.jwxtTextStyles.stepBadge,
                color = badgeContent,
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(spacing.xxs),
        ) {
            Text(
                text = step.groupName,
                style = MaterialTheme.typography.titleSmall,
                color = colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (timeLabel != null) {
                Text(
                    text = "触发时间 $timeLabel",
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = colorScheme.onSurfaceVariant,
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            Icon(
                imageVector = stateIcon,
                contentDescription = null,
                tint = stateColor,
                modifier = Modifier.size(spacing.iconSmall),
            )
            Text(
                text = stateLabel,
                style = MaterialTheme.typography.labelMedium,
                color = stateColor,
            )
        }
    }
}
