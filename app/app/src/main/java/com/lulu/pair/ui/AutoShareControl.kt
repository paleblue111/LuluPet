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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.ShareLocation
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
    var weather by rememberSaveable { mutableStateOf(false) }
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
    if (enabled) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            DialogItem(Icons.Rounded.ShareLocation, "正在自动共享给$partner",
                if (prefs.getBoolean("weather", false)) "$status · 同时分享天气" else status)
            if (!allowed) TextButton(onClick = { openSettings() }) { Text("检查位置权限", color = dialogAccent) }
            TextButton(onClick = { AutoShare.stop(context); refresh() }) {
                Text("停止自动共享位置", color = MaterialTheme.colorScheme.error)
            }
        }
    } else {
        DialogItem(Icons.Rounded.ShareLocation, "自动共享位置", "约每小时更新，低电量时减少定位") {
            weather = false
            confirm = true
        }
    }
    if (confirm) {
        val needsFirstRequest = !requested && ContextCompat.checkSelfPermission(context, coarse) != PackageManager.PERMISSION_GRANTED
        LuluDialog(
            title = "自动共享给$partner？",
            icon = Icons.Rounded.ShareLocation,
            onDismiss = { confirm = false },
            confirmLabel = if (allowed) "确认开启" else if (needsFirstRequest) "允许位置" else "去设置",
            onConfirm = {
                when {
                    allowed -> { AutoShare.start(context, weather); refresh(); confirm = false }
                    needsFirstRequest -> { requested = true; permission.launch(coarse) }
                    else -> openSettings()
                }
            },
        ) {
            DialogItem(Icons.Rounded.Schedule, "约每小时发送一次",
                "开启后立即尝试发送。锁屏或关闭应用后仍会自动分享，直到你手动停止。坐标保存在服务器聊天记录中。")
            DialogItem(Icons.Rounded.BatterySaver, "自动省电",
                "未充电时，夜间 0–7 点、持续静止或电量低于 20% 时约两小时一次，低于 10% 暂停。休眠可能延迟，定位失败会跳过。")
            if (!allowed) DialogItem(Icons.Rounded.Lock, "需要位置权限", if (Build.VERSION.SDK_INT >= 29)
                "先允许大致位置，再到系统设置 → 权限 → 位置，选「始终允许」。返回后还需确认开启。"
            else "请允许位置权限，再确认开启。")
            WeatherConsent(weather) { weather = it }
        }
    }
}
