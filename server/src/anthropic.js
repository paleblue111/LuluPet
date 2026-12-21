// Anthropic 原生 Messages。只用服务器指定的密钥和地址，不读取开发机的登录身份。
import Anthropic from "@anthropic-ai/sdk";

function client(ai, fetchImpl) {
  if (!ai.apiKey || !ai.baseURL) throw new Error("缺少 Anthropic 配置");
  return new Anthropic({
    apiKey: ai.apiKey,
    // SDK 1.x 默认使用 Bearer。固定发送单个原生密钥头，兼容只认 x-api-key 的网关。
    defaultHeaders: { "x-api-key": ai.apiKey, Authorization: null },
    baseURL: ai.baseURL.replace(/\/+$/, "").replace(/\/v1$/, ""),
    timeout: ai.timeoutMs,
    maxRetries: 0, // 同一提问只允许一次付费尝试
    logLevel: "off",
    fetch: fetchImpl,
    fetchOptions: { redirect: "error" },
  });
}

export async function anthropicModels(ai, fetchImpl) {
  const models = [];
  const pages = client(ai, fetchImpl).models.list({}, { signal: AbortSignal.timeout(15_000) });
  for await (const model of pages) {
    if (!model.id) continue;
    models.push({
      id: model.id,
      multimodal: model.capabilities?.image_input?.supported ?? model.id.startsWith("claude-"),
      contextLength: model.max_input_tokens ?? undefined,
    });
  }
  return models;
}

function tokens(usage = {}) {
  const count = n => Number.isSafeInteger(n) && n >= 0;
  // Anthropic 的普通输入、缓存写入与读取互不包含。输出是累计值，不累加各个分片。
  const parts = [usage.input_tokens, usage.cache_creation_input_tokens ?? 0, usage.cache_read_input_tokens ?? 0];
  const input = parts.every(count) ? parts.reduce((sum, n) => sum + n, 0) : null;
  return {
    input: count(input) ? input : null,
    output: count(usage.output_tokens) ? usage.output_tokens : null,
  };
}

export async function streamAnthropic({ ai, messages, onDelta, onUsage, signal, fetchImpl }) {
  const [system, ...dialogue] = messages;
  if (system?.role !== "system" || dialogue.length % 2 !== 1 ||
      dialogue.some((m, i) => m.role !== (i % 2 ? "assistant" : "user"))) {
    throw new Error("问答顺序不正确");
  }
  const stream = client(ai, fetchImpl).messages.stream({
    model: ai.model,
    max_tokens: 800,
    system: system.content,
    messages: dialogue,
    ...(ai.model === "claude-opus-5-5" ? { output_config: { effort: "low" } } : {}),
  }, { signal: signal ?? AbortSignal.timeout(ai.timeoutMs) });

  let text = "";
  let stopped = false;
  for await (const event of stream) {
    if (event.type === "message_stop") stopped = true;
    if (event.type !== "content_block_delta" || event.delta.type !== "text_delta") continue;
    const delta = event.delta.text;
    if (typeof delta !== "string" || text.length + delta.length > 16000) throw new Error("回答格式异常");
    if (delta) { text += delta; onDelta(delta); }
  }
  if (!stopped) throw new Error("回答中断");
  const message = await stream.finalMessage();
  onUsage?.(tokens(message.usage));
  if (message.stop_reason === "refusal") throw new ReplyError("模型未能回答这个问题");
  if (message.stop_reason === "max_tokens") throw new ReplyError("回答超出长度限制，请缩小问题范围");
  if (message.stop_reason !== "end_turn" || !text.trim()) throw new Error("回答未完成");
  return text;
}

// 只返回预设提示，SDK 抛出的消息可能包含请求正文或服务商详情。
class ReplyError extends Error {}

export function anthropicError(error) {
  if (error instanceof ReplyError) return error.message;
  if (error instanceof Anthropic.AuthenticationError || error instanceof Anthropic.PermissionDeniedError) {
    return "模型鉴权失败，请检查服务器密钥和权限";
  }
  if (error instanceof Anthropic.NotFoundError) return "请检查服务器的模型名称和服务地址";
  if (error instanceof Anthropic.RateLimitError) return "模型请求过于频繁，请稍后再问";
  if (error instanceof Anthropic.APIConnectionError) return "未能连接模型服务，请稍后再试";
  if (error instanceof Anthropic.APIError) return "模型服务暂时不可用";
  return "回答未完成，请稍后再试";
}
