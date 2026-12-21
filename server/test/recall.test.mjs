import { test } from "node:test";
import assert from "node:assert/strict";
import { openDB } from "../src/db.js";
import { createAssistant } from "../src/assistant.js";
import { createMemory, deviceHash, issueBinding } from "../src/memory.js";
import { analyze, candidate, sensitive } from "../src/recall.js";

const now = Date.parse("2026-01-08T12:00:00Z");
const ai = { api: "anthropic", model: "local-mock", baseURL: "http://127.0.0.1", apiKey: "not-real" };
const users = { lulu: deviceHash("a".repeat(64)), lumei: deviceHash("b".repeat(64)) };
const q = text => analyze(text, "lulu", "Asia/Shanghai", now);

function fixture(t) {
  const db = openDB(":memory:");
  t.after(() => db.close());
  const nest = createAssistant(db);
  const mem = createMemory(db, nest.message, ai, () => now);
  for (const [seat, hash] of Object.entries(users)) assert.ok(mem.bind(seat, hash, issueBinding(db, seat, now)));
  const book = () => mem.snapshot("lulu", users.lulu);
  const change = (seat, action) => mem.change(seat, users[seat], { scope: book().scope, ...action });
  const permit = (mode, seat = "lulu", value = true, since) => change(seat, { op: "consent", mode, value, since });
  const both = (mode, since) => { for (const seat of Object.keys(users)) assert.equal(permit(mode, seat, true, since), undefined); };
  const say = (text, from = "lumei", ts = now) => db.insert({ from, ts, text, kind: "text" });
  const ask = text => mem.lookup("lulu", users.lulu, q(text));
  return { db, mem, book, change, permit, both, say, ask };
}

test("直接呼叫小橘不干扰本地回忆的人物和关键词，普通提及保留", () => {
  const ask = "我之前说过想吃什么？";
  for (const call of ["小橘", "小橘，", "嘿，小橘！", "你好小橘 ", "＠小橘：", "@AI "]) {
    const query = q(call + ask);
    assert.equal(query.text, q(ask).text);
    assert.deepEqual(query.keywords, q(ask).keywords);
    assert.equal(query.subject, "lulu");
    assert.equal(query.local, true);
  }
  assert.equal(q("小橘子好吃吗").text, "小橘子好吃吗");
});

test("提取只接受明确的偏好、愿望、日期和经历，排除临时、转述、敏感及非文字", () => {
  const extract = text => candidate({ from: "lulu", kind: "text", text });
  assert.equal(extract("我不喜欢吃辣").kind, "preference");
  assert.equal(extract("下次想试试低糖桂花糕").kind, "wish");
  assert.equal(extract("我们的纪念日是2024年2月29日").date, "2024-02-29");
  assert.equal(extract("我们第一次去了海边").kind, "event");
  for (const text of ["听说噜妹喜欢花", "我喜欢喝茶吗？", "我今天只喝水", "我想去医院", "我想买药", "喜欢的密码", "我喜欢转账", "我生日是2025-02-29", "我想去 32.123456,120.123456"]) assert.equal(extract(text), null);
  assert.equal(candidate({ from: "ai", kind: "text", text: "我想去北京" }), null);
  assert.equal(candidate({ from: "lulu", kind: "location", text: "我想去北京" }), null);
  assert.equal(sensitive("验证码 １２３４５６"), true);
});

