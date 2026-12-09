#!/usr/bin/env python3
"""把原项目的表情图导成 Android 能直接用的静态图。

用法（在仓库根目录）：
    python3 tools/app_assets/build_sticker_drawables.py

读 web/assets/manifest.json 里每张贴图的缩略图位置（thumbs 图集，72 px 一格），
按格子切出第一帧，写到 app/app/src/main/res/drawable/sticker_<id>.webp。

为什么用缩略图：原图是动图 WebP，Android 的 Image 不播；第一版先用静态帧，
要动图再加 Coil（见 app/README.md「导入表情图」）。
"""
import json
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parents[2]
MANIFEST = ROOT / "web/assets/manifest.json"
ATLAS_DIR = ROOT / "web/assets"
OUT = ROOT / "app/app/src/main/res/drawable"

def main():
    try:
        from PIL import Image
    except ImportError:
        sys.exit("需要 Pillow：pip install Pillow")

    data = json.loads(MANIFEST.read_text())
    thumbs = data["thumbs"]
    atlas_path = ATLAS_DIR / thumbs["file"]
    if not atlas_path.exists():
        sys.exit(f"找不到缩略图集 {atlas_path}")

    size, cols = thumbs["size"], thumbs["cols"]
    atlas = Image.open(atlas_path).convert("RGBA")
    OUT.mkdir(parents=True, exist_ok=True)

    written = 0
    for s in data["stickers"]:
        idx = s["thumb"]
        col, row = idx % cols, idx // cols
        box = (col * size, row * size, (col + 1) * size, (row + 1) * size)
        cell = atlas.crop(box)
        target = OUT / f"sticker_{s['id']}.webp"
        # Android 资源名只允许小写字母、数字和下划线，id 都符合
        cell.save(target, "WEBP", lossless=True)
        written += 1

    print(f"写了 {written} 张表情到 {OUT.relative_to(ROOT)}")

if __name__ == "__main__":
    main()
