// 共享配对码只允许查看。独立绑定凭据用于确认、纠正和授权，不划分私人内容。
import { candidate, categories, sensitive, rankCards, localAnswer } from "./recall.js";
import { createHash, randomUUID } from "node:crypto";
import { generatePairCode, CODE_RE } from "./config.js";
import { SEATS, SEAT_NAMES } from "./protocol.js";
import { MAX_TEXT } from "../../functions/vendor/wire.js";

const DAY = 86400000;
const digest = value => createHash("sha256").update(value).digest("hex");
const subjects = { ...SEAT_NAMES, both: "两个人" };
const modes = ["extract", "history", "context", "recent", "companion"];
const schema = `
CREATE TABLE IF NOT EXISTS memory_devices (
  seat TEXT PRIMARY KEY, device TEXT UNIQUE, ticket TEXT, deadline INTEGER
);
CREATE TABLE IF NOT EXISTS memory_consents (
  seat TEXT NOT NULL, mode TEXT NOT NULL, since INTEGER NOT NULL, after_id INTEGER NOT NULL,
  PRIMARY KEY(seat, mode)
);
CREATE TABLE IF NOT EXISTS memory_exclusions (source_id INTEGER PRIMARY KEY);
CREATE TABLE IF NOT EXISTS memories (
  id TEXT PRIMARY KEY, revision INTEGER NOT NULL, card TEXT, deadline INTEGER
);
CREATE INDEX IF NOT EXISTS memories_due ON memories(deadline) WHERE deadline IS NOT NULL;
CREATE TABLE IF NOT EXISTS memory_versions (
  id TEXT NOT NULL, revision INTEGER NOT NULL, card TEXT NOT NULL, ended INTEGER NOT NULL,
  PRIMARY KEY(id, revision)
);
`;

// 只由服务器本机命令签发。尚未兑换时不会挤掉当前设备。
export function issueBinding(db, seat, now = Date.now()) {
  if (!SEATS.includes(seat)) throw new Error("座位必须为 lulu 或 lumei");
  db.raw.exec(schema);
  const code = generatePairCode();
  db.raw.prepare(`INSERT INTO memory_devices(seat,ticket,deadline) VALUES(?,?,?)
    ON CONFLICT(seat) DO UPDATE SET ticket=excluded.ticket,deadline=excluded.deadline`)
    .run(seat, digest(code), now + 10 * 60000);
  return code;
}

export function deviceHash(secret) {
  return typeof secret === "string" && /^[a-f0-9]{64}$/.test(secret) ? digest(secret) : null;
}

