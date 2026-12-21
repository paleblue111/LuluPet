package com.lulu.pair.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lulu.pair.R
import com.lulu.pair.data.Seat
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

@Composable
fun PairScreen(initialUrl: String, onPair: (String, String, Seat) -> Unit) {
    var url by rememberSaveable { mutableStateOf(initialUrl) }
    var code by rememberSaveable { mutableStateOf("") }
    var seat by rememberSaveable { mutableStateOf(Seat.LULU) }
    val colors = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    val server = url.trim().trimEnd('/')
    val validUrl = server.toHttpUrlOrNull() != null && (server.startsWith("https://") || server.startsWith("http://"))
    val valid = validUrl && isValidCode(code)
    val showError = server.isNotEmpty() && !validUrl && code.isNotEmpty()

    Column(Modifier.fillMaxSize().systemBarsPadding().imePadding().verticalScroll(rememberScrollState())
        .padding(horizontal = 22.dp, vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        Column(Modifier.widthIn(max = 440.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Image(painterResource(R.drawable.pair_welcome), contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().aspectRatio(2.05f).clip(RoundedCornerShape(26.dp)))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("噜噜信使", style = MaterialTheme.typography.titleLarge, fontSize = 27.sp, lineHeight = 35.sp)
                Text("连上你们的服务器，开启两个人的聊天。", style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant)
            }
            Surface(shape = MaterialTheme.shapes.large) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text("服务器地址") }, placeholder = { Text("https://lulu.example.com") },
                        leadingIcon = { Icon(Icons.Rounded.Language, null) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                        isError = showError, shape = MaterialTheme.shapes.medium)
                    if (showError) Text("请填写完整地址，例如 https://lulu.example.com", color = colors.error,
                        style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(code, { code = formatCode(it).replace(" ", "") }, Modifier.fillMaxWidth(),
                        label = { Text("配对码") }, placeholder = { Text("输入或粘贴 24 位配对码") },
                        leadingIcon = { Icon(Icons.Rounded.Key, null) },
                        singleLine = true, visualTransformation = PairCodeGroups, shape = MaterialTheme.shapes.medium,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters,
                            autoCorrectEnabled = false, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }))
                    Text("我的身份", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp))
                    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        for (option in Seat.entries) {
                            val selected = option == seat
                            val shape = MaterialTheme.shapes.medium
                            Row(Modifier.weight(1f).clip(shape)
                                .background(if (selected) colors.primaryContainer else colors.background)
                                .border(1.dp, if (selected) colors.primary else colors.outlineVariant, shape)
                                .selectable(selected, role = Role.RadioButton) { seat = option }
                                .padding(horizontal = 10.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                Avatar(option, Modifier.size(34.dp))
                                Text(option.label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                                if (selected) Icon(Icons.Rounded.CheckCircle, null, Modifier.size(18.dp), tint = colors.primary)
                            }
                        }
                    }
                }
            }
            Button(onClick = { focus.clearFocus(); onPair(server, code, seat) }, enabled = valid,
                modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp), shape = MaterialTheme.shapes.medium) {
                Text("开始配对", style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

// 空格只用于显示，不写回输入值，避免输入法编辑第五个字符后光标跑到分隔符前面。
internal object PairCodeGroups : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val grouped = text.text.chunked(4).joinToString(" ")
        return TransformedText(AnnotatedString(grouped), object : OffsetMapping {
            override fun originalToTransformed(offset: Int) = (offset + offset / 4).coerceAtMost(grouped.length)
            override fun transformedToOriginal(offset: Int) = offset - offset / 5
        })
    }
}

fun formatCode(raw: String): String = raw.uppercase().filter { it in "ABCDEFGHJKLMNPQRSTUVWXYZ23456789" }
    .take(24).chunked(4).joinToString(" ")

fun isValidCode(code: String): Boolean =
    code.replace(" ", "").length == 24 && code.replace(" ", "").all { it in "ABCDEFGHJKLMNPQRSTUVWXYZ23456789" }
