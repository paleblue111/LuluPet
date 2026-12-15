// 端到端：起一个真服务 + 两个 WebSocket 客户端，跑完收发/补收/回执/小橘（假模型）。
// 模型用一个本地假 SSE 服务代替，不需要真 API key。

import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { createServer } from "node:http";
import { WebSocket } from "ws";
import { openDB } from "../src/db.js";
import { createApp } from "../src/server.js";
import { generatePairCode } from "../src/config.js";

let app, db, fakeAI, fakeAIURL, base;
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

function connect(seat, since) {
  const ws = new WebSocket(`${base.replace("http", "ws")}/ws?code=${CODE}`);
  return new Promise((resolve, reject) => {
    ws.on("open", () => {
      ws.send(JSON.stringify({ t: "hello", seat, since }));
      until(ws, (m) => m.t === "ready").then(() => resolve(ws), reject);
    });
    ws.on("error", reject);
  });
}

before(async () => {
  // 假模型服务：/models 返回两个模型；/chat/completions 流三段文字
  fakeAI = createServer((req, res) => {
    if (req.url === "/v1/models") {
      res.writeHead(200, { "Content-Type": "application/json" }).end(JSON.stringify({
        data: [{ id: "mock-vl" }, { id: "plain-text" }],
      }));
      return;
    }
    if (req.url === "/v1/chat/completions") {
      res.writeHead(200, { "Content-Type": "text/event-stream" });
      for (const piece of ["你好", "呀，", "我在。"]) {
        res.write(`data: ${JSON.stringify({ choices: [{ delta: { content: piece } }] })}\n\n`);
      }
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
  const first = until(b, (m) => m.t === "msg");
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
