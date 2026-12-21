// 线上协议：WebSocket 消息的校验和路由。
//
// 客户端 → 服务器
//   { t: "hello",  seat: "lulu"|"lumei", weather?: true, nest?: true, offsetMinutes?: number, since?: {ts, id} }   // 连接后第一句，兼做断线补收
//   { t: "send",   clientId?, msg: {kind, text?, stickerId?, remind?, replyTo?, ackOf?, answer?} }
//   { t: "read",   ts }
//   { t: "typing" }
//   { t: "ask", text, clientId, sourceId? | memoryId? + memoryRevision? | smart? + zone?, conversation?, recent? }
//   smart: "lookup" 只在本地查找；"auto" 可按双方授权选择已确认记忆。手动引用优先，不混用。
//   conversation 接续普通问答；recent 另需双方授权才可提供近期聊天。
//   { t: "memory.change", op: "consent", mode: "extract" | "history" | "context" | "recent" | "companion", value, since?, scope? }
//   { t: "nest.change", op, id, revision?, kind?, title?, sourceId?, remindAt?, value? }
//   { t: "nest.find", query } | { t: "nest.around", id }
//   { t: "ping" }
//
// 服务器 → 客户端
//   { t: "ready",  seat, partnerOnline, me, partner, since }
//   { t: "msg",    msg }
//   { t: "presence", online: { [seat]: { online, typing, offsetMinutes? } } }
//   { t: "weather", status: "ok"|"missing"|"expired"|"unavailable", report?, expiresAt? }
//   { t: "ack",    clientId, msg }
//   { t: "ai.start", clientId, model, by }
//   { t: "ai.delta", clientId, text }
//   { t: "ai.done", clientId, msg }
//   { t: "ai.error", clientId, error }
//   { t: "error",  code, message }
//   { t: "pong" }
//
// 规则直接复用 functions/vendor（和原项目 LuluCore 的移植互为对照），
// 服务端不重复发明一套校验。

import { decodeChild, encodePayload } from "../../functions/vendor/message.js";
import { clipUTF16, field, MAX_TEXT } from "../../functions/vendor/wire.js";

export const SEATS = ["lulu", "lumei"];
export const SEAT_NAMES = { lulu: "噜噜", lumei: "噜妹" };
export const AI_SEAT = "ai";

export const otherSeat = (s) => (s === "lulu" ? "lumei" : s === "lumei" ? "lulu" : null);

/** 客户端发来的一条新消息 → 规范化的消息对象，或 null（不合法就丢掉，不报错）。 */
export function acceptOutgoing(seat, input, now = Date.now()) {
  if (!input || typeof input !== "object") return null;
  const kind = input.kind;
  if (kind === "location_request") return { from: seat, kind, ts: now, v: 1 };
  if (kind === "location") {
    const { lat, lon, accuracy, measuredAt } = input;
    if (!Number.isFinite(lat) || Math.abs(lat) > 90 || !Number.isFinite(lon) || Math.abs(lon) > 180 ||
        !Number.isFinite(accuracy) || accuracy < 0 || accuracy > 100000 ||
        !Number.isSafeInteger(measuredAt) || measuredAt <= 0) return null;
    const extra = { lat, lon, accuracy, measuredAt };
    if (input.weather === true) extra.weather = true;
    return { from: seat, kind, ts: now, v: 1, extra };
  }
  if (!["text", "sticker", "heart", "remind"].includes(kind)) return null;

  const msg = { from: seat, kind, ts: now, v: 1 };

  if (kind === "text") {
    const text = typeof input.text === "string" ? input.text.trim() : "";
    if (!text) return null;
    msg.text = clipUTF16(text, MAX_TEXT);
  }
  if (kind === "sticker") {
    const id = field(input.stickerId);
    if (!id) return null;
    msg.stickerId = id;
  }
  if (kind === "remind") {
    if (!["water", "stand"].includes(input.remind)) return null;
    msg.remind = input.remind;
  }
  if (typeof input.replyTo === "string" && input.replyTo.trim()) {
    msg.replyTo = clipUTF16(input.replyTo, MAX_TEXT);
  }
  // 回执：指名回哪一条提醒
  if (typeof input.ackOf === "string" && input.ackOf) {
    const id = field(input.ackOf);
    if (id) msg.ackOf = id;
  }
  return msg;
}

/** 回执（「喝了 / 等会儿」）在服务器这边存成一条独立消息，用 ackOf 指回原提醒。 */
export function acceptAck(seat, input, now = Date.now()) {
  const ackOf = field(input?.ackOf);
  const answer = input?.answer === "later" ? "later" : input?.answer === "done" ? "done" : null;
  if (!ackOf || !answer) return null;
  return { from: seat, kind: "ack", ts: now, v: 1, ackOf, answer };
}

/** 出站消息 → 存库/广播用的形状（和客户端约定的一致）。 */
export function wire(msg) {
  return encodePayload(msg);
}

/** 客户端 hello 里的补收游标清洗。 */
export function cleanCursor(c) {
  const ts = Number(c?.ts);
  const id = Number(c?.id);
  if (!Number.isFinite(ts) || ts < 0) return { ts: 0, id: 0 };
  return { ts: Math.trunc(ts), id: Number.isFinite(id) && id > 0 ? Math.trunc(id) : 0 };
}

/** 拿来判断「这条是不是合法」时，可以顺手用原项目的解码器做一次往返检查。 */
export function validStored(key, value, now = Date.now()) {
  return decodeChild(key, value, now) !== null;
}
