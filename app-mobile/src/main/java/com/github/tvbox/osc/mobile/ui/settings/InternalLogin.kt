package com.github.tvbox.osc.mobile.ui.settings

import android.content.Context
import android.provider.Settings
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
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.platform.LocalContext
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

/** 测试账号试用规则：只认账号，不认密码/imei，换密码或 imei 都不能重置试用。 */
internal object TrialAccountPolicy {
    const val ACCOUNT = "ysccs"
    const val DURATION_MS = 60L * 60L * 1000L

    fun isTrialAccount(user: String): Boolean = user.trim().equals(ACCOUNT, ignoreCase = true)

    fun remainingMs(firstSeenMs: Long, nowMs: Long): Long =
        (DURATION_MS - (nowMs - firstSeenMs).coerceAtLeast(0L)).coerceAtLeast(0L)
}

/** 内部专用登录：填账号即进，保存后生成登录链接，并在接口配置里生成「影视车」接口设为当前使用，不做服务器校验。 */
object InternalAuth {
    private const val KEY_USER = "internalLoginUser"
    private const val KEY_PASS = "internalLoginPass"
    private const val KEY_IMEI = "internalLoginImei"
    private const val KEY_OK = "internalLoginOk"
    private const val KEY_URL = "internalLoginUrl"
    private const val API_NAME = "影视车"
    private const val KEY_TRIAL_FIRST_PREFIX = "internalTrialFirst_"
    private const val KEY_TRIAL_SEEN_PREFIX = "internalTrialSeen_"
    private const val KEY_TRIAL_DEVICE_FALLBACK = "internalTrialDeviceFallback"
    private const val KEY_DAILY_VERIFIED = "internalDailyVerified"

    data class Saved(val user: String, val pass: String, val imei: String)

    data class TrialStatus(val isTrial: Boolean, val remainingMs: Long) {
        val expired: Boolean get() = isTrial && remainingMs <= 0L
    }

    /**
     * 查询（首次则开始）测试账号在本机的试用计时。
     * 首次判定只看「账号 + 设备号」：同设备反复登录、退出、换密码/imei 都不重置；
     * 换一台新设备没有记录，才重新计时。其他账号直接返回非试用，不受影响。
     */
    fun trialStatus(context: Context, user: String = savedUser()): TrialStatus {
        if (!TrialAccountPolicy.isTrialAccount(user)) {
            return TrialStatus(isTrial = false, remainingMs = Long.MAX_VALUE)
        }
        val recordId = md5(TrialAccountPolicy.ACCOUNT + "|" + deviceId(context))
        val firstKey = KEY_TRIAL_FIRST_PREFIX + recordId
        val seenKey = KEY_TRIAL_SEEN_PREFIX + recordId
        // 记住见过的最晚时间，往回调系统时钟也不能把试用续回去。
        val effectiveNow = maxOf(System.currentTimeMillis(), Hawk.get(seenKey, 0L))
        Hawk.put(seenKey, effectiveNow)
        var firstSeen = Hawk.get(firstKey, 0L)
        if (firstSeen <= 0L) {
            firstSeen = effectiveNow
            Hawk.put(firstKey, firstSeen)
        }
        return TrialStatus(
            isTrial = true,
            remainingMs = TrialAccountPolicy.remainingMs(firstSeen, effectiveNow),
        )
    }

    private fun deviceId(context: Context): String {
        val androidId = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull()?.trim().orEmpty()
        if (androidId.isNotBlank()) return androidId
        // 极少数拿不到设备号的机器用本机生成的标识兜底，仍按本机一份记录走。
        var fallback = Hawk.get<String>(KEY_TRIAL_DEVICE_FALLBACK, "").orEmpty()
        if (fallback.isBlank()) {
            fallback = java.util.UUID.randomUUID().toString()
            Hawk.put(KEY_TRIAL_DEVICE_FALLBACK, fallback)
        }
        return fallback
    }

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
        // 新登录（换账号/重新登录）当天也要验一次，不吃旧账号的每日记录
        Hawk.delete(KEY_DAILY_VERIFIED)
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
        // 只清登录态；测试账号的试用记录故意保留，退出再登不能重置 1 小时。
        Hawk.delete(KEY_USER)
        Hawk.delete(KEY_PASS)
        Hawk.delete(KEY_IMEI)
        Hawk.delete(KEY_OK)
        Hawk.delete(KEY_URL)
        Hawk.delete(KEY_DAILY_VERIFIED)
    }

    /**
     * 接口一天只验证一次：验证通过后把「日期 + 登录接口指纹」落盘，
     * 当天之后每次启动、进设置都不再验证；第二天第一次启动再验一次。
     * 离线没验成不落盘，下次启动/进设置会再试，不会把没验当已验。
     */
    fun needsDailyVerify(url: String): Boolean {
        if (url.isBlank()) return false
        val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
            .format(java.util.Date())
        return Hawk.get<String>(KEY_DAILY_VERIFIED, "").orEmpty() != today + "|" + md5(url)
    }

    fun markDailyVerified(url: String) {
        val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
            .format(java.util.Date())
        Hawk.put(KEY_DAILY_VERIFIED, today + "|" + md5(url))
    }

    fun savedUser(): String = Hawk.get<String>(KEY_USER, "").orEmpty()

}

