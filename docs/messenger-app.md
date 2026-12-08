# 噜噜信使：两个人专属的小工具（Android + 自建服务器）

这是在本仓库上做的二次开发：去掉桌宠，做成一个只服务两个人的聊天 App，云端自建，不依赖 Google / Firebase。
原来的 Mac 桌宠和网页版不受影响。

## 三个目录

| 目录 | 是什么 | 状态 |
|---|---|---|
| [`prototype/`](../prototype) | 网页版 UI 原型，纯静态、假数据 | 已完成，界面定稿在这里 |
| [`server/`](../server) | 自建服务器：WebSocket + SQLite + AI 转发 | 已完成，有端到端测试 |
| [`app/`](../app) | Android 原生（Kotlin + Compose） | 代码完整，**未在真机编译验证** |

## 能做什么

- 两个人一条配对码，不用注册账号
- 文字（500 字）、77 个表情（支持拼音搜索）、爱心
- 喝水 / 站起来提醒，带「喝了 / 等会儿」回执
- 「小橘」：聊天里的第三位 AI，两个人都看得见；`@小橘` 或点 🍊 唤起，逐字流式
- 断线自动重连、上线补收

## 设计上的决定

**AI 的 key 只在服务器上。** App 里没有 key，也没有模型列表是写死的——服务器去 `GET {base}/models`
读列表返回给客户端，key 永不出服务器。支持 OpenAI 兼容的 `chat/completions` 和 `responses` 两种接口。

**没有常驻后台服务。** App 被杀就断线，重开按游标补收。两个人的小工具不值得为此付出电池和被系统杀的麻烦。
以后要离线推送，再单独加（ntfy 或 FCM）。

**协议复用原项目。** 消息的字段名、字数上限、id 规则、表情拼音都在 `functions/vendor/` 里有现成实现，
服务器直接 import，Android 侧对照移植。三端（Mac / 网页 / Android）以后要互通只差一个适配层。

## 上手

```bash
# 1. 起服务器（打印配对码）
cd server && npm install && npm start

# 2. 看 UI 原型
cd prototype && python3 -m http.server 8765

# 3. 构建 Android（需要 JDK 17 + Android SDK 35）
cd app && ./gradlew assembleDebug
```

## 还没做

- **Android 没在真机编译过**：这台开发机没有 JDK 和 Android SDK。代码按 Compose BOM 2024.12 写的，
  第一次 `./gradlew assembleDebug` 大概率要修几个编译错误。
- 历史消息翻页（服务器有数据，App 还没接 HTTP 分页）
- 图片 / 语音消息
- 消息已读状态推给对方（现在只存了游标）
- 离线推送
- 表情动图（现在是静态帧）
