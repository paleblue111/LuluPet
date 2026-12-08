// 噜噜信使 · UI 原型（纯前端，无后端）
// 数据是写死的假对话，只用来定界面和交互。所有素材来自 web/assets/manifest.json（catalog.js）。

const C = window.LULU_CATALOG;
const $ = (id) => document.getElementById(id);
const el = (tag, cls, text) => { const n = document.createElement(tag); if (cls) n.className = cls; if (text != null) n.textContent = text; return n; };

const ME = "lulu";
const PARTNER = "lumei";
const AI = "ai";
const NAMES = { lulu: "噜噜", lumei: "噜妹", ai: "小橘" };
const partnerName = () => NAMES[PARTNER];
const aiName = () => NAMES[AI];

/* ---------- 素材 ---------- */
const stickerById = new Map(C.stickers.map((s) => [s.id, s]));
const thumbAtlas = () => C.thumbs;
const asset = (file) => "assets/" + file;

function thumbEl(s, px) {
  const t = thumbAtlas();
  const n = el("span", "thumb");
  const scale = px / t.size;
  const col = s.thumb % t.cols, row = Math.floor(s.thumb / t.cols);
  n.style.width = n.style.height = px + "px";
  n.style.backgroundImage = `url("${asset(t.file)}")`;
  n.style.backgroundSize = `${t.cols * px}px auto`;
  n.style.backgroundPosition = `${-col * t.size * scale}px ${-row * t.size * scale}px`;
  return n;
}

/** 单帧立绘（quiet clip）画到 canvas：顶部头像 / 配对页 / 消息旁的小图。 */
function drawAvatar(canvas, character) {
  const meta = C.avatars[character].quiet;
  const img = new Image();
  img.onload = () => {
    canvas.width = meta.w; canvas.height = meta.h;
    canvas.getContext("2d").drawImage(img, 0, 0);
  };
  img.src = asset(meta.file);
}

/* ---------- 假对话 ---------- */
const now = Date.now();
const min = 60_000;
const ago = (m) => now - m * min;
const R = [
  { day: "昨天" },
  { from: "lumei", kind: "text", text: "今天加班，可能晚点回你消息 🥱", ts: ago(1460) },
  { from: "lulu", kind: "text", text: "没事，我等你。记得吃饭。", ts: ago(1452) },
  { from: "lumei", kind: "sticker", stickerId: "hug", ts: ago(1450) },
  { day: "今天" },
  { from: "lumei", kind: "text", text: "早上好呀！昨晚睡得好吗", ts: ago(305) },
  { from: "lulu", kind: "text", text: "还行，就是梦到你在抢我的奶茶 🧋", ts: ago(302) },
  { from: "lumei", kind: "sticker", stickerId: "chigua", ts: ago(300) },
  { from: "lumei", kind: "sticker", stickerId: "xiaosi", ts: ago(299) },
  { from: "lulu", kind: "heart", ts: ago(180) },
  { from: "lumei", kind: "remind", remind: "water", ts: ago(150) },
  { from: "lumei", kind: "text", text: "下午三点一起喝杯水？☕", ts: ago(92) },
  { replyTo: "今天加班，可能晚点回你消息 🥱", from: "lulu", kind: "text", text: "好，那三点我提醒你。", ts: ago(88) },
  { from: "lumei", kind: "remind", remind: "stand", ts: ago(80), acked: true, ackText: "站起来啦 ✓" },
  { dnd: "busy", until: now + 42 * min, ts: ago(38) },
  { from: "lumei", kind: "text", text: "先忙一会儿，五点左右回来～", ts: ago(36) },
  { from: "lumei", kind: "sticker", stickerId: "sajiao", ts: ago(35) },
];

/* 勿扰期间的攒消息：显示成一条折叠分组 */
R.push({ from: "lumei", kind: "text", text: "我回来啦！", ts: ago(12), queued: true });
R.push({ from: "lumei", kind: "sticker", stickerId: "baibai", ts: ago(11), queued: true });

