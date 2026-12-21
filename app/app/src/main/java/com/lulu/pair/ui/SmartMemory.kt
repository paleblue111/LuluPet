package com.lulu.pair.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lulu.pair.data.MemoryBook
import com.lulu.pair.data.Wire
import java.time.LocalDate
import java.time.ZoneId

private val modes = mapOf("extract" to "自动整理", "history" to "本地历史回忆", "context" to "问答自动引用")

@Composable
internal fun SmartMemoryTools(book: MemoryBook, state: ChatUiState, vm: ChatViewModel, onAsked: () -> Unit) {
    var dialog by remember { mutableStateOf("") }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(onClick = { dialog = "lookup" }, modifier = Modifier.weight(1f)) { Text("问回忆") }
        OutlinedButton(onClick = { dialog = "options" }, modifier = Modifier.weight(1f)) { Text("记忆授权") }
    }
    if (dialog == "lookup") {
        var query by remember { mutableStateOf("") }
        LuluSheet("问小橘 · 本地回忆", { dialog = "" }) {
            Text("只在自建服务器查找，不调用模型。问题和结果会进入双方聊天。")
            Text(if (book.joint("history")) "可查已确认记忆和双方允许的历史原话。" else "目前只查已确认记忆。回查聊天需双方开启历史回忆。",
                style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(query, { query = Wire.clampText(it) }, Modifier.fillMaxWidth(), label = { Text("想起哪件事？") }, maxLines = 4)
            listOf("噜妹上个月说想吃什么？", "噜噜喜欢喝什么？", "我们的纪念日是哪天？").forEach { sample ->
                SuggestionChip(onClick = { query = sample }, label = { Text(sample) })
            }
            Button(onClick = { if (vm.lookup(query)) onAsked() }, enabled = query.isNotBlank() && state.aiStreaming == null,
                modifier = Modifier.fillMaxWidth()) { Text("在共同聊天中查找") }
        }
    } else if (dialog == "options") {
        LuluSheet("记忆授权", { dialog = "" }) {
            Text("两个人都同意才生效，任一方可随时关闭。你正在设置${state.meName}的授权。")
            for ((mode, label) in modes) {
                val permissions = book.permissions.filter { it.mode == mode }
                val mine = permissions.firstOrNull { it.seat == state.seat.wire }
                val status = when {
                    book.joint(mode) -> "双方已开启"
                    mine != null -> "等待${state.partnerName}开启"
                    permissions.isNotEmpty() -> "${state.partnerName}已开启，等待你确认"
                    else -> "双方均未开启"
                }
                HorizontalDivider()
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(label, style = MaterialTheme.typography.titleMedium)
                        Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                    Switch(checked = mine != null, enabled = mode != "context" || book.provider != null || mine != null,
                        onCheckedChange = { dialog = if (it) mode else "off:$mode" })
                }
                Text(when (mode) {
                    "extract" -> "只从之后的新文字中找偏好、愿望、重要日期与经历，先交给你们确认。"
                    "history" -> if (book.joint(mode)) "共同范围：${localTime(permissions.maxOf { it.since })} 起，仅本地查找。" else "按时间、说话人和关键词找原话，不把历史发给模型。"
                    else -> if (book.provider == null) "尚未配置模型。" else "向 ${book.provider} 自动提供与本次提问相关、已获双方逐条授权的记忆。"
                }, style = MaterialTheme.typography.bodyMedium)
                if (mode == "history" && mine != null) {
                    TextButton(onClick = { dialog = mode }) { Text("调整我的起点 · ${localTime(mine.since)}") }
                }
            }
            state.memoryError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    } else if (dialog.isNotEmpty()) {
        val enable = !dialog.startsWith("off:")
        val mode = dialog.removePrefix("off:")
        val back = { dialog = "options" }
        var retro by remember { mutableStateOf(false) }
        var start by remember { mutableStateOf(LocalDate.now().minusMonths(1).withDayOfMonth(1).toString()) }
        val since = if (!retro) null else runCatching {
            LocalDate.parse(start).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }.getOrNull()?.takeIf { it in 0..System.currentTimeMillis() }
        LuluSheet((if (enable) "确认开启" else "确认关闭") + modes[mode], back) {
            Text(when {
                !enable && mode == "extract" -> "停止自动整理，并删除仍未确认的自动候选。已确认的记忆和手动提议会保留。"
                !enable && mode == "context" -> "停止自动引用并中止使用它的在途问答。不会取消单条手动授权，也无法追回已发送的内容。"
                !enable -> "立即停止小橘按问题查找历史。已进入聊天的回答不会删除。"
                mode == "extract" -> "双方开启后，仅在自建服务器用规则分析绑定设备发出的新文字。不会补扫旧聊天、自动确认或调用模型。敏感信息识别可能遗漏。"
                mode == "history" -> "回忆只在自建服务器完成，默认从双方开启后开始。指定过去日期会允许回查旧消息，实际范围取两人中更晚的起点。"
                else -> "双方开启后，普通提问可能自动向 ${book.provider} 发送最多 3 条相关记忆，包括之前双方已允许引用的记录。未授权的记忆、原始聊天和候选不会自动发送。"
            })
            if (enable && mode == "history") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(retro, { retro = it })
                    Text("我也允许回查之前的聊天")
                }
                if (retro) OutlinedTextField(start, { start = it.take(10) }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("起始日 · 年-月-日") }, isError = since == null)
            }
            Button(onClick = {
                if (vm.nestCommand(book.consent(mode, enable, since))) back()
            }, enabled = !retro || since != null, modifier = Modifier.fillMaxWidth()) {
                Text(if (enable) if (retro) "允许从 $start 回查" else "确认开启" else "确认关闭")
            }
        }
    }
}
