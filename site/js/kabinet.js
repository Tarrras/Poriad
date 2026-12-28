// Кабінет організатора poriad.app/kabinet (docs/organizers-1.5.md, 1.2, 1.4, 1.5): створити й вести спільнотну подію з
// комп'ютера. Маршрути в #: «#/» — мої події, «#/new», «#/e/{id}» — дії й учасники, «#/e/{id}/edit», «#/account» — акаунт
// організатора. Вхід (Google або пошта з паролем, docs/web-auth.md) — auth.js, дані —
// ті самі функції бази, що в застосунку; сторінка перевіряє лише очевидне, решту каже сервер. Чисті правила вгорі (дати,
// тривалість, медіа, текст для Threads) перевіряє `node tools/kabinet_test.mjs`; DOM — нижче, лише в браузері.
import { SUPABASE, CATEGORIES, CATEGORY_COLORS, CITIES, cityOf, displayTitle, esc, overline, mapStyle, threadsPost, threadsIntent, announceFacts, httpsOrNull, priceText, plural, EVENTS, POST_MONTHS, payWay, PAY_ONLINE_FINE, eventCard, cardRow, aboutHtml, track, offerFacts, offerPeople, nightDay, nightTime, nightTerms } from "./poriad.js?v=62";
import { threadFeed, composer, openProof, forgetProofs, fit, jpeg, jpegFile, PHOTO, payStage } from "./chat.js?v=62";
import { alive, still } from "./live.js?v=62";
import { sky } from "./sky.js?v=62";
import { parseEvent } from "./announce.js?v=62";
import { loadLibre } from "./city.js?v=62";
import { addressAt, findAddress } from "./geo.js?v=62";
import { session, verifyCode, google, completeRedirect, rpc, upload, signOut, inAppBrowser, browserLink, signInWithPassword, signUp, resendSignup,
  requestRecovery, updatePassword, reauthenticate, verifyPassword, currentUser, updateMetadata, signInMethods, isEmail, MIN_PASSWORD, MAX_PASSWORD } from "./auth.js?v=62";

// ---- Дати. Усі п'ять міст в одному поясі; подія з іншим поясом (з застосунку) редагується у своєму.
export const TZ = "Europe/Kyiv";
const HOUR = 36e5;

const formats = new Map();
function parts(ms, tz) {
  if (!formats.has(tz)) formats.set(tz, new Intl.DateTimeFormat("en-CA", { timeZone: tz, hourCycle: "h23", year: "numeric", month: "2-digit", day: "2-digit", hour: "2-digit", minute: "2-digit", second: "2-digit" }));
  return Object.fromEntries(formats.get(tz).formatToParts(ms).map((p) => [p.type, p.value]));
}
/** Місцевий годинник мінус UTC у мить `ms`. */
function offset(ms, tz) {
  const p = parts(ms, tz);
  return Date.UTC(p.year, p.month - 1, p.day, p.hour, p.minute, p.second) - Math.floor(ms / 1000) * 1000;
}
/** Місцеві дата й година (`YYYY-MM-DD`, `HH:MM`) → ISO UTC. Двічі: зсув поясу в цю мить може відрізнятися (літній час). */
export function instant(date, time, tz = TZ) {
  const wall = Date.parse(`${date}T${time}:00Z`);
  if (!date || !time || Number.isNaN(wall)) return null;
  return new Date(wall - offset(wall - offset(wall, tz), tz)).toISOString();
}
/** ISO → місцеві `{date, time}`. */
export function local(iso, tz = TZ) {
  const p = parts(Date.parse(iso), tz);
  return { date: `${p.year}-${p.month}-${p.day}`, time: `${p.hour}:${p.minute}` };
}
const addDays = (date, days) => { const [y, m, d] = date.split("-").map(Number); return new Date(Date.UTC(y, m - 1, d + days)).toISOString().slice(0, 10); };

/**
 * «Повторити» (1.5): на тиждень пізніше, і ще на тиждень, поки початок не в майбутньому. Тиждень — місцевим календарем,
 * як `EventRepeat` у застосунку, тож перехід на зимовий час не зсуває годину.
 */
export function repeatTimes(startsAt, endsAt, tz = TZ, now = Date.now()) {
  let start = local(startsAt, tz), end = local(endsAt, tz);
  do {
    start = { ...start, date: addDays(start.date, 7) };
    end = { ...end, date: addDays(end.date, 7) };
  } while (Date.parse(instant(start.date, start.time, tz)) <= now);
  return { start, end };
}

/** Тривалість чипами, як у застосунку (`commonDurations`); решта — полем кінця. */
export const DURATIONS = [1, 2, 3];
/** Кінець через `minutes` від початку — місцеві дата й година, з переходом через північ. */
export function endAfter(date, time, minutes, tz = TZ) {
  const start = instant(date, time, tz);
  return start ? local(new Date(Date.parse(start) + minutes * 6e4).toISOString(), tz) : null;
}
/** «2 год», «1 год 30 хв», «45 хв» — як `durationLabel` у застосунку. */
export function durationLabel(minutes) {
  const hours = Math.floor(minutes / 60), rest = minutes % 60;
  return hours === 0 ? `${rest} хв` : rest === 0 ? `${hours} год` : `${hours} год ${rest} хв`;
}

// ---- Фото й відео (1.2): фото стискає браузер, відео — лише готовий mp4.
export const MEDIA = { max: 5, side: PHOTO.side, photoBytes: PHOTO.bytes, videoBytes: 50 * 1024 * 1024, videoSeconds: 30 };
/** Що не так із файлом ще до відкриття: null — можна. `count` — скільки вже вибрано. */
export function mediaProblem({ type = "", size = 0 }, count) {
  if (count >= MEDIA.max) return "Уже 5 файлів — більше не можна";
  if (type.startsWith("image/")) return null;
  if (!type.startsWith("video/")) return "Лише фото чи відео mp4";
  if (type !== "video/mp4") return "Відео — лише mp4";
  if (size > MEDIA.videoBytes) return "Відео до 30 секунд і 50 МБ.";
  return null;
}
/** Тривалість з `<video>`; невідома (NaN, Infinity) — теж задовга. Півсекунди запасу на округлення контейнера. */
export const videoTooLong = (seconds) => !(seconds <= MEDIA.videoSeconds + 0.5);
export { fit }; // chat.js: спільне з розмовою (скріншот оплати)

