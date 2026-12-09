// Кому пуш на пристрій, кому лист, і що в листі — тим, у кого нема застосунку (docs/organizers-1.5.md, 1.1 «Листи» і
// 1.2 «Сповіщення організатору без застосунку»). Текст — той самий, що в пуші (крім питання); лист додає кнопку й підвал
// «чому ви це отримали». Окремо від index.ts: чиста логіка без Deno й мережі, тож її перевіряє
// `node supabase/functions/push/mail.test.mjs`.

// `answer` і `proof` — лише листи: пуш про них має вид `question` (застосунки вже його знають), а вид листа — `mail`.
// `hosting` — лист організатору про його подію з порогом: пуш — moved чи cancelled із change.
import { plural } from "./follow_text.ts";

export type MailKind = "request" | "question" | "answer" | "proof" | "hosting" | "going" | "approved" | "declined" | "promoted" | "moved" | "cancelled" | "organizer";
export const MAIL_KINDS: readonly string[] = ["request", "question", "going", "approved", "declined", "promoted", "moved", "cancelled", "organizer"];
// Пуші, які випущені клієнти не покажуть (Android невідомий kind мовчки відкидає): лише на токени з прапорцем
// `push_tokens.features`, який реєструє застосунок, що їх знає.
const FEATURE: Record<string, string> = { companion: "companion", company: "company", approved: "decision", declined: "decision", promoted: "decision" };
// Лише листом: на пристрій не шлемо зовсім.
const MAIL_ONLY: readonly string[] = ["going"];

export type TokenRow = { token: string; platform: "android" | "ios"; user_id: string; features: string[] };
type Routed = { kind: string; change?: string };
// Зміни, про які пишемо й листом: поріг спільнотної події, куди записались.
const MAILED_CHANGES: readonly string[] = ["gathered", "unmet", "gather_short"];

/**
 * [tokens] — усі токени [recipients]. Людина з будь-яким пристроєм листа не отримує, навіть якщо її застосунок цього
 * виду ще не знає. Розмова на двох: адресат — завжди інша сторона (організатор чи той, хто питав, — відповісти він
 * може й на сторінці події). Зміна афіші (change) — тим, хто її зберіг у застосунку, а листом — лише спільнотна подія,
 * куди записались, і її поріг.
 */
export function route(push: Routed, recipients: string[], tokens: TokenRow[]) {
  const feature = FEATURE[push.kind];
  const withDevice = new Set(tokens.map((t) => t.user_id));
  const devices = MAIL_ONLY.includes(push.kind) ? [] : tokens.filter((t) => !feature || t.features.includes(feature)).map(({ token, platform }) => ({ token, platform }));
  const mailTo = MAIL_KINDS.includes(push.kind) && (!push.change || MAILED_CHANGES.includes(push.change))
    ? recipients.filter((id) => !withDevice.has(id))
    : [];
  return { devices, mailTo };
}

export type Mail = { subject: string; html: string; text: string };

/** Листи організатору: кнопка в кабінет. */
const TO_ORGANIZER: readonly MailKind[] = ["request", "question", "proof", "hosting"];
/** Листи з фіксованим рядком замість тексту пуша (див. [mailText]): `line` — з назви події, `note` — що робити далі. */
const FIXED: Partial<Record<MailKind, { line?: (title: string) => string; note?: string }>> = {
  request: { line: (t) => `Нова заявка на «${t}»` },
  question: { line: (t) => `Вам поставили питання про «${t}»`, note: "Відповісти можна в кабінеті на poriad.app чи в застосунку «Поряд»." },
  proof: { line: (t) => `Вам надіслали скріншот оплати за «${t}»`, note: "Звірте надходження в банку й натисніть «Оплату отримано» в кабінеті." },
  // Запис з сайту: людина могла закрити вкладку, і цей лист — її шлях назад до події.
  going: { note: "Збережіть цей лист: за кнопкою подія відкриється, навіть якщо ви закрили сторінку. У застосунку «Поряд» увійдіть з цією поштою — запис уже буде там." },
  answer: {
    line: (t) => `Організатор написав вам про «${t}»`,
    note: "«Поряд» не приймає оплату й не відповідає за неї. Не переказуйте гроші, якщо сумніваєтесь в організаторі.",
  },
};

const SITE = "https://poriad.app";
const SUBJECT_MAX = 150;

