// HTTP + WebSocket。HTTP 处理健康检查、配对验证、后台位置和模型列表；
// 实时聊天全走 WebSocket（一条连接 = 一个人在线）。

import { createServer } from "node:http";
import { WebSocketServer } from "ws";
import { randomUUID } from "node:crypto";
import { CODE_RE, prettyCode } from "./config.js";
import { SEATS, SEAT_NAMES, otherSeat, acceptOutgoing, acceptAck, wire, cleanCursor } from "./protocol.js";
import { fetchModels, streamChat, buildMessages, systemPrompt } from "./ai.js";
import { MAX_TEXT } from "../../functions/vendor/wire.js";

const HEARTBEAT_MS = 30_000;

export function createApp({ config, db, log = console.log }) {
  /** seat → { ws, typing }，一条连接一个人。 */
  const online = new Map();

  const http = createServer((req, res) => {
    const origin = config.corsOrigin;
    res.setHeader("Access-Control-Allow-Origin", origin);
    res.setHeader("Access-Control-Allow-Headers", "content-type, authorization");
    res.setHeader("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
    if (req.method === "OPTIONS") { res.writeHead(204).end(); return; }

    const url = new URL(req.url, "http://x");
    const send = (status, body) => {
      const json = JSON.stringify(body);
      res.writeHead(status, { "Content-Type": "application/json; charset=utf-8" }).end(json);
    };

    if (url.pathname === "/healthz") {
      return send(200, { ok: true, online: [...online.keys()], messages: db.count() });
    }

    // 配对验证：客户端填地址和配对码，先打这个确认对得上
    if (url.pathname === "/pair" && req.method === "POST") {
      return readJSON(req, (body) => {
        const code = String(body?.code ?? "").toUpperCase().replace(/[^A-HJ-NP-Z2-9]/g, "");
        if (!CODE_RE.test(code)) return send(400, { ok: false, error: "配对码格式不对" });
        if (code !== config.pairCode) return send(403, { ok: false, error: "配对码不对" });
        send(200, { ok: true });
      });
    }

    // 后台快照不占用聊天座位，也不改变在线状态。
    if (url.pathname === "/location" && req.method === "POST") {
      if (req.headers.authorization !== `Bearer ${config.pairCode}`) return send(403, { ok: false });
      return readJSON(req, (body) => {
        if (!SEATS.includes(body?.seat) || body?.msg?.kind !== "location") return send(400, { ok: false });
        const msg = acceptOutgoing(body.seat, body.msg);
        if (!msg) return send(400, { ok: false });
        const stored = db.insert(wire(msg));
        broadcast({ t: "msg", msg: stored });
        send(200, { ok: true });
      });
    }

    // 模型列表：由服务器带着 key 去读，客户端只拿到 id 和标签
    if (url.pathname === "/ai/models") {
      if (!config.ai.apiKey) return send(503, { ok: false, error: "服务器还没配 AI" });
      return fetchModels(config.ai)
        .then((models) => send(200, { ok: true, models }))
        .catch((e) => send(502, { ok: false, error: e.message }));
    }

    send(404, { ok: false, error: "not found" });
  });

  const wss = new WebSocketServer({ server: http, path: "/ws" });

  wss.on("connection", (ws, req) => {
    const url = new URL(req.url, "http://x");
    const code = String(url.searchParams.get("code") ?? "").toUpperCase();
    if (code !== config.pairCode) {
      ws.send(JSON.stringify({ t: "error", code: "bad-code", message: "配对码不对" }));
      ws.close(4003, "bad-code");
      return;
    }

    let seat = null;
    const connId = randomUUID();
    const alive = { v: true };
    ws.isAlive = true;
    ws.on("pong", () => { ws.isAlive = true; });

    const reply = (obj) => { if (ws.readyState === ws.OPEN) ws.send(JSON.stringify(obj)); };
    const fail = (code, message) => reply({ t: "error", code, message });

    ws.on("message", async (raw) => {
      let m;
      try { m = JSON.parse(raw.toString()); } catch { return fail("bad-json", "看不懂这条消息"); }
      if (!m || typeof m.t !== "string") return fail("bad-json", "缺少 t");

      if (m.t === "ping") { ws.isAlive = true; return reply({ t: "pong" }); }

      if (m.t === "hello") {
        if (!SEATS.includes(m.seat)) return fail("bad-seat", "seat 必须是 lulu 或 lumei");
        if (seat && seat !== m.seat) return fail("seat-locked", "这条连接已经用另一个座位登录了");
        seat = m.seat;
        const prev = online.get(seat);
        if (prev && prev.ws !== ws) {
          prev.ws.send(JSON.stringify({ t: "error", code: "replaced", message: "在别处打开了" }));
          prev.ws.close(4001, "replaced");
        }
        online.set(seat, { ws, typing: false, connId });

        const cursor = cleanCursor(m.since);
        const backlog = db.since(cursor.ts, cursor.id);
        reply({
          t: "ready",
          seat,
          me: { name: SEAT_NAMES[seat] },
          partner: { name: SEAT_NAMES[otherSeat(seat)], online: online.has(otherSeat(seat)) },
          since: { ts: backlog.at(-1)?.ts ?? cursor.ts, id: backlog.at(-1)?.id ?? cursor.id },
          settings: publicSettings(db.settings()),
        });
        for (const msg of backlog) reply({ t: "msg", msg });
        broadcastPresence();
        log(`[ws] ${seat} 上线（补收 ${backlog.length} 条）`);
        return;
      }

      if (!seat) return fail("no-hello", "先发 hello");

      if (m.t === "send") {
        const clientId = typeof m.clientId === "string" ? m.clientId : undefined;
        // 旧版 Android 把消息字段直接放在 send 帧上，仍走同一套校验。
        const input = m.msg === undefined ? m : m.msg;
        let msg = acceptOutgoing(seat, input);
        if (!msg && input?.kind === "ack") msg = acceptAck(seat, input);
        if (!msg) return reply({ t: "error", code: "bad-msg", message: "这条消息不合规", clientId });

        const stored = db.insert(wire(msg));
        reply({ t: "ack", clientId, msg: stored });
        for (const [s, conn] of online) {
          if (s !== seat) conn.ws.send(JSON.stringify({ t: "msg", msg: stored }));
        }
        // 自己其他端（同一座位换了设备）也要看到
        return;
      }

      if (m.t === "read") {
        const ts = Number(m.ts);
        if (Number.isFinite(ts)) db.setReadCursor(seat, Math.trunc(ts));
        return;
      }

      if (m.t === "typing") {
        const me = online.get(seat);
        if (me) me.typing = !!m.on;
        broadcastPresence();
        return;
      }

      if (m.t === "settings") {
        // 只有 AI 相关的可写，其它键由服务器决定
        const s = m.settings ?? {};
        const cur = db.getSetting("aiPrefs", {}) ?? {};
        if (typeof s.aiEnabled === "boolean") cur.aiEnabled = s.aiEnabled;
        if (typeof s.aiModel === "string" && s.aiModel.length <= 128) cur.aiModel = s.aiModel;
        if (s.aiApi === "chat" || s.aiApi === "responses") cur.aiApi = s.aiApi;
        db.setSetting("aiPrefs", cur);
        broadcast({ t: "settings", settings: publicSettings(db.settings()) });
        return;
      }

      if (m.t === "ask") {
        if (db.getSetting("aiPrefs", {})?.aiEnabled === false) return fail("ai-off", "小橘被关掉了");
        const text = typeof m.text === "string" ? m.text.trim().slice(0, MAX_TEXT) : "";
        if (!text) return fail("bad-ask", "问题是空的");
        const clientId = typeof m.clientId === "string" ? m.clientId : randomUUID();
        const askMsg = db.insert(wire({ from: seat, kind: "text", ts: Date.now(), v: 1, text }));
        reply({ t: "ack", clientId: `ask-${clientId}`, msg: askMsg });
        broadcast({ t: "msg", msg: askMsg }, seat);

        await runAI({ seat, question: text, clientId, reply, log, db, config });
        return;
      }

      fail("unknown-t", `不认识的 t: ${m.t}`);
    });

    ws.on("close", () => {
      if (seat && online.get(seat)?.connId === connId) {
        online.delete(seat);
        broadcastPresence();
        log(`[ws] ${seat} 下线`);
      }
    });
  });

  const heartbeat = setInterval(() => {
    for (const ws of wss.clients) {
      if (!ws.isAlive) { ws.terminate(); continue; }
      ws.isAlive = false;
      ws.ping();
    }
  }, HEARTBEAT_MS);
  heartbeat.unref?.();

  function broadcast(obj, exceptSeat = null) {
    const json = JSON.stringify(obj);
    for (const [s, conn] of online) if (s !== exceptSeat && conn.ws.readyState === conn.ws.OPEN) conn.ws.send(json);
  }

  function broadcastPresence() {
    broadcast({
      t: "presence",
      online: Object.fromEntries([...online].map(([s, c]) => [s, { online: true, typing: c.typing }])),
    });
  }

  async function runAI({ seat, question, clientId, reply, log, db, config }) {
    const prefs = db.getSetting("aiPrefs", {}) ?? {};
    const ai = { ...config.ai, model: prefs.aiModel || config.ai.model, api: prefs.aiApi || config.ai.api };
    const meName = SEAT_NAMES[seat];
    const partnerSeat = otherSeat(seat);
    const partnerName = SEAT_NAMES[partnerSeat] ?? "TA";

    reply({ t: "ai.start", clientId, model: ai.model, by: seat });
    let acc = "";
    try {
      const history = db.page({ limit: 20 }).filter((m) => m.kind === "text");
      await streamChat({
        ai,
        messages: buildMessages({ history, question, systemPrompt: systemPrompt({ meName, partnerName }), askerName: meName }),
        onDelta: (d) => { acc += d; reply({ t: "ai.delta", clientId, text: d }); },
      });
      const stored = db.insert(wire({ from: "ai", kind: "text", ts: Date.now(), v: 1, text: acc, character: "ai" }));
      // 存的时候带 ai 元信息（谁问的、哪个模型），给客户端气泡上的小标签用
      reply({ t: "ai.done", clientId, msg: { ...stored, ai: { model: ai.model, by: seat } } });
      broadcast({ t: "msg", msg: { ...stored, ai: { model: ai.model, by: seat } } }, seat);
    } catch (e) {
      log(`[ai] ${seat} 失败：${e.message}`);
      reply({ t: "ai.error", clientId, error: e.message });
    }
  }

  return {
    http, wss,
    listen: () => new Promise((resolve) => http.listen(config.port, config.host, () => resolve())),
    close: () => new Promise((resolve) => {
      clearInterval(heartbeat);
      for (const ws of wss.clients) ws.terminate();
      wss.close(() => http.close(() => resolve()));
    }),
    online,
  };
}

function publicSettings(all) {
  const prefs = all.aiPrefs ?? {};
  return {
    aiEnabled: prefs.aiEnabled !== false,
    aiModel: prefs.aiModel ?? null,
    aiApi: prefs.aiApi ?? "chat",
  };
}

function readJSON(req, cb) {
  let data = "";
  req.on("data", (c) => { data += c; if (data.length > 1e6) req.destroy(); });
  req.on("end", () => {
    try { cb(JSON.parse(data || "{}")); } catch { cb(null); }
  });
}

export { prettyCode };