/* 小橘（AI）的示例消息：一问一答，两个人都看得到 */
R.push({ from: ME, kind: "text", text: "@小橘 周末想带她去喝杯咖啡，有推荐吗？", ts: ago(6) });
R.push({
  from: AI, kind: "text", ts: ago(6) + 20_000,
  text: "有的！周末她想见面的话，可以先去巷子里那家小店：人少、安静，靠窗的位子下午三点有光。\n如果她更喜欢热闹，街角那家新开的也不错，只是要排一会儿队。",
  ai: { model: "deepseek-chat", by: "噜噜" },
});

/* ---------- 渲染 ---------- */
const chatEl = $("chat");
const fmt = (ts) => new Intl.DateTimeFormat("zh-CN", { hour: "2-digit", minute: "2-digit", hour12: false }).format(new Date(ts));

const scrollBottom = () => { chatEl.scrollTo({ top: chatEl.scrollHeight, behavior: "instant" }); };

function renderChat() {
  chatEl.innerHTML = "";
  let queuedGroup = null;

  for (const m of R) {
    if (m.day) { chatEl.append(el("div", "day", m.day)); continue; }
    if (m.dnd) {
      chatEl.append(el("div", "dnd-sep", "勿扰模式 · 忙碌中"));
      queuedGroup = el("div", "dnd-sep", "TA 发的先攒着");
      continue;
    }
    if (m.queued && queuedGroup) { chatEl.append(queuedGroup); queuedGroup = null; }
    chatEl.append(rowEl(m));
  }
  scrollBottom();
  // 表情图加载完会把列表撑高，滚回底部（只跟着用户看最新一条）
  for (const img of chatEl.querySelectorAll("img")) {
    if (!img.complete) img.addEventListener("load", scrollBottom, { once: true });
  }
  setTimeout(scrollBottom, 300);
  setTimeout(scrollBottom, 1200);
}

function miniAvatar() {
  const n = el("img", "mini");
  n.src = asset(C.avatars[PARTNER].quiet.file);
  n.alt = partnerName();
  return n;
}

/** 小橘（AI）的一行：左边固定小橘头像，气泡上方标「小橘」和是谁问的。 */
function aiRowEl(m) {
  const row = el("div", "row theirs ai");
  const av = el("span", "mini ai-avatar", "🍊");
  av.setAttribute("aria-hidden", "true");
  row.append(av);

  const wrap = el("div", "meta");
  const name = el("div", "ai-name");
  name.append(document.createTextNode(aiName()));
  if (m.ai?.by) name.append(el("span", "tag", `${NAMES[m.ai.by] ?? m.ai.by}问的`));
  if (m.ai?.model) name.append(el("span", "tag", m.ai.model));
  wrap.append(name);

  const b = el("div", "bubble ai-bubble", m.text);
  wrap.append(b, el("span", "time", fmt(m.ts)));
  row.append(wrap);
  return row;
}

function rowEl(m) {
  if (m.from === AI) return aiRowEl(m);
  const mine = m.from === ME;

  if (m.kind === "remind") {
    const water = (m.remind ?? "water") === "water";
    const s = el("div", "sys");
    s.append(
      el("span", null, water ? "💧" : "🧍"),
      el("span", null, `${mine ? "你叫" : partnerName() + "叫你"}${water ? "喝水" : "起来动动"}`),
    );
    if (m.acked) {
      s.append(el("span", null, m.ackText ?? (water ? "喝了 ✓" : "站起来啦 ✓")));
    } else {
      const ack = el("span", "ack");
      const okBtn = el("button", null, water ? "喝了" : "站起来啦");
      const laterBtn = el("button", null, "等会儿");
      const accept = (text) => {
        m.acked = true; m.ackText = text + " ✓";
        okBtn.disabled = laterBtn.disabled = true;
        okBtn.textContent = m.ackText;
        laterBtn.remove();
        toast("回执已发出");
      };
      okBtn.onclick = () => accept(water ? "喝了" : "站起来啦");
      laterBtn.onclick = () => accept("等会儿");
      ack.append(okBtn, laterBtn);
      s.append(ack);
    }
    return s;
  }

  const row = el("div", "row " + (mine ? "mine" : "theirs"));
  if (!mine) row.append(miniAvatar());

  if (m.kind === "heart") {
    const b = el("div", "bubble heart-bubble");
    b.append(el("span", null, "❤️"));
    row.append(b, el("span", "time", fmt(m.ts)));
    return row;
  }

  const wrap = el("div", "meta");
  if (m.replyTo) wrap.append(el("div", "reply-quote", "回复：" + m.replyTo));

  if (m.kind === "sticker") {
    const s = stickerById.get(m.stickerId);
    const b = el("div", "bubble sticker");
    if (s) {
      const img = el("img");
      img.src = asset(s.file); img.alt = s.label; img.loading = "lazy";
      b.append(img);
    }
    wrap.append(b, el("span", "time", fmt(m.ts)));
    row.append(wrap);
    return row;
  }

  const b = el("div", "bubble", m.text);
  wrap.append(b, el("span", "time", fmt(m.ts)));
  row.append(wrap);
  return row;
}

