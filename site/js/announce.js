// Речення організатора → поля події, у браузері й без мережі: «Мафія в п’ятницю о 19:00, Дерибасівська 10, 10 людей».
// Живить сторінку-прев'ю на головній і «Організаторам» (js/maker.js); довгий анонс точніше розбере кабінет
// (`parse-announcement`). Чого не впізнали, лишаємо порожнім: вигаданої дати чи адреси тут бути не може.
import { CITIES, displayTitle } from "./poriad.js?v=60";

const TZ = "Europe/Kyiv";
const B = "(?<![\\p{L}\\p{N}])", E = "(?![\\p{L}\\p{N}])", APO = "['’ʼ`´]?";
const re = (source, flags = "iu") => new RegExp(source, flags);

// Неділя — 0, як getUTCDay. Закінчення перелічені: «серед людей» — не середа.
const WEEKDAYS = ["неділ(?:я|ю|і|ями|ях)", "понеділ(?:ок|ка|ками|ках)", "вівтор(?:ок|ка|ками|ках)", "серед(?:а|у|и|ами|ах)",
  "четвер(?:г|га|гами|гах)?", `п${APO}ятниц(?:я|ю|і|ями|ях)`, "субот(?:а|у|и|ами|ах)"];
const MONTHS = ["січ", "лют", "берез", "квіт", "трав", "черв", "лип", "серп", "верес", "жовт", "листопад", "груд"];

// Перший збіг перемагає, тож вужче стоїть раніше: «пробіжка з кавою» — спорт, а не їжа.
const GENRES = [
  ["comedy", "стендап|stand-?up|відкрит\\p{L}* мікрофон|open mic|імпров"],
  ["kids", "дітей|дітям|дитяч|малюк"],
  ["games", `мафі|квіз|quiz|настол|шахи|шахов|покер|днд|d&d|рольов|бункер|ігротек|ігров|гр[аиу]${E}`],
  ["sport", `пробіж|забіг|біг${E}|йог[аиу]|футбол|волейбол|баскетбол|теніс|падел|тренуван|сквош|велопро`],
  ["outdoors", "похід|походу|пікнік|хайк|кемпінг|каяк|прогулянк"],
  ["tours", "екскурс"],
  ["conference", "лекці|мітап|meetup|конференц|воркшоп|workshop|нетворк|хакатон|семінар"],
  ["social", "книжков|розмовн|клуб"],
  ["music", "концерт|джем|акусти|діджей|dj|вечірк|караоке|квартирник|хор|співа"],
  ["food", "дегустац|вечер[яі]|кулінар|вин[ао]|пив[ао]|бранч|сніданок|кав[аиу]"],
  ["art", "майстер-?\\s?клас|керам|малю|скетч|живопис|вистав|театр|фото|поез|кіно|фільм|ліпл"],
];

const pad = (n) => String(n).padStart(2, "0");
/** Календарний день у Києві + `plus` днів, рядком YYYY-MM-DD. */
function day(now, plus = 0) {
  const [y, m, d] = new Intl.DateTimeFormat("en-CA", { timeZone: TZ, year: "numeric", month: "2-digit", day: "2-digit" }).format(now).split("-").map(Number);
  return new Date(Date.UTC(y, m - 1, d + plus)).toISOString().slice(0, 10);
}
const clock = (now) => new Intl.DateTimeFormat("en-GB", { timeZone: TZ, hour: "2-digit", minute: "2-digit" }).format(now);
/** Справжня дата року `y`: «31 лютого» — ні. */
function dateOf(y, m, d) {
  const at = new Date(Date.UTC(y, m - 1, d));
  return at.getUTCMonth() === m - 1 && at.getUTCDate() === d ? at.toISOString().slice(0, 10) : null;
}

