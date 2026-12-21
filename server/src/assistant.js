// 一台服务器只服务一对用户。清单和原话查找永远不调用模型。
import { MAX_TEXT } from "../../functions/vendor/wire.js";

const SCHEMA = `
CREATE TABLE IF NOT EXISTS assistant_items (
  id TEXT PRIMARY KEY, kind TEXT NOT NULL, title TEXT NOT NULL, source_id INTEGER,
  author TEXT NOT NULL, updated_by TEXT NOT NULL, updated_at INTEGER NOT NULL,
  revision INTEGER NOT NULL, done INTEGER NOT NULL DEFAULT 0,
  remind_at INTEGER, joined INTEGER NOT NULL DEFAULT 0, fired INTEGER NOT NULL DEFAULT 0,
  seen INTEGER NOT NULL DEFAULT 0, deleted INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS assistant_due ON assistant_items(remind_at)
  WHERE done=0 AND deleted=0 AND fired=0;
CREATE TABLE IF NOT EXISTS assistant_runs (
  seat TEXT NOT NULL, client_id TEXT NOT NULL, question_id INTEGER NOT NULL,
  answer_id INTEGER, source_id INTEGER, started_at INTEGER NOT NULL, model TEXT NOT NULL,
  status TEXT NOT NULL, input_tokens INTEGER, output_tokens INTEGER,
  PRIMARY KEY(seat,client_id)
);
CREATE INDEX IF NOT EXISTS assistant_question ON assistant_runs(question_id);
CREATE INDEX IF NOT EXISTS assistant_started ON assistant_runs(started_at);
`;

function summary(row) {
  return { id: row.id, kind: row.kind, title: row.title, sourceId: row.source_id?.toString(),
    author: row.author, updatedBy: row.updated_by, updatedAt: row.updated_at, revision: row.revision,
    done: !!row.done, remindAt: row.remind_at, joined: !!row.joined, fired: !!row.fired, seen: row.seen };
}

function textRow(row) {
  if (!row || row.kind !== "text") return null;
  const { text } = JSON.parse(row.payload);
  return { id: String(row.id), from: row.seat, kind: "text", text, ts: row.ts };
}

