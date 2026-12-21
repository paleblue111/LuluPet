// 走真实 SDK + 本机假 Messages 服务，不使用开发机凭证或真实对话。
import { test } from "node:test";
import assert from "node:assert/strict";
import { createServer } from "node:http";
import { once } from "node:events";
import { WebSocket } from "ws";
import { generatePairCode, loadConfig } from "../src/config.js";
import { anthropicError } from "../src/anthropic.js";
import { openDB } from "../src/db.js";
import { createApp } from "../src/server.js";
import { buildMessages, streamChat } from "../src/ai.js";

const pairCode = generatePairCode();
const env = { LULU_PAIR_CODE: pairCode, LULU_AI_API: "anthropic", LULU_AI_KEY: "test-only", LULU_AI_MODEL: "claude-opus-5-5" };
const messages = buildMessages({ question: "几点？", systemPrompt: "测试", askerName: "噜噜" });

test("协议切换时默认地址隔离，未知协议、错误地址不降级到旧供应商", () => {
  const config = overrides => loadConfig({ ...env, ...overrides }).ai;
  assert.equal(config({}).baseURL, "https://api.anthropic.com");
  assert.equal(config({ LULU_AI_MODEL: "auto" }).model, "claude-opus-5-5");
  assert.equal(config({ LULU_AI_API: "responses" }).api, "responses");
  assert.equal(config({ LULU_AI_API: "chat", LULU_AI_MODEL: "auto" }).model, "deepseek-chat");
  assert.equal(loadConfig({ LULU_PAIR_CODE: pairCode }).ai.api, "chat");
  assert.throws(() => config({ LULU_AI_API: "chat", LULU_AI_KEY: "sk-ant-test" }), /LULU_AI_API/);
  assert.throws(() => config({ LULU_AI_API: "anthropci" }), /LULU_AI_API/);
  assert.throws(() => config({ LULU_AI_BASE_URL: "https://api.deepseek.com/v1" }), /LULU_AI_BASE_URL/);
  assert.throws(() => config({ LULU_AI_BASE_URL: "http://example.org" }), /HTTPS/);
});

function events(stop = "end_turn") {
  const stream = [
    { type: "message_start", message: { id: "msg_test", type: "message", role: "assistant", content: [], model: env.LULU_AI_MODEL,
      stop_reason: null, usage: { input_tokens: 12, cache_creation_input_tokens: 3, cache_read_input_tokens: 4, output_tokens: 1 } } },
    { type: "content_block_start", index: 0, content_block: { type: "thinking", thinking: "", signature: "" } },
    { type: "content_block_delta", index: 0, delta: { type: "thinking_delta", thinking: "不应展示" } },
    { type: "content_block_stop", index: 0 },
    { type: "content_block_start", index: 1, content_block: { type: "text", text: "" } },
    ...["傍晚", "去吧。"].map(text => ({ type: "content_block_delta", index: 1, delta: { type: "text_delta", text } })),
    { type: "content_block_stop", index: 1 },
    { type: "message_delta", delta: { stop_reason: stop, stop_sequence: null }, usage: { output_tokens: 9 } },
    { type: "message_stop" },
  ];
  return stream.map(event => `event: ${event.type}\ndata: ${JSON.stringify(event)}\n\n`);
}

async function fixture(t, handler) {
  const upstream = createServer(handler);
  upstream.listen(0, "127.0.0.1");
  await once(upstream, "listening");
  t.after(() => { upstream.closeAllConnections(); upstream.close(); });
  return loadConfig({ ...env, HOST: "127.0.0.1", PORT: "0", LULU_AI_TIMEOUT_MS: "3000",
    LULU_AI_BASE_URL: `http://127.0.0.1:${upstream.address().port}/v1/` });
}

function next(ws, type) {
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => reject(new Error(`未收到 ${type}`)), 4000);
    const read = raw => {
      const data = JSON.parse(raw);
      if (data.t !== type) return;
      clearTimeout(timer);
      ws.off("message", read);
      resolve(data);
    };
    ws.on("message", read);
  });
}

