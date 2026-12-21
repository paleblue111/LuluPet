// 配置：全部来自环境变量，都有合理的默认值。
// 自建服务器只服务一对人，配对码就是共享密钥，所以一定要跑在 HTTPS 后面。

import { randomBytes } from "node:crypto";
import { readFileSync, writeFileSync, existsSync, mkdirSync } from "node:fs";
import { dirname } from "node:path";

export const DEFAULTS = Object.freeze({
  port: 8787,
  host: "0.0.0.0",
  dbPath: "./data/lulu.db",
  // 24 位配对码：去掉容易看错的 I / O / 0 / 1，和原项目一致
  alphabet: "ABCDEFGHJKLMNPQRSTUVWXYZ23456789",
});

/** 24 位配对码（原项目 PairCode 的长度与字母表）。 */
export function generatePairCode() {
  const a = DEFAULTS.alphabet;
  const bytes = randomBytes(24);
  let out = "";
  for (let i = 0; i < 24; i++) out += a[bytes[i] % a.length];
  return out;
}

export const CODE_RE = /^[A-HJ-NP-Z2-9]{24}$/;

/**
 * 读配置。配对码没给就用库里存着的；库里也没有就生成一个并打印一次
 * （和「第一次打开时显示配对码」的体验一致）。
 */
export function loadConfig(env = process.env) {
  const dbPath = env.LULU_DB || DEFAULTS.dbPath;
  const api = (env.LULU_AI_API || "chat").trim().toLowerCase();
  if (!["chat", "responses", "anthropic"].includes(api)) {
    throw new Error("LULU_AI_API 必须是 chat、responses 或 anthropic");
  }
  const native = api === "anthropic";
  const apiKey = env.LULU_AI_KEY?.trim() || "";
  if (!native && !env.LULU_AI_BASE_URL?.trim() && apiKey.startsWith("sk-ant-")) {
    throw new Error("使用 Anthropic 密钥时请明确设置 LULU_AI_API=anthropic");
  }
  const baseURL = env.LULU_AI_BASE_URL?.trim() || (native ? "https://api.anthropic.com" : "https://api.deepseek.com/v1");
  if (native) {
    if (!URL.canParse(baseURL)) throw new Error("LULU_AI_BASE_URL 格式不正确");
    const url = new URL(baseURL);
    const local = ["127.0.0.1", "localhost", "[::1]"].includes(url.hostname);
    if (url.protocol !== "https:" && !(local && url.protocol === "http:")) throw new Error("Anthropic 地址需要 HTTPS");
    if (url.hostname === "api.deepseek.com" || url.username || url.password || url.search || url.hash) {
      throw new Error("请检查 LULU_AI_BASE_URL，使用 Anthropic 服务根地址");
    }
  }
  const model = env.LULU_AI_MODEL?.trim() || "";
  const cfg = {
    port: Number(env.PORT || DEFAULTS.port),
    host: env.HOST || DEFAULTS.host,
    dbPath,
    pairCode: (env.LULU_PAIR_CODE || "").trim().toUpperCase().replace(/[^A-HJ-NP-Z2-9]/g, ""),
    ai: {
      api,
      baseURL: baseURL.replace(/\/+$/, ""),
      apiKey,
      model: model === "auto" ? (native ? "claude-opus-5-5" : "deepseek-chat") : model,
      modelsURL: native ? "" : env.LULU_AI_MODELS_URL || "",
      timeoutMs: Number(env.LULU_AI_TIMEOUT_MS || 120_000),
    },
    // 只接受这些来源的浏览器页面（网页版 / 本地调试）；App 不受限制
    corsOrigin: env.LULU_CORS_ORIGIN || "*",
  };
  if (!cfg.pairCode) cfg.pairCode = readOrCreatePairCode(dbPath);
  if (!CODE_RE.test(cfg.pairCode)) throw new Error("配对码必须是 24 位（字母表 A-HJ-NP-Z2-9）");
  return cfg;
}

const CODE_FILE = "pair-code.txt";

function readOrCreatePairCode(dbPath) {
  const file = `${dirname(dbPath)}/${CODE_FILE}`;
  if (existsSync(file)) {
    const code = readFileSync(file, "utf8").trim().toUpperCase();
    if (CODE_RE.test(code)) return code;
  }
  mkdirSync(dirname(dbPath), { recursive: true });
  const code = generatePairCode();
  writeFileSync(file, code + "\n", { mode: 0o600 });
  return code;
}

/** 24 位码按 4 位一组显示，方便念给对方。 */
export const prettyCode = (code) => (code.match(/.{1,4}/g) ?? []).join(" ");
