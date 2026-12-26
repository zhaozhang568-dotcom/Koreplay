package com.github.tvbox.osc.mobile.ui.ai

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.SubcomposeAsyncImage
import com.github.tvbox.osc.mobile.data.AiAssistant
import com.github.tvbox.osc.mobile.data.LocalScriptSourceStore
import com.github.tvbox.osc.mobile.data.VodItem
import com.github.tvbox.osc.mobile.ui.adaptive.bottomNavClearance
import com.github.tvbox.osc.mobile.ui.player.AiSubtitlePrefs
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/** 兜底过滤：协议行 SEARCH:（含空关键词）永不显示给用户。 */
private fun cleanAiText(text: String): String =
    text.lineSequence()
        .filterNot { val t = it.trim(); t.startsWith("SEARCH:", true) || t.startsWith("SEARCH：", true) }
        .joinToString("\n").trim()

private data class AiMessage(
    val role: String, // user / assistant
    val text: String,
    val results: List<VodItem> = emptyList(),
    val searching: Boolean = false,
)

/** 壳内 AI 页：聊天 + 搜片结果卡片，点卡片进详情。 */
@Composable
fun AiChatScreen(
    onOpenDetail: (VodItem) -> Unit,
    onGoSettings: () -> Unit,
    onOpenAiSubtitleSettings: () -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val messages = remember {
        mutableStateListOf(
            AiMessage(
                "assistant",
                if (AiAssistant.hasKey()) "你好，我是影视车 AI。想看什么直接说，比如「找一下流浪地球」或「推荐几部悬疑剧」。"
                else "还没填 API Key。点右上角齿轮填智谱 Key（GLM-4-Flash 免费），填好就能聊天搜片。",
            )
        )
    }
    var hot by remember { mutableStateOf<List<VodItem>>(emptyList()) }
    var hotLoading by remember { mutableStateOf(true) }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    // 打开 AI 页同步最新热片（首页源推荐，5 分钟缓存）
    LaunchedEffect(Unit) {
        hot = runCatching { AiAssistant.hotVod() }.getOrDefault(emptyList())
        hotLoading = false
    }

    LaunchedEffect(messages.size) {
        // 首条欢迎语不滚动，免得把热片顶出屏幕
        if (messages.size > 1) listState.animateScrollToItem(messages.lastIndex + 1)
    }

    fun send() {
        val text = input.trim()
        if (text.isEmpty() || busy) return
        input = ""
        messages.add(AiMessage("user", text))
        busy = true
        scope.launch {
            try {
                // 纯片名直接搜，跳过模型；其余走流式 AI，关键词一到就并行搜片
                val direct = AiAssistant.directKeyword(text)
                if (direct != null) {
                    val index = messages.size
                    messages.add(AiMessage("assistant", "为你搜索《$direct》。", searching = true))
                    val results = runCatching { AiAssistant.searchVod(direct) }
                        .getOrDefault(emptyList())
                    messages[index] = AiMessage(
                        "assistant",
                        if (results.isEmpty()) "没搜到「$direct」，换个说法试试。"
                        else "为你搜索《$direct》。",
                        results = results,
                    )
                    return@launch
                }
                val history = messages
                    .filter { it.text.isNotBlank() }
                    .map { it.role to it.text }
                val index = messages.size
                messages.add(AiMessage("assistant", ""))
                var searchJob: Deferred<List<VodItem>>? = null
                var keyword: String? = null
                val reply = AiAssistant.chatStream(
                    history,
                    onKeyword = { kw ->
                        keyword = kw
                        if (!kw.isNullOrBlank()) {
                            messages[index] = messages[index].copy(searching = true)
                            searchJob = async {
                                runCatching { AiAssistant.searchVod(kw) }
                                    .getOrDefault(emptyList())
                            }
                        }
                    },
                    onDelta = { shown ->
                        messages[index] = messages[index].copy(text = cleanAiText(shown))
                    },
                )
                val results = searchJob?.await().orEmpty()
                messages[index] = AiMessage(
                    "assistant",
                    if (!keyword.isNullOrBlank() && results.isEmpty())
                        "${cleanAiText(reply.text)}\n没搜到「$keyword」，换个说法试试。"
                    else cleanAiText(reply.text).ifBlank { "好的。" },
                    results = results,
                )
            } catch (e: Exception) {
                messages.add(AiMessage("assistant", e.message ?: "AI 出错了，稍后再试"))
            } finally {
                busy = false
            }
        }
    }

    // 上滑滚动时顶部「邀请陪看/AI字幕」自动收缩隐藏（整区动画收起、下方内容顺势占满，不挤压变形）；
    // 下滑或滑回顶部自动恢复。只观察手势方向不消费滚动，聊天列表与AI修py展开区都生效。
    var topCollapsed by remember { mutableStateOf(false) }
    val topCollapseConnection = remember {
        object : NestedScrollConnection {
            var distance = 0f
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                if (available.y > 0f && consumed.y == 0f) {
                    // 已滑回顶部还在下拉：恢复顶部
                    topCollapsed = false
                    distance = 0f
                } else if (consumed.y != 0f) {
                    if (distance * consumed.y < 0f) distance = 0f
                    distance += consumed.y
                    if (kotlin.math.abs(distance) > 48f) {
                        topCollapsed = distance < 0f
                        distance = 0f
                    }
                }
                return Offset.Zero
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .nestedScroll(topCollapseConnection)
            .statusBarsPadding()
            .padding(horizontal = 16.dp),
    ) {
        var showKeySettings by remember { mutableStateOf(!AiAssistant.hasKey()) }
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "AI 助手",
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
                color = scheme.onSurface,
                modifier = Modifier.padding(start = 4.dp).weight(1f),
            )
            AiMascot(Modifier.size(44.dp))
            IconButton(onClick = { showKeySettings = !showKeySettings }) {
                Icon(Icons.Rounded.Settings, contentDescription = "AI 设置")
            }
        }
        if (showKeySettings) {
            AiKeySettingsSection(onSaved = { showKeySettings = false })
        }
        var companionOn by remember { mutableStateOf(companionEnabled()) }
        var aiSubtitleOn by remember { mutableStateOf(AiSubtitlePrefs.enabled) }
        AnimatedVisibility(
            visible = !topCollapsed,
            enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
            exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut(),
        ) {
        Column {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("邀请陪看", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface)
                Text("播放页小机器人陪你看，不剧透未播内容", fontSize = 12.sp, color = scheme.onSurfaceVariant)
            }
            androidx.compose.material3.Switch(
                checked = companionOn,
                onCheckedChange = { companionOn = it; setCompanionEnabled(it) },
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                Modifier.weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onOpenAiSubtitleSettings() }
                    .padding(vertical = 2.dp),
            ) {
                Text("AI字幕", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface)
                Text("和陪看用同一个智谱API，不用另外填Key；点这里或齿轮设置语言/语音识别/模型/服务器/Key", fontSize = 12.sp, color = scheme.onSurfaceVariant)
            }
            IconButton(onClick = onOpenAiSubtitleSettings) {
                Icon(Icons.Rounded.Settings, contentDescription = "AI字幕详细设置")
            }
            androidx.compose.material3.Switch(
                checked = aiSubtitleOn,
                onCheckedChange = { aiSubtitleOn = it; AiSubtitlePrefs.enabled = it },
            )
        }
        }
        }
        var fixPyExpanded by remember { mutableStateOf(false) }
        AiFixPySection(
            expanded = fixPyExpanded,
            onExpandedChange = { fixPyExpanded = it; if (!it) topCollapsed = false },
            modifier = if (fixPyExpanded) Modifier.weight(1f) else Modifier,
        )
        if (!fixPyExpanded) {
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Column {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "最新热片",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = scheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        if (hotLoading) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Text(
                                "刷新",
                                fontSize = 13.sp,
                                color = scheme.primary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        hotLoading = true
                                        scope.launch {
                                            hot = runCatching { AiAssistant.hotVod(force = true) }
                                                .getOrDefault(emptyList())
                                            hotLoading = false
                                        }
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    if (hot.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(hot) { item ->
                                VodResultCard(item) { onOpenDetail(item) }
                            }
                        }
                    } else if (!hotLoading) {
                        Text(
                            "热片同步失败，点刷新重试",
                            color = scheme.onSurfaceVariant,
                            fontSize = 13.sp,
                        )
                    }
                }
            }
            items(messages) { msg ->
                MessageBubble(msg, onOpenDetail)
            }
            if (busy) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("AI 思考中…", color = scheme.onSurfaceVariant, fontSize = 14.sp)
                    }
                }
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(
                    top = 8.dp,
                    bottom = bottomNavClearance(
                        96.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
                    ),
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("想看什么，或随便聊聊") },
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
            )
            IconButton(onClick = { send() }, enabled = !busy && input.isNotBlank()) {
                Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "发送")
            }
        }
        }
    }
}