test("双端问答：原生鉴权、模型列表、单条引用、只流出正文，按最终用量计一次", async t => {
  const requests = [];
  const config = await fixture(t, async (req, res) => {
    let body = "";
    for await (const chunk of req) body += chunk;
    requests.push({ url: req.url, headers: req.headers, body });
    if (req.method === "GET") {
      res.writeHead(200, { "Content-Type": "application/json" }).end(JSON.stringify({
        data: [{ id: env.LULU_AI_MODEL, max_input_tokens: 12345, capabilities: { image_input: { supported: true } } }], has_more: false,
      }));
    } else {
      res.writeHead(200, { "Content-Type": "text/event-stream" });
      for (const event of events()) res.write(event);
      res.end();
    }
  });
  const db = openDB(":memory:");
  const app = createApp({ db, config, log: () => {} });
  await app.listen();
  t.after(async () => { await app.close(); db.close(); });
  const host = `127.0.0.1:${app.http.address().port}`;
  const list = await (await fetch(`http://${host}/ai/models`)).json();
  assert.deepEqual(list, { ok: true, models: [{ id: env.LULU_AI_MODEL, multimodal: true, contextLength: 12345 }] });
  async function connect(seat) {
    const ws = new WebSocket(`ws://${host}/ws?code=${pairCode}`);
    await once(ws, "open");
    ws.send(JSON.stringify({ t: "hello", nest: true, seat }));
    await next(ws, "nest");
    return ws;
  }
  const source = db.insert({ from: "lumei", kind: "text", ts: Date.now(), text: "一起去海边" });
  db.insert({ from: "lulu", kind: "text", ts: Date.now(), text: "不要发送其他聊天" });
  const a = await connect("lulu"), b = await connect("lumei");
  const deltas = [];
  a.on("message", raw => { const m = JSON.parse(raw); if (m.t === "ai.delta") deltas.push(m.text); });
  const ask = JSON.stringify({ t: "ask", clientId: "native-1", text: "几点出发", sourceId: source.id });
  const answer = next(a, "ai.done"), snapshot = next(b, "nest");
  const received = [];
  b.on("message", raw => { const m = JSON.parse(raw); if (m.t === "msg") received.push(m.msg); });
  a.send(ask);
  const { msg } = await answer;
  const { usage } = await snapshot;
  assert.deepEqual(deltas, ["傍晚", "去吧。"]);
  assert.equal(msg.text, deltas.join(""));
  assert.equal(msg.sourceId, source.id);
  assert.deepEqual(received[1], msg);
  assert.deepEqual(usage, { calls: 1, localCalls: 0, inputTokens: 19, outputTokens: 9, unmetered: 0, failures: 0 });
  a.send(ask);
  assert.deepEqual((await next(a, "ai.done")).msg, msg);
  assert.deepEqual(requests.map(r => r.url), ["/v1/models", "/v1/messages"]);
  for (const { headers } of requests) {
    assert.equal(headers["x-api-key"], env.LULU_AI_KEY);
    assert.ok(headers["anthropic-version"]);
    assert.equal(headers.authorization, undefined);
  }
  const payload = JSON.parse(requests[1].body);
  assert.equal(payload.model, env.LULU_AI_MODEL);
  assert.equal(payload.stream, true);
  assert.equal(payload.max_tokens, 800);
  assert.match(payload.system, /小橘/);
  assert.deepEqual(payload.messages.map(m => m.role), ["user"]);
  assert.match(payload.messages[0].content, /一起去海边/);
  assert.equal(requests[1].body.split("几点出发").length, 2);
  assert.doesNotMatch(requests[1].body, /不要发送其他聊天|test-only/);

  // 手动引用不进入普通问答；共同对话可以由另一位接着问。
  a.send(JSON.stringify({ t: "ask", clientId: "native-2", text: "适合什么时候出门？", conversation: true }));
  await next(a, "ai.done");
  b.send(JSON.stringify({ t: "ask", clientId: "native-3", text: "再晚一点呢？", conversation: true, history: ["伪造历史"] }));
  await next(b, "ai.done");
  assert.deepEqual(JSON.parse(requests.at(-1).body).messages, [
    { role: "user", content: "噜噜提问：适合什么时候出门？" },
    { role: "assistant", content: "傍晚去吧。" },
    { role: "user", content: "噜妹提问：再晚一点呢？" },
  ]);
});

test("截断、拒答、缺少终止帧和限流都不返回成品，也不自动重试", async t => {
  const replies = [events("max_tokens"), events("refusal"), events().slice(0, -1)];
  let attempts = 0;
  const { ai } = await fixture(t, (req, res) => {
    const result = replies[attempts++];
    if (!result) return res.writeHead(429).end("private details");
    res.writeHead(200, { "Content-Type": "text/event-stream" }).end(result.join(""));
  });
  const recorded = [];
  for (let i = 0; i < 4; i++) {
    await assert.rejects(streamChat({ ai, messages, onDelta: () => {}, onUsage: u => recorded.push(u) }), error => {
      const hint = anthropicError(error);
      assert.doesNotMatch(hint, /private details|test-only/);
      assert.match(hint, [/长度限制/, /未能回答/, /未完成/, /频繁/][i]);
      return true;
    });
  }
  assert.equal(attempts, 4);
  assert.deepEqual(recorded, [{ input: 19, output: 9 }, { input: 19, output: 9 }]);
});

test("用户取消会关闭在途 Messages 请求", async t => {
  const controller = new AbortController();
  const { ai } = await fixture(t, (req, res) => {
    res.writeHead(200, { "Content-Type": "text/event-stream" });
    res.write(events().slice(0, 6).join(""));
  });
  await assert.rejects(streamChat({ ai, messages, signal: controller.signal, onDelta: () => controller.abort() }));
  assert.equal(controller.signal.aborted, true);
});


test("鉴权失败只返回固定提示；超时会中止流，不重发", async t => {
  let calls = 0;
  const { ai } = await fixture(t, (req, res) => {
    if (++calls === 1) return res.writeHead(401).end("private details");
    res.writeHead(200, { "Content-Type": "text/event-stream" });
    res.write(events().slice(0, 6).join(""));
  });
  await assert.rejects(streamChat({ ai, messages, onDelta: () => {} }), error => {
    assert.equal(anthropicError(error), "模型鉴权失败，请检查服务器密钥和权限");
    return true;
  });
  await assert.rejects(streamChat({ ai: { ...ai, timeoutMs: 150 }, messages, onDelta: () => {} }));
  assert.equal(calls, 2);
});
