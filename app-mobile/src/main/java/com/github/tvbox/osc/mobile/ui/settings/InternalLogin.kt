package com.github.tvbox.osc.mobile.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhoneIphone
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ui.adaptive.horizontalSafePadding
import com.github.tvbox.osc.mobile.ui.adaptive.readableWidth
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.util.ApiLinkCrypto
import com.github.tvbox.osc.util.HawkConfig
import com.github.tvbox.osc.util.HistoryHelper
import com.orhanobut.hawk.Hawk
import java.net.URLEncoder
import java.security.MessageDigest
import kotlinx.coroutines.delay

/** 内部专用登录：填账号即进，保存后生成登录链接，并在接口配置里生成「影视车」接口设为当前使用，不做服务器校验。 */
object InternalAuth {
    private const val KEY_USER = "internalLoginUser"
    private const val KEY_PASS = "internalLoginPass"
    private const val KEY_IMEI = "internalLoginImei"
    private const val KEY_OK = "internalLoginOk"
    private const val KEY_URL = "internalLoginUrl"
    private const val API_NAME = "影视车"

    data class Saved(val user: String, val pass: String, val imei: String)

    fun saved(): Saved? {
        if (!Hawk.get(KEY_OK, false)) return null
        val user = Hawk.get<String>(KEY_USER, "").orEmpty()
        val pass = ApiLinkCrypto.decryptSecret(Hawk.get<String>(KEY_PASS, "").orEmpty())
        val imei = Hawk.get<String>(KEY_IMEI, "").orEmpty()
        return if (user.isNotBlank() && pass.isNotBlank() && imei.isNotBlank()) Saved(user, pass, imei) else null
    }

    fun save(user: String, pass: String, imei: String) {
        Hawk.put(KEY_USER, user)
        Hawk.put(KEY_PASS, ApiLinkCrypto.encryptSecret(pass))
        Hawk.put(KEY_IMEI, imei)
        Hawk.put(KEY_OK, true)
        val url = buildLoginUrl(user, pass, imei)
        Hawk.put(KEY_URL, ApiLinkCrypto.encryptSecret(url))
        ensureApiLine(url)
    }

    /**
     * 在接口配置里生成「影视车」接口并设为当前使用。
     * 已有同名接口只更新链接（位置不变），没有则加到列表末尾；
     * 用户其他接口原样保留，重复登录不产生重复条目。
     */
    private fun ensureApiLine(url: String) {
        // 重建每条接口，顺带把旧明文敏感链接迁移为密文存储
        val lines = Hawk.get(HawkConfig.API_LINE_LIST, ArrayList<String>())
            .filter { it.isNotBlank() }
            .map { HistoryHelper.buildApiLine(HistoryHelper.getApiLineName(it), HistoryHelper.getApiLineUrl(it)) }
            .toMutableList()
        val line = HistoryHelper.buildApiLine(API_NAME, url)
        val index = lines.indexOfFirst { HistoryHelper.getApiLineName(it) == API_NAME }
        if (index >= 0) {
            lines[index] = line
            // 同名条目只留一条，清掉历史上可能重复生成的
            val seen = lines[index]
            lines.removeAll { it != seen && HistoryHelper.getApiLineName(it) == API_NAME }
        } else {
            lines.removeAll { HistoryHelper.getApiLineUrl(it) == url }
            lines.add(line)
        }
        Hawk.put(HawkConfig.API_LINE_LIST, ArrayList(lines))

        val previous = HistoryHelper.getApiUrl().trim()
        if (previous != url) {
            // 同 ApiConfigViewModel.activate：记住旧接口的首页源，恢复新接口的
            if (previous.isNotEmpty()) {
                Hawk.put("api_home_" + md5(previous), Hawk.get(HawkConfig.HOME_API, ""))
            }
            Hawk.put(HawkConfig.HOME_API, Hawk.get("api_home_" + md5(url), ""))
            HistoryHelper.putApiUrl(url)
            HistoryHelper.setApiHistory(url)
        }
        // 每次登录都强制刷新一遍接口：清站源缓存并置标记，
        // 首页挂载时按新链接重新 loadConfig（不用缓存），避免旧接口/旧解析缓存残留
        ApiConfig.get().clearAllSources()
        Hawk.put(HawkConfig.API_FORCE_REFRESH, true)
    }

