package com.lulu.pair.ui

import androidx.activity.compose.BackHandler
import android.widget.ImageView
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.outlined.SentimentSatisfied
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import com.github.penfeizhou.animation.webp.WebPDrawable
import com.lulu.pair.data.ConnState
import com.lulu.pair.data.LocationPoint
import com.lulu.pair.data.Message
import com.lulu.pair.data.MsgKind
import com.lulu.pair.ui.theme.LuluColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 聊天主页：顶栏 + 消息流 + 输入区 + 表情面板。 */
@Composable
fun ChatScreen(
    state: ChatUiState,
    onInput: (String) -> Unit,
    onSend: () -> Unit,
    onAiToggle: () -> Unit,
    onHeart: () -> Unit,
    onSticker: (String) -> Unit,
    onRequestLocation: () -> Unit,
    onShareLocation: (LocationPoint) -> Unit,
    onAnswer: (Message, String) -> Unit,
    onOpenSettings: () -> Unit,
) {
    var stickerOpen by rememberSaveable { mutableStateOf(false) }
    var locationMenu by remember { mutableStateOf(false) }
    var locating by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current

    fun showStickers(open: Boolean) {
        keyboard?.hide()
        focus.clearFocus()
        stickerOpen = open
    }

    if (locationMenu) {
        LocationMenu(
            partner = state.partnerName,
            onDismiss = { locationMenu = false },
            onRequest = { locationMenu = false; onRequestLocation() },
            onShare = { locationMenu = false; locating = true },
        )
    }
    if (locating) {
        LocationDialog(state.partnerName, onDismiss = { locating = false }, onShare = onShareLocation)
    }

    BackHandler(enabled = stickerOpen) { showStickers(false) }

    LaunchedEffect(state.messages.size, state.aiStreaming) {
        if (state.messages.isNotEmpty()) listState.animateScrollToItem(state.messages.size - 1)
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        TopBar(state, onOpenSettings) { showStickers(false); locationMenu = true }
        PresenceBar(state)

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(
                items = state.messages,
                key = { m -> m.id.ifEmpty { "pending-${m.ts}-${m.kind}-${m.hashCode()}" } },
            ) { m ->
                MessageRow(m, state, onAnswer) { showStickers(false); locating = true }
            }
            state.aiStreaming?.let { streaming ->
                item("ai-stream") {
                    AiRow(
                        text = streaming,
                        model = state.aiStreamingModel ?: "",
                        by = state.meName,
                        streaming = true,
                    )
                }
            }
        }

        if (state.partner.typing) {
            Text(
                "${state.partnerName}正在输入…",
                modifier = Modifier.padding(start = 20.dp, bottom = 4.dp),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Composer(
            state = state,
            onInput = onInput,
            onSend = onSend,
            onAiToggle = onAiToggle,
            onHeart = onHeart,
            onOpenStickers = { showStickers(!stickerOpen) },
            onInputFocused = { stickerOpen = false },
        )

        if (stickerOpen) {
            StickerSheet(
                quickBar = Stickers.defaultFavorites,
                onPick = { id -> showStickers(false); onSticker(id) },
            )
        }
    }
}

@Composable
private fun TopBar(state: ChatUiState, onSettings: () -> Unit, onLocation: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(LuluColors.accentSoft),
            contentAlignment = Alignment.Center,
        ) { Text("🐹", fontSize = 20.sp) }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(state.partnerName, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (state.partner.online) LuluColors.ok else LuluColors.ink3),
                )
            }
            Text(
                connLine(state),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onLocation) {
            Icon(Icons.Default.LocationOn, contentDescription = "位置", tint = LuluColors.accentDeep)
        }
        IconButton(onClick = onSettings) {
            Icon(Icons.Default.Menu, contentDescription = "设置", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PresenceBar(state: ChatUiState) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Chip("🌤️ ${state.partnerName}那边 12° 多云")
        Chip("🕒 " + SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date()))
    }
}

