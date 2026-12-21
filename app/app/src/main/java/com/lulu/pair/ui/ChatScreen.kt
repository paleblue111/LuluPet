package com.lulu.pair.ui

import android.widget.ImageView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import com.github.penfeizhou.animation.gif.GifDrawable
import com.lulu.pair.data.LocationPoint
import com.lulu.pair.data.Message
import com.lulu.pair.data.MsgKind
import com.lulu.pair.data.NestItem
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

/** 聊天主页：顶栏 + 消息流 + 输入区 + 表情面板。 */
@Composable
fun ChatScreen(
    state: ChatUiState,
    onInput: (String) -> Unit,
    onSend: () -> Unit,
    onUmbrella: () -> Unit,
    onAiToggle: () -> Unit,
    onHeart: () -> Unit,
    onSticker: (String) -> Unit,
    onRequestLocation: () -> Unit,
    onShareLocation: (LocationPoint) -> Unit,
    onAnswer: (Message, String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenNest: () -> Unit,
    onMessage: (Message) -> Unit,
    onSource: (String) -> Unit,
    onSeen: (NestItem) -> Unit,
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

    // 让最新一条固定在列表末端，键盘或表情面板升起时仍能看到它。
    val visible = remember(state.messages) { state.messages.filterNot { it.kind == MsgKind.ACK }.asReversed() }
    val streaming = state.aiStreaming
    LaunchedEffect(visible.size, streaming != null) {
        if (visible.isNotEmpty() || streaming != null) listState.scrollToItem(0)
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .imePadding(),
    ) {
        ChatHeader(state,
            onNest = { showStickers(false); onOpenNest() },
            onSettings = { showStickers(false); onOpenSettings() },
            onLocation = { showStickers(false); locationMenu = true },
            onUmbrella = onUmbrella,
        )

        state.nest?.items?.firstOrNull { it.needsNotice(state.seat) }?.let { item ->
            ReminderBanner(item, { showStickers(false); onOpenNest() }) { onSeen(item) }
        }
        if (visible.isEmpty() && streaming == null) {
            Column(Modifier.weight(1f).fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally) {
                Avatar(state.seat.other, Modifier.size(68.dp))
                Text("和${state.partnerName}聊聊天吧", style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 12.dp))
                Text("发个表情，或送一颗爱心", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
            reverseLayout = true,
            verticalArrangement = Arrangement.spacedBy(13.dp, Alignment.Top),
        ) {
            if (streaming != null) {
                item("ai-stream") { AiRow(streaming, state.aiStreamingModel.orEmpty(), state.meName, streaming = true) }
            }
            itemsIndexed(
                items = visible,
                key = { _, m -> m.id.ifEmpty { "pending-${m.ts}-${m.kind}-${m.hashCode()}" } },
            ) { index, m ->
                Column {
                    val day = messageDay(m.ts)
                    if (index == visible.lastIndex || messageDay(visible[index + 1].ts) != day) {
                        Box(Modifier.fillMaxWidth().padding(bottom = 12.dp), contentAlignment = Alignment.Center) {
                            Text(day.format(dayFormat), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    MessageRow(m, state, onAnswer, { showStickers(false); onMessage(m) }, onSource) { showStickers(false); locating = true }
                }
            }
        }

        Composer(
            state = state,
            stickerOpen = stickerOpen,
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
        Spacer(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).navigationBarsPadding())
    }
}

private val dayFormat = DateTimeFormatter.ofPattern("M 月 d 日")
private fun messageDay(ts: Long) = Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault()).toLocalDate()

/* ---------- 消息行 ---------- */

@Composable
private fun MessageRow(
    m: Message, state: ChatUiState, onAnswer: (Message, String) -> Unit,
    onMenu: () -> Unit, onSource: (String) -> Unit, onShare: () -> Unit,
) {
    when {
        m.from == "ai" -> {
            AiRow(m.text ?: "", m.aiModel ?: "", m.aiBy?.let { seatLabel(it) } ?: "", false,
                stickerId = m.stickerId.takeIf { m.kind == MsgKind.STICKER })
            if (m.memoryCount > 0) Text("自动引用了 ${m.memoryCount} 条授权记忆", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            m.sourceId?.let { TextButton(onClick = { onSource(it) }) { Text("查看引用原话") } }
            if (m.sources.isNotEmpty()) Row {
                m.sources.forEachIndexed { i, id -> TextButton(onClick = { onSource(id) }) { Text("原话 ${i + 1}") } }
            }
        }
        m.kind == MsgKind.REMIND -> RemindRow(m, state, onAnswer)
        m.kind == MsgKind.ACK -> Unit   // 回执挂在原提醒下面，不单独成行
        else -> BubbleRow(m, state, onMenu, onSource, onShare)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BubbleRow(m: Message, state: ChatUiState, onMenu: () -> Unit, onSource: (String) -> Unit, onShare: () -> Unit) {
    val mine = m.from == state.seat.wire
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom,
    ) {
        if (!mine) {
            Avatar(state.seat.other, Modifier.padding(bottom = 19.dp).size(32.dp))
            Spacer(Modifier.width(8.dp))
        }
        Column(
            horizontalAlignment = if (mine) Alignment.End else Alignment.Start,
            modifier = Modifier.widthIn(max = 284.dp),
        ) {
            if (m.memoryId != null) Text("引用了共同记忆", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(bottom = 4.dp))
            m.replyTo?.let {
                Text(
                    if (m.sourceId != null) "引用：$it" else "回复：$it",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .clickable(enabled = m.sourceId != null) { m.sourceId?.let(onSource) }
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                        .padding(bottom = 4.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            when (m.kind) {
                MsgKind.STICKER -> StickerBubble(m.stickerId)
                MsgKind.HEART -> Text("❤️", fontSize = 38.sp, lineHeight = 50.sp)
                MsgKind.LOCATION_REQUEST -> LocationRequestCard(mine, onShare)
                MsgKind.LOCATION -> m.location?.let { LocationCard(it) }
                else -> Box(
                    Modifier
                        .clip(
                            if (mine) RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp)
                            else RoundedCornerShape(20.dp, 20.dp, 20.dp, 6.dp)
                        )
                        .background(if (mine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)
                        .then(if (m.kind == MsgKind.TEXT && !m.pending && m.id.isNotEmpty())
                            Modifier.combinedClickable(onLongClickLabel = "交给小橘", onLongClick = onMenu, onClick = {})
                        else Modifier)
                        .padding(horizontal = 15.dp, vertical = 10.dp),
                ) {
                    Text(
                        m.text.orEmpty(),
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (mine) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            Row(Modifier.padding(top = 4.dp, start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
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
        Text("［表情］${Stickers.label(id)}", color = MaterialTheme.colorScheme.primary)
        return
    }
    var expanded by remember(id) { mutableStateOf(false) }
    val ratio = Stickers.aspectRatios[sticker.id] ?: 1f
    val width = (136f * minOf(1.32f, ratio)).dp
    AnimatedSticker(sticker.id, Modifier.width(width).aspectRatio(ratio).clip(RoundedCornerShape(18.dp))
        .clickable(onClickLabel = "放大表情") { expanded = true })
    if (expanded) {
        Dialog(onDismissRequest = { expanded = false }) {
            AnimatedSticker(sticker.id, Modifier.width(320.dp).heightIn(max = 400.dp).aspectRatio(ratio).clip(RoundedCornerShape(22.dp))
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
                    val animation = GifDrawable.fromAsset(context, "stickers/$id.gif")
                    animation.setLoopLimit(0)
                    setImageDrawable(animation)
                    if (!animation.isRunning) animation.start()
                }
            },
            onReset = null,
            onRelease = { view ->
                (view.drawable as? GifDrawable)?.stop()
                view.setImageDrawable(null)
            },
        )
    }
}

@Composable
private fun RemindRow(m: Message, state: ChatUiState, onAnswer: (Message, String) -> Unit) {
    val water = (m.remind ?: "water") == "water"
    val mine = m.from == state.seat.wire
    // 找到这条提醒的回执（如果有）
    val ack = state.messages.firstOrNull { it.kind == MsgKind.ACK && it.ackOf == m.id }
    val colors = MaterialTheme.colorScheme
    val action = if (water) "喝水" else "起来动动"
    val done = if (water) "喝了" else "站起来啦"
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(colors.surface)
        .padding(horizontal = 14.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text((if (water) "💧  " else "🧍  ") + (if (mine) "你提醒${state.partnerName}" else "${state.partnerName}提醒你") + action,
            style = MaterialTheme.typography.bodyMedium)
        if (ack != null) {
            Text(if (ack.answer == "later") "等会儿 ✓" else "$done ✓", style = MaterialTheme.typography.bodySmall,
                color = colors.primary, modifier = Modifier.padding(top = 4.dp))
        } else if (!mine) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(onClick = { onAnswer(m, "later") }) { Text("等会儿") }
                FilledTonalButton(onClick = { onAnswer(m, "done") }, colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = colors.primaryContainer, contentColor = colors.onPrimaryContainer)) { Text(done) }
            }
        }
    }
}

@Composable
private fun AiRow(text: String, model: String, by: String, streaming: Boolean, stickerId: String? = null) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(colors.surface)
        .padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("🍊 小橘", style = MaterialTheme.typography.titleMedium, color = colors.primary)
            Text(listOfNotNull(by.takeIf { it.isNotEmpty() }?.let { "$it 问的" }, model.takeIf { it.isNotEmpty() })
                .joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (stickerId != null) StickerBubble(stickerId)
        else Text(if (streaming) text + "▍" else text, style = MaterialTheme.typography.bodyLarge)
    }
}

/* ---------- 工具 ---------- */

private fun seatLabel(wire: String): String = when (wire) {
    "lulu" -> "噜噜"
    "lumei" -> "噜妹"
    else -> wire
}

private fun hhmm(ts: Long): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ts))
