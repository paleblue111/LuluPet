// 小橘的大脑：OpenAI 兼容协议的转发层。API key 只在这里出现，客户端永远拿不到。
//
// 支持两种接口（设置里可选）：
//   chat     POST {base}/chat/completions   （大多数服务商）
//   responses POST {base}/responses         （新版 Responses API）
// 模型列表：GET {modelsURL}，没配就用 {base}/models；返回给客户端的只有 id / 标签 / 上下文长度，
// 不含任何 key 或服务商信息。

import { AI_SEAT } from "./protocol.js";

/** 找入口函数的路径，容忍 base 已经带了 /v1。 */
function endpoint(base, path) {
  const b = base.replace(/\/+$/, "");
  return /\/v\d+$/.test(b) ? `${b}${path}` : `${b}/v1${path}`;
}

const MULTIMODAL_HINTS = [
  "gpt-4o", "gpt-4.1", "gpt-5", "o3", "o4", "claude", "gemini", "glm-4", "qwen-vl",
  "qwen2", "qwen3", "vl", "vision", "llava", "pixtral", "mistral-large", "internvl", "minicpm",
];

/** 粗判是不是多模态（能看图的）模型。服务商的 models 接口不标这个，只能按名字猜。 */
export function looksMultimodal(id) {
  const s = String(id).toLowerCase();
  return MULTIMODAL_HINTS.some((h) => s.includes(h));
}

/**
 * 读模型列表。
 * 返回 [{ id, multimodal, contextLength? }]；服务商不返回上下文长度就不填。
 */
export async function fetchModels(ai, fetchImpl = globalThis.fetch) {
  const url = ai.modelsURL || endpoint(ai.baseURL, "/models");
  const res = await fetchImpl(url, {
    headers: { Authorization: `Bearer ${ai.apiKey}`, Accept: "application/json" },
    signal: AbortSignal.timeout(15_000),
  });
  if (!res.ok) throw new Error(`读模型列表失败 (HTTP ${res.status})`);
  const body = await res.json();
  const list = Array.isArray(body?.data) ? body.data : Array.isArray(body) ? body : [];
  return list
    .map((m) => ({
      id: String(m.id ?? m.name ?? ""),
      multimodal: m.multimodal ?? looksMultimodal(m.id ?? m.name ?? ""),
      contextLength: Number(m.context_length ?? m.context_window ?? m.max_context ?? 0) || undefined,
    }))
    .filter((m) => m.id);
}

/**
 * 组装给小橘的聊天上下文。
 * history: 最近的消息（正序），systemPrompt 由调用方给（人设 + 两个人的称呼）。
 */
export function buildMessages({ history, question, systemPrompt, askerName }) {
  const messages = [{ role: "system", content: systemPrompt }];
  for (const m of history) {
    if (m.kind === "text" && m.text) {
      messages.push({ role: m.from === AI_SEAT ? "assistant" : "user", content: withSpeaker(m, askerName) });
    } else if (m.kind === "sticker") {
      messages.push({ role: "user", content: withSpeaker(m, askerName, `［表情：${m.stickerId}］`) });
    }
  }
  messages.push({ role: "user", content: withSpeaker({ from: "me", text: question }, askerName, question) });
  return messages;
}

function withSpeaker(m, askerName, override) {
  const who = m.from === AI_SEAT ? "小橘" : m.from === "me" ? askerName : m.from === "lulu" ? "噜噜" : m.from === "lumei" ? "噜妹" : askerName;
  return `${who}：${override ?? m.text}`;
}

/**
 * 流式请求。onDelta(text) 每来一段调用一次；返回完整文本。
 * 两种接口的 SSE 事件形状不同，在这里统一。
 */
export async function streamChat({ ai, messages, onDelta, fetchImpl = globalThis.fetch, signal }) {
  if (!ai.apiKey) throw new Error("服务器没配 AI key（LULU_AI_KEY）");
  if (!ai.model) throw new Error("服务器没配模型（LULU_AI_MODEL）");

  const body =
    ai.api === "responses"
      ? { model: ai.model, input: messages.map((m) => ({ role: m.role, content: [{ type: "input_text", text: m.content }] })), stream: true }
      : { model: ai.model, messages, stream: true };

  const path = ai.api === "responses" ? "/responses" : "/chat/completions";
  const res = await fetchImpl(endpoint(ai.baseURL, path), {
    method: "POST",
    headers: {
      Authorization: `Bearer ${ai.apiKey}`,
      "Content-Type": "application/json",
      Accept: "text/event-stream",
    },
    body: JSON.stringify(body),
    signal: signal ?? AbortSignal.timeout(ai.timeoutMs),
  });
  if (!res.ok) {
    const detail = await res.text().catch(() => "");
    throw new Error(`模型接口失败 (HTTP ${res.status})${detail ? "：" + detail.slice(0, 200) : ""}`);
  }

  let full = "";
  for await (const event of sseEvents(res.body)) {
    if (event === "[DONE]") break;
    let data;
    try { data = JSON.parse(event); } catch { continue; }
    const delta = ai.api === "responses" ? responsesDelta(data) : chatDelta(data);
    if (delta) { full += delta; onDelta(delta); }
  }
  return full;
}

function chatDelta(d) {
  return d?.choices?.[0]?.delta?.content ?? "";
}

function responsesDelta(d) {
  // response.output_text.delta 是标准事件；有的实现只给 response.completed 的完整文本
  if (d?.type === "response.output_text.delta") return d.delta ?? "";
  return "";
}

/** SSE：`data: …\n\n` 一段，跨行拼起来。只取 data 行，忽略注释和其他字段。 */
export async function* sseEvents(body) {
  const decoder = new TextDecoder();
  let buf = "";
  for await (const chunk of body) {
    buf += decoder.decode(chunk, { stream: true });
    let idx;
    while ((idx = buf.indexOf("\n\n")) >= 0) {
      const raw = buf.slice(0, idx);
      buf = buf.slice(idx + 2);
      const lines = raw.split("\n").filter((l) => l.startsWith("data:"));
      if (!lines.length) continue;
      yield lines.map((l) => l.slice(5).trimStart()).join("\n");
    }
  }
  const tail = buf.trim();
  if (tail.startsWith("data:")) yield tail.slice(5).trimStart();
}

/** 小橘的人设。前缀由服务器控制，客户端改不了，防止被前端注入。 */
export function systemPrompt({ meName, partnerName }) {
  return [
    "你是「小橘」，住在一对两个人的私密聊天里的第三位。",
    `现在聊天的两个人是${meName}和${partnerName}，他们一起用这个 App。`,
    "你说话简短、温和、口语化，像一个了解他们的朋友；不要用列表、标题和长篇大论，除非他们明确要。",
    "你只看得到这个聊天里的内容，不要假装知道外面的事。",
    "如果他们在问你不知道的事，直接说不确定，不要编。",
  ].join("\n");
}
