package com.github.tvbox.osc.mobile.ui.settings

import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ui.player.AiSubtitlePrefs
import com.github.tvbox.osc.mobile.ui.player.AiSubtitleService
import com.github.tvbox.osc.mobile.ui.player.looksLikeDeepSeekAsr
import kotlinx.coroutines.launch

private val aiTargetLanguages = listOf(
    "简体中文",
    "繁體中文",
    "英语",
    "日语",
    "韩语",
    "法语",
    "德语",
    "西班牙语",
    "俄语",
    "葡萄牙语",
    "意大利语",
    "阿拉伯语",
    "泰语",
    "越南语",
    "印度尼西亚语",
)

private val aiCommonLanguages = listOf("简体中文", "繁體中文", "英语", "日语", "韩语")

private enum class AiLanguagePicker {
    Target,
    Source,
}

@Composable
fun AiSubtitleSettingScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var enabled by remember { mutableStateOf(AiSubtitlePrefs.enabled) }
    var targetLanguage by remember { mutableStateOf(AiSubtitlePrefs.targetLanguage) }
    var sourceLanguage by remember { mutableStateOf(AiSubtitlePrefs.sourceLanguage) }
    var serverUrl by remember { mutableStateOf(AiSubtitlePrefs.serverUrl) }
    var apiKey by remember { mutableStateOf(AiSubtitlePrefs.apiKey) }
    var model by remember { mutableStateOf(AiSubtitlePrefs.model) }
    var showApiKey by remember { mutableStateOf(false) }
    var asrEnabled by remember { mutableStateOf(AiSubtitlePrefs.asrEnabled) }
    var asrServer by remember { mutableStateOf(AiSubtitlePrefs.asrServerUrl) }
    var asrKey by remember { mutableStateOf(AiSubtitlePrefs.asrApiKey) }
    var asrModel by remember { mutableStateOf(AiSubtitlePrefs.asrModel) }
    var showAsrKey by remember { mutableStateOf(false) }
    var languagePicker by remember { mutableStateOf<AiLanguagePicker?>(null) }
    var testing by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var cacheMessage by remember { mutableStateOf<String?>(null) }
    val fieldsReady = targetLanguage.isNotBlank() // 服务器/Key/模型留空自动用陪看同一个智谱API
    val resolvedSpeechServer = asrServer.ifBlank { serverUrl }
    val speechFieldsReady = !asrEnabled ||
        (resolvedSpeechServer.isNotBlank() &&
            (looksLikeDeepSeekAsr(resolvedSpeechServer) || asrModel.isNotBlank()))
    val targetOptions = remember(targetLanguage) {
        if (targetLanguage.isBlank() || targetLanguage in aiTargetLanguages) {
            aiTargetLanguages
        } else {
            listOf(targetLanguage) + aiTargetLanguages
        }
    }
    val sourceOptions = remember(sourceLanguage) {
        if (sourceLanguage.isBlank() || sourceLanguage == "自动识别" || sourceLanguage in aiTargetLanguages) {
            aiTargetLanguages
        } else {
            listOf(sourceLanguage) + aiTargetLanguages
        }
    }

    if (languagePicker != null) {
        when (languagePicker) {
            AiLanguagePicker.Target -> AiLanguageSelectionScreen(
                title = "目标语言",
                intro = "选择字幕翻译后的目标语言",
                current = targetLanguage,
                options = targetOptions,
                autoLabel = null,
                onSelect = {
                    targetLanguage = it
                    message = null
                },
                onBack = { languagePicker = null },
            )
            AiLanguagePicker.Source -> AiLanguageSelectionScreen(
                title = "原语言",
                intro = "选择视频原声语言；自动识别时由语音识别服务自行判断",
                current = sourceLanguage,
                options = sourceOptions,
                autoLabel = "自动识别",
                onSelect = {
                    sourceLanguage = it
                    message = null
                },
                onBack = { languagePicker = null },
            )
            null -> Unit
        }
        return
    }

    SettingsPage(
        title = "AI 字幕",
        onBack = onBack,
        intro = "翻译视频已有的文本字幕；没有文本字幕时可启用语音识别生成字幕。服务器、API Key、模型留空时自动用陪看机器人同一个智谱API，不用另外填Key。修改后点底部“保存配置”生效。不会翻译 PGS 等图片字幕。",
        bottomBar = {
            SettingsPrimaryButton(
                text = "保存配置",
                onClick = {
                    val target = targetLanguage.trim()
                    val source = sourceLanguage.trim()
                    val server = serverUrl.trim()
                    val key = apiKey.trim()
                    val modelName = model.trim()
                    val speechServer = asrServer.trim()
                    val speechKey = asrKey.trim()
                    val speechModel = asrModel.trim()
                    AiSubtitlePrefs.enabled = enabled
                    AiSubtitlePrefs.targetLanguage = target
                    AiSubtitlePrefs.sourceLanguage = source
                    AiSubtitlePrefs.serverUrl = server
                    AiSubtitlePrefs.apiKey = key
                    AiSubtitlePrefs.model = modelName
                    AiSubtitlePrefs.asrEnabled = asrEnabled
                    AiSubtitlePrefs.asrServerUrl = speechServer
                    AiSubtitlePrefs.asrApiKey = speechKey
                    AiSubtitlePrefs.asrModel = speechModel
                    targetLanguage = target
                    sourceLanguage = source
                    serverUrl = server
                    apiKey = key
                    model = modelName
                    asrServer = speechServer
                    asrKey = speechKey
                    asrModel = speechModel
                    message = null
                    cacheMessage = null
                    val complete = target.isNotBlank() && server.isNotBlank() && modelName.isNotBlank()
                    val speechComplete = !asrEnabled ||
                        (speechServer.ifBlank { server }.isNotBlank() &&
                            (looksLikeDeepSeekAsr(speechServer.ifBlank { server }) || speechModel.isNotBlank()))
                    Toast.makeText(
                        context,
                        when {
                            enabled && !complete -> "配置已保存，但还不完整"
                            enabled && asrEnabled && !speechComplete -> "配置已保存，但语音识别不完整"
                            else -> "AI 字幕配置已保存"
                        },
                        Toast.LENGTH_SHORT,
                    ).show()
                },
            )
        },
    ) {
        SettingsGroup {
            SettingsSwitchRow(
                title = "启用 AI 字幕",
                subtitle = "外挂字幕整篇翻译；内挂文本字幕实时翻译；无文本字幕时可语音识别",
                checked = enabled,
                onCheckedChange = {
                    enabled = it
                },
                divider = false,
            )
        }

        if (enabled && !fieldsReady) {
            SettingsNotice(
                text = "还缺少服务器地址、模型或目标语言，AI 字幕暂时不会生效。",
            )
        }
        if (enabled && asrEnabled && !speechFieldsReady) {
            SettingsNotice(
                text = "语音识别还缺少模型或服务器；没有文本字幕的视频会无法生成语音字幕。",
            )
        }

        SettingsGroup(
            title = "翻译服务",
            footer = "留空自动用陪看同一个智谱API（内置/自填Key与模型）；也可填自己的 OpenAI 兼容接口。服务器接收字幕文本，不接收视频或音频；API Key 保存在本机应用数据，不写入日志。",
        ) {
            SettingsRow(
                title = "目标语言",
                subtitle = "字幕翻译后的目标语言",
                value = targetLanguage,
                onClick = { languagePicker = AiLanguagePicker.Target },
            )
            SettingsBlock(
                title = "服务器地址",
                hint = "留空用智谱；或填写 /v1 基础地址、完整 /chat/completions 地址，本地 HTTP 服务也可用",
            ) {
                SettingsTextField(
                    value = serverUrl,
                    onValueChange = {
                        serverUrl = it
                        message = null
                    },
                    placeholder = "留空用智谱 https://open.bigmodel.cn",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
            }
            SettingsBlock(
                title = "API Key",
                hint = "留空用陪看同一个智谱Key；不需要鉴权的本地服务也可留空",
            ) {
                SettingsTextField(
                    value = apiKey,
                    onValueChange = {
                        apiKey = it
                        message = null
                    },
                    placeholder = "sk-...",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    visualTransformation = if (showApiKey) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        IconButton(onClick = { showApiKey = !showApiKey }) {
                            Icon(
                                imageVector = if (showApiKey) {
                                    Icons.Rounded.VisibilityOff
                                } else {
                                    Icons.Rounded.Visibility
                                },
                                contentDescription = if (showApiKey) "隐藏 API Key" else "显示 API Key",
                            )
                        }
                    },
                )
            }
            SettingsBlock(
                title = "模型",
                hint = "留空用智谱模型；填自己服务器时写对应模型名，如 deepseek-chat",
                divider = false,
            ) {
                SettingsTextField(
                    value = model,
                    onValueChange = {
                        model = it
                        message = null
                    },
                    placeholder = "留空用智谱模型",
                )
            }
        }

        SettingsGroup(title = "测试") {
            SettingsBlock(
                title = "测试连接",
                hint = "会发送一句测试文字到该服务，不会发送视频或音频。",
                divider = false,
            ) {
                SettingsPrimaryButton(
                    text = "测试连接",
                    onClick = {
                        scope.launch {
                            testing = true
                            message = null
                            try {
                                AiSubtitlePrefs.serverUrl = serverUrl.trim()
                                AiSubtitlePrefs.apiKey = apiKey.trim()
                                AiSubtitlePrefs.model = model.trim()
                                val config = AiSubtitlePrefs.config().copy(
                                    enabled = true,
                                    sourceLanguage = sourceLanguage,
                                    targetLanguage = targetLanguage.trim(),
                                )
                                val result = AiSubtitleService.testConnection(config)
                                message = "连接成功：${result.take(80)}"
                            } catch (failure: Exception) {
                                message = "连接失败：${failure.message ?: "未知错误"}"
                            } finally {
                                testing = false
                            }
                        }
                    },
                    enabled = fieldsReady,
                    loading = testing,
                )
                if (message != null) {
                    Text(
                        text = message.orEmpty(),
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        }

        SettingsGroup(
            title = "语音识别（实验）",
            footer = "只有视频没有可翻译的文本字幕时才会启用。DeepSeek 服务器自动使用 /v1/tools/asr，其他服务器使用 OpenAI Whisper 兼容的 /audio/transcriptions；识别服务器和识别 API Key 留空时沿用上方翻译服务。音频只分块发送，不保存到本机。结果会比画面晚几秒。",
        ) {
            SettingsRow(
                title = "原语言",
                subtitle = "Whisper 会用作识别语言提示；DeepSeek ASR 自动检测",
                value = sourceLanguage,
                onClick = { languagePicker = AiLanguagePicker.Source },
            )
            SettingsSwitchRow(
                title = "启用语音识别",
                subtitle = "每约 5 秒识别一次并翻译；仅在已经启用 AI 字幕时生效",
                checked = asrEnabled,
                onCheckedChange = { asrEnabled = it },
            )
            SettingsBlock(
                title = "识别模型",
                hint = "Whisper 服务填模型名；DeepSeek ASR 不需要模型，会自动忽略此字段",
            ) {
                SettingsTextField(
                    value = asrModel,
                    onValueChange = {
                        asrModel = it
                        message = null
                    },
                    placeholder = "whisper-1",
                )
            }
            SettingsBlock(
                title = "识别服务器（可选）",
                hint = "留空使用上方翻译服务器；也可以填写单独的 Whisper 兼容地址",
            ) {
                SettingsTextField(
                    value = asrServer,
                    onValueChange = {
                        asrServer = it
                        message = null
                    },
                    placeholder = "留空使用翻译服务器",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
            }
            SettingsBlock(
                title = "识别 API Key（可选）",
                hint = "留空使用上方 API Key",
                divider = false,
            ) {
                SettingsTextField(
                    value = asrKey,
                    onValueChange = {
                        asrKey = it
                        message = null
                    },
                    placeholder = "留空使用上方 API Key",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    visualTransformation = if (showAsrKey) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        IconButton(onClick = { showAsrKey = !showAsrKey }) {
                            Icon(
                                imageVector = if (showAsrKey) {
                                    Icons.Rounded.VisibilityOff
                                } else {
                                    Icons.Rounded.Visibility
                                },
                                contentDescription = if (showAsrKey) "隐藏识别 API Key" else "显示识别 API Key",
                            )
                        }
                    },
                )
            }
        }

        SettingsGroup(title = "缓存") {
            SettingsBlock(
                title = "清除翻译缓存",
                hint = "删除已经生成的外挂字幕译文和内存中的内挂字幕译文。",
                divider = false,
            ) {
                SettingsSecondaryButton(
                    text = "清除翻译缓存",
                    icon = Icons.Rounded.DeleteOutline,
                    onClick = {
                        AiSubtitleService.clearCache(context)
                        cacheMessage = "翻译缓存已清除"
                    },
                )
                if (cacheMessage != null) {
                    Text(
                        text = cacheMessage.orEmpty(),
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun AiLanguageSelectionScreen(
    title: String,
    intro: String,
    current: String,
    options: List<String>,
    autoLabel: String?,
    onSelect: (String) -> Unit,
    onBack: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val normalized = query.trim()
    val matches = options.filter {
        normalized.isBlank() || it.contains(normalized, ignoreCase = true)
    }
    val autoMatches = autoLabel != null &&
        (normalized.isBlank() || autoLabel.contains(normalized, ignoreCase = true))
    val common = if (normalized.isBlank()) matches.filter { it in aiCommonLanguages } else emptyList()
    val more = if (normalized.isBlank()) matches.filterNot { it in aiCommonLanguages } else matches

    SettingsPage(
        title = title,
        onBack = onBack,
        intro = intro,
    ) {
        SettingsGroup {
            SettingsBlock(divider = false) {
                SettingsTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = "搜索语言",
                    leadingIcon = {
                        Icon(Icons.Rounded.Search, contentDescription = null)
                    },
                )
            }
        }

        if (normalized.isBlank()) {
            if (autoMatches && autoLabel != null) {
                SettingsGroup(title = "自动") {
                    AiLanguageRow(
                        label = autoLabel,
                        subtitle = "由识别服务判断原声语言",
                        selected = current == autoLabel,
                        divider = false,
                        onSelect = {
                            onSelect(autoLabel)
                            onBack()
                        },
                    )
                }
            }
            if (common.isNotEmpty()) {
                SettingsGroup(title = "常用") {
                    common.forEachIndexed { index, language ->
                        AiLanguageRow(
                            label = language,
                            selected = current == language,
                            divider = index != common.lastIndex,
                            onSelect = {
                                onSelect(language)
                                onBack()
                            },
                        )
                    }
                }
            }
            if (more.isNotEmpty()) {
                SettingsGroup(title = "更多") {
                    more.forEachIndexed { index, language ->
                        AiLanguageRow(
                            label = language,
                            selected = current == language,
                            divider = index != more.lastIndex,
                            onSelect = {
                                onSelect(language)
                                onBack()
                            },
                        )
                    }
                }
            }
        } else if (matches.isEmpty() && !autoMatches) {
            SettingsNotice("没有匹配的语言")
        } else {
            SettingsGroup {
                if (autoMatches && autoLabel != null) {
                    AiLanguageRow(
                        label = autoLabel,
                        subtitle = "由识别服务判断原声语言",
                        selected = current == autoLabel,
                        divider = matches.isNotEmpty(),
                        onSelect = {
                            onSelect(autoLabel)
                            onBack()
                        },
                    )
                }
                matches.forEachIndexed { index, language ->
                    AiLanguageRow(
                        label = language,
                        selected = current == language,
                        divider = index != matches.lastIndex,
                        onSelect = {
                            onSelect(language)
                            onBack()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun AiLanguageRow(
    label: String,
    selected: Boolean,
    divider: Boolean,
    subtitle: String? = null,
    onSelect: () -> Unit,
) {
    SettingsRow(
        title = label,
        subtitle = subtitle,
        trailing = {
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "已选择",
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        },
        divider = divider,
        onClick = onSelect,
    )
}
