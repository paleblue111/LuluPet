"""核对 APK 中的聊天表情与原始动态 WebP 一致，防止误用缩略图。"""
import json
from pathlib import Path
import sys
from zipfile import ZipFile


ASSETS = Path(__file__).resolve().parents[2] / "web/assets"


def check(apk):
    stickers = json.loads((ASSETS / "manifest.json").read_text())["stickers"]
    with ZipFile(apk) as archive:
        for sticker in stickers:
            name = f"assets/stickers/{sticker['id']}.webp"
            data = archive.read(name)
            if data != (ASSETS / sticker["file"]).read_bytes():
                sys.exit(f"{name} 和原图不一致")
            if sticker["frames"] > 1 and (b"ANIM" not in data or data.count(b"ANMF") < 2):
                sys.exit(f"{name} 缺少动画帧")
    print(f"APK 内 {len(stickers)} 个表情与原图一致")


if __name__ == "__main__":
    check(sys.argv[1])
