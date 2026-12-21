// 端到端：起一个真服务 + 两个 WebSocket 客户端，跑完收发/补收/回执/小橘（假模型）。
// 模型用一个本地假 SSE 服务代替，不需要真 API key。

import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { createServer } from "node:http";
import { WebSocket } from "ws";
import { openDB } from "../src/db.js";
import { createApp } from "../src/server.js";
import { issueBinding } from "../src/memory.js";
import { generatePairCode } from "../src/config.js";

let app, db, fakeAI, fakeAIURL, base;
const requests = [];
const CODE = generatePairCode();

/** 等客户端的下一条消息（可跳过不关心的类型）。 */
function until(ws, pred, timeout = 3000) {
  return new Promise((resolve, reject) => {
    const to = setTimeout(() => reject(new Error("timeout waiting for message")), timeout);
    const onMsg = (raw) => {
      const m = JSON.parse(raw.toString());
      if (pred(m)) {
        clearTimeout(to);
        ws.off("message", onMsg);
        resolve(m);
      }
    };
    ws.on("message", onMsg);
  });
}

function connect(seat, since, options = {}) {
  const ws = new WebSocket(`${base.replace("http", "ws")}/ws?code=${CODE}`);
  return new Promise((resolve, reject) => {
    ws.on("open", () => {
      ws.send(JSON.stringify({ t: "hello", seat, since, ...options }));
      until(ws, (m) => m.t === "ready").then(() => resolve(ws), reject);
    });
    ws.on("error", reject);
  });
}

before(async () => {
  // 假模型服务：/models 返回两个模型；/chat/completions 流三段文字
  fakeAI = createServer(async (req, res) => {
    if (req.url === "/v1/models") {
      res.writeHead(200, { "Content-Type": "application/json" }).end(JSON.stringify({
        data: [{ id: "mock-vl" }, { id: "plain-text" }],
      }));
      return;
    }
    if (req.url === "/v1/chat/completions") {
      let body = "";
      for await (const chunk of req) body += chunk;
      requests.push(JSON.parse(body));
      if (body.includes("暂停回答")) await new Promise(resolve => setTimeout(resolve, 150));
      res.writeHead(200, { "Content-Type": "text/event-stream" });
      for (const piece of ["你好", "呀，", "我在。"]) {
        res.write(`data: ${JSON.stringify({ choices: [{ delta: { content: piece } }] })}\n\n`);
      }
      res.write(`data: {"usage":{"prompt_tokens":42,"completion_tokens":7}}\n\n`);
      res.write("data: [DONE]\n\n");
      res.end();
      return;
    }
    res.writeHead(404).end();
  });
  await new Promise((r) => fakeAI.listen(0, "127.0.0.1", r));
  fakeAIURL = `http://127.0.0.1:${fakeAI.address().port}/v1`;

  db = openDB(":memory:");
  app = createApp({
    config: {
      port: 0, host: "127.0.0.1", pairCode: CODE, corsOrigin: "*",
      ai: { baseURL: fakeAIURL, apiKey: "test-key", model: "mock-vl", api: "chat", modelsURL: "", timeoutMs: 5000 },
    },
    db,
    weather: async point => point?.weather === true
      ? { status: "ok", report: { observedAt: point.measuredAt } }
      : { status: "missing" },
    log: () => {},
  });
  await app.listen();
  base = `http://127.0.0.1:${app.http.address().port}`;
});

after(async () => {
  await app.close();
  db.close();
  await new Promise((r) => fakeAI.close(r));
});

test("两个人都能连上，并互相看到对方在线", async () => {
  const a = await connect("lulu");
  const b = await connect("lumei");
  const p = await until(a, (m) => m.t === "presence" && m.online.lumei);
  assert.ok(p.online.lumei);
  a.close(); b.close();
});

test("发一条消息，对方立刻收到，发送方收到 ack", async () => {
  const a = await connect("lulu");
  const b = await connect("lumei");
  const got = until(b, (m) => m.t === "msg");
  a.send(JSON.stringify({ t: "send", clientId: "c1", msg: { kind: "text", text: "在吗" } }));
  const [ack, recv] = await Promise.all([until(a, (m) => m.t === "ack"), got]);
  assert.equal(ack.clientId, "c1");
  assert.equal(recv.msg.text, "在吗");
  assert.equal(recv.msg.from, "lulu");
  assert.ok(recv.msg.id);
  a.close(); b.close();
});

