// Дані й формат для сайту «Поряд». Афіша — та сама, що бачить гість у застосунку: публічні RPC
// (discover_events, event_cards_by_ids, event_safety) з publishable-ключем, як у worker/. Модуль без побічних
// дій при імпорті: правила назв, дат і згортання перевіряє `node tools/site_test.mjs`.

// Проєкт Supabase: сайт з локальної машини (`wrangler dev --env dev`, будь-який локальний сервер) ходить у dev, решта —
// у prod. Локальна — localhost, 127.0.0.1, емулятор Android (10.0.2.2) і телефон у тій самій мережі (10.*, 192.168.*,
// 172.16–31.*). Воркер і node-скрипти location не мають: воркер передає свій із wrangler.toml, скрипти — prod.
const PROD = { url: "https://tzdogzdvctlumsqlqskr.supabase.co", key: "sb_publishable_RoY0wFzTOcXlmOIYC0UE-w_fOt5rXPq" };
const DEV = { url: "https://ojadoyxeahepycpmjuvf.supabase.co", key: "sb_publishable_J56z68XYw4Qn1nuivKO1Dw_zEb2zaEu" };
const LOCAL = /^(localhost|127\.0\.0\.1|10\.\d+\.\d+\.\d+|192\.168\.\d+\.\d+|172\.(1[6-9]|2\d|3[01])\.\d+\.\d+)$/;
export const SUPABASE = LOCAL.test(globalThis.location?.hostname ?? "") ? DEV : PROD;
// Мітки джерела: ct — кампанія App Store Connect (Analytics → Campaigns, pt — наш акаунт), utm — звіт Play Console.
// Сайт — ct=site, сторінки подій (worker/) — event, QR і /app — qr, банер Safari — banner.
export const APP_STORE_URL = "https://apps.apple.com/app/apple-store/id6813543772?pt=129478154&ct=site&mt=8";
// Google Play: публічний з 21.10.2026. false ховає значки Google Play, «iPhone і Android» і QR для Android
// (після зміни — підняти ?v=N і викласти сайт і worker).
const PLAY_LIVE = true;
export const playUrl = (campaign) => PLAY_LIVE ? `https://play.google.com/store/apps/details?id=app.poriad.android&referrer=utm_source%3Dporiad.app%26utm_campaign%3D${campaign}` : "";
export const PLAY_URL = playUrl("site");

/** `HomeLocation.covered` (core/domain Rules.kt): центр міста; вікно — ±0.15° широти й ±0.25° довготи, як перша мапа. */
export const CITIES = [
  { name: "Київ", lat: 50.4501, lng: 30.5234, in: "Києві", of: "Києва", slug: "kyiv" },
  { name: "Львів", lat: 49.8397, lng: 24.0297, in: "Львові", of: "Львова", slug: "lviv" },
  { name: "Одеса", lat: 46.4825, lng: 30.7233, in: "Одесі", of: "Одеси", slug: "odesa" },
  { name: "Дніпро", lat: 48.4647, lng: 35.0462, in: "Дніпрі", of: "Дніпра", slug: "dnipro" },
  { name: "Харків", lat: 49.9935, lng: 36.2304, in: "Харкові", of: "Харкова", slug: "kharkiv" },
];
export const cityOf = (name) => CITIES.find((c) => c.name === name) ?? CITIES[0];
/** Коли застосунок нагадає про збережену афішу: напередодні о 18:00 за годинником міста (`ReminderRules.plan`), мс. */
export function eveOf({ starts_at, time_zone }) {
  const start = new Date(starts_at), [h, m] = timeOf(start, time_zone || "Europe/Kyiv").split(":").map(Number);
  return +start - ((h + 6) * 60 + m) * 6e4;
}
/** Канал міста з добіркою дня (tools/telegram.md). */
export const channelOf = ({ slug }) => `https://t.me/poriad_${slug}`;

/** Святкова назва: так продавці підписують новорічні вистави, різдвяні концерти, вертепи. */
export const HOLIDAY = /новоріч|новий рік|нового року|new year|різдв|christmas|xmas|коляд|щедрів|вертеп|святий миколай|святого миколая|ялин|санта|santa|сніго|грінч|grinch|дід мороз|зимов/i;
/**
 * Кінець святкового сезону (9 січня, 00:00 за Києвом), якщо `now` у сезоні (з 15 листопада), інакше null. Поза сезоном
 * святкових розділів на сайті нема (worker/README.md, «Святковий сезон»).
 */
export function holidayEnd(now) {
  const kyiv = new Date(+now + 2 * 36e5); // з листопада по січень Київ — UTC+2
  const [y, m, d] = [kyiv.getUTCFullYear(), kyiv.getUTCMonth(), kyiv.getUTCDate()];
  if (m === 0 && d < 9) return new Date(`${y}-01-09T00:00:00+02:00`);
  if (m === 11 || (m === 10 && d >= 15)) return new Date(`${y + 1}-01-09T00:00:00+02:00`);
  return null;
}

/** Підписи категорій — як у застосунку. Порядок — що частіше трапляється в афіші. */
export const CATEGORIES = {
  music: "Музика", art: "Мистецтво", comedy: "Стендап", kids: "Дітям", social: "Зустрічі", games: "Ігри",
  sport: "Спорт", food: "Їжа", outdoors: "Природа", tours: "Екскурсії", conference: "Конференції",
};
/** Ті самі відтінки, що `--cat-*` у tokens.css: мапа малює на canvas і CSS-змінних не бачить. */
export const CATEGORY_COLORS = {
  music: "#6D4AC9", sport: "#0F7F73", art: "#C43B6B", food: "#C96A1E", games: "#2F63C4", outdoors: "#3E7D3A",
  social: "#B8562F", comedy: "#A07813", kids: "#1F8A8A", tours: "#5F7F1F", conference: "#933FA8",
};

async function rpc(name, body, db = SUPABASE) {
  const response = await fetch(`${db.url}/rest/v1/rpc/${name}`, {
    method: "POST",
    headers: { apikey: db.key, "content-type": "application/json" },
    body: JSON.stringify(body),
  });
  if (!response.ok) throw new Error(`${name}: ${response.status}`);
  return response.json();
}

/**
 * Афіша міста: індекс усіх майбутніх подій (дати й категорії фільтруємо на місці — миттєво) і перші картки.
 * Текст шукає сервер: він бачить ще опис і адресу, яких в індексі нема.
 */
export async function discover(city, { text = null, cards = 24, category = null, from = null, to = null, db = SUPABASE } = {}) {
  const data = await rpc("discover_events", discoverArgs(city, { text, cards, category, from, to }), db);
  return { index: data.index.map(toEntry), cards: data.cards };
}
export function discoverArgs(city, { text = null, cards = 24, category = null, from = null, to = null } = {}) {
  const c = cityOf(city);
  return { p_south: c.lat - 0.15, p_west: c.lng - 0.25, p_north: c.lat + 0.15, p_east: c.lng + 0.25,
    p_text: text || null, p_cards: cards, p_category: category, p_from: from, p_to: to };
}

/**
 * Афіша міста для головної: з кешу воркера (`/api/week`, worker/index.mjs), бо холодний запит у базу на prod іде 3+ с.
 * Де воркера нема (локальний сервер, Pages напряму) чи він не відповів — той самий запит у базу.
 */
export async function discoverWeek(city) {
  try {
    const response = await fetch(`/api/week?city=${encodeURIComponent(city)}`);
    if (response.ok) {
      const data = await response.json();
      return { index: data.index.map(toEntry), cards: data.cards };
    }
  } catch { /* воркер недоступний — далі напряму */ }
  return discover(city, { cards: 24 });
}

// lat і lng — null у події з адресою лише для учасників (20261207120000): у списках вона є, на мапі — ні (`onMap`).
// 15-та позиція — 1 у закріпленої (docs/promo-pins-2026-11.md); база до 20261204120000 її не віддає.
// 16-та — щабель видачі (20261205120000_feed_tiers), див. tierFirst.
export const toEntry = ([id, lat, lng, category, startsAt, tz, title, origin, source, capacity, count, , , , pinned, tier]) =>
  ({ id, lat, lng, category, startsAt, tz: tz || "Europe/Kyiv", title, origin, source, capacity, count, pinned: pinned === 1, tier });

export const onMap = (e) => e.lat != null && e.lng != null;

/**
 * «Адреса — лише учасникам» (20261207120000): гостю сервер шле порожню адресу, а координати — центр грубої клітинки, не
 * місце. Тож ні мітки, ні маршруту, ні геоданих; як `Event.addressLocked` у застосунку.
 */
