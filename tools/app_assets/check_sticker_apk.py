"""逐字节核对 APK 中的表情与原始 GIF，防止误打包缩略图或二次转码。"""
import json
from pathlib import Path
import sys
from zipfile import ZipFile


ASSETS = Path(__file__).resolve().parents[2] / "assets"


def check(apk):
    stickers = json.loads((ASSETS / "stickers.json").read_text())
    catalog = json.loads((ASSETS.parent / "web/assets/manifest.json").read_text())["stickers"]
    if sorted(s["id"] for s in stickers) != sorted(s["id"] for s in catalog):
        sys.exit("原始 GIF 清单与表情选择面板目录不一致")
    with ZipFile(apk) as archive:
        expected = sorted(f"assets/stickers/{s['id']}.gif" for s in stickers)
        packed = sorted(n for n in archive.namelist() if n.startswith("assets/stickers/"))
        if not expected or packed != expected:
            sys.exit("APK 内表情清单与 assets/stickers.json 不一致")
        for sticker in stickers:
            name = f"assets/stickers/{sticker['id']}.gif"
            source = ASSETS / "gifs" / f"{sticker['gif']}.gif"
            if archive.read(name) != source.read_bytes():
                sys.exit(f"{name} 和原图 {source.name} 不一致")
    print(f"APK 内 {len(stickers)} 个表情与原始 GIF 逐字节一致")


if __name__ == "__main__":
    check(sys.argv[1])
