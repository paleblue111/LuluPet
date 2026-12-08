# 给 Android 生成素材

原项目的素材是为网页和桌面端准备的，Android 需要换一种形式。

## 表情

```bash
# 目录：manifest → Stickers.kt（77 个，含拼音和分组）
python3 tools/app_assets/build_sticker_catalog.py

# 图：缩略图集 → res/drawable/sticker_<id>.webp（77 张，72px 静态帧）
pip install Pillow
python3 tools/app_assets/build_sticker_drawables.py
```

manifest 里加了表情就重跑这两个，别手改生成出来的文件。

要动图的话，把 `web/assets/stickers/<id>.*.webp` 原图复制到 `app/src/main/assets/stickers/`，
再给 App 加 Coil（支持 WebP 动图），见 [app/README.md](../../app/README.md)。
