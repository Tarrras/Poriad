// Програма міста для головної: чисті рядки HTML з живої афіші. Один код на два місця: воркер вставляє Київ у готову
// сторінку для пошуковиків (worker/index.mjs, homeRoute), браузер перемальовує його для вибраного міста (js/home.js).
import { CATEGORIES, dayLabel, displayTitle, esc, inWhen, plural, price, timeOf, EVENTS } from "./poriad.js?v=60";

const DAY = 864e5;
const ahead = (e, now) => Date.parse(e.startsAt) > +now;
/** Годинник події — київський. Чужий пояс у нашому місті — подію завели з телефона за кордоном, і її «19:00» тут глупа ніч. */
const ourClock = (e) => timeOf(new Date(e.startsAt), e.tz) === timeOf(new Date(e.startsAt), "Europe/Kyiv");
export const weekOf = (folded, now = new Date()) => folded.filter((e) => ahead(e, now) && Date.parse(e.startsAt) < +now + 7 * DAY && ourClock(e));
const evening = (e) => Number(timeOf(new Date(e.startsAt), e.tz).slice(0, 2)) >= 17;
// Вітрина продає вечір 20–32-річним і не дейтинг (PRODUCT.md): у програмі нема дитячих ранків і «побачень».
export const OFF_BRAND = /побачен|знайомств|dating|\b\d{2}\s*[-–]\s*\d{2}\s*(рок|р\.)/i;
/** Подія для вечірньої вітрини: доросла й не дейтинг. Дитячі вистави трапляються й у музиці, й у театрі. */
export const forEvening = (e) => ourClock(e) && e.category !== "kids" && !/дітям|дітей|діток|дитяч|дитин|малят|казк/i.test(e.title) && !OFF_BRAND.test(e.title);

/** Зустрічі, куди вже записались, першими, далі різні жанри. */
function varied(list, max = 8) {
  const joined = (e) => e.origin === "community" && e.count > 0, seen = new Set();
  const sorted = [...list].sort((a, b) => joined(b) - joined(a));
  const first = sorted.filter((e) => joined(e) || (!seen.has(e.category) && seen.add(e.category)));
  return [...first, ...sorted.filter((e) => !first.includes(e))].slice(0, max).sort((a, b) => Date.parse(a.startsAt) - Date.parse(b.startsAt));
}
/** Сьогодні ввечері майже пусто — завтра ввечері, далі вихідні: дві події виглядають як порожнє місто. */
export function tonight(folded, now = new Date()) {
  const upcoming = folded.filter((e) => ahead(e, now) && forEvening(e));
  for (const [label, page, test] of [
    ["Сьогодні ввечері", "sohodni", (e) => inWhen(e, "today", now) && evening(e)],
    ["Завтра ввечері", "zavtra", (e) => inWhen(e, "tomorrow", now) && evening(e)],
    ["На вихідних", "vykhidni", (e) => inWhen(e, "weekend", now)],
  ]) {
    const got = upcoming.filter(test);
    if (got.length >= 3) return { label, page, all: got.length, events: varied(got) };
  }
  return { label: "Найближчим часом", page: "", all: upcoming.length, events: varied(upcoming.slice(0, 24)) };
}

/** День події словом для речення «Куди піти …»: «сьогодні», «завтра», «в суботу», «у вівторок». */
export const dayWord = (e, now = new Date()) => dayLabel(new Date(e.startsAt), e.tz, now).toLowerCase().replace(/^у (?!в)/, "в ");
/** Програма дня, який вибрала людина; `list` — усі його події. Увечері майже порожньо — показуємо весь день. */
export function dayProgram(list, now = new Date()) {
  const adult = list.filter(forEvening), own = adult.length ? adult : list, late = own.filter(evening);
  const got = late.length >= 2 ? late : own, day = dayLabel(new Date(list[0].startsAt), list[0].tz, now);
  return { label: got === late ? `${day} ввечері` : day, page: { Сьогодні: "sohodni", Завтра: "zavtra" }[day] ?? "", all: got.length, events: varied(got) };
}