// Word joiner (U+2060) після кожної крапки: «Run.Club» чи «evil.com» у назві або імені поштовий клієнт інакше робить
// посиланням у листі з нашої адреси. Людина бачить той самий текст.
export function unlink(s: string): string {
  return s.replace(/\./g, ".\u2060");
}

export function esc(s: string): string {
  return s.replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]!);
}

/**
 * [title] і [body] — заголовок і текст пуша (заголовок — назва події), [who] — імʼя організатора для «Стежити».
 * Організатору (запит, питання) — кнопка в кабінет; учаснику — на сторінку події, де можна скасувати запис.
 * Організатору — фіксованим текстом, без імені й слів запитувача: лист іде з нашої адреси, і чужий текст у ньому —
 * готовий фішинг. Ім'я він побачить у кабінеті. Так само й тому, хто питав (`answer`): слова організатора, а з ними й
 * реквізити, лишаються в розмові на сторінці події, під застереженням. Рядки від людей (назва, імена в тексті пуша)
 * у тілі листа — без посилань ([unlink]); тема лишається як є: її поштові клієнти посиланнями не роблять.
 * [lead] — наш рядок перед підказкою (поріг у листі після запису).
 */
export function mailText(kind: MailKind, eventId: string, title: string, body: string, who = "", lead = ""): Mail {
  const page = `${SITE}/e/${eventId}`;
  const fixed = FIXED[kind];
  const organizer = TO_ORGANIZER.includes(kind);
  const oneLine = (fixed?.line ? fixed.line(title) : `«${title}»: ${body}`).replace(/\s+/g, " ").trim();
  const subject = oneLine.length <= SUBJECT_MAX ? oneLine : `${oneLine.slice(0, SUBJECT_MAX - 1).trimEnd()}…`;
  [title, body, who] = [unlink(title), unlink(body), unlink(who)];
  const button = organizer ? { label: "Переглянути", url: `${SITE}/kabinet#/e/${eventId}` }
    : kind === "answer" ? { label: "Відкрити розмову", url: `${page}?ask` } : { label: "Відкрити подію", url: page };
  const notes = [lead, fixed?.note ?? ""].filter((s) => s);
  const line = fixed?.line ? fixed.line(title) : body;
  const why = organizer ? `Ви отримали цей лист, бо організовуєте «${title}».`
    : kind === "organizer" ? `Ви отримали цей лист, бо стежите за ${who || "організатором"}.`
    : kind === "declined" ? `Ви отримали цей лист, бо надіслали запит на «${title}».`
    : kind === "answer" ? `Ви отримали цей лист, бо листуєтесь з організатором «${title}» у «Поряд».`
    : `Ви отримали цей лист, бо записались на «${title}».`;
  // Скасовувати нема чого, коли запит не прийняли чи подію скасовано.
  const link = kind === "organizer" ? { label: "Не стежити", url: `${page}?unfollow` }
    : kind === "going" || kind === "approved" || kind === "promoted" || kind === "moved" ? { label: "Скасувати запис", url: page } : null;

  const text = [title, line, ...notes, `${button.label}: ${button.url}`, "", "—", why,
    ...(link ? [`${link.label}: ${link.url}`] : [])].join("\n");
  const p = (s: string, style = "") => `<p style="margin:0 0 16px;${style}">${esc(s)}</p>`;
  const html = `<!doctype html><html lang="uk"><body style="margin:0;padding:24px;background:#ffffff;color:#1a1a1a;font:16px/1.5 -apple-system,Segoe UI,Roboto,sans-serif">
<div style="max-width:520px">
${p(title, "font-size:20px;font-weight:600")}
${p(line)}
${notes.map((s) => p(s)).join("")}<p style="margin:0 0 32px"><a href="${esc(button.url)}" style="display:inline-block;padding:12px 20px;background:#1a1a1a;color:#ffffff;border-radius:8px;text-decoration:none">${esc(button.label)}</a></p>
<p style="margin:0;color:#666666;font-size:13px">${esc(why)}${link ? ` <a href="${esc(link.url)}" style="color:#666666">${esc(link.label)}</a>` : ""}</p>
</div>
</body></html>`;
  return { subject, html, text };
}

// ---- Щотижневий звіт організатору (docs/organizer-tools.md): `organizer_report` з бази → лист. Лише цифри й назви його
// ж подій, без імен людей.