export const addressLocked = (e) => Boolean(e?.address_hidden) && !e.address;
export const lockedAddressText = (e) => (e.approval_required
  ? "Адресу покажемо, щойно організатор підтвердить участь" : "Адресу покажемо, щойно запишетеся");

/**
 * Аналітика сайту (docs/analytics.md, «Кабінет на сайті»): подія — на свою адресу `/api/t`, далі її шле воркер
 * (worker/track.mjs, там і словник). Без id людей, імен і текстів; браузер із «не стежити» (GPC, DNT) не шле нічого.
 */
export function track(name, props = {}) {
  try {
    if (navigator.globalPrivacyControl || navigator.doNotTrack === "1") return;
    const device = localStorage.getItem("poriad.device") ?? crypto.randomUUID();
    localStorage.setItem("poriad.device", device);
    fetch("/api/t", { method: "POST", keepalive: true, headers: { "content-type": "application/json" },
      body: JSON.stringify({ name, device, props: { ...props, mobile: matchMedia("(max-width: 767px)").matches } }) }).catch(() => {});
  } catch { /* приватне вікно без сховища — без аналітики */ }
}

/** Картки за id, до сотні за раз (стеля RPC). */
export async function cardsByIds(ids, db = SUPABASE) {
  const out = [];
  for (let i = 0; i < ids.length; i += 100) out.push(...await rpc("event_cards_by_ids", { p_ids: ids.slice(i, i + 100) }, db));
  return out;
}

export const eventSafety = (id) => rpc("event_safety", { p_event_id: id });

// ---- Назва. Порт `TitleRules` (core/domain): капс — у «Кожне Слово З Великої», лапки — «ялинки», апостроф — ’.

const SHOUT_MIN_LETTERS = 5;
const SMALL_WORDS = new Set(["і", "й", "та", "а", "але", "або", "чи", "в", "у", "на", "з", "зі", "із", "до", "від", "по", "за", "про", "при", "під", "над", "без", "для", "між", "через"]);
const isLetter = (c) => /\p{L}/u.test(c);
const isLower = (c) => c !== c.toUpperCase() && c === c.toLowerCase();
const isLetterOrDigit = (c) => /[\p{L}\p{N}]/u.test(c);
const isWordChar = (c) => isLetterOrDigit(c) || c === "'" || c === "’" || c === "ʼ" || c === "-";

/**
 * Назва на картці: «Йдемо разом: Концерт» — без префікса, як `Event.cardTitle` у застосунку (DESIGN.md, головна);
 * шторка й сторінка події лишають повну. Картки не несуть companion_of, тож упізнаємо збір за префіксом від бази.
 */
const TOGETHER = "Йдемо разом: ";
export const cardTitle = (card) =>
  displayTitle(card.origin === "community" && String(card.title ?? "").startsWith(TOGETHER) ? card.title.slice(TOGETHER.length) : card.title);

export function displayTitle(title) {
  return apostrophes(quotes(isShouting(title) ? capitalized(title) : title));
}

function isShouting(title) {
  let letters = 0;
  for (const c of title) if (isLetter(c)) { if (isLower(c)) return false; letters++; }
  return letters >= SHOUT_MIN_LETTERS;
}

function capitalized(title) {
  const chars = [...title];
  let out = "";
  for (let i = 0; i < chars.length;) {
    if (!isWordChar(chars[i])) { out += chars[i++]; continue; }
    let j = i;
    while (j < chars.length && isWordChar(chars[j])) j++;
    out += caseWord(chars.slice(i, j).join(""), isMidPhrase(chars, i));
    i = j;
  }
  return out;
}

function isMidPhrase(chars, at) {
  if (at === 0 || !/\s/.test(chars[at - 1])) return false;
  let k = at - 1;
  while (k >= 0 && /\s/.test(chars[k])) k--;
  return k >= 0 && (isLetterOrDigit(chars[k]) || chars[k] === "’" || chars[k] === "'");
}

function caseWord(word, midPhrase) {
  if (/\p{N}/u.test(word) || (word.length <= 3 && /^[A-Z-]+$/.test(word))) return word;
  const lower = word.toLowerCase();
  return midPhrase && SMALL_WORDS.has(lower) ? lower : lower.charAt(0).toUpperCase() + lower.slice(1);
}

