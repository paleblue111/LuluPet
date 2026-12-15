# 噜噜信使 · Android

只属于两个人的聊天 App，接自己搭的服务器（[`../server`](../server)）。界面按 [`../prototype`](../prototype) 的定稿实现。

## 构建

需要 **JDK 17** 和 **Android SDK 35**：

```bash
# 在仓库根目录装好 JDK 和 SDK 后
cd app
./gradlew assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

首次打开需要知道你们的服务器地址和配对码（配对码在服务器的 `data/pair-code.txt`）。

## 结构

```
app/src/main/java/com/lulu/pair/
  MainActivity.kt        入口，挂 ViewModel 和主题
  LuluApplication.kt     建通知渠道
  data/
    Model.kt             消息、座位、设置的类型
    Wire.kt              线格式编解码（和 server/src/protocol.js 对应）
    Store.kt             本机设置（SharedPreferences）
    StickerSearch.kt     搜表情（移植自 LuluCore/StickerSearch.swift）
  net/
    PairSocket.kt        WebSocket：重连、断线补收、发件箱
  ui/
    LuluApp.kt           顶层：配对页 / 聊天页
    PairScreen.kt        填服务器和配对码
    ChatScreen.kt        聊天主页（顶栏、消息流、输入区、小橘）
    StickerSheet.kt      表情面板
    SettingsScreen.kt    设置
    ChatViewModel.kt     状态和逻辑
    Stickers.kt          内置表情目录
    theme/Theme.kt       暖纸配色（含深色）
```

## 省电自动共享位置

先更新并重启配套服务器，确保 HTTPS 代理转发 `POST /location` 和 Authorization 请求头。无需改数据库。更新 Android 客户端后，在聊天顶部的位置菜单或设置 → 省电定位开启。默认关闭；Android 10 及以上需在系统应用权限中将位置设为「始终允许」，返回再确认开启。手动分享和请求仍是单次操作。

- 开启后首次联网即可尝试发送，此后 WorkManager 约每小时调度。系统休眠、强行停止和厂商后台限制可能延迟或阻止任务。无网络时等待，有网后不补发旧快照。
- 只用网络定位，优先复用 5 分钟内的结果，否则最多等待 12 秒。设备没有网络定位服务时会跳过，不回退到 GPS。短请求发送后不会为定位维持长连接。
- 未充电时，0–7 点、连续三次落在同一约 1 公里网格或电量低于 20% 时降为约两小时一次；低于 10% 暂停。移动在下一次采样时判断，充电恢复正常频率。
- 两个入口均可查看上次发送时间或跳过原因、停止共享。关闭或解除配对会取消任务并清除本机网格记录，不删除服务器已保存的聊天位置。

## 已知的取舍

- **没有常驻后台服务**。App 被杀就断线，重开按游标补收。两个人用的小工具，不值得为此付出电池和「后台被系统杀」的折腾。
- 聊天气泡循环播放本地动态 WebP，点按放大；选择面板使用静态预览。
- **没做本地数据库**。历史消息在服务器上，翻页用 HTTP（还没接）；当前只显示这一次连接收到的。
- **深色模式**跟系统走，配色是暖纸的暗色版本。

## 导入表情图

Gradle 的 `stickerAssets` 任务会将仓库 `web/assets/stickers/<id>.<hash>.webp` 原样打包成 `assets/stickers/<id>.webp`，跳过缩略图集。构建时需要完整仓库。新增表情后按 [素材生成说明](../tools/app_assets/README.md) 更新目录和面板预览。

## 测试

```bash
./gradlew testDebugUnitTest
```

单测覆盖：文字截断、id 校验、消息解析、配对码格式化、表情搜索、省电调度规则。