/** Під часом — жанр; коли в програмі різні дні, ще й день: «сб, стендап». */
const under = (e, now) => {
  const genre = (CATEGORIES[e.category] ?? "").toLowerCase();
  if (inWhen(e, "today", now) || inWhen(e, "tomorrow", now)) return genre;
  return `${new Intl.DateTimeFormat("uk-UA", { timeZone: e.tz, weekday: "short" }).format(new Date(e.startsAt))}, ${genre}`;
};
/** Рядки програми: посилання на сторінку події; у браузері клік відкриває картку поверх. */
export const programRows = (events, cards, now = new Date(), sub = under) => events.map((e) => {
  const card = cards.find((c) => c.id === e.id) ?? {};
  return `<li><a class="g-${esc(e.category)}" href="/e/${esc(e.id)}" data-open="${esc(e.id)}"><span class="pg-t"><b>${esc(timeOf(new Date(e.startsAt), e.tz))}</b><small>${esc(sub(e, now))}</small></span>`
    + `<span class="pg-f"><b>${esc(displayTitle(e.title))}</b><span>${esc(card.place_name || card.address || CATEGORIES[e.category] || "")}</span><em>${esc(price(card) ?? "")}</em></span></a></li>`;
}).join("");

/** Посилання на сторінку дня — без числа: там увесь день, а в програмі лише вечір, і різні числа поруч читались як помилка. */
export const allText = (page) => ({ sohodni: "Афіша на сьогодні", zavtra: "Афіша на завтра", vykhidni: "Афіша на вихідні" })[page] ?? "Афіша міста";
/** Слово до числа без самого числа: «подій», «події». */
export const unit = (n, forms) => plural(n, forms).replace(/^[\d\s]+/, "");
// Жанри з власною сторінкою міста; решта веде у веб-афішу з фільтром.
const PAGES = { music: ["Концерти", "kontserty"], art: ["Театр і виставки", "teatr"], comedy: ["Стендап", "standup"], kids: ["Дітям", "dityam"],
  games: ["Квізи й ігри", "kvizy", ["kyiv", "lviv", "odesa"]], tours: ["Екскурсії", "ekskursii", ["kyiv"]] };
/** Сторінка жанру в місті, а де її нема — веб-афіша з фільтром. */
export function genreHref(cat, city) {
  const [, page, cities] = PAGES[cat] ?? [];
  return page && (!cities || cities.includes(city.slug)) ? `/afisha/${city.slug}/${page}` : `/afisha.html?${city.slug === "kyiv" ? "" : `city=${encodeURIComponent(city.name)}&amp;`}cat=${cat}`;
}
/** Жанри тижня від найбільшого; «Дітям» останнім. Жанр з однією-двома подіями не показуємо: порожній розділ. */
export function genreLinks(week, city) {
  const count = new Map();
  for (const e of week) count.set(e.category, (count.get(e.category) ?? 0) + 1);
  return [...count].filter(([cat, n]) => n >= 3 && CATEGORIES[cat]).sort((a, b) => (a[0] === "kids") - (b[0] === "kids") || b[1] - a[1]).map(([cat, n]) =>
    `<li class="g-${cat}"><a href="${genreHref(cat, city)}">${esc(PAGES[cat]?.[0] ?? CATEGORIES[cat])}<small aria-label="${plural(n, EVENTS)}">${n.toLocaleString("uk-UA")}</small></a></li>`).join("");
}

/** День події на квитку: «сьогодні», «завтра», «четвер». */
export const moodDay = (e, now) => inWhen(e, "today", now) ? "сьогодні" : inWhen(e, "tomorrow", now) ? "завтра"
  : new Intl.DateTimeFormat("uk-UA", { timeZone: e.tz, weekday: "long" }).format(new Date(e.startsAt));