/* ---------- 顶部 / 状态条 ---------- */
const onlineDot = $("online-dot");
const partnerSub = $("partner-sub");
let online = true;
function renderPresence() {
  onlineDot.classList.toggle("off", !online);
  partnerSub.textContent = online ? "在线 · 想你了" : "离线 · 2 小时前见过";
}

function tickClock() {
  const t = new Date(Date.now() + 0);   // TA 那边（原型里同一个时区）
  $("time-text").textContent = new Intl.DateTimeFormat("zh-CN", { hour: "2-digit", minute: "2-digit", hour12: false }).format(t);
}
setInterval(tickClock, 10_000);
tickClock();

/* ---------- 发送 ---------- */
const input = $("input");
const sendBtn = $("send-btn");
input.addEventListener("input", () => { sendBtn.disabled = input.value.trim() === ""; });
input.addEventListener("keydown", (e) => { if (e.key === "Enter" && !e.isComposing) sendText(); });
sendBtn.onclick = sendText;

function sendText() {
  const text = input.value.trim();
  if (!text) return;
  pushMessage({ from: ME, kind: "text", text, ts: Date.now() });
  const asking = asksAI(text);
  input.value = ""; sendBtn.disabled = true;
  setAiMode(false);
  if (asking) askAI(text);
  else fakeReply();
}

/** 这句话是不是在问小橘：点着 🍊 发的，或者正文里 @小橘 / @ai / @AI。 */
function asksAI(text) {
  return aiMode || /@(小橘|ai|AI)\b|@小橘/.test(text);
}

function pushMessage(m) {
  R.push(m);
  chatEl.append(rowEl(m));
  scrollBottom();
}

$("heart-btn").onclick = () => {
  pushMessage({ from: ME, kind: "heart", ts: Date.now() });
  toast("爱心送到啦 ❤️");
  fakeReply();
};

/* ---------- 问小橘（AI，聊天里的第三位） ---------- */
let aiMode = false;

function setAiMode(on) {
  aiMode = on;
  $("ai-btn").setAttribute("aria-pressed", String(on));
  $("ai-banner").hidden = !on;
  input.placeholder = on ? "问小橘点什么…" : `给${partnerName()}说点什么…`;
  if (on) input.focus();
}
$("ai-btn").onclick = () => setAiMode(!aiMode);
$("ai-banner-x").onclick = () => setAiMode(false);

/** 假装流式输出：先占位，然后逐字写满。真实现里这里是服务端的 SSE。 */
const FAKE_AI = [
  "听起来不错呀。两个人一起用的小工具，先把「每天都会打开」的那件事做顺，剩下的慢慢来。",
  "我记下了。等你们定好界面，我可以再帮你们想想文案和提醒的语气。",
  "这个我站你们这边：只属于两个人的东西，不用考虑别人怎么看，按你们习惯的来就好。",
];

