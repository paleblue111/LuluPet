import { test } from "node:test";
import assert from "node:assert/strict";
import { openDB } from "../src/db.js";
import { createAssistant } from "../src/assistant.js";
import { streamChat } from "../src/ai.js";

test("无模型也能共同记事；提醒按座位确认、只触发一次，删除后重放无效", t => {
  const db = openDB(":memory:");
  t.after(() => db.close());
  const nest = createAssistant(db);
  const remindAt = Date.now() + 60000;
  const item = { id: "walk", kind: "task", title: "散步", op: "create", remindAt };
  const point = db.insert({ kind: "location", from: "lulu", ts: Date.now() });
  assert.ok(nest.change("lulu", { ...item, sourceId: point.id }));
  assert.ok(nest.change("lulu", { ...item, remindAt: 1 }));
  assert.equal(nest.change("lulu", item), undefined);
  assert.equal(nest.snapshot().items[0].joined, false);
  const join = { id: item.id, op: "join", revision: 1, value: true };
  assert.ok(nest.change("lulu", join));
  assert.equal(nest.change("lumei", join), undefined);
  assert.ok(nest.change("lulu", { ...item, revision: 2, op: "edit", remindAt: remindAt + 1000 }));
  assert.equal(nest.tick(remindAt - 1), false);
  assert.equal(nest.tick(remindAt), true);
  const restarted = createAssistant(db);
  assert.equal(restarted.tick(remindAt + 1), false);
  assert.equal(restarted.snapshot().items[0].fired, true);
  for (const seat of ["lulu", "lulu", "lumei"]) restarted.change(seat, { ...join, revision: 2, op: "seen" });
  assert.equal(restarted.snapshot().items[0].seen, 3);
  restarted.change("lulu", { ...join, revision: 2, op: "delete" });
  assert.ok(restarted.change("lulu", item));
  assert.deepEqual(restarted.snapshot().items, []);
  assert.equal(restarted.snapshot().usage.calls, 0);
});

test("Responses 统计实际用量，残缺的流和含供应商错误信息的响应不能当作答案", async () => {
  let usage;
  const request = response => streamChat({
    ai: { api: "responses", apiKey: "fake", baseURL: "http://localhost", timeoutMs: 1000, model: "fake" },
    messages: [], onDelta: () => {}, onUsage: u => { usage = u; }, fetchImpl: async () => response,
  });
  const delta = 'data: {"type":"response.output_text.delta","delta":"好"}\r\n\r\n';
  await assert.rejects(request(new Response(delta)), /未完成/);
  await assert.rejects(request(new Response("secret", { status: 403 })), { message: "模型接口失败 (HTTP 403)" });
  assert.equal(await request(new Response(delta + 'data: {"type":"response.completed","response":{"usage":{"input_tokens":15,"output_tokens":1}}}\r\n\r\n')), "好");
  assert.deepEqual(usage, { input: 15, output: 1 });
});
