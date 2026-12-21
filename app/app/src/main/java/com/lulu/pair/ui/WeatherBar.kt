package com.lulu.pair.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Umbrella
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.lulu.pair.data.WeatherUpdate
import com.lulu.pair.data.localClock
import com.lulu.pair.data.partnerZone
import com.lulu.pair.data.weatherLabel
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

@Composable
internal fun WeatherConsent(checked: Boolean, onChange: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(if (checked) colors.primaryContainer else colors.background)
            .toggleable(checked, role = Role.Checkbox, onValueChange = onChange).padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Checkbox(checked, onCheckedChange = null, colors = CheckboxDefaults.colors(checkedColor = dialogAccent,
            checkmarkColor = colors.surface, uncheckedColor = colors.onSurfaceVariant))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("同时分享天气", style = MaterialTheme.typography.titleMedium)
            Text("只向 Open-Meteo 提交取整到 0.1° 的经纬度。每次快照最多用于查询 3 小时，不额外定位。",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
internal fun WeatherBar(name: String, offsetMinutes: Int?, update: WeatherUpdate?, onUmbrella: () -> Unit) {
    val owner = LocalLifecycleOwner.current
    val now by produceState(System.currentTimeMillis(), owner, update?.expiresAt) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val time = System.currentTimeMillis()
                value = time
                val expiry = update?.expiresAt?.takeIf { it > time } ?: Long.MAX_VALUE
                delay(minOf(60_000 - time % 60_000, expiry - time))
            }
        }
    }
    val report = update?.current(now)
    val zone = partnerZone(offsetMinutes, report)
    var details by rememberSaveable { mutableStateOf(false) }
    var remindedAt by rememberSaveable { mutableStateOf(0L) }
    val title = when {
        report != null -> "${name}那边 ${report.temp.roundToInt()}°C ${weatherLabel(report.code, report.day)}"
        update?.status == "missing" -> "${name}未分享天气"
        update?.status == "expired" || update?.status == "ok" -> "位置或天气已过期"
        else -> "天气暂不可用"
    }
    val umbrella = report?.needsUmbrella(now) == true && remindedAt != report.observedAt
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(colors.background)
            .clickable(role = Role.Button, onClickLabel = "查看天气详情") { details = true }
            .padding(horizontal = 12.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (report == null) Icon(Icons.Rounded.CloudQueue, null, Modifier.size(17.dp), tint = colors.onSurfaceVariant)
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                color = if (report == null) colors.onSurfaceVariant else colors.onSurface,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (zone != null) {
                Icon(Icons.Rounded.Schedule, null, Modifier.size(15.dp), tint = colors.onSurfaceVariant)
                Text(localClock(now, zone), style = MaterialTheme.typography.bodySmall)
            }
            Icon(Icons.Rounded.ChevronRight, null, Modifier.size(17.dp), tint = colors.onSurfaceVariant)
        }
        if (umbrella) {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(colors.primaryContainer)
                .clickable(role = Role.Button) {
                    onUmbrella()
                    remindedAt = report.observedAt
                }.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Icon(Icons.Rounded.Umbrella, null, Modifier.size(18.dp), tint = colors.primary)
                Text("${name}那边可能有雨", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                Text("提醒带伞", style = MaterialTheme.typography.labelMedium, color = colors.primary)
            }
        }
    }
    if (details) {
        LuluSheet("${name}那边的天气", onDismiss = { details = false }) {
            if (report != null && zone != null) WeatherDetails(report, now, zone)
            else WeatherPlaceholder(update?.status, zone?.let { localClock(now, it) })
        }
    }
}
