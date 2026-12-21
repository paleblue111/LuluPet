package com.lulu.pair.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lulu.pair.data.Sticker
import com.lulu.pair.data.StickerSearch

@Composable
fun StickerSheet(quickBar: List<String>, onPick: (String) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable { mutableStateOf("") }
    val results = remember(query) { StickerSearch.search(query, Stickers.all, Stickers.groupTitles) }
    val colors = MaterialTheme.colorScheme
    val grid = rememberLazyGridState()
    val focus = LocalFocusManager.current
    LaunchedEffect(query, group) { grid.scrollToItem(0) }

    val keyboardOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    Column(Modifier.fillMaxWidth().heightIn(max = if (keyboardOpen) 214.dp else 364.dp).background(colors.surface)) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 4.dp).fillMaxWidth()
            .background(colors.background, MaterialTheme.shapes.medium).padding(start = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Rounded.Search, null, Modifier.size(19.dp), tint = colors.onSurfaceVariant)
            BasicTextField(query, { query = it }, Modifier.weight(1f).heightIn(min = 44.dp), singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
                cursorBrush = SolidColor(colors.primary), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                decorationBox = { field ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) Text("搜表情、拼音或首字母", style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        field()
                    }
                })
            if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                Icon(Icons.Rounded.Close, "清空搜索", Modifier.size(18.dp))
            }
        }
        if (results == null) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup()
                .padding(horizontal = 14.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((key, label) in listOf("" to "全部") + Stickers.groups) {
                    val selected = group == key
                    Text(label.substringBefore(" · "), style = MaterialTheme.typography.labelLarge,
                        color = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                        modifier = Modifier.clip(CircleShape)
                            .background(if (selected) colors.primaryContainer else colors.background)
                            .selectable(selected, role = Role.Tab) { group = key; focus.clearFocus() }
                            .padding(horizontal = 14.dp, vertical = 9.dp))
                }
            }
        }
        LazyVerticalGrid(columns = GridCells.Adaptive(60.dp), state = grid, modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            if (results != null) {
                if (results.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                    Text("没找到匹配的表情，换个名字或拼音试试。", Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                }
                items(results, key = { it.id }) { StickerCell(it, onPick) }
            } else {
                if (group.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                    Column {
                        SectionTitle("快捷表情")
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            items(quickBar.mapNotNull { Stickers.byId[it] }) { StickerCell(it, onPick, small = true) }
                        }
                    }
                }
                for ((key, title) in Stickers.groups) {
                    if (group.isNotEmpty() && group != key) continue
                    item(span = { GridItemSpan(maxLineSpan) }) { SectionTitle(title) }
                    items(Stickers.all.filter { it.group == key }, key = { it.id }) { StickerCell(it, onPick) }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, Modifier.padding(start = 4.dp, top = 5.dp, bottom = 3.dp),
        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun StickerCell(s: Sticker, onPick: (String) -> Unit, small: Boolean = false) {
    val ctx = LocalContext.current
    val res = remember(s.id) { ctx.resources.getIdentifier("sticker_${s.id}", "drawable", ctx.packageName) }
    Column(Modifier.clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button) { onPick(s.id) }.padding(3.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val tile = Modifier.size(if (small) 42.dp else 56.dp).clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.background)
        if (res != 0) Image(painterResource(res), s.label, tile)
        else Box(tile, contentAlignment = Alignment.Center) { Text("🍊") }
        if (!small) Text(s.label, style = MaterialTheme.typography.labelSmall,
            maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
