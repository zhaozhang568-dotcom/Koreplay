package com.github.tvbox.osc.mobile.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ui.adaptive.horizontalSafePadding
import com.github.tvbox.osc.mobile.ui.adaptive.readableWidth
import com.orhanobut.hawk.Hawk
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/** 内部专用强制登录：启动先校验，未通过不进主界面。凭证存 Hawk 供下次自动复验。 */
object InternalAuth {
    private const val KEY_USER = "internalLoginUser"
    private const val KEY_PASS = "internalLoginPass"
    private const val KEY_IMEI = "internalLoginImei"
    private const val KEY_OK = "internalLoginOk"

    data class Saved(val user: String, val pass: String, val imei: String)

    fun saved(): Saved? {
        if (!Hawk.get(KEY_OK, false)) return null
        val user = Hawk.get<String>(KEY_USER, "").orEmpty()
        val pass = Hawk.get<String>(KEY_PASS, "").orEmpty()
        val imei = Hawk.get<String>(KEY_IMEI, "").orEmpty()
        return if (user.isNotBlank() && pass.isNotBlank() && imei.isNotBlank()) Saved(user, pass, imei) else null
    }

    fun save(user: String, pass: String, imei: String) {
        Hawk.put(KEY_USER, user)
        Hawk.put(KEY_PASS, pass)
        Hawk.put(KEY_IMEI, imei)
        Hawk.put(KEY_OK, true)
    }

    fun clear() {
        Hawk.delete(KEY_USER)
        Hawk.delete(KEY_PASS)
        Hawk.delete(KEY_IMEI)
        Hawk.delete(KEY_OK)
    }

    fun savedUser(): String = Hawk.get<String>(KEY_USER, "").orEmpty()

    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    /** 返回 null 表示成功，否则为要展示的失败原因。 */
    suspend fun verify(user: String, pass: String, imei: String): String? = withContext(Dispatchers.IO) {
        fun enc(v: String) = URLEncoder.encode(v, "UTF-8")
        val url = "https://vip.115yun.cc/login.php?username=${enc(user)}&password=${enc(pass)}&imei=${enc(imei)}"
        try {
            client.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                val body = resp.body()?.string().orEmpty()
                val json = runCatching { JSONObject(body) }.getOrNull()
                    ?: return@withContext "服务器返回异常，请稍后重试"
                val status = json.optString("status").trim().lowercase()
                if (status in setOf("success", "ok", "1", "true")) null
                else json.optString("message").ifBlank { "登录失败（status=$status）" }
            }
        } catch (e: Exception) {
            "网络连接失败，请检查网络后重试"
        }
    }
}

private enum class LoginState { Checking, Form, Authed }

@Composable
fun InternalLoginGate(content: @Composable () -> Unit) {
    var state by remember { mutableStateOf(LoginState.Checking) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        val saved = InternalAuth.saved()
        if (saved == null) {
            state = LoginState.Form
        } else {
            val fail = InternalAuth.verify(saved.user, saved.pass, saved.imei)
            if (fail == null) {
                state = LoginState.Authed
            } else {
                error = fail
                state = LoginState.Form
            }
        }
    }

    when (state) {
        LoginState.Authed -> content()
        LoginState.Checking -> {
            Box(
                Modifier.fillMaxSize().background(CinemaBg),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = CinemaGold)
                    Spacer(Modifier.height(16.dp))
                    Text("正在验证登录…", fontSize = 15.sp, color = CinemaMuted)
                }
            }
        }
        LoginState.Form -> LoginForm(
            initialError = error,
            onSubmit = { user, pass, imei, done ->
                scope.launch {
                    val fail = InternalAuth.verify(user, pass, imei)
                    if (fail == null) {
                        InternalAuth.save(user, pass, imei)
                        state = LoginState.Authed
                    } else {
                        done(fail)
                    }
                }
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

    Box(
        Modifier
            .fillMaxSize()
            .background(CinemaBg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .horizontalSafePadding(),
    ) {
        // 顶部装饰光晕
        Box(
            Modifier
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
        Column(
            Modifier
                .readableWidth()
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            // 品牌区
            Box(
                Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Brush.linearGradient(listOf(CinemaGold, CinemaRed))),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Movie, null, tint = Color.White, modifier = Modifier.size(34.dp))
            }
            Spacer(Modifier.height(20.dp))
            Text("影视车内部专用", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = CinemaText)
            Spacer(Modifier.height(8.dp))
            Text("好戏开场 · 请登录后使用", fontSize = 15.sp, color = CinemaMuted)
            Spacer(Modifier.height(36.dp))

            OutlinedTextField(
                value = user,
                onValueChange = { user = it },
                label = { Text("用户名") },
                leadingIcon = { Icon(Icons.Rounded.Person, null) },
                singleLine = true,
                shape = fieldShape,
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth(),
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
                modifier = Modifier.fillMaxWidth(),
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
                modifier = Modifier.fillMaxWidth(),
            )
            if (error != null) {
                Spacer(Modifier.height(14.dp))
                Text(error!!, fontSize = 13.sp, color = Color(0xFFFF8F86))
            }
            Spacer(Modifier.height(28.dp))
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
                    .height(56.dp)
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
            Spacer(Modifier.height(28.dp))
            Text(
                "仅限内部成员使用",
                fontSize = 12.sp,
                color = CinemaMuted.copy(alpha = 0.7f),
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
    }
}