test("双方同意后仅整理新消息，撤回清理未确认的自动建议，不动手动和已确认记录", t => {
  const { mem, book, change, permit, say } = fixture(t);
  const post = msg => mem.extract("lumei", users.lumei, msg);
  const old = say("我喜欢燕麦奶");
  assert.equal(post(old), false);
  assert.equal(permit("extract"), undefined);
  assert.equal(post(say("我喜欢花")), false);
  assert.ok(permit("extract", "lumei", true, 0));
  permit("extract", "lumei");
  assert.equal(post(old), false);
  const current = say("我喜欢燕麦奶");
  assert.ok(post(current));
  assert.equal(post(current), false);
  assert.equal(post(say("我喜欢燕麦奶。")), false);
  const first = book().cards[0];
  assert.equal(first.status, "pending");
  assert.equal(first.sourceId, current.id);
  assert.ok(change("lulu", { id: first.id, revision: 1, op: "confirm" }));
  change("lumei", { id: first.id, revision: 1, op: "confirm" });
  assert.ok(post(say("下次想吃桂花糕")));
  change("lulu", { id: "manual", op: "create", kind: "fact", title: "手动", subject: "both" });
  permit("extract", "lulu", false);
  assert.deepEqual(book().cards.map(c => c.title), ["手动", "我喜欢燕麦奶"]);
  assert.equal(post(say("我喜欢芒果")), false);
});

test("跨年按当地自然月、说话人和双方范围交集找原话；短词和更早证据不被新消息淹没", t => {
  const { mem, db, permit, say, ask } = fixture(t);
  const start = Date.parse("2025-11-30T16:00:00Z");
  const hit = say("我想吃桂花糕", "lumei", start);
  say("我想吃面", "lulu", start + 1);
  say("我想吃苹果，验证码 123456", "lumei", start + 2);
  say("我想吃包子", "lumei", Date.parse("2025-12-31T16:00:00Z"));
  say("我想吃蛋糕", "ai", start + 3);
  db.insert({ kind: "text", from: "lumei", text: "我想吃葡萄", ts: start + 4, unverified: true });
  for (let i = 0; i < 10000; i++) say("别的话题", "lumei", start + i + 5);
  const question = "噜妹上个月说想吃什么？";
  permit("history", "lulu", true, start - 1);
  assert.equal(ask(question).sources.length, 0);
  permit("history", "lumei", true, start + 1);
  assert.equal(ask(question).sources.length, 0);
  permit("history", "lumei", true, start);
  assert.deepEqual(ask(question).sources, [hit.id]);
  assert.deepEqual(ask("上次噜妹说的桂花").sources, [hit.id]);
  assert.deepEqual(ask("上次噜妹说的那个糕叫什么？").sources, [hit.id]);
  assert.deepEqual(ask("噜妹上个月提过抹茶蛋糕吗？").sources, []);
  assert.equal(mem.lookup("lulu", users.lumei, q(question)), null);
  permit("history", "lulu", false);
  assert.equal(ask(question).sources.length, 0);
  const march = analyze("上个月聊过什么", "lulu", "America/New_York", Date.parse("2026-04-10"));
  assert.equal(march.end - march.start, 31 * 86400000 - 3600000);
});

test("陪伴型不能回溯、冒用授权或沿用旧模型授权，后台调用额度跨重启保留", t => {
  const { db, mem, change, permit, both, say } = fixture(t);
  const online = new Map(Object.entries(users).map(([seat, device]) => [seat, { device }]));
  const old = say("昨天的聊天");
  assert.ok(change("lulu", { op: "consent", mode: "companion", scope: "wrong", value: true }));
  assert.ok(permit("companion", "lulu", true, 0));
  both("companion");
  assert.equal(mem.companion(online, [old]), false);
  const msg = say("今天的新聊天");
  assert.ok(mem.companion(online, [msg]));
  const nest = createAssistant(db);
  for (let i = 0; i < 6; i++) assert.ok(nest.beginCompanion(`call-${i}`, "fake", now));
  assert.equal(createAssistant(db).beginCompanion("later", "fake", now + 1000), false);
  assert.ok(nest.beginCompanion("later", "fake", now + 86400001));
  const next = createMemory(db, nest.message, { ...ai, model: "other" }, () => now);
  assert.equal(next.companion(online, [msg]), false);
});

