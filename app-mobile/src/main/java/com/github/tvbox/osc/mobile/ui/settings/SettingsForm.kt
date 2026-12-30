package com.github.tvbox.osc.mobile.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay

/*
 * 设置里的表单弹窗（新增接口、新增直播源……）：一套统一的高级感外观。
 *
 * - 大圆角卡片 + 顶部一层强调色的淡光晕，头部是彩色图标块 + 标题 + 一句说明，右上角关闭；
 * - 输入框是「标签在上、浅色填充、聚焦时强调色描边」，错误直接写在框下面，不再弹 Toast；
 * - 底部两颗等高大按钮：次要「取消」+ 主要「保存」，保存中按钮里转圈；
 * - 宽度最多 520dp 居中（平板横屏不会被拉成一长条），内容超高时中间滚动、头尾固定，键盘弹出时整体让开。
 */

private val CardShape = RoundedCornerShape(28.dp)
private val FieldShape = RoundedCornerShape(14.dp)

@Composable
fun SettingsFormDialog(
    icon: ImageVector,
    iconColor: Color,
    title: String,
    onDismiss: () -> Unit,
    confirmText: String,
    onConfirm: () -> Unit,
    subtitle: String? = null,
    confirmEnabled: Boolean = true,
    loading: Boolean = false,
    loadingText: String? = null,
    /** null = 只有一颗确认按钮（信息类弹窗：关于、免责声明） */
    dismissText: String? = "取消",
    /** 换掉默认的「图标 + 标题 + 说明」头部（关于页的应用图标头图）；右上角关闭按钮照常保留 */
    header: (@Composable () -> Unit)? = null,
    /** TV 信息弹窗：宽矮一屏版，内容不滚动（调用方需把内容排进一屏） */
    compact: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = { if (!loading) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = !loading),
    ) {
        BaseThemeOverlay {
            val scheme = MaterialTheme.colorScheme
            val accent = scheme.primary
            val screenHeight = LocalConfiguration.current.screenHeightDp
            Box(
                Modifier.fillMaxSize().imePadding().padding(horizontal = 20.dp, vertical = if (compact) 16.dp else 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    Modifier
                        .widthIn(max = if (compact) 760.dp else 520.dp)
                        .fillMaxWidth()
                        .heightIn(max = (screenHeight - if (compact) 32 else 48).coerceAtLeast(320).dp)
                        .shadow(24.dp, CardShape, ambientColor = Color.Black.copy(alpha = 0.18f), spotColor = Color.Black.copy(alpha = 0.28f))
                        .clip(CardShape)
                        .background(scheme.surface)
                        .background(Brush.verticalGradient(listOf(accent.copy(alpha = 0.07f), Color.Transparent), endY = 420f))
                        .border(1.dp, scheme.outlineVariant.copy(alpha = 0.35f), CardShape),
                ) {
                    // 头部
                    Row(
                        Modifier.fillMaxWidth().padding(start = if (compact) 18.dp else 22.dp, end = 10.dp, top = when { compact -> 14.dp; header != null -> 10.dp; else -> 22.dp }, bottom = if (compact) 2.dp else 6.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        if (header != null) {
                            Box(Modifier.weight(1f).padding(top = if (compact) 0.dp else 12.dp)) { header() }
                        } else {
                            SettingsIconTile(icon, iconColor, if (compact) 36.dp else 44.dp)
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f).padding(top = 1.dp)) {
                                Text(title, fontSize = if (compact) 16.sp else 19.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface, maxLines = 1)
                                if (subtitle != null) {
                                    Spacer(Modifier.height(3.dp))
                                    Text(subtitle, fontSize = if (compact) 11.5.sp else 12.5.sp, lineHeight = if (compact) 15.sp else 17.sp, color = scheme.onSurfaceVariant)
                                }
                            }
                        }
                        Box(
                            Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(50))
                                .clickable(enabled = !loading, onClick = onDismiss),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Close, "关闭", tint = scheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                        }
                    }
                    // 表单（超高时只有这里滚动）：下面还有内容时底部渐隐、按钮上方出一条分隔线，不会被硬切一刀
                    val scroll = rememberScrollState()
                    val surface = scheme.surface
                    Box(Modifier.weight(1f, fill = false)) {
                        if (compact) {
                            Column(
                                Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                content = content,
                            )
                        } else Column(
                            Modifier
                                .verticalScroll(scroll)
                                .padding(horizontal = 22.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                            content = content,
                        )
                        if (!compact && scroll.canScrollForward) {
                            Box(
                                Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .height(28.dp)
                                    .background(Brush.verticalGradient(listOf(surface.copy(alpha = 0f), surface))),
                            )
                        }
                    }
                    if (!compact && (scroll.canScrollForward || scroll.canScrollBackward)) {
                        Box(Modifier.fillMaxWidth().height(0.5.dp).background(scheme.outlineVariant.copy(alpha = 0.6f)))
                    }
                    // 底部按钮
                    Row(
                        Modifier.fillMaxWidth().padding(start = if (compact) 18.dp else 22.dp, end = if (compact) 18.dp else 22.dp, top = if (compact) 10.dp else 14.dp, bottom = if (compact) 14.dp else 22.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (dismissText != null) OutlinedButton(
                            onClick = onDismiss,
                            enabled = !loading,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, scheme.outlineVariant),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = scheme.onSurface),
                            modifier = Modifier.weight(1f).height(if (compact) 42.dp else 50.dp),
                        ) { Text(dismissText, fontSize = 15.sp, fontWeight = FontWeight.Medium) }
                        Button(
                            onClick = onConfirm,
                            enabled = confirmEnabled && !loading,
                            shape = RoundedCornerShape(16.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            modifier = Modifier.weight(1.4f).height(if (compact) 42.dp else 50.dp),
                        ) {
                            if (loading) {
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = scheme.onPrimary)
                                if (loadingText != null) {
                                    Spacer(Modifier.width(10.dp))
                                    Text(loadingText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                }
                            } else {
                                Text(confirmText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 表单输入框：标签在上，浅填充底，聚焦时强调色描边；[error] 非空时描边变红、框下写原因。
 * [trailing] 放在框内右侧（比如一个清空按钮）。
 */
@Composable
fun SettingsFormField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    supporting: String? = null,
    error: String? = null,
    required: Boolean = false,
    optional: Boolean = false,
    singleLine: Boolean = true,
    maxLines: Int = if (singleLine) 1 else 4,
    enabled: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: androidx.compose.ui.text.input.VisualTransformation = androidx.compose.ui.text.input.VisualTransformation.None,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val borderColor by animateColorAsState(
        when {
            error != null -> scheme.error
            focused -> scheme.primary
            else -> scheme.outlineVariant.copy(alpha = 0.0f)
        },
        tween(160), label = "fieldBorder",
    )
    val fill = if (focused) scheme.primary.copy(alpha = 0.05f) else scheme.onSurface.copy(alpha = 0.05f)
    Column(modifier.fillMaxWidth().settingsSearchAnchor(label)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 2.dp, bottom = 7.dp)) {
            Text(label, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = scheme.onSurface)
            if (required) Text(" *", fontSize = 13.sp, color = scheme.error)
            if (optional) Text("  可选", fontSize = 12.sp, color = scheme.onSurfaceVariant.copy(alpha = 0.8f))
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            singleLine = singleLine,
            maxLines = maxLines,
            textStyle = TextStyle(fontSize = 15.sp, lineHeight = 21.sp, color = scheme.onSurface),
            cursorBrush = SolidColor(scheme.primary),
            keyboardOptions = keyboardOptions,
            visualTransformation = visualTransformation,
            keyboardActions = keyboardActions,
            interactionSource = interaction,
            decorationBox = { inner ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .clip(FieldShape)
                        .background(fill)
                        .border(if (focused || error != null) 1.5.dp else 1.dp, borderColor, FieldShape)
                        .padding(start = 14.dp, end = if (trailing != null) 6.dp else 14.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f).padding(vertical = 8.dp)) {
                        if (value.isEmpty()) {
                            Text(
                                placeholder,
                                fontSize = 15.sp,
                                color = scheme.onSurfaceVariant.copy(alpha = 0.6f),
                                maxLines = if (singleLine) 1 else 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        inner()
                    }
                    if (trailing != null) trailing()
                }
            },
        )
        AnimatedVisibility(error != null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            Row(Modifier.padding(start = 2.dp, top = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.ErrorOutline, null, tint = scheme.error, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(5.dp))
                Text(error.orEmpty(), fontSize = 12.sp, lineHeight = 16.sp, color = scheme.error)
            }
        }
        if (error == null && supporting != null) {
            Text(
                supporting,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 2.dp, top = 7.dp),
            )
        }
    }
}

/** 输入框下方的快捷动作胶囊：粘贴、选择本地文件… */
@Composable
fun SettingsFormChip(icon: ImageVector, text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val scheme = MaterialTheme.colorScheme
    val accent = scheme.primary
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .background(accent.copy(alpha = if (enabled) 0.10f else 0.04f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(start = 11.dp, end = 13.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = accent.copy(alpha = if (enabled) 1f else 0.4f), modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = accent.copy(alpha = if (enabled) 1f else 0.4f))
    }
}

/** 一排快捷动作胶囊，放在输入框正下方 */
@Composable
fun SettingsFormChips(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

/** 说明卡片：浅底 + 信息图标，放支持的格式、注意事项 */
@Composable
fun SettingsFormHint(text: String, icon: ImageVector = Icons.Rounded.Info, tags: List<String> = emptyList(), compact: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(scheme.onSurface.copy(alpha = 0.04f))
            .padding(horizontal = if (compact) 10.dp else 14.dp, vertical = if (compact) 8.dp else 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(icon, null, tint = scheme.onSurfaceVariant.copy(alpha = 0.8f), modifier = Modifier.size(16.dp).padding(top = 1.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            if (tags.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = if (compact) 5.dp else 8.dp)) {
                    tags.forEach { tag ->
                        Text(
                            tag,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(scheme.onSurface.copy(alpha = 0.06f))
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            Text(text, fontSize = if (compact) 11.sp else 12.sp, lineHeight = if (compact) 15.sp else 17.sp, color = scheme.onSurfaceVariant)
        }
    }
}

/** 可折叠的一组可选项（高级选项） */
@Composable
fun SettingsFormExpandable(
    title: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    summary: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val rotation by animateFloatAsState(if (expanded) 180f else 0f, tween(200), label = "expandArrow")
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(16.dp)),
    ) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = scheme.onSurface)
                if (summary != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(summary, fontSize = 12.sp, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Icon(Icons.Rounded.ExpandMore, null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(20.dp).rotate(rotation))
        }
        AnimatedVisibility(expanded, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            Column(
                Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 14.dp, top = 2.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                content = content,
            )
        }
    }
}