test("旧版 Android 平铺帧也能收到确认并投递给对方", async () => {
  const a = await connect("lulu");
  const b = await connect("lumei");
  try {
    for (const payload of [
      { kind: "text", text: "你好" }, { kind: "sticker", stickerId: "hug" },
      { kind: "heart" }, { kind: "remind", remind: "water" },
      { kind: "ack", ackOf: "1", answer: "done" },
    ]) {
      const clientId = `legacy-${payload.kind}`;
      const ack = until(a, (m) => m.t === "ack" && m.clientId === clientId);
      const recv = until(b, (m) => m.t === "msg" && m.msg.kind === payload.kind);
      a.send(JSON.stringify({ t: "send", clientId, ...payload }));
      const [sent, received] = await Promise.all([ack, recv]);
      assert.deepEqual(received.msg, sent.msg);
      for (const [key, value] of Object.entries(payload)) assert.equal(sent.msg[key], value);
    }
  } finally {
    a.close(); b.close();
  }
});

test("请求不携带坐标，只有对方主动发送位置才产生位置消息", async () => {
  const a = await connect("lulu");
  const b = await connect("lumei");
  try {
    const before = db.count();
    const gotRequest = until(b, (m) => m.t === "msg" && m.msg.kind === "location_request");
    a.send(JSON.stringify({ t: "send", msg: { kind: "location_request", lat: 1, lon: 2 } }));
    const request = (await gotRequest).msg;
    assert.equal(request.from, "lulu");
    assert.equal(request.lat, undefined);
    assert.equal(request.lon, undefined);
    assert.equal(db.count(), before + 1);

    const point = { kind: "location", lat: 30.12, lon: 120.34, accuracy: 12.5, measuredAt: Date.now() };
    const received = until(a, (m) => m.t === "msg" && m.msg.kind === "location");
    const ack = until(b, (m) => m.t === "ack" && m.clientId === "loc1");
    b.send(JSON.stringify({ t: "send", clientId: "loc1", msg: { ...point, from: "lulu" } }));
    const msg = (await received).msg;
    assert.deepEqual((await ack).msg, msg);
    assert.equal(msg.from, "lumei");
    for (const [key, value] of Object.entries(point)) assert.equal(msg[key], value);
    assert.deepEqual(db.since(request.ts, request.id), [msg]);
  } finally {
    a.close(); b.close();
  }
});

test("后台位置校验身份和坐标，双方收到同一条快照，不替换聊天连接", async () => {
  const a = await connect("lulu");
  const b = await connect("lumei");
  try {
    const before = db.count();
    const point = { kind: "location", lat: 31, lon: 121, accuracy: 200, measuredAt: Date.now() };
    const post = (msg, seat = "lulu", code = CODE) => fetch(`${base}/location`, {
      method: "POST", headers: { Authorization: `Bearer ${code}` }, body: JSON.stringify({ seat, msg }),
    });
    assert.equal((await post(point, "lulu", "wrong")).status, 403);
    assert.equal((await post(point, "ai")).status, 400);
    assert.equal((await post({ kind: "heart" })).status, 400);
    assert.equal((await post({ ...point, lat: 100 })).status, 400);
    assert.equal(db.count(), before);
    const received = [a, b].map(ws => until(ws, m => m.t === "msg" && m.msg.measuredAt === point.measuredAt && m.msg.lat === 31));
    assert.equal((await post(point)).status, 200);
    const [mine, theirs] = await Promise.all(received);
    assert.deepEqual(mine, theirs);
    assert.equal(mine.msg.from, "lulu");
    assert.equal(db.count(), before + 1);
    const pong = until(a, m => m.t === "pong");
    a.send(JSON.stringify({ t: "ping" }));
    await pong;
  } finally {
    a.close(); b.close();
  }
});