export function parseEvent(raw, now = new Date()) {
  const out = { title: "", category: "", city: "", address: "", date: "", time: "", capacity: null, price: "", weekly: false };
  let text = String(raw ?? "").replace(/\p{Extended_Pictographic}|️|‍|#[\p{L}\p{N}_]+/gu, " ");
  const whole = text;
  // Розпізнане виймаємо з тексту: решта — назва й адреса.
  const take = (source, use) => {
    const m = text.match(re(source));
    if (!m || use(m) === false) return false;
    text = `${text.slice(0, m.index)}\u0001${text.slice(m.index + m[0].length)}`;
    return true;
  };

  take(`${B}(\\d{1,4})\\s*(?:людей|людини|люди|місць|місця|місце|осіб|учасник\\p{L}*|гравц\\p{L}*|чоловік)${E}`, (m) => { out.capacity = Number(m[1]) || null; })
    || take(`${B}(?:місць|людей)\\s*(?:(?:лише|всього|до|[:—–-])\\s*)+(\\d{1,4})(?!\\d|[:./]\\d|\\s*(?:грн|₴|год|${MONTHS.join("|")}))`, (m) => { out.capacity = Number(m[1]) || null; });
  take(`(?:${B}(?:вхід|внесок|квиток|ціна)\\s*[:—–-]?\\s*)?${B}(\\d{2,5})\\s*(?:грн|гривень|гривні|₴|uah)\\.?`, (m) => { out.price = m[1]; });

  const at = "(?:(?:початок|старт)\\s*)?(?:об?\\s+)?";
  const time = (h, min) => (h < 24 && min < 60 ? void (out.time = `${pad(h)}:${pad(min)}`) : false);
  // «19:00», «о 19.30»; «28.12» — дата, а не час.
  take(`${B}${at}(\\d{1,2}):(\\d{2})(?:\\s*[-–—]\\s*\\d{1,2}[:.]\\d{2})?${E}`, (m) => time(+m[1], +m[2]))
    || take(`${B}(?:початок|об?)\\s+(\\d{1,2})\\.(\\d{2})${E}`, (m) => time(+m[1], +m[2]));

  const year = Number(day(now).slice(0, 4));
  const future = (m, d) => { const same = dateOf(year, m, d); return same && same >= day(now) ? same : dateOf(year + 1, m, d); };
  const dated = take(`${B}(\\d{1,2})\\s+(${MONTHS.join("|")})\\p{L}*`, (m) => {
    const found = future(MONTHS.indexOf(m[2].toLowerCase()) + 1, +m[1]);
    return found ? void (out.date = found) : false;
  }) || take(`${B}(\\d{1,2})[./](\\d{1,2})(?:[./](\\d{4}|\\d{2}))?${E}`, (m) => {
    const y = m[3] ? Number(m[3].length === 2 ? `20${m[3]}` : m[3]) : null;
    const found = y ? dateOf(y, +m[2], +m[1]) : future(+m[2], +m[1]);
    return found ? void (out.date = found) : false;
  });
  // Час, що лишився: «19.00» (місяця 00 нема), «о 19», «о 7 вечора».
  if (!out.time) take(`${B}${at}(\\d{1,2})\\.(\\d{2})${E}`, (m) => time(+m[1], +m[2]))
    || take(`${B}об?\\s+(\\d{1,2})(?:\\s*год\\p{L}*\\.?)?(?:\\s+(ранку|дня|вечора))?${E}`, (m) => time(+m[1] < 12 && /дня|вечора/i.test(m[2] ?? "") ? +m[1] + 12 : +m[1], 0));

  if (!dated) take(`${B}(?:сьогодні|завтра|післязавтра)(?:\\s+(?:вранці|вдень|ввечері|увечері))?${E}`, (m) => {
    out.date = day(now, /^після/i.test(m[0]) ? 2 : /^завтра/i.test(m[0]) ? 1 : 0);
  });
  // День тижня — найближчий, що ще не минув. «Щоп’ятниці», «кожної середи», «по суботах» — ще й щотижня.
  take(`${B}(?:(що|кожн\\p{L}+\\s+|по\\s+)|(?:у|в|на)\\s+)?(?:(?:цю|цей|цієї|найближч\\p{L}+)\\s+)?(${WEEKDAYS.join("|")})${E}`, (m) => {
    out.weekly = Boolean(m[1]) || /(?:ями|ами)$/i.test(m[2]);
    if (out.date) return;
    const want = WEEKDAYS.findIndex((w) => re(`^${w}$`).test(m[2]));
    const today = new Date(`${day(now)}T00:00:00Z`).getUTCDay();
    let plus = (want - today + 7) % 7;
    if (!plus && out.time && out.time <= clock(now)) plus = 7;
    out.date = day(now, plus);
  });
  if (take(`${B}щотижня${E}`, () => {})) out.weekly = true;

  for (const city of CITIES) {
    if (take(`${B}(?:(?:у|в|м\\.)\\s*)?(?:${city.name}|${city.in})${E}`, () => { out.city = city.name; })) break;
  }

  // «Дерибасівська, 10» — одна адреса, а не два шматки.
  text = text.replace(/(\p{L}),\s*(\d{1,3}\s?[а-яіїє]?)(?=\s*(?:[,.;\n\u0001]|$))/giu, "$1 $2");
  const parts = text.split(/[,;\n|•·\u0001]+|(?<!(?<!\p{L})(?:вул|просп|пл|пров|бульв|ім|м))[.!?]+(?:\s|$)/iu).map(trim).filter(Boolean);
  let [title = "", ...rest] = parts;
  const STREET = `${B}(?:вул(?:иц\\p{L}*|\\.)?|просп(?:ект\\p{L}*|\\.)?|площ\\p{L}*|пл\\.|пров(?:ул\\p{L}*|\\.)?|бульв(?:ар\\p{L}*|\\.)?|набережн\\p{L}*|узвіз)`;
  const VENUE = `^(?:📍|адреса|місце|де)?[:\\s]*(?:(?:у|в|на)\\s+)?(?:бар|паб|кафе|кав${APO}ярн|клуб|студі|бібліотек|антикафе|коворкінг|хаб|лофт|галере|ресторан|книгарн|парк)`;
  const place = (part) => re(STREET).test(part) || re(VENUE).test(part) || /^(?:[ув]\s+|на\s+)?\p{Lu}[\p{L}’'ʼ-]+(?:\s\p{L}[\p{L}’'ʼ-]+){0,2}\s\d{1,3}\s?[а-яіїє]?$/u.test(part);
  out.address = trim((rest.find(place) ?? "").replace(/^(?:адреса|місце|де)[:\s]+/iu, "").replace(/^(?:на|[ув])\s+(?=\p{Lu})/u, ""));
  if (!out.address) {
    // Усе одним реченням: «Мафія на Дерибасівській 10».
    const tail = title.match(/\s(?:на|у|в)\s+(\p{Lu}[\p{L}’'ʼ-]+(?:\s\p{Lu}[\p{L}’'ʼ-]+)?\s\d{1,3}\s?[а-яіїє]?)$/u);
    if (tail) { out.address = tail[1]; title = trim(title.slice(0, tail.index)); }
  }
  title = displayTitle(title.slice(0, 120));
  out.title = title && title[0].toLocaleUpperCase("uk") + title.slice(1);
  out.category = GENRES.find(([, words]) => re(`${B}(?:${words})`).test(`${out.title} `))?.[0] ?? GENRES.find(([, words]) => re(`${B}(?:${words})`).test(whole))?.[0] ?? "";
  return out;
}