export type ReportEvent = { id: string; title: string; starts_at: string; time_zone: string | null; status: string;
  views: number; views_week: number; sources: Record<string, number>; joined: number; requested: number; joined_week: number };
export type Report = { name: string; followers: number; followers_week: number; events: ReportEvent[] };

const SOURCE_NAMES: Record<string, string> = { instagram: "Instagram", threads: "Threads", telegram: "Telegram", facebook: "Facebook",
  google: "Google", app: "застосунок", poriad: "сайт «Поряд»", direct: "напряму", other: "інші сайти" };
const REPORT_EVENTS = 5;

function day(iso: string, zone: string | null): string {
  const opts: Intl.DateTimeFormatOptions = { weekday: "short", day: "numeric", month: "long", hour: "2-digit", minute: "2-digit" };
  try { return new Date(iso).toLocaleString("uk-UA", { ...opts, timeZone: zone ?? "Europe/Kyiv" }); } catch { return new Date(iso).toLocaleString("uk-UA", opts); }
}

/** Лист-звіт: тиждень разом, хто стежить, найближчі події з джерелами. Нема майбутніх подій — null (нема про що писати). */
export function reportMail(r: Report, now = Date.now()): Mail | null {
  const all = r.events ?? [];
  const upcoming = all.filter((e) => e.status === "published" && Date.parse(e.starts_at) > now).slice(0, REPORT_EVENTS);
  if (upcoming.length === 0 && !all.some((e) => e.views_week > 0 || e.joined_week > 0)) return null;
  const views = all.reduce((n, e) => n + (e.views_week || 0), 0), joins = all.reduce((n, e) => n + (e.joined_week || 0), 0);
  const fans = r.followers || 0, fresh = r.followers_week || 0;
  const count = (n: number, one: string, few: string, many: string) => `${n} ${plural(n, one, few, many)}`;
  const subject = views || joins
    ? `Ваш тиждень у «Поряд»: ${count(views, "перегляд", "перегляди", "переглядів")}, ${count(joins, "запис", "записи", "записів")}`
    : "Ваш тиждень у «Поряд»: як привести людей на подію";
  const summary = `За тиждень ваші події відкрили ${count(views, "раз", "рази", "разів")}, нових записів: ${joins}. `
    + `Стежать за вами: ${fans}${fresh ? ` (+${fresh} за тиждень)` : ""}.`;
  const nudge = views ? "" : "Сторінку події ще мало хто бачив. Поставте її посилання в біо, пост, сторіз чи чат — записатися можна просто там, а в кабінеті видно, звідки приходять.";
  const lines = upcoming.map((e) => {
    const people = (e.joined || 0) + (e.requested || 0);
    const top = Object.entries(e.sources ?? {}).filter(([, n]) => n > 0).sort((a, b) => b[1] - a[1]).slice(0, 2)
      .map(([k, n]) => `${SOURCE_NAMES[k] ?? SOURCE_NAMES.other} ${n}`).join(", ");
    return { title: unlink(e.title), facts: [day(e.starts_at, e.time_zone), count(e.views || 0, "перегляд", "перегляди", "переглядів"),
      count(people, "запис", "записи", "записів"), ...(top ? [`звідки: ${top}`] : [])].join(" · ") };
  });
  const hello = r.name ? `Вітаємо, ${unlink(r.name)}!` : "Вітаємо!";
  const button = { label: "Відкрити кабінет", url: `${SITE}/kabinet?from=report` };
  const why = "Ви отримали цей лист, бо ведете події в «Поряд».";
  const off = { label: "Вимкнути звіт", url: `${SITE}/kabinet#/account` };

  const text = [hello, summary, ...(nudge ? [nudge] : []), ...(lines.length ? ["", "Найближчі події:", ...lines.map((l) => `«${l.title}» — ${l.facts}`)] : []),
    "", `${button.label}: ${button.url}`, "", "—", why, `${off.label}: ${off.url}`].join("\n");
  const p = (s: string, style = "") => `<p style="margin:0 0 16px;${style}">${esc(s)}</p>`;
  const list = lines.length ? `${p("Найближчі події:", "font-weight:600;margin-bottom:8px")}<ul style="margin:0 0 24px;padding-left:20px">${
    lines.map((l) => `<li style="margin:0 0 8px"><b>«${esc(l.title)}»</b><br><span style="color:#666666;font-size:14px">${esc(l.facts)}</span></li>`).join("")}</ul>` : "";
  const html = `<!doctype html><html lang="uk"><body style="margin:0;padding:24px;background:#ffffff;color:#1a1a1a;font:16px/1.5 -apple-system,Segoe UI,Roboto,sans-serif">
<div style="max-width:520px">
${p(hello, "font-size:20px;font-weight:600")}
${p(summary)}
${nudge ? p(nudge) : ""}${list}<p style="margin:0 0 32px"><a href="${esc(button.url)}" style="display:inline-block;padding:12px 20px;background:#1a1a1a;color:#ffffff;border-radius:8px;text-decoration:none">${esc(button.label)}</a></p>
<p style="margin:0;color:#666666;font-size:13px">${esc(why)} <a href="${esc(off.url)}" style="color:#666666">${esc(off.label)}</a></p>
</div>
</body></html>`;
  return { subject, html, text };
}

