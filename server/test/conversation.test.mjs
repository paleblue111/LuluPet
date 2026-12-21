import { test } from "node:test";
import assert from "node:assert/strict";
import { createConversation } from "../src/conversation.js";
import { buildMessages, streamChat } from "../src/ai.js";

test("短期窗口只保留最近 10 轮完整问答，按时间和字节裁剪，跳过敏感答复", () => {
  let now = 0;
  const chat = createConversation(() => now);
  const start = question => chat.start({ seat: "lulu", question });
  for (let i = 0; i < 12; i++) start(`问题${i}`).finish(`回答${i}`);
  start("未完成");
  start("敏感").finish("验证码 123456");
  const { history } = start("追问");
  assert.equal(history.length, 20);
  assert.equal(history[0].content, "噜噜提问：问题2");
  assert.equal(history.at(-1).content, "回答11");
  now += 30 * 60_000;
  assert.deepEqual(start("过期").history, []);
  for (let i = 0; i < 8; i++) start(`计划${i}`).finish("景".repeat(1000));
  const recent = start("继续").history;
  assert.equal(recent.length, 6);
  assert.equal(recent.at(-2).content, "噜噜提问：计划7");
  chat.clear();
  assert.deepEqual(start("重开").history, []);
});

test("追问继承资料限制；未授权、过期或撤权后不会间接复述", () => {
  let now = 1;
  const chat = createConversation(() => now);
  const start = options => chat.start({ seat: "lulu", question: "推荐", smart: true, recent: true, ...options });
  start({ memoryExpires: 100 }).finish("记忆内容");
  start().finish("复述记忆");
  assert.equal(start().history.length, 4);
  assert.deepEqual(start({ smart: false }).history, []);
  const pending = start();
  now = 100;
  assert.equal(pending.valid(), false);
  assert.deepEqual(start().history, []);
  start({ usedChat: true }).finish("近期聊天");
  start().finish("间接复述");
  assert.deepEqual(start({ recent: false }).history, []);
  const late = start();
  chat.revoke();
  assert.equal(late.valid(), false);
  late.finish("迟到的回答");
  assert.deepEqual(start().history, []);
});

test("Responses 按 user/assistant 交替发送，追问仅一次，不请求服务商存储", async () => {
  const chat = createConversation();
  chat.start({ seat: "lulu", question: "推荐餐厅" }).finish("一、面馆；二、茶楼");
  const { history } = chat.start({ seat: "lumei", question: "第二家呢？" });
  const messages = buildMessages({ history, question: "第二家呢？", systemPrompt: "测试", askerName: "噜妹" });
  await streamChat({ ai: { api: "responses", apiKey: "fake", baseURL: "http://localhost", timeoutMs: 1000, model: "test" },
    messages, onDelta() {}, fetchImpl: async (_, { body }) => {
      const request = JSON.parse(body);
      assert.equal(request.store, false);
      assert.deepEqual(request.input.map(m => m.role), ["system", "user", "assistant", "user"]);
      assert.equal(request.input[2].content, "一、面馆；二、茶楼");
      assert.equal(body.split("第二家呢？").length, 2);
      return new Response('data: {"type":"response.output_text.delta","delta":"茶楼"}\n\ndata: {"type":"response.completed"}\n\n');
    } });
});
