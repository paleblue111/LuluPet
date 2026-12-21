#!/usr/bin/env python3
"""从原始 GIF 首帧生成 Android 表情选择面板的静态预览。"""
import json
from pathlib import Path
import sys

ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / "assets"
OUT = ROOT / "app/app/src/main/res/drawable-nodpi"
SIZE = 44 * 4  # 44dp 的格子，覆盖到 xxxhdpi


def main():
    try:
        from PIL import Image
    except ImportError:
        sys.exit("需要 Pillow：pip install Pillow")

    stickers = json.loads((ASSETS / "stickers.json").read_text())
    OUT.mkdir(parents=True, exist_ok=True)
    for sticker in stickers:
        with Image.open(ASSETS / "gifs" / f"{sticker['gif']}.gif") as source:
            frame = source.convert("RGBA")
        frame.thumbnail((SIZE, SIZE), Image.Resampling.LANCZOS)
        frame.save(OUT / f"sticker_{sticker['id']}.webp", "WEBP", lossless=True)

    print(f"写了 {len(stickers)} 张表情预览到 {OUT.relative_to(ROOT)}")


if __name__ == "__main__":
    main()