test("对方时差随心跳更新；手动与后台共享均按最新快照推送天气", async () => {
  const a = await connect("lulu", null, { weather: true });
  const b = await connect("lumei");
  try {
    const zone = until(a, m => m.t === "presence" && m.online.lumei?.offsetMinutes === 345);
    b.send(JSON.stringify({ t: "ping", offsetMinutes: 345 }));
    await zone;
    const point = { kind: "location", lat: 24.51, lon: 112.72, accuracy: 20, measuredAt: Date.now() };
    const got = until(a, m => m.t === "weather" && m.status === "ok");
    b.send(JSON.stringify({ t: "send", msg: { ...point, weather: true } }));
    assert.equal((await got).report.observedAt, point.measuredAt);
    const cleared = until(a, m => m.t === "weather" && m.status === "missing");
    const response = await fetch(`${base}/location`, {
      method: "POST", headers: { Authorization: `Bearer ${CODE}` },
      body: JSON.stringify({ seat: "lumei", msg: point }),
    });
    assert.ok(response.ok);
    assert.equal((await cleared).report, undefined);
  } finally {
    a.close(); b.close();
  }
});

test("非法位置不写入聊天记录", async () => {
  const a = await connect("lulu");
  try {
    const before = db.count();
    for (const invalid of [{ lat: -91 }, { lon: 181 }, { lat: "0" }, { accuracy: -1 }, { measuredAt: null }]) {
      const rejected = until(a, (m) => m.t === "error");
      a.send(JSON.stringify({ t: "send", msg: {
        kind: "location", lat: 0, lon: 0, accuracy: 10, measuredAt: Date.now(), ...invalid,
      } }));
      assert.equal((await rejected).code, "bad-msg");
    }
    assert.equal(db.count(), before);
  } finally {
    a.close();
  }
});

test("空消息和非法类型被拒，不会存库", async () => {
  const a = await connect("lulu");
  const before = db.count();
  a.send(JSON.stringify({ t: "send", msg: { kind: "text", text: "   " } }));
  const err = await until(a, (m) => m.t === "error");
  assert.equal(err.code, "bad-msg");
  assert.equal(db.count(), before);
  a.close();
});

test("断线重连用 since 补收错过的消息", async () => {
  const a = await connect("lulu");
  const b = await connect("lumei");
  const first = until(b, (m) => m.t === "msg" && m.msg.text === "第一句");
  a.send(JSON.stringify({ t: "send", msg: { kind: "text", text: "第一句" } }));
  const m1 = (await first).msg;
  b.close();
  await new Promise((r) => setTimeout(r, 100));

  a.send(JSON.stringify({ t: "send", msg: { kind: "text", text: "你不在时发的" } }));
  await new Promise((r) => setTimeout(r, 100));

  // 补收的消息会紧跟在 ready 后面到，监听要先挂上
  const b2 = new WebSocket(`${base.replace("http", "ws")}/ws?code=${CODE}`);
  await new Promise((r) => b2.on("open", r));
  const ready = until(b2, (m) => m.t === "ready");
  const backfillP = until(b2, (m) => m.t === "msg");
  b2.send(JSON.stringify({ t: "hello", seat: "lumei", since: { ts: m1.ts, id: m1.id } }));
  await ready;
  const backfill = await backfillP;
  assert.equal(backfill.msg.text, "你不在时发的");
  a.close(); b2.close();
});

test("喝水提醒 + 「喝了」回执", async () => {
  const a = await connect("lulu");
  const b = await connect("lumei");
  const gotRemind = until(b, (m) => m.t === "msg" && m.msg.kind === "remind");
  a.send(JSON.stringify({ t: "send", msg: { kind: "remind", remind: "water" } }));
  const remind = (await gotRemind).msg;

  const gotAck = until(a, (m) => m.t === "msg" && m.msg.kind === "ack");
  b.send(JSON.stringify({ t: "send", msg: { kind: "ack", ackOf: remind.id, answer: "done" } }));
  const ack = (await gotAck).msg;
  assert.equal(ack.ackOf, remind.id);
  assert.equal(ack.answer, "done");
  a.close(); b.close();
});

test("模型列表由服务器去读，客户端拿不到 key", async () => {
  const res = await fetch(`${base}/ai/models`);
  const body = await res.json();
  assert.equal(body.ok, true);
  assert.deepEqual(body.models.map((m) => m.id), ["mock-vl", "plain-text"]);
  assert.ok(body.models[0].multimodal, "mock-vl 应该被判为多模态");
  assert.ok(!JSON.stringify(body).includes("test-key"));
});

