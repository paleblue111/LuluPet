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
| `LULU_AI_BASE_URL` | 按协议 | `anthropic` 默认 https://api.anthropic.com，其余默认 https://api.deepseek.com/v1 |
| `LULU_AI_KEY` | 空 | API key，**只存在服务器上** |
| `LULU_AI_MODEL` | 直接运行为空，Compose 为 `auto` | 指定模型 ID；`auto` 在 Anthropic 下为 `claude-opus-5-5`，其他协议为 `deepseek-chat` |
| `LULU_AI_API` | chat | `chat`、`responses` 或 `anthropic`（原生 Messages） |
| `LULU_AI_MODELS_URL` | 空 | 只用于兼容协议；Anthropic 固定从同一服务的 `/v1/models` 读取 |
| `LULU_AI_TIMEOUT_MS` | 120000 | 单次回答超时（毫秒） |
| `LULU_CORS_ORIGIN` | * | 允许的浏览器来源；App 不受限制 |

### 使用原生 Anthropic Messages

只在服务器上设置以下变量，密钥 `LULU_AI_KEY` 通过服务的私有环境配置注入，别放进仓库或手机。使用官方服务时移除先前设置的 `LULU_AI_BASE_URL` 和 `LULU_AI_MODELS_URL`。

```dotenv
LULU_AI_API=anthropic
LULU_AI_MODEL=claude-opus-5-5
```

在 server 目录执行 `npm ci` 并重启服务；Docker Compose 用 `docker compose up -d --build`。原来的 Android 客户端不需要换包。若使用可信的原生 Messages 网关，`LULU_AI_BASE_URL` 填 HTTPS 服务根地址（末尾可含 `/v1`，不含 `/messages`）。该网关会接收密钥和提问内容。模型列表不支持时仍可按指定模型提问。

官方 SDK 通过 `x-api-key` 和 `anthropic-version` 调用 `/v1/messages`。只转发回答正文，输入用量合并普通输入、缓存写入与读取；输出使用最终累计值。超时、拒答、截断或断流不保存残缺回答，不自动重试或换模型。测试使用本地模拟服务，不需要真实密钥。

## 接口

HTTP（给配对和 AI 用）：

- `GET /healthz` → `{ ok, online, messages }`
- `POST /pair {code}` → 验证配对码
- `GET /ai/models` → 模型列表（服务器带着 key 去读，客户端拿不到 key）

WebSocket `/ws?code=<配对码>`，消息格式见 [src/protocol.js](src/protocol.js) 顶部注释。

### 0.2.0 小窝与共同问答

升级前用 SQLite 在线备份或停服备份数据目录。使用同一数据库启动时增建 `assistant_items` 和 `assistant_runs`，保留原会话。每对只运行一个服务进程。不要让新旧实例同时写库。

- `hello.nest: true` 订阅清单，`ready.nest` 和 `ready.aiConfigured` 表明能力。`nest` 全量快照在登录、变更、到期和问答结束时同步，最多 500 条未删除记录。`nest.change` 支持 create/edit/done/join/seen/delete，创建用稳定 ID，修改带 revision。服务器每 5 秒检查一次在线期间的到期项，重连也检查；两人分别确认已读。
- `nest.find` 在本机 SQLite 中按字面子串搜索聊天文字（含短中文），`nest.around` 按消息 ID 查原话和附近文字。两者都不调用模型。
- `ask` 新版必须带 `clientId`，可附一条人类文字的 `sourceId`。旧版不附带历史；仅按座位和请求 ID 去重，旧客户端缺少 ID 无法识别重复操作。只凭共享码不能授权自动分析。模型、协议只由服务端环境变量决定；之前的客户端模型覆盖不再生效。
- 同时只生成一条回答。兼容 Chat Completions（需支持 `stream_options.include_usage`）、Responses 和 Anthropic Messages；输出上限 800 Token。共享用量为滚动 30 天的服务商返回值，缺失、失败或中断的用量可能需要核对，不代表实际账单或硬预算。不配模型也可用所有手动功能。

### 长期记忆：给两台设备分别签发绑定码

更新服务端和双方 App，先备份数据库。服务启动时自动增建 `memory_devices`、`memories`、`memory_versions`。不配置模型也能确认、检索和管理记忆。旧随手记不会自动升级为事实。

