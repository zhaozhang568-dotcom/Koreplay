package com.github.tvbox.osc.mobile.plugins.vpm

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.fongmi.vodplus.module.ExternalResult
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.function.Consumer

/**
 * 透明中转 Activity：为内嵌页面（插槽/皮肤首页/详情内容）提供
 * launch（系统文件选择器等）与 permissions 的结果回调，
 * 独立页与内嵌页共用同一条路径。回调只在进程存活期间派发。
 */
class VpmResultActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val token = intent.getStringExtra(EXTRA_TOKEN).orEmpty()
        val request = requests[token]
        if (request == null) {
            finish()
            return
        }
        when (request) {
            is Request.Launch -> {
                runCatching { startActivityForResult(request.target, REQUEST_LAUNCH) }
                    .onFailure {
                        deliver(token)
                        finish()
                    }
            }
            is Request.Permissions -> {
                runCatching {
                    ActivityCompat.requestPermissions(this, request.names, REQUEST_PERMISSIONS)
                }.onFailure {
                    deliver(token)
                    finish()
                }
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val token = intent.getStringExtra(EXTRA_TOKEN).orEmpty()
        val request = requests.remove(token) as? Request.Launch
        if (request != null) {
            runCatching { request.callback.accept(ExternalResult(resultCode, data)) }
        }
        finish()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val token = intent.getStringExtra(EXTRA_TOKEN).orEmpty()
        val request = requests.remove(token) as? Request.Permissions
        if (request != null) {
            val result = LinkedHashMap<String, Boolean>()
            for (name in request.names) {
                result[name] = ContextCompat.checkSelfPermission(this, name) ==
                    PackageManager.PERMISSION_GRANTED
            }
            runCatching { request.callback.accept(result) }
        }
        finish()
    }

    private fun deliver(token: String) {
        when (val request = requests.remove(token)) {
            is Request.Launch ->
                runCatching { request.callback.accept(ExternalResult(RESULT_CANCELED, null)) }
            is Request.Permissions ->
                runCatching {
                    request.callback.accept(request.names.associateWith { false })
                }
            null -> Unit
        }
    }

    private sealed interface Request {
        class Launch(val target: Intent, val callback: Consumer<ExternalResult>) : Request
        class Permissions(
            val names: Array<String>,
            val callback: Consumer<Map<String, Boolean>>,
        ) : Request
    }

    companion object {
        private const val EXTRA_TOKEN = "vpm_result_token"
        private const val REQUEST_LAUNCH = 41
        private const val REQUEST_PERMISSIONS = 42
        private val requests = ConcurrentHashMap<String, Request>()

        fun launch(context: Context, target: Intent, callback: Consumer<ExternalResult>) {
            val token = UUID.randomUUID().toString()
            requests[token] = Request.Launch(target, callback)
            start(context, token) {
                requests.remove(token)
                runCatching { callback.accept(ExternalResult(RESULT_CANCELED, null)) }
            }
        }

        fun permissions(
            context: Context,
            names: Array<String>,
            callback: Consumer<Map<String, Boolean>>,
        ) {
            val granted = names.all {
                ContextCompat.checkSelfPermission(context, it) ==
                    PackageManager.PERMISSION_GRANTED
            }
            if (granted) {
                runCatching { callback.accept(names.associateWith { true }) }
                return
            }
            val token = UUID.randomUUID().toString()
            requests[token] = Request.Permissions(names, callback)
            start(context, token) {
                requests.remove(token)
                runCatching { callback.accept(names.associateWith { false }) }
            }
        }

        private fun start(context: Context, token: String, onFailure: () -> Unit) {
            runCatching {
                val intent = Intent(context, VpmResultActivity::class.java)
                    .putExtra(EXTRA_TOKEN, token)
                if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            }.onFailure { onFailure() }
        }
    }
}
