# 噜噜信使 · 自建服务器

两个人、一条 WebSocket、一个 SQLite 文件。不需要注册、不需要 Firebase、不需要 Google。

## 最快跑起来

```bash
cd server
npm install
npm start
```

启动会打印配对码（第一次自动生成，存在 `data/pair-code.txt`）。把这个码给另一个人，两台设备填同一个服务器地址就能对上。

默认的协议规则直接复用原项目的 `functions/vendor/`（和 LuluCore 的移植互为对照），服务端不重复实现一套校验。

## 配置

全部走环境变量：

| 变量 | 默认 | 说明 |
|---|---|---|
| `PORT` | 8787 | 监听端口 |
| `HOST` | 0.0.0.0 | 监听地址 |
| `LULU_DB` | ./data/lulu.db | SQLite 路径 |
| `LULU_PAIR_CODE` | 自动生成 | 24 位配对码（字母表 A-HJ-NP-Z2-9） |
| `LULU_AI_BASE_URL` | https://api.deepseek.com/v1 | OpenAI 兼容的服务地址 |
| `LULU_AI_KEY` | 空 | API key，**只存在服务器上** |
| `LULU_AI_MODEL` | 空 | 默认模型 |
| `LULU_AI_API` | chat | `chat` 或 `responses` |
| `LULU_AI_MODELS_URL` | 空 | 读模型列表的地址；不填用 `{base}/models` |
| `LULU_CORS_ORIGIN` | * | 允许的浏览器来源；App 不受限制 |

## 接口

HTTP（给配对和 AI 用）：

- `GET /healthz` → `{ ok, online, messages }`
- `POST /pair {code}` → 验证配对码
- `GET /ai/models` → 模型列表（服务器带着 key 去读，客户端拿不到 key）

WebSocket `/ws?code=<配对码>`，消息格式见 [src/protocol.js](src/protocol.js) 顶部注释。

## 部署

完整步骤（Docker + Caddy 自动 HTTPS、systemd、检查清单、常见问题）见 [DEPLOY.md](DEPLOY.md)。

## Docker

```bash
# 在仓库根目录
docker compose -f server/docker-compose.yml up -d --build
cat server/data/pair-code.txt
```

## 公网

一定要放在 HTTPS 后面，配对码就是共享密钥。用 Caddy 最省事，见 `Caddyfile.example`。

## 测试

```bash
npm test
```

测试会起真服务和假模型（本地 SSE），覆盖：两人上线、收发、非法消息、断线补收、喝水提醒回执、
模型列表、小橘流式回答、配对码校验。

## 还没做

- 图片/语音消息（现在只有文字、表情、爱心、提醒、回执）
- 消息已读状态只存了游标，还没推给对方
- 管理员接口（改配对码、清理旧消息）