@Composable
private fun MessageBubble(msg: AiMessage, onOpenDetail: (VodItem) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val isUser = msg.role == "user"
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
    ) {
        Box(
            Modifier
                .widthIn(max = 320.dp)
                .clip(
                    RoundedCornerShape(
                        topStart = 18.dp, topEnd = 18.dp,
                        bottomStart = if (isUser) 18.dp else 4.dp,
                        bottomEnd = if (isUser) 4.dp else 18.dp,
                    )
                )
                .background(if (isUser) scheme.primary else scheme.surfaceVariant)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Text(
                msg.text,
                color = if (isUser) scheme.onPrimary else scheme.onSurfaceVariant,
                fontSize = 15.sp,
            )
        }
        if (msg.searching) {
            Row(
                Modifier.padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("正在站源里搜…", color = scheme.onSurfaceVariant, fontSize = 13.sp)
            }
        }
        if (msg.results.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(msg.results) { item ->
                    VodResultCard(item) { onOpenDetail(item) }
                }
            }
        }
    }
}

@Composable
private fun VodResultCard(item: VodItem, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .width(110.dp)
            .clickable { onClick() },
    ) {
        SubcomposeAsyncImage(
            model = item.pic,
            contentDescription = item.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .width(110.dp)
                .height(154.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(scheme.surfaceVariant),
        )
        Text(
            item.name,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
        val sub = listOf(item.note, item.year.takeIf { it > 0 }?.toString().orEmpty())
            .filter { it.isNotBlank() }.joinToString(" · ")
        if (sub.isNotBlank()) {
            Text(
                sub,
                fontSize = 11.sp,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}


/** AI修py（机器人页）：上传.py文件+报错日志（不粘贴源码）；展开时占满剩余高度整区可滑动、底部留底栏净空，按钮不被底栏挡；单独填服务器/Key/模型（不共用陪看API），修好保存到Yingshiche目录或另存。 */
@Composable
private fun AiFixPySection(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var server by remember { mutableStateOf(AiAssistant.fixPyServer()) }
    var key by remember { mutableStateOf(AiAssistant.fixPyKey()) }
    var model by remember { mutableStateOf(AiAssistant.fixPyModel()) }
    var fileName by remember { mutableStateOf("ai_fixed.py") }
    var source by remember { mutableStateOf("") }
    var errorLog by remember { mutableStateOf("") }
    var fixing by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var explanation by remember { mutableStateOf("") }
    var fixedCode by remember { mutableStateOf("") }

    val pickLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val name = runCatching {
                    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { if (it.moveToFirst()) it.getString(0) else null }
                }.getOrNull()
                val text = runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
                }.getOrNull()
                if (!name.isNullOrBlank() && !name.endsWith(".py", true)) {
                    status = "只支持上传.py文件，换个.py文件试试"
                } else if (!text.isNullOrBlank()) {
                    source = text
                    if (!name.isNullOrBlank()) fileName = name
                    status = "已上传 ${name ?: "文件"}（${text.length}字），填报错日志点AI修好"
                } else status = "文件读不到内容，换个.py文件试试"
            }
        }
    }
    val saveAsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/x-python")
    ) { uri ->
        if (uri != null && fixedCode.isNotBlank()) {
            val ok = runCatching {
                context.contentResolver.openOutputStream(uri)?.use { it.write(fixedCode.toByteArray(Charsets.UTF_8)) }
            }.isSuccess
            status = if (ok) "已另存下载：$fileName" else "另存失败，试试保存到Yingshiche目录"
        }
    }

    Column(modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp)) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                .clickable { onExpandedChange(!expanded) }.padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("AI修py", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface)
                Text("上传.py文件+报错日志，AI修好保存到Yingshiche目录；单独填服务器/Key/模型，不共用陪看API",
                    fontSize = 12.sp, color = scheme.onSurfaceVariant)
            }
            Text(if (expanded) "收起" else "展开", fontSize = 13.sp, color = scheme.primary)
        }
        if (expanded) {
          Column(
            Modifier.fillMaxWidth().weight(1f)
                .verticalScroll(rememberScrollState()),
          ) {
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(server, { server = it }, label = { Text("服务器（OpenAI兼容，留空智谱）") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(key, { key = it }, label = { Text("Key（单独填，加密存储）") },
                singleLine = true, visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(model, { model = it }, label = { Text("模型（留空glm-4-flash）") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(scheme.surfaceVariant).padding(12.dp),
            ) {
                Text(
                    if (source.isBlank()) "还没上传.py文件，点下方「上传.py文件」选择"
                    else "已上传：$fileName（${source.length}字）",
                    fontSize = 13.sp, color = scheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(errorLog, { errorLog = it }, label = { Text("报错日志") },
                modifier = Modifier.fillMaxWidth().height(80.dp))
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { pickLauncher.launch(arrayOf("*/*")) }, enabled = !fixing) {
                    Text("上传.py文件")
                }
                Spacer(Modifier.width(10.dp))
                Button(
                    onClick = {
                        AiAssistant.saveFixPyConfig(server, key, model)
                        fixing = true; status = "AI修py中…"; explanation = ""; fixedCode = ""
                        scope.launch {
                            try {
                                val r = AiAssistant.fixPySource(fileName, source, errorLog)
                                explanation = r.explanation; fixedCode = r.code
                                status = "修好了，保存到Yingshiche目录或另存下载"
                            } catch (e: Exception) {
                                status = e.message ?: "AI修py失败，检查服务器/Key/模型"
                            } finally { fixing = false }
                        }
                    },
                    enabled = !fixing && source.isNotBlank(),
                ) { Text(if (fixing) "修py中…" else "AI修好") }
                if (fixing) {
                    Spacer(Modifier.width(10.dp))
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                }
            }
            if (status.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(status, fontSize = 13.sp, color = scheme.primary)
            }
            if (explanation.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(explanation, fontSize = 13.sp, color = scheme.onSurfaceVariant)
            }
            if (fixedCode.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Box(
                    Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(12.dp))
                        .background(scheme.surfaceVariant).padding(10.dp)
                        .verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()),
                ) {
                    SelectionContainer {
                        Text(fixedCode, fontSize = 12.sp, color = scheme.onSurface)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = {
                        status = runCatching {
                            val path = LocalScriptSourceStore.saveFixedPy(fileName, fixedCode)
                            "已保存到 $path，去自定义站源刷新本地脚本即可用（同名旧文件已备份.bak）"
                        }.getOrElse {
                            "保存失败：${it.message}。先去接口配置授予所有文件访问权限，或点另存下载"
                        }
                    }) { Text("保存到Yingshiche目录") }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(onClick = { saveAsLauncher.launch(fileName.ifBlank { "ai_fixed.py" }) }) {
                        Text("另存下载")
                    }
                    TextButton(onClick = {
                        clipboard.setText(AnnotatedString(fixedCode)); status = "修好的代码已复制"
                    }) { Text("复制") }
                }
            }
            Spacer(
                Modifier.height(
                    bottomNavClearance(
                        96.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
                    ),
                ),
            )
          }
        }
    }
}

/** AI 设置区：自定义 Key / 模型名，与聊天合并在同一入口。Key 密码框不回显明文。 */
@Composable
private fun AiKeySettingsSection(onSaved: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    var key by remember { mutableStateOf(AiAssistant.userKey()) }
    var model by remember { mutableStateOf(AiAssistant.model()) }
    var saved by remember { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(scheme.surfaceVariant)
            .padding(14.dp),
    ) {
        Text(
            "智谱 GLM 免费模型。在 open.bigmodel.cn 注册后建 API Key 填这里，加密存储；留空用内置 Key。",
            fontSize = 13.sp, color = scheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = key,
            onValueChange = { key = it; saved = false },
            label = { Text("API Key") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = model,
            onValueChange = { model = it; saved = false },
            label = { Text("模型") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = {
                AiAssistant.saveKey(key)
                AiAssistant.saveModel(model)
                saved = true
                onSaved()
            }) { Text("保存") }
            if (saved) {
                Spacer(Modifier.width(10.dp))
                Text("已保存", fontSize = 13.sp, color = scheme.primary)
            }
        }
    }
}