export function createAssistant(db) {
  const sql = db.raw;
  sql.exec(SCHEMA);
  // 上一次进程若在生成时退出，不能当作没有计费再自动发一次。
  sql.exec("UPDATE assistant_runs SET status='interrupted' WHERE status='running'");
  const getMessage = sql.prepare("SELECT * FROM messages WHERE id=?");
  const getItem = sql.prepare("SELECT * FROM assistant_items WHERE id=?");
  const list = sql.prepare(`SELECT * FROM assistant_items WHERE deleted=0
    ORDER BY done, fired DESC, remind_at IS NULL, remind_at, updated_at DESC, id`);
  const due = sql.prepare(`UPDATE assistant_items SET fired=1
    WHERE done=0 AND deleted=0 AND fired=0 AND remind_at<=?`);
  const usage = sql.prepare(`SELECT COUNT(*) FILTER (WHERE status<>'local') AS calls,
    COUNT(*) FILTER (WHERE status='local') AS localCalls, COALESCE(SUM(input_tokens),0) AS inputTokens,
    COALESCE(SUM(output_tokens),0) AS outputTokens,
    COUNT(CASE WHEN status<>'local' AND (input_tokens IS NULL OR output_tokens IS NULL) THEN 1 END) AS unmetered,
    COUNT(CASE WHEN status IN ('failed','interrupted') THEN 1 END) AS failures
    FROM assistant_runs WHERE started_at>=?`);
  const nearby = sql.prepare(`SELECT * FROM messages WHERE kind='text' AND id < ? ORDER BY id DESC LIMIT 3`);
  const following = sql.prepare(`SELECT * FROM messages WHERE kind='text' AND id > ? ORDER BY id LIMIT 3`);
  const search = sql.prepare(`SELECT * FROM messages WHERE kind='text'
    AND instr(lower(json_extract(payload,'$.text')),lower(?))>0 ORDER BY id DESC LIMIT 30`);

  function message(id) {
    if (typeof id !== "string" || !/^[1-9]\d{0,15}$/.test(id) || !Number.isSafeInteger(+id)) return null;
    const row = getMessage.get(+id);
    return row && { ...JSON.parse(row.payload), id, ts: row.ts };
  }

  function change(seat, m) {
    if (typeof m.id !== "string" || !/^[a-zA-Z0-9_-]{1,80}$/.test(m.id)) return "事项编号无效";
    const prev = getItem.get(m.id);
    const now = Date.now();
    if (m.op === "create" || m.op === "edit") {
      const title = typeof m.title === "string" ? m.title.trim() : "";
      if (!title || title.length > MAX_TEXT || !["note", "wish", "task"].includes(m.kind)) return "请检查内容和类别";
      const at = m.remindAt ?? null;
      if (at !== null && (m.kind !== "task" || !Number.isSafeInteger(at) || (at <= now && at !== prev?.remind_at) || at > 8640000000000000)) {
        return "请选择未来的提醒时间";
      }
      if (m.op === "create") {
        if (prev) return "这条记录已处理，请查看共同清单";
        const source = m.sourceId == null ? null : message(m.sourceId);
        if (m.sourceId != null && (source?.kind !== "text" || source.from === "ai")) return "找不到引用的文字消息";
        if (sql.prepare("SELECT COUNT(*) AS n FROM assistant_items WHERE deleted=0").get().n >= 500) {
          return "小窝已有 500 条记录，请先整理清单";
        }
        sql.prepare(`INSERT INTO assistant_items (id,kind,title,source_id,author,updated_by,updated_at,revision,remind_at)
          VALUES (?,?,?,?,?,?,?,1,?)`).run(m.id, m.kind, title, source ? +source.id : null, seat, seat, now, at);
        return;
      }
    }
    if (!prev || prev.deleted) return "这条记录已删除";
    if (prev.revision !== m.revision) return "对方刚刚更新了这条记录，请查看后再操作";
    switch (m.op) {
      case "edit": {
        if (prev.kind !== m.kind || prev.done) return "请先恢复事项再编辑";
        if (prev.remind_at !== (m.remindAt ?? null) && prev.author !== seat) return "请由创建人修改提醒时间";
        const changed = prev.remind_at !== (m.remindAt ?? null);
        if (prev.joined && !prev.fired) return "双方已加入，请先退出共同提醒再编辑";
        sql.prepare(`UPDATE assistant_items SET title=?,remind_at=?,fired=?,seen=?,joined=?,updated_by=?,updated_at=?,revision=revision+1 WHERE id=?`)
          .run(m.title.trim(), m.remindAt ?? null, changed ? 0 : prev.fired, changed ? 0 : prev.seen, changed ? 0 : prev.joined, seat, now, m.id);
        break;
      }
      case "seen": {
        if (!prev.fired || (seat !== prev.author && !prev.joined)) return "提醒已变更";
        sql.prepare("UPDATE assistant_items SET seen=seen|? WHERE id=?").run(seat === "lulu" ? 1 : 2, m.id);
        break;
      }
      case "done":
        if (prev.kind !== "task" || !!prev.done === m.value || typeof m.value !== "boolean") return "无法修改完成状态";
        sql.prepare(`UPDATE assistant_items SET done=?,remind_at=NULL,joined=0,fired=0,seen=0,updated_by=?,updated_at=?,revision=revision+1 WHERE id=?`)
          .run(+m.value, seat, now, m.id);
        break;
      case "join":
        if (prev.author === seat || !prev.remind_at || prev.remind_at <= now || prev.fired || typeof m.value !== "boolean") return "无法修改提醒";
        sql.prepare(`UPDATE assistant_items SET joined=?,updated_by=?,updated_at=?,revision=revision+1 WHERE id=?`)
          .run(+m.value, seat, now, m.id);
        break;
      case "delete":
        // 仅保留去重用的 ID，不保留被删除的正文和关联来源。
        sql.prepare(`UPDATE assistant_items SET deleted=1,title='',source_id=NULL,remind_at=NULL,revision=revision+1 WHERE id=?`).run(m.id);
        break;
      default: return "未知的清单操作";
    }
  }

  function transaction(fn) {
    sql.exec("BEGIN IMMEDIATE");
    try {
      const value = fn();
      sql.exec("COMMIT");
      return value;
    } catch (err) {
      sql.exec("ROLLBACK");
      throw err;
    }
  }

  return {
    message, change,
    snapshot() {
      return { t: "nest", items: list.all().map(summary), usage: usage.get(Date.now() - 30 * 86400000) };
    },
    tick(now = Date.now()) { return due.run(now).changes > 0; },
    find(query) { return search.all(query).map(textRow); },
    around(id) {
      if (message(id)?.kind !== "text") return null;
      return [...nearby.all(+id).reverse(), getMessage.get(+id), ...following.all(+id)].map(textRow);
    },
    run(seat, key) {
      return sql.prepare("SELECT * FROM assistant_runs WHERE seat=? AND client_id=?").get(seat, key);
    },
    local(seat, key, question, answer) {
      return transaction(() => {
        const asked = db.insert(question);
        const stored = db.insert(answer);
        sql.prepare(`INSERT INTO assistant_runs (seat,client_id,question_id,answer_id,started_at,model,status)
          VALUES (?,?,?,?,?,'本地回忆','local')`).run(seat, key, +asked.id, +stored.id, question.ts);
        return { asked, stored };
      });
    },
    begin(seat, key, question, source, model) {
      return transaction(() => {
        const stored = db.insert(question);
        sql.prepare(`INSERT INTO assistant_runs (seat,client_id,question_id,source_id,started_at,model,status)
          VALUES (?,?,?,?,?,?,'running')`).run(seat, key, +stored.id, source ? +source.id : null, Date.now(), model);
        return stored;
      });
    },
    // 陪伴判断没有用户提问，不能把触发它的普通聊天标成问答。
    beginCompanion(key, model, now) {
      const count = sql.prepare(`SELECT COUNT(*) AS n FROM assistant_runs
        WHERE seat='ai' AND started_at>=?`).get(now - 86400000).n;
      if (count >= 6) return false;
      return sql.prepare(`INSERT OR IGNORE INTO assistant_runs (seat,client_id,question_id,started_at,model,status)
        VALUES ('ai',?,0,?,?,'running')`).run(key, now, model).changes === 1;
    },
    finish(seat, key, answer, tokens, noAnswer = "failed") {
      return transaction(() => {
        const stored = answer ? db.insert(answer) : null;
        sql.prepare(`UPDATE assistant_runs SET status=?,answer_id=?,input_tokens=?,output_tokens=? WHERE seat=? AND client_id=?`)
          .run(stored ? "done" : noAnswer, stored ? +stored.id : null, tokens?.input ?? null, tokens?.output ?? null, seat, key);
        return stored;
      });
    },
  };
}