test("近期聊天独立双授权，不回溯，不带入记忆来源、问答、敏感或未绑定消息，切换模型清空授权", t => {
  const { db, mem, change, permit, both, say } = fixture(t);
  const recent = () => mem.recent("lulu", users.lulu);
  both("history", 0); both("context");
  assert.equal(recent(), null);
  assert.ok(change("lulu", { op: "consent", mode: "recent", scope: "wrong", value: true }));
  assert.ok(permit("recent", "lulu", true, 0));
  permit("recent");
  say("单方开启期间");
  assert.equal(recent(), null);
  permit("recent", "lumei");
  assert.equal(mem.recent("lulu", null), null);
  say("我想去海边");
  say("验证码 123456");
  say("小橘的回复", "ai");
  db.insert({ from: "lulu", kind: "text", ts: now, text: "旧端", unverified: true });
  db.insert({ from: "lulu", kind: "location", ts: now, text: "位置" });
  const source = say("分享的记忆");
  change("lulu", { op: "create", id: "private", sourceId: source.id, kind: "fact", subject: "both", title: source.text });
  say("那周末去吧", "lulu");
  assert.deepEqual(recent(), [{ 说话人: "噜妹", 原话: "我想去海边" }, { 说话人: "噜噜", 原话: "那周末去吧" }]);
  for (let i = 0; i < 60; i++) say(`聊天${i}`);
  assert.equal(recent().length, 50);
  assert.equal(recent()[0].原话, "聊天10");
  for (let i = 0; i < 5; i++) say("喵".repeat(500));
  assert.ok(Buffer.byteLength(JSON.stringify(recent())) <= 6000);
  const next = createMemory(db, createAssistant(db).message, { ...ai, model: "other" }, () => now);
  assert.equal(next.recent("lulu", users.lulu), null);
});

test("拒绝和遗忘的来源不再进入智能回忆；重新同意不会复活", t => {
  const { mem, both, say, ask, change, book } = fixture(t);
  both("history"); both("extract");
  for (const op of ["reject", "forget"]) {
    const msg = say("我想去海边");
    mem.extract("lumei", users.lumei, msg);
    const { id, revision } = book().cards[0];
    assert.equal(change("lumei", { id, revision, op }), undefined);
    assert.equal(mem.extract("lumei", users.lumei, msg), false);
    assert.equal(ask("噜妹上次想去哪？").sources.length, 0);
  }
});

test("自动上下文只取相关、当前、单条双授权记忆；总量封顶、撤权后立即失效", t => {
  const { change, permit, both, mem, ask } = fixture(t);
  const select = text => mem.suggestions("lulu", users.lulu, q(text));
  for (let i = 0; i < 8; i++) {
    const id = `drink-${i}`;
    const subject = i === 1 ? "lulu" : "lumei";
    const title = i === 0 ? "喜欢旅行" : i === 1 ? "只喝美式" : i === 2 ? "咖啡".repeat(150) : `喜欢燕麦拿铁${i}`;
    change("lulu", { id, op: "create", subject, title, kind: "preference" });
    change(subject, { id, revision: 1, op: "confirm" });
    change("lulu", { id, revision: 2, op: "allow", value: true });
    if (i !== 7) change("lumei", { id, revision: 3, op: "allow", value: true });
  }
  const prompt = "给噜妹推荐一杯咖啡";
  assert.equal(select(prompt), null);
  permit("context");
  assert.equal(select(prompt), null);
  both("context");
  assert.equal(select("今天天气如何"), null);
  const picked = select(prompt);
  assert.equal(picked.chosen.length, 3);
  const text = JSON.stringify(picked.resolve());
  assert.ok(Buffer.byteLength(text) <= 600);
  assert.doesNotMatch(text, /旅行|美式|拿铁7/);
  assert.match(ask("噜妹喜欢喝什么？").text, /拿铁/);
  permit("context", "lumei", false);
  assert.equal(picked.resolve(), null);
});