export function createMemory(db, message, ai, clock = Date.now) {
  const sql = db.raw;
  sql.exec(schema);
  const consents = sql.prepare("SELECT * FROM memory_consents ORDER BY seat,mode");
  const exclude = sql.prepare("INSERT OR IGNORE INTO memory_exclusions VALUES (?)");
  const device = sql.prepare("SELECT device FROM memory_devices WHERE seat=?");
  const read = sql.prepare("SELECT * FROM memories WHERE id=?");
  const list = sql.prepare("SELECT * FROM memories WHERE card IS NOT NULL ORDER BY rowid DESC");
  const due = sql.prepare("SELECT id FROM memories WHERE deadline<=?");
  const write = sql.prepare(`INSERT INTO memories(id,revision,card,deadline) VALUES(?,?,?,?)
    ON CONFLICT(id) DO UPDATE SET revision=excluded.revision,card=excluded.card,deadline=excluded.deadline`);
  const provider = ai?.apiKey && ai.model && URL.canParse(ai.baseURL)
    ? `${new URL(ai.baseURL).origin} · ${ai.api} · ${ai.model}` : null;
  const scope = digest(JSON.stringify([ai?.api, ai?.baseURL, ai?.model]));

  // 曾切换过模型再切回来，也不能恢复旧的授权。
  if (db.getSetting("memoryScope") !== scope) {
    sql.exec(`UPDATE memories SET card=json_set(card,'$.grants',json('{}')), revision=revision+1
      WHERE card IS NOT NULL AND json_extract(card,'$.grants') <> '{}'`);
    sql.exec("DELETE FROM memory_consents WHERE mode IN ('context','recent','companion')");
    db.setSetting("memoryScope", scope);
  }

  function bound(seat, hash) { return !!hash && device.get(seat)?.device === hash; }
  function bind(seat, hash, code) {
    if (!hash || typeof code !== "string" || !CODE_RE.test(code)) return false;
    const updated = sql.prepare(`UPDATE OR IGNORE memory_devices SET device=?,ticket=NULL,deadline=NULL
      WHERE seat=? AND ticket=? AND deadline>?`).run(hash, seat, digest(code), clock()).changes;
    if (updated) {
      sql.prepare("DELETE FROM memory_consents WHERE seat=?").run(seat);
      clearSuggestions();
      const path = `$.grants.${seat}`;
      sql.prepare(`UPDATE memories SET card=json_remove(card,?), revision=revision+1
        WHERE json_extract(card,?) IS NOT NULL`).run(path, path);
    }
    return updated === 1;
  }

  function save(id, revision, card) {
    const deadline = card?.status === "pending" ? card.createdAt + 7 * DAY
      : card?.status === "confirmed" && card.kind === "preference" ? card.verifiedAt + 90 * DAY : null;
    write.run(id, revision, card ? JSON.stringify(card) : null, deadline);
  }

  function present(row) {
    const { grants, ...card } = JSON.parse(row.card);
    const allowed = SEATS.filter(seat => {
      const hash = device.get(seat)?.device;
      return hash && grants[seat] === digest(scope + hash);
    });
    return { ...card, id: row.id, revision: row.revision, allowed, deadline: row.deadline };
  }

  function pause(card, status = "paused") {
    return { ...card, status, confirmations: [], grants: {} };
  }

  // 更正未获确认时，旧版本仍暂停，不能悄悄恢复为可引用的事实。
  function discard(row) {
    const last = sql.prepare("SELECT card FROM memory_versions WHERE id=? ORDER BY revision DESC LIMIT 1").get(row.id);
    save(row.id, row.revision + 1, last ? pause(JSON.parse(last.card)) : null);
  }

  function tick() {
    const rows = due.all(clock());
    for (const { id } of rows) {
      const row = read.get(id);
      const card = JSON.parse(row.card);
      if (card.sourceId) exclude.run(+card.sourceId);
      if (card.status === "pending") discard(row);
      else save(id, row.revision + 1, pause(card, "stale"));
    }
    return rows.length > 0;
  }

  function change(seat, hash, m) {
    if (!bound(seat, hash)) return "请先绑定当前角色的设备";
    const { id, op, revision } = m;
    if (op === "consent") return consent(seat, m);
    if (typeof id !== "string" || !/^[\w-]{1,80}$/.test(id)) return "记忆编号不正确";
    const row = read.get(id);
    if (op === "create") {
      if (row) return "记忆已处理，请刷新后查看";
      if (sql.prepare("SELECT count(*) AS n FROM memories WHERE card IS NOT NULL").get().n >= 500) return "请先整理已有记忆";
    } else if (!row?.card || revision !== row.revision) return "记忆已更新或删除，请重新查看";
    let card = row ? JSON.parse(row.card) : null;
    const now = clock();
    const oldSource = card?.sourceId;
    switch (op) {
      case "create":
      case "correct": {
        const title = typeof m.title === "string" ? m.title.trim() : "";
        if (!title || title.length > MAX_TEXT || sensitive(title)) return "内容为空、过长或可能含敏感信息";
        if (![...SEATS, "both"].includes(m.subject) || !Object.keys(categories).includes(m.kind)) return "请选择对象和类别";
        const source = m.sourceId == null ? null : message(m.sourceId);
        if (m.sourceId != null && (source?.kind !== "text" || !SEATS.includes(source.from) || sensitive(source.text))) return "不能用这条消息作为来源";
        if (m.kind === "date" && (typeof m.date !== "string" || !/^\d{4}-\d{2}-\d{2}$/.test(m.date)
            || !Number.isFinite(Date.parse(m.date)) || new Date(m.date).toISOString().slice(0, 10) !== m.date)) return "请输入有效日期";
        if (card?.verifiedAt && card.status !== "pending") {
          const archived = JSON.stringify({ ...card, grants: {} });
          sql.prepare("INSERT INTO memory_versions VALUES(?,?,?,?)").run(id, revision, archived, now);
        }
        card = { subject: m.subject, kind: m.kind, title, date: m.kind === "date" ? m.date : undefined,
          author: seat, createdAt: now, sourceId: source?.id, saidBy: source?.from, saidAt: source?.ts,
          status: "pending", confirmations: [], grants: {} };
        break;
      }
      case "confirm": {
        if (!["pending", "stale", "paused"].includes(card.status) || card.confirmations.includes(seat)
            || ![seat, "both"].includes(card.subject)) return "需要由记忆当事人确认";
        card.confirmations.push(seat);
        if (card.subject !== "both" || card.confirmations.length === 2) {
          card.status = "confirmed";
          card.verifiedAt = now;
        }
        break;
      }
      case "reject":
        if (card.status !== "pending") return "这条记忆已处理";
        if (oldSource) exclude.run(+oldSource);
        discard(row);
        return;
      case "pause":
        if (card.status !== "confirmed") return "只能暂停已确认的记忆";
        card = pause(card);
        break;
      case "allow":
        if (!provider || card.status !== "confirmed" || typeof m.value !== "boolean" || m.scope !== scope) return "模型或记忆状态已变化，请重新授权";
        if (m.value) card.grants[seat] = digest(scope + hash);
        else delete card.grants[seat];
        break;
      case "forget":
        sql.prepare("DELETE FROM memory_versions WHERE id=?").run(id);
        card = null;
        break;
      default: return "未知的记忆操作";
    }
    if (oldSource && ["correct", "pause", "forget"].includes(op)) exclude.run(+oldSource);
    save(id, (row?.revision ?? 0) + 1, card);
  }

  function recall(seat, hash, id, revision) {
    if (!provider || !bound(seat, hash) || typeof id !== "string") return null;
    const row = read.get(id);
    if (!row?.card || row.revision !== revision || (row.deadline && row.deadline <= clock())) return null;
    const card = present(row);
    if (card.status !== "confirmed" || card.allowed.length !== 2 || sensitive(card.title)) return null;
    return { 关于: subjects[card.subject], 类别: categories[card.kind], 内容: card.title, 日期: card.date };
  }

  function policy(mode) {
    const rows = consents.all().filter(r => r.mode === mode);
    if (rows.length !== 2) return null;
    return { since: Math.max(...rows.map(r => r.since)), after: Math.max(...rows.map(r => r.after_id)) };
  }

  function clearSuggestions() {
    for (const row of list.all()) {
      const card = JSON.parse(row.card);
      if (card.automatic && card.status === "pending") {
        exclude.run(+card.sourceId);
        save(row.id, row.revision + 1, null);
      }
    }
  }

  function consent(seat, m) {
    const { mode, value } = m;
    if (!modes.includes(mode) || typeof value !== "boolean") return "授权选项无效";
    if (!value) {
      sql.prepare("DELETE FROM memory_consents WHERE seat=? AND mode=?").run(seat, mode);
      if (mode === "extract") clearSuggestions();
      return;
    }
    if (["context", "recent", "companion"].includes(mode) && (!provider || m.scope !== scope)) return "模型服务已变化，请重新确认";
    const now = clock();
    if (m.since != null && (mode !== "history" || !Number.isSafeInteger(m.since) || m.since < 0 || m.since > now)) return "历史起点不正确";
    const after = m.since == null ? sql.prepare("SELECT COALESCE(MAX(id),0) n FROM messages").get().n : 0;
    sql.prepare("INSERT OR REPLACE INTO memory_consents VALUES (?,?,?,?)").run(seat, mode, m.since ?? now, after);
  }

  function extract(seat, hash, msg) {
    const rule = policy("extract");
    if (!rule || !bound(seat, hash) || msg.from !== seat || msg.ts < rule.since || +msg.id <= rule.after) return false;
    const suggestion = candidate(msg);
    if (!suggestion || sql.prepare("SELECT 1 FROM memory_exclusions WHERE source_id=?").get(+msg.id)) return false;
    const cards = list.all().map(row => JSON.parse(row.card));
    const normalize = s => s.normalize("NFKC").replace(/[\s。!！,，]/g, "").toLowerCase();
    if (cards.length >= 500 || cards.filter(c => c.automatic && c.status === "pending").length >= 20 ||
        cards.some(c => c.sourceId === msg.id || (c.subject === suggestion.subject && normalize(c.title) === normalize(suggestion.title)))) return false;
    save(randomUUID(), 1, { ...suggestion, automatic: true, author: seat, sourceId: msg.id, saidBy: seat,
      saidAt: msg.ts, status: "pending", grants: {}, confirmations: [], createdAt: clock() });
    return true;
  }

  // 独立于本地历史回忆。只取双方开启后由绑定设备发送的普通文字，排除记忆来源。
  function recent(seat, hash) {
    const rule = policy("recent");
    if (!rule || !provider || !bound(seat, hash)) return null;
    const rows = sql.prepare(`SELECT m.id,m.seat,json_extract(m.payload,'$.text') AS text FROM messages m
      WHERE m.id>? AND m.ts>=? AND m.kind='text' AND m.seat IN ('lulu','lumei')
      AND json_extract(m.payload,'$.unverified') IS NULL
      AND NOT EXISTS (SELECT 1 FROM assistant_runs r WHERE r.question_id=m.id)
      AND NOT EXISTS (SELECT 1 FROM memory_exclusions x WHERE x.source_id=m.id)
      ORDER BY m.ts DESC,m.id DESC LIMIT 50`).all(rule.after, Math.max(rule.since, clock() - DAY));
    const sources = new Set(list.all().map(row => JSON.parse(row.card).sourceId));
    const chat = [];
    let bytes = 2;
    for (const row of rows) {
      if (sources.has(String(row.id)) || sensitive(row.text)) continue;
      const item = { 说话人: SEAT_NAMES[row.seat], 原话: row.text };
      bytes += Buffer.byteLength(JSON.stringify(item)) + 1;
      if (bytes > 6000) break;
      chat.push(item);
    }
    return chat.reverse();
  }

  function suggestions(seat, hash, q) {
    if (!provider || !bound(seat, hash) || !policy("context") || q.history) return null;
    const cards = list.all().map(present).filter(c => c.allowed.length === 2 && !sensitive(c.title));
    const chosen = [];
    let expires = Infinity, bytes = 2;
    for (const card of rankCards(cards, q, seat, true)) {
      const data = recall(seat, hash, card.id, card.revision);
      if (!data) continue;
      const size = Buffer.byteLength(JSON.stringify(data)) + 1;
      if (bytes + size > 600) continue;
      chosen.push({ id: card.id, revision: card.revision, sourceId: card.sourceId });
      expires = Math.min(expires, card.deadline ?? Infinity);
      bytes += size;
      if (chosen.length === 3) break;
    }
    if (!chosen.length) return null;
    // 固定选中的版本。中途撤权不能改用另一条或用旧内容继续生成。
    const resolve = () => {
      if (!policy("context")) return null;
      const data = chosen.map(c => recall(seat, hash, c.id, c.revision));
      return data.every(Boolean) ? data : null;
    };
    return { chosen, resolve, expires };
  }

  return {
    bind, bound, tick, recall, extract, suggestions, recent,
    companion(online, rows) {
      const rule = policy("companion");
      if (!provider || !rule || !SEATS.every(seat => bound(seat, online.get(seat)?.device))) return false;
      if (!rows.length) return true;
      const sources = new Set(list.all().map(row => JSON.parse(row.card).sourceId));
      const excluded = sql.prepare("SELECT 1 FROM memory_exclusions WHERE source_id=?");
      return rows.every(m => +m.id > rule.after && m.ts >= rule.since && !m.unverified &&
        !sources.has(m.id) && !excluded.get(+m.id));
    },
    lookup(seat, hash, q) {
      if (!bound(seat, hash)) return null;
      return localAnswer(sql, list.all().map(present), q, policy("history"), clock());
    },
    history(id, revision) {
      const row = typeof id === "string" && read.get(id);
      if (!row?.card || row.revision !== revision) return null;
      return sql.prepare("SELECT * FROM memory_versions WHERE id=? ORDER BY revision DESC LIMIT 20").all(id)
        .map(({ card, ended }) => {
          const { title, date, subject, kind, verifiedAt } = JSON.parse(card);
          return { title, date, subject, kind, verifiedAt, ended };
        });
    },
    snapshot(seat, hash) {
      return { t: "memory", bound: bound(seat, hash), provider, scope, smart: true, conversation: true, companion: true,
        permissions: consents.all().map(({ seat, mode, since }) => ({ seat, mode, since })), cards: list.all().map(present) };
    },
    change(seat, hash, m) {
      sql.exec("BEGIN IMMEDIATE");
      try {
        const error = change(seat, hash, m);
        sql.exec("COMMIT");
        return error;
      } catch (e) {
        sql.exec("ROLLBACK");
        throw e;
      }
    },
  };
}
