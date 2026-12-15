package com.lulu.pair.ui

import android.Manifest
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.lulu.pair.location.AutoShare
import java.text.DateFormat
import java.util.Date

@Composable
internal fun AutoShareControl(partner: String) {
    val context = LocalContext.current
    val prefs = remember(context) { AutoShare.prefs(context) }
    var enabled by remember { mutableStateOf(prefs.contains("id")) }
    var status by remember { mutableStateOf("") }
    var confirm by rememberSaveable { mutableStateOf(false) }
    var requested by rememberSaveable { mutableStateOf(false) }
    var allowed by remember { mutableStateOf(AutoShare.permitted(context)) }
    fun refresh() {
        allowed = AutoShare.permitted(context)
        enabled = prefs.contains("id")
        val last = prefs.getLong("last", 0)
        status = listOfNotNull(
            if (!allowed) "权限不足，已暂停" else prefs.getString("status", null),
            if (last > 0) "上次发送：${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(last))}"
            else "尚未发送",
        ).joinToString(" · ")
    }
    LifecycleResumeEffect(context) {
        refresh()
        onPauseOrDispose { }
    }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> refresh() }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val coarse = Manifest.permission.ACCESS_COARSE_LOCATION
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh() }
    fun openSettings() {
        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
    }
    Column(Modifier.padding(horizontal = 8.dp)) {
        if (enabled) {
            Text("自动共享给$partner · $status", style = MaterialTheme.typography.bodySmall)
            if (!allowed) TextButton(onClick = { openSettings() }) { Text("检查位置权限") }
            TextButton(onClick = { AutoShare.stop(context); refresh() }) { Text("停止自动共享位置") }
        } else {
            TextButton(onClick = { confirm = true }) { Text("每小时自动共享位置（省电）") }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("自动共享位置给$partner？") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("开启后会尝试立即发送，之后即使锁屏或关闭应用，也会约每小时发送一次网络定位。坐标会保存在服务器聊天记录中，直到你停止共享前都会继续发送。")
                    Text("夜间 0–7 点、持续静止或电量低于 20% 时约两小时一次，低于 10% 暂停；充电恢复正常。休眠可能延迟，定位失败会跳过。")
                    if (!allowed) Text(if (Build.VERSION.SDK_INT >= 29)
                        "先允许大致位置，再到系统设置 → 权限 → 位置，选「始终允许」。返回后还需确认开启。"
                    else "请允许位置权限，再确认开启。")
                }
            },
            confirmButton = {
                val needsFirstRequest = !requested && ContextCompat.checkSelfPermission(context, coarse) != PackageManager.PERMISSION_GRANTED
                TextButton(onClick = {
                    when {
                        allowed -> { AutoShare.start(context); refresh(); confirm = false }
                        needsFirstRequest -> { requested = true; permission.launch(coarse) }
                        else -> openSettings()
                    }
                }) { Text(if (allowed) "确认开启" else if (needsFirstRequest) "允许位置" else "去设置") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("取消") } },
        )
    }
}
