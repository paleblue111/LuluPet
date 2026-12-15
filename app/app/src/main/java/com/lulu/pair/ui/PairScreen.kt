package com.lulu.pair.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lulu.pair.data.Seat
import com.lulu.pair.ui.theme.LuluColors

/** 配对页：服务器地址 + 配对码 + 选座位。 */
@Composable
fun PairScreen(initialUrl: String, onPair: (String, String, Seat) -> Unit) {
    var url by rememberSaveable { mutableStateOf(initialUrl) }
    var code by rememberSaveable { mutableStateOf("") }
    var seat by rememberSaveable(stateSaver = SeatSaver) { mutableStateOf(Seat.LULU) }
    val valid = url.trim().startsWith("http") && code.replace(" ", "").length == 24

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .systemBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("🍊", fontSize = 54.sp)
        Spacer(Modifier.height(10.dp))
        Text("噜噜信使", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(6.dp))
        Text(
            "只属于你们两个人的地方。\n不用注册，接上自己的服务器就行。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            lineHeight = 22.sp,
        )
        Spacer(Modifier.height(28.dp))

        Field("服务器地址") {
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                singleLine = true,
                placeholder = { Text("https://lulu.example.com") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            )
        }
        Spacer(Modifier.height(14.dp))

        Field("配对码") {
            OutlinedTextField(
                value = code,
                onValueChange = { code = formatCode(it) },
                singleLine = true,
                placeholder = { Text("XXXX XXXX XXXX XXXX XXXX XXXX") },
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Characters,
                    imeAction = ImeAction.Done,
                ),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            )
        }
        Spacer(Modifier.height(18.dp))

        Field("我是") {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                Seat.entries.forEachIndexed { i, s ->
                    SegmentedButton(
                        selected = seat == s,
                        onClick = { seat = s },
                        shape = SegmentedButtonDefaults.itemShape(i, Seat.entries.size),
                    ) { Text(s.label) }
                }
            }
        }
        Spacer(Modifier.height(26.dp))

        Button(
            onClick = { onPair(url.trim(), code.replace(" ", ""), seat) },
            enabled = valid,
            modifier = Modifier.fillMaxWidth().height(50.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = LuluColors.accent),
        ) { Text("配对", style = MaterialTheme.typography.titleMedium) }

        Spacer(Modifier.height(18.dp))
        Text(
            "两个人的小圈子，不用给任何人看。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Field(label: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        content()
    }
}

/** rememberSaveable 存 Seat：写名字，读的时候按名字找回来。 */
private val SeatSaver = androidx.compose.runtime.saveable.Saver<Seat, String>(
    save = { it.wire },
    restore = { Seat.from(it) ?: Seat.LULU },
)

/** 每 4 位一组，只留合法字符（和服务端的字母表一致）。 */
fun formatCode(raw: String): String {
    val clean = raw.uppercase().filter { it in "ABCDEFGHJKLMNPQRSTUVWXYZ23456789" }.take(24)
    return clean.chunked(4).joinToString(" ")
}

/** 校验配对码是不是 24 位合法字符。 */
fun isValidCode(code: String): Boolean =
    code.replace(" ", "").length == 24 && code.replace(" ", "").all { it in "ABCDEFGHJKLMNPQRSTUVWXYZ23456789" }
