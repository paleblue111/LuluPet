package com.lulu.pair.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DeviceThermostat
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lulu.pair.data.WeatherReport
import com.lulu.pair.data.localClock
import com.lulu.pair.data.weatherLabel
import java.time.ZoneId
import kotlin.math.roundToInt

@Composable
internal fun WeatherDetails(report: WeatherReport, now: Long, zone: ZoneId) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < 0.5f
    val rainColor = if (dark) Color(0xFF4795DF) else Color(0xFF2378AF)
    WeatherSky(report, localClock(now, zone), dark)
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Metric(Modifier.weight(1f), Icons.Rounded.DeviceThermostat, "体感", "${report.feels.roundToInt()}°C")
        Metric(Modifier.weight(1f), Icons.Rounded.WaterDrop, "湿度", "${report.humidity}%")
        Metric(Modifier.weight(1f), Icons.Rounded.Air, "风速", "${report.wind.roundToInt()} km/h")
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("逐小时预报", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Icon(Icons.Rounded.WaterDrop, null, Modifier.size(15.dp), tint = rainColor)
        Text("降水概率", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
    // 普通屏幕平分六列；小屏或放大字体时保留可读宽度，改为横向滚动。
    BoxWithConstraints(Modifier.fillMaxWidth().background(colors.background, RoundedCornerShape(18.dp))) {
        val hours = report.upcoming(now)
        val cellWidth = maxOf(maxWidth / hours.size.coerceAtLeast(1), 56.dp * LocalDensity.current.fontScale)
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 14.dp)) {
            for (hour in hours) {
                val condition = weatherLabel(hour.code, hour.day)
                Column(Modifier.width(cellWidth).semantics(mergeDescendants = true) {},
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(localClock(hour.time, zone), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    Text(condition.substringBefore(' ', "—"), fontSize = 22.sp, lineHeight = 28.sp,
                        modifier = Modifier.clearAndSetSemantics {})
                    Text(condition.substringAfter(' '), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
                    Text("${hour.temp.roundToInt()}°", fontWeight = FontWeight.Bold)
                    Text(hour.rain?.let { "$it%" } ?: "—", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
        }
    }
    val uri = LocalUriHandler.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("按大致位置估算 · ${localClock(report.observedAt, zone)} 更新", Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        Text("Open-Meteo ↗", color = dialogAccent, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.clickable { runCatching { uri.openUri("https://open-meteo.com/") } }.padding(vertical = 10.dp))
    }
}

@Composable
private fun WeatherSky(report: WeatherReport, time: String, dark: Boolean) {
    val night = !report.day
    val cloudy = report.code >= 3
    val sky = when {
        night -> listOf(Color(0xFF253155), Color(0xFF505A8C))
        dark -> listOf(Color(0xFF294354), Color(0xFF41647A))
        cloudy -> listOf(Color(0xFFE6F2FC), Color(0xFFB5D4EB))
        else -> listOf(Color(0xFFFFE4BB), Color(0xFFFFCB8F))
    }
    val ink = if (night || dark) Color.White else Color(0xFF32281F)
    val condition = weatherLabel(report.code, report.day)
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Brush.linearGradient(sky))) {
        Canvas(Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            drawCircle(Color.White.copy(alpha = 0.11f), w * 0.47f, Offset(w * 0.72f, h + w * 0.36f))
            drawCircle(Color.White.copy(alpha = 0.18f), w * 0.38f, Offset(w, h + w * 0.22f))
            if (night) {
                for ((x, y) in listOf(.53f to .3f, .63f to .65f, .75f to .14f, .94f to .37f, .89f to .81f)) {
                    drawCircle(Color.White.copy(alpha = .65f), 1.4.dp.toPx(), Offset(w * x, h * y))
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("当地时间  $time", style = MaterialTheme.typography.bodyMedium, color = ink)
                Text("${report.temp.roundToInt()}°C", fontWeight = FontWeight.SemiBold, color = ink,
                    fontSize = 48.sp, lineHeight = 56.sp, letterSpacing = (-2).sp)
                Text(condition.substringAfter(' '), style = MaterialTheme.typography.titleMedium, color = ink)
            }
            // 图标是装饰，不随大字号占用温度的空间。
            val iconSize = with(LocalDensity.current) { 66.dp.toSp() }
            Text(condition.substringBefore(' ', ""), fontSize = iconSize, lineHeight = iconSize * 1.3f,
                modifier = Modifier.clearAndSetSemantics {})
        }
    }
}

@Composable
private fun Metric(modifier: Modifier, icon: ImageVector, label: String, value: String) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(icon, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
internal fun WeatherPlaceholder(status: String?, time: String?) {
    val (title, note) = when (status) {
        "missing" -> "还没有天气信息" to "对方分享位置时勾选「同时分享天气」，你就能看到当地的温度和预报。查看天气不会请求定位。"
        "expired", "ok" -> "天气已过期" to "位置或预报已过期，等待对方下一次分享。"
        null -> "天气暂不可用" to "连接支持天气的新版服务器后可查看。"
        else -> "暂时取不到天气" to "天气服务暂时没有响应，稍后会自动重试。"
    }
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background, RoundedCornerShape(18.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (time != null) Text("对方当地时间  $time", style = MaterialTheme.typography.titleMedium)
        DialogItem(Icons.Rounded.CloudOff, title, note)
    }
}
