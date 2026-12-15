package com.lulu.pair.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lulu.pair.BuildConfig
import com.lulu.pair.data.ConnState

/** 设置页：整页盖在聊天上。 */
@Composable
fun SettingsScreen(
    state: ChatUiState,
    onClose: () -> Unit,
    onAiEnabled: (Boolean) -> Unit,
    onUnpair: () -> Unit,
) {
    var confirmUnpair by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = MaterialTheme.colorScheme.onBackground)
            }
            Text("设置", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        }

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Section("账号")
            Card {
                RowItem("我", "已配对") { }
                RowItem("对方", "在聊天页顶部能看到状态") { }
            }

            Section("服务器")
            Card {
                RowItem("连接", connText(state.conn), valueMono = false)
                RowItem("配对码", "在服务器的 data/pair-code.txt") { }
                TextButton(onClick = { confirmUnpair = true }) {
                    Text("解除配对…", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                }
            }

            Section("小橘（AI）")
            Card {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("允许 @小橘", fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                        Text(
                            "关掉后聊天里就没有小橘了",
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = state.aiEnabled, onCheckedChange = onAiEnabled)
                }
                Note("模型和 API key 在服务器上配，App 里不存。")
            }

            Section("省电定位")
            Card { AutoShareControl(state.partnerName) }

            Section("聊天")
            Card {
                RowItem("表情快捷栏", "第一版用默认的 8 个") { }
                Note("长按消息的菜单（复制 / 引用）还没做。")
            }

            Section("关于")
            Card {
                RowItem("噜噜信使", "v${BuildConfig.VERSION_NAME}", valueMono = false)
                RowItem("只属于你们两个人", "数据在你们自己的服务器上") { }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (confirmUnpair) {
        AlertDialog(
            onDismissRequest = { confirmUnpair = false },
            title = { Text("解除配对？") },
            text = { Text("这台设备就看不到 TA 的消息了，重新填配对码可以再连上。") },
            confirmButton = {
                TextButton(onClick = { confirmUnpair = false; onUnpair() }) {
                    Text("解除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmUnpair = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun Section(title: String) {
    Text(
        title,
        modifier = Modifier.padding(start = 4.dp, top = 8.dp),
        fontSize = 11.5.sp,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(vertical = 2.dp),
    ) { content() }
}

@Composable
private fun RowItem(
    title: String,
    value: String,
    valueMono: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.weight(1f).padding(start = 8.dp))
        Text(
            value,
            fontSize = 11.5.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontFamily = if (valueMono) FontFamily.Monospace else FontFamily.Default,
            maxLines = 1,
        )
        trailing?.invoke()
    }
}

@Composable
private fun Note(text: String) {
    Text(
        text,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp).padding(bottom = 10.dp),
        fontSize = 11.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

private fun connText(c: ConnState): String = when (c) {
    is ConnState.Online -> "已连接"
    is ConnState.Connecting -> "正在连接…"
    is ConnState.Retrying -> "重试中（${c.seconds}s）"
    is ConnState.Failed -> "失败：${c.reason}"
    ConnState.Idle -> "未连接"
}
