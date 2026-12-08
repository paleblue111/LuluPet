package com.lulu.pair.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lulu.pair.data.Sticker
import com.lulu.pair.data.StickerSearch
import com.lulu.pair.ui.theme.LuluColors

/**
 * 表情面板：搜索 + 快捷栏 + 按分组。
 * 搜表情支持名字 / 全拼 / 首字母（「bb」→ 抱抱），规则和原项目 StickerSearch 一致。
 */
@Composable
fun StickerSheet(quickBar: List<String>, onPick: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    val results = remember(query) {
        StickerSearch.search(query, Stickers.all, Stickers.groupTitles)
    }

    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 240.dp, max = 380.dp)
            .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
            .background(MaterialTheme.colorScheme.surface)
            .navigationBarsPadding(),
    ) {
        Box(
            Modifier
                .padding(top = 8.dp, start = 14.dp, end = 14.dp, bottom = 8.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(horizontal = 12.dp, vertical = 9.dp),
        ) {
            if (query.isEmpty()) {
                Text("搜表情：抱抱 / bb / baobao", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            BasicTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                textStyle = TextStyle(fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface),
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (results != null) {
            if (results.isEmpty()) {
                Text(
                    "没找到这个表情，换个名字或拼音试试～",
                    Modifier.padding(16.dp),
                    fontSize = 12.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(6),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) { items(results) { StickerCell(it, onPick) } }
            }
            return@Column
        }

        // 快捷栏
        SectionTitle("快捷栏")
        LazyVerticalGrid(
            columns = GridCells.Fixed(8),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.height(52.dp),
        ) {
            items(quickBar.mapNotNull { Stickers.byId[it] }) { StickerCell(it, onPick, small = true) }
        }

        // 分组
        LazyVerticalGrid(
            columns = GridCells.Fixed(6),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.weight(1f),
        ) {
            Stickers.groups.forEach { (group, title) ->
                item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(6) }) {
                    SectionTitle(title)
                }
                items(Stickers.all.filter { it.group == group }) { StickerCell(it, onPick) }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        modifier = Modifier.padding(start = 14.dp, top = 8.dp, bottom = 4.dp),
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** 一个格子：有内置图就显示图，没有就显示名字（第一版先用名字，图后续导入）。 */
@Composable
private fun StickerCell(s: Sticker, onPick: (String) -> Unit, small: Boolean = false) {
    val ctx = LocalContext.current
    val res = remember(s.id) {
        ctx.resources.getIdentifier("sticker_${s.id}", "drawable", ctx.packageName)
    }
    Column(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable { onPick(s.id) }
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(if (small) 32.dp else 44.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(LuluColors.accentSoft)
                .border(1.dp, LuluColors.accent.copy(alpha = 0.2f), RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (res != 0) {
                androidx.compose.foundation.Image(
                    painter = androidx.compose.ui.res.painterResource(res),
                    contentDescription = s.label,
                    modifier = Modifier.size(if (small) 32.dp else 44.dp),
                )
            } else {
                Text("🐹", fontSize = if (small) 14.sp else 18.sp)
            }
        }
        if (!small) {
            Text(
                s.label,
                fontSize = 9.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
