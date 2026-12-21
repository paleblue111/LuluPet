// 真实双端 WebSocket 和本机模型替身；加速停顿，不访问外部服务。
import { test } from "node:test";
import assert from "node:assert/strict";
import { createServer } from "node:http";
import { once } from "node:events";
import { setTimeout as wait } from "node:timers/promises";
import { WebSocket } from "ws";
import { openDB } from "../src/db.js";
import { generatePairCode } from "../src/config.js";
import { createApp } from "../src/server.js";
import { issueBinding } from "../src/memory.js";
import { candidate } from "../src/companion.js";

const delay = 30;
async function until(check) {
  for (let i = 0; i < 300; i++) {
    if (check()) return;
    await wait(5);
  }
  assert.fail(`未等到 ${check}`);
}

async function fixture(t) {
  const requests = [], replies = [];
  const upstream = createServer(async (req, res) => {
    let body = "";
    for await (const chunk of req) body += chunk;
    requests.push(JSON.parse(body));
    const text = await (replies.shift() ?? '{"action":"silent"}');
    res.writeHead(200, { "Content-Type": "text/event-stream" });
    res.end(`data: ${JSON.stringify({ choices: [{ delta: { content: text } }], usage: { prompt_tokens: 15, completion_tokens: 6 } })}\n\ndata: [DONE]\n\n`);
  });
  upstream.listen(0, "127.0.0.1");
  await once(upstream, "listening");
  const pairCode = generatePairCode();
  const db = openDB(":memory:");
  const ai = { api: "chat", model: "fake", baseURL: `http://127.0.0.1:${upstream.address().port}`, apiKey: "test", timeoutMs: 3000 };
  let now = Date.now();
  const offsetMinutes = (12 - new Date(now).getUTCHours()) * 60;
  const app = createApp({ db, config: { ai, port: 0, host: "127.0.0.1", pairCode }, log: () => {},
    companionTiming: { now: () => now, delayMs: delay } });
  await app.listen();
  t.after(async () => { await app.close(); db.close(); upstream.closeAllConnections(); upstream.close(); });
  async function connect(seat, digit) {
    const ws = new WebSocket(`ws://127.0.0.1:${app.http.address().port}/ws?code=${pairCode}`);
    await once(ws, "open");
    const frames = [];
    ws.on("message", raw => frames.push(JSON.parse(raw)));
    function send(data) { ws.send(JSON.stringify(data)); }
    async function exchange(data, type) {
      const start = frames.length;
      send(data);
      const result = () => frames.slice(start).find(m => m.t === type);
      await until(result);
      return result();
    }
    await exchange({ t: "hello", seat, nest: true, offsetMinutes }, "ready");
    const { scope, companion } = await exchange({ t: "memory.open", device: digit.repeat(64) }, "memory");
    assert.equal(companion, true);
    await exchange({ t: "memory.bind", code: issueBinding(db, seat) }, "memory");
    return { ws, send, exchange,
      change: action => exchange({ t: "memory.change", scope, ...action }, "memory"),
      consent: (value = true, mode = "companion") => exchange({ t: "memory.change", op: "consent", mode, scope, value }, "memory"),
      say: text => exchange({ t: "send", msg: { kind: "text", text } }, "ack"),
      answers: () => frames.filter(m => m.t === "msg" && m.msg.from === "ai").map(m => m.msg),
    };
  }
  const a = await connect("lulu", "a"), b = await connect("lumei", "b");
  async function discuss() { await a.say("周末想出去玩"); await b.say("还没想好去哪呢"); }
  return { a, b, discuss, db, requests, replies, advance: ms => { now += ms; } };
}

test("无机会、已解决、亲密、争执、敏感和同一人自言自语不触发", () => {
  const pair = (a, b) => [{ from: "lulu", text: a }, { from: "lumei", text: b }];
  for (const text of ["我爱你", "别插话", "吵架了", "验证码 123456", "我在医院"]) {
    assert.equal(candidate(pair(text, "不知道怎么办")), null);
  }
  assert.equal(candidate(pair("不知道怎么办", "已经解决了")), null);
  assert.equal(candidate(pair("早", "早呀")), null);
  assert.equal(candidate([{ from: "lulu", text: "吃什么" }]), null);
  assert.equal(candidate(pair("那就周六下午吧", "好！")), "plan");
});

test("双方独立授权、等输入结束合并一段话、五分钟接话、限额和双端投递", async t => {
  const { a, b, requests, replies, discuss, db, advance } = await fixture(t);
  await a.consent(true, "recent"); await b.consent(true, "recent");
  await a.consent();
  await a.say("未共同授权的早期内容"); await b.say("不知道怎么办");
  await wait(delay * 2);
  assert.equal(requests.length, 0);
  await b.consent();
  replies.push('{"action":"say","text":"周末要不要去猫咖？"}', '{"action":"sticker","id":"happy"}', '{"action":"say","text":"要放进共同清单吗？"}');
  a.send({ t: "typing", on: true });
  await discuss();
  await b.say("我也不知道去哪");
  await wait(delay * 2);
  assert.equal(requests.length, 0);
  a.send({ t: "typing", on: false });
  await until(() => a.answers().length === 1 && b.answers().length === 1);
  assert.deepEqual(a.answers(), b.answers());
  assert.equal(a.answers()[0].text, "周末要不要去猫咖？");
  assert.equal(requests.length, 1);
  assert.doesNotMatch(JSON.stringify(requests), /未共同授权/);
  assert.equal(JSON.parse(requests[0].messages[1].content).聊天.length, 3);
  await b.say("诶！你居然还记得");
  await until(() => a.answers().length === 2);
  assert.equal(a.answers()[1].stickerId, "happy");
  assert.match(requests[1].messages[1].content, /周末要不要去猫咖/);
  await a.say("那就周六下午吧"); await b.say("好！");
  await until(() => b.answers().length === 3);
  assert.equal(db.raw.prepare("SELECT count(*) n FROM assistant_items").get().n, 0);
  await b.say("你推荐什么？"); await wait(delay * 2);
  advance(6 * 60_000);
  await discuss(); await wait(delay * 2);
  assert.equal(requests.length, 3);
  assert.equal(db.raw.prepare("SELECT SUM(input_tokens) n FROM assistant_runs WHERE seat='ai'").get().n, 45);
});