function askAI(question) {
  const reply = FAKE_AI[Math.floor(Math.random() * FAKE_AI.length)];
  const msg = { from: AI, kind: "text", ts: Date.now(), text: "", ai: { model: aiModel, by: ME }, streaming: true };
  const row = aiRowEl(msg);
  const bubble = row.querySelector(".bubble");
  const cursor = el("span", "cursor");
  bubble.append(cursor);
  chatEl.append(row);
  scrollBottom();
  R.push(msg);

  let i = 0;
  const timer = setInterval(() => {
    i += 1;
    msg.text = reply.slice(0, i);
    bubble.textContent = msg.text;
    bubble.append(cursor);
    scrollBottom();
    if (i >= reply.length) {
      clearInterval(timer);
      cursor.remove();
      msg.streaming = false;
      // 模拟：TA 也看到了，可能会接一句
      if (Math.random() < 0.5) setTimeout(() => {
        pushMessage({ from: PARTNER, kind: "text", text: "小橘说得对 😄", ts: Date.now() });
      }, 1200);
    }
  }, 28);
}

const TYPING = $("typing");
let replyTimer = 0;
function fakeReply() {
  clearTimeout(replyTimer);
  TYPING.hidden = false;
  replyTimer = setTimeout(() => {
    TYPING.hidden = true;
    pushMessage({ from: PARTNER, kind: "text", text: "收到～", ts: Date.now() });
  }, 1400 + Math.random() * 900);
}

/* ---------- 表情面板 ---------- */
const SHEETS = { sticker: $("sticker-sheet"), dnd: $("dnd-sheet"), profile: $("profile-sheet") };
const SCRIM = $("scrim");

function openSheet(name) {
  SCRIM.hidden = false;
  SCRIM.classList.remove("over-settings");
  SCRIM.onclick = closeSheets;
  $("drawer").classList.remove("open");   // 抽屉和底部面板不同时开
  for (const [k, s] of Object.entries(SHEETS)) s.hidden = k !== name;
  if (name === "sticker") renderStickerSheet("");
}
function closeSheets() {
  for (const s of Object.values(SHEETS)) s.hidden = true;
  $("drawer").classList.remove("open");
  // 设置页开着时，遮罩留给它
  SCRIM.hidden = document.getElementById("settings-page").hidden;
}
SCRIM.onclick = closeSheets;

const quickBar = C.defaultFavorites.slice(0, 8);
const search = $("sticker-search");
search.addEventListener("input", () => renderStickerSheet(search.value));
search.addEventListener("keydown", (e) => { if (e.key === "Escape") { search.value = ""; renderStickerSheet(""); } });

/** 搜表情：名字 / 拼音 / 首字母 / 分组 / 关键词（与 LuluPet StickerSearch 的层级规则一致）。 */
function searchStickers(q) {
  const nq = q.normalize("NFKC").toLowerCase().replace(/[^\p{L}\p{N}]/gu, "");
  if (!nq) return null;
  const groupTitle = (g) => (C.stickerGroups.find((x) => x.id === g)?.title ?? "其他").normalize("NFKC").toLowerCase().replace(/[^\p{L}\p{N}]/gu, "");
  const out = [];
  for (const s of C.stickers) {
    const label = s.label.normalize("NFKC").toLowerCase().replace(/[^\p{L}\p{N}]/gu, "");
    const py = s.pinyin.replace(/ /g, "");
    const initials = s.initials;
    let tier = null;
    if (label === nq) tier = 0;
    else if (label.startsWith(nq)) tier = 1;
    else if (label.includes(nq)) tier = 2;
    else if (initials.startsWith(nq)) tier = 3;
    else if (py.startsWith(nq)) tier = 4;
    else if (initials.includes(nq)) tier = 5;
    else if (groupTitle(s.group).includes(nq) || (s.keywords || []).some((k) => k.includes(q))) tier = 6;
    if (tier !== null) out.push({ s, tier });
  }
  return out.sort((a, b) => a.tier - b.tier || a.s.label.localeCompare(b.s.label, "zh")).map((x) => x.s);
}

const quickEl = $("sticker-quick");
const mainEl = $("sticker-main");

