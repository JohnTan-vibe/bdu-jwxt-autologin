package com.jwxt.express.ui.main

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PauseCircleOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import com.jwxt.express.core.AutoLoginStatus
import com.jwxt.express.ui.theme.JwxtCornerShapes
import com.jwxt.express.ui.theme.JwxtMotion
import com.jwxt.express.ui.theme.LocalReducedMotion
import com.jwxt.express.ui.theme.jwxtTextStyles
import com.jwxt.express.ui.theme.semanticColors
import com.jwxt.express.ui.theme.spacing

private data class StatusPillVisuals(
    val label: String,
    val accessibleDescription: String,
    val containerColor: Color,
    val contentColor: Color,
    val indicatorDotColor: Color? = null,
    val showPulse: Boolean = false,
)

@Composable
fun MainTopBar(
    status: AutoLoginStatus,
    progress: Int,
    isLoading: Boolean,
    canGoBack: Boolean,
    isConfigured: Boolean,
    onBackClick: () -> Unit,
    onRefreshOrStopClick: () -> Unit,
    onStatusPillClick: () -> Unit,
    onRerunClick: () -> Unit,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val spacing = MaterialTheme.spacing

    Surface(
        color = colorScheme.surfaceContainerLow,
        contentColor = colorScheme.onSurface,
        modifier = modifier.fillMaxWidth(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = spacing.topBarHeight)
                    .padding(horizontal = spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onBackClick,
                    enabled = canGoBack,
                    modifier = Modifier
                        .sizeIn(
                            minWidth = spacing.minTouchTarget,
                            minHeight = spacing.topBarMinHeight,
                        )
                        .semantics { testTag = MainTestTags.BTN_BACK },
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "返回上一页",
                        modifier = Modifier.size(spacing.iconStandard),
                        tint = if (canGoBack) {
                            colorScheme.onSurface
                        } else {
                            colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                        },
                    )
                }

                IconButton(
                    onClick = onRefreshOrStopClick,
                    enabled = isConfigured,
                    modifier = Modifier
                        .sizeIn(
                            minWidth = spacing.minTouchTarget,
                            minHeight = spacing.topBarMinHeight,
                        )
                        .semantics { testTag = MainTestTags.BTN_REFRESH },
                ) {
                    Icon(
                        imageVector = if (isLoading) Icons.Rounded.Close else Icons.Rounded.Refresh,
                        contentDescription = if (isLoading) "停止加载" else "刷新页面",
                        modifier = Modifier.size(spacing.iconStandard),
                        tint = if (isConfigured) {
                            colorScheme.onSurface
                        } else {
                            colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                        },
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = spacing.xs),
                    contentAlignment = Alignment.Center,
                ) {
                    AutoLoginStatusPill(
                        status = status,
                        onClick = onStatusPillClick,
                    )
                }

                IconButton(
                    onClick = onRerunClick,
                    enabled = isConfigured,
                    modifier = Modifier
                        .sizeIn(
                            minWidth = spacing.minTouchTarget,
                            minHeight = spacing.topBarMinHeight,
                        )
                        .semantics { testTag = MainTestTags.BTN_RERUN },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "重新执行自动登录",
                        modifier = Modifier.size(spacing.iconStandard),
                        tint = if (isConfigured) {
                            colorScheme.primary
                        } else {
                            colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                        },
                    )
                }

                IconButton(
                    onClick = onSettingsClick,
                    modifier = Modifier
                        .sizeIn(
                            minWidth = spacing.minTouchTarget,
                            minHeight = spacing.topBarMinHeight,
                        )
                        .semantics { testTag = MainTestTags.BTN_SETTINGS },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = "打开设置",
                        modifier = Modifier.size(spacing.iconStandard),
                        tint = colorScheme.onSurface,
                    )
                }
            }

            HorizontalDivider(
                modifier = Modifier.align(Alignment.BottomCenter),
                thickness = spacing.dividerThickness,
                color = colorScheme.outlineVariant,
            )

            if (isLoading && progress in 1..99) {
                LinearProgressIndicator(
                    progress = { progress / 100f },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(spacing.progressHeight),
                    color = colorScheme.primary,
                    trackColor = colorScheme.surfaceContainerHigh,
                    strokeCap = StrokeCap.Butt,
                    gapSize = spacing.none,
                    drawStopIndicator = {},
                )
            }
        }
    }
}