test("点名追问能接上刚才的主动发言，不携带原始聊天，撤权后不再复述", async t => {
  const { a, b, discuss, requests, replies } = await fixture(t);
  await a.consent(); await b.consent();
  replies.push('{"action":"say","text":"要不要去猫咖？"}', "猫咖可以喝茶", "新话题");
  await discuss();
  await until(() => a.answers().length === 1);
  await a.exchange({ t: "ask", clientId: "follow", text: "小橘你说的那家呢？", conversation: true }, "ai.done");
  assert.match(requests[1].messages.at(-1).content, /猫咖/);
  assert.doesNotMatch(requests[1].messages.at(-1).content, /周末想出去玩/);
  await b.consent(false);
  await a.exchange({ t: "ask", clientId: "next", text: "小橘你好", conversation: true }, "ai.done");
  assert.doesNotMatch(JSON.stringify(requests[2]), /猫咖/);
});

test("陪伴建议仅带入额外授权的相关记忆，暂停记忆后不再借接话复述", async t => {
  const { a, b, discuss, requests, replies } = await fixture(t);
  for (const user of [a, b]) {
    await user.consent();
    await user.consent(true, "context");
  }
  const id = "sea";
  await a.change({ op: "create", id, subject: "both", kind: "wish", title: "想去海边" });
  await a.change({ op: "confirm", id, revision: 1 });
  await b.change({ op: "confirm", id, revision: 2 });
  await a.change({ op: "allow", id, revision: 3, value: true });
  await b.change({ op: "allow", id, revision: 4, value: true });
  await a.change({ op: "create", id: "private", subject: "lulu", kind: "wish", title: "想去看极光" });
  await a.change({ op: "confirm", id: "private", revision: 1 });
  replies.push('{"action":"say","text":"要不要去海边走走？"}');
  await discuss();
  await until(() => a.answers().length === 1);
  assert.match(requests[0].messages[1].content, /想去海边/);
  assert.doesNotMatch(requests[0].messages[1].content, /极光/);
  assert.equal(a.answers()[0].ai.memoryCount, 1);
  await a.change({ op: "pause", id, revision: 5 });
  await b.say("你居然记得"); await wait(delay * 2);
  assert.equal(requests.length, 1);
});

test("情绪回应只发本地表情；没人接话不追问，夜间不介入", async t => {
  const { a, b, requests, advance } = await fixture(t);
  await a.consent(); await b.consent();
  advance(-10 * 3600000);
  await a.say("今天上班好累"); await b.say("辛苦宝宝了"); await wait(delay * 2);
  assert.equal(b.answers().length, 0);
  advance(10 * 3600000);
  await a.say("今天上班好累"); await b.say("辛苦宝宝了");
  await until(() => b.answers().length === 1);
  assert.equal(b.answers()[0].kind, "sticker");
  assert.equal(b.answers()[0].stickerId, "hug");
  await a.say("好呀"); await wait(delay * 2);
  assert.equal(b.answers().length, 1);
  assert.equal(requests.length, 0);
});

for (const stop of ["撤权", "新消息", "主动提问", "掉线", "关闭小橘"]) {
  test(`${stop}中断在途陪伴，不发送迟到的模型结果`, async t => {
    const { a, b, requests, replies, discuss, db } = await fixture(t);
    await a.consent(); await b.consent();
    let release;
    replies.push(new Promise(resolve => { release = resolve; }), "直接回答");
    await discuss();
    await until(() => requests.length === 1);
    if (stop === "撤权") await b.consent(false);
    if (stop === "新消息") await a.say("自己搞定了");
    if (stop === "主动提问") await a.exchange({ t: "ask", clientId: "ask", text: "小橘", conversation: true }, "ai.done");
    if (stop === "掉线") { b.ws.close(); await once(b.ws, "close"); }
    if (stop === "关闭小橘") await b.exchange({ t: "settings", settings: { aiEnabled: false } }, "settings");
    release('{"action":"say","text":"过时建议"}');
    await wait(delay * 2);
    assert.equal(db.raw.prepare("SELECT answer_id FROM assistant_runs WHERE seat='ai'").get().answer_id, null);
    assert.doesNotMatch(JSON.stringify(a.answers()), /过时建议/);
  });
}

test("明确提问后可接话；无关闲聊、模型沉默、越权动作或未知表情均不发送", async t => {
  const { a, b, requests, replies } = await fixture(t);
  await a.consent(); await b.consent();
  replies.push("推荐面馆和茶楼", '{"action":"silent"}', '{"action":"sticker","id":"not-found"}', '{"action":"create","text":"已创建提醒"}', '{"action":"say","text":"第二家是茶楼"}');
  await a.exchange({ t: "ask", clientId: "direct", text: "小橘，推荐两家餐厅", conversation: true }, "ai.done");
  await a.say("刚刚下班"); await wait(delay * 2);
  assert.equal(requests.length, 1);
  for (let i = 0; i < 4; i++) {
    await a.say("第二家怎么样？");
    await until(() => requests.length === i + 2);
    await wait(delay);
  }
  assert.match(requests[1].messages[1].content, /推荐面馆和茶楼/);
  assert.deepEqual(a.answers().map(m => m.text), ["第二家是茶楼"]);
});