@Composable
private fun Chip(text: String) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Composer(
    state: ChatUiState,
    onInput: (String) -> Unit,
    onSend: () -> Unit,
    onAiToggle: () -> Unit,
    onHeart: () -> Unit,
    onOpenStickers: () -> Unit,
    onInputFocused: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        if (state.aiMode) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(LuluColors.accentSoft)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("🍊 接下来这句是问小橘的，${state.partnerName}也看得到",
                    style = MaterialTheme.typography.labelSmall, color = LuluColors.accentDeep)
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.background)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            RoundIcon(onOpenStickers, bg = MaterialTheme.colorScheme.surfaceVariant) {
                Icon(Icons.Outlined.SentimentSatisfied, "表情", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f), RoundedCornerShape(50))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                if (state.input.isEmpty()) {
                    Text(
                        if (state.aiMode) "问小橘点什么…" else "给${state.partnerName}说点什么…",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 15.sp,
                    )
                }
                BasicTextField(
                    value = state.input,
                    onValueChange = onInput,
                    textStyle = TextStyle(fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface),
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth().onFocusChanged {
                        if (it.isFocused) onInputFocused()
                    },
                )
            }
            RoundIcon(
                onAiToggle,
                bg = if (state.aiMode) LuluColors.accentSoft else Color.Transparent,
            ) { Text("🍊", fontSize = 19.sp) }
            RoundIcon(onHeart, bg = Color.Transparent) {
                Icon(Icons.Default.Favorite, "送一颗爱心", tint = LuluColors.pink)
            }
            RoundIcon(
                onSend,
                bg = if (state.input.isBlank()) MaterialTheme.colorScheme.surfaceVariant else LuluColors.accent,
            ) {
                Icon(
                    Icons.Default.Send, "发送",
                    tint = if (state.input.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else Color.White,
                )
            }
        }
    }
}

@Composable
private fun RoundIcon(onClick: () -> Unit, bg: Color, content: @Composable () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(40.dp).clip(CircleShape).background(bg),
    ) { content() }
}

/* ---------- 消息行 ---------- */

@Composable
private fun MessageRow(
    m: Message, state: ChatUiState, onAnswer: (Message, String) -> Unit, onShare: () -> Unit,
) {
    when {
        m.from == "ai" -> AiRow(m.text ?: "", m.aiModel ?: "", m.aiBy?.let { seatLabel(it) } ?: "", false)
        m.kind == MsgKind.REMIND -> RemindRow(m, state, onAnswer)
        m.kind == MsgKind.ACK -> Unit   // 回执挂在原提醒下面，不单独成行
        m.kind == MsgKind.HEART -> HeartRow(m)
        else -> BubbleRow(m, state, onShare)
    }
}

