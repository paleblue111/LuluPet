# 给 Android 生成素材

原项目的素材是为网页和桌面端准备的，Android 需要换一种形式。

## 表情

```bash
# 目录：manifest → Stickers.kt（77 个，含拼音和分组）
python3 tools/app_assets/build_sticker_catalog.py

# 图：原始 GIF 首帧 → res/drawable-nodpi/sticker_<id>.webp（最长边 176px，无损静态图）
pip install Pillow
python3 tools/app_assets/build_sticker_drawables.py
```

新增表情时保持 `assets/stickers.json` 和 `web/assets/manifest.json` 的 ID 一致，再运行这两个脚本。只替换原图时也要重新运行两个脚本：目录还记录了非正方形动图的宽高比。

聊天气泡和放大预览直接播放 `assets/gifs/` 中的源 GIF。Gradle 按 `assets/stickers.json` 的映射复制原图，`check_sticker_apk.py` 逐字节检查打包结果。
