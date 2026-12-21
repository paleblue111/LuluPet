package com.lulu.pair.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lulu.pair.data.Message
import com.lulu.pair.data.NestDraft
import com.lulu.pair.data.Wire
import kotlinx.serialization.json.JsonObject
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale

private val dateTime = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm", Locale.ROOT).withResolverStyle(ResolverStyle.STRICT)
internal fun localTime(at: Long) = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(dateTime)

internal fun parseReminder(text: String, zone: ZoneId = ZoneId.systemDefault()): Long? = runCatching {
    val time = LocalDateTime.parse(text.trim(), dateTime)
    // 夏令时切换时不存在或重复的本地时刻不替用户猜。
    time.toInstant(zone.rules.getValidOffsets(time).single()).toEpochMilli()
}.getOrNull()

@Composable
internal fun MessageActions(msg: Message, state: ChatUiState, vm: ChatViewModel, onClose: () -> Unit, onEdit: (NestDraft) -> Unit, onMemory: () -> Unit) {
    var asking by remember { mutableStateOf(false) }
    var question by remember { mutableStateOf("") }
    LuluSheet(if (asking) "问小橘" else "交给小橘", onClose) {
        Text(msg.text.orEmpty(), style = MaterialTheme.typography.bodyLarge)
        if (!state.nestSupported) {
            Text("请连接 0.2.0 或更新的服务器")
        } else if (asking) {
            Text("只将上面这条原话和本次问题发给模型，提问和回答双方可见。请勿发送密码等敏感内容。",
                style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(question, { question = Wire.clampText(it) }, Modifier.fillMaxWidth(),
                label = { Text("想问什么？") }, maxLines = 4)
            state.askBlock?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            Button(onClick = { if (vm.askAi(question, msg.id)) onClose() }, modifier = Modifier.fillMaxWidth(),
                enabled = state.askBlock == null && question.isNotBlank()) { Text("引用并提问") }
        } else {
            DialogItem(Icons.Outlined.ChatBubbleOutline, "问这条", state.askBlock ?: "写下问题，再确认发送给模型") { asking = true }
            if (state.memory != null) DialogItem(Icons.Outlined.AutoStories, "长期记忆", "选择关于谁，由当事人确认", onMemory)
            DialogItem(Icons.Outlined.BookmarkBorder, "记下来", "存为共同随手记") { onEdit(NestDraft("note", msg)) }
            DialogItem(Icons.Outlined.FavoriteBorder, "加入愿望", "留一件想一起做的事") { onEdit(NestDraft("wish", msg)) }
            DialogItem(Icons.Outlined.CheckCircleOutline, "加入清单", "两个人都能编辑、勾选完成") { onEdit(NestDraft("task", msg)) }
            DialogItem(Icons.Outlined.Notifications, "设提醒", "选好时间，确认后在应用内提醒") { onEdit(NestDraft("task", msg, remind = true)) }
        }
    }
}

@Composable
internal fun NestEditor(draft: NestDraft, state: ChatUiState, onClose: () -> Unit, onSave: (JsonObject) -> Unit) {
    val item = draft.item
    val oldTime = item?.remindAt
    var title by remember(draft) { mutableStateOf(item?.title ?: draft.source?.text.orEmpty()) }
    var remind by remember(draft) { mutableStateOf(draft.remind || oldTime != null) }
    var time by remember(draft) { mutableStateOf(localTime(oldTime ?: (System.currentTimeMillis() + 3600000))) }
    val canSchedule = item == null || item.author == state.seat.wire
    val at = when {
        !remind -> null
        oldTime != null && time == localTime(oldTime) -> oldTime
        else -> parseReminder(time)
    }
    val changed = oldTime != at
    val valid = !remind || (at != null && (!changed || at > System.currentTimeMillis()))
    val stale = item != null && state.nest?.items?.find { it.id == item.id }?.revision != item.revision
    LuluSheet((if (item == null) "新增" else "编辑") + kindLabel(draft.kind), onClose) {
        Text("两个人都能查看和修改 · 不发送给模型", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(title, { title = Wire.clampText(it) }, Modifier.fillMaxWidth(), minLines = 2, maxLines = 5,
            label = { Text("内容") }, shape = MaterialTheme.shapes.medium)
        if (draft.kind == "task" && canSchedule) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("在应用内提醒我", Modifier.weight(1f))
                Switch(remind, { remind = it })
            }
            if (remind) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((label, minutes) in listOf("10 分钟后" to 10, "1 小时后" to 60)) {
                        SuggestionChip(onClick = { time = localTime(System.currentTimeMillis() + minutes * 60000L) }, label = { Text(label) })
                    }
                }
                OutlinedTextField(time, { time = it.take(16) }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("本机时间 · 年-月-日 时:分") }, isError = !valid)
                Text(if (!valid) "请选择有效的未来时间，例如 2027-06-01 09:30" else
                    "${ZoneId.systemDefault().id} · 对方需自行加入。离线时不推送，重连后可补看。",
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        if (stale) Text("记录已更新或删除，请关闭后重新打开。", color = MaterialTheme.colorScheme.error)
        if (!state.nestSupported) Text("等待重新连接…")
        Button(onClick = { onSave(draft.save(title, at)) }, modifier = Modifier.fillMaxWidth(),
            enabled = state.nestSupported && !stale && title.isNotBlank() && valid) {
            Text(when {
                !changed -> "保存到小窝"
                remind -> "确认设置提醒"
                else -> "确认取消提醒并保存"
            })
        }
    }
}