test("问小橘：流式分片到达，最后存成一条 ai 消息广播给对方", async () => {
  const a = await connect("lulu");
  const b = await connect("lumei");
  const deltas = [];
  const doneOnB = until(b, (m) => m.t === "msg" && m.msg.from === "ai", 5000);

  a.send(JSON.stringify({ t: "ask", text: "在干嘛", clientId: "q1" }));
  const start = await until(a, (m) => m.t === "ai.start");
  assert.equal(start.model, "mock-vl");

  // 收集分片直到 done
  await new Promise((resolve, reject) => {
    const to = setTimeout(() => reject(new Error("ai timeout")), 5000);
    const onMsg = (raw) => {
      const m = JSON.parse(raw.toString());
      if (m.t === "ai.delta") deltas.push(m.text);
      if (m.t === "ai.done") { clearTimeout(to); a.off("message", onMsg); resolve(); }
      if (m.t === "ai.error") { clearTimeout(to); reject(new Error(m.error)); }
    };
    a.on("message", onMsg);
  });

  assert.deepEqual(deltas, ["你好", "呀，", "我在。"]);
  const onB = await doneOnB;
  assert.equal(onB.msg.text, "你好呀，我在。");
  assert.equal(onB.msg.ai.by, "lulu");
  a.close(); b.close();
});

test("配对码不对时 WebSocket 被拒", async () => {
  const ws = new WebSocket(`${base.replace("http", "ws")}/ws?code=AAAABBBBCCCCDDDDEEEEFFFF`);
  const closed = new Promise((r) => ws.on("close", (code) => r(code)));
  const code = await closed;
  assert.equal(code, 4003);
});

test("/pair 校验配对码", async () => {
  const bad = await fetch(`${base}/pair`, { method: "POST", body: JSON.stringify({ code: "A".repeat(24) }) });
  assert.equal(bad.status, 403);
  const ok = await fetch(`${base}/pair`, { method: "POST", body: JSON.stringify({ code: CODE }) });
  assert.equal(ok.status, 200);
});


test("新旧客户端不附带历史；只发送回查原话，重试不重复推理或写入", async t => {
  const a = await connect("lulu", null, { nest: true });
  const b = await connect("lumei");
  t.after(() => { a.close(); b.close(); });
  const quote = db.insert({ from: "lumei", kind: "text", text: "海边散步", ts: Date.now() });
  db.insert({ from: "lulu", kind: "text", text: "不应外发", ts: Date.now() });
  const start = requests.length, count = db.count();
  const ask = { t: "ask", clientId: "q-2", sourceId: quote.id, text: "几点出发", history: ["不应外发"] };
  const first = until(a, m => m.t === "ai.done");
  a.send(JSON.stringify(ask));
  a.send(JSON.stringify(ask));
  const answer = (await first).msg;
  const replay = until(a, m => m.t === "ai.done");
  a.send(JSON.stringify(ask));
  assert.deepEqual((await replay).msg, answer);
  assert.equal(db.count(), count + 2);
  assert.equal(requests.length, start + 1);
  const payload = JSON.stringify(requests.at(-1));
  assert.match(payload, /海边散步/);
  assert.doesNotMatch(payload, /不应外发/);
  assert.equal(payload.split("几点出发").length, 2);
  assert.equal(answer.sourceId, quote.id);
  assert.equal(db.raw.prepare("SELECT input_tokens FROM assistant_runs WHERE client_id='q-2'").get().input_tokens, 42);
  const clash = until(a, m => m.code === "duplicate");
  a.send(JSON.stringify({ ...ask, text: "新问题" }));
  await clash;
  const invalid = until(a, m => m.code === "bad-source");
  a.send(JSON.stringify({ ...ask, sourceId: answer.id }));
  await invalid;
  const old = until(b, m => m.t === "ai.done");
  b.send(JSON.stringify({ t: "ask", text: "没引用", history: [quote] }));
  await old;
  assert.doesNotMatch(JSON.stringify(requests.at(-1)), /海边散步|不应外发/);
});

