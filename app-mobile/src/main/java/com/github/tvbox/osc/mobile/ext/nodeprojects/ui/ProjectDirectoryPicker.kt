package com.github.tvbox.osc.mobile.ext.nodeprojects.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import java.io.File

/** Native Node requires a filesystem directory; the SAF grant alone cannot authorize it. */
@Composable
internal fun rememberProjectDirectoryPicker(onPicked: (Uri) -> Unit): () -> Unit {
    val context = LocalContext.current
    var showPermission by remember { mutableStateOf(false) }
    var showBrowser by remember { mutableStateOf(false) }
    var permissionError by remember { mutableStateOf<String?>(null) }
    fun hasAccess(): Boolean {
        val legacy = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        return if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager() || (Environment.isExternalStorageLegacy() && legacy)
            else legacy
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            onPicked(uri)
        }
    }
    // Many TV boxes ship without DocumentsUI: launching ACTION_OPEN_DOCUMENT_TREE there
    // throws ActivityNotFoundException and crashes. Fall back to a built-in browser.
    fun launchPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
        val resolvable = runCatching {
            context.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY).isNotEmpty()
        }.getOrDefault(false)
        if (!resolvable || runCatching { picker.launch(null) }.isFailure) showBrowser = true
    }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (hasAccess()) { showPermission = false; launchPicker() }
        else permissionError = "尚未获得文件访问权限。开启后才能直接在原目录运行 Node.js。"
    }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (hasAccess()) { showPermission = false; launchPicker() }
        else permissionError = "需要读写存储权限，才能使用原目录中的源码、配置和依赖。"
    }
    if (showBrowser) {
        DirectoryBrowserDialog(
            onDismiss = { showBrowser = false },
            onSelect = { dir -> showBrowser = false; onPicked(Uri.fromFile(dir)) }
        )
    }
    if (showPermission) {
        AlertDialog(onDismissRequest = { showPermission = false }, title = { Text("允许直接访问项目目录") },
            text = { Text(permissionError ?: "Node.js 将直接读取你选择的项目目录，npm 会把依赖写入该目录。请在系统设置中允许文件访问，然后选择本地项目。") },
            confirmButton = { TextButton(onClick = {
                permissionError = null
                if (Build.VERSION.SDK_INT >= 30) {
                    runCatching { settings.launch(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:${context.packageName}"))) }
                        .recoverCatching { settings.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
                        .onFailure {
                            // TV boxes may lack the all-files settings page too; if storage is
                            // already readable, go straight to the built-in browser.
                            if (hasAccess()) { showPermission = false; showBrowser = true }
                            else permissionError = "无法打开权限页面，请到系统设置中为此应用开启所有文件访问权限。"
                        }
                } else runCatching {
                    permissions.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE))
                }.onFailure { permissionError = "无法打开权限申请，请到系统设置中为此应用开启存储权限。" }
            }) { Text("去授权") } },
            dismissButton = { TextButton(onClick = { showPermission = false }) { Text("取消") } })
    }
    return { if (hasAccess()) launchPicker() else { permissionError = null; showPermission = true } }
}

/** Remote-friendly fallback directory browser for devices without a system file picker. */
@Composable
private fun DirectoryBrowserDialog(onDismiss: () -> Unit, onSelect: (File) -> Unit) {
    var current by remember { mutableStateOf(Environment.getExternalStorageDirectory()) }
    val children = remember(current) {
        runCatching {
            current.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }
                ?.sortedBy { it.name.lowercase() } ?: emptyList()
        }.getOrDefault(emptyList())
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择项目目录") },
        text = {
            Column {
                Text(current.absolutePath, modifier = Modifier.padding(bottom = 8.dp))
                LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                    current.parentFile?.let { parent ->
                        item {
                            Text(".. 上一级", modifier = Modifier.fillMaxWidth()
                                .clickable { current = parent }.padding(vertical = 10.dp, horizontal = 4.dp))
                        }
                    }
                    items(children) { dir ->
                        val mark = if (File(dir, "package.json").isFile) "  (含 package.json)" else ""
                        Text(dir.name + mark, modifier = Modifier.fillMaxWidth()
                            .clickable { current = dir }.padding(vertical = 10.dp, horizontal = 4.dp))
                    }
                    if (children.isEmpty()) {
                        item { Text("此目录下没有子目录", modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp)) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSelect(current) }) { Text("选择此目录") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}
