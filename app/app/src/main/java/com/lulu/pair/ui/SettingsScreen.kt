package com.lulu.pair.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.SentimentSatisfied
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.lulu.pair.BuildConfig
import com.lulu.pair.data.ConnState
import com.lulu.pair.data.Seat
import com.lulu.pair.ui.theme.LuluColors

@Composable
fun SettingsScreen(
    state: ChatUiState,
    onClose: () -> Unit,
    onAiEnabled: (Boolean) -> Unit,
    onUnpair: () -> Unit,
) {
    var confirmUnpair by remember { mutableStateOf(false) }

    val colors = MaterialTheme.colorScheme
    BackHandler(onBack = onClose)
    Column(Modifier.fillMaxSize().background(colors.background)) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回") }
            Text("设置", style = MaterialTheme.typography.titleLarge)
        }
        Column(Modifier.weight(1f).align(Alignment.CenterHorizontally).widthIn(max = 580.dp).fillMaxWidth()
            .verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large)
                .background(Brush.linearGradient(listOf(colors.primaryContainer, colors.surface)))
                .padding(horizontal = 18.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Profile(state.seat, "我", Modifier.weight(1f))
                    Icon(Icons.Rounded.Favorite, null, Modifier.padding(bottom = 24.dp).size(24.dp), tint = LuluColors.pink)
                    Profile(state.seat.other, if (state.partner.online) "在线" else "离线", Modifier.weight(1f))
                }
                Row(Modifier.align(Alignment.CenterHorizontally).background(colors.surface, CircleShape)
                    .padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.Wifi, null, Modifier.size(16.dp),
                        tint = if (state.conn is ConnState.Online) LuluColors.ok else colors.onSurfaceVariant)
                    Text(connText(state.conn), style = MaterialTheme.typography.bodySmall)
                }
            }
            SettingsGroup("聊天") {
                Row(Modifier.fillMaxWidth().toggleable(state.aiEnabled, role = Role.Switch, onValueChange = onAiEnabled)
                    .padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("🍊", style = MaterialTheme.typography.titleLarge)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("允许呼叫小橘", style = MaterialTheme.typography.titleMedium)
                        Text("直接喊「小橘」或点 🍊 提问。陪伴型在小窝 → 长期记忆 → 记忆授权开启。关闭问答会暂停陪伴。",
                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                    Switch(checked = state.aiEnabled, onCheckedChange = null)
                }
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = colors.outlineVariant)
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Rounded.SentimentSatisfied, null, tint = colors.primary)
                    Text("内置表情", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Text("${Stickers.all.size} 个 · 快捷栏 ${Stickers.defaultFavorites.size} 个",
                        color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                }
            }
            SettingsGroup("位置与天气") { AutoShareControl(state.partnerName) }
            SettingsGroup("配对管理") {
                Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { confirmUnpair = true }.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Rounded.LinkOff, null, tint = colors.error)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("解除配对", color = colors.error, style = MaterialTheme.typography.titleMedium)
                        Text("重新连接需服务器地址和配对码，配对码保存在服务器的 data/pair-code.txt。", color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Text("噜噜信使  ·  v${BuildConfig.VERSION_NAME}", color = colors.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp, bottom = 22.dp),
                style = MaterialTheme.typography.bodySmall)
        }
    }

    if (confirmUnpair) {
        LuluDialog(
            title = "解除配对？",
            icon = Icons.Rounded.LinkOff,
            onDismiss = { confirmUnpair = false },
            confirmLabel = "解除配对",
            destructive = true,
            onConfirm = { confirmUnpair = false; onUnpair() },
        ) {
            Text("这台设备会停止接收消息和自动共享位置。服务器上的聊天记录会保留，重新输入配对码即可连接。",
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Profile(seat: Seat, subtitle: String, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Avatar(seat, Modifier.size(66.dp).background(MaterialTheme.colorScheme.surface, CircleShape).padding(3.dp))
        Text(seat.label, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleMedium)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(title, Modifier.padding(start = 6.dp, top = 4.dp), style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) { Column(content = content) }
    }
}

private fun connText(c: ConnState): String = when (c) {
    is ConnState.Online -> "服务器已连接"
    is ConnState.Connecting -> "正在连接…"
    is ConnState.Retrying -> "重试中（${c.seconds}s）"
    is ConnState.Failed -> "失败：${c.reason}"
    ConnState.Idle -> "未连接"
}