// ---- Запит на приватну подію зі сторінки закладу чи артиста (docs/orders.md, «Листи»): організатору — сам запит, «Відповісти» в
// поштовику пише гостю (Reply-To ставить index.ts); гостю — що надіслали й звідки чекати відповідь. Текст гостя
// організатор отримує з нашої адреси, тож усі рядки від людей — без посилань ([unlink]), крім пошти гостя: вона
// підтверджена, і посиланням їй бути можна.

export type ServiceRequest = { organizer: string; requester: string; email: string; phone: string | null;
  wish_date: string | null; people: number | null; message: string; service_title: string };

function wishDay(date: string): string {
  return new Date(`${date}T12:00:00Z`).toLocaleDateString("uk-UA", { weekday: "short", day: "numeric", month: "long", timeZone: "UTC" });
}

function letter(heading: string, blocks: { text: string; style?: string }[], button: { label: string; url: string } | null, why: string) {
  const p = (s: string, style = "") => `<p style="margin:0 0 16px;${style}">${esc(s)}</p>`;
  const text = [heading, ...blocks.map((b) => b.text), ...(button ? [`${button.label}: ${button.url}`] : []), "", "—", why].join("\n");
  const html = `<!doctype html><html lang="uk"><body style="margin:0;padding:24px;background:#ffffff;color:#1a1a1a;font:16px/1.5 -apple-system,Segoe UI,Roboto,sans-serif">
<div style="max-width:520px">
${p(heading, "font-size:20px;font-weight:600")}
${blocks.map((b) => p(b.text, b.style)).join("")}${button ? `<p style="margin:0 0 32px"><a href="${esc(button.url)}" style="display:inline-block;padding:12px 20px;background:#1a1a1a;color:#ffffff;border-radius:8px;text-decoration:none">${esc(button.label)}</a></p>` : ""}
<p style="margin:0;color:#666666;font-size:13px">${esc(why)}</p>
</div>
</body></html>`;
  return { html, text };
}

export function serviceRequestMails(r: ServiceRequest): { organizer: Mail; requester: Mail } {
  const cut = (s: string) => { s = s.replace(/\s+/g, " ").trim(); return s.length <= SUBJECT_MAX ? s : `${s.slice(0, SUBJECT_MAX - 1).trimEnd()}…`; };
  const service = unlink(r.service_title);
  const facts = [
    ...(r.wish_date ? [`Коли: ${wishDay(r.wish_date)}`] : []),
    ...(r.people ? [`Скільки людей: ${r.people}`] : []),
  ];
  const message = { text: unlink(r.message), style: "white-space:pre-line;padding:12px 16px;background:#f5f5f5;border-radius:8px" };
  const phone = r.phone ? [`Телефон: ${r.phone}`] : [];

  const toOrganizer = letter(`Запит: ${service}`, [
    { text: `Від: ${unlink(r.requester)}` }, ...facts.map((text) => ({ text })), message,
    { text: [`Пошта: ${r.email}`, ...phone].join("\n"), style: "white-space:pre-line" },
    { text: "Щоб відповісти, просто відповідайте на цей лист: він піде гостю на пошту." },
  ], { label: "Усі запити", url: `${SITE}/kabinet#/orders` },
  "Ви отримали цей лист, бо додали пропозицію на свою сторінку в «Поряд». Повідомлення написав гість, ми його не перевіряємо.");

  const toRequester = letter(`Запит надіслано: ${unlink(r.organizer)}`, [
    { text: `${unlink(r.organizer)} відповість на цю пошту.` },
    { text: `Ваш запит: ${service}` }, ...facts.map((text) => ({ text })), message, ...phone.map((text) => ({ text })),
    { text: "«Поряд» не приймає оплату: про ціну й оплату домовляйтесь з організатором напряму." },
  ], null, "Ви отримали цей лист, бо надіслали запит через «Поряд».");

  return {
    organizer: { subject: cut(`Запит: ${r.service_title}`), ...toOrganizer },
    requester: { subject: cut(`Запит надіслано: ${r.organizer}`), ...toRequester },
  };
}

