import { test } from "node:test";
import assert from "node:assert/strict";
import { randomBytes } from "node:crypto";
import { mkdtempSync, rmSync } from "node:fs";
import { join } from "node:path";
import { tmpdir } from "node:os";
import { openDB } from "../src/db.js";
import { createAssistant } from "../src/assistant.js";
import { createMemory, deviceHash, issueBinding } from "../src/memory.js";

const ai = { api: "chat", model: "mock", baseURL: "http://127.0.0.1:8789", apiKey: "test-only" };
const DAY = 86400000;
const lulu = deviceHash(randomBytes(32).toString("hex"));
const lumei = deviceHash(randomBytes(32).toString("hex"));
const item = { op: "create", id: "drink", title: "喝燕麦奶", subject: "lumei", kind: "preference" };

function fixture(t, config = ai) {
  const db = openDB(":memory:");
  t.after(() => db.close());
  const nest = createAssistant(db);
  let now = Date.now();
  const book = createMemory(db, nest.message, config, () => now);
  const ticket = seat => issueBinding(db, seat, now);
  assert.ok(book.bind("lulu", lulu, ticket("lulu")));
  assert.ok(book.bind("lumei", lumei, ticket("lumei")));
  const snapshot = () => book.snapshot("lulu", lulu);
  const card = () => snapshot().cards[0];
  function change(seat, op, extra = {}) {
    const { id, revision } = card();
    return book.change(seat, seat === "lulu" ? lulu : lumei, { op, id, revision, scope: snapshot().scope, ...extra });
  }
  return { db, nest, book, ticket, card, snapshot, change, advance: ms => { now += ms; book.tick(); } };
}

test("设备码按角色、一次有效、10 分钟失效；换机后旧凭据不能再确认", t => {
  const { book, ticket, advance } = fixture(t);
  const hash = deviceHash("c".repeat(64));
  const first = ticket("lulu");
  assert.equal(book.bind("lumei", hash, first), false);
  assert.equal(book.bind("lulu", lumei, first), false);
  advance(600000);
  assert.equal(book.bind("lulu", hash, first), false);
  const second = ticket("lulu");
  assert.ok(book.bind("lulu", hash, second));
  assert.equal(book.bind("lulu", lulu, second), false);
  for (const token of [null, lulu, lumei]) assert.ok(book.change("lulu", token, item));
  assert.equal(book.change("lulu", hash, item), undefined);
  assert.equal(book.snapshot("lulu", null).cards.length, 1);
});

test("跨月原话只保存 ID，不能代替本人确认；问答需两人另行授权，任一方可撤回", t => {
  const { db, book, change, snapshot, card } = fixture(t);
  const msg = db.insert({ kind: "text", from: "lulu", ts: Date.now() - 130 * DAY, text: "转述内容，不要给模型" });
  assert.equal(book.change("lulu", lulu, { ...item, sourceId: msg.id }), undefined);
  assert.equal(card().saidBy, "lulu");
  assert.equal(card().saidAt, msg.ts);
  assert.ok(change("lulu", "confirm"));
  assert.equal(change("lumei", "confirm"), undefined);
  assert.ok(change("lumei", "confirm", { revision: 1 }));
  const recall = () => book.recall("lulu", lulu, item.id, card().revision);
  assert.equal(recall(), null);
  assert.ok(change("lulu", "allow", { value: true, scope: "wrong" }));
  change("lulu", "allow", { value: true });
  assert.equal(recall(), null);
  change("lumei", "allow", { value: true });
  assert.deepEqual(recall(), { 关于: "噜妹", 类别: "偏好", 内容: "喝燕麦奶", 日期: undefined });
  assert.doesNotMatch(JSON.stringify(snapshot()), /转述内容|test-only|grants/);
  assert.equal(book.recall("lulu", lumei, item.id, card().revision), null);
  change("lulu", "allow", { value: false });
  assert.equal(recall(), null);
});

