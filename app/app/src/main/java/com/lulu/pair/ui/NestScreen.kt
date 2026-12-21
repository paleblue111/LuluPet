package com.lulu.pair.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lulu.pair.data.*

internal fun kindLabel(kind: String) = when (kind) {
    "task" -> "待办"
    "wish" -> "愿望"
    "note" -> "随手记"
    else -> "全部"
}

@Composable
internal fun ReminderBanner(item: NestItem, onOpen: () -> Unit, onSeen: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 14.dp)) {
            Icon(Icons.Outlined.Notifications, "到点提醒")
            Text("到时间啦 · ${item.title}", Modifier.weight(1f).clickable(onClick = onOpen).padding(10.dp),
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            TextButton(onClick = onSeen) { Text("知道了") }
        }
    }
}

@Composable
internal fun NestScreen(state: ChatUiState, vm: ChatViewModel, onClose: () -> Unit, onEdit: (NestDraft) -> Unit, onMemory: (MemoryDraft?) -> Unit) {
    var filter by rememberSaveable { mutableStateOf("all") }
    var query by rememberSaveable { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<NestItem?>(null) }
    val colors = MaterialTheme.colorScheme
    val nest = state.nest
    BackHandler(onBack = onClose)
    Surface(Modifier.fillMaxSize(), color = colors.background) {
        Column(Modifier.systemBarsPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回聊天") }
                Text("小橘的小窝", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                FilledTonalButton(onClick = { adding = true }, enabled = state.nestSupported) { Text("＋ 新增") }
            }
            if (nest == null) {
                Text(when {
                    state.conn !is ConnState.Online -> "连接服务器后即可查看小窝"
                    !state.nestSupported -> "小窝需要 0.2.0 或更新的服务器。旧版会附带聊天历史，问答已暂停。"
                    else -> "正在同步小窝…"
                }, Modifier.padding(24.dp))
                return@Column
            }
            if (!state.nestSupported) Text("连接中 · 当前为上次同步的内容", Modifier.padding(horizontal = 18.dp))
            val entries = nest.items.filter { filter == "all" || it.kind == filter }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 6.dp, 16.dp, 32.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item("intro") {
                    Surface(color = colors.primaryContainer, shape = MaterialTheme.shapes.large) {
                        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text("🍊  两个人的共同清单", style = MaterialTheme.typography.titleMedium)
                            Text("长按聊天文字，记下小事、愿望和约定。只有主动提问才会调用模型。",
                                style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                state.memory?.let { book ->
                    item("memory") {
                        val pending = book.cards.count { it.canConfirm(state.seat) }
                        DialogItem(Icons.Outlined.AutoStories, "长期记忆", when {
                            !book.bound -> "查看共同记忆 · 绑定设备后可确认"
                            pending > 0 -> "$pending 条等你确认 · 搜索两个人记下的事"
                            else -> "按人查偏好、事实和重要日期"
                        }) { onMemory(null) }
                    }
                }
                item("search") {
                    OutlinedTextField(query, { query = it.take(80) }, Modifier.fillMaxWidth(), singleLine = true,
                        shape = MaterialTheme.shapes.large, placeholder = { Text("搜索聊天原话") },
                        trailingIcon = {
                            IconButton(onClick = { vm.findText(query) }, enabled = state.nestSupported && query.isNotBlank()) {
                                Icon(Icons.Outlined.Search, "查找原话")
                            }
                        })
                }
                item("categories") {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (kind in listOf("all", "task", "wish", "note")) {
                            FilterChip(filter == kind, { filter = kind }, label = { Text(kindLabel(kind)) })
                        }
                    }
                }
                if (entries.isEmpty()) item {
                    Text("这里还没有记录，点右上角新增吧。", Modifier.padding(vertical = 22.dp), color = colors.onSurfaceVariant)
                }
                items(entries, key = { it.id }) { item ->
                    NestCard(item, state, vm, onEdit = { onEdit(NestDraft(item.kind, item = item)) }, onDelete = { deleting = item },
                        onMemory = { onMemory(MemoryDraft(title = item.title, sourceId = item.sourceId)) })
                }
                item("usage") {
                    val usage = nest.usage
                    Text("近 30 天本地回忆 ${usage.localCalls} 次（不调用模型），模型问答 ${usage.calls} 次，失败 ${usage.failures} 次。已统计输入 ${usage.inputTokens}、输出 ${usage.outputTokens} Token，${usage.unmetered} 次用量待核对。",
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
        }
    }
    if (adding) LuluSheet("一起记点什么？", { adding = false }) {
        fun add(kind: String) { adding = false; onEdit(NestDraft(kind)) }
        DialogItem(Icons.Outlined.CheckCircleOutline, "待办", "约定一件事，也可以设置提醒") { add("task") }
        DialogItem(Icons.Outlined.FavoriteBorder, "愿望", "想去的地方、想吃的东西") { add("wish") }
        DialogItem(Icons.Outlined.BookmarkBorder, "随手记", "简单收藏，不作为已确认事实") { add("note") }
    }
    deleting?.let { item ->
        LuluDialog("从小窝删除？", Icons.Outlined.Delete, { deleting = null }, "删除", {
            vm.nestCommand(item.action("delete")); deleting = null
        }, destructive = true) {
            Text("双方的这条记录和关联提醒都会删除，聊天原话会保留。")
            Text(item.title, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun NestCard(item: NestItem, state: ChatUiState, vm: ChatViewModel, onEdit: () -> Unit, onDelete: () -> Unit, onMemory: () -> Unit) {
    val mine = item.author == state.seat.wire
    val colors = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.large) {
        Column(Modifier.fillMaxWidth().padding(16.dp, 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${kindLabel(item.kind)} · ${Seat.from(item.author)?.label}添加", Modifier.weight(1f),
                    style = MaterialTheme.typography.labelLarge, color = colors.primary)
                if (!item.done && (!item.joined || item.fired)) IconButton(onClick = onEdit, enabled = state.nestSupported) {
                    Icon(Icons.Outlined.Edit, "编辑")
                }
                IconButton(onClick = onDelete, enabled = state.nestSupported) { Icon(Icons.Outlined.Delete, "删除") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (item.kind == "task") Checkbox(item.done, { vm.nestCommand(item.action("done", it)) }, enabled = state.nestSupported)
                Text(item.title, style = MaterialTheme.typography.bodyLarge,
                    textDecoration = if (item.done) TextDecoration.LineThrough else null)
            }
            item.remindAt?.let { at ->
                val who = if (item.joined) "两人提醒" else if (mine) "提醒我" else "提醒${state.partnerName}"
                Text("${localTime(at)} · $who${if (item.fired) " · 已到期" else ""}",
                    Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            if (item.joined && mine && !item.fired) {
                Text("如需改期，请先让对方退出提醒。", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                item.sourceId?.let { TextButton(onClick = { vm.viewSource(it) }) { Text("查看原话") } }
                if (item.kind == "note" && state.memory != null) {
                    TextButton(onClick = onMemory) { Text("提为长期记忆") }
                }
                if (item.needsNotice(state.seat)) {
                    TextButton(onClick = { vm.nestCommand(item.action("seen")) }) { Text("知道了") }
                } else if (!mine && item.remindAt != null && !item.fired) {
                    TextButton(onClick = { vm.nestCommand(item.action("join", !item.joined)) }) {
                        Text(if (item.joined) "退出提醒" else "也提醒我")
                    }
                }
            }
        }
    }
}

@Composable
internal fun OriginalSheet(results: TextResults, onSource: (String) -> Unit, onClose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val search = results.anchor == null
    key(results) {
        LuluSheet(if (search) "聊天搜索" else "聊天原话", onClose) {
            if (search) Text(if (results.rows.isEmpty()) "没有找到相关文字" else "最近 ${results.rows.size} 条匹配，点击查看上下文")
            else Text("引用的文字已标出 · 前后各最多三条文字", style = MaterialTheme.typography.bodySmall)
            // 限制上下文的高度，保留高亮原话全文。
            for (row in results.rows) {
                val selected = row.id == results.anchor
                Column(Modifier.fillMaxWidth().background(if (selected) colors.primaryContainer else colors.background,
                    MaterialTheme.shapes.medium).clickable(enabled = search) { onSource(row.id) }.padding(12.dp)) {
                    Text("${if (selected) "原话 · " else ""}${Seat.from(row.from)?.label ?: "小橘"} · ${localTime(row.ts)}",
                        style = MaterialTheme.typography.labelMedium, color = colors.primary)
                    Text(row.text, maxLines = if (selected) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