function renderStickerSheet(query) {
  quickEl.innerHTML = ""; mainEl.innerHTML = "";
  const results = searchStickers(query || "");
  if (results) {
    const head = el("div", "st-section", "");
    head.append(el("span", null, `搜索结果 · ${results.length}`));
    mainEl.append(head);
    if (!results.length) { mainEl.append(el("div", "st-none", "没找到这个表情，换个名字或拼音试试～")); return; }
    mainEl.append(stickerGrid(results));
    return;
  }

  const qh = el("div", "st-section", "");
  qh.append(el("span", null, "快捷栏"), el("span", null, "设置里可以换"));
  quickEl.append(qh, stickerGrid(quickBar.map((id) => stickerById.get(id)), true));

  const recent = ["hug", "chigua", "xiaosi", "sajiao"].map((id) => stickerById.get(id));
  mainEl.append(el("div", "st-section", ""));
  mainEl.lastChild.append(el("span", null, "常用"));
  mainEl.append(stickerGrid(recent));

  for (const g of C.stickerGroups) {
    const list = C.stickers.filter((s) => s.group === g.id);
    if (!list.length) continue;
    const h = el("div", "st-section", "");
    h.append(el("span", null, g.title));
    mainEl.append(h, stickerGrid(list));
  }
}

function stickerGrid(list, quick) {
  const grid = el("div", "st-grid" + (quick ? " quick" : ""));
  for (const s of list) {
    if (!s) continue;
    const btn = el("button", "st-item" + (quick ? " quick-item" : ""));
    btn.type = "button";
    btn.title = s.label;
    btn.append(thumbEl(s, quick ? 34 : 44), el("small", null, s.label));
    btn.onclick = () => {
      closeSheets();
      pushMessage({ from: ME, kind: "sticker", stickerId: s.id, ts: Date.now() });
      fakeReply();
    };
    grid.append(btn);
  }
  return grid;
}

$("sticker-btn").onclick = () => openSheet("sticker");
$("sticker-close").onclick = closeSheets;

/* ---------- TA 的资料卡 ---------- */
$("avatar-btn").onclick = () => openSheet("profile");
$("profile-close").onclick = closeSheets;
$("profile-nudge").onclick = () => {
  closeSheets();
  pushMessage({ from: ME, kind: "remind", remind: "water", ts: Date.now() });
  toast("叫 TA 喝水啦");
};
$("profile-heart").onclick = () => {
  closeSheets();
  pushMessage({ from: ME, kind: "heart", ts: Date.now() });
  toast("爱心送到啦 ❤️");
};

/* ---------- 勿扰 ---------- */
let dnd = { mood: null, until: 0 };
const MOODS = { angry: "生气中", busy: "忙碌中", rest: "休息中", none: "不说原因" };
let draftMood = null, draftMin = null;

$("dnd-chip").onclick = () => openSheet("dnd");
$("dnd-open").onclick = () => { $("drawer").classList.remove("open"); openSheet("dnd"); };
$("dnd-close").onclick = closeSheets;
$("dnd-cancel").onclick = closeSheets;

for (const b of $("mood-row").children) {
  b.onclick = () => {
    draftMood = draftMood === b.dataset.mood ? null : b.dataset.mood;
    for (const x of $("mood-row").children) x.setAttribute("aria-pressed", String(x.dataset.mood === draftMood));
    updateDndOk();
  };
}
for (const b of $("dur-row").children) {
  b.onclick = () => {
    draftMin = draftMin === +b.dataset.min ? null : +b.dataset.min;
    for (const x of $("dur-row").children) x.setAttribute("aria-pressed", String(+x.dataset.min === draftMin));
    updateDndOk();
  };
}
function updateDndOk() { $("dnd-ok").disabled = !(draftMood && draftMin); }

$("dnd-ok").onclick = () => {
  dnd = { mood: draftMood, until: Date.now() + draftMin * min };
  closeSheets();
  renderDnd();
  toast("勿扰已开启，TA 的消息先攒着");
};

function renderDnd() {
  const chip = $("dnd-chip");
  const on = dnd.until > Date.now();
  chip.hidden = !on;
  $("dnd-summary").textContent = on ? `${MOODS[dnd.mood]} · ${fmt(dnd.until)} 结束` : "关着";
  $("dnd-summary").style.color = on ? "var(--accent-deep)" : "";
  if (on) $("dnd-chip-text").textContent = `${MOODS[dnd.mood]} · ${fmt(dnd.until)} 结束`;
}
setInterval(renderDnd, 30_000);