test("共同事实需双人确认，更正先停用，遗忘移除旧版本且不删聊天", t => {
  const { db, book, change, card } = fixture(t, {});
  const source = db.insert({ from: "lulu", kind: "text", ts: Date.now(), text: "海边" });
  book.change("lulu", lulu, { ...item, sourceId: source.id, subject: "both" });
  change("lulu", "confirm");
  assert.equal(card().status, "pending");
  assert.ok(change("lulu", "confirm"));
  change("lumei", "confirm");
  assert.equal(card().status, "confirmed");
  change("lulu", "correct", { subject: "lumei", kind: "preference", title: "改喝牛奶" });
  assert.equal(card().status, "pending");
  assert.deepEqual(card().confirmations, []);
  assert.equal(book.history(item.id, card().revision)[0].title, item.title);
  change("lumei", "reject");
  assert.equal(card().status, "paused");
  change("lulu", "forget");
  assert.equal(card(), undefined);
  assert.equal(db.raw.prepare("SELECT COUNT(*) n FROM memory_versions").get().n, 0);
  assert.equal(db.raw.prepare("SELECT card FROM memories").get().card, null);
  assert.equal(db.count(), 1);
  assert.ok(book.change("lulu", lulu, item));
});

test("未确认七天清理，偏好九十天复核，重要日期长期保留", t => {
  const { book, change, advance, card } = fixture(t);
  book.change("lulu", lulu, item);
  advance(7 * DAY);
  assert.equal(card(), undefined);
  book.change("lulu", lulu, { ...item, id: "p" });
  change("lumei", "confirm");
  advance(90 * DAY);
  assert.equal(card().status, "stale");
  change("lumei", "confirm");
  assert.equal(card().status, "confirmed");
  const date = { ...item, kind: "date", title: "纪念日", id: "d" };
  assert.ok(book.change("lulu", lulu, { ...date, date: "2025-02-29" }));
  book.change("lulu", lulu, { ...date, date: "2024-02-29" });
  change("lumei", "confirm");
  advance(730 * DAY);
  assert.equal(card().status, "confirmed");
});

test("明确敏感串、位置、AI 回答和伪造来源无法成为记忆", t => {
  const { db, book, card } = fixture(t);
  for (const title of ["验证码 123456", "银行密码", "31.12345,121.12345"]) assert.ok(book.change("lulu", lulu, { ...item, title }));
  for (const [from, kind, text] of [["lulu", "location", ""], ["ai", "text", "猜测"], ["lulu", "text", "验证码"]]) {
    const msg = db.insert({ from, kind, text, ts: Date.now() });
    assert.ok(book.change("lulu", lulu, { ...item, sourceId: msg.id }));
  }
  assert.ok(book.change("lulu", lulu, { ...item, sourceId: "99999" }));
  assert.equal(card(), undefined);
});

test("已有库重开保留设备、确认和记忆，切换模型后不沿用授权", t => {
  const dir = mkdtempSync(join(tmpdir(), "lulu-memory-"));
  t.after(() => rmSync(dir, { recursive: true }));
  const path = join(dir, "test.db");
  const db = openDB(path);
  const mem = createMemory(db, createAssistant(db).message, ai);
  mem.bind("lumei", lumei, issueBinding(db, "lumei"));
  mem.change("lumei", lumei, item);
  mem.change("lumei", lumei, { id: item.id, revision: 1, op: "confirm" });
  mem.change("lumei", lumei, { id: item.id, revision: 2, op: "allow", scope: mem.snapshot("lumei", lumei).scope, value: true });
  db.close();
  const reopened = openDB(path);
  t.after(() => reopened.close());
  const next = createMemory(reopened, createAssistant(reopened).message, { ...ai, model: "other" });
  const snapshot = next.snapshot("lumei", lumei);
  assert.equal(snapshot.bound, true);
  assert.equal(snapshot.cards[0].status, "confirmed");
  assert.deepEqual(snapshot.cards[0].allowed, []);
});
