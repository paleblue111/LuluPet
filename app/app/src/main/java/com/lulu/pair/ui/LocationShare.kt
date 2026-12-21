package com.lulu.pair.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.CancellationSignal
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.NearMe
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.lulu.pair.data.LocationPoint
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LocationMenu(partner: String, onDismiss: () -> Unit, onRequest: () -> Unit, onShare: () -> Unit) {
    LuluSheet("位置共享", onDismiss) {
        DialogItem(Icons.Rounded.LocationOn, "请求对方位置", "${partner}确认分享后，你才能看到位置", onRequest)
        DialogItem(Icons.Rounded.NearMe, "分享我的当前位置", "先预览，再发送一次位置快照", onShare)
        AutoShareControl(partner)
    }
}

@Composable
private fun LocationBubble(title: String, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.widthIn(max = 260.dp).fillMaxWidth(), shape = MaterialTheme.shapes.large) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.LocationOn, null, Modifier.size(20.dp), tint = colors.primary)
                Text(title, style = MaterialTheme.typography.titleMedium)
            }
            content()
        }
    }
}

@Composable
fun LocationRequestCard(mine: Boolean, onShare: () -> Unit) {
    LocationBubble(if (mine) "已请求对方的位置" else "对方想知道你在哪里") {
        Text(if (mine) "等待对方主动分享。" else "只发送一次，确认后才会分享。",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!mine) TextButton(onClick = onShare) { Text("预览并分享一次") }
    }
}

private fun LocationPoint.coords() = String.format(Locale.US, "%.6f,%.6f", lat, lon)

@Composable
private fun PointDetails(point: LocationPoint) {
    Text(point.coords(), style = MaterialTheme.typography.bodyMedium)
    val time = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(point.measuredAt))
    Text("精度约 ${point.accuracy.toInt()} 米 · $time", style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun LocationCard(point: LocationPoint) {
    val context = LocalContext.current
    var compare by remember { mutableStateOf(false) }
    LocationBubble("位置快照 · 非实时") {
        PointDetails(point)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = {
                val coords = point.coords()
                val uri = Uri.parse("geo:$coords?q=$coords")
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(context, "没有找到支持定位的地图应用", Toast.LENGTH_SHORT).show()
                }
            }) { Text("用地图打开") }
            TextButton(onClick = { compare = true }) { Text("计算距离") }
        }
    }
    if (compare) LocationDialog("", onDismiss = { compare = false }, compareWith = point)
}

private fun Context.granted(permission: String) =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

/** 请求卡片本身不触发定位。仅用户打开此弹窗时取一次位置，退出即取消。 */
@SuppressLint("MissingPermission")
@Composable
fun LocationDialog(
    partner: String,
    onDismiss: () -> Unit,
    onShare: ((LocationPoint) -> Unit)? = null,
    compareWith: LocationPoint? = null,
) {
    val context = LocalContext.current
    val coarse = Manifest.permission.ACCESS_COARSE_LOCATION
    val fine = Manifest.permission.ACCESS_FINE_LOCATION
    var allowed by remember { mutableStateOf(context.granted(coarse) || context.granted(fine)) }
    var error by remember { mutableStateOf<String?>(null) }
    var fix by remember { mutableStateOf<Location?>(null) }
    var weather by rememberSaveable { mutableStateOf(false) }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        allowed = it[coarse] == true || it[fine] == true
        if (!allowed) error = "未授权定位。可以在系统设置中允许使用期间访问位置。"
    }
    LaunchedEffect(Unit) {
        if (!allowed) permissions.launch(arrayOf(coarse, fine))
    }
    if (allowed && fix == null && error == null) {
        DisposableEffect(context) {
            val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                .filter { manager.isProviderEnabled(it) }
            if (providers.isEmpty()) error = "请先打开系统定位服务"
            val signals = providers.associateWith { CancellationSignal() }
            for ((provider, signal) in signals) {
                try {
                    LocationManagerCompat.getCurrentLocation(
                        manager, provider, signal, ContextCompat.getMainExecutor(context),
                    ) { result ->
                        if (!signal.isCanceled && result != null && result.hasAccuracy() && fix == null &&
                            result.accuracy in 0f..100000f && result.ageMs() in 0L..60000L) {
                            fix = result
                        }
                    }
                } catch (_: SecurityException) {
                    error = "定位权限不可用，请检查系统设置"
                }
            }
            onDispose { signals.values.forEach { it.cancel() } }
        }
        LaunchedEffect(Unit) {
            delay(20000)
            if (fix == null) error = "定位超时，请到信号较好的地方重试"
        }
    }
    val location = fix
    val point = location?.let { LocationPoint(it.latitude, it.longitude, it.accuracy, it.time) }
    val canShare = onShare != null && location != null && point != null && error == null
    LuluDialog(
        title = if (compareWith == null) "分享位置给$partner" else "直线距离",
        icon = if (compareWith == null) Icons.Rounded.NearMe else Icons.Rounded.Straighten,
        onDismiss = onDismiss,
        confirmLabel = if (canShare) "发送一次" else null,
        onConfirm = {
            if (canShare) {
                if (location.ageMs() !in 0L..60000L) error = "位置已过期，请重新定位"
                else {
                    onShare(point.copy(weather = weather))
                    onDismiss()
                }
            }
        },
    ) {
        when {
            error != null -> Text(error.orEmpty(), color = MaterialTheme.colorScheme.error)
            point == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Text("正在获取当前位置…", Modifier.padding(start = 12.dp))
            }
            compareWith != null -> {
                val meters = FloatArray(1)
                Location.distanceBetween(point.lat, point.lon, compareWith.lat, compareWith.lon, meters)
                Text("约 ${meters[0].toInt()} 米", style = MaterialTheme.typography.headlineMedium)
                Text("仅在本机计算，不会发送你的位置。", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> {
                Column { PointDetails(point) }
                Text("坐标将保存在服务器聊天记录中，不会持续更新。", style = MaterialTheme.typography.bodyMedium)
                WeatherConsent(weather) { weather = it }
            }
        }
    }
}

private fun Location.ageMs() = (SystemClock.elapsedRealtimeNanos() - elapsedRealtimeNanos) / 1_000_000L
