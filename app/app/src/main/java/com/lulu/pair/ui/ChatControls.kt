package com.lulu.pair.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.SentimentSatisfied
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lulu.pair.R
import com.lulu.pair.data.ConnState
import com.lulu.pair.data.Seat
import com.lulu.pair.ui.theme.LuluColors

@Composable
internal fun Avatar(seat: Seat, modifier: Modifier) {
    val portrait = when (seat) {
        Seat.LULU -> R.drawable.avatar_lulu
        Seat.LUMEI -> R.drawable.avatar_lumei
    }
    Image(painterResource(portrait), contentDescription = null, modifier = modifier.clip(CircleShape))
}

@Composable
internal fun ChatHeader(state: ChatUiState, onNest: () -> Unit, onSettings: () -> Unit, onLocation: () -> Unit, onUmbrella: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val online = state.conn is ConnState.Online && state.partner.online
    Surface(shape = RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp), shadowElevation = 1.dp) {
        Column(Modifier.statusBarsPadding().padding(top = 6.dp, bottom = 10.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box {
                    Avatar(state.seat.other, Modifier.size(46.dp))
                    Box(Modifier.align(Alignment.BottomEnd).size(14.dp).background(colors.surface, CircleShape)
                        .padding(2.dp).background(if (online) LuluColors.ok else colors.outline, CircleShape))
                }
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(state.partnerName, style = MaterialTheme.typography.titleLarge, fontSize = 19.sp, lineHeight = 25.sp)
                    val status = when {
                        online && state.partner.typing -> "正在输入…"
                        online && state.aiEnabled && state.memory?.bound == true && state.memory.joint("companion") -> "在线 · 🍊 陪伴已开启"
                        else -> connLine(state)
                    }
                    Text(status,
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                HeaderAction(onNest) { Icon(Icons.Outlined.Home, "小橘的小窝", tint = colors.primary) }
                HeaderAction(onLocation) { Icon(Icons.Outlined.LocationOn, "位置", tint = colors.primary) }
                HeaderAction(onSettings) { Icon(Icons.Outlined.Settings, "设置") }
            }
            WeatherBar(state.partnerName, state.partner.offsetMinutes, state.weather, onUmbrella)
        }
    }
}

@Composable
private fun HeaderAction(onClick: () -> Unit, content: @Composable () -> Unit) {
    IconButton(onClick = onClick) {
        Box(Modifier.size(38.dp).background(MaterialTheme.colorScheme.background, CircleShape),
            contentAlignment = Alignment.Center) { content() }
    }
}

@Composable
internal fun Composer(
    state: ChatUiState,
    stickerOpen: Boolean,
    onInput: (String) -> Unit,
    onSend: () -> Unit,
    onAiToggle: () -> Unit,
    onHeart: () -> Unit,
    onOpenStickers: () -> Unit,
    onInputFocused: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val ready = state.input.isNotBlank()
    Surface(shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp), shadowElevation = 4.dp) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp)) {
            if (state.asksAi) {
                val notice = when {
                    state.smartAsk && !state.aiConfigured -> "仅查本地回忆 · 双方可见"
                    state.memory?.conversation == true -> buildString {
                        append("模型可见 30 分钟内最多 10 轮问答")
                        if (state.recentChat) append("、近期聊天")
                        if (state.smartAsk && state.memory.joint("context")) append("、授权记忆")
                        append(" · 双方可见")
                    }
                    state.smartAsk && state.memory?.joint("context") == true -> "可能引用双方授权的记忆 · 双方可见"
                    state.smartAsk -> "回忆在本地查找，其他问题仅发送本次提问"
                    state.memory == null -> "提问会发送给模型 · 双方可见"
                    else -> "只向模型发送本次问题 · 双方可见"
                }
                Text("问小橘 · $notice", color = colors.primary,
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 10.dp, bottom = 7.dp))
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Row(Modifier.weight(1f).background(colors.background, RoundedCornerShape(24.dp)),
                    verticalAlignment = Alignment.Bottom) {
                    IconButton(onClick = onOpenStickers) {
                        if (stickerOpen) Icon(Icons.Rounded.Close, "收起表情", tint = colors.primary)
                        else Icon(Icons.Outlined.SentimentSatisfied, "表情", tint = colors.onSurfaceVariant)
                    }
                    val hint = if (state.asksAi) "问小橘…" else "给${state.partnerName}发消息…"
                    BasicTextField(
                        value = state.input, onValueChange = onInput, maxLines = 4,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
                        cursorBrush = SolidColor(colors.primary),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).onFocusChanged {
                            if (it.isFocused) onInputFocused()
                        },
                        decorationBox = { field ->
                            Box(Modifier.padding(vertical = 12.dp), contentAlignment = Alignment.CenterStart) {
                                if (state.input.isEmpty()) Text(hint, color = colors.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                field()
                            }
                        },
                    )
                    if (state.aiEnabled) IconButton(onClick = onAiToggle, modifier = Modifier.semantics {
                        contentDescription = if (state.asksAi) "退出小橘" else "问小橘"
                    }) {
                        Box(Modifier.size(36.dp).background(if (state.asksAi) colors.primaryContainer else Color.Transparent,
                            CircleShape), contentAlignment = Alignment.Center) { Text("🍊", fontSize = 20.sp) }
                    }
                }
                Spacer(Modifier.width(5.dp))
                if (!ready) {
                    IconButton(onClick = onHeart) {
                        Icon(Icons.Rounded.Favorite, "送一颗爱心", tint = LuluColors.pink,
                            modifier = Modifier.size(43.dp).background(LuluColors.pink.copy(alpha = 0.11f), CircleShape).padding(10.dp))
                    }
                }
                IconButton(onClick = onSend, enabled = ready) {
                    Box(Modifier.size(43.dp).background(if (ready) colors.primary else colors.surfaceVariant, CircleShape),
                        contentAlignment = Alignment.Center) {
                        Icon(Icons.AutoMirrored.Rounded.Send, "发送", modifier = Modifier.size(21.dp),
                            tint = if (ready) colors.onPrimary else colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

private fun connLine(state: ChatUiState): String = when (val c = state.conn) {
    is ConnState.Online -> if (state.partner.online) "在线 · 已连接" else "已连接 · 对方离线"
    is ConnState.Connecting -> "正在连接…"
    is ConnState.Retrying -> "连接断开，${c.seconds} 秒后重试"
    is ConnState.Failed -> "连不上：${c.reason}"
    ConnState.Idle -> "未连接"
}
