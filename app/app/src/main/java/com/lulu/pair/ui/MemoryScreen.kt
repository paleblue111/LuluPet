package com.lulu.pair.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lulu.pair.data.*
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private val people = mapOf("both" to "我们", "lulu" to "噜噜", "lumei" to "噜妹")
private val categories = mapOf("preference" to "偏好", "fact" to "事实", "date" to "重要日期", "wish" to "愿望", "event" to "经历")

private fun MemoryCard.statusLabel(): String = when (status) {
    "confirmed" -> "已确认"
    "paused" -> "暂停使用"
    "stale" -> "超过 90 天，待复核"
    else -> "待确认"
}

@Composable
private fun Choices(options: Map<String, String>, selected: String, onSelect: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        options.forEach { (key, label) -> FilterChip(selected == key, { onSelect(key) }, label = { Text(label) }) }
    }
}

@Composable
internal fun MemoryScreen(state: ChatUiState, vm: ChatViewModel, seed: MemoryDraft?, onClose: () -> Unit, onAsked: () -> Unit) {
    val book = state.memory
    var draft by remember { mutableStateOf(seed) }
    var binding by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var subject by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("") }
    var action by remember { mutableStateOf("") }
    var target by remember { mutableStateOf<MemoryCard?>(null) }
    val colors = MaterialTheme.colorScheme
    fun closeDialog() { draft = null; binding = false; target = null; vm.clearMemoryDialog() }
    BackHandler(onBack = onClose)
    Surface(Modifier.fillMaxSize(), color = colors.background) {
        Column(Modifier.systemBarsPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回") }
                Text("长期记忆", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                if (book != null) FilledTonalButton(onClick = {
                    vm.clearMemoryDialog()
                    if (book.bound) draft = MemoryDraft() else binding = true
                }) { Text(if (book.bound) "＋ 新增" else "绑定设备") }
            }
            if (book == null) {
                Text("正在等待记忆库重新连接…", Modifier.padding(20.dp))
                return@Column
            }
            val entries = remember(book, query, subject, kind, state.seat) {
                book.cards.filter { it.matches(query, subject, kind) }
                    .sortedByDescending { it.canConfirm(state.seat) }
            }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 2.dp, 16.dp, 30.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Surface(color = colors.primaryContainer, shape = MaterialTheme.shapes.large) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("🍊  两个人，一本记忆", style = MaterialTheme.typography.titleMedium)
                            Text(if (book.bound) "个人记忆由当事人确认，共同记忆需要两人确认。默认只保存在你们的服务器上。"
                                else "你可以查看全部记忆。绑定${state.meName}的设备后，才能提议、确认或更正。",
                                style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                if (book.smart && book.bound) item("smart-tools") { SmartMemoryTools(book, state, vm, onAsked) }
                item {
                    OutlinedTextField(query, { query = it.take(100) }, Modifier.fillMaxWidth(), singleLine = true,
                        placeholder = { Text("搜记忆、日期，不调用模型") }, shape = MaterialTheme.shapes.large,
                        leadingIcon = { Icon(Icons.Outlined.Search, null) })
                    Choices(mapOf("" to "所有人") + people, subject) { subject = it }
                    Choices(mapOf("" to "全部") + categories, kind) { kind = it }
                }
                state.memoryError?.let { item { Text(it, color = colors.error) } }
                if (entries.isEmpty()) item {
                    Text(if (book.cards.isEmpty()) "还没有长期记忆。可以长按聊天文字，留下第一条。" else "没有匹配的记忆。",
                        color = colors.onSurfaceVariant)
                }
                items(entries, key = { it.id }) { card ->
                    MemoryEntry(card, book, state, vm) { op ->
                        vm.clearMemoryDialog()
                        when (op) {
                            "correct" -> draft = MemoryDraft(prior = card)
                            "history" -> vm.nestCommand(card.action(op))
                            else -> { target = card; action = op }
                        }
                    }
                }
            }
        }
    }
    if (book == null) return
    if (!book.bound && (binding || draft != null)) {
        BindingSheet(state, vm, ::closeDialog)
    } else if (book.bound) {
        LaunchedEffect(Unit) { binding = false }
        draft?.let { value ->
            MemoryEditor(value, state, vm) {
                closeDialog()
                query = ""; subject = ""; kind = ""
            }
        }
        target?.let { card ->
            if (book.cards.any { it.id == card.id && it.revision == card.revision }) {
                MemoryAction(action, card, book, state, vm, ::closeDialog, onAsked)
            } else LaunchedEffect(card) { closeDialog() }
        }
    }
    state.history?.let { past ->
        LuluSheet("曾经确认过的版本", vm::clearMemoryDialog) {
            if (past.history.isEmpty()) Text("没有更早的已确认版本。")
            else Text("最近 20 个旧版本仅供回看，不会用于问答。")
            past.history.forEach { entry ->
                Text("${people[entry.subject]} · ${categories[entry.kind]} · ${localTime(entry.verifiedAt)} 至 ${localTime(entry.ended)}",
                    style = MaterialTheme.typography.bodySmall, color = colors.primary)
                Text(listOfNotNull(entry.date, entry.title).joinToString(" · "))
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun MemoryEntry(card: MemoryCard, book: MemoryBook, state: ChatUiState, vm: ChatViewModel, onAction: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val seat = state.seat.wire
    val allowed = seat in card.allowed
    var menu by remember(card.revision) { mutableStateOf(false) }
    Surface(shape = MaterialTheme.shapes.large) {
        Column(Modifier.fillMaxWidth().padding(16.dp, 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${people[card.subject]} · ${categories[card.kind]} · ${card.statusLabel()}", Modifier.weight(1f),
                    style = MaterialTheme.typography.labelLarge, color = colors.primary)
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "管理记忆") }
                    DropdownMenu(menu, { menu = false }, shape = MaterialTheme.shapes.medium, containerColor = colors.surface) {
                        fun choose(action: String) { menu = false; onAction(action) }
                        DropdownMenuItem({ Text("查看旧版本") }, { choose("history") })
                        if (book.bound) {
                            DropdownMenuItem({ Text("提出更正") }, { choose("correct") })
                            if (card.status == "confirmed") DropdownMenuItem({ Text("暂停使用") }, { choose("pause") })
                            if (card.status == "pending") DropdownMenuItem({ Text("放弃提议") }, { choose("reject") })
                            DropdownMenuItem({ Text("忘掉这件事", color = colors.error) }, { choose("forget") })
                        }
                    }
                }
            }
            Text(listOfNotNull(card.date, card.title).joinToString(" · "), style = MaterialTheme.typography.titleMedium)
            val by = card.confirmations.joinToString("、") { people[it].orEmpty() }
            val proposer = if (card.automatic) "小橘自动整理" else "${people[card.author]}提议"
            Text("$proposer · ${localTime(card.createdAt)}" + if (by.isNotEmpty()) " · $by 已确认" else "",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            if (card.saidAt != null) Text("原话来自${people[card.saidBy]} · ${localTime(card.saidAt)}",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            if (card.status == "pending" && card.deadline != null) Text("${localTime(card.deadline)} 前未确认将清除提议",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            if (card.status == "confirmed") Text(when (card.allowed.size) {
                2 -> if (book.joint("context")) "双方已允许 · 可按需自动引用" else "双方已允许 · 仅在主动选择时引用"
                1 -> "${people[card.allowed.first()]}已允许引用 · 等待另一人"
                else -> "仅保存在共同记忆中"
            }, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                if (book.bound && card.canConfirm(state.seat)) {
                    FilledTonalButton(onClick = { onAction("confirm") }) { Text("确认记忆") }
                }
                if (book.bound && card.status == "confirmed" && book.provider != null) {
                    if (card.allowed.size == 2) TextButton(onClick = { onAction("ask") }) { Text("引用提问") }
                    TextButton(onClick = { onAction(if (allowed) "revoke" else "allow") }) { Text(if (allowed) "撤销授权" else "允许引用") }
                }
                card.sourceId?.let { TextButton(onClick = { vm.viewSource(it) }) { Text("查看原话") } }
            }
        }
    }
}

@Composable
private fun BindingSheet(state: ChatUiState, vm: ChatViewModel, onClose: () -> Unit) {
    var code by remember { mutableStateOf("") }
    LuluSheet("绑定${state.meName}的设备", onClose) {
        Text("请向服务器管理员单独领取${state.meName}的一次性设备码。有效期 10 分钟，不是两人共用的配对码。")
        Text("绑定会替换该角色之前的设备。记忆仍然双方可见。", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(code, { code = formatCode(it).replace(" ", "") }, Modifier.fillMaxWidth(), singleLine = true,
            visualTransformation = PairCodeGroups, label = { Text("24 位设备码") })
        state.memoryError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(onClick = { vm.nestCommand(buildJsonObject { put("t", "memory.bind"); put("code", code) }) },
            enabled = isValidCode(code), modifier = Modifier.fillMaxWidth()) { Text("绑定本机") }
    }
}

@Composable
private fun MemoryEditor(draft: MemoryDraft, state: ChatUiState, vm: ChatViewModel, onClose: () -> Unit) {
    var title by remember(draft) { mutableStateOf(draft.title) }
    var person by remember(draft) { mutableStateOf(draft.subject) }
    var kind by remember(draft) { mutableStateOf(draft.prior?.kind ?: "preference") }
    var date by remember(draft) { mutableStateOf(draft.prior?.date.orEmpty()) }
    var submitted by remember(draft) { mutableStateOf(false) }
    val current = state.memory?.cards?.find { it.id == draft.id }
    val changed = current?.revision != draft.prior?.revision
    LaunchedEffect(current, state.memoryError) {
        if (submitted && state.memoryError != null) submitted = false
        if (submitted && changed) {
            if (current?.title == title.trim()) onClose() else submitted = false
        }
    }
    LuluSheet(if (draft.prior == null) "新增长期记忆" else "提出更正", onClose) {
        Text("这是关于谁的？")
        Choices(people, person) { person = it }
        Choices(categories, kind) { kind = it }
        if (kind == "date") OutlinedTextField(date, { date = it.take(10) }, Modifier.fillMaxWidth(),
            label = { Text("日期 · 例如 2026-12-21") }, singleLine = true)
        OutlinedTextField(title, { title = Wire.clampText(it) }, Modifier.fillMaxWidth(), minLines = 2, maxLines = 5,
            label = { Text("想让小橘记住的事") })
        Text("提交后由${if (person == "both") "两人分别" else people[person]}确认，暂不发送给模型。不要记录密码、证件、健康或财务隐私。",
            style = MaterialTheme.typography.bodySmall)
        if (draft.prior != null) Text("提交会暂停旧内容，原有引用授权不会沿用。", color = MaterialTheme.colorScheme.primary)
        if (changed && !submitted) Text("记录已变更，请关闭后重新查看。")
        state.memoryError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(onClick = {
            vm.clearMemoryDialog()
            submitted = vm.nestCommand(draft.propose(title, person, kind, date))
        }, enabled = !submitted && !changed && title.isNotBlank() && (kind != "date" || date.length == 10),
            modifier = Modifier.fillMaxWidth()) { Text(if (submitted) "正在提交…" else "提交确认") }
    }
}

@Composable
private fun MemoryAction(op: String, card: MemoryCard, book: MemoryBook, state: ChatUiState, vm: ChatViewModel,
    onClose: () -> Unit, onAsked: () -> Unit) {
    val label = "${people[card.subject]} · ${categories[card.kind]}\n" + listOfNotNull(card.date, card.title).joinToString(" · ")
    if (op == "ask") {
        var question by remember { mutableStateOf("") }
        LuluSheet("引用记忆问小橘", onClose) {
            Text(label)
            Text("只把上面的记忆和本次问题发送给 ${book.provider}。不会附带原话或其他聊天。回答双方可见。")
            OutlinedTextField(question, { question = Wire.clampText(it) }, Modifier.fillMaxWidth(), label = { Text("想问什么？") })
            state.askBlock?.let { Text(it) }
            Button(onClick = { if (vm.askAi(question, memory = card)) onAsked() }, enabled = question.isNotBlank() && state.askBlock == null,
                modifier = Modifier.fillMaxWidth()) { Text("引用并提问") }
        }
        return
    }
    val (title, detail) = when (op) {
        "confirm" -> "确认记忆" to "以${state.meName}的身份确认。确认不代表允许发送给模型。"
        "pause" -> "暂停使用" to "停止引用并清除双方的模型授权。重新使用前需要再次确认。"
        "allow" -> "允许引用" to "两人都允许后，任一方可选择这一条发给 ${book.provider}。若双方另行开启自动引用，相关提问也可能使用它。"
        "revoke" -> "撤销授权" to "立即停止使用这条记忆提问。已发给服务商的内容无法撤回。"
        "reject" -> "放弃提议" to "清除这条候选。若是更正，旧记忆仍暂停使用。"
        "forget" -> "忘掉这件事" to "删除双方的这条记忆、所有旧版本和授权。聊天原话、已有回答、随手记、提醒及备份不变。"
        else -> return
    }
    LuluDialog(title, Icons.Outlined.AutoStories, onClose, title, {
        val frame = if (op == "allow" || op == "revoke") card.action("allow", book, op == "allow") else card.action(op)
        if (vm.nestCommand(frame)) onClose()
    }, destructive = op == "forget" || op == "reject") {
        Text(label, style = MaterialTheme.typography.titleMedium)
        Text(detail)
    }
}