@Composable
private fun AutoLoginStatusPill(
    status: AutoLoginStatus,
    onClick: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val semanticColors = MaterialTheme.semanticColors
    val spacing = MaterialTheme.spacing
    val reducedMotion = LocalReducedMotion.current

    val visuals = when (status) {
        AutoLoginStatus.Idle -> StatusPillVisuals(
            label = "已就绪",
            accessibleDescription = "自动登录已就绪，点击查看详情",
            containerColor = semanticColors.neutralContainer,
            contentColor = semanticColors.onNeutralContainer,
        )
        AutoLoginStatus.Disabled -> StatusPillVisuals(
            label = "手动模式",
            accessibleDescription = "自动登录已关闭，当前为手动模式，点击查看详情",
            containerColor = semanticColors.neutralContainer,
            contentColor = semanticColors.onNeutralContainer,
        )
        AutoLoginStatus.NeedsConfig -> StatusPillVisuals(
            label = "待配置",
            accessibleDescription = "尚未配置教务入口或密码组，点击查看详情",
            containerColor = semanticColors.warningContainer,
            contentColor = semanticColors.onWarningContainer,
        )
        is AutoLoginStatus.Running -> StatusPillVisuals(
            label = "自动登录 ${status.stepNumber}/${status.totalSteps}",
            accessibleDescription = "正在执行第 ${status.stepNumber} 层自动登录，共 ${status.totalSteps} 层：${status.groupName}",
            containerColor = colorScheme.tertiaryContainer,
            contentColor = colorScheme.onTertiaryContainer,
            indicatorDotColor = colorScheme.tertiary,
            showPulse = true,
        )
        is AutoLoginStatus.EnteringTarget -> StatusPillVisuals(
            label = "正在进入目标",
            accessibleDescription = "正在自动进入目标入口：${status.targetName}，点击查看详情",
            containerColor = colorScheme.tertiaryContainer,
            contentColor = colorScheme.onTertiaryContainer,
            indicatorDotColor = colorScheme.tertiary,
            showPulse = true,
        )
        is AutoLoginStatus.Completed -> StatusPillVisuals(
            label = "已完成 ${status.totalSteps}/${status.totalSteps}",
            accessibleDescription = "自动登录已完成，共 ${status.totalSteps} 层，点击查看详情",
            containerColor = semanticColors.successContainer,
            contentColor = semanticColors.onSuccessContainer,
        )
        is AutoLoginStatus.StoppedAntiLockout -> StatusPillVisuals(
            label = "已停手(防锁号)",
            accessibleDescription = "已尝试全部 ${status.totalSteps} 层但仍停留在登录页，已停止重试以防锁号，点击查看详情",
            containerColor = colorScheme.errorContainer,
            contentColor = colorScheme.onErrorContainer,
        )
    }

    val containerColor by animateColorAsState(
        targetValue = visuals.containerColor,
        animationSpec = JwxtMotion.tweenSpec(
            durationMs = JwxtMotion.Short3,
            easing = JwxtMotion.Standard,
            reducedMotion = reducedMotion,
        ),
        label = "statusPillContainer",
    )
    val contentColor by animateColorAsState(
        targetValue = visuals.contentColor,
        animationSpec = JwxtMotion.tweenSpec(
            durationMs = JwxtMotion.Short3,
            easing = JwxtMotion.Standard,
            reducedMotion = reducedMotion,
        ),
        label = "statusPillContent",
    )

    val dotAlpha = if (visuals.showPulse && !reducedMotion) {
        val transition = rememberInfiniteTransition(label = "runningDotPulse")
        val animated by transition.animateFloat(
            initialValue = 1f,
            targetValue = 0.55f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = JwxtMotion.Long1 * 2, easing = JwxtMotion.Standard),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "runningDotAlpha",
        )
        animated
    } else {
        1f
    }

    Box(
        modifier = Modifier
            .heightIn(min = spacing.topBarMinHeight)
            .clip(JwxtCornerShapes.pill)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {
                testTag = MainTestTags.BTN_STATUS_PILL
                role = Role.Button
                contentDescription = visuals.accessibleDescription
                stateDescription = visuals.label
            },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = spacing.statusPillHeight)
                .background(containerColor, JwxtCornerShapes.pill)
                .padding(horizontal = spacing.md, vertical = spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (visuals.indicatorDotColor != null) {
                Box(
                    modifier = Modifier
                        .size(spacing.sm)
                        .alpha(dotAlpha)
                        .background(visuals.indicatorDotColor, CircleShape),
                )
            } else {
                val icon = when (status) {
                    AutoLoginStatus.Idle -> Icons.Rounded.Schedule
                    AutoLoginStatus.Disabled -> Icons.Rounded.PauseCircleOutline
                    AutoLoginStatus.NeedsConfig -> Icons.Rounded.Tune
                    is AutoLoginStatus.Completed -> Icons.Rounded.CheckCircle
                    is AutoLoginStatus.StoppedAntiLockout -> Icons.Rounded.WarningAmber
                    is AutoLoginStatus.Running,
                    is AutoLoginStatus.EnteringTarget,
                    -> Icons.Rounded.PlayArrow
                }
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(spacing.iconSmall),
                )
            }

            Spacer(modifier = Modifier.width(spacing.xs))

            Text(
                text = visuals.label,
                style = MaterialTheme.jwxtTextStyles.statusPill,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