/* ---------- 小工具抽屉 ---------- */
const drawer = $("drawer");
$("drawer-btn").onclick = () => {
  for (const s of Object.values(SHEETS)) s.hidden = true;
  drawer.classList.add("open");
  SCRIM.hidden = false;
};
$("drawer-close").onclick = closeSheets;
$("settings-link").onclick = () => openSettings();

/* ---------- 设置页 ---------- */
const SETTINGS = $("settings-page");

function openSettings() {
  closeSheets();
  SETTINGS.hidden = false;
  void SETTINGS.offsetHeight;      // 强制回流，让 transform 有起点（rAF 在后台标签页不跑）
  SETTINGS.classList.add("open");
}
function closeSettings() {
  SETTINGS.classList.remove("open");
  setTimeout(() => { SETTINGS.hidden = true; }, 240);
}
$("settings-back").onclick = closeSettings;
$("set-me").onclick = () => { closeSettings(); toast("自己资料页还没做"); };
$("set-partner").onclick = () => { closeSettings(); openSheet("profile"); };
$("set-copy-code").onclick = () => {
  const code = "K7M2 9PQA XR4T 8WND 3HFJ 6LBC";
  navigator.clipboard?.writeText(code).then(() => toast("配对码已复制"), () => toast(code));
};
$("set-unpair").onclick = () => {
  if (confirm("解除配对后，这台设备就看不到 TA 的消息了。确定吗？")) {
    closeSettings();
    $("pairing").classList.remove("gone");
    sessionStorage.removeItem("proto-paired");
    toast("已解除配对");
  }
};

// 服务器地址：改完失焦就「重连」
$("set-server").addEventListener("blur", () => {
  const v = $("set-server").value.trim();
  const ok = /^https?:\/\/.+/.test(v);
  $("set-conn").textContent = ok ? "已连接 · 延迟 42 ms" : "地址格式不对，需要 https:// 开头";
  $("set-conn-dot").className = "dot " + (ok ? "ok" : "bad");
  if (ok) toast("已保存，正在重新连接");
});

// 小橘开关
$("set-ai-on").onchange = (e) => {
  $("ai-btn").hidden = !e.target.checked;
  toast(e.target.checked ? "小橘回来了" : "小橘已关掉，聊天里看不到它了");
};

/** 设置页里的单选面板（模型 / 额度 / 免打扰时段 / 导出）。 */
function pickSheet({ title, hint, items, current, onPick }) {
  const sheet = el("section", "sheet pick-sheet");
  sheet.innerHTML = "";
  sheet.append(el("div", "grabber"));
  const head = el("div", "sheet-head");
  head.append(el("h2", null, title));
  const close = el("button", "sheet-close", "✕");
  close.type = "button";
  head.append(close);
  sheet.append(head);

  const body = el("div", "sheet-body");
  if (hint) body.append(el("p", "hint", hint));
  const list = el("div", "pick-list");
  for (const it of items) {
    const b = el("button", "pick-item");
    b.type = "button";
    b.setAttribute("aria-pressed", String(it.value === current()));
    b.append(el("span", null, it.label));
    if (it.note) b.append(el("small", null, it.note));
    b.onclick = () => {
      for (const x of list.children) x.setAttribute("aria-pressed", String(x === b));
      onPick(it.value);
    };
    list.append(b);
  }
  body.append(list);
  sheet.append(body);
  $("screen").append(sheet);

  const dismiss = () => {
    sheet.remove();
    SCRIM.classList.remove("over-settings");
    SCRIM.hidden = !SETTINGS.hidden;   // 设置页还开着就保留遮罩
    SCRIM.onclick = closeSheets;
  };
  close.onclick = dismiss;
  SCRIM.hidden = false;
  SCRIM.classList.add("over-settings");
  SCRIM.onclick = dismiss;
}

let aiModel = "deepseek-chat";
let aiApi = "chat";

/* 从地址读模型列表：GET {url} → {data:[{id, ...}]}（OpenAI 兼容的 /models 格式）。
   真实现里由服务器转发，key 不出服务器；原型里点「编辑」后失焦就假装读一次。 */
const AI_MODELS = [
  { id: "deepseek-chat", note: "文字 + 图片", ctx: "64k" },
  { id: "deepseek-vl2", note: "多模态", ctx: "32k" },
  { id: "gpt-4o", note: "多模态", ctx: "128k" },
];