test("两端同步清单、拒绝过期修改，重连后可查窗口外的两字原话", async t => {
  const a = await connect("lulu", null, { nest: true });
  const b = await connect("lumei", null, { nest: true });
  t.after(() => { a.close(); b.close(); });
  const source = db.insert({ from: "lulu", kind: "text", text: "吃糕", ts: Date.now() });
  for (let i = 0; i < 205; i++) db.insert({ from: "lulu", kind: "text", text: "其他", ts: Date.now() });
  const baseItem = { t: "nest.change", id: "cake", kind: "task", title: "一起吃糕", sourceId: source.id };
  const received = until(b, m => m.t === "nest" && m.items.some(i => i.id === "cake"));
  a.send(JSON.stringify({ ...baseItem, op: "create" }));
  assert.equal((await received).items[0].sourceId, source.id);
  const updated = until(a, m => m.t === "nest" && m.items[0]?.done);
  b.send(JSON.stringify({ ...baseItem, op: "done", value: true, revision: 1 }));
  await updated;
  const conflict = until(a, m => m.code === "nest");
  a.send(JSON.stringify({ ...baseItem, op: "delete", revision: 1 }));
  await conflict;
  const snapshot = until(b, m => m.t === "nest");
  b.send(JSON.stringify({ t: "hello", seat: "lumei", nest: true }));
  assert.equal((await snapshot).items[0].revision, 2);
  for (const frame of [{ t: "nest.find", query: "吃糕" }, { t: "nest.around", id: source.id }]) {
    const result = until(b, m => m.t === "nest.results");
    b.send(JSON.stringify(frame));
    assert.ok((await result).rows.some(r => r.id === source.id));
  }
});


test("生成时另一端不能再发起推理，关闭问答中止在途任务，不存残缺答案", async t => {
  const a = await connect("lulu", null, { nest: true });
  const b = await connect("lumei", null, { nest: true });
  t.after(() => { a.close(); b.close(); db.setSetting("aiPrefs", { aiEnabled: true }); });
  const start = until(a, m => m.t === "ai.start");
  const failed = until(a, m => m.t === "ai.error");
  const count = db.count();
  a.send(JSON.stringify({ t: "ask", text: "暂停回答", clientId: "slow" }));
  await start;
  const busy = until(b, m => m.code === "ai-busy");
  b.send(JSON.stringify({ t: "ask", text: "稍等", clientId: "other" }));
  await busy;
  b.send(JSON.stringify({ t: "settings", settings: { aiEnabled: false } }));
  await failed;
  assert.equal(db.count(), count + 1);
  const run = db.raw.prepare("SELECT * FROM assistant_runs WHERE client_id='slow'").get();
  assert.equal(run.status, "failed");
  assert.equal(run.input_tokens, null);
  assert.equal(run.answer_id, null);
});


test("记忆问答：绑定、共享、单方禁止外发、只引用所选版本、撤权丢弃迟到结果", async t => {
  const a = await connect("lulu", null, { nest: true });
  const b = await connect("lumei", null, { nest: true });
  t.after(() => { a.close(); b.close(); });
  const send = (ws, frame, type = "memory") => {
    const result = until(ws, m => m.t === type);
    ws.send(JSON.stringify(frame));
    return result;
  };
  const create = { t: "memory.change", op: "create", id: "latte", subject: "lumei", kind: "preference", title: "只加燕麦奶" };
  for (const [ws, seat, digit] of [[a, "lulu", "a"], [b, "lumei", "b"]]) {
    const opened = await send(ws, { t: "memory.open", device: digit.repeat(64) });
    assert.equal(opened.bound, false);
    assert.equal((await send(ws, create, "error")).code, "memory");
    assert.ok((await send(ws, { t: "memory.bind", code: issueBinding(db, seat) })).bound);
  }
  const source = db.insert({ from: "lulu", kind: "text", text: "更早的原文不能外发", ts: Date.now() });
  const peer = until(b, m => m.t === "memory" && m.cards.some(c => c.id === create.id));
  const book = await send(a, { ...create, sourceId: source.id });
  assert.equal((await peer).cards[0].status, "pending");
  const action = { t: "memory.change", id: create.id, op: "confirm", revision: 1 };
  assert.equal((await send(a, action, "error")).code, "memory");
  await send(b, action);
  const grant = { ...action, op: "allow", scope: book.scope, revision: 2, value: true };
  await send(a, grant);
  const count = requests.length;
  const ask = { t: "ask", clientId: "mem-1", text: "选哪种拿铁？", memoryId: create.id, memoryRevision: 3 };
  assert.equal((await send(a, ask, "error")).code, "bad-memory");
  assert.equal(requests.length, count);
  await send(b, { ...grant, revision: 3 });
  assert.equal((await send(a, ask, "error")).code, "bad-memory");
  await send(a, { ...ask, memoryRevision: 4 }, "ai.done");
  assert.match(JSON.stringify(requests.at(-1)), /只加燕麦奶/);
  assert.doesNotMatch(JSON.stringify(requests.at(-1)), /更早的原文不能外发/);
  await send(a, { t: "ask", text: "普通问题", clientId: "mem-2" }, "ai.done");
  assert.doesNotMatch(JSON.stringify(requests.at(-1)), /燕麦奶/);
  const before = db.count();
  const failed = until(a, m => m.t === "ai.error" && m.clientId === "mem-3");
  await send(a, { ...ask, text: "暂停回答", memoryRevision: 4, clientId: "mem-3" }, "ai.start");
  await send(b, { ...grant, revision: 4, value: false });
  await failed;
  assert.equal(db.count(), before + 1);
  assert.equal(db.raw.prepare("SELECT status FROM assistant_runs WHERE client_id='mem-3'").get().status, "failed");
});


