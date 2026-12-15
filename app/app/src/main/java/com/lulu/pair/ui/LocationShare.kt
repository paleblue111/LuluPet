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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("位置") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                TextButton(onClick = onRequest) { Text("请求对方位置") }
                TextButton(onClick = onShare) { Text("分享我的当前位置") }
                Text("请求不会自动获取对方的位置。")
                AutoShareControl(partner)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
fun LocationRequestCard(mine: Boolean, onShare: () -> Unit) {
    Card {
        Column(Modifier.padding(12.dp)) {
            Text(if (mine) "📍 已请求对方的位置" else "📍 对方想知道你在哪里")
            if (!mine) TextButton(onClick = onShare) { Text("预览并分享一次") }
        }
    }
}

private fun LocationPoint.coords() = String.format(Locale.US, "%.6f,%.6f", lat, lon)

@Composable
private fun PointDetails(point: LocationPoint) {
    Text(point.coords())
    Text("精度约 ${point.accuracy.toInt()} 米 · ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(point.measuredAt))}")
}

@Composable
fun LocationCard(point: LocationPoint) {
    val context = LocalContext.current
    var compare by remember { mutableStateOf(false) }
    Card {
        Column(Modifier.padding(12.dp)) {
            Text("📍 位置快照（非实时）")
            PointDetails(point)
            TextButton(onClick = {
                val coords = point.coords()
                val uri = Uri.parse("geo:$coords?q=$coords")
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(context, "没有找到支持定位的地图应用", Toast.LENGTH_SHORT).show()
                }
            }) { Text("用地图打开") }
            TextButton(onClick = { compare = true }) { Text("计算与我的距离") }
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
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (compareWith == null) "分享位置给$partner" else "与该位置的直线距离") },
        text = {
            Column {
                when {
                    error != null -> Text(error.orEmpty())
                    point == null -> Text("正在获取当前位置…")
                    compareWith != null -> {
                        val meters = FloatArray(1)
                        Location.distanceBetween(point.lat, point.lon, compareWith.lat, compareWith.lon, meters)
                        Text("约 ${meters[0].toInt()} 米，仅在本机计算，不会发送你的位置。")
                    }
                    else -> {
                        PointDetails(point)
                        Text("确认后坐标将保存在服务器聊天记录中，不会持续更新。")
                    }
                }
            }
        },
        confirmButton = {
            if (onShare != null && location != null && point != null && error == null) {
                TextButton(onClick = {
                    if (location.ageMs() !in 0L..60000L) {
                        error = "位置已过期，请重新定位"
                    } else {
                        onShare(point)
                        onDismiss()
                    }
                }) { Text("发送这一次的位置") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

private fun Location.ageMs() = (SystemClock.elapsedRealtimeNanos() - elapsedRealtimeNanos) / 1_000_000L
