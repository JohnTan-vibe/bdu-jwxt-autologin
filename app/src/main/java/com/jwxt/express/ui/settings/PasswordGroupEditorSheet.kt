package com.jwxt.express.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import com.jwxt.express.data.PasswordGroup
import com.jwxt.express.ui.theme.JwxtCornerShapes
import com.jwxt.express.ui.theme.JwxtMotion
import com.jwxt.express.ui.theme.LocalReducedMotion
import com.jwxt.express.ui.theme.jwxtTextStyles
import com.jwxt.express.ui.theme.spacing
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun PasswordGroupEditorSheet(
    initialGroup: PasswordGroup?,
    onDismiss: () -> Unit,
    onSave: (PasswordGroup) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val colorScheme = MaterialTheme.colorScheme
    val spacing = MaterialTheme.spacing
    val reducedMotion = LocalReducedMotion.current

    var name by rememberSaveable(initialGroup?.id) { mutableStateOf(initialGroup?.name.orEmpty()) }
    var username by rememberSaveable(initialGroup?.id) { mutableStateOf(initialGroup?.username.orEmpty()) }
    var password by rememberSaveable(initialGroup?.id) { mutableStateOf(initialGroup?.password.orEmpty()) }
    var passwordVisible by rememberSaveable(initialGroup?.id) { mutableStateOf(false) }

    var selectorsExpanded by rememberSaveable(initialGroup?.id) {
        mutableStateOf(initialGroup?.let(::hasCustomSelectors) == true)
    }
    var usernameSelector by rememberSaveable(initialGroup?.id) {
        mutableStateOf(initialGroup?.usernameSelector.orEmpty())
    }
    var passwordSelector by rememberSaveable(initialGroup?.id) {
        mutableStateOf(initialGroup?.passwordSelector.orEmpty())
    }
    var submitSelector by rememberSaveable(initialGroup?.id) {
        mutableStateOf(initialGroup?.submitSelector.orEmpty())
    }

    var nameError by rememberSaveable(initialGroup?.id) { mutableStateOf<String?>(null) }
    var passwordError by rememberSaveable(initialGroup?.id) { mutableStateOf<String?>(null) }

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
                .semantics { testTagsAsResourceId = true }
                .imePadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = spacing.screenHorizontal)
                .padding(bottom = spacing.xl),
            verticalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            Text(
                text = if (initialGroup == null) "添加密码组" else "编辑密码组",
                style = MaterialTheme.typography.titleLarge,
                color = colorScheme.onSurface,
            )

            OutlinedTextField(
                value = name,
                onValueChange = {
                    name = it
                    if (nameError != null && it.isNotBlank()) nameError = null
                },
                label = { Text(text = "分组名称") },
                placeholder = { Text(text = "例如：校园网网关、教务系统") },
                singleLine = true,
                isError = nameError != null,
                supportingText = nameError?.let { error ->
                    {
                        InlineFieldError(message = error)
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                shape = JwxtCornerShapes.field,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { testTag = SettingsTestTags.INPUT_GROUP_NAME },
            )

            OutlinedTextField(
                value = username,
                onValueChange = { username = it },
                label = { Text(text = "账号/学号（可选，纯密码层留空）") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Text,
                    imeAction = ImeAction.Next,
                ),
                shape = JwxtCornerShapes.field,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { testTag = SettingsTestTags.INPUT_GROUP_USERNAME },
            )

            OutlinedTextField(
                value = password,
                onValueChange = {
                    password = it
                    if (passwordError != null && it.isNotEmpty()) passwordError = null
                },
                label = { Text(text = "密码") },
                singleLine = true,
                isError = passwordError != null,
                visualTransformation = if (passwordVisible) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                trailingIcon = {
                    IconButton(
                        onClick = { passwordVisible = !passwordVisible },
                        modifier = Modifier.semantics {
                            testTag = SettingsTestTags.BTN_TOGGLE_PASSWORD
                        },
                    ) {
                        Icon(
                            imageVector = if (passwordVisible) {
                                Icons.Rounded.VisibilityOff
                            } else {
                                Icons.Rounded.Visibility
                            },
                            contentDescription = if (passwordVisible) "隐藏密码" else "显示密码",
                        )
                    }
                },
                supportingText = passwordError?.let { error ->
                    {
                        InlineFieldError(message = error)
                    }
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done,
                ),
                shape = JwxtCornerShapes.field,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { testTag = SettingsTestTags.INPUT_GROUP_PASSWORD },
            )

            HorizontalDivider(
                thickness = spacing.dividerThickness,
                color = colorScheme.outlineVariant,
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = spacing.minTouchTarget)
                    .clickable { selectorsExpanded = !selectorsExpanded }
                    .semantics { testTag = SettingsTestTags.BTN_TOGGLE_SELECTORS }
                    .padding(vertical = spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Code,
                    contentDescription = null,
                    tint = colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(spacing.iconStandard),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "高级：自定义 CSS 选择器",
                        style = MaterialTheme.typography.titleSmall,
                        color = colorScheme.onSurface,
                    )
                    Text(
                        text = "留空则自动智能识别",
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant,
                    )
                }
                Icon(
                    imageVector = if (selectorsExpanded) {
                        Icons.Rounded.ExpandLess
                    } else {
                        Icons.Rounded.ExpandMore
                    },
                    contentDescription = if (selectorsExpanded) "收起高级选择器" else "展开高级选择器",
                    tint = colorScheme.onSurfaceVariant,
                )
            }

            AnimatedVisibility(
                visible = selectorsExpanded,
                enter = fadeIn(
                    animationSpec = JwxtMotion.tweenSpec(
                        durationMs = JwxtMotion.Short3,
                        reducedMotion = reducedMotion,
                    ),
                ) + expandVertically(
                    animationSpec = JwxtMotion.tweenSpec(
                        durationMs = JwxtMotion.Medium1,
                        easing = JwxtMotion.StandardDecelerate,
                        reducedMotion = reducedMotion,
                    ),
                ),
                exit = fadeOut(
                    animationSpec = JwxtMotion.tweenSpec(
                        durationMs = JwxtMotion.Short2,
                        reducedMotion = reducedMotion,
                    ),
                ) + shrinkVertically(
                    animationSpec = JwxtMotion.tweenSpec(
                        durationMs = JwxtMotion.Short3,
                        easing = JwxtMotion.Standard,
                        reducedMotion = reducedMotion,
                    ),
                ),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(spacing.md)) {
                    OutlinedTextField(
                        value = usernameSelector,
                        onValueChange = { usernameSelector = it },
                        label = { Text(text = "账号框选择器") },
                        placeholder = { Text(text = "#username", style = MaterialTheme.jwxtTextStyles.monoSelector) },
                        textStyle = MaterialTheme.jwxtTextStyles.monoSelector,
                        singleLine = true,
                        shape = JwxtCornerShapes.field,
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { testTag = SettingsTestTags.INPUT_SELECTOR_USERNAME },
                    )
                    OutlinedTextField(
                        value = passwordSelector,
                        onValueChange = { passwordSelector = it },
                        label = { Text(text = "密码框选择器") },
                        placeholder = { Text(text = "#password", style = MaterialTheme.jwxtTextStyles.monoSelector) },
                        textStyle = MaterialTheme.jwxtTextStyles.monoSelector,
                        singleLine = true,
                        shape = JwxtCornerShapes.field,
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { testTag = SettingsTestTags.INPUT_SELECTOR_PASSWORD },
                    )
                    OutlinedTextField(
                        value = submitSelector,
                        onValueChange = { submitSelector = it },
                        label = { Text(text = "登录按钮选择器") },
                        placeholder = { Text(text = "button[type=submit]", style = MaterialTheme.jwxtTextStyles.monoSelector) },
                        textStyle = MaterialTheme.jwxtTextStyles.monoSelector,
                        singleLine = true,
                        shape = JwxtCornerShapes.field,
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { testTag = SettingsTestTags.INPUT_SELECTOR_SUBMIT },
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = spacing.sm),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .heightIn(min = spacing.minTouchTarget)
                        .semantics { testTag = SettingsTestTags.BTN_CANCEL_GROUP },
                ) {
                    Text(text = "取消")
                }
                Spacer(modifier = Modifier.width(spacing.sm))
                Button(
                    onClick = {
                        val trimmedName = name.trim()
                        val validName = trimmedName.isNotEmpty()
                        val validPassword = password.isNotEmpty()
                        nameError = if (validName) null else "请输入分组名称"
                        passwordError = if (validPassword) null else "请输入密码"
                        if (!validName || !validPassword) return@Button

                        onSave(
                            PasswordGroup(
                                id = initialGroup?.id ?: UUID.randomUUID().toString(),
                                name = trimmedName,
                                username = username.trim(),
                                password = password,
                                usernameSelector = usernameSelector.trim(),
                                passwordSelector = passwordSelector.trim(),
                                submitSelector = submitSelector.trim(),
                            ),
                        )
                    },
                    shape = JwxtCornerShapes.field,
                    modifier = Modifier
                        .heightIn(min = spacing.minTouchTarget)
                        .semantics { testTag = SettingsTestTags.BTN_SAVE_GROUP },
                ) {
                    Text(text = "保存分组")
                }
            }
        }
    }
}

@Composable
internal fun InlineFieldError(message: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.xs),
    ) {
        Icon(
            imageVector = Icons.Rounded.ErrorOutline,
            contentDescription = null,
            modifier = Modifier.size(MaterialTheme.spacing.iconSmall),
            tint = MaterialTheme.colorScheme.error,
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
}
