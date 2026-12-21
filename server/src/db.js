// SQLite 存储（node:sqlite，Node 22.5+ 自带，不需要编译原生模块）。
// 两个人一对配对码。小窝在 assistant.js 里使用同一条连接增建表。

import { DatabaseSync } from "node:sqlite";
import { mkdirSync } from "node:fs";
import { dirname } from "node:path";

const SCHEMA = `
CREATE TABLE IF NOT EXISTS messages (
  id        INTEGER PRIMARY KEY AUTOINCREMENT,
  ts        INTEGER NOT NULL,
  seat      TEXT NOT NULL,          -- 谁发的：lulu / lumei / ai
  kind      TEXT NOT NULL,          -- text / sticker / heart / remind / ack
  payload   TEXT NOT NULL,          -- 解码后的消息 JSON（给客户端的形状）
  created_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS messages_ts ON messages (ts, id);
CREATE INDEX IF NOT EXISTS locations_by_seat ON messages (seat, id) WHERE kind = 'location';

CREATE TABLE IF NOT EXISTS settings (
  key   TEXT PRIMARY KEY,
  value TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS read_cursors (
  seat TEXT PRIMARY KEY,
  ts   INTEGER NOT NULL
);
`;

export function openDB(path) {
  if (path !== ":memory:") mkdirSync(dirname(path), { recursive: true });
  const db = new DatabaseSync(path);
  db.exec("PRAGMA journal_mode = WAL");
  db.exec("PRAGMA synchronous = NORMAL");
  db.exec(SCHEMA);

  const ins = db.prepare(
    "INSERT INTO messages (ts, seat, kind, payload, created_at) VALUES (?, ?, ?, ?, ?)",
  );
  const pageLatest = db.prepare(
    "SELECT * FROM messages ORDER BY ts DESC, id DESC LIMIT ?",
  );
  const pageBefore = db.prepare(
    "SELECT * FROM messages WHERE (ts < ?) OR (ts = ? AND id < ?) ORDER BY ts DESC, id DESC LIMIT ?",
  );
  const since = db.prepare(
    "SELECT * FROM messages WHERE (ts > ?) OR (ts = ? AND id > ?) ORDER BY ts, id LIMIT ?",
  );
  const latestLocation = db.prepare(
    "SELECT payload FROM messages WHERE seat = ? AND kind = 'location' ORDER BY id DESC LIMIT 1",
  );
  const getSet = db.prepare("SELECT value FROM settings WHERE key = ?");
  const putSet = db.prepare(
    "INSERT INTO settings (key, value) VALUES (?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value",
  );
  const allSet = db.prepare("SELECT key, value FROM settings");
  const getCursor = db.prepare("SELECT ts FROM read_cursors WHERE seat = ?");
  const putCursor = db.prepare(
    "INSERT INTO read_cursors (seat, ts) VALUES (?, ?) ON CONFLICT(seat) DO UPDATE SET ts = MAX(ts, excluded.ts)",
  );
  const countAll = db.prepare("SELECT COUNT(*) AS n FROM messages");

  const rowToMsg = (row) => ({ id: String(row.id), ...JSON.parse(row.payload), ts: row.ts });

  return {
    raw: db,

    /** 存一条消息，返回给客户端的样子（带 id 和 ts）。 */
    insert(msg) {
      const now = Date.now();
      const info = ins.run(msg.ts, msg.from, msg.kind, JSON.stringify(msg), now);
      return { ...msg, id: String(info.lastInsertRowid) };
    },

    /** 最新一页，返回时按时间正序。`before` = 上一页最旧一条的 {ts,id}。 */
    page({ limit = 50, before = null } = {}) {
      const n = Math.min(Math.max(Number(limit) || 50, 1), 200);
      const rows = before
        ? pageBefore.all(before.ts, before.ts, Number(before.id), n)
        : pageLatest.all(n);
      return rows.reverse().map(rowToMsg);
    },

    /** 从某个游标之后的消息（断线重连补收），最多 200 条。 */
    since(ts, id = 0, limit = 200) {
      return since.all(ts, ts, id, limit).map(rowToMsg);
    },

    latestLocation(seat) {
      const row = latestLocation.get(seat);
      return row ? JSON.parse(row.payload) : null;
    },

    getSetting(key, fallback = null) {
      const row = getSet.get(key);
      if (!row) return fallback;
      try { return JSON.parse(row.value); } catch { return fallback; }
    },
    setSetting(key, value) {
      putSet.run(key, JSON.stringify(value));
    },
    settings() {
      const out = {};
      for (const row of allSet.all()) {
        try { out[row.key] = JSON.parse(row.value); } catch { out[row.key] = row.value; }
      }
      return out;
    },

    readCursor(seat) { return getCursor.get(seat)?.ts ?? 0; },
    setReadCursor(seat, ts) { putCursor.run(seat, ts); },

    count() { return countAll.get().n; },
    close() { db.close(); },
  };
}
