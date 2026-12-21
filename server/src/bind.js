// 在服务器终端运行，不通过共享聊天下发角色绑定码。
import { existsSync } from "node:fs";
import { DEFAULTS, prettyCode } from "./config.js";
import { openDB } from "./db.js";
import { issueBinding } from "./memory.js";
import { SEATS, SEAT_NAMES } from "./protocol.js";

const seat = process.argv[2];
const path = process.env.LULU_DB || DEFAULTS.dbPath;
if (!SEATS.includes(seat) || !existsSync(path)) {
  console.error("请先启动服务器建库，使用相同的 LULU_DB 执行 node src/bind.js lulu 或 lumei");
  process.exitCode = 1;
} else {
  const db = openDB(path);
  try {
    console.log(`${SEAT_NAMES[seat]}的一次性设备码：${prettyCode(issueBinding(db, seat))}`);
    console.log("10 分钟内有效，请单独交给本人；兑换后替换该角色的旧设备。不要发到共享聊天。");
  } finally {
    db.close();
  }
}
