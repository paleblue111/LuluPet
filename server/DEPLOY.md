# 部署噜噜信使服务器

一台能跑 Docker 的机器就够（VPS、家里的 NAS、树莓派都行）。两个人的量，
1 核 512 MB 就行，数据库也就几 MB。

有两件事必须先想清楚：

1. **一定要走 HTTPS**。配对码就是共享密钥，明文过公网等于把门开着。
2. **服务器要能一直开着**。App 断线会重连，但服务器关机期间的消息收不到（对方发的时候不在线，上线能补收）。

---

## 方式一：Docker + Caddy（推荐，自动 HTTPS）

假设你有个域名 `lulu.example.com`，DNS 已经指向这台机器。

### 1. 拉代码

```bash
git clone https://github.com/paleblue111/LuluPet.git
cd LuluPet
```

### 2. 起服务

```bash
cd server
mkdir -p data
docker compose up -d --build
```

第一次启动会生成配对码：

```bash
cat data/pair-code.txt
```

### 3. 配 HTTPS

把 `server/Caddyfile.example` 复制成 `server/Caddyfile`，里面域名换成你的：

```
lulu.example.com {
    reverse_proxy 127.0.0.1:8787
}
```

然后在 `docker-compose.yml` 里把 `lulu` 服务的端口改成只给本机：

```yaml
    ports:
      - "127.0.0.1:8787:8787"     # 原来是 "8787:8787"
```

再把文件底部注释掉的 `caddy:` 那段取消注释，然后：

```bash
docker compose up -d
```

Caddy 会自动申请并续期证书。等几十秒，浏览器打开 `https://lulu.example.com/healthz`，
应该看到 `{"ok":true,...}`。

### 4. App 里填什么

- 服务器地址：`https://lulu.example.com`
- 配对码：`cat server/data/pair-code.txt` 的内容（24 位）

两个人填同一个地址和配对码，各选一个座位（一个噜噜、一个噜妹）。

---

## 方式二：不用 Docker（直接 Node）

```bash
# 服务器上装 Node 24（用 nvm 或发行版包管理都行）
git clone https://github.com/paleblue111/LuluPet.git
cd LuluPet/server
npm ci
npm start
```

让它常驻用 systemd：

```ini
# /etc/systemd/system/lulu.service
[Unit]
Description=Lulu Pair Server
After=network.target

[Service]
Type=simple
WorkingDirectory=/opt/LuluPet/server
ExecStart=/usr/bin/node src/main.js
Restart=always
RestartSec=3
Environment=PORT=8787
Environment=LULU_DB=/var/lib/lulu/lulu.db
# 可选：小橘
# Environment=LULU_AI_BASE_URL=https://api.deepseek.com/v1
# Environment=LULU_AI_KEY=sk-xxxx
# Environment=LULU_AI_MODEL=deepseek-chat

[Install]
WantedBy=multi-user.target
```

```bash
sudo mkdir -p /var/lib/lulu
sudo systemctl enable --now lulu
sudo systemctl status lulu
```

配对码在 `/var/lib/lulu/pair-code.txt`。

HTTPS 还是得有一个反向代理，最省事还是装个 Caddy：

```bash
sudo apt install caddy
```

`/etc/caddy/Caddyfile`：

```
lulu.example.com {
    reverse_proxy 127.0.0.1:8787
}
```

`sudo systemctl reload caddy`。

---

## 配置项（环境变量）

| 变量 | 默认 | 说明 |
|---|---|---|
| `PORT` | 8787 | 监听端口 |
| `HOST` | 0.0.0.0 | 监听地址 |
| `LULU_DB` | ./data/lulu.db | SQLite 文件路径 |
| `LULU_PAIR_CODE` | 自动生成 | 想自己定就填 24 位（A-HJ-NP-Z2-9） |
| `LULU_AI_BASE_URL` | 按协议 | `anthropic` 默认 https://api.anthropic.com，其余默认 https://api.deepseek.com/v1 |
| `LULU_AI_KEY` | 空 | **只存在服务器上** |
| `LULU_AI_MODEL` | 直接运行为空，Compose 为 `auto` | 指定模型 ID；`auto` 在 Anthropic 下为 `claude-opus-5-5`，其他协议为 `deepseek-chat` |
| `LULU_AI_API` | chat | `chat`、`responses` 或 `anthropic`（原生 Messages） |
| `LULU_AI_MODELS_URL` | 空 | 只用于兼容协议；Anthropic 固定从同一服务的 `/v1/models` 读取 |
| `LULU_AI_TIMEOUT_MS` | 120000 | 单次回答超时（毫秒） |

不配模型也能聊天、记事和设提醒。接 Claude 请看[原生 Anthropic 配置](README.md#使用原生-anthropic-messages)，更新依赖后重启服务。

---

## 检查部署对不对

```bash
# 1. 健康检查
curl https://lulu.example.com/healthz
# {"ok":true,"online":[],"messages":0}

# 2. 配对码验证（把 CODE 换成你的）
curl -X POST https://lulu.example.com/pair -d '{"code":"CODE"}'
# {"ok":true}

# 3. 如果配了小橘，模型列表能读到
curl https://lulu.example.com/ai/models
# {"ok":true,"models":[{"id":"deepseek-chat",...}]}
```

WebSocket 用浏览器不方便测，装好 App 填进去能连上就说明通了。

---

## 常见问题

**App 显示连不上，但浏览器能打开 `/healthz`**
域名可能没配 WebSocket 转发。Caddy 的 `reverse_proxy` 默认会转发升级请求，如果前面还有 Nginx，
要加：

```nginx
proxy_http_version 1.1;
proxy_set_header Upgrade $http_upgrade;
proxy_set_header Connection "upgrade";
```

**忘记配对码了**
`cat server/data/pair-code.txt`（Docker）或 `/var/lib/lulu/pair-code.txt`（systemd）。
文件删了会重新生成一个新的，两个人得重新配对。

**想换配对码**
改 `LULU_PAIR_CODE` 环境变量或删掉那个文件重启。换了之后两台设备都要重新填。

**数据库在哪、怎么备份**
就一个 SQLite 文件（默认 `data/lulu.db`），直接复制走就行。停服务再复制最稳。

**小橘回答「服务器没配 AI」**
检查 `LULU_AI_KEY`、`LULU_AI_MODEL` 和协议是否匹配，设置后重启。

**要不要开防火墙**
开。只放 80/443（Caddy），8787 只监听本机（就是上面 `127.0.0.1:8787:8787` 那个改动）。