test("自动建议 → 本地问回忆 → 按需带入模型 → 撤权终止；手动引用和旧端均不自动附带", async t => {
  const a = await connect("lulu", null, { nest: true });
  const b = await connect("lumei", null, { nest: true });
  t.after(() => { a.close(); b.close(); });
  async function send(ws, frame, match) {
    const result = until(ws, match || (m => m.t === "memory"));
    ws.send(JSON.stringify(frame));
    return result;
  }
  for (const [ws, digit] of [[a, "a"], [b, "b"]]) {
    const seat = ws === a ? "lulu" : "lumei";
    await send(ws, { t: "memory.open", device: digit.repeat(64) });
    const book = await send(ws, { t: "memory.bind", code: issueBinding(db, seat) });
    assert.ok(book.bound);
    for (const mode of ["extract", "history", "context"]) {
      await send(ws, { t: "memory.change", op: "consent", mode, value: true, scope: book.scope },
        m => m.t === "memory" && m.permissions.some(p => p.mode === mode && p.seat === seat));
    }
  }
  const before = requests.length;
  const spoken = "我喜欢喝抹茶拿铁";
  const book = await send(b, { t: "send", msg: { kind: "text", text: spoken } },
    m => m.t === "memory" && m.cards.some(c => c.title === spoken));
  const suggestion = book.cards.find(c => c.title === spoken);
  assert.ok(suggestion.automatic);
  assert.equal(suggestion.status, "pending");
  const local = { t: "ask", clientId: "lookup-1", text: "噜妹之前说过抹茶吗？", smart: "lookup", zone: "Asia/Shanghai" };
  const counters = until(a, m => m.t === "nest" && m.usage.localCalls > 0);
  const answer = await send(a, local, m => m.t === "msg" && m.msg.from === "ai");
  assert.equal((await counters).usage.localCalls, 1);
  assert.deepEqual(answer.msg.ai.sources, [suggestion.sourceId]);
  assert.match(answer.msg.text, /抹茶拿铁/);
  const size = db.count();
  const replay = await send(a, local, m => m.t === "ai.done");
  assert.equal(replay.msg.id, answer.msg.id);
  assert.equal(db.count(), size);
  assert.equal(requests.length, before);
  assert.equal(db.raw.prepare("SELECT status FROM assistant_runs WHERE client_id='lookup-1'").get().status, "local");
  async function change(ws, op, revision) {
    return send(ws, { t: "memory.change", id: suggestion.id, revision, op, scope: book.scope, value: true },
      m => m.t === "memory" && m.cards.some(c => c.id === suggestion.id && c.revision === revision + 1));
  }
  await change(b, "confirm", 1);
  await change(b, "allow", 2);
  const ask = { ...local, clientId: "auto-1", smart: "auto", text: "给噜妹推荐一杯咖啡" };
  await send(a, ask, m => m.t === "ai.done");
  assert.doesNotMatch(JSON.stringify(requests.at(-1)), /抹茶拿铁/);
  await change(a, "allow", 3);
  const reply = await send(a, { ...ask, clientId: "auto-2" }, m => m.t === "ai.done");
  assert.equal(reply.msg.ai.memoryCount, 1);
  assert.match(JSON.stringify(requests.at(-1)), /抹茶拿铁/);
  assert.doesNotMatch(JSON.stringify(requests.at(-1)), /更早的原文不能外发/);
  await send(a, { t: "ask", text: ask.text, clientId: "old-client" }, m => m.t === "ai.done");
  assert.doesNotMatch(JSON.stringify(requests.at(-1)), /抹茶拿铁/);
  const failed = until(a, m => m.t === "ai.error" && m.clientId === "auto-stop");
  await send(a, { ...ask, text: "给噜妹推荐咖啡，暂停回答", clientId: "auto-stop" }, m => m.t === "ai.start");
  await send(b, { t: "memory.change", op: "consent", mode: "context", value: false });
  await failed;
  assert.equal(db.raw.prepare("SELECT answer_id FROM assistant_runs WHERE client_id='auto-stop'").get().answer_id, null);
});