// ---- «Сцени» (docs/scenes.md): заявка на вільний вечір — закладу («Відповісти» пише організатору), рішення —
// організатору («Відповісти» пише закладу, Reply-To ставить index.ts). Рядки від людей — без посилань ([unlink]).

export type NightMail = { status: "new" | "accepted" | "declined"; people: number | null; message: string; organizer: string;
  organizer_email: string | null; history: { events: number; people: number; upcoming: number }; place: string;
  address: string | null; owner_email: string | null; day: string; time_from: string; time_to: string | null };

const nightWhen = (n: NightMail) => `${wishDay(n.day)}, ${n.time_from}${n.time_to ? `–${n.time_to}` : ""}`;
const cutSubject = (s: string) => { s = s.replace(/\s+/g, " ").trim(); return s.length <= SUBJECT_MAX ? s : `${s.slice(0, SUBJECT_MAX - 1).trimEnd()}…`; };

/** Що організатор уже провів у «Поряд» — заклад вирішує за цим рядком. */
export function historyLine(h: NightMail["history"]): string {
  if (!h.events && !h.upcoming) return "У «Поряд» ще не проводили подій.";
  return `У «Поряд»: ${[h.events ? `проведено подій — ${h.events}` : "", h.people ? `записалось людей — ${h.people}` : "",
    h.upcoming ? `попереду — ${h.upcoming}` : ""].filter(Boolean).join(", ")}.`;
}

export function nightRequestMail(n: NightMail): Mail {
  const when = nightWhen(n), place = unlink(n.place), who = unlink(n.organizer);
  const body = letter(`Заявка на вечір: ${who}`, [
    { text: `${when} · ${place}` }, { text: historyLine(n.history) },
    ...(n.people ? [{ text: `Скільки людей: ${n.people}` }] : []),
    { text: unlink(n.message), style: "white-space:pre-line;padding:12px 16px;background:#f5f5f5;border-radius:8px" },
    ...(n.organizer_email ? [{ text: `Пошта: ${n.organizer_email}` }] : []),
    { text: "Прийняти чи відмовити — у кабінеті. Щоб уточнити деталі, просто відповідайте на цей лист: він піде організатору." },
  ], { label: "Прийняти чи відмовити", url: `${SITE}/kabinet#/scenes` },
  "Ви отримали цей лист, бо опублікували вільний вечір у «Поряд». Повідомлення написав організатор, ми його не перевіряємо.");
  return { subject: cutSubject(`Заявка на ${when}: ${n.organizer}`), ...body };
}

export function nightDecisionMail(n: NightMail): Mail {
  const when = nightWhen(n), place = unlink(n.place);
  const why = "Ви отримали цей лист, бо подали заявку на вечір через «Поряд».";
  if (n.status === "accepted") {
    const body = letter(`Вечір ваш: ${place}`, [
      { text: when }, ...(n.address ? [{ text: `Адреса: ${unlink(n.address)}` }] : []),
      { text: "Заклад погодив вашу заявку. Створіть подію: адресу й час ми вже заповнили." },
      { text: "Деталі уточнюйте із закладом: просто відповідайте на цей лист." },
    ], { label: "Створити подію", url: `${SITE}/kabinet#/scenes` }, why);
    return { subject: cutSubject(`Вечір ваш: ${n.place}, ${when}`), ...body };
  }
  const body = letter(`${place}: цей вечір не вийде`, [
    { text: when }, { text: "Заклад не зможе прийняти вашу подію цього вечора. Подивіться інші вільні вечори." },
  ], { label: "Інші вільні вечори", url: `${SITE}/kabinet#/scenes` }, why);
  return { subject: cutSubject(`${n.place}: вечір ${when} не вийде`), ...body };
}