@Composable
private fun BubbleRow(m: Message, state: ChatUiState, onShare: () -> Unit) {
    val mine = m.from == state.seat.wire
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom,
    ) {
        if (!mine) Avatar()
        Spacer(Modifier.width(6.dp))
        Column(
            horizontalAlignment = if (mine) Alignment.End else Alignment.Start,
            modifier = Modifier.widthIn(max = 280.dp),
        ) {
            m.replyTo?.let {
                Text(
                    "回复：$it",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(LuluColors.accentSoft.copy(alpha = 0.6f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                        .padding(bottom = 4.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            when (m.kind) {
                MsgKind.STICKER -> StickerBubble(m.stickerId)
                MsgKind.LOCATION_REQUEST -> LocationRequestCard(mine, onShare)
                MsgKind.LOCATION -> m.location?.let { LocationCard(it) }
                else -> Box(
                    Modifier
                        .clip(
                            if (mine) RoundedCornerShape(16.dp, 16.dp, 5.dp, 16.dp)
                            else RoundedCornerShape(16.dp, 16.dp, 16.dp, 5.dp)
                        )
                        .background(if (mine) LuluColors.accentSoft else MaterialTheme.colorScheme.surface)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(
                        m.text.orEmpty(),
                        fontSize = 14.5.sp,
                        lineHeight = 21.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    hhmm(m.ts),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (m.pending) Text(" · 发送中", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun StickerBubble(id: String?) {
    val sticker = id?.let { Stickers.byId[it] }
    if (sticker == null) {
        Text("［表情］${Stickers.label(id)}", color = LuluColors.accentDeep)
        return
    }
    var expanded by remember(id) { mutableStateOf(false) }
    AnimatedSticker(sticker.id, Modifier.size(120.dp).clip(RoundedCornerShape(12.dp))
        .clickable(onClickLabel = "放大表情") { expanded = true })
    if (expanded) {
        Dialog(onDismissRequest = { expanded = false }) {
            AnimatedSticker(sticker.id, Modifier.size(300.dp)
                .clickable(onClickLabel = "关闭预览") { expanded = false })
        }
    }
}

/** 每个气泡独立播放，离开消息列表时释放解码器。 */
@Composable
private fun AnimatedSticker(id: String, modifier: Modifier) {
    androidx.compose.runtime.key(id) {
        AndroidView(
            modifier = modifier,
            factory = { context ->
                ImageView(context).apply {
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    contentDescription = Stickers.label(id)
                    val animation = WebPDrawable.fromAsset(context, "stickers/$id.webp")
                    animation.setLoopLimit(0)
                    setImageDrawable(animation)
                    if (!animation.isRunning) animation.start()
                }
            },
            onReset = null,
            onRelease = { view ->
                (view.drawable as? WebPDrawable)?.stop()
                view.setImageDrawable(null)
            },
        )
    }
}

@Composable
private fun Avatar() {
    Box(
        Modifier.size(26.dp).clip(CircleShape).background(LuluColors.accentSoft),
        contentAlignment = Alignment.Center,
    ) { Text("🐹", fontSize = 13.sp) }
}

@Composable
private fun HeartRow(m: Message) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Text("❤️", fontSize = 34.sp)
    }
}

@Composable
private fun RemindRow(m: Message, state: ChatUiState, onAnswer: (Message, String) -> Unit) {
    val water = (m.remind ?: "water") == "water"
    val mine = m.from == state.seat.wire
    // 找到这条提醒的回执（如果有）
    val ack = state.messages.firstOrNull { it.kind == MsgKind.ACK && it.ackOf == m.id }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            (if (water) "💧 " else "🧍 ") + (if (mine) "你叫${state.partnerName}" else "${state.partnerName}叫你") +
                (if (water) "喝水" else "起来动动"),
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (ack != null) {
            Spacer(Modifier.width(8.dp))
            Text(
                if (ack.answer == "later") "等会儿 ✓" else if (water) "喝了 ✓" else "站起来啦 ✓",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = LuluColors.accentDeep,
            )
        } else if (!mine) {
            Spacer(Modifier.width(8.dp))
            AckButton(if (water) "喝了" else "站起来啦") { onAnswer(m, "done") }
            Spacer(Modifier.width(4.dp))
            AckButton("等会儿") { onAnswer(m, "later") }
        }
    }
}

@Composable
private fun AckButton(text: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
        Text(text, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = LuluColors.accentDeep)
    }
}

@Composable
fun AiRow(text: String, model: String, by: String, streaming: Boolean) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Box(
            Modifier.size(26.dp).clip(CircleShape).background(LuluColors.accentSoft),
            contentAlignment = Alignment.Center,
        ) { Text("🍊", fontSize = 13.sp) }
        Spacer(Modifier.width(6.dp))
        Column(Modifier.widthIn(max = 300.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("小橘", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = LuluColors.accentDeep)
                if (by.isNotEmpty()) {
                    Spacer(Modifier.width(4.dp))
                    Text("$by 问的", fontSize = 9.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (model.isNotEmpty()) {
                    Spacer(Modifier.width(4.dp))
                    Text(model, fontSize = 9.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Box(
                Modifier
                    .clip(RoundedCornerShape(16.dp, 16.dp, 16.dp, 5.dp))
                    .background(Color(0xFFFFF6EC))
                    .border(1.dp, LuluColors.accent.copy(alpha = 0.28f), RoundedCornerShape(16.dp, 16.dp, 16.dp, 5.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text(
                    if (streaming) text + "▍" else text,
                    fontSize = 14.5.sp,
                    lineHeight = 21.sp,
                    color = Color(0xFF3A2A20),
                )
            }
        }
    }
}

/* ---------- 工具 ---------- */

private fun connLine(state: ChatUiState): String = when (val c = state.conn) {
    is ConnState.Online -> if (state.partner.online) "在线 · 已连接" else "已连接 · TA 现在不在"
    is ConnState.Connecting -> "正在连接…"
    is ConnState.Retrying -> "连接断了，${c.seconds} 秒后重试"
    is ConnState.Failed -> "连不上：${c.reason}"
    ConnState.Idle -> "未连接"
}

private fun seatLabel(wire: String): String = when (wire) {
    "lulu" -> "噜噜"
    "lumei" -> "噜妹"
    else -> wire
}

private fun hhmm(ts: Long): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ts))
