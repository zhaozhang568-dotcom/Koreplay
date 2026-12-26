package com.github.tvbox.osc.mobile.ui.settings

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ui.danmaku.DanmakuStyleEditor
import com.github.tvbox.osc.mobile.ui.danmaku.DanmakuEffectsSettings
import com.github.tvbox.osc.mobile.ui.danmaku.rememberDanmakuStyleState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/** 设置 → 弹幕外观：配色、色池、渐变、字体；正在播放的弹幕下次重绘时生效。下方是影视车弹幕服务地址 */
@Composable
fun DanmakuStyleSettingScreen(onBack: () -> Unit) {
    val state = rememberDanmakuStyleState()
    SettingsPage(
        title = "弹幕外观",
        onBack = onBack,
        intro = "配色、色池、渐变、字体和描边；正在播放的弹幕下次重绘时生效，播放器弹幕面板里也能改。",
        actions = { SettingsTopAction("恢复默认", onClick = { state.reset() }) },
    ) {
        SettingsGroup {
            SettingsBlock(divider = false) {
                DanmakuStyleEditor(state, showReset = false)
            }
        }
        SettingsGroup("特效弹幕", footer = "特效就是普通的滚动弹幕，只是多了层皮肤：轨道、字号、速度和透明度都跟其他弹幕一致，按条数抽取。徽章用详情页已经缓存的演员头像。") {
            SettingsBlock(divider = false) {
                DanmakuEffectsSettings(showReset = true)
            }
        }
        DanmakuShellGroup()
        LogvarSourceManager()
    }
}

/** 影视车弹幕地址：离开页面时自动保存，「测试连接」前也先保存 */
@Composable
private fun DanmakuShellGroup() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    var value by rememberSaveable { mutableStateOf(DanmakuServiceConfig.danmakuShellBaseFilled) }
    var testing by remember { mutableStateOf(false) }
    val latest by rememberUpdatedState(value)

    fun save(): Boolean {
        val text = latest.trim()
        if (text.isNotEmpty() && !text.startsWith("http://") && !text.startsWith("https://")) {
            Toast.makeText(context, "服务地址要以 http:// 或 https:// 开头", Toast.LENGTH_SHORT).show()
            return false
        }
        DanmakuServiceConfig.danmakuShellBaseFilled = text
        return true
    }
    DisposableEffect(Unit) { onDispose { save() } }

    SettingsGroup("影视车弹幕", footer = "影视车默认优先调用本地 Node.js 项目自建地址（http://127.0.0.1:9321）。此处支持 LogVar 地址，填写后优先使用此处填写的；此处留空表示不启用此服务，自动回退下方「LogVar 弹幕地址」列表的第一个，下方也未填写则不启用弹幕服务。") {
        SettingsRow(
            title = "影视车弹幕地址",
            subtitle = "默认优先本地 Node.js 自建地址 127.0.0.1:9321；支持 LogVar，填写后优先，留空不启用此服务并回退下方列表",
            icon = Icons.Rounded.Subtitles,
            iconColor = SettingsTint.Pink,
            trailing = {
                if (value.isNotBlank()) SettingsBadge("已填写") else SettingsBadge("未配置", color = scheme.onSurfaceVariant)
            },
        )
        SettingsBlock(divider = false) {
            SettingsTextField(
                value = value,
                onValueChange = { value = it },
                placeholder = "http://",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (testing) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = settingsAccent())
                    Spacer(Modifier.width(8.dp))
                    Text("测试中…", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                } else {
                    SettingsTopAction("测试连接", enabled = value.isNotBlank() || DanmakuServiceConfig.danmakuShellBase.isNotBlank(), onClick = {
                        if (save()) {
                            testing = true
                            scope.launch {
                                val ok = pingShell(DanmakuServiceConfig.danmakuShellBase)
                                testing = false
                                Toast.makeText(context, if (ok) "影视车弹幕服务连接正常" else "影视车弹幕服务连接失败", Toast.LENGTH_SHORT).show()
                            }
                        }
                    })
                }
            }
        }
    }
}

/** 按 LogVar 协议探测：/api/v2/search/anime 返回 success/animes 才算可用，避免假阳性 */
private suspend fun pingShell(base: String): Boolean = withContext(Dispatchers.IO) {
    if (base.isBlank()) return@withContext false
    try {
        val connection = URL("${base.trimEnd('/')}/api/v2/search/anime?keyword=test").openConnection() as HttpURLConnection
        connection.connectTimeout = 5000
        connection.readTimeout = 8000
        connection.requestMethod = "GET"
        val ok = connection.responseCode == 200 &&
            connection.inputStream.bufferedReader().readText().let {
                it.contains("\"success\"") || it.contains("\"animes\"")
            }
        connection.disconnect()
        ok
    } catch (e: Exception) {
        false
    }
}
