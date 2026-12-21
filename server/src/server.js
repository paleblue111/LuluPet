// HTTP + WebSocket。HTTP 处理健康检查、配对验证、后台位置和模型列表；
// 实时聊天全走 WebSocket（一条连接 = 一个人在线）。

import { createServer } from "node:http";
import { WebSocketServer } from "ws";
import { randomUUID } from "node:crypto";
import { CODE_RE, prettyCode } from "./config.js";
import { SEATS, SEAT_NAMES, otherSeat, acceptOutgoing, acceptAck, wire, cleanCursor } from "./protocol.js";
import { fetchModels, streamChat, buildMessages, systemPrompt } from "./ai.js";
import { MAX_TEXT } from "../../functions/vendor/wire.js";

import { anthropicError } from "./anthropic.js";
import { analyze, sensitive } from "./recall.js";
import { createMemory, deviceHash } from "./memory.js";
import { createAssistant } from "./assistant.js";
import { createConversation } from "./conversation.js";
import { createCompanion } from "./companion.js";
import { createWeather } from "./weather.js";

const HEARTBEAT_MS = 30_000;
const offset = (v) => Number.isInteger(v) && Math.abs(v) <= 14 * 60 ? v : undefined;

export function createApp({ config, db, log = console.log, weather = createWeather(), companionTiming }) {
  /** seat → { ws, typing }，一条连接一个人。 */
  const online = new Map();
  const nest = createAssistant(db);
  const memory = createMemory(db, nest.message, config.ai);
  const conversation = createConversation();
  let activeRun = null;
  const companion = createCompanion({ db, nest, memory, online, ai: config.ai, timing: companionTiming,
    busy: () => !!activeRun, publish: msg => broadcast({ t: "msg", msg }), syncNest, log });

  function syncMemory() {
    companion.reset();
    for (const [seat, conn] of online) {
      if (conn.memory && conn.ws.readyState === conn.ws.OPEN) {
        conn.ws.send(JSON.stringify(memory.snapshot(seat, conn.device)));
      }
    }
    if (activeRun && !activeRun.valid()) activeRun.controller.abort();
  }

  function syncNest() {
    let snapshot;
    for (const { ws, wantsNest } of online.values()) {
      if (wantsNest && ws.readyState === ws.OPEN) ws.send(snapshot ??= JSON.stringify(nest.snapshot()));
    }
  }
  const reminders = setInterval(() => {
    if (online.size && nest.tick()) syncNest();
    if (memory.tick()) syncMemory();
  }, 5000);
  reminders.unref();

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
        updateWeather(otherSeat(body.seat));
        send(200, { ok: true });
      });
    }

    // 模型列表：由服务器带着 key 去读，客户端只拿到 id 和标签
    if (url.pathname === "/ai/models") {
      if (!config.ai.apiKey) return send(503, { ok: false, error: "服务器还没配 AI" });
      return fetchModels(config.ai)
        .then((models) => send(200, { ok: true, models }))
        .catch(() => send(502, { ok: false, error: "读取模型列表失败，请检查服务器配置" }));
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
    ws.isAlive = true;
    ws.on("pong", () => { ws.isAlive = true; });

    const reply = (obj) => { if (ws.readyState === ws.OPEN) ws.send(JSON.stringify(obj)); };
    const fail = (code, message) => reply({ t: "error", code, message });

    ws.on("message", raw => handle(raw).catch(() => {
      log("[ws] 处理请求失败");
      fail("internal", "处理失败，请重连后查看");
    }));
    async function handle(raw) {
      let m;
      try { m = JSON.parse(raw.toString()); } catch { return fail("bad-json", "看不懂这条消息"); }
      if (!m || typeof m.t !== "string") return fail("bad-json", "缺少 t");

      if (m.t === "ping") {
        ws.isAlive = true;
        const me = online.get(seat);
        if (me?.ws === ws) {
          if (m.offsetMinutes !== undefined && me.offsetMinutes !== offset(m.offsetMinutes)) {
            me.offsetMinutes = offset(m.offsetMinutes);
            broadcastPresence();
          }
          if (me.weatherDue <= Date.now()) updateWeather(seat);
        }
        return reply({ t: "pong" });
      }

      if (m.t === "hello") {
        if (!SEATS.includes(m.seat)) return fail("bad-seat", "seat 必须是 lulu 或 lumei");
        if (seat && seat !== m.seat) return fail("seat-locked", "这条连接已经用另一个座位登录了");
        seat = m.seat;
        const prev = online.get(seat);
        if (prev && prev.ws !== ws) {
          prev.ws.send(JSON.stringify({ t: "error", code: "replaced", message: "在别处打开了" }));
          prev.ws.close(4001, "replaced");
        }
        companion.reset();
        online.set(seat, { ws, typing: false, connId, offsetMinutes: offset(m.offsetMinutes),
          wantsNest: m.nest === true, wantsWeather: m.weather === true, weatherDue: Infinity });

        const cursor = cleanCursor(m.since);
        // 冷启动使用最近一页；长时间掉线也要包含最新消息，旧原话可按 ID 回查。
        let backlog = m.nest === true && !cursor.ts ? db.page({ limit: 100 }) : db.since(cursor.ts, cursor.id);
        if (m.nest === true && backlog.length === 200) backlog = db.page({ limit: 200 });
        reply({
          t: "ready", nest: true, memory: true, aiConfigured: !!(config.ai.apiKey && config.ai.model),
          seat,
          me: { name: SEAT_NAMES[seat] },
          partner: { name: SEAT_NAMES[otherSeat(seat)], online: online.has(otherSeat(seat)) },
          since: { ts: backlog.at(-1)?.ts ?? cursor.ts, id: backlog.at(-1)?.id ?? cursor.id },
          settings: publicSettings(db.settings()),
        });
        for (const msg of backlog) reply({ t: "msg", msg });
        if (m.nest === true) {
          if (nest.tick()) syncNest();
          else reply(nest.snapshot());
        }
        broadcastPresence();
        updateWeather(seat);
        log(`[ws] ${seat} 上线（补收 ${backlog.length} 条）`);
        return;
      }

      if (!seat || online.get(seat)?.ws !== ws) return fail("no-hello", "先发 hello");

      if (m.t === "send") {
        const clientId = typeof m.clientId === "string" ? m.clientId : undefined;
        // 旧版 Android 把消息字段直接放在 send 帧上，仍走同一套校验。
        const input = m.msg === undefined ? m : m.msg;
        let msg = acceptOutgoing(seat, input);
        if (!msg && input?.kind === "ack") msg = acceptAck(seat, input);
        if (!msg) return reply({ t: "error", code: "bad-msg", message: "这条消息不合规", clientId });

        const payload = wire(msg);
        const actor = online.get(seat).device;
        if (msg.kind === "text" && !memory.bound(seat, actor)) payload.unverified = true;
        const stored = db.insert(payload);
        reply({ t: "ack", clientId, msg: stored });
        for (const [s, conn] of online) {
          if (s !== seat) conn.ws.send(JSON.stringify({ t: "msg", msg: stored }));
        }
        if (stored.kind === "location") updateWeather(otherSeat(seat));
        if (stored.kind === "text" && !stored.unverified && memory.extract(seat, actor, stored)) syncMemory();
        companion.message(stored);
        return;
      }

      if (m.t === "read") {
        const ts = Number(m.ts);
        if (Number.isFinite(ts)) db.setReadCursor(seat, Math.trunc(ts));
        return;
      }

      if (m.t === "typing") {
        const me = online.get(seat);
        if (me && me.typing !== !!m.on) {
          me.typing = !!m.on;
          companion.typing(me.typing);
        }
        broadcastPresence();
        return;
      }

      if (m.t === "settings") {
        const { aiEnabled } = m.settings ?? {};
        if (typeof aiEnabled === "boolean") {
          db.setSetting("aiPrefs", { aiEnabled });
          if (!aiEnabled) {
            companion.reset();
            conversation.clear();
            activeRun?.controller.abort();
          }
          broadcast({ t: "settings", settings: publicSettings(db.settings()) });
        }
        return;
      }

      const conn = online.get(seat);
      const supportsNest = conn.wantsNest;
      if (supportsNest && m.t === "memory.open") {
        if (conn.device !== deviceHash(m.device)) companion.reset();
        conn.device = deviceHash(m.device);
        conn.memory = true;
        if (memory.tick()) syncMemory();
        else reply(memory.snapshot(seat, conn.device));
        return;
      }
      if (conn.memory && m.t === "memory.bind") {
        if (!memory.bind(seat, conn.device, m.code)) return fail("memory", "设备码错误、已使用或已过期，请检查角色");
        conversation.revoke();
        syncMemory();
        return;
      }
      if (conn.memory && m.t === "memory.change") {
        if (memory.tick()) syncMemory();
        const error = memory.change(seat, conn.device, m);
        if (error) {
          reply(memory.snapshot(seat, conn.device));
          return fail("memory", error);
        }
        if (["pause", "correct", "reject", "forget", "allow"].includes(m.op) ||
            (m.op === "consent" && ["context", "recent", "companion"].includes(m.mode))) conversation.revoke();
        syncMemory();
        return;
      }
      if (conn.memory && m.t === "memory.history") {
        const history = memory.history(m.id, m.revision);
        if (!history) return fail("memory", "这条记忆已变更");
        return reply({ t: "memory.history", id: m.id, revision: m.revision, history });
      }
      if (supportsNest && m.t === "nest.change") {
        const error = nest.change(seat, m);
        if (error) {
          reply(nest.snapshot());
          return fail("nest", error);
        }
        syncNest();
        return;
      }
      if (supportsNest && m.t === "nest.find") {
        const query = typeof m.query === "string" ? m.query.trim() : "";
        if (!query || query.length > 80) return fail("bad-query", "请输入 1–80 个字");
        return reply({ t: "nest.results", query, rows: nest.find(query) });
      }
      if (supportsNest && m.t === "nest.around") {
        const rows = nest.around(m.id);
        if (!rows) return fail("bad-source", "找不到原话");
        return reply({ t: "nest.results", anchor: m.id, rows });
      }
      if (m.t === "ask") {
        if (m.smart !== "lookup" && db.getSetting("aiPrefs", {})?.aiEnabled === false) return fail("ai-off", "小橘被关掉了");
        const text = typeof m.text === "string" ? m.text.trim() : "";
        if (!text || text.length > MAX_TEXT) return fail("bad-ask", "请检查问题长度");
        const clientId = supportsNest ? m.clientId : m.clientId ?? randomUUID();
        if (typeof clientId !== "string" || !/^[a-zA-Z0-9_-]{1,80}$/.test(clientId)) return fail("bad-id", "请求编号无效");
        const source = m.sourceId == null ? null : nest.message(m.sourceId);
        if (m.sourceId != null && (!supportsNest || source?.kind !== "text" || !SEATS.includes(source.from))) {
          return fail("bad-source", "只能引用一条已发送的聊天文字");
        }
        const usingMemory = m.memoryId != null || m.memoryRevision != null;
        if (usingMemory && (source || !conn.memory || typeof m.memoryId !== "string" || !Number.isSafeInteger(m.memoryRevision))) {
          return fail("bad-memory", "请只选择一条已确认的记忆");
        }
        if (m.smart != null && (!["auto", "lookup"].includes(m.smart) || !conn.memory || !memory.bound(seat, conn.device) || source || usingMemory)) {
          return fail("bad-memory", "需要绑定设备后才能智能回忆，不可混用手动引用");
        }
        const multi = supportsNest && m.conversation === true && !source && !usingMemory && m.smart !== "lookup";
        const withChat = multi && m.recent === true;
        const ack = msg => reply({ t: "ack", clientId: `ask-${clientId}`, msg });
        const prior = nest.run(seat, clientId);
        if (prior) {
          const original = nest.message(String(prior.question_id));
          if (original.text !== text || !!original.conversation !== multi || !!original.recent !== withChat ||
              original.smart !== (m.smart ?? undefined) || prior.source_id !== (source ? +source.id : null) ||
              original.memoryId !== (m.memoryId ?? undefined) || original.memoryRevision !== (m.memoryRevision ?? undefined)) {
            return fail("duplicate", "请求编号已使用");
          }
          ack(original);
          if (prior.answer_id) return reply({ t: "ai.done", clientId, msg: nest.message(String(prior.answer_id)) });
          if (prior.status === "running") return;
          return reply({ t: "ai.error", clientId, error: "上次回答未完成，未重复调用" });
        }
        const shared = multi ? companion.context() : null;
        companion.reset();
        const ai = config.ai;
        const question = wire({ from: seat, kind: "text", ts: Date.now(), v: 1, text });
        if (multi) question.conversation = true;
        if (withChat) question.recent = true;
        let selection;
        if (m.smart) {
          if (sensitive(text)) return fail("sensitive", "问题可能含敏感信息，请先移除");
          if (typeof m.zone !== "string" || !m.zone || m.zone.length > 80) return fail("zone", "请检查设备时区");
          if (memory.tick()) syncMemory();
          question.smart = m.smart;
          let q;
          try { q = analyze(text, seat, m.zone, question.ts, multi && conversation.hasTurns(true, withChat, shared)); }
          catch { return fail("zone", "无法识别设备时区"); }
          if (m.smart === "lookup" || q.local) {
            const result = memory.lookup(seat, conn.device, q);
            if (!result) return fail("bad-memory", "设备授权已失效");
            const answer = wire({ from: "ai", kind: "text", ts: Date.now(), v: 1, text: result.text, character: "ai" });
            answer.ai = { model: "本地回忆 · 未调用模型", by: seat, sources: result.sources };
            const { asked, stored } = nest.local(seat, clientId, question, answer);
            ack(asked);
            broadcast({ t: "msg", msg: asked }, seat);
            broadcast({ t: "msg", msg: stored });
            syncNest();
            return;
          }
          selection = memory.suggestions(seat, conn.device, q);
        }
        if (!ai.apiKey || !ai.model) return fail("ai-unavailable", "服务器未配置模型，仍可使用共同清单");
        if (activeRun) return fail("ai-busy", "小橘正在回答，请稍后再问");
        if (sensitive(text) || (source && sensitive(source.text))) return fail("sensitive", "问题或原话可能含敏感信息，请先移除");
        const recall = usingMemory ? () => memory.recall(seat, conn.device, m.memoryId, m.memoryRevision) : selection?.resolve;
        if (recall && !recall()) return fail("bad-memory", "记忆已变更、过期或未获双方授权");
        if (source) Object.assign(question, { sourceId: source.id, replyTo: source.text });
        if (usingMemory) Object.assign(question, { memoryId: m.memoryId, memoryRevision: m.memoryRevision });
        if (selection) question.memoryRefs = selection.chosen;
        const recent = withChat ? memory.recent(seat, conn.device) : [];
        if (!recent) return fail("bad-memory", "近期聊天未获双方授权，请刷新后重试");
        const turn = multi ? conversation.start({ seat, question: text, smart: m.smart === "auto",
          recent: withChat, usedChat: recent.length > 0, memoryExpires: selection?.expires, companion: shared }) : null;
        const valid = () => (!turn || turn.valid()) && (!recall || !!recall());
        const messages = buildMessages({ source, memory: recall?.(), question: text, history: turn?.history, recent, companion: shared?.text,
          systemPrompt: systemPrompt({ meName: SEAT_NAMES[seat], partnerName: SEAT_NAMES[otherSeat(seat)] }), askerName: SEAT_NAMES[seat] });
        const stored = nest.begin(seat, clientId, question, source, ai.model);
        ack(stored);
        broadcast({ t: "msg", msg: stored }, seat);
        const controller = new AbortController();
        activeRun = { controller, valid, promise: runAI({ seat, clientId, source, reply, ws, signal: controller.signal,
          messages, valid, turn, refs: selection?.chosen }) };
        let answer;
        try {
          answer = await activeRun.promise;
        } finally {
          activeRun = null;
          syncNest();
        }
        if (turn && answer) companion.answered(answer, turn);
        return;
      }
      fail("unknown-t", `不认识的 t: ${m.t}`);
    }

    ws.on("close", () => {
      if (seat && online.get(seat)?.connId === connId) {
        companion.reset();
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

  // 复用现有心跳检查缓存期限；位置变化和重连时立即更新，不为离线用户轮询。
  async function updateWeather(viewer) {
    const conn = online.get(viewer);
    if (!conn?.wantsWeather) return;
    const pending = weather(db.latestLocation(otherSeat(viewer)));
    conn.pendingWeather = pending;
    conn.weatherDue = Infinity;
    const { refreshAt, ...result } = await pending;
    // 快照已更新或座位已换设备时，丢弃迟到的结果。
    if (online.get(viewer) !== conn || conn.pendingWeather !== pending || conn.ws.readyState !== conn.ws.OPEN) return;
    conn.weatherDue = refreshAt ?? Infinity;
    conn.ws.send(JSON.stringify({ t: "weather", ...result }));
  }

  function broadcastPresence() {
    broadcast({
      t: "presence",
      online: Object.fromEntries([...online].map(([s, c]) => [s, {
        online: true, typing: c.typing, offsetMinutes: c.offsetMinutes,
      }])),
    });
  }

  async function runAI({ seat, clientId, source, reply, ws, signal, messages, valid, turn, refs }) {
    const ai = config.ai;
    reply({ t: "ai.start", clientId, model: ai.model, by: seat });
    let tokens, answer;
    let failure = "回答未完成，请稍后再试";
    try {
      const text = await streamChat({
        ai, signal: AbortSignal.any([signal, AbortSignal.timeout(ai.timeoutMs)]),
        messages,
        onDelta: text => {
          if (!signal.aborted && valid()) reply({ t: "ai.delta", clientId, text });
        },
        onUsage: usage => { tokens = usage; },
      });
      signal.throwIfAborted();
      if (!valid()) throw new Error("记忆已变更");
      answer = wire({ from: "ai", kind: "text", ts: Date.now(), v: 1, text, character: "ai" });
      answer.ai = { model: ai.model, by: seat };
      if (source) answer.sourceId = source.id;
      if (refs) {
        answer.ai.memoryCount = refs.length;
        answer.ai.sources = refs.map(ref => ref.sourceId).filter(Boolean);
      }
    } catch (error) {
      if (signal.aborted) failure = "已停止回答";
      else if (ai.api === "anthropic") failure = anthropicError(error);
      log(`[ai] ${seat} ${failure}`);
    }
    const stored = nest.finish(seat, clientId, answer, tokens);
    if (!stored) {
      const current = online.get(seat)?.ws;
      if (current?.readyState === 1) current.send(JSON.stringify({ t: "ai.error", clientId, error: failure }));
      return;
    }
    turn?.finish(stored.text);
    reply({ t: "ai.done", clientId, msg: stored });
    broadcast({ t: "msg", msg: stored }, online.get(seat)?.ws === ws ? seat : null);
    return stored;
  }

  return {
    http, wss,
    listen: () => new Promise((resolve) => http.listen(config.port, config.host, () => resolve())),
    close: () => new Promise((resolve) => {
      clearInterval(heartbeat);
      clearInterval(reminders);
      activeRun?.controller.abort();
      for (const ws of wss.clients) ws.terminate();
      const pending = Promise.allSettled([activeRun?.promise, companion.close()]);
      wss.close(() => http.close(() => pending.then(resolve, resolve)));
    }),
    online,
  };
}

function publicSettings(all) {
  const prefs = all.aiPrefs ?? {};
  return {
    aiEnabled: prefs.aiEnabled !== false,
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
