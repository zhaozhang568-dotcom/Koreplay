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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
                else json.optString("message").ifBlank { "登录失败，请检查账号信息" }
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
            val scheme = MaterialTheme.colorScheme
            Box(
                Modifier.fillMaxSize().background(scheme.background),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(16.dp))
                    Text("正在验证登录…", fontSize = 15.sp, color = scheme.onSurfaceVariant)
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

@Composable
private fun LoginForm(
    initialError: String?,
    onSubmit: (user: String, pass: String, imei: String, done: (String) -> Unit) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    BackHandler { }
    var user by remember { mutableStateOf(InternalAuth.savedUser()) }
    var pass by remember { mutableStateOf("") }
    var imei by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(initialError) }
    var busy by remember { mutableStateOf(false) }

    Box(
        Modifier
            .fillMaxSize()
            .background(scheme.background)
            .background(Brush.verticalGradient(listOf(scheme.primary.copy(alpha = 0.08f), Color.Transparent), endY = 900f))
            .statusBarsPadding()
            .navigationBarsPadding()
            .horizontalSafePadding(),
    ) {
        Column(
            Modifier
                .readableWidth()
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text("影视车内部专用", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = scheme.onBackground)
            Spacer(Modifier.height(8.dp))
            Text("请登录后使用", fontSize = 15.sp, color = scheme.onSurfaceVariant)
            Spacer(Modifier.height(28.dp))
            OutlinedTextField(
                value = user,
                onValueChange = { user = it },
                label = { Text("用户名") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(14.dp))
            OutlinedTextField(
                value = pass,
                onValueChange = { pass = it },
                label = { Text("密码") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(14.dp))
            OutlinedTextField(
                value = imei,
                onValueChange = { imei = it.filter { c -> c.isDigit() }.take(5) },
                label = { Text("imei（5位数字）") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            if (error != null) {
                Spacer(Modifier.height(14.dp))
                Text(error!!, fontSize = 14.sp, color = scheme.error)
            }
            Spacer(Modifier.height(24.dp))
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
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                Text(if (busy) "登录中…" else "登录", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