test("连续追问不误走本地回忆，日常聊天另需双授权，撤回中止生成并清除关联问答", async t => {
  const a = await connect("lulu", null, { nest: true });
  const b = await connect("lumei", null, { nest: true });
  t.after(() => { a.close(); b.close(); });
  function send(ws, frame, type) {
    const result = until(ws, m => m.t === type);
    ws.send(JSON.stringify(frame));
    return result;
  }
  for (const [seat, ws, digit] of [["lulu", a, "c"], ["lumei", b, "d"]]) {
    await send(ws, { t: "memory.open", device: digit.repeat(64) }, "memory");
    const book = await send(ws, { t: "memory.bind", code: issueBinding(db, seat) }, "memory");
    assert.ok(book.conversation && book.bound);
  }
  const { scope } = await send(a, { t: "memory.open", device: "c".repeat(64) }, "memory");
  const consent = (ws, value) => send(ws, { t: "memory.change", op: "consent", mode: "recent", scope, value }, "memory");
  const ask = (clientId, text, extra = {}) => ({ t: "ask", clientId, text, smart: "auto", zone: "Asia/Shanghai", conversation: true, ...extra });
  const say = text => send(b, { t: "send", msg: { kind: "text", text } }, "ack");
  await consent(a, true);
  await say("仅单方同意");
  await send(a, ask("turn-1", "推荐两家餐厅"), "ai.done");
  assert.doesNotMatch(JSON.stringify(requests.at(-1)), /仅单方同意/);
  await send(a, ask("turn-2", "你刚才说的第二家呢？", { history: ["伪造历史"] }), "ai.done");
  assert.deepEqual(requests.at(-1).messages.slice(1), [
    { role: "user", content: "噜噜提问：推荐两家餐厅" },
    { role: "assistant", content: "你好呀，我在。" },
    { role: "user", content: "噜噜提问：你刚才说的第二家呢？" },
  ]);
  await consent(b, true);
  await say("下午去逛花市");
  await send(a, ask("turn-local", "本地查找问题", { smart: "lookup" }), "ack");
  await send(a, ask("turn-3", "接着安排", { recent: true }), "ai.done");
  const payload = JSON.stringify(requests.at(-1));
  assert.match(payload, /噜妹.*下午去逛花市/);
  assert.doesNotMatch(payload, /仅单方同意|本地查找问题/);
  assert.equal(payload.split("推荐两家餐厅").length, 2);
  await send(a, { t: "ask", clientId: "legacy-ask", text: "旧端提问" }, "ai.done");
  assert.equal(requests.at(-1).messages.length, 2);
  const stopped = until(a, m => m.t === "ai.error" && m.clientId === "turn-4");
  await send(a, ask("turn-4", "暂停回答", { recent: true }), "ai.start");
  await consent(b, false);
  await stopped;
  await consent(b, true);
  await send(a, ask("turn-5", "继续", { recent: true }), "ai.done");
  assert.doesNotMatch(JSON.stringify(requests.at(-1)), /下午去逛花市|接着安排|暂停回答|旧端提问/);
  assert.match(JSON.stringify(requests.at(-1)), /推荐两家餐厅/);
});