/** Зайві краї шматка: пробіли, тире й прийменник, що лишився від вийнятої дати чи часу. */
function trim(part) {
  let out = part.replace(/\s+/g, " ").trim(), was;
  do {
    was = out;
    out = out.replace(/^[\s\-–—:,.*"«»]+(?=[^«]*$)|[\s\-–—:,(*]+$/gu, "").replace(/(?:^|\s)(?:в|у|о|об|на|з|і|й|та|по|до|від)$/iu, "").trim();
  } while (out !== was);
  return out;
}

/** Довгий текст розбирає кабінет: у ньому адреса, опис і ціна стоять де завгодно. */
export const isLong = (text) => text.trim().length > 160 || /\S\s*\n\s*\S/.test(text.trim());

/** Поля → чернетка кабінету (`blank()` у kabinet.js доповнить решту). Кінець — за дві години, як у редакторі. */
export function seedDraft(raw, city, now = new Date()) {
  const e = parseEvent(raw, now);
  const end = e.date && e.time ? new Date(Date.parse(`${e.date}T${e.time}:00Z`) + 2 * 36e5).toISOString() : "";
  return {
    title: e.title, description: raw.trim().slice(0, 5000), category: e.category || null, city: e.city || city, address: e.address,
    startDate: e.date, startTime: e.time, endDate: end.slice(0, 10), endTime: end.slice(11, 16),
    ...(e.capacity ? { capacity: e.capacity } : {}), ...(e.price ? { price: e.price, paid: true } : {}), ...(e.weekly ? { repeat: true } : {}),
  };
}
