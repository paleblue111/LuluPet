// 一对用户共用一个短期窗口。只保存本进程实际完成的普通问答，不从聊天记录反推。
import { sensitive } from "./recall.js";
import { SEAT_NAMES } from "./protocol.js";

const WINDOW = 30 * 60_000;
const MAX_TURNS = 10;
const MAX_BYTES = 12_000;

export function createConversation(clock = Date.now) {
  let turns = [];
  let generation = 0;

  function visible(smart, recent, companion) {
    const now = clock();
    turns = turns.filter(t => t.until > now);
    return turns.filter(t => (!t.needsMemory || smart) && (!t.needsChat || recent) && (!t.needsCompanion || companion));
  }

  return {
    hasTurns(smart, recent, companion) { return !!companion?.text || visible(smart, recent, companion).length > 0; },
    clear() {
      turns = [];
      generation++;
    },
    // 回答也可能复述资料；撤权时连同后续追问一起失效。普通问答不受影响。
    revoke() {
      turns = turns.filter(t => !t.protected);
      generation++;
    },
    start({ seat, question, smart, recent, memoryExpires, usedChat = false, companion }) {
      const version = generation;
      const history = [];
      let bytes = 0, needsMemory = memoryExpires != null, needsChat = usedChat, needsCompanion = !!companion?.text;
      let expires = Math.min(memoryExpires ?? Infinity, needsCompanion ? companion.expires : Infinity);
      for (const t of visible(smart, recent, companion).reverse()) {
        if (bytes + t.size > MAX_BYTES) break;
        history.unshift(...t.pair);
        bytes += t.size;
        needsMemory ||= t.needsMemory;
        needsChat ||= t.needsChat;
        needsCompanion ||= t.needsCompanion;
        expires = Math.min(expires, t.expires);
      }
      const guarded = needsMemory || needsChat || needsCompanion;
      const valid = () => !guarded || (generation === version && clock() < expires);
      return {
        history, valid, expires,
        finish(answer) {
          if (!valid() || sensitive(question) || sensitive(answer)) return;
          const pair = [
            { role: "user", content: `${SEAT_NAMES[seat]}提问：${question}` },
            { role: "assistant", content: answer },
          ];
          const size = Buffer.byteLength(JSON.stringify(pair));
          if (size > MAX_BYTES) return;
          turns.push({ pair, size, needsMemory, needsChat, needsCompanion, protected: guarded, expires, until: Math.min(clock() + WINDOW, expires) });
          turns = turns.slice(-MAX_TURNS);
        },
      };
    },
  };
}