    private fun md5(text: String): String {
        val bytes = MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun buildLoginUrl(user: String, pass: String, imei: String): String {
        fun enc(v: String) = URLEncoder.encode(v, "UTF-8")
        return "https://vip.115yun.cc/login.php?username=${enc(user)}&password=${enc(pass)}&imei=${enc(imei)}"
    }

    fun loginUrl(): String {
        val url = ApiLinkCrypto.decryptSecret(Hawk.get<String>(KEY_URL, "").orEmpty())
        if (url.isNotBlank()) return url
        val saved = saved() ?: return ""
        return buildLoginUrl(saved.user, saved.pass, saved.imei)
    }

    fun clear() {
        Hawk.delete(KEY_USER)
        Hawk.delete(KEY_PASS)
        Hawk.delete(KEY_IMEI)
        Hawk.delete(KEY_OK)
        Hawk.delete(KEY_URL)
    }

    fun savedUser(): String = Hawk.get<String>(KEY_USER, "").orEmpty()

}

private enum class LoginState { Form, Authed }

@Composable
fun InternalLoginGate(content: @Composable () -> Unit) {
    var state by remember {
        mutableStateOf(if (InternalAuth.saved() != null) LoginState.Authed else LoginState.Form)
    }
    when (state) {
        LoginState.Authed -> content()
        LoginState.Form -> LoginForm(
            initialError = null,
            onSubmit = { user, pass, imei, _ ->
                InternalAuth.save(user, pass, imei)
                state = LoginState.Authed
            },
        )
    }
}

// 深色影院风配色（登录页固定深色，不随主题）
private val CinemaBg = Color(0xFF0B0E14)
private val CinemaCard = Color(0xFF151B26)
private val CinemaGold = Color(0xFFE8B34B)
private val CinemaRed = Color(0xFFD5524B)
private val CinemaText = Color(0xFFF2F4F8)
private val CinemaMuted = Color(0xFF9AA6B8)
private val CinemaLine = Color(0xFF2A3345)

@Composable
private fun LoginForm(
    initialError: String?,
    onSubmit: (user: String, pass: String, imei: String, done: (String) -> Unit) -> Unit,
) {
    BackHandler { }
    var user by remember { mutableStateOf(InternalAuth.savedUser()) }
    var pass by remember { mutableStateOf("") }
    var imei by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(initialError) }
    var busy by remember { mutableStateOf(false) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = CinemaText,
        unfocusedTextColor = CinemaText,
        focusedContainerColor = CinemaCard,
        unfocusedContainerColor = CinemaCard,
        focusedBorderColor = CinemaGold,
        unfocusedBorderColor = CinemaLine,
        focusedLabelColor = CinemaGold,
        unfocusedLabelColor = CinemaMuted,
        cursorColor = CinemaGold,
        focusedLeadingIconColor = CinemaGold,
        unfocusedLeadingIconColor = CinemaMuted,
    )
    val fieldShape = RoundedCornerShape(16.dp)
    val tvMode = com.github.tvbox.osc.mobile.ui.tv.LocalTvMode.current
    var showQrLogin by remember { mutableStateOf(false) }
    val userFocus = remember { FocusRequester() }
    val imeiFocus = remember { FocusRequester() }
    LaunchedEffect(tvMode) {
        if (tvMode) {
            // TV 打开登录框焦点先落在用户名，遥控器不用先找焦点。
            delay(300)
            runCatching { userFocus.requestFocus() }
        }
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(CinemaBg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .horizontalSafePadding(),
        contentAlignment = Alignment.Center,
    ) {
        // 顶部装饰光晕
        Box(
            Modifier
                .align(Alignment.TopStart)
                .size(340.dp)
                .offset(x = (-90).dp, y = (-140).dp)
                .clip(RoundedCornerShape(percent = 50))
                .background(Brush.radialGradient(listOf(CinemaGold.copy(alpha = 0.22f), Color.Transparent))),
        )
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .size(300.dp)
                .offset(x = 110.dp, y = (-120).dp)
                .clip(RoundedCornerShape(percent = 50))
                .background(Brush.radialGradient(listOf(CinemaRed.copy(alpha = 0.18f), Color.Transparent))),
        )
        // TV：登录框是居中小窗口卡片，宽随屏自适应（约屏宽 34%，上限 380dp），
        // 不再拉满整屏；手机保持原全屏表单。
        val tvCardWidth = (maxWidth * 0.34f).coerceIn(280.dp, 380.dp)
            .coerceAtMost((maxWidth - 64.dp).coerceAtLeast(260.dp))
        Column(
            if (tvMode) {
                Modifier
                    .width(tvCardWidth)
                    .heightIn(max = (maxHeight - 48.dp).coerceAtLeast(300.dp))
                    .clip(RoundedCornerShape(24.dp))
                    .background(CinemaCard.copy(alpha = 0.94f))
                    .border(1.dp, CinemaLine, RoundedCornerShape(24.dp))
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 18.dp)
            } else {
                Modifier
                    .readableWidth()
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 20.dp)
            },
            verticalArrangement = if (tvMode) Arrangement.Top else Arrangement.Center,
        ) {
            // 品牌区
            Box(
                Modifier
                    .size(if (tvMode) 40.dp else 64.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Brush.linearGradient(listOf(CinemaGold, CinemaRed))),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Movie, null, tint = Color.White, modifier = Modifier.size(if (tvMode) 22.dp else 34.dp))
            }
            Spacer(Modifier.height(if (tvMode) 10.dp else 20.dp))
            Text("影视车内部专用", fontSize = if (tvMode) 22.sp else 30.sp, fontWeight = FontWeight.Bold, color = CinemaText)
            Spacer(Modifier.height(8.dp))
            Text("好戏开场 · 请登录后使用", fontSize = if (tvMode) 13.sp else 15.sp, color = CinemaMuted)
            Spacer(Modifier.height(if (tvMode) 16.dp else 36.dp))

            OutlinedTextField(
                value = user,
                onValueChange = { user = it },
                label = { Text("用户名") },
                leadingIcon = { Icon(Icons.Rounded.Person, null) },
                singleLine = true,
                shape = fieldShape,
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth().then(if (tvMode) Modifier.height(52.dp) else Modifier).focusRequester(userFocus),
            )
            Spacer(Modifier.height(14.dp))
            OutlinedTextField(
                value = pass,
                onValueChange = { pass = it },
                label = { Text("密码") },
                leadingIcon = { Icon(Icons.Rounded.Lock, null) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                shape = fieldShape,
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth().then(if (tvMode) Modifier.height(52.dp) else Modifier),
            )
            Spacer(Modifier.height(14.dp))
            OutlinedTextField(
                value = imei,
                onValueChange = { imei = it.filter { c -> c.isDigit() }.take(5) },
                label = { Text("imei（5位数字）") },
                leadingIcon = { Icon(Icons.Rounded.PhoneIphone, null) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                shape = fieldShape,
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth().then(if (tvMode) Modifier.height(52.dp) else Modifier).focusRequester(imeiFocus),
            )
            if (tvMode) {
                Spacer(Modifier.height(6.dp))
                TextButton(
                    onClick = { showQrLogin = true },
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                ) {
                    Text("扫码输入：手机扫码同步账号密码", color = CinemaGold, fontSize = 14.sp)
                }
            }
            if (error != null) {
                Spacer(Modifier.height(14.dp))
                Text(error!!, fontSize = 13.sp, color = Color(0xFFFF8F86))
            }
            Spacer(Modifier.height(if (tvMode) 14.dp else 28.dp))
            Button(
                onClick = {
                    when {
                        user.isBlank() -> error = "请输入用户名"
                        pass.isBlank() -> error = "请输入密码"
                        imei.length != 5 -> error = "imei 须为 5 位数字"
                        else -> {
                            busy = true
                            error = null
                            onSubmit(user.trim(), pass, imei) { fail ->
                                busy = false
                                error = fail
                            }
                        }
                    }
                },
                enabled = !busy,
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color.Transparent,
                    contentColor = Color.White,
                    disabledContainerColor = Color.Transparent,
                    disabledContentColor = CinemaMuted,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (tvMode) 48.dp else 56.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(
                        Brush.horizontalGradient(
                            if (busy) listOf(CinemaLine, CinemaLine)
                            else listOf(CinemaGold, CinemaRed),
                        ),
                    ),
            ) {
                Text(if (busy) "登录中…" else "登 录", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(if (tvMode) 14.dp else 28.dp))
            Text(
                "仅限内部成员使用",
                fontSize = 12.sp,
                color = CinemaMuted.copy(alpha = 0.7f),
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
    }
    if (showQrLogin) {
        com.github.tvbox.osc.mobile.ui.tv.TvLoginQrDialog(
            onFilled = { scannedUser, scannedPass ->
                user = scannedUser
                pass = scannedPass
                error = null
                // imei 不随扫码同步，留空自己填，焦点直接落到 imei 框
                imei = ""
            },
            onDismiss = {
                showQrLogin = false
                runCatching { imeiFocus.requestFocus() }
            },
        )
    }

}
