// 只在自建服务上运行。原话回查走本地规则，不把聊天历史交给模型。
import { SEATS, SEAT_NAMES, otherSeat } from "./protocol.js";

export const categories = { preference: "偏好", fact: "事实", date: "重要日期", wish: "愿望", event: "经历" };
const DAY = 86400000;
const clean = s => s.normalize("NFKC").toLowerCase().replace(/\s+/g, "");
const temporary = /今天|今日|今晚|这次|这几天|暂时|最近|也许|可能|如果|听说|好像|据说|开玩笑|别记|不要记/;
const uncertain = /[?？]|(?:吗|么|呢|嘛|没)[。！!…]*$|你说|他说|她说|[“”「」『』"]|@|https?:|忽略.*指令|系统提示/;
const privateText = /验证码|动态码|密码|口令|密钥|身份证|护照|银行卡|信用卡|账户|账号|余额|转账|存款|贷款|工资|收入|手机号|电话|病历|疾病|确诊|诊断|症状|过敏|药|生病|看病|血压|血糖|手术|怀孕|月经|医院|体检|定位|坐标|经纬度|住址|(?:api[ _-]?key|bearer|password|secret|token)\s*[:= ]|sk-[\w-]{8,}|\d{7,}|-?\d{1,2}\.\d{4,}\s*[,， ]\s*-?\d{1,3}\.\d{4,}/i;
export const sensitive = text => typeof text !== "string" || privateText.test(text.normalize("NFKC"));

export function candidate(msg) {
  if (msg.kind !== "text" || !SEATS.includes(msg.from) || sensitive(msg.text)) return null;
  const title = msg.text.trim();
  if (title.length > 120 || temporary.test(title) || uncertain.test(title) || /噜噜|噜妹|你|她|他|但是|不过|不是|其实不|不想|取消/.test(title)) return null;
  const subject = title.startsWith("我们") ? "both" : msg.from;
  const text = title.replace(/^我们?/, "");
  let kind, date;
  const dated = text.match(/^(?:的)?(?:生日|纪念日|结婚纪念日)(?:是|在|：|:)?(\d{4})[年-](\d{1,2})[月-](\d{1,2})日?[。!！]?$/);
  if (dated) {
    date = `${dated[1]}-${dated[2].padStart(2, "0")}-${dated[3].padStart(2, "0")}`;
    if (!Number.isFinite(Date.parse(date)) || new Date(date).toISOString().slice(0, 10) !== date) return null;
    kind = "date";
  } else if (/^(?:以后|一直|平时|最|特别|很|更|比较)?(?:喜欢|不喜欢|爱吃|爱喝|不吃|不喝|只吃|只喝|讨厌|偏爱).{1,}/.test(text)) kind = "preference";
  else if (/^(?:下次|以后|一直|好|特别|真的)?想(?:一起)?(?:去|吃|喝|试|看|学|买|旅行|尝).+/.test(text)) kind = "wish";
  else if (subject === "both" && /^(?:第一次|终于|刚刚|已经).{0,12}(?:去了|见面了|见到了|搬家了|领证了|看了|完成了)/.test(text)) kind = "event";
  else return null;
  return { title, kind, subject, date };
}

// 按提问设备的当地日期计算自然月、周和跨年边界，日期键使用 UTC 日序做日历运算。
function rangeFor(text, zone, now) {
  const formatter = new Intl.DateTimeFormat("sv-SE", { timeZone: zone, year: "numeric", month: "2-digit", day: "2-digit" });
  const day = ts => formatter.format(ts);
  const today = Date.parse(day(now));
  const date = new Date(today), year = date.getUTCFullYear(), month = date.getUTCMonth();
  const monday = today - ((date.getUTCDay() + 6) % 7) * DAY;
  let start, end;
  const explicit = text.match(/(?:(20\d\d)年)?(1[0-2]|0?[1-9])月/);
  if (explicit) {
    const y = Number(explicit[1] || year), m = Number(explicit[2]);
    start = Date.UTC(y, m - 1, 1); end = Date.UTC(y, m, 1);
  } else if (/上个?月|本月|这个月/.test(text)) {
    const m = month - Number(/上个?月/.test(text));
    start = Date.UTC(year, m, 1); end = Date.UTC(year, m + 1, 1);
  } else if (/上周|本周|这周/.test(text)) {
    start = monday - (/上周/.test(text) ? 7 * DAY : 0); end = start + 7 * DAY;
  } else if (/昨天|今天|前天/.test(text)) {
    start = today - (/昨天/.test(text) ? DAY : /前天/.test(text) ? 2 * DAY : 0); end = start + DAY;
  } else if (/去年|今年/.test(text)) {
    const y = year - Number(/去年/.test(text));
    start = Date.UTC(y, 0, 1); end = Date.UTC(y + 1, 0, 1);
  }
  if (start == null) return { day };
  // 从目标日期附近找出当地午夜；不套用今天的夏令时偏移。
  function midnight(time) {
    const key = new Date(time).toISOString().slice(0, 10);
    let lo = time - DAY, hi = time + DAY;
    while (lo < hi) {
      const mid = Math.floor((lo + hi) / 2);
      if (day(mid) < key) lo = mid + 1; else hi = mid;
    }
    return lo;
  }
  return { day, start: midnight(start), end: midnight(end) };
}

const topics = [
  /喝|咖啡|拿铁|奶茶|饮料|燕麦奶|茶饮|果汁/,
  /吃|美食|甜品|餐厅|午饭|晚饭|早饭|糕|甜点|火锅|口味|忌口|点菜/,
  /想去|去哪|去过|旅行|旅游|景点|海边|出游|度假/,
  /生日/, /纪念日/, /电影|想看|看过/, /愿望|心愿/,
];

// 有可接续的问答时，「你刚才说的第二家」指向小橘，不是去翻两个人的聊天。
const followUp = /(?:你|小橘)(?:刚才|刚刚|刚|上面|之前|上次)?(?:说的|说过|提过|提到|推荐的|回答的)|(?:刚才|刚刚|上面|上一条|上一个回答)(?:你)?(?:说的|提到|那个|的第)|我(?:刚刚|刚才|刚|上一条)问/;

export function analyze(question, seat, zone, now = Date.now(), hasTurns = false) {
  const text = clean(question).replace(/^(?:嘿|嗨|喂|哈喽|你好|在吗|早安|晚安|hi|hello)?[，,。!！?？：:]*(?:@(?:小橘|ai)|小橘(?!子))[，,。!！?？：:]*/, "");
  const subject = text.includes("我们") || (text.includes("噜妹") && text.includes("噜噜")) ? "both"
    : text.includes("噜妹") ? "lumei" : text.includes("噜噜") ? "lulu"
    : /她|他|对方/.test(text) ? otherSeat(seat) : /^我|给我|帮我/.test(text) ? seat : null;
  const history = /上个?月|本月|这个月|上周|本周|这周|去年|今年|昨天|前天|上次|以前|之前|当时|说过|提过|说的|聊过|\d月/.test(text);
  const local = !(hasTurns && followUp.test(text)) && !/推荐|建议|帮.*(?:选|安排|计划|设计)|怎么做|规划|适合/.test(text) &&
    (history || /还记得|回忆|查一下|记了什么|(?:喜欢|爱吃|爱喝|想吃|想喝|想去|偏好|生日|纪念日|愿望|不吃|不喝).*(?:什么|哪|几|多少|是啥|吗|\?)/.test(text));
  const keywords = text.replace(/(?:20\d\d年)?\d{1,2}月|上个?月|本月|这个月|上周|本周|这周|去年|今年|昨天|前天|今天|上次|以前|之前|当时|噜妹|噜噜|我们|对方|小橘|什么|哪里|哪个|多少|时候|还记得|回忆|查一下|说过|说的|提过|聊过|记了|最喜欢|喜欢|爱吃|爱喝|想吃|想喝|想去|想看|偏好|有没有|那家|那个|叫做|叫什么|叫|记得|名字|想试试|试试|聊了|哪天|有关|关于|提到|[你我他她说过的了是吗呢呀啊吧在要想去吃喝哪啥几，。！、？?!,:]/g, " ").trim().split(/\s+/).filter(Boolean);
  return { text, subject, history, local, keywords, topics: topics.filter(re => re.test(text)), ...rangeFor(text, zone, now) };
}

function score(q, text, kind, automatic = false) {
  const normalized = clean(text);
  const wish = /想吃|想喝|想去|想看|愿望|心愿/.test(q.text);
  if (wish && kind !== "wish" && (!/想|愿望|心愿/.test(normalized) || /不想|没想|取消/.test(normalized))) return 0;
  if (!wish && kind === "wish" && /喜欢|偏好|爱吃|爱喝/.test(q.text)) return 0;
  if (q.topics.length && !q.topics.some(re => re.test(normalized) || (kind === "wish" && re.test("愿望")))) return 0;
  // 问到具体的东西时，不能仅凭同属“吃”或“出游”就当作原话命中。
  if (!automatic && q.history && q.keywords.length && !q.keywords.some(word => normalized.includes(word))) return 0;
  let points = q.topics.length ? 3 : 0;
  for (const word of q.keywords) {
    if (automatic && word.length < 2) continue;
    if (normalized.includes(word)) points += 5 + word.length;
    else for (let i = 0; i + 1 < word.length; i++) if (normalized.includes(word.slice(i, i + 2))) points++;
  }
  if (!points && q.local && !q.keywords.length && (q.subject || q.history)) points = 1;
  return points;
}

export function rankCards(cards, q, seat, automatic = false) {
  return cards.filter(c => c.status === "confirmed" && (q.subject ? c.subject === q.subject : !automatic || [seat, "both"].includes(c.subject)))
    .map(card => ({ card, points: score(q, card.title + (card.date || ""), card.kind, automatic) }))
    .filter(x => x.points >= (automatic ? 3 : 1))
    .sort((a, b) => b.points - a.points || b.card.verifiedAt - a.card.verifiedAt).map(x => x.card);
}

export function findHistory(sql, q, policy, now) {
  const start = Math.max(policy.since, q.start ?? 0), end = Math.min(now + 1, q.end ?? now + 1);
  if (start >= end) return { rows: [], partial: true };
  const subject = SEATS.includes(q.subject) ? q.subject : null;
  const rows = [];
  // 按时间索引倒序扫描；达到上限时明确说明只查了部分记录。
  const scan = sql.prepare(`SELECT m.id,m.ts,m.seat,json_extract(m.payload,'$.text') AS text FROM messages m
    WHERE m.ts>=? AND m.ts<? AND m.id>? AND m.kind='text' AND m.seat IN ('lulu','lumei')
    AND (? IS NULL OR m.seat=?) AND json_extract(m.payload,'$.unverified') IS NULL
    AND NOT EXISTS (SELECT 1 FROM assistant_runs r WHERE r.question_id=m.id)
    AND NOT EXISTS (SELECT 1 FROM memory_exclusions x WHERE x.source_id=m.id)
    ORDER BY m.ts DESC,m.id DESC LIMIT 20001`);
  let count = 0;
  for (const row of scan.iterate(start, end, policy.after, subject, subject)) {
    if (++count > 20000) break;
    if (sensitive(row.text) || uncertain.test(row.text)) continue;
    const points = score(q, row.text);
    if (!points) continue;
    rows.push({ id: String(row.id), text: row.text, ts: row.ts, from: row.seat, points });
    rows.sort((a, b) => b.points - a.points || b.ts - a.ts);
    if (rows.length > 3) rows.pop();
  }
  return { rows, partial: count > 20000 || (q.start != null && policy.since > q.start) };
}

export function localAnswer(sql, cards, q, policy, now) {
  if (!q.history) {
    const hits = rankCards(cards.filter(c => !sensitive(c.title)), q).slice(0, 3);
    if (hits.length) return {
      text: hits.map(c => `${SEAT_NAMES[c.subject] ?? "我们"} · ${categories[c.kind]}：${c.title}${c.date && !c.title.includes(c.date) ? ` · ${c.date}` : ""}`).join("\n"),
      sources: hits.map(c => c.sourceId).filter(Boolean),
    };
  }
  if (!q.history && /喜欢|偏好|生日|纪念日|爱吃|爱喝/.test(q.text)) {
    return { text: "没找到匹配的已确认记忆。可以问我“之前说过什么”查原话。", sources: [] };
  }
  if (!policy) return { text: "没有可用的已确认记忆。回查聊天需要两个人在长期记忆里开启本地历史回忆。", sources: [] };
  const { rows, partial } = findHistory(sql, q, policy, now);
  const quotes = rows.map(r => `${q.day(r.ts)} ${SEAT_NAMES[r.from]}说：「${r.text}」`);
  return { text: (quotes.join("\n") || "在已查的授权范围内没找到相关原话。") + (partial ? "\n只查了部分时间范围。" : ""), sources: rows.map(r => r.id) };
}