1. 在**服务器本机**的 `server` 目录中，使用与服务相同的 `LULU_DB`（默认 `./data/lulu.db`）执行 `node src/bind.js lulu`，另一个角色执行 `node src/bind.js lumei`。Compose 部署从容器执行 `docker compose exec lulu node server/src/bind.js lulu`，另一位将最后的参数改为 `lumei`。不要把设备码提交到仓库、日志或共同聊天。
2. 分别私下交给对应角色。在手机「小窝 → 长期记忆 → 绑定设备」输入本人的 24 位设备码。十分钟有效，重新签发使此前未兑换的码失效。兑换时替换旧设备，清除该角色过去的引用授权。换机或清空应用数据后重新签发。签发本身不会立即停用旧设备。
3. 共享配对码仍然可以查看共同记忆，**不能**用于确认或授权。绑定依靠服务器管理员可信地分发一次性码，并非独立实名验证。设备随机凭据保存在应用免备份目录，服务端仅保存摘要。生产环境必须使用 HTTPS/WSS。如果共享码泄露，还需要更换共享配对码；设备绑定不替代聊天访问控制。

`ready.memory` 表示支持长期记忆，`memory.open` 单独验证设备并返回 `memory` 快照。`memory.change` 修改必须携带最新修订号，`memory.history` 仅回看旧版本。个人记录需要当事人确认，关于两个人的需要两人分别确认。未确认提议 7 天过期，普通偏好确认 90 天后进入待复核，重要日期与事实不自动过期。暂停、更正和遗忘会停止在途引用，清除相关授权。忘记会删除记忆正文及历史版本，保留防重复的 ID，不追删聊天、模型回答、独立随手记、待办或备份。

两位分别为**同一条已确认记忆**允许引用后，才可从记忆卡发起提问；更换模型、协议或服务地址须重新允许。只发送本次问题、选中记忆的对象/类别/内容/日期和系统提示；不附来源聊天或其他记忆。未携带 `smart` 的普通 `ask` 不检索记忆。敏感串检查仅为辅助，不能识别所有隐私。

### 智能记忆与用量边界

`memory.smart` 表示支持智能记忆。`memory.change` 的 `consent` 操作独立控制 `extract`、`history`、`context`。服务端以设备凭据和双方授权交集为准，不采信客户端提交的角色、记忆正文或历史结果。未绑定的旧端不能启用。换绑会清除该角色的开关；切换服务地址、协议或模型还会清除双方自动引用与单条授权。

- 自动整理只处理双方同意后由已绑定设备发送的新文字。使用本地中文规则，单条最多 120 字、待确认自动候选最多 20 条。排除位置、AI 回答、部分疑问/临时例外与敏感信息；会有误判和漏判，尤其是间接表达。拒绝、更正、过期或遗忘的原来源会排除在后续智能回忆之外，原聊天搜索不受影响。
- `ask` 的 `smart: "lookup"` 只调用自建服务器，`smart: "auto"` 允许按问题选择路径；均需绑定，并附提问设备的 IANA 时区 `zone`。显式引用不混用。回忆按人物、当地月份/周/日期和关键词检索。历史默认起点包含时间及消息 ID 边界；更早的记录要双方明确指定回溯日期。旧库中未标记的历史消息按当时记录的座位展示，升级后明确标为未绑定的消息不进入回忆。按时间索引倒序扫描最多 20,000 条范围内的文字，最多返回 3 条原话，超限提示仅查部分。问题和结果作为共同聊天保存；已有聊天不随撤权删除。
- 自动引用只取当前有效且双人逐条允许的记忆，最多 3 条，序列化记忆资料合计不超过 600 UTF-8 字节（不是 Token 数），不截断长记录，不附聊天原文。暂停、纠错、遗忘、到期、换绑或撤回授权使在途结果失效。模型已收到的请求无法追回。
- 自动提取、关键词搜索和本地回忆不请求模型。最近 30 天 `localCalls` 与模型 `calls` 分列，缺失用量不当成免费。尚不包含账单估价或月度硬预算。

### 天气与时差

- 更新并重启服务即可，数据库索引自动创建。天气使用 [Open-Meteo](https://open-meteo.com/) 非商业接口，服务器需允许 HTTPS 访问 `api.open-meteo.com`，无需新增公网端口或 API Key。
- `hello.weather: true` 仅表示客户端订阅对方天气。只有对方最新一条 `location` 消息明确设置 `weather: true` 且测量时间在 3 小时内才可查询。手动分享和 `POST /location` 都支持。历史消息默认不授权。
- 按 0.1° 网格提交经纬度，不向天气服务发送配对码、身份或原始定位精度。同网格共享 30 分钟内存缓存，失败退避 5 分钟。通过已有 WebSocket 心跳检查刷新时间，查看者离线时不轮询。
- 客户端在 `hello` 和 `ping` 中附带手机 UTC 时差（分钟），由 `presence` 转达给在线对方，不保存到数据库。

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
模型列表、小橘流式回答、配对码校验、设备绑定、记忆确认、过期、更正、撤权和遗忘。

## 还没做

- 图片/语音消息（现在只有文字、表情、爱心、提醒、回执）
- 消息已读状态只存了游标，还没推给对方
- 管理员接口（改配对码、清理旧消息）
