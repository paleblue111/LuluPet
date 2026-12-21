#!/usr/bin/env node
// 入口：读配置、开库、起服务、打印配对码。

import { loadConfig, prettyCode } from "./config.js";
import { openDB } from "./db.js";
import { createApp } from "./server.js";

const config = loadConfig();
const db = openDB(config.dbPath);
const app = createApp({ config, db });

await app.listen();

const line = "─".repeat(48);
console.log(`
${line}
  噜噜信使 · 自建服务器
${line}
  地址      http://${config.host === "0.0.0.0" ? "本机地址" : config.host}:${config.port}
  WebSocket ws://…/ws
  配对码    ${prettyCode(config.pairCode)}
  数据库    ${config.dbPath}
  AI        ${config.ai.apiKey ? `${config.ai.model || "（没配模型）"} · ${config.ai.api}` : "未配置（小窝、搜索和提醒仍可用）"}

  把上面这行配对码给另一个人（或让对方扫/复制）。
  公网使用时请放在 HTTPS 反向代理后面（Caddy / Nginx）。
${line}
`);

if (!config.ai.apiKey) {
  console.log("  想用小橘问答：设置 LULU_AI_KEY / LULU_AI_MODEL（可选 LULU_AI_BASE_URL / LULU_AI_API）\n");
}

const shutdown = async (sig) => {
  console.log(`\n收到 ${sig}，正在退出…`);
  await app.close();
  db.close();
  process.exit(0);
};
process.on("SIGINT", () => shutdown("SIGINT"));
process.on("SIGTERM", () => shutdown("SIGTERM"));