let aiModelList = AI_MODELS.slice();

$("set-ai-url-edit").onclick = () => {
  const wrap = $("set-ai-url-wrap");
  wrap.hidden = !wrap.hidden;
  if (!wrap.hidden) {
    // 用容器自己滚，别用 scrollIntoView：它会把手机外框横向滚乱
    const body = SETTINGS.querySelector(".set-body");
    body.scrollTop += wrap.getBoundingClientRect().top - body.getBoundingClientRect().top - 120;
    $("set-ai-url").focus({ preventScroll: true });
  }
};
$("set-ai-url").addEventListener("blur", () => {
  const v = $("set-ai-url").value.trim();
  if (!/^https?:\/\/.+/.test(v)) { $("set-ai-model-note").textContent = "地址格式不对，需要 http(s)://"; return; }
  // 假装读到了列表：按地址里出现的关键词换一套
  const host = v.replace(/^https?:\/\//, "").split("/")[0];
  if (host.includes("openai")) aiModelList = [{ id: "gpt-4o", note: "多模态", ctx: "128k" }, { id: "gpt-4o-mini", note: "便宜", ctx: "128k" }, { id: "o4-mini", note: "推理", ctx: "200k" }];
  else if (host.includes("ollama") || host.includes("localhost")) aiModelList = [{ id: "llava", note: "本地多模态", ctx: "4k" }, { id: "qwen2.5-vl", note: "本地多模态", ctx: "32k" }];
  else aiModelList = AI_MODELS.slice();
  $("set-ai-model-note").textContent = `已从地址读到 ${aiModelList.length} 个多模态模型`;
  if (!aiModelList.some((m) => m.id === aiModel)) { aiModel = aiModelList[0].id; $("set-ai-model").textContent = aiModel; }
  toast("模型列表已更新");
});

$("set-ai-model").onclick = () => pickSheet({
  title: "用哪个模型",
  hint: "列表是从上面的地址读来的。API key 在服务器上，不在这里填。",
  items: aiModelList.map((m) => ({ value: m.id, label: m.id, note: `${m.note} · ${m.ctx}` })),
  current: () => aiModel,
  onPick: (v) => { aiModel = v; $("set-ai-model").textContent = v; toast("小橘换成 " + v + " 了"); },
});

const API_LABELS = { chat: "Chat Completions", response: "Responses" };
$("set-ai-api").onclick = () => pickSheet({
  title: "用哪种接口",
  hint: "两种都是 OpenAI 兼容协议。按服务器支持哪种选，选错了会连不上。",
  items: [
    { value: "chat", label: "Chat Completions", note: "/v1/chat/completions" },
    { value: "response", label: "Responses", note: "/v1/responses" },
  ],
  current: () => aiApi,
  onPick: (v) => {
    aiApi = v;
    $("set-ai-api").textContent = API_LABELS[v];
    $("set-ai-api-note").textContent = v === "chat" ? "按模型的默认接口走" : "用新版 Responses 接口";
    toast("接口换成 " + API_LABELS[v]);
  },
});

$("set-ai-quota").onclick = () => toast("额度不限（设置里固定为不限）");

$("set-quiet-hours").onclick = () => pickSheet({
  title: "免打扰时段",
  hint: "这段时间不发通知，消息照常收，打开 App 就能看到。",
  items: [
    { value: "off", label: "关掉" },
    { value: "23-8", label: "23:00 – 08:00", note: "睡个好觉" },
    { value: "22-7", label: "22:00 – 07:00" },
    { value: "0-9", label: "00:00 – 09:00" },
  ],
  current: () => document.body.dataset.quiet ?? "23-8",
  onPick: (v) => {
    document.body.dataset.quiet = v;
    $("set-quiet-hours").textContent = v === "off" ? "关掉" : ({ "23-8": "23:00 – 08:00", "22-7": "22:00 – 07:00", "0-9": "00:00 – 09:00" }[v] ?? v);
    toast("免打扰时段已保存");
  },
});

$("set-export").onclick = () => pickSheet({
  title: "导出聊天记录",
  hint: "导出的文件只存在你选的地方，不会上传。",
  items: [
    { value: "json", label: "全部记录（JSON）", note: "最完整" },
    { value: "txt", label: "纯文本", note: "好读" },
    { value: "md", label: "按天整理（Markdown）", note: "像一本日记" },
  ],
  current: () => "json",
  onPick: (v) => { closeSheets(); toast("导出已开始（原型：没有真文件）"); },
});

$("set-clear-local").onclick = () => {
  if (confirm("只清理这台手机上的记录，服务器上的还在。TA 那边的也不受影响。")) toast("本机记录已清理");
};

$("set-quickbar").onclick = () => { closeSheets(); openSheet("sticker"); toast("在表情面板里右键任意表情就能调整快捷栏"); };

$("set-heart-anim").onchange = (e) => toast(e.target.checked ? "爱心会有动画" : "爱心不播动画了");
$("set-read-receipt").onchange = (e) => toast(e.target.checked ? "已读回执开着" : "已读回执已关（对方也看不到你的）");
$("set-sound").onchange = (e) => toast(e.target.checked ? "新消息会响一下" : "静音了");
$("set-vibrate").onchange = (e) => toast(e.target.checked ? "会震动" : "不震动了");

/* 番茄钟：真倒计时，先跑专注 25 分钟 */
let pomo = { phase: "focus", left: 25 * 60, running: false, timer: 0 };
const POMO_LEN = { focus: 25 * 60, break: 5 * 60 };
function pomoRender() {
  const m = Math.floor(pomo.left / 60), s = pomo.left % 60;
  const clock = $("pomo-clock");
  clock.textContent = `${String(m).padStart(2, "0")}:${String(s).padStart(2, "0")}`;
  clock.classList.toggle("break", pomo.phase === "break");
  $("pomo-state").textContent = pomo.phase === "focus" ? "专注 25 分钟" : "休息 5 分钟";
  $("pomo-btn").textContent = pomo.running ? "暂停" : (pomo.left < POMO_LEN[pomo.phase] ? "继续" : "开始");
  const total = POMO_LEN[pomo.phase];
  $("pomo-fill").style.width = `${((total - pomo.left) / total) * 100}%`;
}
$("pomo-btn").onclick = () => {
  pomo.running = !pomo.running;
  clearInterval(pomo.timer);
  if (pomo.running) {
    pomo.timer = setInterval(() => {
      pomo.left--;
      if (pomo.left <= 0) {
        clearInterval(pomo.timer);
        const wasFocus = pomo.phase === "focus";
        pomo.phase = wasFocus ? "break" : "focus";
        pomo.left = POMO_LEN[pomo.phase];
        pomo.running = false;
        toast(wasFocus ? "专注结束，休息 5 分钟吧 🍵" : "休息结束，继续加油！");
      }
      pomoRender();
    }, 1000);
  }
  pomoRender();
};

/* ---------- 配对页 ---------- */
for (const b of document.querySelectorAll(".seat")) {
  b.onclick = () => { for (const x of document.querySelectorAll(".seat")) x.setAttribute("aria-pressed", String(x === b)); };
}
$("pair-go").onclick = enterChat;
$("pair-skip").onclick = enterChat;
function enterChat() {
  $("pairing").classList.add("gone");
  sessionStorage.setItem("proto-paired", "1");
  toast("配对成功（原型：假数据）");
}
// 原型里刷新不用每次重新配对
if (sessionStorage.getItem("proto-paired")) $("pairing").classList.add("gone");

/* ---------- toast ---------- */
let toastTimer = 0;
function toast(text) {
  const t = $("toast");
  t.textContent = text; t.hidden = false;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => { t.hidden = true; }, 1800);
}

/* ---------- 启动 ---------- */
drawAvatar($("partner-avatar"), PARTNER);
drawAvatar($("my-avatar"), ME);
drawAvatar($("pair-avatar-a"), "lulu");
drawAvatar($("pair-avatar-b"), "lumei");
drawAvatar($("profile-avatar"), PARTNER);
renderChat();
renderPresence();
renderDnd();
pomoRender();

// 原型里的「在线状态」每隔一会儿晃一下，方便看两种样子
setInterval(() => { online = !online; renderPresence(); }, 20_000);
