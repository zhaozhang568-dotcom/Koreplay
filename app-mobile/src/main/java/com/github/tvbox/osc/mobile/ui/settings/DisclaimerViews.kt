package com.github.tvbox.osc.mobile.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mail
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ui.tv.LocalTvMode

/*
 * 免责声明的展示：设置页弹窗和首次启动条款页共用一套条款卡片。
 * 每条一张浅底卡片：左侧彩色小图标说明这条讲什么，标题 + 正文；最后是确认说明。
 */

/** 每条条款的图标和颜色，顺序和 [Disclaimer.clauses] 一致；条款多了用默认样式兜底 */
private val clauseLooks: List<Pair<ImageVector, Color>> = listOf(
    Icons.Rounded.Block to SettingsTint.Slate,
    Icons.Rounded.Hub to SettingsTint.Blue,
    Icons.Rounded.Person to SettingsTint.Orange,
    Icons.Rounded.Lock to SettingsTint.Purple,
    Icons.Rounded.Shield to SettingsTint.Teal,
    Icons.Rounded.Mail to SettingsTint.Pink,
)

/** 条款列表（不含外层滚动） */
@Composable
internal fun DisclaimerClauseList(modifier: Modifier = Modifier, compact: Boolean = false) {
    if (compact) {
        // TV 一屏版：条款两列排，整屏看完不滚动
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Disclaimer.clauses.chunked(2).forEachIndexed { rowIndex, row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEachIndexed { colIndex, (head, body) ->
                        val index = rowIndex * 2 + colIndex
                        val (icon, color) = clauseLooks.getOrElse(index) { Icons.Rounded.Gavel to SettingsTint.Brown }
                        Box(Modifier.weight(1f)) {
                            DisclaimerClauseCard(index + 1, head, body, icon, color, compact = true)
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            DisclaimerFooterNote(compact = true)
        }
        return
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Disclaimer.clauses.forEachIndexed { index, (head, body) ->
            val (icon, color) = clauseLooks.getOrElse(index) { Icons.Rounded.Gavel to SettingsTint.Brown }
            DisclaimerClauseCard(index + 1, head, body, icon, color)
        }
        DisclaimerFooterNote()
    }
}

@Composable
private fun DisclaimerClauseCard(number: Int, head: String, body: String, icon: ImageVector, color: Color, compact: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(scheme.onSurface.copy(alpha = 0.035f))
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
            .padding(start = if (compact) 10.dp else 14.dp, end = if (compact) 12.dp else 16.dp, top = if (compact) 10.dp else 14.dp, bottom = if (compact) 10.dp else 14.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            Modifier.size(if (compact) 24.dp else 32.dp).clip(RoundedCornerShape(if (compact) 8.dp else 10.dp)).background(color.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(if (compact) 14.dp else 18.dp))
        }
        Spacer(Modifier.width(if (compact) 8.dp else 12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    number.toString().padStart(2, '0'),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = color,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                )
                Spacer(Modifier.width(8.dp))
                Text(head, fontSize = if (compact) 12.5.sp else 14.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface)
            }
            Spacer(Modifier.height(if (compact) 3.dp else 5.dp))
            Text(body, fontSize = if (compact) 11.sp else 12.5.sp, lineHeight = if (compact) 15.sp else 19.sp, color = scheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun DisclaimerFooterNote(compact: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    val accent = scheme.primary
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 2.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(accent.copy(alpha = 0.08f))
            .padding(horizontal = if (compact) 12.dp else 14.dp, vertical = if (compact) 8.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.TaskAlt, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(Disclaimer.FOOTER, fontSize = if (compact) 11.5.sp else 12.5.sp, lineHeight = if (compact) 15.sp else 18.sp, fontWeight = FontWeight.Medium, color = scheme.onSurface)
    }
}

/** 设置页里的免责声明弹窗 */
@Composable
internal fun DisclaimerDialog(onDismiss: () -> Unit) {
    val tv = LocalTvMode.current
    SettingsFormDialog(
        icon = Icons.Rounded.Gavel,
        iconColor = SettingsTint.Brown,
        title = Disclaimer.TITLE,
        subtitle = Disclaimer.LEAD,
        confirmText = "我知道了",
        dismissText = null,
        onConfirm = onDismiss,
        onDismiss = onDismiss,
        compact = tv,
    ) {
        DisclaimerClauseList(compact = tv)
    }
}

/** 首启条款页头部：盾牌徽标 + 标题 + 一句话 */
@Composable
internal fun DisclaimerBadgeHeader() {
    val scheme = MaterialTheme.colorScheme
    val accent = scheme.primary
    Box(
        Modifier
            .size(56.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(accent.copy(alpha = 0.12f))
            .border(1.dp, accent.copy(alpha = 0.18f), RoundedCornerShape(18.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.Shield, contentDescription = null, tint = accent, modifier = Modifier.size(28.dp))
    }
    Spacer(Modifier.height(18.dp))
    Text(Disclaimer.TITLE, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = scheme.onBackground)
    Spacer(Modifier.height(8.dp))
    Text(Disclaimer.LEAD, fontSize = 14.sp, lineHeight = 20.sp, color = scheme.onSurfaceVariant)
    Spacer(Modifier.height(14.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("${Disclaimer.clauses.size} 项条款", "约 1 分钟读完").forEach {
            Text(
                it,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = scheme.onSurfaceVariant,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(scheme.onSurface.copy(alpha = 0.06f))
                    .padding(horizontal = 9.dp, vertical = 3.dp),
            )
        }
    }
}
