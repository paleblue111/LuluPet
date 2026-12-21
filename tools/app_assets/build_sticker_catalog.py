#!/usr/bin/env python3
"""从 web/assets/manifest.json 生成 Android 的表情目录（Kotlin）。

用法（在仓库根目录）：
    python3 tools/app_assets/build_sticker_catalog.py

生成 app/app/src/main/java/com/lulu/pair/ui/Stickers.kt。
manifest 变了（加表情、改名字）就跑一次，别手改生成出来的文件。
"""
import json
import pathlib
import struct
import sys

ROOT = pathlib.Path(__file__).resolve().parents[2]
MANIFEST = ROOT / "web/assets/manifest.json"
OUT = ROOT / "app/app/src/main/java/com/lulu/pair/ui/Stickers.kt"


def kotlin_str(s: str) -> str:
    return s.replace("\\", "\\\\").replace('"', '\\"')


def main():
    if not MANIFEST.exists():
        sys.exit(f"找不到 {MANIFEST}")
    m = json.loads(MANIFEST.read_text())

    groups_kt = "\n".join(
        f'        "{g["id"]}" to "{kotlin_str(g["title"])}",' for g in m["stickerGroups"]
    )
    fav_kt = ", ".join(f'"{x}"' for x in m["defaultFavorites"][:8])
    sources = json.loads((ROOT / "assets/stickers.json").read_text())
    ratios = []
    for sticker in sources:
        with (ROOT / "assets/gifs" / f"{sticker['gif']}.gif").open("rb") as gif:
            gif.seek(6)
            width, height = struct.unpack("<HH", gif.read(4))
        if width != height:
            ratios.append(f'        "{sticker["id"]}" to {width}f / {height}f,')

    rows = []
    for s in m["stickers"]:
        kw = s.get("keywords") or []
        kw_kt = "listOf(" + ", ".join(f'"{kotlin_str(k)}"' for k in kw) + ")" if kw else "emptyList()"
        rows.append(
            f'        T("{s["id"]}", "{kotlin_str(s["label"])}", "{s["group"]}", '
            f'"{kotlin_str(s["pinyin"])}", "{kotlin_str(s["initials"])}", {kw_kt}),'
        )

    kt = f'''package com.lulu.pair.ui

import com.lulu.pair.data.Sticker

/**
 * 内置表情目录，由 tools/app_assets/build_sticker_catalog.py 从
 * web/assets/manifest.json 生成（{len(m["stickers"])} 个，id / 名字 / 分组 / 拼音和原项目一致）。
 * 面板预览在 res/drawable-nodpi/sticker_<id>.webp，聊天原图在 assets/stickers/<id>.gif。
 */
object Stickers {{
    val groups = listOf(
{groups_kt}
    )
    val groupTitles: Map<String, String> = groups.toMap()

    val defaultFavorites = listOf({fav_kt})

    // 保留非正方形原图的宽高比，气泡不必等首帧解码后再重新布局。
    val aspectRatios = mapOf(
{chr(10).join(ratios)}
    )

    private val raw = listOf(
{chr(10).join(rows)}
    )

    val all: List<Sticker> = raw.map {{
        Sticker(it.id, it.label, it.group, it.pinyin, it.initials, it.keywords)
    }}

    val byId: Map<String, Sticker> = all.associateBy {{ it.id }}

    fun label(id: String?): String = id?.let {{ byId[it]?.label }} ?: "表情"
}}

private class T(
    val id: String,
    val label: String,
    val group: String,
    val pinyin: String,
    val initials: String,
    val keywords: List<String> = emptyList(),
)
'''
    OUT.write_text(kt)
    print(f"写了 {len(m['stickers'])} 个表情到 {OUT.relative_to(ROOT)}")


if __name__ == "__main__":
    main()