private enum class LoginState { Form, Authed }

@Composable
fun InternalLoginGate(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val initial = remember {
        val saved = InternalAuth.saved()
        val expiredOnLaunch = saved != null && InternalAuth.trialStatus(context, saved.user).expired
        if (expiredOnLaunch) InternalAuth.clear()
        (if (saved != null && !expiredOnLaunch) LoginState.Authed else LoginState.Form) to
            if (expiredOnLaunch) "测试账号试用已结束，请使用正式账号登录" else null
    }
    var trialError by remember { mutableStateOf<String?>(null) }
    var showTrialEndedDialog by remember { mutableStateOf(initial.second != null) }
    var trialRemainingMs by remember { mutableStateOf<Long?>(null) }
    var state by remember { mutableStateOf(initial.first) }
    var verifyingDaily by remember { mutableStateOf(false) }
    var showVerifyFailed by remember { mutableStateOf(false) }

    // 测试账号登录期间每秒核对倒计时，到点立即踢回登录；正式账号不查、不显示。
    LaunchedEffect(state) {
        if (state != LoginState.Authed) return@LaunchedEffect
        while (true) {
            val status = InternalAuth.trialStatus(context)
            if (!status.isTrial) {
                trialRemainingMs = null
                break
            }
            if (status.expired) {
                trialRemainingMs = null
                InternalAuth.clear()
                trialError = null
                showTrialEndedDialog = true
                state = LoginState.Form
                break
            }
            trialRemainingMs = status.remainingMs
            delay(1000)
        }
    }

    // 接口一天验证一次：每天第一次启动（已登录进入）验一次，当天之后启动不再验。
    // 只验登录生成的影视车接口且当前正在用它时；本地/自定义接口不触发。
    // 不锁界面：验证中照常进首页，离线不踢也不记已验，只有服务器有响应却
    // 拉不到站源（账号失效）才弹窗踢回登录。
    LaunchedEffect(state) {
        if (state != LoginState.Authed) return@LaunchedEffect
        val url = InternalAuth.loginUrl()
        if (url.isBlank() || !isInternalCurrentApi(url)) return@LaunchedEffect
        if (!InternalAuth.needsDailyVerify(url)) return@LaunchedEffect
        verifyingDaily = true
        val result = verifyInternalApi(url)
        verifyingDaily = false
        when (result) {
            VerifyResult.Passed -> InternalAuth.markDailyVerified(url)
            VerifyResult.Rejected -> showVerifyFailed = true
            VerifyResult.Unreachable -> Unit
        }
    }

    when (state) {
        LoginState.Authed -> Box(Modifier.fillMaxSize()) {
            content()
            trialRemainingMs?.let { remaining ->
                val totalSeconds = (remaining + 999L) / 1000L
                Box(
                    Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(top = 8.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(CinemaCard.copy(alpha = 0.88f))
                        .border(1.dp, CinemaLine, RoundedCornerShape(999.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        "测试账号试用剩余 %02d:%02d".format(totalSeconds / 60, totalSeconds % 60),
                        color = CinemaGold,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            if (verifyingDaily) {
                Box(
                    Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(top = if (trialRemainingMs != null) 52.dp else 8.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(CinemaCard.copy(alpha = 0.88f))
                        .border(1.dp, CinemaLine, RoundedCornerShape(999.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        "正在验证接口…",
                        color = CinemaText,
                        fontSize = 12.sp,
                    )
                }
            }
        }
        LoginState.Form -> LoginForm(
            initialError = trialError,
            onSubmit = { user, pass, imei, done ->
                // 首次登录 ysccs 在这里开始 1 小时计时；同设备已过期直接拦下，不重置。
                if (InternalAuth.trialStatus(context, user).expired) {
                    showTrialEndedDialog = true
                    done("")
                } else {
                    trialError = null
                    InternalAuth.save(user, pass, imei)
                    state = LoginState.Authed
                }
            },
        )
    }

    if (showVerifyFailed) {
        AlertDialog(
            onDismissRequest = { },
            title = { Text("提示") },
            text = { Text("验证失败请重新登录") },
            confirmButton = {
                TextButton(onClick = {
                    showVerifyFailed = false
                    InternalAuth.clear()
                    state = LoginState.Form
                }) { Text("重新登录") }
            },
        )
    }

    if (showTrialEndedDialog) {
        AlertDialog(
            onDismissRequest = { },
            title = { Text("提示") },
            text = { Text("试用已结束请开通正式账号") },
            confirmButton = {
                TextButton(onClick = { showTrialEndedDialog = false }) { Text("重新登录") }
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
                                error = fail.ifBlank { null }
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