// ---- Ціна (1.7): лише ціна, гроші — з організатором напряму. Порожньо — безкоштовно.
export const PRICE_TEXT = "Ціна — від 1 до 100 000 ₴";
/** Подія без запису: квитки за посиланням або вільний вхід. Клієнтам сервер віддає її як оголошення (`origin = 'partner'`). */
export const TICKET_URL = /^https:\/\/[^\s<>"]{4,490}$/;
/** Своя подія в кабінеті: з записом чи без. */
export const isOwn = (e, id) => Boolean(e && id) && e.organizer_id === id && (e.origin === "community" || e.origin === "partner");
/** Як потрапити на подію, з того, що віддає сервер. */
export const howOf = (e) => (e?.origin === "partner" ? (e.canonical_url ? "tickets" : "open") : "signup");
/** Склад події (20261130120000): до восьми імен. */
export const LINEUP_MAX = 8;
/**
 * Склад → запит `set_event_lineup`: вибрані з каталогу — id, вписані руками — іменами (сервер знайде за назвою або
 * додасть). Свого артиста (власник) сервер ставить сам, тож його не шлемо.
 */
export function lineupParams(list) {
  const picked = (list ?? []).filter((a) => !a.own);
  return { p_artists: picked.filter((a) => a.id).map((a) => a.id), p_new: picked.filter((a) => !a.id).map((a) => ({ name: a.name })) };
}
/** Хто це в підказках і «своєму»: клуб веде сторінку `/a/` так само, як гурт (20261208120000). */
export const artistKind = (kind) => ({ group: "Гурт", club: "Клуб" })[kind] ?? "Артист";
/** Підказки складу: знайдені без уже доданих; останнім — «додати», якщо такого імені ще нема ні серед знайдених, ні в складі. */
export function lineupChoices(found, text, chosen = []) {
  const q = text.trim(), same = (name) => String(name ?? "").trim().toLowerCase() === q.toLowerCase();
  const list = (found ?? []).filter((a) => !chosen.some((c) => c.id === a.id))
    .map((a) => ({ id: a.id, name: a.name, label: a.name, detail: artistKind(a.kind) }));
  if (q.length >= 2 && !(found ?? []).some((a) => same(a.name)) && !chosen.some((c) => same(c.name))) list.push({ add: true, name: q, label: `Немає в списку — додати «${q}»`, detail: "" });
  return list;
}
/** Що сказати на «Подію створено» про серію: усі дати чи скільки встигли. */
export function seriesNote(series) {
  if (!series) return "";
  if (series.made === series.count) return `Серія: ${plural(series.count, EVENTS)}, по одній на тиждень. Усі — в «Моїх подіях».`;
  return `Серія: створено ${series.made} з ${series.count}. ${series.error ? `${series.error}. ` : ""}Решту дат додайте через «Повторити».`;
}
/** Серія (20261130120000): «щотижня» — окремі події, до дванадцяти разом з першою. */
export const SERIES_MAX = 12;
/** Дати подій 2…count: той самий день тижня й година. Перша подія — сама чернетка. */
export function seriesDates(d, count) {
  const shift = (date, days) => { const [y, m, day] = String(date).split("-").map(Number); return new Date(Date.UTC(y, m - 1, day + days)).toISOString().slice(0, 10); };
  const total = Math.min(Math.max(Math.round(+count) || 1, 1), SERIES_MAX);
  return Array.from({ length: total - 1 }, (_, i) => ({ startDate: shift(d.startDate, 7 * (i + 1)), endDate: shift(d.endDate, 7 * (i + 1)) }));
}
// ---- Серія після створення (20261201120000): `series_events` — події серії за початком; «ця й наступні» — у кабінеті.
/** «Наступні»: події серії після цієї, які ще не почались і не скасовані. */
export function seriesAfter(list, id, now = Date.now()) {
  const i = (list ?? []).findIndex((e) => e.id === id);
  return i < 0 ? [] : list.slice(i + 1).filter((e) => e.status === "published" && Date.parse(e.starts_at) > now);
}
/**
 * Правка «цієї й наступних»: наступна подія `e` лишається на своїй даті — перенесення цієї її не зсуває. Годину початку
 * й тривалість бере з форми, лише якщо їх змінили (`was` — ця подія до правки): виправлене окремо не губиться.
 */
export function seriesWhen(d, was, e) {
  const span = (x) => Date.parse(instant(x.endDate, x.endTime, d.tz)) - Date.parse(instant(x.startDate, x.startTime, d.tz));
  const start = local(e.starts_at, d.tz);
  const time = d.startTime === was.startTime ? start.time : d.startTime;
  const ms = span(d) === span(was) ? Date.parse(e.ends_at ?? e.starts_at) - Date.parse(e.starts_at) || 2 * HOUR : span(d);
  const end = endAfter(start.date, time, ms / 6e4, d.tz);
  return { startDate: start.date, startTime: time, endDate: end.date, endTime: end.time };
}
/** «Серія: N подій» і дати: решта — посиланнями на свої екрани, скасована — закреслена. */
export function seriesLine(list, id) {
  const day = (e) => new Intl.DateTimeFormat("uk-UA", { timeZone: e.time_zone || TZ, day: "numeric", month: "short" }).format(new Date(e.starts_at));
  const mark = (e) => (e.status === "cancelled" ? ' class="void" title="Скасовано"' : "");
  return `<b>Серія: ${plural(list.length, EVENTS)}</b>` + list.map((e) => (e.id === id ? `<span aria-current="true"${mark(e)}>${day(e)}</span>`
    : `<a href="#/e/${esc(e.id)}"${mark(e)}>${day(e)}</a>`)).join("");
}
export const cancelSeriesQuestion = (rest) => `Скасувати цю подію й ще ${plural(rest, ["наступну", "наступні", "наступних"])} — разом ${plural(rest + 1, EVENTS)}? `
  + "Учасники отримають сповіщення, а повернути події не вийде.";
/** Підсумок дії над «цією й наступними» (`cancel` — скасування, інакше правка): збій посеред серії зробленого не ховає. */
export function seriesResult(s, cancel = false) {
  const lead = cancel ? "Скасовано" : "Разом з наступними";
  if (s.made === s.count) return `${lead}: ${plural(s.count, EVENTS)}.`;
  return `${lead}: ${s.made} з ${s.count}. ${s.error ? `${s.error.replace(/\.$/, "")}. ` : ""}Решту ${cancel ? "скасуйте" : "відредагуйте"} окремо.`;
}
export function priceProblem(price) {
  const text = String(price ?? "").trim();
  if (!text) return null;
  const value = Number(text);
  return Number.isInteger(value) && value >= 1 && value <= 100000 ? null : PRICE_TEXT;
}
/** `p_price`: завжди явно — 0 прибирає ціну (null сервер читає як старий клієнт і ціну лишає). */
export const priceParam = (price) => String(price ?? "").trim() ? Math.round(Number(price)) : 0;

// ---- «Пост для Threads» (1.5) — у poriad.js: той самий текст ділить і сторінка події (1.6).
export { threadsPost, threadsIntent, ABOUT_MAX } from "./poriad.js?v=62";

// ---- Анімації публікації (1.6, design/lottie/LICENSES.md): корінець запечений кольором музики — фарбуємо в жанр.
const MUSIC_STUB = [0x60, 0x41, 0xb1].map((v) => v / 255);
/** Копія даних Lottie, де заливки й обведення кольору музики в шарі «Stub» — кольором `hex` (#rrggbb). */
export function recolorStub(data, hex) {
  if (!/^#[0-9a-f]{6}$/i.test(hex ?? "")) return data;
  const target = [1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16) / 255);
  const out = structuredClone(data);
  const walk = (node) => {
    if (Array.isArray(node)) return node.forEach(walk);
    if (!node || typeof node !== "object") return;
    if ((node.ty === "fl" || node.ty === "st") && node.c?.a === 0 && MUSIC_STUB.every((v, i) => Math.abs(node.c.k[i] - v) < 0.01)) {
      node.c.k = [...target, node.c.k[3] ?? 1];
    }
    Object.values(node).forEach(walk);
  };
  out.layers.filter((layer) => layer.nm === "Stub").forEach(walk);
  return out;
}

/**
 * Вставлений анонс без того, чого людина не бачить: керівних і форматних символів, ігнорованих (DI: нульова ширина,
 * теги U+E0000, селектори варіанта, порожні літери), приватних, непарних сурогатів і порожнього Брайля — крім переносу,
 * табуляції, ZWJ і FE0F. Те саме, що `clean` у supabase/functions/parse-announcement/announce.ts: функція чистить і
 * сама, а тут — щоб і запасний опис був чистий.
 */
export function cleanText(text) {
  return text.replace(/\r\n?/g, "\n").replace(/[\p{Cc}\p{Cf}\p{DI}\p{Co}\p{Cs}\u2800]/gu, (c) => ("\n\t\u200D\uFE0F".includes(c) ? c : ""));
}

/** Анонс не розібрали: перший непорожній рядок без емодзі й хештегів — назва (до 120). */
export function firstLine(text) {
  const line = text.split("\n").map((l) => l.replace(/\p{Extended_Pictographic}|️|‍|#[\p{L}\p{N}_]+/gu, "").replace(/\s+/g, " ").trim()).find(Boolean) ?? "";
  return line.slice(0, 120).trim();
}

/**
 * Що робить «Опублікувати». Нову подію створює create_event. Файли вантажимо, коли список медіа змінився (нові,
 * скопійовані, прибрані чи переставлені), і тоді p_media — новий список, навіть порожній; інакше p_media null, і сервер
 * медіа не чіпає. update_event — при редагуванні, коли є що вантажити, і на повторі після збою (`existed`: create_event
 * повертає вже створену подію, не оновлюючи полів, тож правки між спробами інакше загубились би).
 */
export function publishPlan({ editing = false, existed = false, items, original = "" }) {
  const upload = items.some((m) => m.blob || m.copied) || items.map((m) => m.url).join(" ") !== original;
  return { create: !editing, upload, update: editing || existed || upload };
}

const DRAFT = "poriad.kabinet.draft";
const FILES = "poriad.kabinet";
const ANNOUNCE = "poriad.kabinet.announce"; // sessionStorage: анонс зі сторінки сайту (js/maker.js)
export function writeDraft(draft) { try { draft ? localStorage.setItem(DRAFT, JSON.stringify(draft)) : localStorage.removeItem(DRAFT); } catch { /* приватне вікно */ } }
/** Вихід з акаунта: на спільному комп'ютері наступний не має побачити чужої чернетки (з чатом після «Повторити») і файлів. */
export function forgetDraft() {
  writeDraft(null);
  try { indexedDB.deleteDatabase(FILES); } catch { /* приватне вікно */ }
}

/** Нумерований список для організатора («Скопіювати список»). */
export const rosterText = (people) => people.map((p, i) => `${i + 1}. ${p.display_name || "Учасник"}`).join("\n");

// ---- Помилки сервера тими самими текстами, що в застосунку (ApiErrors.kt + strings.xml).
const SESSION = "Увійдіть у свій профіль";
const LINK_EXPIRED = "Посилання застаріло або вже використане. Надішліть новий лист";
const ERRORS = {
  AUTH_REQUIRED: SESSION, session_expired: SESSION,
  ACCOUNT_RESTRICTED: "Обліковий запис обмежено. Напишіть у підтримку",
  TOO_MANY_EVENTS: "Забагато подій за добу. Спробуйте завтра",
  OBJECTIONABLE_CONTENT: "Текст містить слова, які ми не публікуємо. Перепишіть, будь ласка.",
  INVALID_IMAGE_URL: "Не вдалося завантажити зображення",
  INVALID_TITLE: "Назва — щонайменше 3 символи",
  INVALID_DESCRIPTION: "Опис — щонайменше 10 символів",
  INVALID_AGE_LIMIT: "Вік — від 18; «до» не менше за «від» і не більше 120",
  INVALID_CONTACT_URL: "Посилання на чат — лише https://, без пробілів",
  INVALID_PRICE: PRICE_TEXT,
  START_MUST_BE_FUTURE: "Початок — дата й час у майбутньому",
  CAPACITY_BELOW_ATTENDANCE: "Не можна зменшити кількість місць нижче за тих, хто вже йде",
  EVENT_CANCELLED: "Подію скасовано",
  EVENT_NOT_FOUND: "Подія недоступна",
  PLACE_TAKEN: "Цей заклад уже веде інший акаунт. Якщо він ваш — напишіть на hello@poriad.app",
  ARTIST_TAKEN: "Цього артиста вже веде інший акаунт. Якщо це ви — напишіть на hello@poriad.app",
  TOO_MANY_CLAIMS: "Можна вести до трьох закладів і трьох артистів. Більше — напишіть на hello@poriad.app",
  PLACE_NOT_FOUND: "Заклад не знайдено. Спробуйте ще раз",
  ARTIST_NOT_FOUND: "Артиста не знайдено. Спробуйте ще раз",
  INVALID_PLACE_NAME: "Назва закладу — від 2 до 120 символів",
  INVALID_PLACE: "Оберіть адресу з підказок",
  TOO_MANY_ARTISTS: "У складі — до 8 імен, нових артистів — до 10 на добу",
  INVALID_LINEUP: "Склад не зберігся. Спробуйте ще раз",
  GATHER_INVALID: "Поріг не підходить: мінімум — від 2 до кількості місць, рішення — не пізніше ніж за годину до початку",
  GATHER_CLOSED: "Рішення про поріг уже ухвалено, його не змінити",
  INVALID_SERIES: "Серію не вдалося продовжити. Додайте решту дат через «Повторити»",
  INVALID_TICKET_URL: "Посилання на квитки — адреса сторінки продажу, що починається з https://",
  ENTRY_LOCKED: "Спосіб входу вже не змінити: на подію записались або шукають компанію",
  INVALID_SLUG: "Адреса — від 3 до 32 символів: латинські літери, цифри й дефіс усередині",
  SLUG_TAKEN: "Ця адреса вже зайнята. Спробуйте іншу",
  INVALID_ARTIST_NAME: "Імʼя артиста — від 2 до 120 символів",
  NOT_ORGANIZER: "Ця дія доступна лише організатору",
  EVENT_FULL: "Вільних місць уже немає",
  TOO_MANY_MOVES: "Забагато спроб. Спробуйте трохи пізніше",
  SERVICE_INVALID: "Перевірте пропозицію: назва від 3 до 80 символів, людей від 1 до 1000, ціна до 1 000 000 ₴",
  SERVICES_LIMIT: "Можна до шести пропозицій. Приберіть одну, щоб додати нову",
  NOT_FOUND: "Цього вже немає. Оновіть сторінку",
  NIGHT_INVALID: "Перевірте вечір: дата не в минулому й не далі пів року, місткість до 2000, сума до 1 000 000 ₴",
  NIGHTS_LIMIT: "Можна до 40 вільних вечорів наперед. Приберіть кілька, щоб додати нові",
  REQUEST_INVALID: "Опишіть подію (до 1000 символів) і підтвердьте пошту",
  REQUEST_LIMIT: "Ви вже подали заявку на цей вечір або 5 заявок за добу. Спробуйте завтра",
  otp_expired: "Код не підійшов або застарів. Надішліть новий",
  over_email_send_rate_limit: "Забагато листів за годину. Спробуйте трохи пізніше",
  over_request_rate_limit: "Забагато спроб. Спробуйте трохи пізніше",
  email_address_invalid: "Вкажіть коректний email",
  validation_failed: "Вкажіть коректний email",
  // Пошта з паролем (Supabase Auth, `error_code`).
  invalid_credentials: "Неправильна пошта або пароль. Пароля ще нема? Натисніть «Забули пароль?»",
  user_already_exists: "Акаунт з цією поштою вже є. Увійдіть з паролем чи через Google",
  signup_disabled: "Реєстрація зараз недоступна. Напишіть нам: hello@poriad.app",
  user_banned: "Обліковий запис обмежено. Напишіть у підтримку",
  same_password: "Новий пароль збігається з поточним",
  current_password_mismatch: "Поточний пароль не підходить",
  current_password_required: "Введіть поточний пароль",
  reauthentication_not_valid: "Код не підійшов або застарів. Надішліть новий",
  pkce_missing: "Вхід почався в іншій вкладці чи браузері. Відкрийте посилання там, де його просили, або почніть ще раз тут",
  flow_state_expired: LINK_EXPIRED,
  flow_state_not_found: LINK_EXPIRED,
  // Оплата онлайн і розмови (docs/organizer-events.md).
  PAYMENT_DETAILS: "Реквізити (картка, IBAN, банка) не пишуть у назві, описі, адресі чи посиланні. Надсилайте їх у чаті учасників (Telegram), який ви додали",
  TOO_MANY_MESSAGES: "Забагато повідомлень. Зачекайте хвилину",
  CHAT_CLOSED: "Розмову закрито: подія давно минула",
  INVALID_MESSAGE: "Повідомлення — до 2000 символів",
  NOT_MEMBER: "Написати можна лише тим, хто записався, подав заявку чи вже писав вам",
  // Сторінку відкрили, поки оплату онлайн ще не вимкнули (20261125160000_pay_online_switch).
  PAY_ONLINE_OFF: "Оплату онлайн тимчасово вимкнено. Оновіть сторінку — подія буде з оплатою на місці",
  // Безпека оплати онлайн (20261125170000_pay_online_safety).
  PAY_ONLINE_LIMIT: "Ціна чи кількість місць більші, ніж зараз можна вам з оплатою онлайн. Зменште їх або оберіть «На місці»",
  PAY_TERMS_REQUIRED: "Погодьтеся з Правилами оплати онлайн",
  REFUND_POLICY_REQUIRED: "Оберіть, як повертаєте гроші",
  PAY_ONLINE_BLOCKED: "Оплату онлайн для вас призупинено після скарг учасників. Оберіть «На місці» чи напишіть на hello@poriad.app",
  // Промокод (20261204120000_promo_pins).
  INVALID_PROMO_CODE: "Промокод — від 2 до 30 знаків: латинські літери, цифри, «-» і «_», без пробілів",
  INVALID_PROMO_NOTE: "«Що дає» — до 60 символів",
  INVALID_PROMO_UNTIL: "«Діє до» — дата, що ще не минула, і не пізніше за кінець події",
  EVENT_ENDED: "Подія вже минула чи скасована: промокод до неї не додати",
};
/** Реквізити в розмові події «на місці»: інший текст, ніж для опису. */
export const TALK_PAYMENT_DETAILS = "Реквізити в розмові — лише для подій з оплатою онлайн. Увімкніть її в редагуванні: «Як платять» → «Онлайн».";
/** Те саме, коли оплату онлайн вимкнено вимикачем: увімкнути її в редагуванні зараз не можна. */
export const TALK_PAY_OFF = "Реквізити в розмовах «Поряд» не надсилаються. Напишіть їх у чаті учасників (Telegram), який ви додали до події.";
/** Реквізити в чаті події: його бачать усі учасники. */
export const GROUP_PAYMENT_DETAILS = "Реквізити в чаті події не надсилаються: його бачать усі учасники.";
export function errorText(error) {
  if (error?.code === "weak_password") return weakPasswordText(error.reasons);
  if (ERRORS[error?.code]) return ERRORS[error.code];
  const status = error?.status;
  if (!status) return "Немає звʼязку. Перевірте інтернет і спробуйте ще раз";
  if (status === 401) return SESSION;
  if (status === 403) return ERRORS.NOT_ORGANIZER;
  if (status === 429) return ERRORS.TOO_MANY_MOVES;
  return status < 500 ? "Не вдалося виконати дію. Перевірте дані та час події" : "Сервіс тимчасово недоступний. Спробуйте ще раз";
}

/** Слабкий пароль словами (`weak_password` з `reasons`): витік — окремо, бо довжина там може бути й достатня. */
export function weakPasswordText(reasons) {
  if (reasons?.includes("pwned")) return "Цей пароль є серед зламаних у відомих витоках. Оберіть інший";
  if (reasons?.includes("characters")) return "Пароль надто простий: додайте великі й малі літери, цифри чи символи";
  return `Пароль — щонайменше ${MIN_PASSWORD} символів`;
}
/** Відмова з повернення від Google чи з листа: протухле посилання каже `otp_expired` так само, як хибний код. */
export function redirectErrorText(error) {
  return ["otp_expired", "flow_state_expired", "flow_state_not_found"].includes(error?.code) ? LINK_EXPIRED : errorText(error);
}

// ---- Пароль і акаунт: правила без DOM.

/** Імʼя акаунта (як `handle_new_user` і застосунок): 2–60 символів. Текст помилки або "". */
export const nameProblem = (name) => (name.length < 2 || name.length > 60 ? "Вкажіть імʼя від 2 до 60 символів" : "");
/** Посилання на чат: лише https://, без пробілів (`INVALID_CONTACT_URL`). */
export const contactOk = (url) => Boolean(httpsOrNull(url)) && !/\s/.test(url);

// ---- Промокод (docs/promo-pins-2026-11.md): лише на своїй події, окремим `set_event_promo`; порожній код прибирає.
export const PROMO_CODE = /^[A-Za-z0-9_-]{2,30}$/;
/** Чернетка → аргументи `set_event_promo`. «Діє до» — до кінця цього дня, але не пізніше за кінець події; без дати — до початку (ставить сервер). */
export function promoArgs(d) {
  const code = String(d.promoCode ?? "").trim();
  if (!code) return { p_code: null, p_note: null, p_until: null };
  const end = instant(d.endDate, d.endTime, d.tz ?? TZ), day = d.promoUntil ? instant(addDays(d.promoUntil, 1), "00:00", d.tz ?? TZ) : null;
  return { p_code: code, p_note: String(d.promoNote ?? "").trim() || null, p_until: day && end && Date.parse(day) > Date.parse(end) ? end : day };
}
/** Незмінений промокод не шлемо. Без дати строк — початок події: зсунули початок — шлемо знову, щоб строк поїхав слідом. */
export function promoKey(d) {
  const args = promoArgs(d);
  return JSON.stringify({ ...args, start: args.p_code && !args.p_until ? instant(d.startDate, d.startTime, d.tz ?? TZ) : null });
}
/** Помилка блоку «Промокод» або "". Стоп-слова й реквізити в «Що дає» перевірить сервер. */
export function promoProblem(d, now = Date.now()) {
  const { p_code, p_note, p_until } = promoArgs(d);
  if (!p_code) return String(d.promoNote ?? "").trim() || d.promoUntil ? "Вкажіть промокод або зітріть «Що дає» і «Діє до»" : "";
  if (!PROMO_CODE.test(p_code)) return ERRORS.INVALID_PROMO_CODE;
  if ((p_note ?? "").length > 60) return ERRORS.INVALID_PROMO_NOTE;
  return p_until && Date.parse(p_until) <= now ? ERRORS.INVALID_PROMO_UNTIL : "";
}

/** Новий пароль і повтор → текст помилки або "" (межі — як `AccountRules` у застосунку). */
export function passwordProblem(password, repeat = password) {
  if (!password || password.length < MIN_PASSWORD) return `Пароль — щонайменше ${MIN_PASSWORD} символів`;
  if (password.length > MAX_PASSWORD) return `Пароль — до ${MAX_PASSWORD} символів`;
  if (password !== repeat) return "Паролі не збігаються";
  return "";
}
/**
 * Як змінювати пароль у цій сесії (`amr`): `recovery` — відкрили посилання з листа, поточний не потрібен; `change` —
 * увійшли паролем, поточний обовʼязковий (його й перевіряємо, як застосунок); `set` — Google чи код з пошти: пароля може
 * й не бути, тож поточний — лише якщо він є.
 */
export const passwordMode = (methods) => (methods.includes("recovery") ? "recovery" : methods.includes("password") ? "change" : "set");

/** Способи входу акаунта словами — з `identities` і `app_metadata.providers` Auth. */
export function providersText(user) {
  const names = { email: "пошта", google: "Google", apple: "Apple" };
  const found = new Set([...(user?.identities ?? []).map((i) => i?.provider), ...(user?.app_metadata?.providers ?? [])].filter(Boolean));
  const order = Object.keys(names);
  return [...found].sort((a, b) => (order.indexOf(a) + 1 || 99) - (order.indexOf(b) + 1 || 99)).map((p) => names[p] ?? p).join(" · ") || "—";
}

/**
 * Налаштування нових подій організатора: `user_metadata.kabinet` акаунта (Auth), тож вони ті самі на будь-якому
 * компʼютері. Чужі чи биті значення (метадані пише сам клієнт) відкидаємо.
 */
export function editorDefaults(meta) {
  const d = meta?.kabinet;
  if (!d || typeof d !== "object") return {};
  const out = {};
  if (CITIES.some((c) => c.name === d.city)) out.city = d.city;
  if (typeof d.contact === "string" && d.contact.length <= 500 && contactOk(d.contact)) out.contact = d.contact;
  if (typeof d.approval === "boolean") out.approval = d.approval;
  return out;
}

/**
 * Слова про учасників за способом оплати — однаково в таблиці й у розмові: з оплатою онлайн заявка — «Чекає оплати», а
 * схвалити — «Оплату отримано».
 */
export const payWords = (online) => (online
  ? { waiting: "Чекає оплати", approve: "Оплату отримано", approved: "Оплачено", done: "Оплату підтверджено" }
  : { waiting: "Заявка", approve: "Схвалити", approved: "У списку", done: "Схвалено" });

/** Питання перед «Відхилити» — однаково з таблиці й з розмови: людина отримає сповіщення, а гроші повертає організатор. */
export const declineQuestion = (name, online) => `Відхилити заявку? ${name || DEFAULT_NAME} отримає сповіщення, що заявку відхилено.`
  + (online ? " Якщо оплата вже прийшла, поверніть гроші: «Поряд» цього не робить." : "");

/**
 * Хто в розмові з організатором (кабінет): стан людини на цій події з ростера й заявок; без запису — лише питає. `stage` —
 * де заявка з оплатою онлайн за розмовою (chat.js, payStage): надіслала скріншот — «Скріншот надіслано».
 */
export function talkStatus(user, { roster = [], requests = [], payOnline = false, stage = "details" } = {}) {
  const words = payWords(payOnline);
  const approved = roster.find((p) => p.user_id === user), request = requests.find((p) => p.user_id === user);
  if (approved) return { stamp: words.approved, tone: "success", at: approved.joined_at, via: approved.via, pending: false };
  if (request) return { stamp: payOnline && stage === "proof" ? "Скріншот надіслано" : words.waiting, tone: "accent", at: request.joined_at, via: request.via, pending: true };
  return { stamp: "Питає", tone: "", at: null, via: null, pending: false };
}
/** Рядки картки учасника в розмові: профіль (`profile_card`) і стан запису. Пошти не показуємо — її нема й у картці. */
export function talkFacts(card, status, tz = TZ) {
  const attended = Number(card?.attended) || 0, organized = Number(card?.organized) || 0;
  const profile = [sinceText(card?.member_since, tz), attended ? `відвідано подій: ${attended}` : "", organized ? `організовано: ${organized}` : ""]
    .filter(Boolean).join(" · ");
  const when = status.at ? new Intl.DateTimeFormat("uk-UA", { timeZone: tz, day: "numeric", month: "long", hour: "2-digit", minute: "2-digit" }).format(new Date(status.at)) : "";
  const joined = status.at ? `${status.pending ? "Заявка" : "Записались"} ${when} · ${status.via === "web" ? "з вебу" : "із застосунку"}`
    : "Ще не записались на подію";
  return { profile, joined };
}

/** «з нами з жовтня 2026», як шапка профілю в застосунку. */
export function sinceText(iso, tz = TZ) {
  const ms = Date.parse(iso ?? "");
  if (Number.isNaN(ms)) return "";
  const { year, month } = parts(ms, tz);
  return `з нами з ${POST_MONTHS[Number(month) - 1]} ${year}`;
}

/** Рядки картинки для сторіз: слова по ширині `max`, не більше `lines`; що не влізло — «…» в останньому. */
export function wrapLines(text, max, measure, lines = 3) {
  const out = [];
  for (const word of String(text ?? "").trim().split(/\s+/).filter(Boolean)) {
    if (out.length && measure(`${out.at(-1)} ${word}`) <= max) out[out.length - 1] += ` ${word}`;
    else out.push(word);
  }
  if (out.length <= lines) return out;
  const kept = out.slice(0, lines);
  let tail = kept[lines - 1];
  while (tail.length > 1 && measure(`${tail}…`) > max) tail = tail.slice(0, -1).trimEnd();
  kept[lines - 1] = `${tail}…`;
  return kept;
}

// ================= Сторінка =================

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const DEFAULT_NAME = "Учасник"; // так `handle_new_user` називає акаунт без імені: людина ще не назвалась
const $ = (selector, root = document) => root.querySelector(selector);
const $$ = (selector, root = document) => [...root.querySelectorAll(selector)];
let ui; // site/js/ui.js: квитки, значки й тост. Динамічно — тест імпортує цей файл без DOM.

let me = null; // рядок Auth: id, email, identities, user_metadata
let ready = null; // id, для якого імʼя й вік уже є
let card = null; // свій profile_card: імʼя, фото, «про вас», з якого часу, скільки подій
const busy = new Set();

let repeated = false; // чернетка нової події — копія «Повторити»
let hadDraft = false; // редактор нової події відкрито з незакінченої чернетки
const mode = () => editing ? "edit" : repeated ? "repeat" : "new";

/** Помилка, яку показуємо як є (перевірка поля), а не словами `errorText`. */
class Problem extends Error {}
/**
 * Дія форми чи кнопки: одна за раз (кнопка вимкнена, поки триває), помилка й підказка — у своїх рядках. `fn` кидає
 * помилку чи `Problem` і може повернути текст підказки.
 */
async function act(button, { error, note = null }, fn) {
  if (button.disabled) return;
  error.textContent = "";
  if (note) note.textContent = "";
  button.disabled = true;
  try {
    const text = await fn();
    if (note && text) note.textContent = text;
  } catch (e) {
    error.textContent = e instanceof Problem ? e.message : errorText(e);
  } finally {
    button.disabled = false;
  }
}

async function signedIn() {
  me = (await session().catch(() => null))?.user ?? null;
  if (!me) card = null;
  paintNav();
  if (me && card?.user_id !== me.id) loadCard().catch(() => {});
  return Boolean(me);
}

let cardLoad = null; // { id, promise } — profile_card у дорозі: вхід і сторінка акаунта питають його разом
/** Свій profile_card; `force` — перечитати (після входу з іншого акаунта чи на сторінці акаунта). */
function loadCard(force = false) {
  if (!force && card?.user_id === me.id) return Promise.resolve(card);
  const id = me.id;
  if (cardLoad?.id !== id) {
    const promise = rpc("profile_card", { p_user_id: id }).then((rows) => {
      if (me?.id !== id) return card; // поки чекали, людина вийшла чи ввійшла іншим акаунтом
      card = rows?.[0] ?? null;
      paintNav();
      return card;
    }).finally(() => { if (cardLoad?.promise === promise) cardLoad = null; });
    cardLoad = { id, promise };
  }
  return cardLoad.promise;
}
/** Імʼя з картки; «Учасник» — ще не назвався. */
const nameOf = (c) => (c?.display_name && c.display_name !== DEFAULT_NAME ? c.display_name : "");
const cardName = () => nameOf(card);
/** Аватар: фото або перша літера, як `Avatar` у застосунку. */
const avatarHtml = (name, url) => (url ? `<img src="${esc(url)}" alt="">` : esc([...(name || "?").trim()][0]?.toUpperCase() ?? "?"));
/** «Акаунт» у шапці — лише з входом, з фото чи літерою. */
function paintNav() {
  $("[data-account-link]").hidden = $("[data-orders-link]").hidden = $("[data-scenes-link]").hidden = !me;
  if (me) $("[data-nav-avatar]").innerHTML = avatarHtml(cardName() || me.email, card?.user_id === me.id ? card.avatar_url : null);
  // Підпис біля кнопки «Опублікувати»: від чийого імені вийде подія.
  const name = me && card?.user_id === me.id ? cardName() : "";
  $("[data-byline]").hidden = !name;
  $("[data-byline-name]").textContent = name;
}

/**
 * Запит до Supabase з токеном, коли його не дає auth.js: профіль, копія й видалення файлів, анонс. Тип — лише з тілом:
 * Storage відкидає DELETE з `application/json` без тіла.
 */
async function authed(path, init = {}) {
  const current = await session().catch(() => null);
  const response = await fetch(`${SUPABASE.url}${path}`, { ...init, headers: {
    apikey: SUPABASE.key, ...(init.body ? { "content-type": "application/json" } : {}), ...(current ? { authorization: `Bearer ${current.access_token}` } : {}),
  } });
  if (!response.ok) {
    const body = await response.json().catch(() => ({}));
    throw Object.assign(new Error(body.message || body.error || `HTTP ${response.status}`), { status: response.status, code: body.message || body.error || null });
  }
  return response;
}

// ---- Вхід організатора: Google (крім вбудованих браузерів) або пошта з паролем, як у застосунку. «Створити акаунт» —
// код з листа «Confirm signup» (чи посилання з нього), «Забули пароль?» — посилання з листа, по якому кабінет просить
// новий пароль. Вперше — імʼя. 18+ — рядком згоди, `confirm_adult` мовчки. Гості й учасники на /e/{id} входять Google
// або кодом з пошти (join.js) — та сама сесія.

const RESEND_AFTER = 60_000;
const returnTo = () => `${location.origin}/kabinet`;
const auth = { dialog: null, done: null, email: "", intent: null, flow: null, sentAt: 0 };

function step(name, note = "") {
  for (const el of $$("[data-step]", auth.dialog)) el.hidden = el.dataset.step !== name;
  for (const el of $$("[data-email]", auth.dialog)) el.textContent = auth.email;
  $("[data-auth-error]", auth.dialog).textContent = "";
  $("[data-auth-note]", auth.dialog).textContent = note;
  for (const button of $$("[data-resend]", auth.dialog)) cooldown(button);
  const inputs = $$(`[data-step="${name}"] input:not([type=hidden]):not([hidden])`, auth.dialog);
  (inputs.find((el) => !el.value) ?? inputs[0])?.focus();
}
/** «Надіслати ще раз» — не частіше, ніж раз на хвилину: ліміт листів Supabase на годину спільний для всіх. */
function cooldown(button) {
  const wait = auth.sentAt + RESEND_AFTER - Date.now();
  button.disabled = wait > 0;
  clearTimeout(button.timer);
  if (wait > 0) button.timer = setTimeout(() => { button.disabled = false; }, wait);
}

/**
 * Вікно входу; true — людина ввійшла й має імʼя. `at` — з якого кроку (`profile` — одразу імʼя, `password` — після
 * листа відновлення).
 */
function signIn({ lead = null, intent = null, at = "start" } = {}) {
  auth.intent = intent;
  $("[data-auth-lead]", auth.dialog).textContent = lead ?? "Тією самою поштою чи Google, що й у застосунку, — і ви побачите свої події.";
  step(at);
  if (!auth.dialog.open) auth.dialog.showModal();
  return new Promise((resolve) => { auth.done = resolve; });
}
function finishAuth(ok) {
  const done = auth.done;
  auth.done = null;
  if (auth.dialog.open) auth.dialog.close();
  done?.(ok);
}
/** Куди повернути людину з Google чи з листа: маршрут і «опублікувати», з якими вона пішла. */
const comeback = () => ({ hash: location.hash, ...auth.intent });

// Імʼя з Google ніхто не обирав, а воно стоїть біля подій («Організатор · …»): кожен один раз підтверджує, як його підписувати.
const NAME_CONFIRMED = "poriad:kab-name";
const nameConfirmed = () => { try { return localStorage.getItem(NAME_CONFIRMED) === me.id; } catch { return true; } };
const confirmName = () => { try { localStorage.setItem(NAME_CONFIRMED, me.id); } catch { /* приватне вікно */ } };

/** Чи має акаунт підтверджене імʼя (вік перевіряє створення події: `AGE_REQUIRED`). */
async function profileReady() {
  if (ready === me.id) return true;
  await loadCard(true);
  $("[name=name]", auth.dialog).value = cardName();
  if (cardName() && nameConfirmed()) ready = me.id;
  return ready === me.id;
}
/** Після будь-якого входу: імʼя вже є — готово, ні — крок імені. */
async function entered() {
  await signedIn();
  if (await profileReady()) finishAuth(true); else step("profile");
}

/** Вхід перед дією: true — можна. */
async function account(options = {}) {
  if (await signedIn() && await profileReady()) return true;
  return signIn({ ...options, at: me ? "profile" : "start" });
}

/** Один перемикач «Показати» на всі поля пароля кроку чи форми: пароль і повтор видно разом. */
function setupReveal(root) {
  root.addEventListener("click", (event) => {
    const button = event.target.closest("[data-reveal]");
    if (!button) return;
    const scope = button.closest("[data-step]") ?? button.closest("form");
    const show = button.getAttribute("aria-pressed") !== "true";
    for (const input of $$(".kab-secret input", scope)) input.type = show ? "text" : "password";
    for (const other of $$("[data-reveal]", scope)) {
      other.setAttribute("aria-pressed", String(show));
      other.textContent = show ? "Сховати" : "Показати";
    }
  });
}
/** Стерти й сховати паролі: після входу, збереження чи закриття вікна вони не лишаються на сторінці. */
function clearSecrets(root) {
  for (const input of $$(".kab-secret input", root)) Object.assign(input, { type: "password", value: "" });
  for (const button of $$("[data-reveal]", root)) { button.setAttribute("aria-pressed", "false"); button.textContent = "Показати"; }
}

function setupAuth() {
  auth.dialog = $("[data-auth]");
  const form = $("[data-auth-form]");
  const error = (e) => { $("[data-auth-error]").textContent = typeof e === "string" ? e : errorText(e); };
  const note = (text) => { $("[data-auth-note]").textContent = text; };
  // Вбудований браузер Threads чи Instagram: Google туди вхід не пускає — кличемо в Safari чи Chrome. Пароль працює.
  if (inAppBrowser()) {
    for (const el of $$("[data-google]")) el.hidden = true;
    for (const el of $$("[data-in-app]")) el.hidden = false;
    for (const el of $$("[data-browser]")) el.href = browserLink();
  }
  setupReveal(form);
  $("[data-auth-close]").addEventListener("click", () => finishAuth(false));
  $("[data-byline-edit]").addEventListener("click", () => { $("[name=name]", auth.dialog).value = cardName(); signIn({ at: "profile" }); });
  auth.dialog.addEventListener("cancel", () => finishAuth(false));
  auth.dialog.addEventListener("close", () => clearSecrets(form));
  for (const el of $$("[data-google]")) el.addEventListener("click", () => google(returnTo(), comeback()));
  form.addEventListener("click", (event) => {
    const link = event.target.closest("[data-goto]");
    if (!link) return;
    const to = link.dataset.goto;
    // Пошту, яку вже ввели, несемо в наступний крок: друкувати двічі не треба.
    const email = (current() === "signup" ? form.signupEmail : current() === "forgot" ? form.forgotEmail : form.email).value.trim() || auth.email;
    form.email.value = form.email.value || email;
    if (to === "signup") form.signupEmail.value = form.signupEmail.value || email;
    if (to === "forgot") form.forgotEmail.value = email;
    step(to);
  });
  $$("[data-resend]", form).forEach((button) => button.addEventListener("click", async () => {
    button.disabled = true;
    try {
      if (auth.flow === "recovery") await requestRecovery(auth.email, returnTo(), comeback());
      else await resendSignup(auth.email, returnTo(), comeback());
      auth.sentAt = Date.now();
      note("Надіслали ще раз.");
    } catch (e) {
      error(e);
    }
    cooldown(button);
  }));
  const current = () => $$("[data-step]", form).find((el) => !el.hidden).dataset.step;
  /** Лист підтвердження чи відновлення пішов: крок з поштою й таймером «Надіслати ще раз». */
  const sent = (flow, email, at, text = "") => {
    auth.flow = flow;
    auth.email = email;
    auth.sentAt = Date.now();
    form.code.value = "";
    step(at, text);
  };

  const email = (input) => {
    const value = input.value.trim();
    if (!isEmail(value)) throw new Problem("Вкажіть коректний email");
    return value;
  };
  const named = (input) => {
    const name = input.value.trim(), problem = nameProblem(name);
    if (problem) throw new Problem(problem);
    return name;
  };
  /** Що робить «Далі» на кожному кроці вікна. */
  const steps = {
    async start() {
      const address = email(form.email);
      if (!form.password.value) throw new Problem("Введіть пароль");
      try {
        await signInWithPassword(address, form.password.value);
      } catch (e) {
        if (e.code !== "email_not_confirmed") throw e;
        // Зареєструвались, а пошту не підтвердили: шлемо код ще раз і просимо його тут же.
        await resendSignup(address, returnTo(), comeback());
        return sent("signup", address, "confirm", "Пошту ще не підтверджено — надіслали код ще раз.");
      }
      auth.email = address;
      await entered();
    },
    async signup() {
      const name = named(form.signupName), address = email(form.signupEmail), password = form.signupPassword.value;
      const weak = passwordProblem(password);
      if (weak) throw new Problem(weak);
      const result = await signUp(address, password, name, returnTo(), comeback());
      if (result.exists) {
        form.email.value = address;
        form.password.value = "";
        step("start");
        throw new Problem("Акаунт з цією поштою вже є. Увійдіть з паролем чи через Google, або натисніть «Забули пароль?».");
      }
      if (result.session) await entered(); else sent("signup", address, "confirm");
    },
    async confirm() {
      const code = form.code.value.replace(/\s/g, "");
      if (!code) throw new Problem("Введіть код з листа");
      await verifyCode(auth.email, code);
      await entered();
    },
    async forgot() {
      const address = email(form.forgotEmail);
      await requestRecovery(address, returnTo(), comeback());
      sent("recovery", address, "sent");
    },
    async password() {
      const problem = passwordProblem(form.newPassword.value, form.repeatPassword.value);
      if (problem) throw new Problem(problem);
      await updatePassword(form.newPassword.value);
      ui.toast("Пароль збережено");
      await entered();
    },
    async profile() {
      const name = named(form.name);
      await authed(`/rest/v1/profiles?id=eq.${me.id}`, { method: "PATCH", body: JSON.stringify({ display_name: name }) });
      await rpc("confirm_adult");
      confirmName();
      ready = me.id;
      if (card) card = { ...card, display_name: name };
      paintNav();
      finishAuth(true);
    },
  };
  form.addEventListener("submit", (event) => {
    event.preventDefault();
    const at = current(), button = $(`[data-step="${at}"] [type=submit]`, form);
    if (button && steps[at]) act(button, { error: $("[data-auth-error]") }, steps[at]);
  });
}

/** Вихід: на спільному компʼютері наступний не має побачити чужої чернетки, файлів і акаунта. */
async function leave({ everywhere = false } = {}) {
  forgetDraft();
  forgetProofs();
  talkFeed?.clear();
  drafts.clear();
  talk.key = "";
  talks = groupTalk = null;
  $("[data-talk-form]").reset();
  $("[data-talk]").hidden = true;
  media = [];
  await signOut({ everywhere });
  me = null;
  ready = null;
  card = null;
  if (location.hash === "#/" || !location.hash) route(); else location.hash = "#/";
}

// ---- Маршрути

// Небо в шапці — захід сонця з першого кадру головної (sky.js, evening.js). Кабінет відкритий годинами, а хмари повільні:
// 12 кадрів на секунду досить, поза екраном не малюємо зовсім.
const DUSK = ["2B1E4F", "8A3F6B", "EE7B4E", "FFC46B"];
function setupSky() {
  const canvas = $("[data-sky]"), paint = sky(canvas, [[0, ...DUSK], [1, ...DUSK]], () => 0, still);
  let last = 0, seen = true;
  const draw = (now) => { last = now; paint(now); };
  new ResizeObserver(() => draw(performance.now())).observe(canvas); // нова висота стирає полотно: домальовуємо в тому самому кадрі
  new IntersectionObserver((list) => { seen = list.at(-1).isIntersecting; }).observe(canvas);
  if (!still) requestAnimationFrame(function loop(now) { if (seen && now - last > 80) draw(now); requestAnimationFrame(loop); });
  const nav = $(".kab-nav"), edge = () => nav.classList.toggle("scrolled", scrollY > 12);
  addEventListener("scroll", edge, { passive: true });
  edge();
}

function view(name) {
  for (const el of $$("[data-view]")) el.hidden = el.dataset.view !== name;
  document.body.dataset.at = name;
  const at = $(`[data-view="${name}"]`);
  (at.matches(".kab-hero") ? at : at.querySelector(".kab-hero")).prepend($("[data-sky]"));
  peek(false);
  const section = ["account", "orders", "scenes"].includes(name) ? name : "list";
  for (const link of $$("[data-nav]")) {
    if (link.dataset.nav === section) link.setAttribute("aria-current", "page");
    else link.removeAttribute("aria-current");
  }
  scrollTo(0, 0);
}

async function route() {
  const [, page, id, sub] = location.hash.split("/");
  try {
    if (page === "new") return await showEditor(null, /^\d{4}-\d{2}-\d{2}$/.test(id ?? "") ? id : "");
    if (page === "account") return await showAccount(UUID.test(id ?? "") ? id : null);
    if (page === "orders") return await showOrders();
    if (page === "scenes") return await showScenes(UUID.test(id ?? "") ? id : null);
    // Інша вкладка тієї самої події: дані вже на екрані.
    if (page === "e" && id === current?.id && document.body.dataset.at === "event" && !published && !["edit", "done"].includes(sub)) return openTab();
    if (page === "e" && UUID.test(id ?? "")) return await (sub === "edit" ? showEditor(id) : sub === "done" ? showDone(id) : showEvent(id));
    return await showList();
  } catch (e) {
    console.warn("kabinet", e);
    ui.toast(errorText(e));
  }
}

/** Подія організатора або null (чужа, прихована, мережа). */
async function ownEvent(id) {
  const [event] = await rpc("event_details", { p_event_id: id }) ?? [];
  return isOwn(event, me?.id) ? event : null;
}

// ---- Акаунт організатора: профіль, який бачать учасники, налаштування нових подій, пароль і вхід.

let photo = { blob: null, url: null, removed: false, preview: null }; // нове фото чекає «Зберегти профіль», як у застосунку
let passwordAt = "set"; // passwordMode цієї сесії; після першого пароля — change

/** `claim` — заклад зі сторінки /p/{id} («Заберіть сторінку»). */
async function showAccount(claim = null) {
  view("account");
  const settings = $("[data-settings]"), note = $("[data-account-note]");
  settings.hidden = true;
  if (!(await signedIn()) && !(await signIn({ lead: claim ? "Увійдіть, щоб забрати сторінку закладу." : "Увійдіть, щоб відкрити налаштування акаунта." }))) return void (location.hash = "#/");
  note.textContent = "Завантажуємо…";
  const [user, current] = await Promise.all([currentUser().catch(() => me), session(), loadCard(true)]);
  me = user ?? me;
  note.textContent = "";
  settings.hidden = false;
  paintAccount();
  passwordView(passwordMode(signInMethods(current)), signInMethods(current));
  loadClaims().then(() => claim && claimFromLink(claim)).catch(() => {});
  loadReport().catch(() => {});
}

/** Саме цей заклад, а не пошук: у пошуку людина не знайшла б його й додала б дубль. */
export async function offerClaim(id, { mine, nameOf, ask, claim }) {
  if (mine?.places?.some((p) => p.id === id)) return;
  const name = await nameOf(id);
  if (name && ask(`Забрати сторінку «${name}»? Її вестиме ваш акаунт.`)) await claim(id);
}
function claimFromLink(id) {
  history.replaceState(null, "", "#/account"); // після відповіді чи оновлення сторінки не питаємо вдруге
  $("[data-claims]").scrollIntoView({ block: "center" });
  return offerClaim(id, {
    mine: claims, ask: (text) => confirm(text),
    nameOf: async () => (await (await authed(`/rest/v1/places?id=eq.${id}&select=name`)).json())[0]?.name,
    claim: () => claimAct("place", false, () => rpc("claim_place", { p_place: id }), "Сторінка тепер ваша."),
  });
}

/** «Звіт на пошту» — `user_preferences.organizer_report`; стара база без колонки ховає картку. */
async function loadReport() {
  const form = $("[data-report-form]");
  form.hidden = true;
  const [row] = await (await authed(`/rest/v1/user_preferences?user_id=eq.${me.id}&select=organizer_report`)).json().catch(() => []);
  if (typeof row?.organizer_report !== "boolean") return;
  form.report.checked = row.organizer_report;
  form.hidden = false;
}

function paintAccount() {
  const name = cardName();
  $("[data-me-avatar]").innerHTML = avatarHtml(name || me.email, card?.avatar_url);
  const organized = Number(card?.organized) || 0;
  $("[data-me-line]").textContent = [name, me.email, sinceText(card?.member_since), organized ? plural(organized, EVENTS) : ""]
    .filter(Boolean).join(" · ");
  const f = $("[data-profile-form]");
  f.name.value = name;
  f.bio.value = card?.bio ?? "";
  bioCount();
  setPhoto({ blob: null, url: null, removed: false, preview: null });
  for (const el of $$("[data-profile-error], [data-profile-note], [data-defaults-error], [data-defaults-note]")) el.textContent = "";

  const d = editorDefaults(me.user_metadata), df = $("[data-defaults-form]");
  df.city.value = d.city ?? (CITIES.some((c) => c.name === ui.savedCity.get()) ? ui.savedCity.get() : CITIES[0].name);
  df.contact.value = d.contact ?? "";
  df.approval.checked = Boolean(d.approval);

  $("[data-me-email]").textContent = me.email ?? "—";
  $("[data-me-methods]").textContent = providersText(me);
}

// ---- «Заклад і артист» (docs/creation-platform-plan-2026-11.md, етап 1): організатор сам називає заклад чи артиста
// своїм — одразу, без підтвердження. Сервер не дає перехопити зайняте й тримає стелю; тут — лише пошук і рядки.
let claims = { places: [], artists: [] };
let claimOptions = []; // підказки відкритого списку: {kind, id?, label, detail, taken?, add?, map?, lat?, lon?}
let claimSearch = 0; // номер запиту: запізніла відповідь не перетирає свіжішу

/** Де заклад: адреса, а без неї місто. Адреса з афіші часто вже містить місто, тож разом не пишемо. */
const placeLine = (p) => p.address || p.city || "";
/** Коротка адреса сторінки: ті самі межі, що на сервері (міграція 20261128120000) і у воркері. */
export const SLUG = /^[a-z0-9][a-z0-9-]{1,30}[a-z0-9]$/;
const LATIN = { а: "a", б: "b", в: "v", г: "h", ґ: "g", д: "d", е: "e", є: "ie", ж: "zh", з: "z", и: "y", і: "i", ї: "i", й: "i", к: "k", л: "l", м: "m", н: "n",
  о: "o", п: "p", р: "r", с: "s", т: "t", у: "u", ф: "f", х: "kh", ц: "ts", ч: "ch", ш: "sh", щ: "shch", ь: "", ю: "iu", я: "ia", "ʼ": "", "’": "", "'": "" };
/** Назва → пропозиція адреси: «Кав'ярня „Малевич"» → `kaviarnia-malevych`. Порожньо, якщо з назви адреси не скласти. */
export function slugOf(name) {
  const slug = [...String(name ?? "").toLowerCase()].map((ch) => LATIN[ch] ?? ch).join("").replace(/[^a-z0-9]+/g, "-").replace(/^-+|-+$/g, "").slice(0, 32).replace(/-+$/, "");
  return SLUG.test(slug) ? slug : "";
}
/** Рядки «свого»: назва, де це чи хто це, публічна сторінка (worker: /p/{адреса чи id}, /a/…), «Прибрати». */
export function claimRows(c) {
  return [
    ...(c?.places ?? []).map((p) => ({ kind: "place", id: p.id, name: p.name, detail: placeLine(p), slug: p.slug ?? "", page: `/p/${p.slug || p.id}` })),
    ...(c?.artists ?? []).map((a) => ({ kind: "artist", id: a.id, name: a.name, detail: artistKind(a.kind), slug: a.slug ?? "", page: `/a/${a.slug || a.id}` })),
  ];
}
/** Назва для порівняння: «Кафе „Атлас"» і «кафе атлас» — одна. */
const nameKey = (name) => name.toLowerCase().replace(/[^\p{L}\p{N}]+/gu, "");
/**
 * Знайдене → підказки. Наш каталог (лише місця, де вже були події) першим, далі заклади з мапи (geo.js),
 * яких у каталозі нема; останнім — «немає в списку», якщо такої назви нема ніде.
 */
export function claimChoices(kind, found, text, map = []) {
  const q = text.trim(), same = (name) => nameKey(name) === nameKey(q);
  const list = (found ?? []).map((x) => ({ kind, id: x.id, label: x.name, taken: Boolean(x.taken),
    detail: x.taken ? "уже веде інший акаунт" : kind === "place" ? placeLine(x) : artistKind(x.kind) }));
  const known = new Set(list.map((x) => nameKey(x.label)));
  const fresh = (map ?? []).filter((v) => !known.has(nameKey(v.label)))
    .map((v) => ({ kind, map: true, label: v.label, detail: v.detail, lat: v.lat, lon: v.lon }));
  const all = [...list.slice(0, fresh.length ? 5 : 8), ...fresh].slice(0, 8);
  if (q.length >= 2 && !all.some((x) => same(x.label))) all.push({ kind, add: true, label: `Немає в списку — додати «${q}»`, detail: "" });
  return all;
}

/** Свої заклади для редактора події: лише в містах сайту; адреса події — адреса закладу, а без неї його назва. */
export function ownPlaces(c) {
  return (c?.places ?? []).filter((p) => CITIES.some((x) => x.name === p.city) && Number.isFinite(p.latitude) && Number.isFinite(p.longitude))
    .map((p) => ({ id: p.id, name: p.name, city: p.city, address: (p.address || p.name).slice(0, 200), lat: p.latitude, lon: p.longitude }));
}
/** Нова подія без чернетки й не «Повторити», а заклад один — ставимо його одразу: подія закладу має стояти на закладі. */
export const autoPlace = (places, { editing, draft, repeat }) => (!editing && !draft && !repeat && places.length === 1 ? places[0] : null);
/** Точка події збігається з точкою закладу (сервер бере 150 м; тут — чи саме цей заклад обрано). */
export const onPlace = (place, p) => Boolean(place?.placed) && Math.abs(place.lat - p.lat) < 1e-6 && Math.abs(place.lon - p.lon) < 1e-6;

async function loadClaims() {
  try { claims = await rpc("my_claims"); } catch { claims = { places: [], artists: [] }; }
  paintClaims();
}
function paintClaims() {
  $("[data-claim-list]").innerHTML = claimRows(claims).map((r) =>
    `<li><span><b>${esc(r.name)}</b><small>${esc(r.detail)}</small></span><a class="btn small" href="${r.page}" target="_blank" rel="noopener">Сторінка</a><button class="btn small" type="button" data-slug="${r.kind}" data-id="${r.id}" aria-label="Адреса сторінки: ${esc(r.name)}">Адреса</button><button class="btn small" type="button" data-release="${r.kind}" data-id="${r.id}" aria-label="Прибрати ${esc(r.name)}">Прибрати</button></li>`).join("");
}
function closeClaimOptions() {
  for (const list of $$("[data-claim-options]")) { list.hidden = true; list.innerHTML = ""; }
  for (const input of $$("[data-claim-input], #kab-claim-address")) input.setAttribute("aria-expanded", "false");
}
function showClaimOptions(kind, options, input) {
  claimOptions = options;
  const list = $(`[data-claim-options="${kind}"]`);
  list.innerHTML = options.map((o, i) =>
    `<li role="option" data-claim-option="${i}"${o.taken ? ' aria-disabled="true"' : ""}${o.add ? ' class="add"' : ""}><b>${esc(o.label)}</b><small>${esc(o.detail)}</small></li>`).join("");
  list.hidden = !options.length;
  input.setAttribute("aria-expanded", String(!list.hidden));
}
/** Дія над «своїм»: сервер повертає оновлений список; помилка — у рядку картки. */
async function claimAct(kind, isNew, fn, done) {
  const error = $("[data-claim-error]"), note = $("[data-claim-note]");
  error.textContent = note.textContent = "";
  try {
    claims = await fn();
    paintClaims();
    note.textContent = done;
    if (isNew !== null) track("kab_claim", { kind, fresh: isNew });
  } catch (e) { error.textContent = errorText(e); }
}
function setupClaims() {
  const root = $("[data-claims]"), city = $("[data-claim-city]"), newPlace = $("[data-new-place]"), newArtist = $("[data-new-artist]");
  city.innerHTML = CITIES.map((c) => `<option>${esc(c.name)}</option>`).join("");
  let timer = null, pendingArtist = "";
  const later = (fn) => { clearTimeout(timer); timer = setTimeout(fn, 250); };
  const resetNew = () => { newPlace.hidden = true; newPlace.reset(); newArtist.hidden = true; pendingArtist = ""; };

  for (const input of $$("[data-claim-input]", root)) {
    const kind = input.dataset.claimInput;
    input.addEventListener("input", () => later(async () => {
      const text = input.value.trim(), turn = ++claimSearch;
      if (text.length < 2) return closeClaimOptions();
      // Без підказок лишається «додати»: збій каталогу чи мапи не ховає іншого.
      const [found, map] = await Promise.all([
        rpc(kind === "place" ? "find_places" : "find_artists", kind === "place" ? { p_text: text, p_city: city.value } : { p_text: text }).catch(() => []),
        kind === "place" && text.length >= 3
          ? findAddress(text, city.value, true)
          : [],
      ]);
      if (turn !== claimSearch || input.value.trim() !== text) return;
      showClaimOptions(kind, claimChoices(kind, found, text, map), input);
    }));
  }
  // Адреса нового закладу — ті самі підказки, що в редакторі події.
  newPlace.address.addEventListener("input", () => later(async () => {
    const text = newPlace.address.value.trim(), turn = ++claimSearch;
    if (text.length < 3) return closeClaimOptions();
    const found = await findAddress(text, city.value);
    if (turn !== claimSearch || newPlace.address.value.trim() !== text) return;
    showClaimOptions("address", found.map((p) => ({ kind: "address", label: p.label, detail: p.detail, lat: p.lat, lon: p.lon })), newPlace.address);
  }));
  newPlace.addEventListener("submit", (event) => event.preventDefault());
  // Коротка адреса сторінки: форма одна, відкривається для рядка, з якого натиснули «Адреса».
  const slugForm = $("[data-slug-form]");
  let slugRow = null;
  const closeSlug = () => { slugForm.hidden = true; slugRow = null; };
  $("[data-slug-cancel]").addEventListener("click", closeSlug);
  slugForm.addEventListener("submit", (event) => {
    event.preventDefault();
    const row = slugRow, slug = slugForm.slug.value.trim().toLowerCase();
    if (!row) return;
    if (slug && !SLUG.test(slug)) return void ($("[data-claim-error]").textContent = ERRORS.INVALID_SLUG);
    const place = row.kind === "place";
    closeSlug();
    claimAct(row.kind, null, () => rpc(place ? "set_place_slug" : "set_artist_slug", place ? { p_place: row.id, p_slug: slug } : { p_artist: row.id, p_slug: slug }),
      slug ? `Готово: poriad.app/${place ? "p" : "a"}/${slug}` : "Коротку адресу прибрано.");
  });
  $("[data-new-place-cancel]").addEventListener("click", resetNew);

  root.addEventListener("click", (event) => {
    const option = event.target.closest("[data-claim-option]"), release = event.target.closest("[data-release]"), kindButton = event.target.closest("[data-artist-kind]");
    const address = event.target.closest("[data-slug]");
    if (address) {
      slugRow = claimRows(claims).find((r) => r.kind === address.dataset.slug && r.id === address.dataset.id) ?? null;
      if (!slugRow) return;
      $("[data-claim-error]").textContent = $("[data-claim-note]").textContent = "";
      $("[data-slug-name]").textContent = slugRow.name;
      $("[data-slug-prefix]").textContent = `poriad.app/${slugRow.kind === "place" ? "p" : "a"}/`;
      slugForm.slug.value = slugRow.slug || slugOf(slugRow.name);
      slugForm.hidden = false;
      slugForm.slug.focus();
      return;
    }
    if (release) {
      closeSlug();
      const place = release.dataset.release === "place";
      return void claimAct(release.dataset.release, null, () => rpc(place ? "release_place" : "release_artist", place ? { p_place: release.dataset.id } : { p_artist: release.dataset.id }), "Прибрано.");
    }
    if (kindButton) {
      const name = pendingArtist, kind = kindButton.dataset.artistKind;
      resetNew();
      if (!kind || !name) return;
      $('[data-claim-input="artist"]').value = "";
      return void claimAct("artist", true, () => rpc("add_my_artist", { p_name: name, p_kind: kind }),
        kind === "club" ? "Додано. Ваші події тепер на сторінці клубу — її посилання годиться для біо." : "Додано. Ваші події тепер з цим артистом.");
    }
    if (!option) return;
    const o = claimOptions[Number(option.dataset.claimOption)];
    if (!o || o.taken) return;
    closeClaimOptions();
    if (o.kind === "address") {
      const name = newPlace.name.value.trim();
      if (name.length < 2) return void ($("[data-claim-error]").textContent = ERRORS.INVALID_PLACE_NAME);
      const args = { p_name: name, p_city: city.value, p_address: o.label, p_latitude: o.lat, p_longitude: o.lon };
      resetNew();
      $('[data-claim-input="place"]').value = "";
      return void claimAct("place", true, () => rpc("add_my_place", args), "Заклад додано. Ваші події за цією адресою тепер на ньому.");
    }
    const input = $(`[data-claim-input="${o.kind}"]`), text = input.value.trim();
    if (o.add) {
      resetNew();
      if (o.kind === "place") { newPlace.hidden = false; newPlace.name.value = text; newPlace.address.focus(); }
      else { pendingArtist = text; $("[data-new-artist-name]").textContent = `«${text}» — це`; newArtist.hidden = false; }
      return;
    }
    input.value = "";
    // Заклад з мапи: у каталог з назвою й точкою OSM (на тих самих координатах уже є — сервер візьме його).
    if (o.map) {
      const args = { p_name: o.label, p_city: city.value, p_address: o.detail || null, p_latitude: o.lat, p_longitude: o.lon };
      return void claimAct("place", true, () => rpc("add_my_place", args), "Заклад додано. Ваші події за цією адресою тепер на ньому.");
    }
    const place = o.kind === "place";
    claimAct(o.kind, false, () => rpc(place ? "claim_place" : "claim_artist", place ? { p_place: o.id } : { p_artist: o.id }),
      place ? "Готово. Ваші події за цією адресою тепер на закладі." : "Готово. Ваші події тепер з цим артистом.");
  });
  // Клік повз відкритий список закриває його — і в сусідньому полі картки теж.
  document.addEventListener("click", (event) => {
    if (!event.target.closest("[data-claims] .kab-field")?.querySelector("[data-claim-options]:not([hidden])")) closeClaimOptions();
  });
}

function bioCount() {
  const length = $("[data-profile-form]").bio.value.trim().length;
  $("[data-bio-count]").textContent = length ? `${length} з 300` : "До 300 символів. Учасники бачать це у вашій картці.";
  paintMeCard();
}
/** Картка організатора, як її бачать учасники: те, що зараз у полях, а не збережене. */
function paintMeCard() {
  const f = $("[data-profile-form]"), name = f.name.value.trim() || cardName() || "Ваше імʼя";
  const shown = photo.preview ?? (photo.removed ? null : card?.avatar_url ?? null), organized = Number(card?.organized) || 0;
  $("[data-me-card-avatar]").innerHTML = avatarHtml(name, shown);
  $("[data-me-card-name]").textContent = name;
  $("[data-me-card-line]").textContent = ["Організатор", organized ? plural(organized, EVENTS) : "", sinceText(card?.member_since)].filter(Boolean).join(" · ");
  $("[data-me-card-bio]").textContent = f.bio.value.trim();
}
function setPhoto(next) {
  if (photo.preview && photo.preview !== next.preview) URL.revokeObjectURL(photo.preview);
  photo = next;
  const shown = photo.preview ?? (photo.removed ? null : card?.avatar_url ?? null);
  $("[data-photo-preview]").innerHTML = avatarHtml($("[data-profile-form]").name.value || cardName() || me?.email, shown);
  $("[data-photo-remove]").hidden = !shown;
  $("[data-photo-pick]").textContent = shown ? "Змінити фото" : "Завантажити фото";
  paintMeCard();
}
/** Фото профілю: JPEG без метаданих, довша сторона до 512 — як аватар у застосунку. */
const avatarJpeg = (file) => jpegFile(file, { side: 512, bytes: Infinity, qualities: [0.86] });

/** Форма пароля під спосіб входу цієї сесії. `methods` — `amr`: чим саме ввійшли, щоб сказати це словами. */
function passwordView(mode, methods = [], text = "") {
  passwordAt = mode;
  const f = $("[data-password-form]");
  f.username.value = me?.email ?? "";
  $("[data-password-title]").textContent = mode === "change" ? "Змінити пароль" : mode === "recovery" ? "Новий пароль" : "Пароль";
  const via = methods.includes("oauth") ? "через Google" : "кодом з пошти";
  $("[data-password-lead]").textContent = text || (mode === "recovery" ? "Ви відкрили посилання з листа — задайте новий пароль, поточний не потрібен."
    : mode === "set" ? `Ви ввійшли ${via}. Задайте пароль, щоб входити й поштою з паролем — у кабінет і в застосунок. Пароль уже є — введіть і поточний.`
    : "");
  $("[data-current-field]").hidden = mode === "recovery";
  $("[data-current-label]").textContent = mode === "set" ? "Поточний пароль, якщо він уже є" : "Поточний пароль";
  $("[data-password-forgot]").hidden = mode === "recovery";
  $("[data-password-submit]").textContent = mode === "change" ? "Змінити пароль" : "Зберегти пароль";
}

function setupAccount() {
  const profileForm = $("[data-profile-form]"), passwordForm = $("[data-password-form]"), defaultsForm = $("[data-defaults-form]");
  setupReveal(passwordForm);
  $("[data-defaults-city]").innerHTML = CITIES.map((c) => `<option>${esc(c.name)}</option>`).join("");

  // ---- Профіль
  profileForm.bio.addEventListener("input", bioCount);
  profileForm.name.addEventListener("input", paintMeCard);
  profileForm.name.addEventListener("input", () => { if (!photo.preview && !(card?.avatar_url && !photo.removed)) setPhoto(photo); });
  $("[data-photo-pick]").addEventListener("click", () => $("[data-photo-file]").click());
  $("[data-photo-file]").addEventListener("change", async (event) => {
    const file = event.target.files?.[0];
    event.target.value = "";
    const error = $("[data-profile-error]"), note = $("[data-profile-note]");
    error.textContent = note.textContent = "";
    if (!file) return;
    if (!file.type.startsWith("image/")) return void (error.textContent = "Оберіть фото");
    try {
      const blob = await avatarJpeg(file);
      setPhoto({ blob, url: null, removed: false, preview: URL.createObjectURL(blob) });
      note.textContent = "Фото збережеться разом із профілем";
    } catch (e) {
      error.textContent = e.message || "Не вдалося додати це фото";
    }
  });
  $("[data-photo-remove]").addEventListener("click", () => setPhoto({ blob: null, url: null, removed: true, preview: null }));
  const profileOut = { error: $("[data-profile-error]"), note: $("[data-profile-note]") };
  profileForm.addEventListener("submit", (event) => {
    event.preventDefault();
    act($("[type=submit]", profileForm), profileOut, async () => {
      const name = profileForm.name.value.trim(), bio = profileForm.bio.value.trim();
      const problem = nameProblem(name) || (bio.length > 300 ? "Про вас — до 300 символів" : "");
      if (problem) throw new Problem(problem);
      const before = card?.avatar_url ?? null;
      let avatar = photo.removed ? null : before;
      // Уже вивантажене фото повтор (після відмови стоп-словника, скажімо) не вантажить удруге.
      if (photo.blob) avatar = photo.url ??= await upload("event-images", `${me.id}/avatar/${crypto.randomUUID()}.jpg`, photo.blob);
      await authed(`/rest/v1/profiles?id=eq.${me.id}`, { method: "PATCH", body: JSON.stringify({ display_name: name, bio: bio || null, avatar_url: avatar }) });
      // Старе фото — геть зі сховища, як у застосунку; збій не важить: профіль уже збережено.
      if (before && before !== avatar && before.includes(`/event-images/${me.id}/avatar/`)) removeFiles([{ url: before }], []);
      card = { ...(card ?? { user_id: me.id }), display_name: name, bio: bio || null, avatar_url: avatar };
      confirmName();
      ready = me.id;
      paintAccount();
      paintNav();
      return "Профіль збережено";
    });
  });

  // ---- Нові події
  const defaultsOut = { error: $("[data-defaults-error]"), note: $("[data-defaults-note]") };
  defaultsForm.addEventListener("submit", (event) => {
    event.preventDefault();
    act($("[type=submit]", defaultsForm), defaultsOut, async () => {
      const contact = defaultsForm.contact.value.trim();
      if (contact && !contactOk(contact)) throw new Problem(ERRORS.INVALID_CONTACT_URL);
      me = await updateMetadata({ kabinet: { city: defaultsForm.city.value, contact: contact || null, approval: defaultsForm.approval.checked } });
      return "Збережено. Так заповнимо наступну нову подію.";
    });
  });

  // ---- Звіт на пошту: зберігаємо одразу, без кнопки.
  const reportForm = $("[data-report-form]"), reportOut = { error: $("[data-report-error]"), note: $("[data-report-note]") };
  reportForm.report.addEventListener("change", () => act(reportForm.report, reportOut, async () => {
    await authed(`/rest/v1/user_preferences?user_id=eq.${me.id}`, { method: "PATCH", body: JSON.stringify({ organizer_report: reportForm.report.checked }) });
    return reportForm.report.checked ? "Звіт приходитиме щопонеділка." : "Звітів більше не надсилатимемо.";
  }).then(() => { if (reportOut.error.textContent) reportForm.report.checked = !reportForm.report.checked; }));

  // ---- Пароль
  const passwordOut = { error: $("[data-password-error]"), note: $("[data-password-note]") };
  passwordForm.addEventListener("submit", (event) => {
    event.preventDefault();
    const f = passwordForm, button = $("[data-password-submit]");
    act(button, passwordOut, async () => {
      const problem = passwordProblem(f.password.value, f.repeat.value);
      if (problem) throw new Problem(problem);
      const current = passwordAt === "recovery" ? "" : f.current.value;
      if (passwordAt === "change" && !current) throw new Problem(ERRORS.current_password_required);
      // Поточний пароль перевіряємо самі, як застосунок, і шлемо серверу: з «Require current password» він звірить ще раз.
      if (current) {
        await verifyPassword(me.email, current).catch((e) => { throw e.code === "invalid_credentials" ? Object.assign(e, { code: "current_password_mismatch" }) : e; });
      }
      try {
        await updatePassword(f.password.value, { current: current || null, nonce: f.nonce.value.replace(/\s/g, "") || null });
      } catch (e) {
        if (e.code === "reauthentication_needed") {
          // «Secure password change»: вхід старший за добу — сервер просить код з листа.
          await reauthenticate();
          $("[data-nonce-field]").hidden = false;
          f.nonce.value = "";
          f.nonce.focus();
          return `Для безпеки надіслали код на ${me.email}. Введіть його й натисніть «${button.textContent}» ще раз.`;
        }
        if (e.code === "current_password_required" && passwordAt !== "change") {
          passwordView("change", [], "У акаунта вже є пароль. Введіть поточний — або «Забули поточний пароль?», і надішлемо посилання.");
          f.current.focus();
          return;
        }
        throw e;
      }
      clearSecrets(f);
      f.nonce.value = "";
      $("[data-nonce-field]").hidden = true;
      passwordView("change");
      return "Пароль збережено. На інших пристроях і в застосунку треба буде увійти знову.";
    });
  });
  // «Забули поточний пароль?» — лист не частіше, ніж раз на хвилину, як «Надіслати ще раз».
  $("[data-password-forgot]").addEventListener("click", async (event) => {
    const button = event.currentTarget;
    await act(button, passwordOut, async () => {
      await requestRecovery(me.email, returnTo(), { hash: "#/account" });
      return `Надіслали посилання на ${me.email}. Відкрийте його в цьому браузері протягом кількох хвилин — і задасте новий пароль.`;
    });
    button.disabled = true;
    setTimeout(() => { button.disabled = false; }, RESEND_AFTER);
  });

  // ---- Вхід
  $("[data-signout]").addEventListener("click", () => leave());
  $("[data-signout-all]").addEventListener("click", () => {
    if (confirm("Вийти з акаунта на всіх пристроях? У застосунку теж доведеться увійти знову.")) leave({ everywhere: true });
  });
}

// ---- Статистика (docs/organizer-tools.md): перегляди за джерелом, записи, хто стежить — RPC `organizer_stats`.

export const SOURCE_NAMES = { instagram: "Instagram", threads: "Threads", telegram: "Telegram", facebook: "Facebook", google: "Google",
  app: "Застосунок «Поряд»", poriad: "Сайт «Поряд»", direct: "Напряму за посиланням", other: "Інші сайти" };
const VIEWS = ["перегляд", "перегляди", "переглядів"], JOINS = ["запис", "записи", "записів"], TIMES = ["раз", "рази", "разів"];
const sum = (list, key) => list.reduce((n, e) => n + (Number(e[key]) || 0), 0);
/** Рядок під заголовком: тиждень усіх подій і ті, хто стежить. Нема статистики (стара база) — порожньо. */
export function weekLine(stats) {
  if (!stats) return "";
  const events = stats.events ?? [], fresh = Number(stats.followers_week) || 0, fans = Number(stats.followers) || 0;
  const views = plural(sum(events, "views_week"), VIEWS), joins = plural(sum(events, "joined_week"), JOINS);
  return `За тиждень ${views} ${views.endsWith("и") ? "й" : "і"} ${joins}.${fans ? ` За вами ${fans === 1 ? "стежить" : "стежать"} ${fans}${fresh ? `, нових ${fresh}` : ""}.` : ""}`;
}
/** «Хто дивився» на екрані події: скільки разів, джерела (найбільші першими) і скільки записалось з сайту. */
export function reach(stat) {
  if (!stat) return null;
  const total = Number(stat.views) || 0, week = Number(stat.views_week) || 0, people = (Number(stat.joined) || 0) + (Number(stat.requested) || 0);
  return {
    lead: total ? `Сторінку відкрили ${plural(total, TIMES)}${week && week !== total ? `, з них ${week} за тиждень` : ""}.` : "Сторінку ще не відкривали.",
    sources: Object.entries(stat.sources ?? {}).filter(([, n]) => n > 0).sort((a, b) => b[1] - a[1])
      .map(([key, n]) => ({ name: SOURCE_NAMES[key] ?? SOURCE_NAMES.other, n })),
    web: people ? `Записались з сайту: ${Number(stat.web) || 0} з ${people}.` : "",
  };
}
const loadStats = () => rpc("organizer_stats").catch(() => null);

// ---- Мої події

const ended = (e, now = Date.now()) => Date.parse(e.ends_at ?? e.starts_at) < now;
const quoted = (e) => `«${displayTitle(e.title).replace(/[«»]/g, (c) => (c === "«" ? "„" : "“"))}»`;
const DAY = 864e5;

/**
 * Що чекає на організатора, від термінового: заявки, питання без відповіді, майже порожня подія за три дні до початку,
 * черга, нове в чаті, регулярна подія без наступної дати. У кожного одна дія: `approve` (id людей), `href`, `copy` чи `repeat`.
 */
export function decisions(own, { requests = [], questions = new Map(), stats = null, chats = [] } = {}, now = Date.now()) {
  const next = own.filter((e) => e.status === "published" && Date.parse(e.starts_at) > now).sort((a, b) => Date.parse(a.starts_at) - Date.parse(b.starts_at));
  const seen = new Map((stats?.events ?? []).map((x) => [x.id, x])), out = [];
  const add = (kind, e, title, text, action) => out.push({ kind, id: e.id, category: e.category, title, text, action });
  const free = (e) => (Number(e.capacity) || Infinity) - (Number(e.attendee_count) || 0);
  for (const e of next) {
    const people = requests.filter((r) => r.event_id === e.id);
    if (!people.length) continue;
    const names = people.slice(0, 3).map((r) => r.display_name || DEFAULT_NAME).join(", ") + (people.length > 3 ? ` і ще ${people.length - 3}` : "");
    // Гуртом — лише коли всі вміщаються, всіх видно на рядку, а підтвердження не означає «гроші отримано».
    const all = !e.pay_online && people.length <= 3 && free(e) >= people.length;
    add("request", e, `${plural(people.length, ["заявка", "заявки", "заявок"])} на ${quoted(e)}`, names,
      all ? { label: people.length > 1 ? "Прийняти всіх" : "Прийняти", approve: people.map((r) => r.user_id) } : { label: "Переглянути", href: `#/e/${e.id}` });
  }
  for (const e of next) for (const t of questions.get(e.id) ?? []) if (t.unread && !t.last_mine) {
    add("question", e, `${t.asker_name || DEFAULT_NAME} питає про ${quoted(e)}`, String(t.last_body ?? "").replace(/\s+/g, " ").trim(), { label: "Відповісти", href: `#/e/${e.id}/talks/${t.thread_user_id}` });
  }
  for (const e of next) {
    const cap = Number(e.capacity) || 0, taken = Number(e.attendee_count) || 0, queue = Number(seen.get(e.id)?.waitlist) || 0;
    if (e.origin === "partner" || !cap) continue;
    if (Date.parse(e.starts_at) - now < 3 * DAY && taken / cap < .4) add("low", e, `${quoted(e)} ще майже порожня`, `${overline(e, new Date(now))}. Записалось ${taken} з ${cap}`, { label: "Скопіювати запрошення", copy: inviteText(e) });
    if (queue > 1 && taken >= cap) add("queue", e, `${queue} у черзі на ${quoted(e)}`, `Усі ${plural(cap, SEATS)} зайняті`, { label: "Додати місця", href: `#/e/${e.id}/edit` });
  }
  for (const c of chats) {
    const e = c.unread ? next.find((x) => x.id === c.event_id) : null;
    if (e) add("chat", e, `Нове в чаті ${quoted(e)}`, `${c.last_author_name || DEFAULT_NAME}: ${String(c.last_body ?? "").replace(/\s+/g, " ").trim()}`, { label: "Відкрити чат", href: `#/e/${e.id}/talks/chat` });
  }
  const name = (e) => plain(e.title).trim(), planned = new Set(next.map(name));
  for (const e of againList(own.filter((x) => ended(x, now) && now - Date.parse(x.starts_at) < 45 * DAY), 9)) {
    if (planned.has(name(e)) || own.filter((x) => name(x) === name(e) && x.status !== "cancelled").length < 2) continue;
    add("again", e, `${quoted(e)} без наступної дати`, `Остання була ${longDay(local(e.starts_at, e.time_zone || TZ).date, { day: "numeric", month: "long" })}`, { label: "Повторити", repeat: e.id });
  }
  return out;
}
const UNTIL_DAY = ["неділі", "понеділка", "вівторка", "середи", "четверга", "п’ятниці", "суботи"];
export function homeTitle(count, upcoming, now = Date.now()) {
  if (count) return `${plural(count, ["рішення", "рішення", "рішень"])}, і\u00a0тиждень готовий`;
  const next = upcoming.find((e) => e.status === "published");
  if (!next) return "Коли наступна подія?";
  const tz = next.time_zone || TZ, date = local(next.starts_at, tz).date, today = local(new Date(now).toISOString(), tz).date, days = (Date.parse(date) - Date.parse(today)) / DAY;
  return `Усе готово ${days <= 0 ? "на сьогодні" : days === 1 ? "до завтра" : `до ${days < 7 ? UNTIL_DAY[new Date(`${date}T12:00:00Z`).getUTCDay()] : longDay(date, { day: "numeric", month: "long" })}`}`;
}
/** Тижні календаря з понеділка: увесь місяць `YYYY-MM` або, без місяця, `count` тижнів від тижня `today`. */
export function calendarWeeks(month, events, today, count = 0) {
  const first = month ? `${month}-01` : today, back = (new Date(`${first}T12:00:00Z`).getUTCDay() + 6) % 7;
  const by = new Map();
  for (const e of events) if (e.status !== "cancelled") { const date = local(e.starts_at, e.time_zone || TZ).date; by.set(date, [...(by.get(date) ?? []), e]); }
  const weeks = [];
  for (let day = addDays(first, -back); count ? weeks.length < count : day.slice(0, 7) <= month; day = addDays(day, 7)) {
    weeks.push(Array.from({ length: 7 }, (_, i) => {
      const date = addDays(day, i);
      return { date, out: Boolean(month) && date.slice(0, 7) !== month, today: date === today, past: date < today, events: by.get(date) ?? [] };
    }));
  }
  return weeks;
}

/** Зразок поруч із «Створити подію»: що саме збирає кабінет. Імена вигадані, тож підписано «Приклад». */
const SAMPLE = `<div class="kab-seats-card cat-games" role="img" aria-label="Приклад: на мафію записалось 9 з 12, двоє в черзі">
  <p class="kab-seats-top"><span>Приклад</span><span>Мафія, пт, 19:00</span></p>
  <p class="kab-next-count"><b>9 з 12</b><span>вільно 3</span></p>
  ${seatsHtml(9, 2, 12, 2)}
  <ul class="kab-faces">${[["Оля К.", "за посиланням"], ["Макс", "за посиланням"], ["Ірина", "написала вам"], ["Дмитро", "додали ви"]].map(([name, how]) =>
    `<li><i>${name[0]}</i><b>${name}</b><small>${how}</small></li>`).join("")}</ul></div>`;

async function showList() {
  view("list");
  const note = $("[data-list-note]"), lead = $("[data-guest]"), paper = $("[data-list-paper]");
  const guest = !(await signedIn());
  paper.hidden = true;
  note.textContent = "";
  $("[data-signin]").hidden = $("[data-signin-hint]").hidden = !guest;
  $("[data-sample]").innerHTML = SAMPLE;
  $("[data-home]").hidden = true;
  lead.hidden = !guest;
  if (guest) return;
  note.textContent = "Завантажуємо…";
  await loadHome();
  note.textContent = "";
}
/** Дані головної одним разом: без «N рішень», які на очах стають іншим числом. */
async function loadHome() {
  // ponytail: питання беремо окремим запитом на кожну з шести найближчих подій; побільшає подій — треба RPC «усі питання».
  const questions = loadOwn().then((list) => Promise.all(list.filter((e) => e.status === "published" && Date.parse(e.starts_at) > Date.now()).slice(0, 6)
    .map(async (e) => [e.id, (await rpc("event_questions", { p_event_id: e.id }).catch(() => null)) ?? []])));
  const [asked, requests, stats, chats] = await Promise.all([questions, rpc("my_join_requests", { p_limit: 200 }).catch(() => []), loadStats(), rpc("my_chat_unread").catch(() => [])]);
  if (document.body.dataset.at !== "list") return;
  const seen = new Map((stats?.events ?? []).map((x) => [x.id, x]));
  const upcoming = own.filter((e) => !ended(e)), past = own.filter((e) => ended(e)).reverse();
  $("[data-guest]").hidden = own.length > 0;
  $("[data-home]").hidden = $("[data-list-paper]").hidden = !own.length;
  todo = decisions(own, { requests: requests ?? [], questions: new Map(asked), stats, chats: chats ?? [] });
  $("[data-home-title]").innerHTML = esc(homeTitle(todo.length, upcoming)).replace(/^\d+|готово|наступна/, "<em>$&</em>");
  $("[data-week]").textContent = weekLine(stats);
  $("[data-todo]").innerHTML = todo.map(todoRow).join("");
  $("[data-upcoming]").innerHTML = upcoming.map((e) => row(e, seen.get(e.id))).join("");
  $("[data-upcoming-title]").hidden = !upcoming.length;
  $("[data-past]").innerHTML = past.map((e) => row(e, seen.get(e.id))).join("");
  $("[data-past-title]").hidden = !past.length;
  for (const list of $$("[data-view=list] .kab-list")) list.classList.remove("all");
  cal ??= { month: local(new Date().toISOString()).date.slice(0, 7), short: matchMedia("(max-width: 640px)").matches };
  paintCalendar();
  meters($("[data-view=list]"));
}

let todo = []; // рішення на екрані: кнопка рядка знає лише свій номер
const TODO_ICON = { request: "people", question: "chat", chat: "chat", low: "alert", queue: "queue", again: "calendar" };
function todoRow(x, i) {
  const { label, href, repeat } = x.action;
  const button = href ? `<a class="btn small" href="${esc(href)}">${label}</a>`
    : repeat ? `<button class="btn small" type="button" data-repeat-id="${esc(repeat)}">${label}</button>` : `<button class="btn small" type="button" data-do="${i}">${label}</button>`;
  return `<li class="kab-ev g-${esc(x.category)}"><span class="kab-date" aria-hidden="true">${ui.icon(TODO_ICON[x.kind])}</span><span class="kab-ev-t"><b>${esc(x.title)}</b><small>${esc(x.text)}</small></span>${button}</li>`;
}
/** Дата події плиткою кольору жанру. Для читача екрана дата є текстом поруч. */
const dateTile = (e) => { const { date } = local(e.starts_at, e.time_zone || TZ); return `<span class="kab-date" aria-hidden="true"><b>${+date.slice(8)}</b><small>${longDay(date, { weekday: "short" })}</small></span>`; };
/** Рядок події: дата, назва, година й місце, скільки людей. У минулої — «Повторити». */
function row(e, stat) {
  const past = ended(e), off = e.status === "cancelled", { date, time } = local(e.starts_at, e.time_zone || TZ), taken = Number(e.attendee_count) || 0, cap = Number(e.capacity) || 0;
  // Число й день тижня вже на плитці; місяць — лише коли він не цей.
  const when = [date.slice(0, 7) === local(new Date().toISOString()).date.slice(0, 7) ? "" : longDay(date, { day: "numeric", month: "long" }), past || off ? "" : time].filter(Boolean).join(", ");
  const people = off ? `<span class="stamp danger">Скасовано</span>`
    : e.origin === "partner" ? `<b>${plural(Number(stat?.views) || 0, VIEWS)}</b>`
    : `<b>${cap ? `${taken} з ${cap}` : plural(taken, JOINS)}</b>${cap && !past ? `<span class="kab-meter" data-p="${taken / cap}"><i></i></span>` : ""}`;
  return `<li class="kab-ev g-${esc(e.category)}${past ? " past" : ""}${off ? " void" : ""}">${dateTile(e)}<a class="kab-ev-t" href="#/e/${esc(e.id)}"><b>${esc(displayTitle(e.title))}</b><small>${esc([when, e.address || e.city].filter(Boolean).join(" · "))}</small></a>
    <span class="kab-ev-n">${people}</span>${past && !off ? `<button class="btn small" type="button" data-repeat-id="${esc(e.id)}">Повторити</button>` : ""}</li>`;
}

/** Календар: день з подією залитий кольором жанру, вільний — веде до нової події на цю дату. `short` — два тижні (телефон). */
let cal = null; // { month: "2026-12", short }
function paintCalendar() {
  const today = local(new Date().toISOString()).date, month = cal.short ? today.slice(0, 7) : cal.month;
  const name = longDay(`${month}-01`, { month: "long" }), year = month.slice(0, 4);
  $("[data-cal-title]").textContent = `${name[0].toUpperCase()}${name.slice(1)}${year === today.slice(0, 4) ? "" : ` ${year}`}`;
  for (const button of $$("[data-cal-step]")) button.hidden = cal.short;
  $("[data-cal-all]").textContent = cal.short ? "Увесь місяць" : "Лише два тижні";
  $("[data-cal-day]").hidden = true;
  $("[data-cal]").innerHTML = calendarWeeks(cal.short ? "" : month, own, today, cal.short ? 2 : 0).flat().map((d) => {
    const n = +d.date.slice(8), full = longDay(d.date, { day: "numeric", month: "long" }), names = d.events.map((e) => displayTitle(e.title)).join(", ");
    const first = d.events[0], second = d.events.find((e) => e.category !== first.category) ?? d.events[1];
    const cls = `kab-day${d.out ? " out" : ""}${d.past ? " past" : ""}${first ? ` busy g-${esc(first.category)}` : ""}`, now = d.today ? ' aria-current="date"' : "";
    if (!first) return d.past ? `<span class="${cls}">${n}</span>` : `<a class="${cls}"${now} href="#/new/${d.date}" title="Нова подія ${full}" aria-label="${full}, вільно. Створити подію">${n}</a>`;
    const label = `title="${esc(names)}" aria-label="${esc(`${full}: ${names}`)}"`;
    return second ? `<button class="${cls}"${now} type="button" data-cal-date="${d.date}" ${label}>${n}<i class="g-${esc(second.category)}"></i></button>` : `<a class="${cls}"${now} href="#/e/${esc(first.id)}" ${label}>${n}</a>`;
  }).join("");
}

/**
 * Місця крапками: спершу записані через «Поряд», далі поза ним (обведені), далі вільні, а за рискою — черга (до 12).
 * Понад 40 місць — смужка (`meters` ставить її довжину). Порожньо — у події нема місць.
 */
export function seatsHtml(taken, offline, capacity, queue = 0) {
  const cap = Number(capacity) || 0;
  if (!cap) return "";
  const all = Math.min(cap, Math.max(0, Number(taken) || 0)), off = Math.min(all, Math.max(0, Number(offline) || 0));
  if (cap > 40) return `<span class="kab-meter" data-p="${all / cap}"><i></i></span>`;
  const q = Math.min(12, Math.max(0, Number(queue) || 0));
  return `<span class="seats" aria-hidden="true">${"<i class=on></i>".repeat(all - off)}${"<i class='on off'></i>".repeat(off)}${"<i></i>".repeat(cap - all)}${q ? `<b></b>${"<i class=q></i>".repeat(q)}` : ""}</span>`;
}
/** Довжина смужок заповнення: CSP не пускає style= у розмітці, тож — через CSSOM. */
function meters(root) {
  root.querySelectorAll("[data-p]").forEach((el) => el.style.setProperty("--p", Math.min(1, Number(el.dataset.p) || 0)));
}

// ---- Подія: дії й учасники

let published = null; // { id, failed } — щойно опублікована: показуємо «Подію опубліковано»

const linkOf = (e) => `https://poriad.app/e/${e.id}`;
/** Повідомлення своїм: що, коли й де записатись. Дата числом: його можуть прочитати й завтра. Адреси нема: вона на
 *  сторінці, а прихована — лише учасникам. */
export const inviteText = (e) => `${displayTitle(e.title)}: ${announceFacts(e).when}. ${e.origin === "partner" ? "Деталі" : "Записуйтесь"} тут: ${linkOf(e)}`;
/** Вікно Telegram «кому надіслати»: посилання окремо, щоб під ним була картка події. */
export const telegramHref = (e) => `https://t.me/share/url?url=${encodeURIComponent(linkOf(e))}&text=${encodeURIComponent(inviteText(e).replace(/ (?:Деталі|Записуйтесь) тут: \S+$/, ""))}`;
async function copyOr(text, done) { if (await copyText(text)) ui.toast(done); else prompt("Скопіюйте", text); }

const TABS = ["guests", "talks", "share", "reach"];
/** Вкладка події з адреси: `#/e/{id}/talks`. Без назви чи з невідомою — гості. */
function openTab() {
  const [, , id, sub] = location.hash.split("/"), tab = TABS.includes(sub) && !$(`[data-tab="${sub}"]`).hidden ? sub : TABS[0];
  for (const link of $$("[data-tab]")) {
    link.href = `#/e/${id}/${link.dataset.tab}`;
    if (link.dataset.tab === tab) link.setAttribute("aria-current", "page"); else link.removeAttribute("aria-current");
  }
  for (const panel of $$("[data-panel]")) panel.hidden = panel.dataset.panel !== tab;
  routeTalk();
}
/** Число біля вкладки — лише те, що чекає на відповідь. */
function tabCount(tab, n) {
  const el = $(`[data-tab-n="${tab}"]`);
  el.hidden = !n;
  el.textContent = n || "";
}

async function showEvent(id) {
  view("event");
  $("[data-people]").innerHTML = $("[data-requests]").innerHTML = $("[data-talk-list]").innerHTML = $("[data-reach-sources]").innerHTML = "";
  $("[data-series]").hidden = $("[data-cancel-series]").hidden = $("[data-seats]").hidden = $("[data-requests-box]").hidden = $("[data-gather]").hidden = true;
  $("[data-reach-lead]").textContent = "Рахуємо перегляди…";
  $("[data-reach-web]").textContent = "";
  $("[data-menu]").open = false;
  tabCount("guests", 0);
  tabCount("talks", 0);
  $("[data-event-until]").removeAttribute("data-until");
  $("[data-event-until]").hidden = true;
  seatsShown = queue = talks = groupTalk = null;
  closeTalk();
  if (!(await signedIn()) && !(await signIn({ lead: "Увійдіть тією поштою чи Google, з якими створювали подію." }))) return void (location.hash = "#/");
  const note = $("[data-event-note]"), show = (on) => { for (const el of [$(".kab-event-body"), $("[data-event-head]"), $("[data-tabs]")]) el.hidden = !on; };
  show(false);
  note.textContent = "Завантажуємо…";
  const event = await ownEvent(id);
  note.textContent = event ? "" : "Подію не знайдено: її могли приховати, або вона не ваша.";
  show(event);
  const fresh = published?.id === id ? published : null;
  published = null;
  $("[data-published]").hidden = !fresh;
  if (fresh) $("[data-published-note]").textContent = fresh.failed
    ? `Не вдалося додати ${fresh.failed} ${fresh.failed === 1 ? "файл" : fresh.failed < 5 ? "файли" : "файлів"}. Спробуйте ще раз у редагуванні.` : fresh.edited ? "" : "Поділіться посиланням — і люди зможуть записатися просто з вебу.";
  if (fresh?.edited && fresh.series) $("[data-published-note]").append(` ${seriesResult(fresh.series)}`);
  if (fresh?.edited) $("[data-published] b").textContent = "Зміни збережено";
  else $("[data-published] b").textContent = "Подію опубліковано";
  if (!event) return;

  $("[data-event-title]").textContent = displayTitle(event.title);
  $("[data-event-when]").textContent = overline(event, new Date(), true).replace(" · ", ", ");
  $("[data-event-tile]").innerHTML = dateTile(event);
  $("[data-view=event]").className = `kab-event-view g-${event.category} cat-${event.category}`;
  $("[data-event-place]").textContent = [[event.address, event.city].filter(Boolean).join(", "),
    Number(event.price_min) > 0 ? `${priceText(event.price_min)}, ${payWay(event)}` : "", event.link_only ? "лише за посиланням" : "",
    event.address_hidden ? "адреса — лише учасникам" : "",
    event.promo_code ? `промокод ${event.promo_code}` : ""].filter(Boolean).join(" · ");
  $("[data-open]").href = `/e/${event.id}`;
  $("[data-telegram]").href = telegramHref(event);
  $("[data-edit]").href = `#/e/${event.id}/edit`;
  const live = event.status === "published" && Date.parse(event.starts_at) > Date.now();
  if (event.status === "published" && !ended(event)) $("[data-event-until]").dataset.until = event.starts_at;
  if (event.status === "cancelled") Object.assign($("[data-event-until]"), { textContent: "Скасовано", hidden: false });
  $("[data-edit]").hidden = $("[data-menu] [data-repeat]").hidden = $("[data-cancel]").hidden = !live;
  // Поширювати минулу чи скасовану нема чого: головна дія там — повторити.
  const over = event.status !== "published" || ended(event);
  $("[data-copy-link]").hidden = $("[data-tab=share]").hidden = over;
  $(".kab-evdo > [data-repeat]").hidden = !over;
  $("[data-threads]").parentElement.hidden = Boolean(event.link_only); // публічний пост суперечить «лише за посиланням»
  current = event;
  openTab();
  paintGather(event);
  if (!over) { prepareStory(event); prepareCarousel(event); } // щоразу: після редагування назва чи фото могли змінитись
  // Розмови й серія — окремо: таблиця учасників не чекає на них і не падає разом з ними.
  loadTalks(event).catch(() => { $("[data-talks-empty]").hidden = false; });
  loadSeries(event, live);
  loadReach(event.id);
  await loadPeople(event);
}

/**
 * Стан порога (docs/gathering.md) одним рядком: кабінет, сторінка /e/ (worker/index.mjs gatherBlock) і афіша кажуть те
 * саме. `null` — порога нема.
 */
export function gatherText(e, now = Date.now()) {
  if (e?.gather_min == null || !e.gather_state) return null;
  const n = e.gather_min, m = Math.max(0, e.attendee_count ?? 0), k = Math.max(0, n - m);
  if (e.gather_state === "gathered") return { state: "gathered", lead: "Набралось — подія відбудеться", sub: "" };
  if (e.gather_state === "unmet") return { state: "unmet", lead: `Не набралось ${n} людей — подію скасовано`, sub: "" };
  const by = new Intl.DateTimeFormat("uk-UA", { timeZone: e.time_zone || TZ, weekday: "short", day: "numeric", month: "short", hour: "2-digit", minute: "2-digit" }).format(new Date(e.gather_by));
  return { state: "gathering", lead: `Збираємо: ${m} з ${n}`, sub: `Рішення — ${by}${k ? ` · бракує ще ${k}` : ""}`, late: Date.parse(e.gather_by) <= now };
}
function paintGather(event) {
  const g = gatherText(event), box = $("[data-gather]");
  box.hidden = !g;
  if (!g) return;
  box.dataset.state = g.state;
  $("[data-gather-lead]").textContent = g.lead;
  $("[data-gather-sub]").textContent = g.sub;
  const meter = $("[data-gather-meter]");
  meter.hidden = g.state !== "gathering";
  meter.dataset.p = (Number(event.attendee_count) || 0) / event.gather_min;
  meters(box);
  $("[data-gather-confirm]").hidden = g.state !== "gathering" || event.status !== "published";
}

/** «Хто дивився»: доповнення, як і розмови — стара база без `organizer_stats` лише ховає блок. */
async function loadReach(id) {
  const stat = (await loadStats())?.events?.find((x) => x.id === id), r = reach(stat);
  if (current?.id !== id) return;
  if (!r) return void ($("[data-reach-lead]").textContent = "Статистики цієї події поки нема.");
  queue = { id, n: Number(stat.waitlist) || 0 };
  if (seatsShown?.id === id) paintSeats(current);
  $("[data-reach-lead]").textContent = r.lead;
  const top = Math.max(1, ...r.sources.map((x) => x.n));
  $("[data-reach-sources]").innerHTML = r.sources.map((x) => `<li><span>${esc(x.name)}</span><b>${x.n}</b><span class="kab-meter" data-p="${x.n / top}"><i></i></span></li>`).join("");
  meters($("[data-reach-sources]"));
  $("[data-reach-web]").textContent = r.web;
}

let seriesList = []; // `series_events` події на екрані «Подія»; порожньо — не серія (чи база без 20261201120000)
const seriesOf = async (id) => (await rpc("series_events", { p_event: id }).catch(() => null)) ?? [];
/** «Серія: N подій» під місцем і «Скасувати цю й наступні» — коли є що скасовувати далі. */
async function loadSeries(event, live) {
  const list = await seriesOf(event.id);
  // Відповідь для події, з якої вже пішли, не пишемо: інакше «Скасувати цю й наступні» нової події скасувала б лише її.
  if (current?.id !== event.id) return;
  seriesList = list;
  if (seriesList.length < 2) return;
  $("[data-series]").innerHTML = seriesLine(seriesList, event.id);
  $("[data-series]").hidden = false;
  $("[data-cancel-series]").hidden = !live || !seriesAfter(seriesList, event.id).length;
}

let current = null; // подія на екрані «Подія»
let roster = [];
let requests = []; // заявки події на екрані: стан людини в розмові

const initial = (name) => `<span class="kab-avatar" aria-hidden="true">${esc([...name.trim()][0]?.toUpperCase() ?? "")}</span>`;
let noPeople = null; // текст «поки ніхто не записався» з розмітки
async function loadPeople(event) {
  // Без запису списку нема: кажемо це замість «поки ніхто не записався».
  const listed = event.origin === "partner", empty = $("[data-people-empty]");
  noPeople ??= empty.textContent;
  empty.textContent = listed ? "На цю подію не записуються: люди приходять за квитком або просто так. Хто шукає компанію — видно в застосунку."
    : event.link_only ? "Поки ніхто не записався. Надішліть посилання тим, кого кличете." : noPeople;
  $("[data-offline]").hidden = listed || !event.capacity || event.status !== "published" || ended(event);
  if (listed) {
    roster = []; requests = [];
    $("[data-people]").innerHTML = "";
    $("[data-requests-box]").hidden = true;
    $("[data-people-title]").textContent = event.canonical_url ? "Квитки за посиланням" : "Вільний вхід, без запису";
    empty.hidden = false;
    $("[data-copy]").hidden = true;
    return;
  }
  const [approved, requested, talks] = await Promise.all([
    rpc("event_attendees", { p_event_id: event.id, p_limit: 100 }),
    event.approval_required ? rpc("event_requests", { p_event_id: event.id, p_limit: 100 }) : [],
    // Оплата онлайн: хто вже надіслав скріншот — видно в таблиці, без відкривання кожної розмови.
    event.pay_online ? rpc("event_questions", { p_event_id: event.id }).catch(() => []) : [],
  ]);
  const proofs = new Set((talks ?? []).filter((t) => t.has_proof).map((t) => t.thread_user_id));
  roster = approved ?? [];
  requests = requested ?? [];
  if (!$("[data-talk]").hidden) paintTalkPerson(); // розмову могли відкрити посиланням раніше, ніж прийшов список
  const when = (iso) => new Intl.DateTimeFormat("uk-UA", { timeZone: event.time_zone || TZ, day: "numeric", month: "short", hour: "2-digit", minute: "2-digit" }).format(new Date(iso));
  const words = payWords(event.pay_online);
  // «Написати» — кожному: організатор пише першим тим, хто записався (оплата онлайн — реквізити).
  const line = (p, state, actions = "") => { const name = p.display_name || DEFAULT_NAME; return `<li class="kab-ev" data-name="${esc(name)}">${initial(name)}<span class="kab-ev-t"><b>${esc(name)}</b><small>${state}${esc(when(p.joined_at))}, ${p.via === "web" ? "на сайті" : "у застосунку"}</small></span>
    <span class="kab-row">${actions}<a class="kab-icon" href="#/e/${esc(event.id)}/talks/${esc(p.user_id)}" data-write="${esc(p.user_id)}" aria-label="Написати: ${esc(name)}" title="Написати">${ui.icon("chat")}</a></span></li>`; };
  $("[data-requests]").innerHTML = requests.map((p) => line(p, proofs.has(p.user_id) ? `<i class="stamp accent">Скріншот надіслано</i> ` : event.pay_online ? "Чекає оплати · " : "",
    `<button class="btn small primary" type="button" data-approve="${esc(p.user_id)}">${words.approve}</button><button class="kab-icon" type="button" data-decline="${esc(p.user_id)}" aria-label="Відхилити заявку" title="Відхилити">${ui.icon("close")}</button>`)).join("");
  $("[data-requests-box]").hidden = !requests.length;
  $("[data-requests-title]").textContent = plural(requests.length, ["заявка", "заявки", "заявок"]);
  tabCount("guests", requests.length);
  $("[data-people]").innerHTML = roster.map((p) => line(p, event.pay_online ? "Оплачено · " : "")).join("");
  paintTaken(event);
  $("[data-people-empty]").hidden = Boolean(roster.length || requests.length);
  $("[data-copy]").hidden = !roster.length;
}

let queue = null; // { id, n } — скільки людей у черзі події на екрані (organizer_stats.waitlist)
let seatsShown = null; // { id, taken } — уже намальовані місця: перемальовка анімує лише нові крапки
const pop = (el) => still || el.animate([{ transform: "scale(.2)", opacity: 0 }, { transform: "scale(1.3)", offset: .6 }, { transform: "none", opacity: 1 }],
  { duration: 450, easing: "cubic-bezier(.3,1.4,.5,1)" });
/** Місця крапками над таблицею й черга під ними: те саме число, що на сторінці події. */
function paintSeats(event) {
  const box = $("[data-seats]"), cap = Number(event.capacity) || 0;
  box.hidden = event.origin === "partner" || !cap;
  if (box.hidden) return;
  const offline = Number(event.offline_taken) || 0, taken = roster.length + offline, n = queue?.id === event.id ? queue.n : 0;
  const again = seatsShown?.id === event.id, before = again ? seatsShown.taken : 0;
  seatsShown = { id: event.id, taken };
  $("[data-seats-n]").textContent = `${taken} з ${cap}`;
  $("[data-seats-word]").textContent = taken >= cap ? "усі місця зайняті" : `вільно ${cap - taken}`;
  const dots = $("[data-seats-dots]");
  dots.className = `cat-${event.category}`;
  dots.innerHTML = seatsHtml(taken, offline, cap, n);
  dots.classList.toggle("quiet", again);
  meters(dots);
  alive(dots);
  if (again) [...dots.querySelectorAll("i.on")].slice(before).forEach(pop);
  const line = $("[data-queue]"), live = event.status === "published" && Date.parse(event.starts_at) > Date.now();
  line.hidden = !n;
  if (n) line.innerHTML = `У черзі ${n}. Звільниться місце — першого з черги запишемо самі.${live ? ` <a href="#/e/${esc(event.id)}/edit">Додати місця</a>` : ""}`;
}

/** Скільки з скількох — великим числом біля крапок (paintSeats); у події без місць число стоїть у заголовку списку. */
function paintTaken(event) {
  paintSeats(event);
  const offline = Number(event.offline_taken) || 0;
  $("[data-people-title]").textContent = event.capacity ? "Записались" : `Записались · ${roster.length + offline}`;
  $("[data-offline-count]").textContent = offline;
  $("[data-offline-step='-1']").disabled = !offline;
  $("[data-offline-step='1']").disabled = roster.length + offline >= event.capacity;
}

// ---- Розмови з учасниками: «Поряд» — міст. Список — event_questions, розмова — event_messages з p_thread = людина.
// Першим рядком — чат події (p_thread = null), той самий, що в застосунку: організатор і підтверджені учасники.

let talks = null; // розмови події на екрані; null — ще не прочитані
let groupTalk = null; // останнє з чату події: { last_author_name, last_body, unread }
const oneLine = (text) => String(text || "").replace(/\s+/g, " ").slice(0, 120);

async function loadTalks(event) {
  const [rows, unread] = await Promise.all([
    rpc("event_questions", { p_event_id: event.id }).then((list) => list ?? []),
    rpc("my_chat_unread").catch(() => []),
  ]);
  if (current?.id !== event.id) return;
  talks = rows;
  groupTalk = (unread ?? []).find((u) => u.event_id === event.id) ?? null;
  paintTalks();
  routeTalk();
}

function paintTalks() {
  if (!talks || !current) return;
  const open = $("[data-talk]").hidden ? undefined : talk.user;
  const line = (user, name, face, text, unread) => `<li><a class="kab-ev" href="#/e/${esc(current.id)}/talks/${esc(user ?? "chat")}"${open === user ? ` aria-current="true"` : ""}>${face}<span class="kab-ev-t"><b>${name}</b><small>${esc(text)}</small></span>${unread ? `<i class="kab-unread">${Number(unread)}<span class="sr"> нових</span></i>` : ""}</a></li>`;
  $("[data-talk-list]").innerHTML = line(null, GROUP_TITLE, `<span class="kab-date" aria-hidden="true">${ui.icon("people")}</span>`,
    groupTalk ? `${groupTalk.last_author_name || DEFAULT_NAME}: ${oneLine(groupTalk.last_body)}` : "Організатор і підтверджені учасники", groupTalk?.unread)
    + talks.map((t) => { const name = t.asker_name || DEFAULT_NAME; return line(t.thread_user_id, `${esc(name)}${t.has_proof && current.pay_online ? ` <i class="stamp accent">Скріншот надіслано</i>` : ""}`,
      initial(name), `${t.last_mine ? "Ви: " : ""}${oneLine(t.last_body)}`, t.unread); }).join("");
  $("[data-talks-empty]").hidden = talks.length > 0;
  tabCount("talks", talks.reduce((n, t) => n + (Number(t.unread) || 0), Number(groupTalk?.unread) || 0));
}

const wide = () => matchMedia("(min-width: 1024px)").matches; // список і переписка поруч (kabinet.css)
/**
 * Розмова з адреси: `#/e/{id}/talks/{людина|chat}`. Без людини на компʼютері відкриваємо ту, де чекають відповіді, і
 * дописуємо її в адресу, щоб оновлений список не перемкнув розмову; на телефоні — список.
 */
function routeTalk() {
  const [, , id, sub, who] = location.hash.split("/"), named = who === "chat" || UUID.test(who ?? "");
  if (sub !== "talks" || id !== current?.id) return closeTalk();
  const at = named ? who : wide() && talks ? (talks.find((t) => t.unread) ?? talks[0])?.thread_user_id ?? "chat" : "";
  if (!at) return closeTalk();
  if (!named) history.replaceState(null, "", `#/e/${id}/talks/${at}`);
  openTalk(at === "chat" ? null : at, named).catch((e) => ui.toast(errorText(e)));
}

/** Рішення про заявку — з таблиці учасників і з розмови. */
async function decide(user, approve) {
  await rpc(approve ? "approve_member" : "decline_member", { p_event_id: current.id, p_user_id: user });
  ui.toast(approve ? payWords(current.pay_online).done : "Відхилено");
  await loadPeople(current);
  if (approve) $(`[data-write="${CSS.escape(user)}"]`)?.closest("li")?.classList.add("kab-new");
}

// З ким переписка на екрані; user null — чат події. key — чия чернетка в полі.
const talk = { user: null, key: "", name: "", card: null, stage: "details", saved: null };
const GROUP_TITLE = "Чат події";
const drafts = new Map(); // недописане — кожній людині своє: інакше текст одному пішов би іншому
let talkFeed = null, growTalk = () => {}; // стрічка й поле розмови (chat.js), setupTalk

function keepDraft() {
  const { body } = $("[data-talk-form]");
  if (talk.key) body.value.trim() ? drafts.set(talk.key, body.value) : drafts.delete(talk.key);
}

async function openTalk(user, focus) {
  const box = $("[data-talk]"), key = `${current.id}/${user ?? "chat"}`, same = !box.hidden && talk.key === key;
  if (!same) {
    keepDraft();
    Object.assign(talk, { user, key, card: null, stage: "details", saved: null });
    $("[data-talk-form]").body.value = drafts.get(key) ?? "";
    $("[data-talk-error]").textContent = "";
    $("[data-talk-back]").href = `#/e/${current.id}/talks`;
    paintAgain();
    // Реквізити, які вже надсилали в цій події, — вставити одним дотиком, а не набирати для кожного.
    if (user && current.pay_online) rpc("my_payment_details", { p_event_id: current.id }).then((text) => { if (talk.key === key) { talk.saved = text || null; paintAgain(); } }).catch(() => {});
    // Профіль — паралельно з розмовою: організатор має розуміти, з ким говорить (фото, «з нами з», відвідані події).
    if (user) rpc("profile_card", { p_user_id: user }).then((rows) => { if (talk.key === key) { talk.card = rows?.[0] ?? null; paintTalkPerson(); } }).catch(() => {});
  }
  $("[data-talk-note]").textContent = !user
    ? "Бачать усі підтверджені учасники в застосунку «Поряд», їм приходить сповіщення. Хто записався на сайті без застосунку, чату не бачить — напишіть йому окремо, у «Гостях» кнопкою біля імені."
    : Number(current.price_min) > 0
    ? current.pay_online
      ? `Оплата онлайн, ${priceText(current.price_min)}: надішліть тут реквізити. Прийде скріншот — звірте з банком і натисніть «Оплату отримано».`
      : "Реквізити в розмовах «Поряд» не надсилаються — пишіть їх у чаті учасників (Telegram), який ви додали до події."
    : "Людина бачить лише вас; пошти й телефону ви одне одного не бачите.";
  box.hidden = false;
  paintTalkPerson();
  paintTalks();
  growTalk();
  // На телефоні поле не чіпаємо: клавіатура закрила б переписку, заради якої сюди прийшли.
  if (focus && !same) (wide() ? $("[data-talk-form]").body : $("[data-talk-title]")).focus({ preventScroll: true });
  // Нове й поле вводу — одразу в кадрі, без прокрутки повз шапку події.
  if (!wide()) scrollTo(0, 0);
  else if (!same) box.scrollIntoView({ block: "nearest", behavior: still ? "auto" : "smooth" });
  await talkFeed.show({ event: current.id, thread: user, me: me.id, organizer: me.id });
}

function closeTalk() {
  const box = $("[data-talk]");
  if (box.hidden) return;
  keepDraft();
  talkFeed.stop();
  box.hidden = true;
  paintTalks();
  // Телефон, «назад» зі стрілки: фокус — на рядок, з якого відкрили.
  if (location.hash.endsWith("/talks")) $(`[data-talk-list] a[href$="/${talk.user ?? "chat"}"]`)?.focus();
}

/** Картка учасника над розмовою: хто це, стан на події, коли й звідки записався; для заявки — «Оплату отримано» / «Відхилити». */
function paintTalkPerson() {
  const place = `<small class="kab-chat-event">${esc(displayTitle(current.title))}</small>`; // на телефоні шапки події над перепискою нема
  if (!talk.user) {
    $("[data-talk-title]").textContent = GROUP_TITLE;
    $("[data-talk-face]").innerHTML = ui.icon("people");
    $("[data-talk-person]").innerHTML = place;
    $("[data-talk-actions]").hidden = true;
    return;
  }
  const status = talkStatus(talk.user, { roster, requests, payOnline: Boolean(current?.pay_online), stage: talk.stage });
  const known = [...(talks ?? []), ...roster, ...requests].find((p) => (p.thread_user_id ?? p.user_id) === talk.user);
  const name = talk.name = nameOf(talk.card) || known?.asker_name || known?.display_name || DEFAULT_NAME;
  const { profile, joined } = talkFacts(talk.card, status, current?.time_zone || TZ);
  $("[data-talk-title]").textContent = name;
  $("[data-talk-face]").innerHTML = avatarHtml(name, talk.card?.avatar_url);
  $("[data-talk-person]").innerHTML = `${place}<p class="kab-person-line"><span class="stamp ${status.tone}">${esc(status.stamp)}</span><small>${esc([joined, profile].filter(Boolean).join(" · "))}</small></p>
    ${talk.card?.bio ? `<p class="kab-person-bio">${esc(talk.card.bio)}</p>` : ""}`;
  $("[data-talk-actions]").hidden = !status.pending;
  $("[data-talk-approve]").textContent = payWords(current?.pay_online).approve;
  // Скільки мало прийти — поруч із рішенням, щоб звірити зі скріншотом і банком.
  $("[data-talk-expected]").textContent = current?.pay_online && Number(current.price_min) > 0 ? `Очікувано: ${priceText(current.price_min)}` : "";
}

/** «Вставити ті самі реквізити»: є що вставити, цій людині ще не надсилали, а поле порожнє. */
function paintAgain() {
  const form = $("[data-talk-form]");
  $("[data-talk-again]").hidden = !(talk.saved && talk.stage === "details" && !form.body.value.trim());
}

function setupTalk() {
  const form = $("[data-talk-form]");
  growTalk = composer(form);
  talkFeed = threadFeed($("[data-talk-thread]"), {
    empty: () => `<p class="kab-hint" data-empty>${talk.user ? "Напишіть першим — людина отримає сповіщення в застосунку чи лист."
      : "Поки тихо. Напишіть першим: де зустрітись, що взяти, як упізнати одне одного."}</p>`,
    alive: () => !$("[data-talk]").hidden && document.body.dataset.at === "event",
    live: $("[data-talk-live]"),
    changed: (rows) => {
      const last = rows.at(-1), line = talk.user ? talks?.find((t) => t.thread_user_id === talk.user) : (groupTalk ??= last ? {} : null);
      // Рядок у списку — те саме останнє повідомлення, що на екрані, і вже прочитане.
      if (last && line && (line.unread || line.last_body !== last.body)) {
        Object.assign(line, { last_body: last.body, last_mine: last.author_id === me.id, last_author_name: last.author_id === me.id ? "Ви" : last.author_name, unread: 0 });
        paintTalks();
      }
      if (!talk.user) return;
      const stage = payStage(rows, talk.user);
      if (stage !== talk.stage) { talk.stage = stage; paintTalkPerson(); paintAgain(); }
    },
  });
  const out = { error: $("[data-talk-error]") };
  // Рішення прямо з розмови: побачив скріншот — підтвердив оплату.
  const decision = (approve) => (event) => {
    if (!approve && !confirm(declineQuestion(talk.name, current?.pay_online))) return;
    act(event.currentTarget, out, async () => {
      await decide(talk.user, approve);
      paintTalkPerson();
    });
  };
  $("[data-talk-approve]").addEventListener("click", decision(true));
  $("[data-talk-decline]").addEventListener("click", decision(false));
  $("[data-talk-thread]").addEventListener("click", (event) => { if (openProof(event)) event.preventDefault(); });
  $("[data-talk-again]").addEventListener("click", () => {
    form.body.value = talk.saved;
    growTalk();
    paintAgain();
    form.body.focus();
  });
  form.body.addEventListener("input", paintAgain);
  form.addEventListener("submit", (event) => {
    event.preventDefault();
    const body = form.body.value.trim(), { key, user } = talk;
    if (!body) return;
    act($("[type=submit]", form), out, async () => {
      await rpc("send_message", { p_event_id: current.id, p_body: body, p_thread: user })
        .catch((e) => { throw e.code === "PAYMENT_DETAILS" ? new Problem(!user ? GROUP_PAYMENT_DETAILS : payOnlineOn ? TALK_PAYMENT_DETAILS : TALK_PAY_OFF) : e; });
      drafts.delete(key);
      if (talk.key !== key) return; // поки надсилали, відкрили іншу розмову: у полі вже її чернетка
      form.body.value = "";
      growTalk();
      paintAgain();
      await talkFeed.load();
      if (user && !talks?.some((t) => t.thread_user_id === user)) await loadTalks(current); // написали першими — людина зʼявляється в списку
    });
  });
  // iOS не зменшує сторінку під клавіатуру: на телефоні переписка бере висоту видимої частини екрана (kabinet.css).
  const seen = globalThis.visualViewport;
  seen?.addEventListener("resize", () => {
    if (seen.scale > 1.01) return; // збільшили пальцями, а не клавіатура
    document.body.style.setProperty("--seen", `${seen.height}px`);
    $("[data-talk]").classList.toggle("typing", seen.height < 500); // клавіатура: місце — повідомленням; innerHeight на iOS меншає разом з нею
    if (!wide() && !$("[data-talk]").hidden) scrollTo(0, 0);
  });
}

async function copyText(text) {
  try { await navigator.clipboard.writeText(text); return true; } catch { return false; }
}

/** «Поширити анонс» (організатор на своїй події, 1.6): пост для Threads. Вкладка — першою й без await: Safari блокує
 * window.open після очікування. Текст і так уже в інтенті, копія в буфері — на випадок, якщо інтент його загубить. */
async function shareAnnouncement(event) {
  const text = threadsPost(event);
  window.open(threadsIntent(text), "_blank", "noopener");
  if (await copyText(text)) ui.toast("Текст скопійовано");
}

// ---- «Згенерувати анонс» (docs/organizer-handover.md): картинка 1080×1920 для сторіз у світі «Корінець», як плакат-
// підсумок: тло кольору жанру, день тижня на весь екран, квиток події у 3D з товщиною, порожній квиток під наліпку.
// Посилання в сторіз — наліпка Instagram, тож його кладемо в буфер. Картинка готується разом з екраном: Safari ділиться
// лише одразу після тапу.
let story = null; // { id, promise } — PNG поточної події чи null, якщо не вийшло
const XCOND = "'Sofia Sans Extra Condensed', sans-serif", COND = "'Sofia Sans Condensed', sans-serif",
  SANS = "-apple-system, 'Segoe UI', Roboto, Arial, sans-serif";
// «Папір» (tokens.css): квиток, чорнило у два тони, штампова фарба.
const PAPER = { ticket: "#FFFDF8", ink: "#1B1712", ink2: "#625B50", stamp: "#B93F1C" };

function loadImage(src) {
  return new Promise((resolve, reject) => {
    const img = new Image();
    img.crossOrigin = "anonymous"; // інакше canvas не віддасть PNG; ?story — щоб не взяти з кешу копію без CORS
    img.onload = () => resolve(img);
    img.onerror = reject;
    img.src = `${src}${src.includes("?") ? "&" : "?"}story`;
  });
}

/** Колір корінця — відтінок жанру на 12 % ближче до чорного, як `categoryStub` у застосунку. */
export function stubColor(hex) {
  return `#${[1, 3, 5].map((i) => Math.round(parseInt(hex.slice(i, i + 2), 16) * 0.88).toString(16).padStart(2, "0")).join("")}`;
}

/** Обрис квитка: скруглений прямокутник з півкруглими вирізами з боків на лінії відриву `tear`. */
function ticketPath(ctx, x, y, w, h, r, tear, notch) {
  ctx.beginPath();
  ctx.moveTo(x + r, y);
  ctx.arcTo(x + w, y, x + w, y + r, r);
  ctx.lineTo(x + w, tear - notch);
  ctx.arc(x + w, tear, notch, -Math.PI / 2, Math.PI / 2, true);
  ctx.arcTo(x + w, y + h, x + w - r, y + h, r);
  ctx.arcTo(x, y + h, x, y + h - r, r);
  ctx.lineTo(x, tear + notch);
  ctx.arc(x, tear, notch, Math.PI / 2, -Math.PI / 2, true);
  ctx.arcTo(x, y, x + r, y, r);
  ctx.closePath();
}

/** Капс із трекінгом: `letterSpacing` у canvas Safari ще не всюди. Повертає ширину. */
function spaced(ctx, text, x, y, tracking, align = "left") {
  const chars = [...text];
  const width = chars.reduce((sum, c) => sum + ctx.measureText(c).width, 0) + tracking * Math.max(0, chars.length - 1);
  let cx = align === "center" ? x - width / 2 : align === "right" ? x - width : x;
  for (const c of chars) { ctx.fillText(c, cx, y); cx += ctx.measureText(c).width + tracking; }
  return width;
}

/** Назва найбільшим кеглем, з яким влазить у `lines` рядків без «…». */
function fitTitle(ctx, text, max, from, lines) {
  for (let size = from; ; size -= 6) {
    ctx.font = `800 ${size}px ${COND}`;
    const out = wrapLines(text, max, (s) => ctx.measureText(s).width, lines);
    if (size <= 60 || !out.at(-1)?.endsWith("…")) return { size, lines: out };
  }
}

/** Квиток для сторіз пласко, стоячи: лице (фото, назва, «Збирає …», місце), перфорація дірками, корінець жанру. */
function storyTicket(event, poster, color) {
  const w = 820, pad = 56, r = 46, stubH = 230, notch = 28, inner = w - 2 * pad, maxH = 860;
  const genre = CATEGORY_COLORS[event.category] ? event.category : null;
  const { date, time, place, partner } = announceFacts(event);
  const price = Number(event.price_min) > 0 ? priceText(event.price_min) : null;
  const probe = sheet(1, 1).getContext("2d"), pm = (s) => probe.measureText(s).width;
  const title = fitTitle(probe, displayTitle(event.title), inner, poster ? 84 : 112, poster ? 3 : 4);
  const lineH = Math.round(title.size * 1.02);
  probe.font = `400 34px ${SANS}`;
  const places = wrapLines(place, inner, pm, 2);
  const host = event.organizer_name?.trim() || null;
  // Без фото плашка ціни й штамп стоять над назвою, а не на фото.
  const head = poster ? 0 : price || !partner ? 96 : 0;
  const bodyH = pad + head + title.lines.length * lineH + (host ? 28 + 46 : 0) + (places.length ? 20 + places.length * 44 : 0) + 52;
  const posterH = poster ? Math.max(260, Math.min(520, maxH - bodyH - stubH)) : 0;
  const h = posterH + bodyH + stubH, tear = posterH + bodyH;
  const tex = sheet(w, h), ctx = tex.getContext("2d"), measure = (s) => ctx.measureText(s).width;

  ticketPath(ctx, 0, 0, w, h, r, tear, notch);
  ctx.fillStyle = PAPER.ticket; ctx.fill();
  ctx.save();
  ctx.clip();
  if (poster) {
    const k = Math.max(w / poster.width, posterH / poster.height), sw = w / k, sh = posterH / k;
    ctx.drawImage(poster, (poster.width - sw) / 2, (poster.height - sh) / 2, sw, sh, 0, 0, w, posterH);
  }
  ctx.fillStyle = color; ctx.fillRect(0, tear, w, stubH);
  ctx.restore();
  const holes = [];
  for (let dx = notch + 26; dx <= w - notch - 26; dx += 22) holes.push([dx, tear]);
  punch(ctx, holes);

  if (price) {
    ctx.font = `800 46px ${COND}`;
    ctx.beginPath(); ctx.roundRect(28, 28, measure(price) + 44, 70, 14); ctx.fillStyle = PAPER.ink; ctx.fill();
    ctx.fillStyle = PAPER.ticket; ctx.textBaseline = "middle"; ctx.fillText(price, 50, 65);
    ctx.textBaseline = "alphabetic";
  }
  if (!partner) stamp(ctx, w - 200, 64);

  let y = posterH + pad + head;
  ctx.fillStyle = PAPER.ink; ctx.font = `800 ${title.size}px ${COND}`;
  for (const line of title.lines) { y += lineH; ctx.fillText(line, pad, y - lineH * 0.2); }
  if (host) {
    y += 28;
    ctx.beginPath(); ctx.arc(pad + 23, y + 23, 23, 0, Math.PI * 2); ctx.fillStyle = color; ctx.fill();
    ctx.fillStyle = "#FFFFFF"; ctx.font = `800 27px ${COND}`; ctx.textAlign = "center";
    ctx.fillText([...host][0].toUpperCase(), pad + 23, y + 33);
    ctx.textAlign = "left"; ctx.fillStyle = PAPER.ink2; ctx.font = `400 32px ${SANS}`;
    ctx.fillText(wrapLines(`Збирає ${host}`, inner - 62, measure, 1)[0], pad + 62, y + 35);
    y += 46;
  }
  ctx.fillStyle = PAPER.ink2; ctx.font = `400 34px ${SANS}`;
  if (places.length) y += 20;
  for (const line of places) { y += 44; ctx.fillText(line, pad, y - 10); }

  // Корінець: жанр і день ліворуч, година великими цифрами праворуч — як на касовому бланку.
  ctx.fillStyle = "#FFFFFF"; ctx.font = `800 176px ${XCOND}`;
  const timeW = measure(time);
  ctx.fillText(time, w - pad - timeW, tear + stubH - 42);
  const left = inner - timeW - 28;
  ctx.font = `800 30px ${COND}`;
  spaced(ctx, wrapLines((CATEGORIES[genre] ?? "Подія").toUpperCase(), left, measure, 1)[0], pad, tear + 84, 4);
  ctx.font = `700 42px ${COND}`;
  wrapLines(date.toUpperCase(), left, measure, 2).forEach((line, i) => ctx.fillText(line, pad, tear + 142 + i * 46));
  return { tex, outline: ticketOutline(w, h, r, tear, notch) };
}

/** Обрис `ticketPath` точками, за годинниковою стрілкою: з нього торець квитка в 3D. */
function ticketOutline(w, h, r, tear, notch) {
  const pts = [];
  const arc = (cx, cy, rad, from, to) => {
    for (let i = 0; i <= 10; i++) { const a = from + ((to - from) * i) / 10; pts.push([cx + rad * Math.cos(a), cy + rad * Math.sin(a)]); }
  };
  arc(w - r, r, r, -Math.PI / 2, 0);
  arc(w, tear, notch, -Math.PI / 2, -1.5 * Math.PI); // виріз — усередину квитка
  arc(w - r, h - r, r, 0, Math.PI / 2);
  arc(r, h - r, r, Math.PI / 2, Math.PI);
  arc(0, tear, notch, Math.PI / 2, -Math.PI / 2);
  arc(r, r, r, Math.PI, 1.5 * Math.PI);
  return pts;
}

/** Трикутник текстури [u, v] → трикутник кадру [x, y] афінно; кліп ширший на 0,8 px, щоб між сусідами не світились шви. */
function textureTriangle(ctx, img, ...p) {
  const [[u0, v0, x0, y0], [u1, v1, x1, y1], [u2, v2, x2, y2]] = p;
  const det = (u1 - u0) * (v2 - v0) - (u2 - u0) * (v1 - v0);
  const a = ((x1 - x0) * (v2 - v0) - (x2 - x0) * (v1 - v0)) / det, c = ((u1 - u0) * (x2 - x0) - (u2 - u0) * (x1 - x0)) / det;
  const b = ((y1 - y0) * (v2 - v0) - (y2 - y0) * (v1 - v0)) / det, d = ((u1 - u0) * (y2 - y0) - (u2 - u0) * (y1 - y0)) / det;
  const mx = (x0 + x1 + x2) / 3, my = (y0 + y1 + y2) / 3;
  ctx.save();
  ctx.beginPath();
  for (const [x, y] of [[x0, y0], [x1, y1], [x2, y2]]) {
    const l = Math.hypot(x - mx, y - my) || 1;
    ctx.lineTo(x + ((x - mx) / l) * 0.8, y + ((y - my) / l) * 0.8);
  }
  ctx.clip();
  ctx.setTransform(a, b, c, d, x0 - a * u0 - c * v0, y0 - b * u0 - d * v0);
  const su = Math.max(0, Math.min(u0, u1, u2) - 2), sv = Math.max(0, Math.min(v0, v1, v2) - 2);
  const sw = Math.min(img.width, Math.max(u0, u1, u2) + 2) - su, sh = Math.min(img.height, Math.max(v0, v1, v2) + 2) - sv;
  ctx.drawImage(img, su, sv, sw, sh, su, sv, sw, sh);
  ctx.restore();
}

/**
 * Квиток у 3D: поворот навколо осей Y (правий край від нас) і X (верх від нас), трохи в площині кадру, перспектива —
 * і вписуємо в рамку `box` по центру. canvas 2D перспективи не вміє, тож лице кладемо сіткою дрібних трикутників
 * (на клітинці 48 px афінна похибка менша пікселя), а торець паперу — смужками між обрисом лиця й тим самим обрисом
 * на глибину `depth`, лише ті, що дивляться на нас. Під усім — м'яка тінь.
 */
function card3d(ctx, { tex, outline }, box, depth = 16) {
  const P = 2400, [ry, rx, rz] = [24, 10, -5].map((d) => (d * Math.PI) / 180);
  const turn = (x, y, z) => {
    const x1 = x * Math.cos(ry) - z * Math.sin(ry), z1 = x * Math.sin(ry) + z * Math.cos(ry);
    const y2 = y * Math.cos(rx) + z1 * Math.sin(rx), z2 = z1 * Math.cos(rx) - y * Math.sin(rx);
    return [x1 * Math.cos(rz) - y2 * Math.sin(rz), x1 * Math.sin(rz) + y2 * Math.cos(rz), z2];
  };
  let s = 1, dx = 0, dy = 0;
  const space = (u, v, z = 0) => turn((u - tex.width / 2) * s, (v - tex.height / 2) * s, z * s);
  const screen = ([x, y, z]) => [dx + (x * P) / (P + z), dy + (y * P) / (P + z)];
  const bounds = () => {
    const pts = outline.map(([u, v]) => screen(space(u, v))), xs = pts.map((p) => p[0]), ys = pts.map((p) => p[1]);
    return { x0: Math.min(...xs), x1: Math.max(...xs), y0: Math.min(...ys), y1: Math.max(...ys), pts };
  };
  for (let i = 0; i < 3; i++) { const b = bounds(); s = Math.min(1.1, s * Math.min(box.w / (b.x1 - b.x0), box.h / (b.y1 - b.y0))); }
  let b = bounds();
  dx = box.cx - (b.x0 + b.x1) / 2; dy = box.cy - (b.y0 + b.y1) / 2;
  b = bounds();

  // Тінь: обрис далеко за кадром, а тінь зсунута назад — так canvas малює саму тінь без фігури.
  const off = ctx.canvas.width * 2;
  ctx.save();
  Object.assign(ctx, { shadowColor: "rgba(10,8,6,.42)", shadowBlur: 90, shadowOffsetX: off + 30, shadowOffsetY: 60, fillStyle: "#000" });
  ctx.beginPath(); for (const [x, y] of b.pts) ctx.lineTo(x - off, y); ctx.fill();
  ctx.restore();

  // Торець: світло зліва згори спереду, грань тим світліша, чим більше дивиться на нього.
  const light = [-0.5, -0.6, -0.62], ll = Math.hypot(...light), sides = [];
  outline.forEach(([u0, v0], i) => {
    const [u1, v1] = outline[(i + 1) % outline.length], len = Math.hypot(u1 - u0, v1 - v0);
    if (!len) return;
    const quad = [space(u0, v0), space(u1, v1), space(u1, v1, depth), space(u0, v0, depth)];
    const n = turn((v1 - v0) / len, -(u1 - u0) / len, 0), m = [0, 1, 2].map((k) => quad.reduce((sum, q) => sum + q[k], 0) / 4);
    if (-n[0] * m[0] - n[1] * m[1] + n[2] * (-P - m[2]) <= 0) return; // грань від нас
    const lit = Math.max(0, (n[0] * light[0] + n[1] * light[1] + n[2] * light[2]) / ll), k = 0.62 + 0.38 * lit;
    sides.push({ z: m[2], pts: quad.map(screen), fill: `rgb(${[236, 226, 206].map((ch) => Math.round(ch * k)).join(",")})` });
  });
  for (const side of sides.sort((p, q) => q.z - p.z)) {
    ctx.beginPath(); for (const [x, y] of side.pts) ctx.lineTo(x, y); ctx.closePath();
    ctx.fillStyle = ctx.strokeStyle = side.fill; ctx.lineWidth = 1; ctx.fill(); ctx.stroke();
  }

  // Лице окремим шаром, щоб відблиск ліг лише на квиток.
  const face = sheet(ctx.canvas.width, ctx.canvas.height), f = face.getContext("2d"), N = 48;
  const cols = Math.ceil(tex.width / N), rows = Math.ceil(tex.height / N), grid = [];
  for (let j = 0; j <= rows; j++) {
    for (let i = 0; i <= cols; i++) { const u = Math.min(i * N, tex.width), v = Math.min(j * N, tex.height); grid.push([u, v, ...screen(space(u, v))]); }
  }
  const at = (i, j) => grid[j * (cols + 1) + i];
  for (let j = 0; j < rows; j++) {
    for (let i = 0; i < cols; i++) {
      textureTriangle(f, tex, at(i, j), at(i + 1, j), at(i + 1, j + 1));
      textureTriangle(f, tex, at(i, j), at(i + 1, j + 1), at(i, j + 1));
    }
  }
  const sheen = f.createLinearGradient(b.x0, b.y0, b.x1, b.y1);
  sheen.addColorStop(0, "rgba(255,255,255,.16)"); sheen.addColorStop(0.45, "rgba(255,255,255,0)"); sheen.addColorStop(1, "rgba(10,8,6,.14)");
  f.globalCompositeOperation = "source-atop";
  f.fillStyle = sheen; f.fillRect(0, 0, face.width, face.height);
  ctx.drawImage(face, 0, 0);
}

export async function storyImage(event) {
  const W = 1080, H = 1920, side = 80, ctaY = 1540;
  const genre = CATEGORY_COLORS[event.category] ? event.category : null;
  const base = CATEGORY_COLORS[genre] ?? "#6B675E", color = stubColor(base);
  const { date, partner } = announceFacts(event);
  const weekday = new Intl.DateTimeFormat("uk-UA", { weekday: "long", timeZone: event.time_zone || TZ }).format(new Date(event.starts_at)).toUpperCase();
  const day = date.split(", ").at(-1).toUpperCase();
  await Promise.all([`800 100px ${XCOND}`, `700 36px ${COND}`, `800 64px ${COND}`].map((f) => document.fonts.load(f)));
  const poster = event.image_url ? await loadImage(event.image_url).catch(() => null) : null;
  const canvas = sheet(W, H), ctx = canvas.getContext("2d"), measure = (s) => ctx.measureText(s).width;

  // Тло: колір жанру, по ньому навскіс назва жанру тон у тон, рядок за рядком, ширше за кадр — як плакат-підсумок.
  ctx.fillStyle = base; ctx.fillRect(0, 0, W, H);
  const word = `${(CATEGORIES[genre] ?? "Подія").toUpperCase()} · `;
  ctx.save();
  ctx.translate(W / 2, H / 2); ctx.rotate((-12 * Math.PI) / 180);
  ctx.font = `800 230px ${XCOND}`; ctx.fillStyle = "rgba(10,8,6,.13)";
  const ww = measure(word), run = word.repeat(Math.ceil(3200 / ww) + 1);
  for (let i = -6; i <= 6; i++) ctx.fillText(run, -1600 - (i & 1) * (ww / 2), i * 220);
  ctx.restore();

  // Шапка і день тижня на весь екран — найбільші слова кадру.
  ctx.fillStyle = PAPER.ticket; ctx.font = `800 34px ${COND}`;
  spaced(ctx, "ПОРЯД", side, 240, 10);
  if (event.city) spaced(ctx, event.city.toUpperCase(), W - side, 240, 10, "right");
  const fit = (text, from) => { let s = from; for (; s > 80; s -= 4) { ctx.font = `800 ${s}px ${XCOND}`; if (measure(text) <= W - 2 * side) break; } return s; };
  const s1 = fit(weekday, 270);
  let y = 270 + s1 * 0.8;
  ctx.fillText(weekday, side, y);
  const s2 = fit(day, 150);
  y += 16 + s2 * 0.8;
  ctx.fillStyle = PAPER.ink; ctx.fillText(day, side, y);

  // Квиток у 3D — між днем тижня і закликом унизу.
  const top = y + 60, bottom = ctaY - 80;
  card3d(ctx, storyTicket(event, poster, color), { cx: W / 2, cy: (top + bottom) / 2, w: W - 2 * side, h: bottom - top });

  // Унизу: заклик і порожній квиток пунктиром — місце для наліпки з посиланням.
  ctx.fillStyle = PAPER.ticket; ctx.font = `800 40px ${COND}`;
  spaced(ctx, partner ? "ДЕТАЛІ ЗА ПОСИЛАННЯМ" : "ЗАПИС ЗА ПОСИЛАННЯМ", W / 2, ctaY, 5, "center");
  const slotW = 560, slotH = 140, slotY = ctaY + 34;
  ctx.save();
  ctx.setLineDash([16, 12]); ctx.lineWidth = 4; ctx.strokeStyle = "rgba(255,253,248,.75)";
  ticketPath(ctx, (W - slotW) / 2, slotY, slotW, slotH, 24, slotY + slotH / 2, 14);
  ctx.stroke();
  ctx.restore();
  ctx.fillStyle = "rgba(255,253,248,.85)"; ctx.font = `700 30px ${COND}`; ctx.textBaseline = "middle";
  spaced(ctx, "ВАШЕ МІСЦЕ", W / 2, slotY + slotH / 2 + 2, 6, "center");
  return new Promise((resolve) => canvas.toBlob(resolve, "image/png"));
}

function prepareStory(event) {
  story = { id: event.id, promise: storyImage(event).catch(() => null) };
}

async function shareStory() {
  const event = current;
  if (!event) return;
  const url = `https://poriad.app/e/${event.id}`;
  const copied = copyText(url); // одразу, поки тап «свіжий»
  if (story?.id !== event.id) prepareStory(event);
  const blob = await story.promise;
  if (!blob) { story = null; return ui.toast("Не вдалося зробити картинку. Спробуйте ще раз."); }
  const file = new File([blob], `poriad-anons-${event.id.slice(0, 8)}.png`, { type: "image/png" });
  let shared = false;
  if (navigator.canShare?.({ files: [file] })) {
    try { await navigator.share({ files: [file] }); shared = true; } catch (e) { if (e.name === "AbortError") return; }
  }
  if (!shared) download(file);
  // Тост зникає, поки людина в Instagram, тож підказка лишається і під кнопками.
  $("[data-event-note]").textContent = (await copied)
    ? "Посилання на подію вже в буфері: у сторіз додайте наліпку «Посилання» і вставте його."
    : `У сторіз додайте наліпку «Посилання» з адресою ${url}`;
}

// ---- «Карусель для Instagram»: три слайди 1080×1350 для стрічки. Один довгий квиток тягнеться через усі три слайди,
// як стрічка: лице (фото, назва, «Збирає …») на першому, корінець (жанр, день, година, місце, ціна) на другому, зворот
// кольору жанру (як записатися й «Посилання — у біо», бо в дописі стрічки посилання не клікабельне) на третьому. Згин
// стоїть рівно на першому шві, лінія відриву — на другому, тож при гортанні квиток не рветься. Папір злегка вигнутий
// хвилею: canvas 2D перспективи не вміє, тож квиток малюємо вертикальними смужками, кожна зі своїм масштабом (`wave`).
export const SLIDE = { w: 1080, h: 1350, count: 3 };
export const STRIP = { w: 3000, h: 1000, fold: 960, tear: 2040, x: 120, cy: 700 };
const NIGHT = "#14110D";
let carousel = null; // { id, promise } — JPEG-слайди поточної події чи null, якщо не вийшло

/** Смужка `u` пласкої стрічки на полотні: x, центр по висоті, масштаб і світло (хвиля — підйом до глядача й назад). */
export function wave(u) {
  const phase = 2 * Math.PI * ((u / STRIP.w) * 1.15 + 0.1), z = 110 * Math.sin(phase);
  return { x: STRIP.x + u, cy: STRIP.cy - z * 0.25, k: (2200 / (2200 + z)) * 0.98, light: Math.cos(phase) * 0.07 };
}

const sheet = (w, h) => Object.assign(document.createElement("canvas"), { width: w, height: h });

/** Квиток лежачи: лінія відриву вертикальна (`tear` — x), півкруглі вирізи зверху й знизу. */
function ticketPathFlat(ctx, x, y, w, h, r, tear, notch) {
  ctx.beginPath();
  ctx.moveTo(x + r, y);
  ctx.lineTo(tear - notch, y);
  ctx.arc(tear, y, notch, Math.PI, 0, true);
  ctx.arcTo(x + w, y, x + w, y + r, r);
  ctx.arcTo(x + w, y + h, x + w - r, y + h, r);
  ctx.lineTo(tear + notch, y + h);
  ctx.arc(tear, y + h, notch, 0, Math.PI, true);
  ctx.arcTo(x, y + h, x, y + h - r, r);
  ctx.arcTo(x, y, x + r, y, r);
  ctx.closePath();
}

/** Перфорація — справжні дірки (прозорі), щоб крізь них було видно тло. */
function punch(ctx, points) {
  ctx.save();
  ctx.globalCompositeOperation = "destination-out";
  for (const [px, py] of points) { ctx.beginPath(); ctx.arc(px, py, 5.5, 0, Math.PI * 2); ctx.fill(); }
  ctx.restore();
}

function stamp(ctx, cx, cy) {
  ctx.save();
  ctx.translate(cx, cy); ctx.rotate((-8 * Math.PI) / 180);
  ctx.font = `800 40px ${COND}`;
  const label = "ЗАПИС ВІДКРИТО", sw = [...label].reduce((s, c) => s + ctx.measureText(c).width, 0) + 4 * (label.length - 1) + 52;
  ctx.beginPath(); ctx.roundRect(-sw / 2, -40, sw, 80, 14);
  ctx.fillStyle = "rgba(255,253,248,.95)"; ctx.fill();
  ctx.lineWidth = 5; ctx.strokeStyle = PAPER.stamp; ctx.stroke();
  ctx.fillStyle = PAPER.stamp; ctx.textBaseline = "middle";
  spaced(ctx, label, 0, 3, 4, "center");
  ctx.restore();
}

/** Пласка стрічка: лице | корінець | зворот кольору жанру. */
function strip(event, poster, color) {
  const { w, h, fold, tear } = STRIP, pad = 70, r = 60, notch = 36;
  const tex = sheet(w, h), ctx = tex.getContext("2d"), measure = (s) => ctx.measureText(s).width;
  const genre = CATEGORY_COLORS[event.category] ? event.category : null;
  const { date, time, place, cost, partner } = announceFacts(event);
  const price = Number(event.price_min) > 0 ? priceText(event.price_min) : null;
  const host = event.organizer_name?.trim() || null;
  const inner = fold - 2 * pad;
  // Без фото назва займає лице між плашкою зі штампом і «Збирає …»: найбільший кегль, що влазить і вшир, і ввис.
  const free = h - 170 - (host ? 150 : pad);
  let title = fitTitle(ctx, displayTitle(event.title), inner, poster ? 112 : 150, poster ? (host ? 3 : 4) : (host ? 5 : 6));
  while (!poster && title.size > 60 && title.lines.length * title.size > free - 20) {
    title = fitTitle(ctx, displayTitle(event.title), inner, title.size - 6, host ? 5 : 6);
  }
  const lineH = Math.round(title.size * 1.0);
  // Коротка назва — більше фото: лице завжди заповнене.
  const posterH = poster ? Math.max(420, Math.min(620, h - 2 * pad - title.lines.length * lineH - (host ? 90 : 0))) : 0;

  ticketPathFlat(ctx, 0, 0, w, h, r, tear, notch);
  ctx.fillStyle = PAPER.ticket; ctx.fill();
  ctx.save();
  ctx.clip();
  if (poster) {
    const k = Math.max(fold / poster.width, posterH / poster.height), sw = fold / k, sh = posterH / k;
    ctx.drawImage(poster, (poster.width - sw) / 2, (poster.height - sh) / 2, sw, sh, 0, 0, fold, posterH);
  }
  ctx.fillStyle = color; ctx.fillRect(tear, 0, w - tear, h);
  ctx.restore();
  const holes = [];
  for (let py = notch + 30; py <= h - notch - 30; py += 25) holes.push([tear, py]);
  punch(ctx, holes);

  // Лице: ціна — чорнильна плашка в куті, штамп праворуч, назва найбільшим кеглем, «Збирає …» внизу.
  if (price) {
    ctx.font = `800 48px ${COND}`;
    ctx.beginPath(); ctx.roundRect(50, 50, measure(price) + 48, 76, 16); ctx.fillStyle = PAPER.ink; ctx.fill();
    ctx.fillStyle = PAPER.ticket; ctx.textBaseline = "middle"; ctx.fillText(price, 74, 90);
    ctx.textBaseline = "alphabetic";
  }
  if (!partner) stamp(ctx, fold - 250, 88);
  let y = poster ? posterH + pad - 10 : 170 + Math.max(0, (free - title.lines.length * lineH) / 2);
  ctx.fillStyle = PAPER.ink; ctx.font = `800 ${title.size}px ${COND}`;
  for (const line of title.lines) { y += lineH; ctx.fillText(line, pad, y - lineH * 0.18); }
  if (host) {
    const hy = h - pad - 26;
    ctx.beginPath(); ctx.arc(pad + 26, hy, 26, 0, Math.PI * 2); ctx.fillStyle = color; ctx.fill();
    ctx.fillStyle = "#FFFFFF"; ctx.font = `800 30px ${COND}`; ctx.textAlign = "center";
    ctx.fillText([...host][0].toUpperCase(), pad + 26, hy + 11);
    ctx.textAlign = "left"; ctx.fillStyle = PAPER.ink2; ctx.font = `400 36px ${SANS}`;
    ctx.fillText(wrapLines(`Збирає ${host}`, inner - 70, measure, 1)[0], pad + 70, hy + 12);
  }

  // Корінець: жанр, день, година на всю ширину, знизу місце й ціна.
  const sx = fold + 90, sw = tear - fold - 180;
  ctx.fillStyle = color; ctx.font = `800 38px ${COND}`;
  spaced(ctx, wrapLines((CATEGORIES[genre] ?? "Подія").toUpperCase(), sw, measure, 1)[0], sx, 140, 6);
  ctx.fillStyle = PAPER.ink; ctx.font = `700 92px ${COND}`;
  const days = wrapLines(date.toUpperCase(), sw, measure, 2);
  days.forEach((line, i) => ctx.fillText(line, sx, 246 + i * 94));
  let size = 470;
  for (; size > 200; size -= 10) { ctx.font = `800 ${size}px ${XCOND}`; if (measure(time) <= sw + 16) break; }
  ctx.fillStyle = color;
  ctx.fillText(time, sx - 10, 246 + (days.length - 1) * 94 + 20 + size * 0.88);
  let by = h - 96;
  if (cost) {
    ctx.fillStyle = PAPER.ink; ctx.font = `800 48px ${COND}`;
    ctx.fillText(wrapLines(cost, sw, measure, 1)[0], sx, by);
    by -= 72;
  }
  ctx.fillStyle = PAPER.ink2; ctx.font = `400 42px ${SANS}`;
  wrapLines(place, sw, measure, 2).reverse().forEach((line, i) => ctx.fillText(line, sx, by - i * 54));

  // Зворот: як потрапити, порожній квиток пунктиром «Посилання — у біо», знизу «Поряд».
  const bx = tear + 90, bw = w - tear - 170;
  ctx.fillStyle = "rgba(255,255,255,.75)"; ctx.font = `800 38px ${COND}`;
  spaced(ctx, "ЯК ПОТРАПИТИ", bx, 140, 6);
  ctx.fillStyle = "#FFFFFF"; ctx.font = `800 120px ${COND}`;
  const how = wrapLines(partner ? "Деталі за посиланням" : "Запис за посиланням", bw, measure, 2);
  how.forEach((line, i) => ctx.fillText(line, bx, 280 + i * 122));
  const slotY = 280 + (how.length - 1) * 122 + 90, slotH = 170;
  ctx.save();
  ctx.setLineDash([18, 12]); ctx.lineWidth = 4; ctx.strokeStyle = "rgba(255,255,255,.7)";
  ticketPath(ctx, bx, slotY, bw, slotH, 26, slotY + slotH / 2, 16);
  ctx.stroke();
  ctx.restore();
  ctx.fillStyle = "#FFFFFF"; ctx.font = `800 44px ${COND}`; ctx.textBaseline = "middle";
  spaced(ctx, "ПОСИЛАННЯ — У БІО", bx + bw / 2, slotY + slotH / 2 + 2, 5, "center");
  ctx.textBaseline = "alphabetic";
  ctx.font = `800 56px ${COND}`;
  spaced(ctx, "ПОРЯД", bx, h - 80, 16);
  return tex;
}

/** Стрічку — на полотно хвилею: смужки по 2 px зі своїм масштабом, світло хвилі одним градієнтом, тінь під усім квитком. */
function drawWave(ctx, tex) {
  const layer = sheet(ctx.canvas.width, ctx.canvas.height), l = layer.getContext("2d"), step = 2;
  for (let u = 0; u < tex.width; u += step) {
    const a = wave(u), b = wave(Math.min(u + step, tex.width)), hh = tex.height * (a.k + b.k) / 2;
    l.drawImage(tex, u, 0, Math.min(step, tex.width - u), tex.height, a.x, a.cy - hh / 2, b.x - a.x + 0.7, hh);
  }
  const light = l.createLinearGradient(wave(0).x, 0, wave(tex.width).x, 0);
  for (let i = 0; i <= 30; i++) {
    const v = wave((tex.width * i) / 30).light;
    light.addColorStop(i / 30, v > 0 ? `rgba(255,255,255,${v.toFixed(3)})` : `rgba(10,8,6,${(-v).toFixed(3)})`);
  }
  l.globalCompositeOperation = "source-atop";
  l.fillStyle = light; l.fillRect(0, 0, layer.width, layer.height);
  ctx.save();
  ctx.shadowColor = "rgba(0,0,0,.6)"; ctx.shadowBlur = 90; ctx.shadowOffsetY = 50;
  ctx.drawImage(layer, 0, 0);
  ctx.restore();
}

/** Три JPEG-слайди каруселі (Blob 1080×1350) для події. */
export async function carouselSlides(event) {
  const genre = CATEGORY_COLORS[event.category] ? event.category : null;
  const color = stubColor(CATEGORY_COLORS[genre] ?? "#6B675E");
  await Promise.all([`800 100px ${XCOND}`, `700 36px ${COND}`, `800 64px ${COND}`].map((f) => document.fonts.load(f)));
  const poster = event.image_url ? await loadImage(event.image_url).catch(() => null) : null;
  const wide = sheet(SLIDE.w * SLIDE.count, SLIDE.h), ctx = wide.getContext("2d");
  // Ніч і світло жанру з-за квитка — на кожному слайді своє, тож слайди різні, а стрічка одна.
  ctx.fillStyle = NIGHT;
  ctx.fillRect(0, 0, wide.width, wide.height);
  ctx.globalAlpha = 0.8;
  for (const gx of [700, 1700, 2700]) {
    const glow = ctx.createRadialGradient(gx, 760, 0, gx, 760, 950);
    glow.addColorStop(0, CATEGORY_COLORS[genre] ?? "#6B675E"); glow.addColorStop(1, "rgba(20,17,13,0)");
    ctx.fillStyle = glow; ctx.fillRect(0, 0, wide.width, wide.height);
  }
  ctx.globalAlpha = 1;
  drawWave(ctx, strip(event, poster, color));
  ctx.fillStyle = "rgba(255,255,255,.55)"; ctx.font = `800 30px ${COND}`;
  spaced(ctx, "ПОРЯД", 90, 110, 8);
  spaced(ctx, "ГОРТАЙТЕ →", SLIDE.w - 80, SLIDE.h - 70, 6, "right");

  return Promise.all(Array.from({ length: SLIDE.count }, (_, i) => {
    const slide = sheet(SLIDE.w, SLIDE.h);
    slide.getContext("2d").drawImage(wide, i * SLIDE.w, 0, SLIDE.w, SLIDE.h, 0, 0, SLIDE.w, SLIDE.h);
    return new Promise((resolve) => slide.toBlob(resolve, "image/jpeg", 0.92));
  }));
}

function prepareCarousel(event) {
  const name = (i) => `poriad-karusel-${event.id.slice(0, 8)}-${i + 1}.jpg`;
  carousel = { id: event.id, promise: carouselSlides(event)
    .then((blobs) => (blobs.every(Boolean) ? blobs.map((blob, i) => new File([blob], name(i), { type: "image/jpeg" })) : null))
    .catch(() => null) };
}

function download(file) {
  const link = Object.assign(document.createElement("a"), { href: URL.createObjectURL(file), download: file.name });
  document.body.append(link); link.click(); link.remove();
  setTimeout(() => URL.revokeObjectURL(link.href), 10_000);
}

/** Перегляд: ті самі три слайди гортанням, як у стрічці Instagram; ділитися — уже звідти. */
async function openCarousel() {
  const event = current;
  if (!event) return;
  if (carousel?.id !== event.id) prepareCarousel(event);
  const files = await carousel.promise;
  if (!files) { carousel = null; return ui.toast("Не вдалося зробити карусель. Спробуйте ще раз."); }
  const box = $("[data-slides]");
  box.replaceChildren(...files.map((file, i) => Object.assign(new Image(), { src: URL.createObjectURL(file), alt: `Слайд ${i + 1} з ${files.length}` })));
  box.scrollLeft = 0;
  $("[data-carousel-share]").hidden = !navigator.canShare?.({ files });
  $("[data-carousel-view]").showModal();
}

async function shareCarousel(share) {
  const event = current;
  if (!event || carousel?.id !== event.id) return;
  const copied = copyText(threadsPost(event)); // одразу, поки тап «свіжий»: підпис до допису з посиланням текстом
  const files = await carousel.promise; // уже готові: перегляд відкривається лише з ними
  let shared = false;
  if (share) {
    try { await navigator.share({ files }); shared = true; } catch (e) { if (e.name === "AbortError") return; }
  }
  // Кілька завантажень поспіль браузер може спитати дозволу, тож з паузою.
  if (!shared) files.forEach((file, i) => setTimeout(() => download(file), i * 400));
  $("[data-carousel-view]").close();
  $("[data-event-note]").textContent = (await copied)
    ? "Підпис до допису вже в буфері: вставте його в Instagram. Посилання на подію поставте в біо, бо в дописі воно не клікабельне."
    : `Посилання на подію поставте в біо, бо в дописі воно не клікабельне: https://poriad.app/e/${event.id}`;
}

/** Кнопка з `data-repeat-id` — копія тієї події в редакторі. */
async function againClick(event) {
  const again = event.target.closest("[data-repeat-id]");
  if (!again || again.disabled) return;
  again.disabled = true;
  const e = await ownEvent(again.dataset.repeatId).catch(() => null);
  again.disabled = false;
  if (e) await repeatEvent(e); else ui.toast("Не вдалося відкрити подію. Спробуйте ще раз");
}

function setupHome() {
  $("[data-view=list]").addEventListener("click", againClick);
  $("[data-view=list]").addEventListener("click", async (event) => {
    const all = event.target.closest("[data-all]"), step = event.target.closest("[data-cal-step]"), day = event.target.closest("[data-cal-date]"), run = event.target.closest("[data-do]");
    if (all) all.previousElementSibling.classList.add("all");
    if (step) { const [y, m] = cal.month.split("-").map(Number); cal.month = new Date(Date.UTC(y, m - 1 + Number(step.dataset.calStep), 1)).toISOString().slice(0, 7); paintCalendar(); }
    if (event.target.closest("[data-cal-all]")) { cal.short = !cal.short; paintCalendar(); }
    if (day) {
      const list = $("[data-cal-day]");
      list.innerHTML = own.filter((e) => e.status !== "cancelled" && local(e.starts_at, e.time_zone || TZ).date === day.dataset.calDate).map((e) => row(e)).join("");
      list.hidden = false;
      meters(list);
      list.querySelector("a").focus();
    }
    if (!run || run.disabled) return;
    const { id, action } = todo[run.dataset.do];
    if (action.copy) return void copyOr(action.copy, "Запрошення скопійовано");
    run.disabled = true;
    // По одній: місць могло поменшати, і про кожну відмову бази треба знати. Далі перечитуємо, що справді вийшло.
    try {
      for (const user of action.approve) await rpc("approve_member", { p_event_id: id, p_user_id: user });
      ui.toast(action.approve.length > 1 ? "Усіх прийнято" : "Прийнято");
    } catch (e) {
      ui.toast(errorText(e));
    }
    await loadHome().catch((e) => ui.toast(errorText(e)));
  });
}

function setupEvent() {
  $("[data-requests]").addEventListener("click", async (event) => {
    const button = event.target.closest("[data-approve], [data-decline]");
    if (!button || button.disabled) return;
    const name = button.closest("li").dataset.name;
    if ("decline" in button.dataset && !confirm(declineQuestion(name, current.pay_online))) return;
    button.disabled = true;
    try {
      await decide(button.dataset.approve ?? button.dataset.decline, "approve" in button.dataset);
    } catch (e) {
      button.disabled = false;
      ui.toast(errorText(e));
    }
  });
  // Менше поза «Поряд» — звільнене місце сервер віддає першому в черзі, тож таблицю перечитуємо.
  $("[data-offline]").addEventListener("click", async (click) => {
    const button = click.target.closest("[data-offline-step]");
    if (!button || button.disabled) return;
    const event = current;
    for (const b of $$("[data-offline-step]")) b.disabled = true;
    try {
      event.offline_taken = await rpc("set_offline_taken", { p_event_id: event.id, p_count: (Number(event.offline_taken) || 0) + Number(button.dataset.offlineStep) });
      if (current === event) await loadPeople(event);
    } catch (e) {
      ui.toast(errorText(e));
      if (current === event) paintTaken(event);
    }
  });
  $("[data-copy]").addEventListener("click", async () => {
    const text = rosterText(roster);
    if (await copyText(text)) ui.toast("Список скопійовано"); else prompt("Список учасників", text);
  });
  $("[data-threads]").addEventListener("click", () => shareAnnouncement(current));
  $("[data-story]").addEventListener("click", shareStory);
  $("[data-carousel]").addEventListener("click", openCarousel);
  $("[data-carousel-share]").addEventListener("click", () => shareCarousel(true));
  $("[data-carousel-download]").addEventListener("click", () => shareCarousel(false));
  $("[data-carousel-close]").addEventListener("click", () => $("[data-carousel-view]").close());
  $("[data-carousel-view]").addEventListener("close", () => {
    for (const img of $$("[data-slides] img")) URL.revokeObjectURL(img.src);
    $("[data-slides]").replaceChildren();
  });
  // Мишею вбік не погортаєш, тож клік — наступний слайд, з останнього — на перший.
  $("[data-slides]").addEventListener("click", ({ currentTarget: box }) => {
    const next = box.scrollLeft + box.clientWidth;
    box.scrollTo({ left: next >= box.scrollWidth - 1 ? 0 : next, behavior: matchMedia("(prefers-reduced-motion: reduce)").matches ? "auto" : "smooth" });
  });
  $("[data-done-share]").addEventListener("click", () => shareAnnouncement(current));
  $("[data-done-copy]").addEventListener("click", () => copyOr(inviteText(current), "Повідомлення скопійовано"));
  $("[data-copy-link]").addEventListener("click", () => copyOr(linkOf(current), "Посилання скопійовано"));
  for (const button of $$("[data-repeat]")) button.addEventListener("click", () => { if (current) repeatEvent(current); });
  document.addEventListener("click", (event) => { const menu = $("[data-menu]"); if (menu.open && !event.target.closest("[data-menu] summary")) menu.open = false; });
  $("[data-gather-confirm]").addEventListener("click", async (event) => {
    const button = event.currentTarget;
    if (button.disabled || !confirm("Провести подію, навіть якщо людей менше за мінімум? Учасники отримають сповіщення, що подія відбудеться.")) return;
    button.disabled = true;
    try {
      await rpc("confirm_gathering", { p_event_id: current.id });
      ui.toast("Подія відбудеться");
      await showEvent(current.id);
    } catch (e) {
      ui.toast(errorText(e));
    } finally {
      button.disabled = false;
    }
  });
  $("[data-cancel]").addEventListener("click", async () => {
    if (!confirm("Скасувати подію? Учасники отримають сповіщення, а повернути подію не вийде.")) return;
    try {
      await rpc("cancel_event", { p_event_id: current.id });
      ui.toast("Подію скасовано");
      await showEvent(current.id);
    } catch (e) {
      ui.toast(errorText(e));
    }
  });
  // Ця й наступні — по одній, тим самим cancel_event: збій посеред каже, скільки вже скасовано, а рядок серії — які.
  $("[data-cancel-series]").addEventListener("click", async (event) => {
    const button = event.currentTarget, rest = seriesAfter(seriesList, current.id);
    if (button.disabled || !confirm(cancelSeriesQuestion(rest.length))) return;
    button.disabled = true;
    const done = { made: 0, count: rest.length + 1 };
    try {
      for (const e of [current, ...rest]) { await rpc("cancel_event", { p_event_id: e.id }); done.made++; }
    } catch (e) {
      done.error = errorText(e);
    }
    button.disabled = false;
    ui.toast(seriesResult(done, true));
    await showEvent(current.id);
  });
}

// ---- Анімації «Корінця» (1.6): lottie_light — SVG без виразів, тож суворій CSP не потрібен unsafe-eval. Тема — як у
// tokens.css: data-theme на <html>, інакше системна; «Зменшити рух» — стоп-кадр.

const isDark = () => {
  const theme = document.documentElement.dataset.theme;
  return theme === "dark" || (theme !== "light" && matchMedia("(prefers-color-scheme: dark)").matches);
};
let lottieLoading;
const loadLottie = () => lottieLoading ??= new Promise((resolve, reject) => {
  const js = Object.assign(document.createElement("script"), { src: "vendor/lottie-web@5.13.0/lottie_light.min.js" });
  js.addEventListener("load", () => resolve(window.lottie));
  js.addEventListener("error", () => { lottieLoading = null; reject(new Error("lottie")); });
  document.head.append(js);
});
const playing = new Map(); // контейнер → анімація: нова в тому самому місці прибирає стару
// Контейнер → останній виклик animate(). Плеєр і JSON вантажаться довше, ніж публікація без файлів: stop() чи новий
// виклик за цей час скасовує запізнілий, інакше петля стартувала б у вже закритій накладці.
const wanted = new Map();
const stop = (container) => { wanted.delete(container); playing.get(container)?.destroy(); playing.delete(container); };

/** Квиток друкується петлею, поки подія публікується; без руху — стоп-кадр. Збій — без анімації. */
async function animate(container, category) {
  stop(container);
  const call = {};
  wanted.set(container, call);
  const still = matchMedia("(prefers-reduced-motion: reduce)").matches;
  try {
    const [lottie, data] = await Promise.all([loadLottie(), fetch(`vendor/lottie/publishing${isDark() ? "_dark" : ""}.json?v=18`).then((r) => r.json())]);
    if (wanted.get(container) !== call) return;
    const stub = getComputedStyle(document.documentElement).getPropertyValue(`--cat-${category}-stub`).trim();
    const animation = lottie.loadAnimation({ container, renderer: "svg", loop: true, autoplay: !still, animationData: recolorStub(data, stub) });
    if (still) animation.addEventListener("DOMLoaded", () => animation.goToAndStop(0, true));
    playing.set(container, animation);
  } catch (e) {
    console.warn("lottie", e.message);
  }
}

// ---- «Подію створено» (1.6): лише одразу після публікації; перезавантаження веде на сторінку події.

async function showDone(id) {
  const fresh = published?.id === id && !published.edited ? published : null;
  published = null;
  if (!fresh || !(await signedIn())) {
    history.replaceState(history.state, "", `#/e/${id}`);
    return showEvent(id);
  }
  view("done");
  const event = await ownEvent(id);
  if (!event) return void (location.hash = `#/e/${id}`);
  current = event;
  $("[data-done-ticket]").innerHTML = doneTicket(event);
  $("[data-done-note]").textContent = [
    fresh.failed ? `Не вдалося додати ${fresh.failed} ${fresh.failed === 1 ? "файл" : fresh.failed < 5 ? "файли" : "файлів"}. Спробуйте ще раз у редагуванні.` : "",
    seriesNote(fresh.series),
  ].filter(Boolean).join(" ");
  $("[data-done-message]").textContent = inviteText(event);
  $("[data-done-telegram]").href = telegramHref(event);
  $("[data-done-share]").hidden = $("[data-done-share-hint]").hidden = Boolean(event.link_only);
  $("[data-done-ics]").href = `/e/${event.id}.ics`;
  $("[data-done-ready]").href = `#/e/${event.id}`;
}

/**
 * Квиток щойно створеної події — такий, яким його побачать люди (design-wow-1.5): обкладинка, назва, місце й корінець
 * жанру з часом. Друкується під штампом С1 (web.css, print-out); тап — сторінка події в новій вкладці.
 */
function doneTicket(e) {
  const cover = httpsOrNull(e.image_url);
  return `<a class="ticket v kab-ticket g-${esc(e.category)}" href="/e/${esc(e.id)}" target="_blank" rel="noopener">
    ${cover ? `<img src="${esc(cover)}" alt="">` : ""}<span class="face"><b>${esc(displayTitle(e.title))}</b><small>${esc([e.address, e.city].filter(Boolean).join(", "))}</small></span>
    ${ui.stubPrint(e, { row: true })}</a>`;
}

// ---- Редактор: одна сторінка, чернетка в localStorage, файли — в IndexedDB (localStorage не тримає Blob, а вхід
// через Google перезавантажує сторінку).

let editing = null; // подія, яку редагуємо; null — нова
let editSeries = []; // `series_events` події, яку редагуємо: окремо від екрана «Подія», щоб запізніла відповідь одного не підмінила іншому
// Оплата онлайн за вимикачем на сервері (`pay_online_enabled`, 20261125160000): вимкнено — «Як платять» не показуємо.
let payOnlineOn = true;
// Що можна цьому організатору з оплатою онлайн (`my_pay_online_limits`): межі рівня, згода, наступний рівень. null —
// ще не питали, undefined — питаємо.
let payLimits = null;
let media = []; // [{ key, kind, url?, poster?, blob?, posterBlob?, copied? }]
let place = { lat: null, lon: null, placed: false };
let minutes = 120; // тривалість, яку тримають чипи й зсув початку
let original = ""; // адреси медіа події до правки: незмінний список шлемо як p_media null
let repeatFiles = null; // медіа «Повторити» — одразу в редактор, не чекаючи IndexedDB
let mine = []; // свої заклади (`ownPlaces`) для чипів «Ваш заклад» у секції «Місце»
let map, marker;
let lineup = []; // склад події в редакторі: [{ id?, name, own? }]; own — свій артист, його ставить сервер
const NO_LINEUP = JSON.stringify(lineupParams([]));
let lineupWas = NO_LINEUP; // склад, з яким подію відкрили: незмінений не шлемо
const NO_PROMO = promoKey({});
let promoWas = NO_PROMO; // промокод, з яким подію відкрили

function paintLineup() {
  $("[data-lineup]").innerHTML = lineup.map((a, i) => `<li class="chip">${esc(a.name)}${a.own ? "<small>ваш артист</small>"
    : `<button type="button" data-lineup-remove="${i}" aria-label="Прибрати ${esc(a.name)}">×</button>`}</li>`).join("");
  $("[data-lineup-input]").disabled = lineup.length >= LINEUP_MAX;
}
/** «Повторювати щотижня» — лише для нової події; під перемикачем — скільки подій і на які дати. */
function repeatView() {
  const f = form(), on = f.repeat.checked && !editing;
  $("[data-repeat-box]").hidden = Boolean(editing);
  $("[data-repeat-count]").hidden = !on;
  const dates = on && f.startDate.value ? seriesDates({ startDate: f.startDate.value, endDate: f.endDate.value || f.startDate.value }, f.repeatCount.value) : [];
  const hint = $("[data-repeat-dates]");
  hint.hidden = !dates.length;
  hint.textContent = dates.length ? `Ще дати: ${dates.map((x) => `${x.startDate.slice(8)}.${x.startDate.slice(5, 7)}`).join(", ")}` : "";
}

const form = () => $("[data-form]");
const FIELDS = ["title", "description", "address", "startDate", "startTime", "endDate", "endTime", "capacity", "minAge", "maxAge", "contact", "price", "ticket", "repeatCount",
  "promoCode", "promoNote", "promoUntil", "gatherMin", "gatherDate", "gatherTime"];
/** Порожня нова подія — з налаштувань «Нові події» в акаунті, якщо вони є. */
const blank = () => {
  const d = editorDefaults(me?.user_metadata);
  return { title: "", description: "", category: null, city: d.city ?? (ui?.savedCity.get() || CITIES[0].name), address: "", lat: null, lon: null, placed: false,
    startDate: "", startTime: "", endDate: "", endTime: "", capacity: 10, minAge: 18, maxAge: "", approval: d.approval ?? false, contact: d.contact ?? "", price: "",
    payOnline: false, prepay: false, paid: false, refund: "", payTerms: false, id: null, how: "signup", ticket: "",
    lineup: [], repeat: false, repeatCount: 4, gather: false, gatherMin: "", gatherDate: "", gatherTime: "" };
};

function readDraft() { try { return JSON.parse(localStorage.getItem(DRAFT)); } catch { return null; } }

function mediaStore(value) {
  return new Promise((resolve) => {
    let db;
    try { db = indexedDB.open(FILES, 1); } catch { return resolve(null); }
    db.addEventListener("upgradeneeded", () => db.result.createObjectStore("draft"));
    db.addEventListener("error", () => resolve(null));
    db.addEventListener("success", () => {
      const tx = db.result.transaction("draft", value === undefined ? "readonly" : "readwrite");
      const request = value === undefined ? tx.objectStore("draft").get("media") : tx.objectStore("draft").put(value, "media");
      tx.addEventListener("complete", () => { db.result.close(); resolve(request.result ?? null); });
      tx.addEventListener("error", () => resolve(null));
    });
  });
}
const saveMedia = () => { if (!editing) mediaStore(media.map(({ preview, ...item }) => item)); };

/** Повтор: усі поля, дата +7 днів поки не в майбутньому й поки того дня вже є така сама подія (`own`); нова подія — новий id. */
export function repeatDraft(e, own = []) {
  const d = eventDraft(e), taken = new Set(own.filter((x) => x.status !== "cancelled" && plain(x.title) === plain(e.title)).map((x) => local(x.starts_at, x.time_zone || TZ).date));
  let { start, end } = repeatTimes(instant(d.startDate, d.startTime, d.tz), instant(d.endDate, d.endTime, d.tz), d.tz);
  while (taken.has(start.date)) ({ start, end } = repeatTimes(instant(start.date, start.time, d.tz), instant(end.date, end.time, d.tz), d.tz));
  // Промокод той самий, строк — знову до початку нової дати. Поріг — той самий відступ від нового початку.
  const lead = d.gather && e.gather_by ? Date.parse(e.starts_at) - Date.parse(e.gather_by) : null;
  const gather = lead == null ? {} : gatherWall(local(new Date(Date.parse(instant(start.date, start.time, d.tz)) - lead).toISOString(), d.tz));
  return { ...d, ...gather, startDate: start.date, startTime: start.time, endDate: end.date, endTime: end.time, promoUntil: "" };
}
// ---- Подія з поста (docs/kabinet-2026-12.md). Чого нема в тексті, беремо з минулих подій організатора й підписуємо
// звідки. Дату з минулої події не беремо ніколи, а безкоштовний вхід не вигадуємо: про нього питаємо (`ask`).

const FREE = /безкоштовн|безоплатн|вхід вільний|вільний вхід|донат/iu;
const plain = (text) => String(text ?? "").toLowerCase().replace(/[’'ʼ`´]/g, "");
/** Слова без закінчень: «мафію» і «мафія», «Ланжеронівська» й «Ланжеронівській» — те саме. */
const stems = (text, from, length) => (plain(text).match(/\p{L}+/gu) ?? []).filter((w) => w.length >= from).map((w) => w.slice(0, length));
/** Минула подія, про яку цей пост: у тексті щонайменше половина слів її назви; за рівного збігу — новіша (`past` від новіших). */
export function similarEvent(text, past = []) {
  const words = new Set(stems(text, 4, 4));
  let best = null, top = 0;
  for (const e of past) {
    const own = stems(e.title, 4, 4), score = own.length ? own.filter((w) => words.has(w)).length / own.length : 0;
    if (score >= .5 && score > top) { best = e; top = score; }
  }
  return best;
}
/** Вулиця без типу й закінчення та номер будинку; назва закладу — як є. */
function addressKey(address) {
  const text = plain(address).replace(/(?<!\p{L})(?:вулиц\p{L}*|вул|проспект\p{L}*|просп|площ\p{L}*|пл|провул\p{L}*|пров|бульвар\p{L}*|бульв|на|у|в)(?!\p{L})\.?/gu, " ");
  const house = text.match(/\d+\s?[а-яіїє]?(?![\p{L}\d])/u)?.[0].replace(/\s/g, "");
  return [...stems(text, 3, 5), house].filter(Boolean).join(" ");
}
/** Знайдене геокодером — точка без підтвердження лише тоді, коли збіглись місто, вулиця й будинок. */
export const sureAddress = (found, address, city) => (/\d/.test(address) && found.find((p) => p.city === city && addressKey(p.label) === addressKey(address))) || null;

/**
 * Пост → поля чернетки (`draft`), звідки вони (`from`, по розділах) і про що спитати, хоч поле й заповнене (`ask`).
 * `fields` — відповідь `parse-announcement`, без неї працюють самі правила announce.js; `day` — обраний у календарі.
 */
export function postDraft(text, { city, day = "", past = [], places = [], fields = null, now = new Date() } = {}) {
  const e = parseEvent(text, now), f = fields ?? {}, like = similarEvent(text, past), was = like && eventDraft(like);
  const d = { title: f.title || was?.title || e.title || firstLine(text), description: (f.description || text).slice(0, 5000),
    category: (CATEGORIES[f.category] && f.category) || was?.category || e.category || null };
  const from = { about: !f.title && was ? "опис з поста, назва як минулого разу" : "з поста" }, ask = [];

  const [fd = "", ft = ""] = f.starts_at?.split("T") ?? [], posted = fd || e.date, hour = ft || e.time;
  const date = posted || day, time = hour || (date && was?.startTime) || "";
  if (date) d.startDate = d.endDate = date;
  if (time) d.startTime = time;
  if (date && time) {
    const [ed, et] = f.ends_at?.split("T") ?? [];
    const length = was ? (Date.parse(instant(was.endDate, was.endTime)) - Date.parse(instant(was.startDate, was.startTime))) / 6e4 : 120;
    const end = ed && et ? { date: ed, time: et } : endAfter(date, time, length > 0 ? length : 120);
    d.endDate = end.date; d.endTime = end.time;
    const dayFrom = posted ? "з поста" : "з календаря", timeFrom = hour ? "з поста" : "як минулого разу";
    from.when = dayFrom === timeFrom ? dayFrom : `день ${dayFrom}, година ${timeFrom}`;
  }
  if (e.weekly) d.repeat = true;

  const address = f.place || e.address, key = address && addressKey(address), here = (x) => !e.city || x.city === e.city;
  const venues = places.filter(here), spots = past.filter((x) => x.address && x.latitude != null && here(x));
  const venue = address ? venues.find((p) => [p.address, p.name].some((x) => addressKey(x) === key)) : !like && venues.length === 1 ? venues[0] : null;
  const spot = venue ? null : address ? spots.find((x) => addressKey(x.address) === key) : spots.find((x) => x === like) ?? spots[0];
  if (venue) Object.assign(d, { address: venue.address, city: venue.city, lat: venue.lat, lon: venue.lon, placed: true });
  // Приховану адресу лишаємо прихованою: це може бути чийсь дім.
  else if (spot) Object.assign(d, { address: spot.address, city: spot.city, lat: spot.latitude, lon: spot.longitude, placed: true, addressHidden: Boolean(spot.address_hidden) });
  else Object.assign(d, { address: address ?? "", city: e.city || city, lat: null, lon: null, placed: false });
  if (d.address) from.place = address ? "з поста" : venue ? "ваш заклад" : spot === like ? "як минулого разу" : "де й остання подія";

  const free = FREE.test(text), seats = f.capacity || e.capacity, priced = free || Boolean(e.price);
  if (was) Object.assign(d, { how: was.how, capacity: was.capacity, paid: was.paid, price: was.price, prepay: was.prepay, payOnline: was.payOnline, refund: was.refund,
    approval: was.approval, contact: was.contact, minAge: was.minAge, maxAge: was.maxAge });
  if (free) Object.assign(d, { paid: false, price: "", prepay: false, payOnline: false });
  else if (e.price) Object.assign(d, { paid: true, price: e.price });
  if (seats) d.capacity = seats;
  if (f.min_age) d.minAge = f.min_age;
  if (f.contact_url) d.contact = f.contact_url;
  if ((free && e.price) || (!priced && !was)) ask.push("who");
  const taken = priced && seats;
  from.who = ask.length ? (free ? "у пості й безкоштовно, й ціна: перевірте" : "ціни в пості нема: перевірте")
    : taken ? "з поста" : was ? (priced || seats ? "з поста, решта як минулого разу" : "як минулого разу") : "місць у пості нема, поставили 10";
  return { draft: d, from, ask };
}

/** Рядок розділу в редакторі: значення одним реченням або чого бракує. */
export function partText(d, files = 0, now = Date.now()) {
  const ok = readiness(d, now), room = (d.how ?? "signup") === "signup", title = displayTitle(d.title.trim()), address = d.address.trim();
  const day = d.startDate ? longDay(d.startDate, { weekday: "short", day: "numeric", month: "long" }) : "";
  const lacks = [title.length < 3 && "назви", d.description.trim().length < 10 && "опису", !d.category && "жанру"].filter(Boolean).join(", ");
  return {
    about: ok.about ? `${title}${files ? ` · ${files} фото` : ""}` : `${title ? `${title}. ` : ""}Бракує ${lacks}`,
    when: !day ? "Який день?" : !d.startTime ? `${day}. О котрій?` : ok.when ? `${day}, ${d.startTime}–${d.endTime}${d.repeat ? ` · щотижня, ${plural(+d.repeatCount || 1, EVENTS)}` : ""}`
      : `${day}, ${d.startTime}. ${Date.parse(instant(d.startDate, d.startTime, d.tz)) > now ? "Кінець раніше за початок" : "Цей час уже минув"}`,
    place: !address ? "Де збираємось?" : !d.placed ? `${address}. Поставте точку на мапі`
      : [`${address}, ${d.city}`, d.linkOnly && "лише за посиланням", d.addressHidden && room && "адреса лише учасникам"].filter(Boolean).join(" · "),
    who: [d.paid ? (String(d.price ?? "").trim() ? priceText(d.price) : "Яка ціна?") : "Безкоштовно", room ? plural(+d.capacity || 0, SEATS) : d.how === "tickets" ? "квитки за посиланням" : "без запису",
      room && d.approval && "за підтвердженням"].filter(Boolean).join(" · "),
  };
}
const SEATS = ["місце", "місця", "місць"];

/** «Ще раз те саме»: остання подія кожної назви, від новіших. */
export function againList(events, count = 3) {
  const seen = new Set();
  return newest(events).filter((e) => { const key = plain(e.title).trim(); return !seen.has(key) && seen.add(key); }).slice(0, count);
}
const newest = (events) => events.filter((e) => e.status !== "cancelled").sort((a, b) => Date.parse(b.starts_at) - Date.parse(a.starts_at));

/** Медіа повтору копіюються в теку нової події з публікацією; подія до 1.5 — її обкладинка. */
function repeatMedia(e) {
  const list = e.media?.length ? e.media : e.image_url ? [{ kind: "photo", url: e.image_url }] : [];
  return list.slice(0, MEDIA.max).map((m) => ({ key: crypto.randomUUID(), kind: m.kind, url: m.url, poster: m.poster ?? null, copied: true }));
}
function startDraft(draft, files) {
  writeDraft(draft);
  repeatFiles = files;
  mediaStore(files);
}

/** «Повторити»: копія події з новою датою в редакторі. */
async function repeatEvent(e) {
  const old = readDraft();
  const unsaved = Boolean(old?.title?.trim() || old?.description?.trim() || (await mediaStore())?.length);
  if (unsaved && !confirm("Є незбережена чернетка нової події. Замінити її копією цієї події?")) return;
  startDraft(repeatDraft(e, own.length ? own : await loadOwn()), repeatMedia(e));
  repeated = true;
  if (location.hash === "#/new") await showEditor(null); else location.hash = "#/new";
}

let own = []; // свої події з `my_events`: з них редактор бере звичне місце, ціну й «Ще раз те саме»
const loadOwn = async () => { own = ((await rpc("my_events").catch(() => null)) ?? []).filter((e) => isOwn(e, me?.id)); return own; };
let ownReady = Promise.resolve([]); // пост можуть вставити раніше, ніж прийдуть минулі події

// ---- Форма згорнута в чотири рядки: розгорнуте лише те, чого бракує. Поля ті самі, рядок показує їхнє значення.
const ROWS = ["about", "when", "place", "who"];
let noted = {}; // розділ → звідки значення («з поста»); правка руками підпис знімає
const unready = () => { const ok = readiness(draft()); return ROWS.filter((part) => !ok[part]); };
function openPart(part, open = true) {
  $(`.kab-part[data-part="${part}"] [data-fold]`).setAttribute("aria-expanded", String(open));
  $(`#kab-b-${part}`).hidden = !open;
  if (open && part === "place") showMap(); // мапа не знає розміру, поки схована
}
/** `post` — лише поле для поста; `form` — чотири рядки, сторінка гостя й «Опублікувати». */
function edStep(name, open = unready()) {
  $("[data-view=editor]").dataset.step = name;
  $("[data-look-page]").scrollTop = 0;
  for (const part of ROWS) openPart(part, name === "form" && open.includes(part));
  $("[data-restart]").hidden = Boolean(editing) || name === "post";
  $("[data-editor-title]").innerHTML = editing ? "Редагувати подію" : name === "post" ? "Вставте пост, і&nbsp;подія <em>готова</em>"
    : !unready().length ? "Перевірте й&nbsp;публікуйте" : Object.keys(noted).length ? "Доповніть і&nbsp;публікуйте" : "Нова подія";
  preview();
}
function paintAgainList() {
  const list = againList(own);
  $("[data-again]").hidden = !list.length;
  $("[data-again-list]").innerHTML = list.map((e) => {
    const next = repeatDraft(e, own), at = { starts_at: instant(next.startDate, next.startTime, next.tz), time_zone: next.tz };
    return `<li><button class="kab-ev g-${esc(e.category)}" type="button" data-repeat-id="${esc(e.id)}">${dateTile(at)}<span class="kab-ev-t"><b>${esc(displayTitle(e.title))}</b><small>${esc(`${longDay(next.startDate, { weekday: "short", day: "numeric", month: "long" })}, ${next.startTime}`)}</small></span></button></li>`;
  }).join("");
}

async function showEditor(id, day = "") {
  view("editor");
  $("[data-form-error]").textContent = $("[data-progress]").textContent = $("[data-announce-note]").textContent = $("[data-media-note]").textContent = "";
  editing = null;
  if (id) {
    if (!(await signedIn()) && !(await signIn({ lead: "Увійдіть тією поштою чи Google, з якими створювали подію." }))) return void (location.hash = "#/");
    editing = await ownEvent(id);
    if (!editing) { location.hash = `#/e/${id}`; return; }
    track("kab_editor", { mode: "edit", draft: false });
    fill(eventDraft(editing));
    media = (editing.media?.length ? editing.media : editing.image_url ? [{ kind: "photo", url: editing.image_url }] : [])
      .map((m) => ({ key: m.url, kind: m.kind, url: m.url, poster: m.poster ?? null }));
    original = media.map((m) => m.url).join(" ");
  } else {
    const saved = readDraft();
    hadDraft = Boolean(saved);
    if (!saved) repeated = false;
    track("kab_editor", { mode: mode(), draft: Boolean(saved) });
    // Чернетка зі сторінки сайту (js/maker.js) несе лише те, що є в реченні: решта — з порожньої події.
    fill({ ...blank(), ...saved, ...(day && !saved?.startDate ? { startDate: day, endDate: day } : {}) });
    original = "";
    media = repeatFiles ?? (await mediaStore()) ?? [];
    repeatFiles = null;
  }
  $("[data-submit]").textContent = editing ? "Зберегти зміни" : "Опублікувати";
  $("[data-view=editor] .kab-back").href = editing ? `#/e/${editing.id}` : "#/";
  noted = {};
  $("[data-again]").hidden = true;
  $("[data-announce]").value = "";
  renderMedia();
  // Подію вже почато на сторінці сайту, у чернетці чи «Повторити» — одразу рядки: пост її б затер.
  edStep(editing || pendingPublish || form().title.value.trim() ? "form" : "post");
  // Свої заклади: чипи над адресою; єдиний заклад у новій події без чернетки — одразу на місці.
  const inside = await signedIn();
  if (inside && !editing) (ownReady = loadOwn()).then(paintAgainList);
  const claimsNow = inside ? await rpc("my_claims").catch(() => null) : null;
  mine = ownPlaces(claimsNow);
  // Склад: у правці — з картки події. Свій артист (власник) стоїть у ньому сам і не знімається.
  const own = claimsNow?.artists ?? [];
  if (editing) {
    const [cardNow] = (await rpc("event_cards_by_ids", { p_ids: [editing.id] }).catch(() => null)) ?? [];
    lineup = (cardNow?.artists ?? []).map((a) => ({ id: a.id, name: a.name }));
  }
  lineup = [...own.filter((a) => !lineup.some((x) => x.id === a.id)).map((a) => ({ id: a.id, name: a.name })), ...lineup]
    .map((a) => ({ ...a, own: own.some((o) => o.id === a.id) })).slice(0, LINEUP_MAX);
  lineupWas = editing ? JSON.stringify(lineupParams(lineup)) : NO_LINEUP;
  promoWas = editing ? promoKey(eventDraft(editing)) : NO_PROMO;
  paintLineup();
  repeatView();
  // Подія серії: перед «Зберегти» — вибір «лише цю» чи «цю й наступні»; щоразу з «лише цю».
  form().scope.value = "one";
  $("[data-scope-box]").hidden = true;
  editSeries = editing ? await seriesOf(editing.id) : [];
  const rest = editing ? seriesAfter(editSeries, editing.id) : [];
  $("[data-scope-box]").hidden = !rest.length;
  $("[data-scope-note]").textContent = `Ще ${plural(rest.length, EVENTS)}: ${rest.map((e) => local(e.starts_at, form().dataset.tz).date).map((x) => `${x.slice(8)}.${x.slice(5, 7)}`).join(", ")}. `
    + "Кожна лишається на своїй даті: перенесення цієї події інших не зсуває. Зміните час початку чи тривалість — їх отримають і наступні. Фото й відео змінюються лише в цієї події.";
  const auto = autoPlace(mine, { editing: Boolean(editing), draft: hadDraft, repeat: repeated });
  if (auto) usePlace(auto);
  paintOwnPlaces();
  if (pendingPublish) { pendingPublish = false; publish(); }
  else if (!editing) await fromSite();
}

/** Подія зі сторінки сайту (js/maker.js): довгий анонс розбираємо одразу, адресу без точки — у підказки. */
async function fromSite() {
  let text = null;
  try { text = sessionStorage.getItem(ANNOUNCE); sessionStorage.removeItem(ANNOUNCE); } catch { /* приватне вікно */ }
  if (text) {
    $("[data-announce]").value = text;
    await fillFromAnnouncement();
  } else if ($("[data-view=editor]").dataset.step === "form") await locate();
}
/** Адреса без точки: той самий будинок у геокодера ставимо самі, інакше розгортаємо «Де» з підказками. */
async function locate() {
  const f = form(), address = f.address.value.trim();
  if (!address || place.placed) return;
  const found = sureAddress(await findAddress(address, f.city.value), address, f.city.value);
  if (f.address.value.trim() !== address || place.placed) return;
  if (found) { lastQuery = address; setPlace(found.lat, found.lon); openPart("place", false); }
  else await suggest(address);
}

/** Подія → чернетка редактора й «Повторити». Тест: ціна проходить її без втрат (інакше правка надіслала б 0). */
export function eventDraft(e) {
  const tz = e.time_zone || TZ;
  const start = local(e.starts_at, tz);
  const end = local(e.ends_at ?? new Date(Date.parse(e.starts_at) + 2 * HOUR).toISOString(), tz);
  return { ...blank(), title: e.title, description: e.description ?? "", category: e.category, city: e.city, address: e.address ?? "",
    lat: e.latitude, lon: e.longitude, placed: true, startDate: start.date, startTime: start.time, endDate: end.date, endTime: end.time,
    capacity: e.capacity ?? 10, minAge: e.min_age ?? 18, maxAge: e.max_age ?? "", approval: Boolean(e.approval_required), contact: e.contact_url ?? "", tz,
    payOnline: Boolean(e.pay_online), prepay: Boolean(e.prepay), paid: Number(e.price_min) > 0, refund: e.refund_policy ?? "",
    linkOnly: Boolean(e.link_only), addressHidden: Boolean(e.address_hidden),
    gather: e.gather_min != null, gatherMin: e.gather_min ?? "", ...(e.gather_by ? gatherWall(local(e.gather_by, tz)) : {}),
    price: Number(e.price_min) > 0 ? String(Math.round(Number(e.price_min))) : "",
    how: howOf(e), ticket: e.origin === "partner" ? e.canonical_url ?? "" : "",
    // Промокод `event_details` віддає, поки діє. Строк «до початку» — порожнім полем, свій — останнім днем дії.
    promoCode: e.promo_code ?? "", promoNote: e.promo_note ?? "",
    promoUntil: e.promo_until && Date.parse(e.promo_until) !== Date.parse(e.starts_at) ? local(new Date(Date.parse(e.promo_until) - 1).toISOString(), tz).date : "" };
}

/** Чернетка → форма. */
function fill(d) {
  const f = form();
  for (const name of FIELDS) f[name].value = d[name] ?? "";
  f.city.value = CITIES.some((c) => c.name === d.city) ? d.city : CITIES[0].name;
  f.approval.checked = Boolean(d.approval);
  f.linkOnly.checked = Boolean(d.linkOnly);
  f.addressHidden.checked = Boolean(d.addressHidden);
  f.gather.checked = Boolean(d.gather);
  // Стара чернетка без прапорця — платна, якщо є ціна.
  for (const radio of $$("[name=entry]", f)) radio.checked = radio.value === ((d.paid ?? Boolean(String(d.price ?? "").trim())) ? "paid" : "free");
  for (const radio of $$("[name=pay]", f)) radio.checked = radio.value === (d.payOnline ? "online" : d.prepay ? "prepay" : "onsite");
  for (const radio of $$("[name=how]", f)) radio.checked = radio.value === (d.how ?? "signup");
  lineup = (Array.isArray(d.lineup) ? d.lineup : []).filter((a) => a?.name).slice(0, LINEUP_MAX);
  paintLineup();
  f.repeat.checked = Boolean(d.repeat);
  if (!f.repeatCount.value) f.repeatCount.value = 4;
  repeatView();
  for (const radio of $$("[name=refund]", f)) radio.checked = radio.value === d.refund;
  f.payterms.checked = Boolean(d.payTerms);
  payView();
  f.dataset.id = d.id ?? "";
  f.dataset.tz = d.tz ?? TZ;
  setCategory(d.category);
  place = { lat: d.lat, lon: d.lon, placed: Boolean(d.placed && d.lat != null) };
  const start = instant(d.startDate, d.startTime, f.dataset.tz), end = instant(d.endDate, d.endTime, f.dataset.tz);
  minutes = start && end && end > start ? Math.round((Date.parse(end) - Date.parse(start)) / 6e4) : 120;
  durations();
  if (map) placeMarker(false);
  unfold((box) => [...box.querySelectorAll("input")].some((el) => (["radio", "checkbox"].includes(el.type) ? el.checked !== el.defaultChecked : el.value && !["minAge", "endDate", "endTime"].includes(el.name))) || (box.querySelector("[data-lineup]") && lineup.length > 0) || (box.querySelector("[name=minAge]") && +f.minAge.value > 18));
}
/** Складені поля редактора: відкрити ті, де `test` каже, що є на що дивитись. */
function unfold(test) { for (const box of $$(".kab-more", form())) box.open = Boolean(test(box)); }

/** Форма → чернетка. */
function draft() {
  const f = form();
  const d = { id: f.dataset.id || null, tz: f.dataset.tz || TZ, category: f.dataset.category || null, approval: f.approval.checked, linkOnly: f.linkOnly.checked, addressHidden: f.addressHidden.checked, city: f.city.value, ...place,
    payOnline: f.pay.value === "online", prepay: f.pay.value === "prepay", paid: f.entry.value === "paid", refund: f.refund.value, payTerms: f.payterms.checked, how: f.how.value,
    lineup: lineup.map((a) => ({ id: a.id ?? null, name: a.name, own: Boolean(a.own) })), repeat: f.repeat.checked, gather: f.gather.checked };
  for (const name of FIELDS) d[name] = f[name].value;
  // Дедлайн порога — відступом від початку: у серії кожна подія вирішується так само відносно свого початку.
  d.gatherLead = Date.parse(instant(d.startDate, d.startTime, d.tz)) - Date.parse(instant(d.gatherDate, d.gatherTime, d.tz));
  return d;
}

let saveTimer;
function changed() {
  clearTimeout(saveTimer);
  saveTimer = setTimeout(() => { if (!editing) writeDraft(draft()); }, 300);
  preview();
}

/**
 * Коли платять (docs/organizer-events.md): лише з ціною — на зустрічі чи передоплата (як і куди — пише організатор), а з
 * вимикачем ще й онлайн у розмові. Онлайн — завжди за підтвердженням: схвалення заявки і є «Оплату отримано», тож
 * галочку тримаємо й не даємо зняти.
 */
export const payPlan = (price, payOnline) => {
  const paid = priceParam(price) > 0;
  const online = paid && Boolean(payOnline);
  return {
    paid, online,
    // Підказка лише для онлайн: на зустрічі й передоплату пояснюють самі варіанти «Коли платять».
    hint: online
      ? "Реквізити надсилаєте в розмові тим, хто записався, а коли гроші прийдуть — натискаєте «Оплату отримано». «Поряд» не приймає оплату й не відповідає за неї й за повернення."
      : "",
  };
};
function payView() {
  // Платно — ціна й коли платять одразу, ще до суми (підказка та сама, що з сумою).
  // Без запису — ні місць, ні заявок, ні чату, ні «коли платять»: лише ціна й, для квитків, посилання.
  const f = form(), paid = f.entry.value === "paid", room = f.how.value === "signup";
  const plan = payPlan(paid ? f.price.value || "1" : "", room && payOnlineOn && f.pay.value === "online");
  for (const el of $$("[data-room]", f)) el.hidden = !room;
  $("[data-ticket-box]").hidden = f.how.value !== "tickets";
  $("[data-how-note]").hidden = room;
  $("[data-price-box]").hidden = !paid;
  $("[data-pay-box]").hidden = !plan.paid || !room;
  $("[data-pay-online-option]").hidden = !payOnlineOn;
  const hint = $("[data-price-hint]");
  hint.textContent = plan.hint;
  hint.hidden = !plan.hint;
  if (plan.online) f.approval.checked = true;
  $("[data-pay-online]").hidden = !plan.online;
  $("[data-pay-limits]").textContent = payLimitsText(payLimits);
  $("[data-pay-terms-box]").hidden = Boolean(payLimits?.terms);
  if (plan.online && me && payLimits === null) loadPayLimits();
  f.approval.disabled = plan.online;
  $("[data-approval-note]").textContent = plan.online
    ? "З оплатою онлайн — завжди: людина подає заявку, а ви підтверджуєте оплату"
    : "Ви вирішуєте, кого взяти: людина надсилає заявку, а не записується одразу";
  gatherView();
}

/**
 * «Зберемо — проведемо» (docs/gathering.md): мінімум людей і дедлайн рішення. Після рішення поріг уже не змінити, тож
 * поля замкнені, а в правку він не йде (gatherParams).
 */
const GATHER_NOTE = "Не набереться до дедлайну — скасуємо самі й напишемо кожному";
const gatherWall = ({ date, time }) => ({ gatherDate: date, gatherTime: time });
export const gatherDecided = (e) => e?.gather_state === "gathered" || e?.gather_state === "unmet";
/** За добу до початку; коли до початку менше 26 годин — за дві. */
export function gatherDefault(startIso, now = Date.now()) {
  const start = Date.parse(startIso);
  return new Date(start - (start - now < 26 * HOUR ? 2 : 24) * HOUR).toISOString();
}
function gatherView() {
  const f = form(), room = f.how.value === "signup", decided = gatherDecided(editing);
  $("[data-gather-box]").hidden = !(room && f.gather.checked);
  for (const el of [f.gather, f.gatherMin, f.gatherDate, f.gatherTime]) el.disabled = decided;
  $("[data-gather-note]").textContent = !decided ? GATHER_NOTE
    : editing.gather_state === "gathered" ? "Набралось — подія відбудеться" : "Не набралось — подію скасовано";
  const start = instant(f.startDate.value, f.startTime.value, f.dataset.tz || TZ);
  if (room && f.gather.checked && !f.gatherDate.value && start) {
    const at = gatherWall(local(gatherDefault(start), f.dataset.tz || TZ));
    f.gatherDate.value = at.gatherDate;
    f.gatherTime.value = at.gatherTime;
    if (!f.gatherMin.value) f.gatherMin.value = Math.min(8, Math.max(2, Math.round(+f.capacity.value / 2) || 2));
  }
}
export function gatherProblem(d, before = null, now = Date.now()) {
  if ((d.how ?? "signup") !== "signup" || !d.gather || gatherDecided(before)) return "";
  const min = +d.gatherMin;
  if (!(Number.isInteger(min) && min >= 2 && min <= +d.capacity)) return "Мінімум людей — від 2 до кількості місць";
  const start = Date.parse(instant(d.startDate, d.startTime, d.tz)), by = Date.parse(instant(d.gatherDate, d.gatherTime, d.tz));
  if (!(by >= now + HOUR / 2 && by <= start - HOUR)) return "Вирішити — не раніше ніж за 30 хвилин від зараз і не пізніше ніж за годину до початку";
  return "";
}
/** Параметри порога для create_event / update_event. `null` у правці — «не міняти», 0 — прибрати. */
export function gatherParams(d, target = null) {
  if (gatherDecided(target)) return {};
  if ((d.how ?? "signup") === "signup" && d.gather) {
    const start = Date.parse(instant(d.startDate, d.startTime, d.tz));
    const lead = Number.isFinite(d.gatherLead) ? d.gatherLead : start - Date.parse(instant(d.gatherDate, d.gatherTime, d.tz));
    return { p_gather_min: Math.round(+d.gatherMin), p_gather_by: new Date(start - lead).toISOString() };
  }
  return target?.gather_state === "gathering" ? { p_gather_min: 0 } : {};
}

function setCategory(key) {
  form().dataset.category = key ?? "";
  for (const chip of $$("[data-genres] [data-cat]")) chip.setAttribute("aria-pressed", String(chip.dataset.cat === key));
}

function durations() {
  const f = form();
  for (const chip of $$("[data-durations] [data-hours]")) chip.setAttribute("aria-pressed", String(+chip.dataset.hours * 60 === minutes));
  $("[data-duration-label]").textContent = DURATIONS.some((h) => h * 60 === minutes) || !f.endTime.value ? "" : durationLabel(minutes);
}

/** Початок змінився — кінець їде слідом, тривалість та сама. */
function moveEnd() {
  const f = form();
  const end = endAfter(f.startDate.value, f.startTime.value, minutes, f.dataset.tz);
  if (end) { f.endDate.value = end.date; f.endTime.value = end.time; }
  durations();
}

const longDay = (date, options) => new Intl.DateTimeFormat("uk-UA", { timeZone: "UTC", ...options }).format(new Date(`${date}T12:00:00Z`));
/**
 * Сторінка гостя з чернетки: слова й розмітку картки складає той самий eventCard, що й у worker/index.mjs eventPage
 * (tools/kabinet_test.mjs їх звіряє). Чого в чернетці ще нема — сірим `lacks`, а не вигаданим значенням.
 */
export function guestLook(d, { name = "", now = new Date() } = {}) {
  const lacks = (text) => `<i class="lacks">${text}</i>`;
  const how = d.how ?? "signup", room = how === "signup", tz = d.tz || TZ, cost = d.paid && !priceProblem(d.price) ? priceParam(d.price) : 0;
  const online = room && payPlan(cost, payOnlineOn && d.payOnline).online, category = CATEGORIES[d.category] ? d.category : null;
  const locked = room && d.addressHidden, starts = instant(d.startDate, d.startTime, tz);
  const e = { origin: room ? "community" : "partner", title: d.title.trim(), description: d.description.trim(), starts_at: starts ?? now.toISOString(), ends_at: starts && instant(d.endDate, d.endTime, tz), time_zone: tz,
    city: d.city, address: locked ? null : d.address.trim(), address_hidden: locked, organizer_name: name, min_age: Math.round(+d.minAge || 18),
    capacity: room && +d.capacity > 0 ? Math.round(+d.capacity) : null, attendee_count: 0, artists: d.lineup ?? [], canonical_url: how === "tickets",
    price_min: cost || null, is_free: how === "open" && !d.paid, pay_online: online, prepay: room && !online && Boolean(d.prepay), approval_required: room && (d.approval || online) };
  const card = eventCard(e, { now, tag: "h2", lacks, ask: room ? cardRow({ icon: "chat", title: "Запитати організатора", tag: "button", attrs: "data-ask" }) : "" });
  const day = d.startDate ? longDay(d.startDate, { day: "numeric", month: "long" }) : "";
  const lineup = e.artists.map((a) => `<span class="chip">${esc(a.name)}</span>`).join("");
  return {
    category, face: card.face, genre: category ? esc(CATEGORIES[category]) : "Жанр",
    stub: `<b>${starts ? card.when : lacks(day ? `${day}, о котрій?` : "Ще без дати")}</b><span class="till">${card.till}</span>`,
    start: `${card.chips}${card.about}`, rows: card.rows,
    about: `${aboutHtml(e)}${lineup ? `<h3>Хто виступає</h3><div class="artist-chips">${lineup}</div>` : ""}`,
    fine: online ? esc(PAY_ONLINE_FINE) : "",
    bar: `<div class="say"><b>${d.paid && !cost ? lacks("Яка ціна?") : card.word}</b>${card.note ? `<p>${card.note}</p>` : ""}</div>
      ${how === "open" ? `<p class="closed">Вхід без запису</p>` : `<span class="btn primary">${how === "tickets" ? "Купити квиток" : "Йду"}</span>`}`,
  };
}
const looked = new Map(); // міняємо лише те, що справді інше: інакше від кожної літери блимало б усе
function look(name, html, box = $(`[data-look-${name}]`)) {
  if (looked.get(name) === html) return;
  looked.set(name, html);
  box.innerHTML = html;
}
/** Сторінка довша за рамку: кнопка веде до опису й назад до квитка. */
const lookScroll = (about) => $("[data-look-page]").scrollTo({ top: about ? $("[data-look-about]").offsetTop - 12 : 0, behavior: still ? "auto" : "smooth" });
function lookDown() {
  const page = $("[data-look-page]"), button = $("[data-look-down]"), about = $("[data-look-about]"), down = about.offsetTop > page.scrollTop + page.clientHeight - 180;
  button.hidden = about.hidden || page.scrollHeight <= page.clientHeight + 1;
  button.classList.toggle("up", !down);
  button.firstElementChild.textContent = down ? "До опису" : "Нагору";
}
/** Чернетка з поста так, як її складе «Перевірити деталі»; `fields` — відповідь моделі, без неї — локальний розбір. */
const fromPost = (text, past, fields = null) => postDraft(text, { city: form().city.value, day: form().startDate.value, past, places: mine, fields });
const postText = () => cleanText($("[data-announce]").value).trim();
function preview() {
  const editor = $("[data-view=editor]"), text = editor.dataset.step === "post" ? postText() : "";
  const d = text ? { ...draft(), ...fromPost(text, newest(own)).draft } : draft();
  const l = guestLook(d, { name: cardName() }), cat = l.category ?? "none";
  editor.classList.toggle("started", Boolean(text || media.length));
  $("[data-look-page]").className = $("[data-look-page]").className.replace(/ g-\w+ cat-\w+|$/, ` g-${cat} cat-${cat}`);
  look("glyph", l.category ? ui.icon(l.category, "glyph") : "");
  for (const name of ["face", "genre", "stub", "start", "rows", "bar"]) look(name, l[name]);
  for (const name of ["fine", "about"]) { look(name, l[name]); $(`[data-look-${name}]`).hidden = !l[name]; }
  $("[data-peek]").className = $("[data-peek]").className.replace(/g-\w+/, `g-${cat}`);
  $("[data-peek-time]").textContent = d.startTime || "––:––";
  $("[data-end-label]").textContent = d.endTime ? `${d.endDate && d.endDate !== d.startDate ? `${longDay(d.endDate, { day: "numeric", month: "long" })}, ` : "о "}${d.endTime}` : "";
  for (const day of $$("[data-days] [data-day]")) day.setAttribute("aria-pressed", String(day.dataset.day === d.startDate));
  paintReady(d);
  lookDown();
}
/** Перегляд сторінки на весь телефон: форма під ним не ловить ні пальця, ні Tab. */
function peek(open) {
  const show = $("[data-show]");
  if (show.classList.contains("open") === open) return;
  show.classList.toggle("open", open);
  $(".kab-ed-main").inert = open;
  $("[data-peek]").setAttribute("aria-expanded", String(open));
  (open ? $("[data-peek-close]") : $("[data-peek]")).focus({ preventScroll: true });
}

// ---- Фото й відео

function renderMedia() {
  $("[data-paste-photos]").textContent = media.length ? "Додати ще фото" : "Додати фото";
  for (const item of media) if (!item.preview && (item.blob || item.posterBlob)) item.preview = URL.createObjectURL(item.kind === "video" ? item.posterBlob : item.blob);
  const shots = media.map((item) => ({ video: item.kind === "video", src: item.preview ?? (item.kind === "video" ? item.poster : item.url) }));
  const play = `<span class="kab-play" aria-hidden="true">${ui.icon("play")}</span>`;
  const tiles = shots.map(({ video, src }, i) => `<li class="kab-tile${video ? " video" : ""}">${src ? `<img src="${esc(src)}" alt="">` : ""}
      ${video ? play : ""}
      ${i === 0 ? `<span class="stamp photo">Обкладинка</span>` : `<button class="kab-chip-btn" type="button" data-first="${i}">Першим</button>`}
      <button class="kab-x" type="button" data-remove="${i}" aria-label="Прибрати">${ui.icon("close")}</button></li>`).join("")
    + (media.length < MEDIA.max ? `<li><button class="kab-add" type="button" data-add>${ui.icon("plus")}<span>Додати фото чи відео</span><small>або перетягніть сюди</small></button></li>` : "");
  for (const list of $$("[data-media]")) list.innerHTML = tiles;
  const strip = $("[data-look-media]");
  strip.hidden = !shots.length;
  strip.classList.toggle("many", shots.length > 1);
  look("media", shots.length ? `<div class="slides" tabindex="0" role="group" aria-label="Фото й відео">${shots.map(({ video, src }) =>
    `<div class="pic">${src ? `<img src="${esc(src)}" alt="">` : ""}${video ? play : ""}</div>`).join("")}</div>` : "");
}

const once = (el, name) => new Promise((resolve, reject) => {
  el.addEventListener(name, resolve, { once: true });
  el.addEventListener("error", () => reject(new Error("Не вдалося додати цей файл")), { once: true });
});
/** Фото: JPEG без метаданих, довша сторона до 2048, до 5 МБ (chat.js, jpegFile). */
const photoItem = async (file) => ({ key: crypto.randomUUID(), kind: "photo", blob: await jpegFile(file) });

/** Відео: лише mp4 до 50 МБ і 30 с (перевіряє `<video>`), обкладинка — перший кадр. */
async function videoItem(file) {
  const src = URL.createObjectURL(file);
  try {
    const video = Object.assign(document.createElement("video"), { muted: true, playsInline: true, preload: "auto" });
    const loaded = once(video, "loadeddata");
    video.src = src;
    await loaded;
    if (videoTooLong(video.duration)) throw new Error("Відео до 30 секунд і 50 МБ.");
    const seeked = once(video, "seeked");
    video.currentTime = Math.min(0.05, video.duration / 2);
    await seeked;
    return { key: crypto.randomUUID(), kind: "video", blob: file, posterBlob: await jpeg(video, fit(video.videoWidth, video.videoHeight), 0.82) };
  } finally {
    URL.revokeObjectURL(src);
  }
}

async function addFiles(files) {
  const say = (text) => { for (const note of $$("[data-media-note]")) note.textContent = text; };
  say("");
  for (const file of files) {
    const problem = mediaProblem(file, media.length);
    if (problem) { say(problem); continue; }
    say("Готуємо файл…");
    try {
      media.push(file.type.startsWith("image/") ? await photoItem(file) : await videoItem(file));
      say("");
    } catch (e) {
      say(e.message || "Не вдалося додати цей файл");
    }
    renderMedia();
  }
  saveMedia();
  preview();
}

function setupMedia() {
  const input = $("[data-file]");
  input.addEventListener("change", () => { addFiles([...input.files]); input.value = ""; });
  for (const list of $$("[data-media]")) list.addEventListener("click", (event) => {
    const target = event.target.closest("[data-add], [data-remove], [data-first]");
    if (!target) return;
    if ("add" in target.dataset) return input.click();
    const i = +(target.dataset.remove ?? target.dataset.first);
    const [item] = media.splice(i, 1);
    if ("first" in target.dataset) media.unshift(item);
    else if (item.preview) URL.revokeObjectURL(item.preview);
    renderMedia();
    saveMedia();
    preview();
  });
  // На першому кроці фото кидають просто на пост; без цього браузер відкрив би файл замість сторінки, і текст пропав би.
  for (const zone of [$("[data-paste-step]"), $(".kab-form [data-media]")]) {
    const files = (event) => event.dataTransfer.types.includes("Files");
    zone.addEventListener("dragover", (event) => { if (files(event)) { event.preventDefault(); zone.classList.add("drop"); } });
    zone.addEventListener("dragleave", () => zone.classList.remove("drop"));
    zone.addEventListener("drop", (event) => { if (files(event)) { event.preventDefault(); zone.classList.remove("drop"); addFiles([...event.dataTransfer.files]); } });
  }
}

// ---- Місце: підказки адрес (geo.js) і мапа MapLibre з site/vendor. Крапку ставить організатор — кліком,
// перетягуванням чи вибором підказки; без неї «Опублікувати» не пускає (`placed`, як у застосунку). Крапку з мапи
// описує addressAt: адреса й місто в полях слідом за нею.

let suggestTimer, suggestions = [], active = -1, lastQuery = "", pointTurn = 0;

async function suggest(query) {
  const list = $("[data-places]"), input = form().address;
  const text = query.trim();
  if (text.length < 3 || text === lastQuery) { if (text.length < 3) closePlaces(); return; }
  lastQuery = text;
  const found = await findAddress(text, form().city.value);
  if (input.value.trim() !== text) return; // поки йшла відповідь, людина друкувала далі
  suggestions = found;
  active = -1;
  list.innerHTML = suggestions.map((p, i) => `<li role="option" id="kab-place-${i}" data-place="${i}"><b>${esc(p.label)}</b><small>${esc(p.detail)}</small></li>`).join("");
  list.hidden = !suggestions.length;
  input.setAttribute("aria-expanded", String(!list.hidden));
}
function closePlaces() {
  $("[data-places]").hidden = true;
  form().address.setAttribute("aria-expanded", "false");
  form().address.removeAttribute("aria-activedescendant");
}
function pick(i) {
  const p = suggestions[i];
  if (!p) return;
  form().address.value = p.label;
  lastQuery = p.label;
  setPlace(p.lat, p.lon);
  closePlaces();
  map?.flyTo({ center: [p.lon, p.lat], zoom: 16 });
  changed();
}

function setPlace(lat, lon) {
  pointTurn++; // адреса попередньої крапки, що ще в дорозі, вже не про цю
  place = { lat, lon, placed: true };
  placeMarker(false);
  $("[data-map-hint]").textContent = "Точку поставлено. Її можна перетягнути.";
  paintOwnPlaces();
  changed();
}

/** Крапка з мапи (клік чи перетягування) — адреса й місто в полях слідом, як у застосунку (`describePoint`). */
function placeFromMap(lat, lon) {
  setPlace(lat, lon);
  describePoint(lat, lon);
}
async function describePoint(lat, lon) {
  const turn = pointTurn, found = await addressAt(lat, lon);
  // Поки йшла відповідь, крапку посунули, обрали підказку чи почали друкувати — їхнє важливіше.
  if (turn !== pointTurn) return;
  if (!found) { $("[data-map-hint]").textContent = "Точку поставлено, але адресу не знайдено. Впишіть її в поле вгорі."; return; }
  const f = form();
  f.address.value = found.label;
  lastQuery = found.label;
  if (CITIES.some((c) => c.name === found.city)) f.city.value = found.city;
  closePlaces();
  changed();
}

/** Чипи «Ваш заклад»: натиснутий — той, на чиїй точці стоїть подія. */
function paintOwnPlaces() {
  const box = $("[data-own-places]");
  box.hidden = !mine.length;
  $("[data-own-place-chips]").innerHTML = mine.map((p, i) =>
    `<button type="button" class="chip" data-own-place="${i}" aria-pressed="${onPlace(place, p)}">${esc(p.name)}</button>`).join("");
}
/** Подія — у своєму закладі: місто, адреса й точка закладу. */
function usePlace(p) {
  const f = form();
  f.city.value = p.city;
  f.address.value = p.address;
  lastQuery = p.address;
  closePlaces();
  setPlace(p.lat, p.lon);
  map?.jumpTo({ center: [p.lon, p.lat], zoom: 16 });
}

function placeMarker(fly = true) {
  if (!map) return;
  if (!place.placed) { marker?.remove(); marker = null; return; }
  if (!marker) {
    marker = new maplibregl.Marker({ color: getComputedStyle(document.documentElement).getPropertyValue("--ink").trim() || "#1B1712", draggable: true });
    marker.on("dragend", () => { const { lat, lng } = marker.getLngLat(); placeFromMap(lat, lng); });
  }
  marker.setLngLat([place.lon, place.lat]).addTo(map);
  if (fly) map.flyTo({ center: [place.lon, place.lat], zoom: 16 });
}

async function showMap() {
  try { await loadLibre(); } catch { $("[data-map-hint]").textContent = "Мапа не завантажилась. Оновіть сторінку."; return; }
  const city = cityOf(form().city.value);
  const center = place.placed ? [place.lon, place.lat] : [city.lng, city.lat];
  $("[data-map-hint]").textContent = place.placed ? "Точку поставлено. Її можна перетягнути." : "Клікніть на мапі, щоб поставити точку зустрічі, або оберіть адресу з підказок.";
  if (map) { map.resize(); map.jumpTo({ center, zoom: place.placed ? 16 : 11.3 }); placeMarker(false); return; }
  const dark = isDark();
  // Мапа посеред форми: колесо гортає сторінку, мапу — з Ctrl/⌘, як вбудована мапа на сайтах.
  map = new maplibregl.Map({ container: $("[data-map]"), style: mapStyle(dark), center, zoom: place.placed ? 16 : 11.3, attributionControl: { compact: true }, dragRotate: false,
    cooperativeGestures: true, locale: {
      "CooperativeGesturesHandler.WindowsHelpText": "Щоб змінити масштаб, тримайте Ctrl і гортайте",
      "CooperativeGesturesHandler.MacHelpText": "Щоб змінити масштаб, тримайте ⌘ і гортайте",
      "CooperativeGesturesHandler.MobileHelpText": "Пересувайте мапу двома пальцями",
    } });
  map.addControl(new maplibregl.NavigationControl({ showCompass: false }), "top-right");
  map.on("click", (event) => placeFromMap(event.lngLat.lat, event.lngLat.lng));
  map.on("error", (event) => console.warn("map", event.error?.message));
  // Тема системи змінилась — мапа й шпилька (колір чорнила) слідом, а не лишаються тими, з якими відкрились.
  matchMedia("(prefers-color-scheme: dark)").addEventListener("change", () => {
    map.setStyle(mapStyle(isDark()));
    marker?.remove(); marker = null; placeMarker(false);
  });
  placeMarker(false);
}

function setupPlace() {
  const f = form(), list = $("[data-places]");
  $("[data-own-place-chips]").addEventListener("click", (event) => {
    const p = mine[Number(event.target.closest("[data-own-place]")?.dataset.ownPlace)];
    if (p) usePlace(p);
  });
  f.city.innerHTML = CITIES.map((c) => `<option>${esc(c.name)}</option>`).join("");
  f.city.addEventListener("change", () => {
    lastQuery = "";
    if (!place.placed && map) { const c = cityOf(f.city.value); map.flyTo({ center: [c.lng, c.lat], zoom: 11.3 }); }
    if (f.address.value.trim()) suggest(f.address.value);
  });
  f.address.addEventListener("input", () => { pointTurn++; clearTimeout(suggestTimer); suggestTimer = setTimeout(() => suggest(f.address.value), 300); });
  f.address.addEventListener("keydown", (event) => {
    if (list.hidden) return;
    if (event.key === "ArrowDown" || event.key === "ArrowUp") {
      event.preventDefault();
      active = (active + (event.key === "ArrowDown" ? 1 : -1) + suggestions.length) % suggestions.length;
      $$("[data-place]", list).forEach((li, i) => li.setAttribute("aria-selected", String(i === active)));
      f.address.setAttribute("aria-activedescendant", `kab-place-${active}`);
    } else if (event.key === "Enter" && active >= 0) {
      event.preventDefault();
      pick(active);
    } else if (event.key === "Escape") closePlaces();
  });
  f.address.addEventListener("blur", () => setTimeout(closePlaces, 150));
  // mousedown, а не click: інакше blur поля сховає список раніше за вибір.
  list.addEventListener("mousedown", (event) => { const li = event.target.closest("[data-place]"); if (li) { event.preventDefault(); pick(+li.dataset.place); } });
}

// ---- Пост → подія: поля з тексту (`parse-announcement`, без нього — правила announce.js), решта з минулих подій (postDraft).

async function fillFromAnnouncement() {
  const f = form(), note = $("[data-announce-note]"), button = $("[data-fill]"), label = button.textContent;
  const text = postText();
  if (button.disabled) return;
  if (!text) { note.textContent = media.length ? "Фото є. Додайте кілька слів: що, коли й де." : "Вставте текст поста або напишіть одне речення."; $("[data-announce]").focus(); return; }
  button.disabled = true;
  button.textContent = "Читаємо пост…";
  note.textContent = "";
  let fields = null, limited = false;
  try {
    const response = await authed("/functions/v1/parse-announcement", { method: "POST", signal: AbortSignal.timeout(15_000), body: JSON.stringify({ text, city: f.city.value, today: local(new Date().toISOString()).date, tz: TZ }) });
    fields = await response.json();
  } catch (e) {
    limited = e.status === 429;
  }
  if (typeof fields?.title !== "string") fields = null;
  try {
    const { draft: found, from, ask } = fromPost(text, newest(await ownReady), fields);
    fill({ ...draft(), ...found });
    noted = from;
    edStep("form", [...unready(), ...ask]);
    if (limited) ui.toast("Забагато постів за годину, тож розібрали лише головне. Перевірте рядки");
    changed();
    scrollTo(0, 0);
    $("[data-editor-title]").focus({ preventScroll: true });
    await locate();
  } finally {
    button.disabled = false;
    button.textContent = label;
  }
}

// ---- Публікація: create_event (p_via 'web') → файли в Storage → update_event з p_media одним запитом.

let pendingPublish = false; // повернулись від Google з наміром опублікувати

/** Очевидне: порожні поля, точка, кінець раніше за початок. Решту перевірить сервер. */
/**
 * Які розділи чернетки вже готові до публікації — ті самі умови, що в `problems`, по розділах (без промокоду й оплати
 * онлайн: їх перевіряє публікація). Для рядків редактора: неготовий розгорнуто.
 */
export function readiness(d, now = Date.now()) {
  const start = Date.parse(instant(d.startDate, d.startTime, d.tz)), end = Date.parse(instant(d.endDate, d.endTime, d.tz));
  const how = d.how ?? "signup";
  return {
    about: d.title.trim().length >= 3 && d.description.trim().length >= 10 && Boolean(d.category),
    place: Boolean(d.address.trim()) && Boolean(d.placed),
    when: start > now && end > start,
    who: (how === "signup" ? +d.capacity >= 1 : how !== "tickets" || TICKET_URL.test(String(d.ticket ?? "").trim()))
      && !(d.paid && !String(d.price ?? "").trim()) && !priceProblem(d.price),
  };
}
function paintReady(d) {
  const ok = readiness(d), text = partText(d, media.length);
  for (const part of ROWS) {
    const box = $(`.kab-part[data-part="${part}"]`);
    box.classList.toggle("lacks", !ok[part]);
    box.querySelector("[data-fold-value]").textContent = text[part];
    box.querySelector("[data-fold-from]").textContent = noted[part] ?? "";
  }
}

function problems(d) {
  const out = [];
  if (d.title.trim().length < 3) out.push("Назва — щонайменше 3 символи");
  if (d.description.trim().length < 10) out.push("Опис — щонайменше 10 символів");
  if (!d.category) out.push("Оберіть категорію");
  if (!d.address.trim()) out.push("Вкажіть місто й адресу");
  if (!d.placed) out.push("Поставте точку зустрічі на мапі");
  const start = instant(d.startDate, d.startTime, d.tz), end = instant(d.endDate, d.endTime, d.tz);
  if (!start) out.push("Початок — дата й час у майбутньому");
  else if (!end || end <= start) out.push("Кінець — пізніше за початок");
  const room = (d.how ?? "signup") === "signup";
  if (room && !(+d.capacity >= 1)) out.push("Кількість місць — від 1 до 10000");
  if (d.how === "tickets" && !TICKET_URL.test(String(d.ticket ?? "").trim())) out.push(ERRORS.INVALID_TICKET_URL);
  if (d.repeat && !editing && !(Number.isInteger(+d.repeatCount) && +d.repeatCount >= 2 && +d.repeatCount <= SERIES_MAX)) out.push(`У серії — від 2 до ${SERIES_MAX} подій`);
  const price = d.paid && !String(d.price ?? "").trim() ? "Вкажіть ціну входу" : priceProblem(d.price);
  if (price) out.push(price);
  if (room && payOnlineOn && payPlan(d.price, d.payOnline).online) out.push(...payProblems(d, payLimits, editing));
  const promo = promoProblem(d);
  if (promo) out.push(promo);
  const gather = gatherProblem(d, editing);
  if (gather) out.push(gather);
  return out;
}

/** Межі й згода організатора — з сервера, раз за сесію кабінету (згода й рівень змінюються рідко). */
async function loadPayLimits() {
  payLimits = undefined;
  try { payLimits = (await rpc("my_pay_online_limits")) ?? null; } catch { payLimits = null; }
  payView();
}

/**
 * Оплата онлайн у редакторі (20261125170000_pay_online_safety): правила повернення, згода й межі рівня. Межі — лише
 * для нової онлайн-події чи зміненої ціни й місць: стара подія, вища за рівень, лишається як є (так і сервер).
 */
export function payProblems(d, limits, before = null) {
  const out = [];
  if (!d.refund) out.push("Оберіть, як повертаєте гроші");
  if (!limits) return out;
  if (limits.enabled === false) return [...out, "Оплату онлайн для вас призупинено. Оберіть «На місці»"];
  if (!limits.terms && !d.payTerms) out.push("Погодьтеся з Правилами оплати онлайн");
  const changed = !before?.pay_online || priceParam(d.price) !== Number(before.price_min) || +d.capacity !== Number(before.capacity);
  if (changed && priceParam(d.price) > limits.max_price) out.push(`З оплатою онлайн вам зараз можна до ${priceText(limits.max_price)} за людину`);
  if (changed && +d.capacity > limits.max_capacity) out.push(`З оплатою онлайн вам зараз можна до ${limits.max_capacity} місць`);
  return out;
}

/** Межі зараз і що відкриється далі — щоб новий організатор знав, як отримати більше. */
export function payLimitsText(l) {
  if (!l) return "";
  if (l.enabled === false) return "Оплату онлайн для вас призупинено після скарг учасників. Напишіть на hello@poriad.app, щоб розібратись.";
  const now = `Вам зараз — до ${priceText(l.max_price)} за людину й до ${l.max_capacity} місць.`;
  const next = l.next ? ` Після ${plural(l.next.held, ["проведеної події", "проведених подій", "проведених подій"])} з учасниками й ${l.next.days} днів на «Поряд» — до ${priceText(l.next.max_price)} і ${l.next.max_capacity} місць.` : "";
  return now + next;
}

export function params(d, id, target = editing) {
  const how = d.how ?? "signup", room = how === "signup";
  const online = room && payPlan(d.price, payOnlineOn && d.payOnline).online; // онлайн — завжди за підтвердженням
  return {
    p_id: id, p_title: d.title.trim(), p_description: d.description.trim(), p_category: d.category, p_city: d.city, p_address: d.address.trim(),
    p_latitude: d.lat, p_longitude: d.lon, p_starts_at: instant(d.startDate, d.startTime, d.tz), p_ends_at: instant(d.endDate, d.endTime, d.tz),
    p_time_zone: d.tz, p_capacity: room ? Math.round(+d.capacity) : null, p_image_url: editing?.image_url ?? null, p_min_age: Math.round(+d.minAge || 18),
    p_max_age: d.maxAge === "" ? null : Math.round(+d.maxAge), p_approval_required: room && (d.approval || online),
    // Вимкнено — спосіб оплати не чіпаємо (null): увімкнуть знову — подія, що була онлайн, знову онлайн.
    p_contact_url: room ? d.contact.trim() || null : null, p_price: priceParam(d.price), p_pay_online: payOnlineOn ? online : null,
    p_refund_policy: payOnlineOn && online ? d.refund : null,
    // Завжди явно: false повертає «на зустрічі»; без ціни сервер передоплату не зберігає.
    p_prepay: room && !online && Boolean(d.prepay),
    // Теж завжди явно: правка відкривається з `my_events`, де сервер віддає link_only. Без 20261203120000 — спершу міграція.
    p_link_only: Boolean(d.linkOnly),
    // І це явно: у update_event null — «не міняти». Сервер скидає його в події без запису. Без 20261207120000 — спершу міграція.
    p_address_hidden: room && Boolean(d.addressHidden),
    // Спосіб входу шлемо, лише коли він не «запис» (чи був не «запис»): звичайна подія публікується й на базі без 20261129120000.
    ...(room && editing?.origin !== "partner" ? {} : { p_entry: how, p_ticket_url: how === "tickets" ? String(d.ticket ?? "").trim() : null }),
    // Поріг шлемо, лише коли він є чи був: звичайна подія публікується й на базі без 20261212120000.
    ...gatherParams(d, target),
  };
}

const PUBLIC = "/storage/v1/object/public/";
const publicUrl = (bucket, key) => `${SUPABASE.url}${PUBLIC}${bucket}/${key}`;
const storageKey = (url) => { const [bucket, ...rest] = url.slice(url.indexOf(PUBLIC) + PUBLIC.length).split("/"); return [bucket, rest.join("/")]; };

/** Копія файлу іншої події в теку цієї (Storage copy): видалення старої події не ламає нову. */
async function copyFile(url, folder) {
  const [bucket, source] = storageKey(url);
  const key = `${folder}/${crypto.randomUUID()}.${source.split(".").pop()}`;
  await authed("/storage/v1/object/copy", { method: "POST", body: JSON.stringify({ bucketId: bucket, sourceKey: source, destinationKey: key }) });
  return publicUrl(bucket, key);
}

/** Усі файли — у теку події; невдалі пропускаємо, подія публікується без них. */
async function uploadMedia(id) {
  const folder = `${me.id}/${id}`, progress = $("[data-progress]");
  let failed = 0;
  const out = [];
  for (const [i, item] of media.entries()) {
    progress.textContent = `Завантажуємо ${i + 1} з ${media.length}`;
    try {
      if (item.copied) {
        item.url = await copyFile(item.url, folder);
        if (item.poster) item.poster = await copyFile(item.poster, folder);
      } else if (item.blob) {
        const name = crypto.randomUUID();
        if (item.kind === "photo") item.url = await upload("event-images", `${folder}/${name}.jpg`, item.blob);
        else {
          item.poster = await upload("event-images", `${folder}/${name}.jpg`, item.posterBlob);
          item.url = await upload("event-videos", `${folder}/${name}.mp4`, item.blob);
        }
      }
      // Вантажене — вже в теці: повтор публікації не вантажить його вдруге.
      Object.assign(item, { copied: false, blob: null, posterBlob: null });
      out.push(item.kind === "video" ? { kind: "video", url: item.url, poster: item.poster } : { kind: "photo", url: item.url });
    } catch (e) {
      console.warn("upload", e.status, e.code);
      failed++;
    }
  }
  return { list: out, failed };
}

async function publish() {
  const d = draft(), error = $("[data-form-error]"), progress = $("[data-progress]"), button = $("[data-submit]");
  if (busy.has("publish")) return;
  const wrong = problems(d);
  // Одна підказка — про той розділ, до якого зараз прокрутимо; решту незаповнених видно на смузі.
  error.textContent = wrong[0] ?? "";
  track("kab_submit", { mode: mode(), guest: !me, blocked: wrong.length });
  peek(false);
  if (wrong.length) {
    // Розділи готові, а публікувати не можна — річ у серії, оплаті, порозі чи промокоді.
    const part = unready()[0] ?? (wrong[0].startsWith("У серії") ? "when" : "who");
    openPart(part);
    if (part === "who" && !unready().length) unfold((box) => box.open || box.closest("[data-part=who]"));
    goTo(`kab-f-${part}`);
    return;
  }
  if (!editing) writeDraft(d); // вхід через Google перезавантажить сторінку
  if (!(await account({ lead: "Подія майже готова. Увійдіть, щоб опублікувати її: тією самою поштою чи Google, що й у застосунку.", intent: { publish: true } }))) return;
  // Оплата онлайн: межі й згода — після входу (гостю їх не знати), згода — до створення події.
  if (payOnlineOn && payPlan(d.price, d.payOnline).online) {
    if (!payLimits) await loadPayLimits();
    const pay = payProblems(d, payLimits, editing);
    error.textContent = pay.join(". ");
    if (pay.length) return;
    if (payLimits && !payLimits.terms) {
      try { await rpc("accept_pay_terms", { p_role: "organizer" }); payLimits.terms = true; } catch (e) { error.textContent = errorText(e); return; }
    }
  }
  busy.add("publish");
  button.disabled = true;
  // Поки вантажаться файли — квиток друкується (П2), лічильник файлів під ним; закрити накладку посеред запису не можна.
  const overlay = $("[data-publishing]");
  $("[data-publishing-title]").textContent = editing ? "Зберігаємо зміни" : "Публікуємо подію";
  progress.textContent = "";
  overlay.showModal();
  animate($("[data-publishing-anim]"), d.category);
  try {
    // id — у чернетці: повтор після збою не створить другу подію (create_event повертає наявну).
    const existed = Boolean(form().dataset.id);
    const id = editing?.id ?? (form().dataset.id ||= crypto.randomUUID());
    if (!editing) writeDraft(draft());
    const args = params(d, id);
    const plan = publishPlan({ editing: Boolean(editing), existed, items: media, original });
    if (plan.create) await rpc("create_event", { ...args, p_media: null, p_via: "web" });
    const { list, failed } = plan.upload ? await uploadMedia(id) : { list: null, failed: 0 };
    progress.textContent = "Зберігаємо…";
    if (plan.update) await rpc("update_event", { ...args, p_media: list });
    if (editing && list) removeFiles(editing.media ?? [], list);
    // Склад — окремим запитом: незмінений не шлемо. Збій тут — помилка публікації: повтор подію не дублює.
    const lineupArgs = lineupParams(d.lineup), lineupKey = JSON.stringify(lineupArgs);
    const lineupChanged = lineupKey !== lineupWas;
    if (lineupChanged) { await rpc("set_event_lineup", { p_event: id, ...lineupArgs }); lineupWas = lineupKey; }
    // Промокод — теж окремим запитом і лише змінений; лише цій події, не серії.
    const promoNow = promoKey(d);
    if (promoNow !== promoWas) {
      const promo = promoArgs(d);
      await rpc("set_event_promo", { p_event: id, ...promo });
      promoWas = promoNow;
      track("kab_promo", { action: promo.p_code ? "set" : "clear", mode: mode() });
    }
    // Серія: решта дат — окремі події з копіями фото й тим самим складом. Збій посеред серії першої події не скасовує.
    let series = null;
    if (!editing && d.repeat) {
      const dates = seriesDates(d, d.repeatCount);
      series = { made: 1, count: dates.length + 1 };
      try {
        for (const when of dates) {
          progress.textContent = `Створюємо подію ${series.made + 1} з ${series.count}`;
          const next = crypto.randomUUID(), nextArgs = params({ ...d, ...when }, next), folder = `${me.id}/${next}`;
          await rpc("create_event", { ...nextArgs, p_media: null, p_via: "web", p_series: id });
          if (list?.length) {
            const copies = [];
            for (const m of list) copies.push(m.kind === "video" ? { kind: "video", url: await copyFile(m.url, folder), poster: await copyFile(m.poster, folder) }
              : { kind: "photo", url: await copyFile(m.url, folder) });
            await rpc("update_event", { ...nextArgs, p_media: copies });
          }
          if (lineupKey !== NO_LINEUP) await rpc("set_event_lineup", { p_event: next, ...lineupArgs });
          series.made++;
        }
      } catch (e) {
        console.warn("series", e.status, e.code);
        series.error = errorText(e);
      }
    }
    // «Цю й наступні»: та сама правка кожній наступній події серії — на її даті, з її обкладинкою й медіа (p_media null);
    // склад — якщо змінився. Збій посеред збереженого не скасовує: на екрані події — «N з M».
    const rest = editing && form().scope.value === "following" ? seriesAfter(editSeries, id) : [];
    if (rest.length) {
      series = { made: 1, count: rest.length + 1 };
      const was = eventDraft(editing);
      try {
        for (const next of rest) {
          progress.textContent = `Зберігаємо подію ${series.made + 1} з ${series.count}`;
          await rpc("update_event", { ...params({ ...d, ...seriesWhen(d, was, next) }, next.id, next), p_image_url: next.image_url ?? null, p_media: null });
          if (lineupChanged) await rpc("set_event_lineup", { p_event: next.id, ...lineupArgs });
          series.made++;
        }
      } catch (e) {
        console.warn("series", e.status, e.code);
        series.error = errorText(e);
      }
    }
    track("kab_publish", { mode: mode(), media: list?.length ?? media.length, series: series?.made ?? 1, lineup: d.lineup.filter((a) => !a.own).length });
    if (!editing) { writeDraft(null); media = []; mediaStore([]); repeated = false; }
    published = { id, failed, edited: Boolean(editing), series };
    location.hash = editing ? `#/e/${id}` : `#/e/${id}/done`;
  } catch (e) {
    overlay.close();
    if (e.code === "AGE_REQUIRED" && await signIn({ at: "profile" })) { busy.delete("publish"); button.disabled = false; return publish(); }
    if (e.code === "session_expired") { me = null; ready = null; }
    track("kab_failed", { mode: mode(), code: String(e.code ?? "unknown") });
    error.textContent = errorText(e);
    saveMedia(); // вже вивантажене — з адресою: повтор його не вантажить
  } finally {
    if (overlay.open) overlay.close();
    stop($("[data-publishing-anim]"));
    busy.delete("publish");
    button.disabled = false;
  }
}

/** Прибрані з події файли — і зі сховища, як у застосунку. Збій не важить: подія вже збережена. */
function removeFiles(before, after) {
  const kept = new Set(after.flatMap((m) => [m.url, m.poster]));
  for (const url of before.flatMap((m) => [m.url, m.poster]).filter((u) => u && !kept.has(u))) {
    const [bucket, key] = storageKey(url);
    authed(`/storage/v1/object/${bucket}/${key}`, { method: "DELETE" }).catch(() => {});
  }
}

/** До розділу форми: перше порожнє обов'язкове поле, інакше — перше поле. */
function goTo(id) {
  const card = document.getElementById(id).closest("fieldset"), fields = $$("input:not([type=file]), textarea, select", card).filter((el) => el.checkVisibility?.() ?? el.offsetParent);
  card.scrollIntoView({ behavior: still ? "auto" : "smooth", block: "start" });
  (fields.find((el) => el.required && !el.value.trim()) ?? fields[0])?.focus({ preventScroll: true });
}
/** Сім найближчих днів, починаючи з сьогодні: `{ date, name, day }`. */
export const nextDays = (today) => Array.from({ length: 7 }, (_, i) => {
  const date = addDays(today, i);
  return { date, name: i ? (i === 1 ? "завтра" : longDay(date, { weekday: "short" })) : "сьогодні", day: String(+date.slice(8)) };
});

function setupEditor() {
  const f = form();
  f.addEventListener("click", (event) => {
    const fold = event.target.closest("[data-fold]");
    if (fold) openPart(fold.closest("[data-part]").dataset.part, fold.getAttribute("aria-expanded") !== "true");
  });
  // Раніше за власні обробники полів: вони перемалюють рядок уже без підпису «з поста».
  for (const type of ["input", "click"]) f.addEventListener(type, (event) => {
    if (type === "click" && !event.target.closest(".kab-part-body button")) return;
    delete noted[event.target.closest("[data-part]")?.dataset.part];
  }, true);
  $("[data-by-hand]").addEventListener("click", () => { edStep("form"); f.title.focus(); });
  $("[data-restart]").addEventListener("click", async () => {
    if (!confirm("Стерти цю чернетку й почати заново?")) return;
    clearTimeout(saveTimer); // відкладене збереження повернуло б стерте
    writeDraft(null);
    repeated = false;
    media = [];
    await mediaStore([]);
    await showEditor(null);
  });
  $("[data-paste-photo]").addEventListener("click", () => $("[data-file]").click());
  $("[data-announce]").addEventListener("input", preview);
  $("[data-announce]").addEventListener("paste", (event) => { if (event.clipboardData.files.length) { event.preventDefault(); addFiles([...event.clipboardData.files]); } });
  $("[data-again-list]").addEventListener("click", againClick);
  $("[data-look-go]").addEventListener("click", () => $("[data-look-cap]").scrollIntoView({ behavior: still ? "auto" : "smooth" }));
  $("[data-look-page]").addEventListener("scroll", lookDown, { passive: true });
  addEventListener("resize", lookDown);
  $("[data-look-down]").addEventListener("click", (event) => lookScroll(!event.currentTarget.classList.contains("up")));
  f.description.addEventListener("focus", () => lookScroll(true));
  f.title.addEventListener("focus", () => lookScroll(false));
  $("[data-peek]").addEventListener("click", () => { peek(true); lookDown(); });
  $("[data-peek-close]").addEventListener("click", () => peek(false));
  addEventListener("keydown", (event) => { if (event.key === "Escape") peek(false); });
  // Назва — великим текстом у кілька рядків, але без переносів усередині.
  f.title.addEventListener("keydown", (event) => { if (event.key === "Enter") event.preventDefault(); });
  f.title.addEventListener("input", () => { if (/\n/.test(f.title.value)) f.title.value = f.title.value.replace(/\s*\n\s*/g, " "); });
  $("[data-days]").innerHTML = nextDays(local(new Date().toISOString()).date).map((d) => `<button type="button" data-day="${d.date}" aria-pressed="false"><small>${esc(d.name)}</small><b>${d.day}</b></button>`).join("");
  $("[data-days]").addEventListener("click", (event) => {
    const day = event.target.closest("[data-day]");
    if (!day) return;
    f.startDate.value = day.dataset.day;
    moveEnd(); repeatView(); gatherView(); changed();
    if (!f.startTime.value) f.startTime.focus();
  });
  for (const b of $$("[data-seat-step]")) b.addEventListener("click", () => {
    f.capacity.value = Math.min(10000, Math.max(1, (Math.round(+f.capacity.value) || 0) + Number(b.dataset.seatStep)));
    changed();
  });
  $("[data-genres]").innerHTML = Object.entries(CATEGORIES).map(([key, label]) =>
    `<button class="chip cat-${key}" type="button" data-cat="${key}" aria-pressed="false"><span class="dot"></span>${esc(label)}</button>`).join("");
  $("[data-durations]").insertAdjacentHTML("afterbegin", DURATIONS.map((h) => `<button class="chip" type="button" data-hours="${h}" aria-pressed="false">${h} год</button>`).join(""));
  $("[data-genres]").addEventListener("click", (event) => { const chip = event.target.closest("[data-cat]"); if (chip) { setCategory(chip.dataset.cat); changed(); } });
  $("[data-durations]").addEventListener("click", (event) => { const chip = event.target.closest("[data-hours]"); if (chip) { minutes = +chip.dataset.hours * 60; moveEnd(); changed(); } });
  f.startDate.min = f.promoUntil.min = local(new Date().toISOString()).date;
  for (const name of ["startDate", "startTime"]) f[name].addEventListener("change", moveEnd);
  for (const name of ["endDate", "endTime"]) f[name].addEventListener("change", () => {
    const start = instant(f.startDate.value, f.startTime.value, f.dataset.tz), end = instant(f.endDate.value, f.endTime.value, f.dataset.tz);
    if (start && end && end > start) minutes = Math.round((Date.parse(end) - Date.parse(start)) / 6e4);
    durations();
  });
  f.addEventListener("input", changed);
  f.price.addEventListener("input", payView);
  for (const radio of $$("[name=pay], [name=how]", f)) radio.addEventListener("change", payView);
  for (const el of [f.gather, f.startDate, f.startTime]) el.addEventListener("change", gatherView);
  // Серія: дати під перемикачем рахуються з початку події.
  for (const name of ["repeat", "repeatCount", "startDate", "endDate"]) f[name].addEventListener("change", repeatView);
  f.repeatCount.addEventListener("input", repeatView);
  // Склад: підказки з каталогу (для того, хто ввійшов) і «додати» — те, що вписано. Enter додає, а не публікує подію.
  const lineupInput = $("[data-lineup-input]"), lineupList = $("[data-lineup-options]");
  let lineupOptions = [], lineupTimer, lineupTurn = 0;
  const closeLineup = () => { lineupList.hidden = true; lineupList.innerHTML = ""; lineupInput.setAttribute("aria-expanded", "false"); };
  const pickLineup = (o) => {
    const same = (a) => (o.id && a.id === o.id) || a.name.trim().toLowerCase() === o.name.trim().toLowerCase();
    if (lineup.length < LINEUP_MAX && !lineup.some(same)) { lineup.push({ id: o.id ?? null, name: o.name.trim(), own: false }); paintLineup(); changed(); }
    lineupInput.value = "";
    closeLineup();
  };
  lineupInput.addEventListener("input", () => {
    clearTimeout(lineupTimer);
    lineupTimer = setTimeout(async () => {
      const text = lineupInput.value.trim(), turn = ++lineupTurn;
      if (text.length < 2) return closeLineup();
      let found = [];
      if (me) try { found = await rpc("find_artists", { p_text: text }); } catch { /* без підказок лишається «додати» */ }
      if (turn !== lineupTurn || lineupInput.value.trim() !== text) return;
      lineupOptions = lineupChoices(found, text, lineup);
      lineupList.innerHTML = lineupOptions.map((o, i) => `<li role="option" data-lineup-option="${i}"${o.add ? ' class="add"' : ""}><b>${esc(o.label)}</b><small>${esc(o.detail)}</small></li>`).join("");
      lineupList.hidden = !lineupOptions.length;
      lineupInput.setAttribute("aria-expanded", String(!lineupList.hidden));
    }, 250);
  });
  lineupInput.addEventListener("keydown", (event) => {
    if (event.key !== "Enter") return;
    event.preventDefault();
    if (lineupInput.value.trim().length >= 2) pickLineup({ name: lineupInput.value });
  });
  lineupList.addEventListener("click", (event) => {
    const o = lineupOptions[Number(event.target.closest("[data-lineup-option]")?.dataset.lineupOption)];
    if (o) pickLineup(o);
  });
  $("[data-lineup]").addEventListener("click", (event) => {
    const button = event.target.closest("[data-lineup-remove]");
    if (!button) return;
    lineup.splice(Number(button.dataset.lineupRemove), 1);
    paintLineup();
    changed();
  });
  document.addEventListener("click", (event) => { if (!event.target.closest("[data-lineup-options], [data-lineup-input]")) closeLineup(); });
  // Безкоштовно прибирає ціну й спосіб оплати: інакше вони тихо поїхали б на сервер.
  for (const radio of $$("[name=entry]", f)) radio.addEventListener("change", () => {
    if (f.entry.value === "free") {
      f.price.value = "";
      for (const pay of $$("[name=pay]", f)) pay.checked = pay.value === "onsite";
    }
    payView(); changed();
  });
  f.addEventListener("change", changed);
  f.addEventListener("submit", (event) => { event.preventDefault(); publish(); });
  $("[data-publishing]").addEventListener("cancel", (event) => event.preventDefault());
  $("[data-fill]").addEventListener("click", fillFromAnnouncement);
  setupMedia();
  setupPlace();
}

// ---- Замовлення (docs/orders.md): пропозиції на /p/ і /a/ організатора та запити гостей з них.

let orders = null; // my_services: { services, requests, pages }
const PEOPLE = ["людина", "людини", "людей"];
const SERVICE_FIELDS = ["title", "description", "people_min", "people_max", "price_from"];

/** Поля пропозиції → аргументи `save_service` (без p_id і p_position) або `{ error }`; межі ті самі, що в базі. */
export function serviceDraft({ title = "", description = "", people_min = "", people_max = "", price_from = "" }) {
  const name = String(title).trim(), about = String(description).trim();
  const num = (v) => (String(v ?? "").trim() === "" ? null : Number(v));
  const min = num(people_min), max = num(people_max), price = num(price_from);
  const people = (n) => n === null || (Number.isInteger(n) && n >= 1 && n <= 1000);
  if (name.length < 3 || name.length > 80) return { error: "Назва — від 3 до 80 символів" };
  if (about.length > 600) return { error: "Опис — до 600 символів" };
  if (!people(min) || !people(max) || (min !== null && max !== null && min > max)) return { error: "Людей — від 1 до 1000, і «від» не більше за «до»" };
  if (price !== null && !(Number.isInteger(price) && price >= 0 && price <= 1_000_000)) return { error: "Ціна — ціле число гривень, до 1 000 000. Без ціни — «за запитом»" };
  return { args: { p_title: name, p_description: about || null, p_people_min: min, p_people_max: max, p_price_from: price } };
}
/** «пт, 25 грудня · 25 людей»: бажана дата (календарний день, без поясу) і скільки людей. */
export function requestFacts(r) {
  const date = r.wish_date ? new Intl.DateTimeFormat("uk-UA", { timeZone: "UTC", weekday: "short", day: "numeric", month: "long" }).format(new Date(`${r.wish_date}T00:00:00Z`)) : "";
  return [date, r.people ? plural(r.people, PEOPLE) : ""].filter(Boolean).join(" · ");
}
/** Відповідь листом: тема з назвою пропозиції, щоб гість упізнав, на що відповідають. */
export const replyHref = (r) => `mailto:${r.requester_email}?subject=${encodeURIComponent(`Ваш запит: ${r.service_title}`)}`;
/** Нові запити — число біля «Замовлення» в меню. */
export const newRequests = (o) => (o?.requests ?? []).filter((r) => r.status === "new").length;

async function loadOrders() {
  orders = await rpc("my_services").catch(() => null);
  const count = $("[data-orders-count]"), n = newRequests(orders);
  count.hidden = !n;
  count.textContent = n || "";
}

async function showOrders() {
  view("orders");
  const box = $("[data-orders]"), note = $("[data-orders-note]");
  box.hidden = true;
  if (!(await signedIn()) && !(await signIn({ lead: "Увійдіть, щоб побачити замовлення." }))) return void (location.hash = "#/");
  note.textContent = "Завантажуємо…";
  await loadOrders();
  note.textContent = orders ? "" : "Не вдалося завантажити. Перевірте інтернет і оновіть сторінку";
  if (!orders) return;
  box.hidden = false;
  $("[data-service-form]").hidden = true;
  paintOrders();
}

function requestItem(r) {
  const archived = r.status === "archived", facts = requestFacts(r), reply = r.requester_email ? esc(replyHref(r)) : "";
  const sent = new Intl.DateTimeFormat("uk-UA", { timeZone: TZ, day: "numeric", month: "short", hour: "2-digit", minute: "2-digit" }).format(new Date(r.created_at));
  const phone = r.phone ? `<a href="tel:${esc(r.phone.replace(/[^+\d]/g, ""))}">${esc(r.phone)}</a>` : "";
  return `<li class="kab-request${archived ? "" : " new"}">
    <div class="kab-request-head"><b>${esc(r.requester_name || "Гість")}</b><small>${esc(r.service_title)} · ${esc(sent)}</small></div>
    ${facts ? `<p class="kab-request-facts">${esc(facts)}</p>` : ""}
    <p class="kab-request-text">${esc(r.message)}</p>
    <p class="kab-request-contact">${[reply ? `<a href="${reply}">${esc(r.requester_email)}</a>` : "", phone].filter(Boolean).join(" · ")}</p>
    <div class="kab-row">${reply ? `<a class="btn small primary" href="${reply}">Відповісти</a>` : ""}<button class="btn small" type="button" data-request-archive="${esc(r.id)}" data-to="${!archived}">${archived ? "Повернути" : "В архів"}</button></div>
  </li>`;
}

function paintOrders() {
  const { services = [], requests = [], pages = [] } = orders;
  const open = requests.filter((r) => r.status !== "archived"), archived = requests.filter((r) => r.status === "archived");
  $("[data-requests]").innerHTML = open.map(requestItem).join("");
  $("[data-requests-empty]").hidden = open.length > 0;
  $("[data-archive]").hidden = !archived.length;
  $("[data-archived]").innerHTML = archived.map(requestItem).join("");
  const links = pages.map((p) => `<a href="/${p.kind === "a" ? "a" : "p"}/${esc(p.slug || p.id)}" target="_blank" rel="noopener">${esc(p.name)}</a>`).join(", ");
  $("[data-pages-line]").innerHTML = pages.length
    ? `Гості бачать їх на ${pages.length > 1 ? "сторінках" : "сторінці"} ${links} і залишають запит. До шести пропозицій.`
    : `Пропозиції видно на сторінці вашого закладу, клубу чи артиста. Позначте її в <a href="#/account">«Акаунті»</a> — це хвилина.`;
  $("[data-services]").innerHTML = services.map((s) =>
    `<li><span><b>${esc(s.title)}</b><small>${esc(offerFacts(s) || "Ціна за запитом")}</small></span><button class="btn small" type="button" data-service-edit="${esc(s.id)}">Змінити</button><button class="btn small" type="button" data-service-delete="${esc(s.id)}" aria-label="Прибрати ${esc(s.title)}">Прибрати</button></li>`).join("");
  $("[data-services-empty]").hidden = services.length > 0;
  $("[data-service-add]").hidden = services.length >= 6 || !$("[data-service-form]").hidden;
}

function setupOrders() {
  const root = $('[data-view="orders"]'), form = $("[data-service-form]"), error = $("[data-service-error]"), listError = $("[data-services-error]");
  let editing = null;
  const edit = (service) => {
    editing = service;
    for (const key of SERVICE_FIELDS) form.elements[key].value = service?.[key] ?? "";
    error.textContent = "";
    form.hidden = false;
    paintOrders();
    form.elements.title.focus();
  };
  const close = () => { form.hidden = true; editing = null; paintOrders(); };
  const reload = async () => { await loadOrders(); if (orders) paintOrders(); };
  $("[data-service-add]").addEventListener("click", () => edit(null));
  $("[data-service-cancel]").addEventListener("click", close);
  form.addEventListener("submit", (event) => {
    event.preventDefault();
    act(form.querySelector('[type="submit"]'), { error }, async () => {
      const draft = serviceDraft(Object.fromEntries(new FormData(form)));
      if (draft.error) throw new Problem(draft.error);
      await rpc("save_service", { p_id: editing?.id ?? null, ...draft.args, p_position: editing?.position ?? orders.services.length });
      await loadOrders();
      if (orders) close();
    });
  });
  root.addEventListener("click", (event) => {
    const change = event.target.closest("[data-service-edit]"), remove = event.target.closest("[data-service-delete]"), move = event.target.closest("[data-request-archive]");
    if (change) edit(orders.services.find((s) => s.id === change.dataset.serviceEdit) ?? null);
    if (remove && confirm("Прибрати пропозицію зі сторінки? Запити, що вже прийшли, лишаться.")) {
      act(remove, { error: listError }, async () => { await rpc("delete_service", { p_id: remove.dataset.serviceDelete }); await reload(); });
    }
    if (move) {
      act(move, { error: listError }, async () => {
        await rpc("archive_service_request", { p_id: move.dataset.requestArchive, p_archived: move.dataset.to === "true" });
        await reload();
      });
    }
  });
}

// ---- Сцени (docs/scenes.md): вільні вечори закладів, заявки на них і рішення закладу.

let scenes = null; // my_scenes: { places, nights, sent }
let openNights = []; // open_nights усіх міст: їх небагато, місто фільтруємо тут
const NIGHT_STATUS = { new: "Чекає відповіді", accepted: "Вечір ваш", declined: "Не вийшло" };

/** Поля вечора → аргументи `save_nights` або `{ error }`; щотижневий повтор — дати через 7 днів. Межі ті самі, що в базі. */
export function nightDraft({ place = "", day = "", from = "", to = "", weeks = "1", capacity = "", terms = "free", price = "", note = "" }, today) {
  const num = (v) => (String(v ?? "").trim() === "" ? null : Number(v));
  const cap = num(capacity), sum = num(price), text = String(note).trim();
  if (!/^\d{4}-\d{2}-\d{2}$/.test(day)) return { error: "Оберіть дату" };
  if (day < today) return { error: "Ця дата вже минула" };
  if (!/^\d{2}:\d{2}$/.test(from)) return { error: "Вкажіть, коли починається вечір" };
  if (to === from) return { error: "Кінець не може збігатися з початком" };
  if (cap !== null && !(Number.isInteger(cap) && cap >= 1 && cap <= 2000)) return { error: "Місткість — від 1 до 2000 людей" };
  if (terms !== "free" && !(Number.isInteger(sum) && sum >= 1 && sum <= 1_000_000)) return { error: "Вкажіть суму цілими гривнями, до 1 000 000" };
  if (text.length > 400) return { error: "«Що варто знати» — до 400 символів" };
  const days = Array.from({ length: Math.min(Math.max(Number(weeks) || 1, 1), 12) }, (_, k) => addDays(day, 7 * k));
  if (days.at(-1) > addDays(today, 180)) return { error: "Вечори — не далі ніж на пів року вперед" };
  return { args: { p_place: place, p_days: days, p_time_from: from, p_time_to: to || null, p_capacity: cap, p_terms: terms,
    p_price: terms === "free" ? null : sum, p_note: text || null } };
}
/** Що організатор уже провів у «Поряд» — заклад вирішує за цим рядком; та сама фраза, що в листі закладу. */
export function historyText(h) {
  if (!h?.events && !h?.upcoming) return "У «Поряд» ще не проводили подій";
  return `У «Поряд»: ${[h.events ? `проведено подій — ${h.events}` : "", h.people ? `записалось людей — ${h.people}` : "",
    h.upcoming ? `попереду — ${h.upcoming}` : ""].filter(Boolean).join(", ")}`;
}
/** «вт, 22 грудня · 19:00–23:00 · до 40 людей · Мін. чек з гостя 250 ₴». */
export const nightLine = (n) => [nightDay(n.day), nightTime(n), offerPeople(null, n.capacity), nightTerms(n)].filter(Boolean).join(" · ");
/** Чернетка нової події на прийнятий вечір: адреса закладу, дата й час; після опівночі — кінець наступного дня. */
export function nightEventDraft(night, place, base) {
  const address = [place.name, place.address].filter(Boolean).join(", ");
  return { ...base, city: CITIES.some((c) => c.name === place.city) ? place.city : base.city, address, lat: place.lat, lon: place.lon,
    placed: place.lat != null, startDate: night.day, startTime: night.time_from,
    endDate: night.time_to ? (night.time_to < night.time_from ? addDays(night.day, 1) : night.day) : "", endTime: night.time_to ?? "",
    capacity: night.capacity ?? base.capacity };
}
/** Нові заявки на вечори закладу — число біля «Сцени». */
export const newNightRequests = (sc) => (sc?.nights ?? []).reduce((n, night) => n + night.requests.filter((r) => r.status === "new").length, 0);

async function loadScenes() {
  scenes = await rpc("my_scenes").catch(() => null);
  const count = $("[data-scenes-count]"), n = newNightRequests(scenes);
  count.hidden = !n;
  count.textContent = n || "";
}

async function showScenes(nightId = null) {
  view("scenes");
  const box = $("[data-scenes]"), note = $("[data-scenes-note]");
  box.hidden = true;
  if (!(await signedIn()) && !(await signIn({ lead: "Увійдіть як організатор, щоб подати заявку на вечір чи опублікувати свій." }))) return void (location.hash = "#/");
  note.textContent = "Завантажуємо…";
  const [, list] = await Promise.all([loadScenes(), rpc("open_nights", {}).catch(() => null)]);
  openNights = Array.isArray(list) ? list : [];
  note.textContent = scenes && list ? "" : "Не вдалося завантажити. Перевірте інтернет і оновіть сторінку";
  if (!scenes || !list) return;
  box.hidden = false;
  $("[data-night-form]").hidden = $("[data-apply-form]").hidden = true;
  const city = $("[data-scenes-city]"), wanted = openNights.find((n) => n.id === nightId);
  const cities = [...new Set([...CITIES.map((c) => c.name), ...openNights.map((n) => n.place.city)])];
  city.innerHTML = cities.map((c) => `<option>${esc(c)}</option>`).join("");
  city.value = wanted?.place.city ?? editorDefaults(me?.user_metadata).city ?? (cities.includes(ui.savedCity.get()) ? ui.savedCity.get() : cities[0]);
  paintScenes();
  if (nightId && !wanted) ui.toast("Цей вечір уже зайнятий або минув. Ось інші вільні");
  if (wanted && !scenes.sent.some((r) => r.night.id === nightId)) openApply(nightId);
}

function incomingItem(r, night) {
  const reply = r.organizer_email ? esc(`mailto:${r.organizer_email}?subject=${encodeURIComponent(`Вечір ${nightDay(night.day)}`)}`) : "";
  const accepted = r.status === "accepted";
  return `<li class="kab-request${r.status === "new" ? " new" : ""}">
    <div class="kab-request-head"><b>${esc(r.organizer_name || "Організатор")}</b><small>${esc([nightDay(night.day), nightTime(night), r.people ? plural(r.people, PEOPLE) : "", accepted ? "вечір віддано" : ""].filter(Boolean).join(" · "))}</small></div>
    <p class="kab-request-facts">${esc(historyText(r.history))}</p>
    <p class="kab-request-text">${esc(r.message)}</p>
    ${reply ? `<p class="kab-request-contact"><a href="${reply}">${esc(r.organizer_email)}</a></p>` : ""}
    <div class="kab-row">${r.status === "new" ? `<button class="btn small primary" type="button" data-night-decide="${esc(r.id)}" data-accept="true">Прийняти</button><button class="btn small" type="button" data-night-decide="${esc(r.id)}" data-accept="false">Відмовити</button>`
      : reply ? `<a class="btn small" href="${reply}">Написати</a>` : ""}</div>
  </li>`;
}

function openItem(n) {
  const sent = scenes.sent.find((r) => r.night.id === n.id);
  const page = `/p/${esc(n.place.slug || n.place.id)}`;
  return `<li class="kab-request" data-night="${esc(n.id)}">
    <div class="kab-request-head"><b><a href="${page}" target="_blank" rel="noopener">${esc(n.place.name)}</a></b>${n.place.address ? `<small>${esc(n.place.address)}</small>` : ""}</div>
    <p class="kab-request-facts">${esc(nightLine(n))}</p>
    ${n.note ? `<p class="kab-request-text">${esc(n.note)}</p>` : ""}
    <div class="kab-row">${sent ? `<span class="kab-hint">Заявку подано · ${esc(NIGHT_STATUS[sent.status])}</span>`
      : `<button class="btn small primary" type="button" data-night-apply="${esc(n.id)}">Подати заявку</button>`}</div>
  </li>`;
}

function sentItem(r) {
  const accepted = r.status === "accepted";
  const mail = accepted && r.place_email ? esc(`mailto:${r.place_email}?subject=${encodeURIComponent(`Вечір ${nightDay(r.night.day)}`)}`) : "";
  return `<li class="kab-request${accepted ? " new" : ""}">
    <div class="kab-request-head"><b>${esc(r.place.name)}</b><small>${esc(NIGHT_STATUS[r.status])}</small></div>
    <p class="kab-request-facts">${esc(nightLine(r.night))}</p>
    <p class="kab-request-text">${esc(r.message)}</p>
    ${accepted ? `<div class="kab-row"><button class="btn small primary" type="button" data-night-create="${esc(r.id)}">Створити подію тут</button>${mail ? `<a class="btn small" href="${mail}">Написати закладу</a>` : ""}</div>` : ""}
  </li>`;
}

function paintScenes() {
  const { places, nights, sent } = scenes, today = local(new Date().toISOString()).date;
  $("[data-venue-card]").hidden = !places.length;
  const upcoming = nights.filter((n) => n.day >= today);
  $("[data-incoming]").innerHTML = upcoming.flatMap((n) => n.requests.filter((r) => r.status !== "declined").map((r) => incomingItem(r, n))).join("");
  $("[data-my-nights]").innerHTML = upcoming.map((n) => {
    const taken = n.requests.find((r) => r.status === "accepted"), waiting = n.requests.filter((r) => r.status === "new").length;
    const state = taken ? `Віддано: ${taken.organizer_name || "організатор"}` : waiting ? `Заявок: ${waiting}` : "Чекає заявок";
    return `<li><span><b>${esc(`${nightDay(n.day)} · ${nightTime(n)}`)}</b><small>${esc([nightTerms(n), state].join(" · "))}</small></span>${n.status === "open"
      ? `<button class="btn small" type="button" data-night-delete="${esc(n.id)}" aria-label="Прибрати вечір ${esc(nightDay(n.day))}">Прибрати</button>` : ""}</li>`;
  }).join("");
  $("[data-my-nights-empty]").hidden = upcoming.length > 0;
  $("[data-night-add]").hidden = !$("[data-night-form]").hidden;
  const links = places.map((p) => `<a href="/p/${esc(p.slug || p.id)}" target="_blank" rel="noopener">${esc(p.name)}</a>`).join(", ");
  $("[data-venue-line]").innerHTML = places.length ? `Вільні вечори видно на ${places.length > 1 ? "сторінках" : "сторінці"} ${links} і в списку для організаторів. Заявка приходить на пошту.` : "";

  // Свої вечори заклад бачить вище, у «Ваш заклад».
  const city = $("[data-scenes-city]").value, list = openNights.filter((n) => n.place.city === city && !places.some((p) => p.id === n.place.id));
  const form = $("[data-apply-form]");
  // Форма заявки живе в картці вечора: перед перемальовуванням — назовні, інакше зникне разом зі списком.
  $("[data-open-nights]").after(form);
  form.hidden = true;
  $("[data-open-nights]").innerHTML = list.map(openItem).join("");
  $("[data-open-empty]").textContent = list.length ? "" : `У місті ${city} вільних вечорів поки нема. Заклади додають їх щодня.`;
  $("[data-sent-card]").hidden = !sent.length;
  $("[data-sent]").innerHTML = sent.map(sentItem).join("");
}

function openApply(nightId) {
  const item = $(`[data-night="${CSS.escape(nightId)}"]`), form = $("[data-apply-form]");
  if (!item) return;
  form.dataset.night = nightId;
  form.reset();
  $("[data-apply-error]").textContent = "";
  item.append(form);
  form.hidden = false;
  item.scrollIntoView({ block: "center", behavior: "smooth" });
  form.elements.message.focus({ preventScroll: true });
}

function setupScenes() {
  const root = $('[data-view="scenes"]'), nightForm = $("[data-night-form]"), applyForm = $("[data-apply-form]");
  const reload = async () => {
    const [, list] = await Promise.all([loadScenes(), rpc("open_nights", {}).catch(() => null)]);
    if (Array.isArray(list)) openNights = list;
    if (scenes) paintScenes();
  };
  const priceField = () => { $("[data-night-price]").hidden = nightForm.elements.terms.value === "free"; };
  nightForm.elements.terms.addEventListener("change", priceField);
  $("[data-scenes-city]").addEventListener("change", paintScenes);
  $("[data-night-add]").addEventListener("click", () => {
    const today = local(new Date().toISOString()).date, select = nightForm.elements.place;
    nightForm.reset();
    select.innerHTML = scenes.places.map((p) => `<option value="${esc(p.id)}">${esc(p.name)}</option>`).join("");
    $("[data-night-place]").hidden = scenes.places.length < 2;
    nightForm.elements.day.min = today;
    nightForm.elements.day.max = addDays(today, 180);
    $("[data-night-error]").textContent = "";
    priceField();
    nightForm.hidden = false;
    paintScenes();
    nightForm.elements.day.focus();
  });
  $("[data-night-cancel]").addEventListener("click", () => { nightForm.hidden = true; paintScenes(); });
  nightForm.addEventListener("submit", (event) => {
    event.preventDefault();
    act(nightForm.querySelector('[type="submit"]'), { error: $("[data-night-error]") }, async () => {
      const draft = nightDraft(Object.fromEntries(new FormData(nightForm)), local(new Date().toISOString()).date);
      if (draft.error) throw new Problem(draft.error);
      const added = await rpc("save_nights", draft.args);
      nightForm.hidden = true;
      await reload();
      ui.toast(added?.length ? `Опубліковано: ${added.length === 1 ? "вечір" : plural(added.length, ["вечір", "вечори", "вечорів"])}` : "Такі вечори вже є");
      track("kab_scenes", { action: "nights", count: added?.length ?? 0 });
    });
  });
  $("[data-apply-cancel]").addEventListener("click", () => { applyForm.hidden = true; });
  applyForm.addEventListener("submit", (event) => {
    event.preventDefault();
    act(applyForm.querySelector('[type="submit"]'), { error: $("[data-apply-error]") }, async () => {
      const message = applyForm.elements.message.value.trim(), people = applyForm.elements.people.value.trim();
      if (!message) throw new Problem("Опишіть подію: формат, як часто, що потрібно від закладу");
      if (people && !(Number.isInteger(Number(people)) && Number(people) >= 1 && Number(people) <= 2000)) throw new Problem("Людей — від 1 до 2000");
      await rpc("request_night", { p_night: applyForm.dataset.night, p_people: people ? Number(people) : null, p_message: message });
      applyForm.hidden = true;
      await reload();
      ui.toast("Заявку надіслано. Відповідь прийде на пошту");
      track("kab_scenes", { action: "request" });
    });
  });
  root.addEventListener("click", (event) => {
    const apply = event.target.closest("[data-night-apply]"), decide = event.target.closest("[data-night-decide]");
    const remove = event.target.closest("[data-night-delete]"), create = event.target.closest("[data-night-create]");
    if (apply) openApply(apply.dataset.nightApply);
    if (decide) {
      const accept = decide.dataset.accept === "true";
      if (accept && !confirm("Віддати вечір цьому організатору? Іншим заявкам на нього прийде відмова.")) return;
      act(decide, { error: $("[data-nights-error]") }, async () => {
        await rpc("decide_night_request", { p_id: decide.dataset.nightDecide, p_accept: accept });
        await reload();
        ui.toast(accept ? "Вечір віддано. Організатор отримав лист" : "Відмову надіслано");
        track("kab_scenes", { action: accept ? "accept" : "decline" });
      });
    }
    if (remove && confirm("Прибрати вільний вечір? Заявки на нього зникнуть.")) {
      act(remove, { error: $("[data-nights-error]") }, async () => { await rpc("delete_night", { p_id: remove.dataset.nightDelete }); await reload(); });
    }
    if (create) {
      const r = scenes.sent.find((x) => x.id === create.dataset.nightCreate);
      if (!r) return;
      writeDraft(nightEventDraft(r.night, r.place, blank()));
      track("kab_scenes", { action: "create" });
      location.hash = "#/new";
    }
  });
}

async function start() {
  ui = await import("./ui.js?v=62");
  window.poriadReady = true;
  setupAuth();
  setupAccount();
  setupClaims();
  setupSky();
  setupHome();
  setupEvent();
  setupTalk();
  setupEditor();
  setupOrders();
  setupScenes();
  rpc("pay_online_enabled").then((on) => { payOnlineOn = on !== false; payView(); }).catch(() => {});
  $("[data-signin]").addEventListener("click", () => signIn().then((ok) => ok && route()));
  // Повернення від Google чи з листа: намір несе маршрут і «опублікувати», з якими людина пішла; лист відновлення —
  // ще й крок нового пароля, поки решта сторінки чекає.
  let recovering = false;
  try {
    const intent = await completeRedirect();
    if (intent?.hash) history.replaceState(history.state, "", `${location.pathname}${location.search}${intent.hash}`);
    pendingPublish = Boolean(intent?.publish);
    recovering = intent?.flow === "recovery";
    if (intent?.flow === "signup") setTimeout(() => ui.toast("Пошту підтверджено"), 300);
  } catch (e) {
    if (e.intent?.hash) history.replaceState(history.state, "", `${location.pathname}${location.search}${e.intent.hash}`);
    if (e.code !== "access_denied") setTimeout(() => ui.toast(redirectErrorText(e)), 300);
  }
  addEventListener("hashchange", route);
  // Звідки прийшли: `?from=` ставлять сторінка «Організаторам» і застосунок; без нього — пряме відкриття.
  track("kab_open", { guest: !(await signedIn()), from: new URLSearchParams(location.search).get("from") ?? "direct" });
  if (recovering && await signedIn()) {
    auth.email = me.email ?? "";
    $("[data-auth-form]").recoveryEmail.value = auth.email;
    await signIn({ at: "password" });
  }
  await route();
  if (me && location.hash !== "#/orders") loadOrders();
  if (me && !location.hash.startsWith("#/scenes")) loadScenes();
}

if (globalThis.document) start();