function quotes(title) {
  if (!/["“”„]/.test(title)) return title;
  let out = "";
  [...title].forEach((c, i, chars) => {
    const before = i === 0 ? " " : chars[i - 1];
    if (c === "“" || c === "„") out += "«";
    else if (c === "”") out += "»";
    else if (c === '"') out += /\p{N}/u.test(before) ? c : /\s/.test(before) || "([—–-:«".includes(before) ? "«" : "»";
    else out += c;
  });
  return out;
}

function apostrophes(title) {
  const chars = [...title];
  return chars.map((c, i) => "'`´‘".includes(c) && i > 0 && i < chars.length - 1 && isLetter(chars[i - 1]) && isLetter(chars[i + 1]) ? "’" : c).join("");
}

// ---- Дати. Усе в поясі події (у містах афіші — Київ), а не браузера.

const formatters = new Map();
function fmt(tz, options) {
  const key = tz + JSON.stringify(options);
  if (!formatters.has(key)) {
    try { formatters.set(key, new Intl.DateTimeFormat(options.locale ?? "uk-UA", { ...options, timeZone: tz })); }
    catch { formatters.set(key, new Intl.DateTimeFormat(options.locale ?? "uk-UA", { ...options, timeZone: "Europe/Kyiv" })); }
  }
  return formatters.get(key);
}
/** Номер дня від 1970-01-01 у поясі `tz`: різниця двох — скільки календарних днів між ними. */
const dayNumber = (date, tz) => Date.parse(fmt(tz, { locale: "en-CA", year: "numeric", month: "2-digit", day: "2-digit" }).format(date)) / 864e5;
/** 0 — понеділок … 6 — неділя. 1970-01-01 був четвергом. */
const isoWeekday = (day) => (day + 3) % 7;
export const WEEKDAY_ON = ["У понеділок", "У вівторок", "У середу", "У четвер", "У п’ятницю", "У суботу", "У неділю"];
const year = (date, tz) => fmt(tz, { year: "numeric" }).format(date);

export const timeOf = (date, tz) => fmt(tz, { hour: "2-digit", minute: "2-digit" }).format(date);

/** «Сьогодні», «Завтра», «У суботу», далі — «пт, 23 жовт.» (з роком, якщо не цього року). Як `dayLabel` в iOS. */
export function dayLabel(date, tz, now = new Date(), long = false) {
  const days = dayNumber(date, tz) - dayNumber(now, tz);
  if (days === 0) return "Сьогодні";
  if (days === 1) return "Завтра";
  if (days >= 2 && days <= 6) return WEEKDAY_ON[isoWeekday(dayNumber(date, tz))];
  const other = year(date, tz) !== year(now, tz) ? { year: "numeric" } : {};
  return fmt(tz, long ? { weekday: "long", day: "numeric", month: "long", ...other } : { weekday: "short", day: "numeric", month: "short", ...other }).format(date);
}

const plainDate = (date, tz, now) => fmt(tz, { day: "numeric", month: "long", ...(year(date, tz) !== year(now, tz) ? { year: "numeric" } : {}) }).format(date);

/** Надрядок картки: «Сьогодні · 18:30»; для того, що вже йде, — «Триває зараз» або «до 31 жовтня» (прокат). */
export function overline(card, now = new Date(), long = false) {
  const tz = card.time_zone || "Europe/Kyiv";
  const start = new Date(card.starts_at);
  const end = card.ends_at ? new Date(card.ends_at) : null;
  if (end && start <= now && now < end) return end - start > 864e5 ? `до ${plainDate(end, tz, now)}` : "Триває зараз";
  return `${dayLabel(start, tz, now, long)} · ${timeOf(start, tz)}`;
}

/** Коли — одним рядком на корінці картки події: «Завтра, 19:00», «Сб, 26 грудня, 19:00», «До 30 листопада» (порт `cardWhen`). */
export function cardWhen(card, now = new Date()) {
  const tz = card.time_zone || "Europe/Kyiv";
  const start = new Date(card.starts_at), end = card.ends_at ? new Date(card.ends_at) : null;
  const plain = (date) => plainDate(date, tz, now).replace(/\s*р\.$/, "");
  if (end && start <= now && now < end) return end - start > 864e5 ? `До ${plain(end)}` : "Триває зараз";
  const days = dayNumber(start, tz) - dayNumber(now, tz), ended = (end ?? new Date(+start + 3 * 36e5)) < now;
  const near = ended ? null : ["Сьогодні", "Завтра"][days];
  const week = fmt(tz, { weekday: "short" }).format(start);
  return `${near ?? `${week.charAt(0).toUpperCase()}${week.slice(1)}, ${plain(start)}`}, ${timeOf(start, tz)}`;
}
/** «до 21:30» — лише коли кінець справжній: в імпорті одноденної події він вигаданий (порт `Event.endKnown`). */
export function cardUntil(card, now = new Date()) {
  const tz = card.time_zone || "Europe/Kyiv";
  const start = new Date(card.starts_at), end = card.ends_at ? new Date(card.ends_at) : null;
  if (!end || !(end > start)) return "";
  if (end - start > 864e5) return start <= now ? "" : `до ${plainDate(end, tz, now).replace(/\s*р\.$/, "")}`;
  return card.origin === "import" ? "" : `до ${timeOf(end, tz)}`;
}

/**
 * Друк корінця квитка, порт `stubParts` (iOS DesignSystem.swift): [година, день]. Те, що йде, — «ЗАРАЗ / ТРИВАЄ»
 * або «31.10 / ДО» для прокату; минуле — година й дата. `compact` — малий корінець рядка: дата числом.
 */
export function stubParts(card, now = new Date(), compact = false) {
  const tz = card.time_zone || "Europe/Kyiv";
  const start = new Date(card.starts_at);
  const end = card.ends_at ? new Date(card.ends_at) : null;
  const date = (d) => fmt(tz, { day: "2-digit", month: "2-digit" }).format(d);
  if ((end ?? new Date(+start + 3 * 36e5)) < now) return [timeOf(start, tz), date(start)];
  if (start <= now) return end && end - start > 864e5 ? [date(end), "ДО"] : ["ЗАРАЗ", "ТРИВАЄ"];
  return [timeOf(start, tz), compact ? date(start) : dayLabel(start, tz, now).replace(/ \d{4}\s*р\.$/, "").toUpperCase()]; // рік на корінець не влазить
}

/**
 * Фільтр дат, як чипи головної (`HomeRules`): вихідні — з найближчої суботи (сьогодні, якщо вже) до понеділка.
 * «Сьогодні ввечері» — лише сайт: сьогодні з початком о 17:00 і пізніше в поясі події.
 */
export const WHEN = { today: "Сьогодні", evening: "Сьогодні ввечері", tomorrow: "Завтра", weekend: "Вихідні" };
export function inWhen(entry, when, now = new Date()) {
  if (!when) return true;
  const today = dayNumber(now, entry.tz);
  const start = new Date(entry.startsAt);
  const day = dayNumber(start, entry.tz) - today;
  if (when === "today") return day === 0;
  if (when === "evening") return day === 0 && Number(timeOf(start, entry.tz).slice(0, 2)) >= 17;
  if (when === "tomorrow") return day === 1;
  const iso = isoWeekday(today);
  return day >= Math.max(5 - iso, 0) && day < 7 - iso;
}

// ---- Згортання. Сеанси прокату й той самий вечір від двох продавців — одна картка, як `EventSeries`/`DuplicateEvents`.

const normTitle = (title) => title.toLowerCase().replace(/[^\p{L}\p{N}]+/gu, " ").trim();

/**
 * Згортає індекс (сервер сортує щаблем, потім часом). Голова групи — закріплений або найближчий сеанс, решта в `sessions`.
 * ponytail: точний збіг назви в тій самій точці або вкладена назва в той самий час; схожість, як у застосунку, — якщо дублі пролізуть.
 */
export function fold(entries) {
  const byTitle = new Map(), byTime = new Map(), out = [];
  for (const e of entries) {
    if (e.origin === "community" || e.lat == null) { out.push(e); continue; }
    const place = `${e.lat.toFixed(4)},${e.lng.toFixed(4)}`;
    const title = normTitle(e.title);
    const run = byTitle.get(`${place}|${title}`);
    if (run) { run.sessions.push(e); continue; }
    const twins = byTime.get(`${place}|${e.startsAt}`) ?? [];
    if (twins.some((t) => t.norm.includes(title) || title.includes(t.norm))) continue;
    const head = { ...e, sessions: [e] };
    byTitle.set(`${place}|${title}`, head);
    byTime.set(`${place}|${e.startsAt}`, [...twins, { norm: title }]);
    out.push(head);
  }
  return out;
}

/**
 * Порядок стрічки на сайті: те, що вже йде (виставка «до 31 жовтня»), — після найближчих 12 годин, а не першим.
 * Сервер ставить його на «зараз»; у застосунку зверху «Ваше», а на сайті перший екран — це вечір.
 */
export function soonFirst(list, now = Date.now()) {
  const key = (e) => { const t = Date.parse(e.startsAt); return t < now ? now + 12 * 36e5 : t; };
  return [...list].sort((a, b) => key(a) - key(b));
}

/**
 * Порядок задає сервер щаблем: 0 — закріплена, 1 — від організатора, 2 — афіша; усередині щабля — порядок списку
 * (сортування стабільне). Без щабля (картки воркера, база до 20261205120000) — лише пін. Позначки «Реклама» нема: власник 12.11.
 */
const tierOf = (e) => e.tier ?? (e.pinned ? 0 : 2);
export const tierFirst = (list) => [...list].sort((a, b) => tierOf(a) - tierOf(b));

/** Скільки ще днів у прокаті, крім показаного. */
export function otherDays(sessions) {
  if (!sessions || sessions.length < 2) return 0;
  return new Set(sessions.map((s) => dayNumber(new Date(s.startsAt), s.tz))).size - 1;
}

/** Афіша — «від 450 ₴» (найдешевший квиток продавця), подія від людей — точна ціна організатора «1 500 ₴» (1.7). */
export const price = (card) => card.is_free ? "Безкоштовно"
  : card.price_min > 0 ? (card.origin === "community" ? priceText(card.price_min) : `від ${Math.round(card.price_min)} ₴`) : null;
/** «1 500 ₴». */
export const priceText = (value) => `${new Intl.NumberFormat("uk-UA").format(Math.round(Number(value)))} ₴`;

/** «Афіша · Concert.ua», «Організатор · Клуб» або «Від людей». */
// Подія з кабінету без запису (`origin = 'partner'`, 20261129120000) — від організатора, як `Listing.byOrganizer` у застосунку.
// Анонс з Instagram (радар) — «Від людей», як `Listing.badge` у застосунку.
export const sourceNote = (card) => {
  if (card.origin === "community" || /^https:\/\/(www\.)?instagram\.com\//.test(card.canonical_url ?? "")) return "Від людей";
  if (card.origin === "partner") return card.organizer_name ? `Організатор · ${card.organizer_name}` : "Організатор";
  return `Афіша${card.source_name ? ` · ${card.source_name}` : ""}`;
};

// ---- Календар. Як «Додати в календар» у застосунку: кінець невідомий — година від початку; на сайті ще й нагадування за годину.

export const eventUrl = (card) => `https://poriad.app/e/${card.id}`;
const calendarEnd = (card) => card.ends_at ? new Date(card.ends_at) : new Date(Date.parse(card.starts_at) + 36e5);
const calendarTime = (date) => date.toISOString().replace(/[-:]|\.\d{3}/g, "");
/** Місце, адреса й місто — без частин, які вже є в іншій (адреса джерела часто сама містить заклад і місто). */
function calendarPlace(card) {
  const parts = [card.place_name, card.address, card.city].filter(Boolean);
  const inside = (v, w) => w.toLowerCase().includes(v.toLowerCase());
  return parts.filter((v, i) => !parts.some((w, j) => j !== i && inside(v, w) && (w.length > v.length || j < i))).join(", ");
}

/**
 * Файл .ics (RFC 5545): рядки через CRLF, текст екрановано, рядки довші за 75 байтів згорнуто. `before` — нагадування
 * (тривалість ISO 8601): сайт — за годину, запис з вебу (`/e/{id}.ics`) — за 3 години, бо листа-нагадування нема.
 */
export function icsFile(card, now = new Date(), before = "PT1H") {
  // Будь-який розрив рядка (і одиночний \r) — «\n», решта керівних символів геть: інакше назва з \r додала б файлу
  // свою властивість (URL:, BEGIN:VALARM).
  const text = (value) => value.replace(/[\\;,]/g, (c) => `\\${c}`).replace(/\r\n|\r|\n/g, "\\n").replace(/[\x00-\x08\x0b-\x1f\x7f]/g, "");
  const title = text(displayTitle(card.title));
  return ["BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//Poriad//poriad.app//UK", "METHOD:PUBLISH", "BEGIN:VEVENT",
    `UID:${card.id}@poriad.app`, `DTSTAMP:${calendarTime(now)}`, `DTSTART:${calendarTime(new Date(card.starts_at))}`, `DTEND:${calendarTime(calendarEnd(card))}`,
    `SUMMARY:${title}`, `LOCATION:${text(calendarPlace(card))}`, `URL:${eventUrl(card)}`, `DESCRIPTION:${eventUrl(card)}`,
    "BEGIN:VALARM", "ACTION:DISPLAY", `DESCRIPTION:${title}`, `TRIGGER:-${before}`, "END:VALARM", "END:VEVENT", "END:VCALENDAR",
  ].map(foldLine).join("\r\n") + "\r\n";
}
function foldLine(line) {
  let out = "", bytes = 0;
  for (const ch of line) {
    const n = utf8.encode(ch).length;
    if (bytes + n > 75) { out += "\r\n "; bytes = 1; }
    out += ch;
    bytes += n;
  }
  return out;
}

// ---- «Пост для Threads» (docs/organizers-1.5.md, 1.5) — той самий текст, що `ThreadsPost` у застосунку. Ним діляться
// кабінет і організатор на сторінці своєї події (1.6, «Поширити анонс»).
const POST_WEEKDAYS = ["пн", "вт", "ср", "чт", "пт", "сб", "нд"];
export const POST_MONTHS = ["січня", "лютого", "березня", "квітня", "травня", "червня", "липня", "серпня", "вересня", "жовтня", "листопада", "грудня"];
export const ABOUT_MAX = 200;
/** Дата, місце й ціна анонсу: пост для Threads і картинка для сторіз у кабінеті. */
export function announceFacts(event) {
  const tz = event.time_zone || "Europe/Kyiv";
  const start = new Date(event.starts_at);
  const [, month, day] = fmt(tz, { locale: "en-CA", year: "numeric", month: "2-digit", day: "2-digit" }).format(start).split("-").map(Number);
  const date = `${POST_WEEKDAYS[isoWeekday(dayNumber(start, tz))]}, ${day} ${POST_MONTHS[month - 1]}`, time = timeOf(start, tz);
  const when = `${date}, ${time}`;
  // Прихована адреса — у пості лише місто, як `ThreadsPost.text` у застосунку: пост публічний.
  const place = (event.address_hidden ? event.city : event.place_name || event.address || event.city) || "";
  // Подія від людей з ціною (1.7) — рядок під датою; в афіші price_min — ціна продавця «від», її не пишемо.
  // Пост пише організатор: ціна й коли платять — як на сторінці події (передоплата, на зустрічі чи онлайн).
  // Подія без запису (`partner`): квитки за посиланням чи вільний вхід — без «коли платять» і без слова «Запис».
  const partner = event.origin === "partner", priced = Number(event.price_min) > 0;
  const cost = partner ? (priced ? `${event.canonical_url ? "Квитки" : "Вхід"} — від ${priceText(event.price_min)}` : event.is_free ? "Вхід вільний" : null)
    : event.origin !== "import" && priced ? `Вхід — ${priceText(event.price_min)}, ${payWay(event)}` : null;
  return { when, date, time, place, cost, partner };
}
export function threadsPost(event) {
  const { when, place, cost, partner } = announceFacts(event);
  const description = (event.description ?? "").trim();
  const about = event.blurb?.trim() || (description.length <= ABOUT_MAX ? description : description.slice(0, ABOUT_MAX).trimEnd() + "…");
  return [[displayTitle(event.title), [when, place].filter(Boolean).join(" · "), cost].filter(Boolean).join("\n"), about, `${partner ? "Деталі" : "Запис"}: poriad.app/e/${event.id}`]
    .filter(Boolean).join("\n\n");
}
/**
 * Як платити за подію від людей (docs/organizer-events.md): на місці чи напряму організатору поза «Поряд» (реквізити —
 * у його чаті учасників); онлайн через розмову «Поряд» — лише з вимикачем pay_online. «Поряд» за оплату не відповідає.
 * Однаково на сторінці, у шторці, в кабінеті й у пості для Threads (`ThreadsPost` у застосунку).
 */
// Власник 05.11: оплати онлайн через розмову «Поряд» поки нема (вимикач pay_online). Організатор позначає, коли платять
// (`events.prepay`, 20261125190000) — передоплата чи на зустрічі, щоб людина бачила це одразу; як і куди — пише він сам.
export const payWhen = (e) => (e.pay_online ? "Оплата онлайн" : e.prepay ? "Передоплата" : "Оплата на зустрічі");
export const payWay = (e) => payWhen(e).toLowerCase();
export const payNote = (e) => (e.pay_online ? "Оплата онлайн організатору"
  : e.prepay ? "Організатор попросить заплатити заздалегідь і сам напише, як і коли. «Поряд» не приймає оплату й не відповідає за неї."
  : "Платите організатору на зустрічі. «Поряд» не приймає оплату й не відповідає за неї.");
export const PAY_ONLINE_FINE = "Оплата онлайн: організатор надішле реквізити в розмові після запису. «Поряд» не приймає оплату й не відповідає за неї.";
/**
 * Правила повернення онлайн-події (`events.refund_policy`, 20261125170000): обирає організатор, людина бачить до заявки.
 * Скасував організатор — повертає все за будь-якого правила (Умови, «Оплата онлайн»). Ті самі слова — у застосунку.
 */
export const REFUNDS = {
  before_48h: "Повне повернення, якщо скасувати заявку щонайменше за 48 год до початку",
  before_24h: "Повне повернення, якщо скасувати заявку щонайменше за 24 год до початку",
  cancel_only: "Гроші повертаються, лише якщо подію скасують",
};
export const refundText = (policy) => (REFUNDS[policy] ? `${REFUNDS[policy]}. Скасує організатор — поверне все.` : "");

/** Інтент Threads приймає лише текст; фото організатор перетягує сам. */
export const threadsIntent = (text) => `https://www.threads.net/intent/post?text=${encodeURIComponent(text)}`;

export const googleCalendarUrl = (card) => `https://calendar.google.com/calendar/render?${new URLSearchParams({
  action: "TEMPLATE", text: displayTitle(card.title), dates: `${calendarTime(new Date(card.starts_at))}/${calendarTime(calendarEnd(card))}`,
  location: calendarPlace(card), details: eventUrl(card) })}`;

export const httpsOrNull = (value) => typeof value === "string" && value.startsWith("https://") ? value : null;

// Сайт продавця з utm_source=poriad: продавець бачить у своїй аналітиці, скільки покупців привела афіша. Решта посилання —
// як була, свій utm_source не перебиваємо. Те саме в застосунку — EventLinks.ticket.
export function ticketHref(value) {
  const url = httpsOrNull(value);
  if (!url) return null;
  const cut = url.includes("#") ? url.indexOf("#") : url.length;
  const base = url.slice(0, cut);
  if (/[?&]utm_source=/.test(base)) return url;
  const glue = !base.includes("?") ? "?" : /[?&]$/.test(base) ? "" : "&";
  return `${base}${glue}utm_source=poriad${url.slice(cut)}`;
}

export function esc(value) {
  return String(value ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]);
}

// Без lookbehind: старий Safari (до 16.4) на ньому падає при розборі всього модуля.
const LINK = /https?:\/\/[^\s  <>"]+|@[A-Za-z0-9._]+/gi;
/**
 * Опис як безпечний HTML: веб-адреси http(s) і `@нік` → Instagram стають посиланнями, решта екранується. Те саме
 * правило в застосунках — `DescriptionLinks` у core/domain: міняєте одне — міняйте й друге.
 */
export function linkify(value) {
  const text = String(value ?? "");
  let html = "", at = 0;
  for (const { 0: raw, index } of text.matchAll(LINK)) {
    let shown, url;
    if (raw[0] !== "@") {
      shown = raw.replace(/[.,:;!?…)\]}'»]+$/, "");
      url = shown.replace(/^https?/i, (s) => s.toLowerCase());
    } else {
      if (index > 0 && /[\p{L}\p{Nd}_.]/u.test(text[index - 1])) continue;
      const nick = raw.slice(1).replace(/\.+$/, "");
      if (!nick || nick.length > 30) continue;
      shown = `@${nick}`;
      url = `https://instagram.com/${nick}`;
    }
    html += `${esc(text.slice(at, index))}<a href="${esc(url)}" target="_blank" rel="noopener nofollow ugc">${esc(shown)}</a>`;
    at = index + shown.length;
  }
  return html + esc(text.slice(at));
}

/** «1 340 подій»: число з вузьким пробілом і слово в потрібному відмінку. */
export function plural(n, [one, few, many]) {
  const mod10 = n % 10, mod100 = n % 100;
  const word = mod10 === 1 && mod100 !== 11 ? one : mod10 >= 2 && mod10 <= 4 && (mod100 < 12 || mod100 > 14) ? few : many;
  return `${n.toLocaleString("uk-UA")} ${word}`;
}
export const EVENTS = ["подія", "події", "подій"];

// ---- «Замовити» (docs/orders.md): пропозиція організатора — рядки під назвою на /p/, /a/ і в кабінеті.
const PEOPLE_OF = (n) => (n % 10 === 1 && n % 100 !== 11 ? "людини" : "людей");
/** «20–60 людей», «від 20 людей», «до 21 людини»; без меж — "". */
export function offerPeople(min, max) {
  const a = Number(min) || 0, b = Number(max) || 0;
  if (a && b) return a === b ? `${a} ${PEOPLE_OF(a)}` : `${a}–${b} ${PEOPLE_OF(b)}`;
  if (a) return `від ${a} ${PEOPLE_OF(a)}`;
  return b ? `до ${b} ${PEOPLE_OF(b)}` : "";
}
/** «від 8 000 ₴»; 0 — «безкоштовно»; не вказано — "". */
export const offerPrice = (from) => (from == null || from === "" ? "" : Number(from) === 0 ? "безкоштовно" : `від ${Number(from).toLocaleString("uk-UA")} ₴`);
// «Сцени» (docs/scenes.md): вільний вечір закладу. day — 'YYYY-MM-DD', час — 'HH:MI'.
const money = (n) => `${Number(n).toLocaleString("uk-UA")} ₴`;
/** «вт, 22 грудня». */
export const nightDay = (day) => new Date(`${day}T12:00:00Z`).toLocaleDateString("uk-UA", { weekday: "short", day: "numeric", month: "long", timeZone: "UTC" });
/** «19:00–01:00» або «з 19:00». */
export const nightTime = (n) => (n.time_to ? `${n.time_from}–${n.time_to}` : `з ${n.time_from}`);
/** Умови для корінця: підпис і сума; безкоштовно — без підпису. */
export const nightStub = (n) => (n.terms === "free" ? { label: "", value: "Безкоштовно" }
  : { label: n.terms === "rent" ? "оренда" : "мін. чек з гостя", value: money(n.price) });
/** Умови одним рядком: «Безкоштовно», «Мін. чек з гостя 250 ₴», «Оренда 3 000 ₴». */
export const nightTerms = (n) => { const t = nightStub(n); return t.label ? `${t.label[0].toUpperCase()}${t.label.slice(1)} ${t.value}` : t.value; };
/** Однакові вечори (час, місткість, умови, примітка) — одна картка з датами. */
export function nightGroups(nights) {
  const groups = new Map();
  for (const n of nights) {
    const key = [n.place?.id ?? n.place_id, n.time_from, n.time_to, n.capacity, n.terms, n.price, n.note].join("|");
    groups.set(key, [...(groups.get(key) ?? []), n]);
  }
  return [...groups.values()];
}
/** Рядок під назвою: «20–60 людей · від 8 000 ₴». */
export const offerFacts = (s) => [offerPeople(s.people_min, s.people_max), offerPrice(s.price_from)].filter(Boolean).join(" · ");

// ---- QR-код (ISO 18004): байтовий режим, рівень M, версії 1–6 (до 106 байтів; посиланню на подію вистачає 4-ї).
// Маску вибирає штраф, як у `npx qrcode`, тож poriad.app/app дає той самий знак, що друкувався раніше (site_test).

/** Рівень M: кодових слів даних і корекції на блок, блоків — для версій 1–6. */
const utf8 = new TextEncoder();
const QR_M = [[16, 10, 1], [28, 16, 1], [44, 26, 1], [32, 18, 2], [43, 24, 2], [27, 16, 4]];
const EXP = [], LOG = [];
for (let i = 0, x = 1; i < 255; i++) { EXP[i] = x; LOG[x] = i; x = (x << 1) ^ (x & 128 ? 0x11d : 0); }
const gmul = (a, b) => a && b ? EXP[(LOG[a] + LOG[b]) % 255] : 0;

function reedSolomon(data, n) {
  let gen = [1];
  for (let i = 0; i < n; i++) gen = [...gen, 0].map((c, j) => c ^ (j ? gmul(gen[j - 1], EXP[i]) : 0));
  const rem = new Array(n).fill(0);
  for (const b of data) {
    const f = b ^ rem.shift();
    rem.push(0);
    for (let i = 0; i < n; i++) rem[i] ^= gmul(gen[i + 1], f);
  }
  return rem;
}

const QR_MASKS = [(r, c) => (r + c) % 2, (r) => r % 2, (r, c) => c % 3, (r, c) => (r + c) % 3,
  (r, c) => (Math.floor(r / 2) + Math.floor(c / 3)) % 2, (r, c) => (r * c) % 2 + (r * c) % 3,
  (r, c) => ((r * c) % 2 + (r * c) % 3) % 2, (r, c) => ((r * c) % 3 + (r + c) % 2) % 2];

/** `{ size, path }` для `<path stroke>` — по смузі на ряд темних модулів; null, якщо текст задовгий. */
export function qrPath(text) {
  const bytes = [...utf8.encode(text)];
  const v = QR_M.findIndex(([d, , blocks]) => d * blocks - 2 >= bytes.length) + 1;
  if (!v) return null;
  const [d, ec, blocks] = QR_M[v - 1], size = 17 + 4 * v;

  const bits = [];
  const put = (value, n) => { for (let i = n - 1; i >= 0; i--) bits.push((value >>> i) & 1); };
  put(4, 4); put(bytes.length, 8); bytes.forEach((b) => put(b, 8));
  put(0, Math.min(4, d * blocks * 8 - bits.length));
  while (bits.length % 8) bits.push(0);
  const data = [];
  for (let i = 0; i < bits.length; i += 8) data.push(parseInt(bits.slice(i, i + 8).join(""), 2));
  for (let pad = 0xEC; data.length < d * blocks; pad ^= 0xEC ^ 0x11) data.push(pad);
  const chunks = Array.from({ length: blocks }, (_, i) => data.slice(i * d, (i + 1) * d));
  const ecc = chunks.map((chunk) => reedSolomon(chunk, ec));
  const words = [];
  for (let i = 0; i < d; i++) chunks.forEach((chunk) => words.push(chunk[i]));
  for (let i = 0; i < ec; i++) ecc.forEach((chunk) => words.push(chunk[i]));

  const m = Array.from({ length: size }, () => new Array(size).fill(0));
  const fixed = Array.from({ length: size }, () => new Array(size).fill(false));
  const set = (r, c, on) => { m[r][c] = on ? 1 : 0; fixed[r][c] = true; };
  for (const [r0, c0] of [[0, 0], [size - 7, 0], [0, size - 7]]) {
    for (let r = -1; r <= 7; r++) for (let c = -1; c <= 7; c++) {
      if (r0 + r < 0 || r0 + r >= size || c0 + c < 0 || c0 + c >= size) continue;
      const ring = Math.max(Math.abs(r - 3), Math.abs(c - 3));
      set(r0 + r, c0 + c, ring !== 2 && ring < 4);
    }
  }
  for (let i = 8; i < size - 8; i++) { set(i, 6, i % 2 === 0); set(6, i, i % 2 === 0); }
  if (v > 1) for (let r = -2; r <= 2; r++) for (let c = -2; c <= 2; c++) set(size - 7 + r, size - 7 + c, Math.max(Math.abs(r), Math.abs(c)) !== 1);
  const format = (mask) => {
    let rem = mask << 10;
    for (let i = 14; i >= 10; i--) if ((rem >> i) & 1) rem ^= 0x537 << (i - 10);
    const info = ((mask << 10) | rem) ^ 0x5412;
    for (let i = 0; i < 15; i++) {
      const on = (info >> i) & 1;
      set(i < 6 ? i : i < 8 ? i + 1 : size - 15 + i, 8, on);
      set(8, i < 8 ? size - i - 1 : i === 8 ? 7 : 14 - i, on);
    }
    set(size - 8, 8, 1);
  };
  format(0);
  let bit = 0;
  for (let col = size - 1, up = true; col > 0; col -= 2, up = !up) {
    if (col === 6) col--;
    for (let k = 0; k < size; k++) {
      const row = up ? size - 1 - k : k;
      for (const c of [col, col - 1]) {
        if (fixed[row][c]) continue;
        m[row][c] = bit < words.length * 8 ? (words[bit >> 3] >> (7 - (bit & 7))) & 1 : 0;
        bit++;
      }
    }
  }

  const apply = (p) => { for (let r = 0; r < size; r++) for (let c = 0; c < size; c++) if (!fixed[r][c] && !QR_MASKS[p](r, c)) m[r][c] ^= 1; };
  const penalty = () => {
    let score = 0, dark = 0;
    for (let a = 0; a < size; a++) {
      let runR = 0, runC = 0, lastR = -1, lastC = -1, seqR = 0, seqC = 0;
      for (let b = 0; b < size; b++) {
        const x = m[a][b], y = m[b][a];
        dark += x;
        if (x === lastR) runR++; else { if (runR >= 5) score += runR - 2; lastR = x; runR = 1; }
        if (y === lastC) runC++; else { if (runC >= 5) score += runC - 2; lastC = y; runC = 1; }
        seqR = ((seqR << 1) & 0x7FF) | x; seqC = ((seqC << 1) & 0x7FF) | y;
        if (b >= 10) score += 40 * ((seqR === 0x5D0 || seqR === 0x05D) + (seqC === 0x5D0 || seqC === 0x05D));
        if (a < size - 1 && b < size - 1) { const s = x + m[a][b + 1] + m[a + 1][b] + m[a + 1][b + 1]; if (s === 0 || s === 4) score += 3; }
      }
      if (runR >= 5) score += runR - 2;
      if (runC >= 5) score += runC - 2;
    }
    return score + 10 * Math.abs(Math.ceil(dark * 100 / (size * size) / 5) - 10);
  };
  let best = 0, lowest = Infinity;
  for (let p = 0; p < 8; p++) {
    format(p); apply(p);
    const score = penalty();
    apply(p);
    if (score < lowest) { lowest = score; best = p; }
  }
  format(best); apply(best);

  let path = "";
  m.forEach((row, r) => {
    for (let c = 0, x = -1; c < size;) {
      if (!row[c]) { c++; continue; }
      let e = c;
      while (e < size && row[e]) e++;
      path += x < 0 ? `M${c} ${r + 0.5}h${e - c}` : `m${c - x} 0h${e - c}`;
      x = c = e;
    }
  });
  return { size, path };
}

// ---- Стиль мапи. Порт `poruchMapStyle` (shared/MapStyle.kt) з токенами «Корінця»: удень тло — полотно, дороги — поверхня
// квитків; уночі — графітове полотно й тихі дороги, як у застосунку.

export function mapStyle(dark = false) {
  // Кольори мапи застосунку (shared/…/MapStyle.kt, mapColors): папір світу «Корінець», не сірий.
  const c = dark
    ? { land: "#14110D", landTint: "#1B1712", green: "#18211A", water: "#131C21", waterLine: "#1D272C", building: "#1B1712",
      buildingLine: "#363029", road: "#302B24", minor: "#221E19", casing: "#1B1712", rail: "#363029", boundary: "#9E9688",
      label: "#F6F0E4", muted: "#AEA698", faint: "#9E9688", halo: "#14110D", waterLabel: "#6E8794" }
    : { land: "#F3EEE4", landTint: "#E9E3D6", green: "#E3EBDD", water: "#CBD9DE", waterLine: "#B5C7CE", building: "#E9E3D6",
      buildingLine: "#E2DACB", road: "#FFFDF8", minor: "#FFFDF8", casing: "#E2DACB", rail: "#DCD7C9", boundary: "#6B6458",
      label: "#1B1712", muted: "#625B50", faint: "#6B6458", halo: "#F3EEE4", waterLabel: "#6E858F" };
  const zoom = (stops, base = 1) => ["interpolate", ["exponential", base], ["zoom"], ...stops.flat()];
  const NAME = ["coalesce", ["get", "name:uk"], ["get", "name"]];
  const POLY = ["match", ["geometry-type"], ["Polygon", "MultiPolygon"], true, false];
  const LINE = ["match", ["geometry-type"], ["LineString", "MultiLineString"], true, false];
  const cls = (...names) => ["match", ["get", "class"], names, true, false];
  const src = { source: "openmaptiles" };
  const round = { "line-cap": "round", "line-join": "round" };
  const major = cls("primary", "secondary", "tertiary", "trunk");
  const halo = (w) => ({ "text-halo-color": c.halo, "text-halo-width": w });
  return {
    version: 8,
    sources: { openmaptiles: { type: "vector", url: "https://tiles.openfreemap.org/planet" } },
    glyphs: "https://tiles.openfreemap.org/fonts/{fontstack}/{range}.pbf",
    layers: [
      { id: "ground", type: "background", paint: { "background-color": c.land } },
      { id: "residential", type: "fill", ...src, "source-layer": "landuse", maxzoom: 16, filter: ["all", POLY, cls("residential", "suburb", "neighbourhood")], paint: { "fill-color": c.landTint, "fill-opacity": zoom([[8, 0.4], [13, 0.75]]) } },
      { id: "park", type: "fill", ...src, "source-layer": "park", filter: POLY, paint: { "fill-color": c.green } },
      { id: "woodland", type: "fill", ...src, "source-layer": "landcover", minzoom: 8, filter: ["all", POLY, cls("wood", "grass")], paint: { "fill-color": c.green, "fill-opacity": zoom([[8, 0], [11, 1]]) } },
      { id: "water", type: "fill", ...src, "source-layer": "water", filter: ["all", POLY, ["!=", ["get", "brunnel"], "tunnel"]], paint: { "fill-color": c.water } },
      { id: "waterway", type: "line", ...src, "source-layer": "waterway", minzoom: 8, filter: LINE, paint: { "line-color": c.waterLine, "line-width": zoom([[9, 0.6], [16, 3.5]]) } },
      { id: "building", type: "fill", ...src, "source-layer": "building", minzoom: 13, paint: { "fill-color": c.building, "fill-outline-color": c.buildingLine, "fill-opacity": zoom([[13, 0], [14.5, 1]]) } },
      { id: "road-minor", type: "line", ...src, "source-layer": "transportation", minzoom: 12, filter: ["all", LINE, cls("minor", "service", "track")], layout: round, paint: { "line-color": c.minor, "line-opacity": zoom([[12, 0], [13.5, 1]]), "line-width": zoom([[13, 1.4], [20, 18]], 1.55) } },
      { id: "road-major-casing", type: "line", ...src, "source-layer": "transportation", minzoom: 11, filter: ["all", LINE, major], layout: round, paint: { "line-color": c.casing, "line-width": zoom([[11, 3], [20, 24]], 1.3) } },
      { id: "road-major", type: "line", ...src, "source-layer": "transportation", filter: ["all", LINE, major], layout: round, paint: { "line-color": c.road, "line-opacity": zoom([[8, 0.5], [11, 1]]), "line-width": zoom([[8, 0.8], [11, 2], [20, 20]], 1.3) } },
      { id: "road-motorway-casing", type: "line", ...src, "source-layer": "transportation", minzoom: 7, filter: ["all", LINE, ["==", ["get", "class"], "motorway"]], layout: round, paint: { "line-color": c.casing, "line-width": zoom([[7, 3], [20, 28]], 1.3) } },
      { id: "road-motorway", type: "line", ...src, "source-layer": "transportation", filter: ["all", LINE, ["==", ["get", "class"], "motorway"]], layout: round, paint: { "line-color": c.road, "line-width": zoom([[5, 0.8], [7, 1.8], [20, 24]], 1.3) } },
      { id: "rail", type: "line", ...src, "source-layer": "transportation", minzoom: 13, filter: ["all", LINE, ["==", ["get", "class"], "rail"]], paint: { "line-color": c.rail, "line-width": zoom([[13, 0.8], [18, 2]]), "line-dasharray": [3, 2] } },
      { id: "label-road", type: "symbol", ...src, "source-layer": "transportation_name", minzoom: 14, filter: cls("motorway", "trunk", "primary", "secondary", "tertiary"), layout: { "symbol-placement": "line", "text-field": NAME, "text-font": ["Noto Sans Regular"], "text-size": zoom([[14, 10], [18, 12]]), "text-letter-spacing": 0.02 }, paint: { "text-color": c.faint, ...halo(1.1) } },
      { id: "label-water", type: "symbol", ...src, "source-layer": "water_name", minzoom: 8, maxzoom: 12.5, layout: { "text-field": NAME, "text-font": ["Noto Sans Italic"], "text-max-width": 6, "text-letter-spacing": 0.1, "text-size": zoom([[8, 11], [12, 13]]) }, paint: { "text-color": c.waterLabel, ...halo(1.2) } },
      { id: "label-district", type: "symbol", ...src, "source-layer": "place", minzoom: 12.5, filter: ["all", cls("suburb", "quarter"), ["<=", ["get", "rank"], 25]], layout: { "text-field": NAME, "text-font": ["Noto Sans Bold"], "text-transform": "uppercase", "text-letter-spacing": 0.14, "text-max-width": 8, "text-size": zoom([[12.5, 9.5], [16, 11]]) }, paint: { "text-color": c.faint, ...halo(1.2) } },
      { id: "label-settlement", type: "symbol", ...src, "source-layer": "place", minzoom: 8, maxzoom: 14, filter: cls("town", "village", "hamlet"), layout: { "text-field": NAME, "text-font": ["Noto Sans Regular"], "text-max-width": 8, "text-size": zoom([[8, 11], [13, 13]]) }, paint: { "text-color": c.muted, ...halo(1.3) } },
      { id: "label-city", type: "symbol", ...src, "source-layer": "place", minzoom: 4, filter: cls("city", "state", "country"), layout: { "text-field": NAME, "text-font": ["Noto Sans Bold"], "text-max-width": 8, "text-size": zoom([[4, 12], [8, 15], [12, 17]]) }, paint: { "text-color": c.label, "text-opacity": zoom([[10.5, 1], [12, 0]]), ...halo(1.4) } },
    ],
  };
}

// ---- Картка події — та сама, що в застосунку (iosApp Features/Detail: CardTicket, CardSections, CardSheets): сторінка
// /e/ (worker), шторка афіші (ui.js) і перегляд у кабінеті (kabinet.js). Слова й порядок — тут, місця їх лише розставляють.

const glyph = (name, cls = "ico") => `<svg class="${cls}" aria-hidden="true"><use href="/img/icons.svg#i-${name}"/></svg>`;

const SENTENCE_END = /[.!?…](?=\s|$)/g;
const letters = (text) => text.toLowerCase().replace(/[^\p{L}\p{N}]+/gu, "");
/** Де закінчується перше речення; «вул.», «ім.» його не закінчують. */
function firstSentence(text) {
  for (const { index } of text.matchAll(SENTENCE_END)) {
    const word = text.slice(0, index).match(/\p{L}*$/u)[0].length;
    if (index >= 24 && !(word >= 1 && word <= 3)) return index + 1;
  }
  return text.length;
}
/** Чужий опис — лише початок: авторське право (docs/event-ingestion.md §8), як `Event.displayDescription`. Свій — увесь. */
export function shownDescription(card) {
  const text = String(card.description ?? "").trim();
  return card.origin !== "import" || text.length <= 200 ? text : `${text.slice(0, 200).trimEnd().replace(/[,;—.-]+$/, "")}…`;
}
/** Речення «що це» великим і початок решти (порт `EventCardRules.lead` і `snippet`). `lead` порожній — показуємо самий текст. */
export function cardText(card) {
  const flat = shownDescription(card).replace(/\s+/g, " ");
  let excerpt = String(card.pitch ?? "").trim();
  if (!excerpt) {
    excerpt = flat;
    while (/^[^.?!…]*[?!]+(?=\s|$)/.test(excerpt)) excerpt = excerpt.replace(/^[^.?!…]*[?!]+(?=\s|$)\s*/, ""); // зазивання продавця
    const title = letters(String(card.title ?? ""));
    if (excerpt === "…" || (title && letters(flat).startsWith(title))) excerpt = "";
  }
  const blurb = String(card.blurb ?? "").trim();
  if (blurb) return { lead: blurb, text: excerpt };
  const cut = firstSentence(excerpt), lead = excerpt.slice(0, cut).replace(/\.$/, "");
  return lead && lead.length <= 140 ? { lead, text: excerpt.slice(cut).trim() } : { lead: "", text: excerpt || flat };
}
/** Увесь опис для шторки «Про подію»: короткий перший рядок без посилань — виділений (порт `EventCardRules.about`). */
export function aboutHtml(card) {
  const text = shownDescription(card);
  if (!text) return "";
  const at = text.indexOf("\n"), first = (at < 0 ? text : text.slice(0, at)).trim();
  const lead = first.length <= 160 && !linkify(first).includes("<a ") ? first : "", rest = lead ? (at < 0 ? "" : text.slice(at).trim()) : text;
  return `${lead ? `<p class="description lead">${esc(lead)}</p>` : ""}${rest ? `<p class="description">${linkify(rest)}</p>` : ""}`;
}

const STREET = /^(вул|пр\.|пр-т|просп|пл\.|площа|майдан|бул|бульв|пров|наб)|узвіз|шосе|дорога/i;
/** «Саксаганського, 6» без закладу, міста й «вул.» (порт `EventCardRules.street`). null — вулиці в адресі нема. */
export function street(card) {
  const parts = String(card.address ?? "").split(",").map((part) => part.trim())
    .filter((part) => part && part.toLowerCase() !== String(card.city ?? "").toLowerCase());
  const house = parts.findIndex((part) => /^\d/.test(part));
  const at = house > 0 ? house - 1 : parts.findIndex((part) => STREET.test(part));
  if (at < 0) return null;
  return [parts[at].replace(/^(вулиця\s+|вул\.?\s*)/i, ""), house > 0 ? parts[house] : null].filter(Boolean).join(", ");
}

/** Місця: «5 з 8 місць», «ще 3 вільні», «Вільних місць: 3». null — без обмеження. Свіжі числа підставляє join.js. */
export function seatWords(card) {
  const all = Number(card.capacity) || 0, taken = Number(card.attendee_count) || 0, free = Math.max(0, all - taken);
  if (!all) return null;
  return { line: `${taken} з ${all} місць`, free: free ? `ще ${plural(free, ["вільне", "вільні", "вільних"])}` : "далі черга",
    left: free ? `Вільних місць: ${free}` : "Місць немає. Додамо вас, щойно звільниться місце." };
}
const seat = (key, words) => `<span data-seats="${key}">${words[key]}</span>`;

/** Живий відлік на корінці — лише в день події (js/live.js); доки його нема, видно «до 21:30». */
const countdown = (e, when, live) => (live && when.startsWith("Сьогодні") ? `<span class="until" data-until="${esc(e.starts_at)}" aria-hidden="true" hidden></span>` : "");
/**
 * Квиток картки: афіша з міткою жанру й штампом, назва, тихий корінець з датою. `card` — з eventCard; `top` — круглі
 * кнопки й штамп запису, `stub` — чим є корінець: `[тег, атрибути]` календаря чи порожньо, коли додавати нічого.
 */
export const cardTicket = (e, card, { category, art, top = "", inviter = "", stamp = card.stamp, stub = null, live = true, off = false }) => {
  const [tag, attrs] = stub ?? ["div", ""];
  return `<header class="card-ticket ticket v g-${category} cat-${category}${off ? " off" : ""}">
    <div class="card-art">${art}<span class="genre-tag">${esc(CATEGORIES[category])}</span>${top}${stamp ? `<b class="stamp ${stamp[1] ?? ""}">${esc(stamp[0])}</b>` : ""}</div>
    <div class="face">${inviter}${card.face}</div>
    <${tag} class="stub"${attrs ? ` ${attrs}` : ""}><b>${card.when}</b>${countdown(e, card.when, live)}<span class="till">${card.till}</span>${stub ? glyph("calendar-add") : ""}</${tag}>
  </header>`;
};
/** Рядок картки чи шторки: плитка зі знаком, назва, підпис. Аргументи — готовий безпечний HTML. */
export const cardRow = ({ icon, title, sub = "", tag = "div", attrs = "", end = tag === "div" ? "" : glyph("chevron", "ico go") }) =>
  `<${tag} class="card-row"${tag === "button" ? ' type="button"' : ""}${attrs ? ` ${attrs}` : ""}>${icon ? `<i>${glyph(icon)}</i>` : ""}<span class="txt"><b>${title}</b>${sub ? `<small>${sub}</small>` : ""}</span>${end}</${tag}>`;
export const cardRows = (rows) => (rows.filter(Boolean).length ? `<div class="card-rows">${rows.filter(Boolean).join("")}</div>` : "");
/** Шторка картки — нативний popover: вміст лишається в HTML, скрипта не треба. Відкриває її `popovertarget` з тим самим id. */
export const cardSheet = ({ id, category, title, note = "", body }) => `<section class="card-sheet g-${category} cat-${category}" id="${id}" popover role="dialog" aria-labelledby="${id}-title">
  <header><h2 id="${id}-title">${title}</h2>${note ? `<p>${note}</p>` : ""}<button class="round" type="button" popovertarget="${id}" popovertargetaction="hide" aria-label="Закрити">${glyph("close")}</button></header>
  <div class="in">${body}</div></section>`;

/**
 * Слова картки: лице квитка, корінець, обмеження, початок опису, рядки й велике слово панелі дії. `lacks` — кабінет
 * друкує чернетку: чого ще нема, там сірим, а не вигаданим. `groups` — скільки компаній шукають, `near` — укриття поруч.
 */
export function eventCard(e, { now = new Date(), tag = "h1", past = false, cancelled = false, live = !past && !cancelled, sellers = [], groups = 0, near = "", ask = "", lacks = null } = {}) {
  const room = e.origin === "community", locked = addressLocked(e), seats = room ? seatWords(e) : null;
  const title = displayTitle(String(e.title ?? "")), cost = price(e), first = String(e.address ?? "").split(",")[0].trim();
  const place = e.place_name || (locked ? "" : first) || (lacks ? "" : e.city || "");
  const by = room ? `Збирає ${esc(e.organizer_name || "Організатор")}` : place ? esc(place) : lacks ? lacks("Ще без адреси") : "";
  const where = locked ? e.city : street(e) || e.address || e.place_name || (lacks ? "" : e.city);
  const { lead, text } = cardText(e), until = cardUntil(e, now), left = (Number(e.capacity) || 0) - (Number(e.attendee_count) || 0);
  const scarce = live && seats && e.attendee_count > 0 && left > 0 && left <= Math.max(Math.floor(e.capacity / 5), 3); // Event.isScarce
  // 18 — значення бази за замовчуванням: в афіші воно означає «невідомо», а до людей записуються справді з 18.
  const asked = Number(e.min_age) || 0, max = Number(e.max_age) || 0, min = room || asked > 18 || max ? asked : 0;
  const age = min && max ? `${min}–${max} років` : min ? `${min}+` : max ? `до ${max} років` : "";
  const artist = live && !room ? (Array.isArray(e.artists) ? e.artists : []).find((a) => a?.name && a.role !== "host") : null;
  const note = !live ? "" : room ? (cost && !e.is_free ? `${payWhen(e)} <button class="info" type="button" popovertarget="fact-info" aria-label="Як платити">${glyph("info")}</button><span class="info-pop" id="fact-info" popover>${esc(payNote(e))}</span>`
    : e.approval_required ? "Організатор підтверджує кожного гостя." : seats ? seat("left", seats) : "")
    : sellers.length > 1 ? plural(sellers.length, ["продавець", "продавці", "продавців"]) : esc(sellers[0] ?? "");
  return {
    face: `<${tag}${title.length > 26 ? ' class="long"' : ""}>${title.trim() ? esc(title) : lacks?.("Назва події") ?? ""}</${tag}>${by ? `<p class="by">${by}</p>` : ""}`,
    stamp: cancelled ? ["Скасовано", "danger"] : scarce ? [`Лишилось ${left}`] : null,
    when: esc(cardWhen(e, now)), till: esc(until),
    chips: age || (room && e.approval_required) ? `<p class="card-chips">${age ? `<span>${age}</span>` : ""}${room && e.approval_required ? `<span>${glyph("lock")}За підтвердженням</span>` : ""}</p>` : "",
    about: `${lead ? `<p class="lead">${esc(lead)}</p>` : ""}${text ? `<p class="start${lead ? "" : " alone"}">${esc(text)}</p>` : ""}${lead || text ? "" : `<p class="start">${lacks ? lacks("Тут буде опис. Абзаци, списки й посилання лишаться, як у вас.") : "Опису поки немає"}</p>`}`,
    rows: cardRows([
      room ? cardRow({ icon: "people", title: seats ? seat("line", seats) : "Хто йде", sub: seats && !past && !cancelled ? seat("free", seats) : e.attendee_count > 0 ? `<span data-seats="count">Учасників: ${Number(e.attendee_count)}</span>` : "", tag: "button", attrs: 'popovertarget="card-people"' })
        : live ? cardRow({ icon: "people", title: "З ким піти", sub: groups ? `${plural(groups, ["шукає", "шукають", "шукають"])} компанію` : "знайти чи покликати", tag: "button", attrs: groups ? 'popovertarget="card-company"' : 'data-lock="company"' }) : "",
      cardRow({ icon: "pin", title: where ? esc(where) : lacks?.("Ще без адреси") ?? "Місце", sub: locked ? `<span data-address-hidden>${lockedAddressText(e)}</span>` : near ? esc(near) : where !== e.city ? esc(e.city ?? "") : "", tag: "button", attrs: 'popovertarget="card-place"' }),
      ask,
      artist ? cardRow({ icon: "bell", title: title.toLowerCase().includes(artist.name.toLowerCase()) ? "Стежити за артистом" : `Стежити: ${esc(artist.name)}`, tag: "button", attrs: `data-lock="artist" data-name="${esc(artist.name)}"` }) : "",
    ]),
    word: esc(cancelled ? "Подію скасовано" : past ? "Подію завершено" : cost ? cost[0].toUpperCase() + cost.slice(1) : room ? "Безкоштовно" : e.canonical_url ? "Ціну вкаже джерело" : "Вхід уточнюйте"),
    note,
  };
}

/** «Укриття за 24 м» чи «Метро за 132 м» — найближче, підписом до місця. */
export function nearWords(shelters) {
  const nearest = (Array.isArray(shelters) ? shelters : []).filter((s) => Number(s?.distance_m) > 0).sort((a, b) => (a.kind === "metro") - (b.kind === "metro") || a.distance_m - b.distance_m)[0];
  return nearest ? `${nearest.kind === "metro" ? "Метро" : "Укриття"} за ${Number(nearest.distance_m)} м` : "";
}

/**
 * Рейка «Схоже цими днями» — порт `SimilarRules` (core/domain): той самий жанр за 3 дні довкола, інакше — що ще того ж
 * вечора чи дня. `entries` — згорнутий індекс міста; повертає { title, ids, all } або null, коли показати нічого.
 */
export function similar(entries, event, now = new Date()) {
  const tz = event.time_zone || "Europe/Kyiv", start = new Date(event.starts_at), anchor = start > now ? start : now;
  const evening = (date) => Number(timeOf(date, tz).slice(0, 2)) >= 17, own = normTitle(String(event.title ?? ""));
  const nearest = (a, b) => a.days - b.days || a.gap - b.gap || (a.id < b.id ? -1 : 1);
  const near = entries.flatMap((entry) => {
    const sessions = entry.sessions ?? [entry];
    if (sessions.some((s) => s.id === event.id) || normTitle(entry.title) === own) return [];
    return sessions.map((s) => ({ id: s.id, category: entry.category, at: new Date(s.startsAt) })).filter((s) => s.at > now)
      .map((s) => ({ ...s, days: Math.abs(dayNumber(s.at, tz) - dayNumber(anchor, tz)), gap: Math.floor(Math.abs(s.at - anchor) / 6e4) }))
      .filter((s) => s.days <= 3).sort(nearest).slice(0, 1);
  }).sort(nearest);
  const ids = (list) => list.slice(0, 8).map((s) => s.id);
  const genre = near.filter((s) => s.category === event.category);
  if (genre.length >= 2) return { title: "Схоже цими днями", ids: ids(genre), all: genre.length > 8 ? entries.filter((e) => e.category === event.category).length : 0 };
  const late = evening(start), same = near.filter((s) => dayNumber(s.at, tz) === dayNumber(start, tz) && (late && evening(s.at)) === late
    && (s.category === event.category || s.category !== "kids"));
  return same.length >= 2 ? { title: late ? "Того ж вечора" : "Того ж дня", ids: ids(same), all: 0 } : null;
}
/** Картка рейки: афіша, коли, назва й місце. Посилання справжнє; шторка афіші відкриває подію в собі (`data-id`). */
export function similarCard(card, now = new Date()) {
  const category = CATEGORIES[card.category] ? card.category : "social", image = httpsOrNull(card.image_url);
  return `<a class="card-near g-${category} cat-${category}" href="/e/${esc(card.id)}" data-id="${esc(card.id)}"><span class="art cat-${category}">${glyph(category, "glyph")}${image ? `<img src="${esc(image)}" alt="" loading="lazy" decoding="async" data-photo>` : ""}</span>
    <small>${esc(cardWhen(card, now))}</small><b>${esc(cardTitle(card))}</b><span class="at">${esc(card.place_name || card.city || "")}</span></a>`;
}
