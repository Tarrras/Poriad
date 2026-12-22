// Програма міста для головної: чисті рядки HTML з живої афіші. Один код на два місця: воркер вставляє Київ у готову
// сторінку для пошуковиків (worker/index.mjs, homeRoute), браузер перемальовує його для вибраного міста (js/home.js).
import { CATEGORIES, displayTitle, esc, inWhen, plural, price, timeOf, EVENTS } from "./poriad.js?v=47";

const DAY = 864e5;
const ahead = (e, now) => Date.parse(e.startsAt) > +now;
export const weekOf = (folded, now = new Date()) => folded.filter((e) => ahead(e, now) && Date.parse(e.startsAt) < +now + 7 * DAY);
const evening = (e) => Number(timeOf(new Date(e.startsAt), e.tz).slice(0, 2)) >= 17;
// Вітрина продає вечір 20–32-річним і не дейтинг (PRODUCT.md): у програмі нема дитячих ранків і «побачень».
export const OFF_BRAND = /побачен|знайомств|dating|\b\d{2}\s*[-–]\s*\d{2}\s*(рок|р\.)/i;
/** Подія для вечірньої вітрини: доросла й не дейтинг. Дитячі вистави трапляються й у музиці, й у театрі. */
export const forEvening = (e) => e.category !== "kids" && !/дітям|дітей|діток|дитяч|дитин|малят|казк/i.test(e.title) && !OFF_BRAND.test(e.title);

/** Сьогодні ввечері пусто — завтра ввечері, далі вихідні. Зустрічі, куди вже записались, першими, далі різні жанри. */
export function tonight(folded, now = new Date(), max = 8) {
  const upcoming = folded.filter((e) => ahead(e, now) && forEvening(e));
  const joined = (e) => e.origin === "community" && e.count > 0;
  const varied = (list) => {
    const sorted = [...list].sort((a, b) => joined(b) - joined(a)), seen = new Set();
    const first = sorted.filter((e) => joined(e) || (!seen.has(e.category) && seen.add(e.category)));
    return [...first, ...sorted.filter((e) => !first.includes(e))].slice(0, max).sort((a, b) => Date.parse(a.startsAt) - Date.parse(b.startsAt));
  };
  for (const [label, page, test] of [
    ["Сьогодні ввечері", "sohodni", (e) => inWhen(e, "today", now) && evening(e)],
    ["Завтра ввечері", "zavtra", (e) => inWhen(e, "tomorrow", now) && evening(e)],
    ["На вихідних", "vykhidni", (e) => inWhen(e, "weekend", now)],
  ]) {
    const got = upcoming.filter(test);
    if (got.length >= 2) return { label, page, all: got.length, events: varied(got) };
  }
  return { label: "Найближчим часом", page: "", all: upcoming.length, events: varied(upcoming.slice(0, 24)) };
}

/** Під часом — жанр; коли в програмі різні дні, ще й день: «сб, стендап». */
const under = (e, now) => {
  const genre = (CATEGORIES[e.category] ?? "").toLowerCase();
  if (inWhen(e, "today", now) || inWhen(e, "tomorrow", now)) return genre;
  return `${new Intl.DateTimeFormat("uk-UA", { timeZone: e.tz, weekday: "short" }).format(new Date(e.startsAt))}, ${genre}`;
};
/** Рядки програми: посилання на сторінку події; у браузері клік відкриває картку поверх. */
export const programRows = (events, cards, now = new Date()) => events.map((e) => {
  const card = cards.find((c) => c.id === e.id) ?? {};
  return `<li><a class="g-${esc(e.category)}" href="/e/${esc(e.id)}" data-open="${esc(e.id)}"><span class="pg-t"><b>${esc(timeOf(new Date(e.startsAt), e.tz))}</b><small>${esc(under(e, now))}</small></span>`
    + `<span class="pg-f"><b>${esc(displayTitle(e.title))}</b><span>${esc(card.place_name || card.address || CATEGORIES[e.category] || "")}</span><em>${esc(price(card) ?? "")}</em></span></a></li>`;
}).join("");

export const allText = (page, all) => page ? `Усі ${plural(all, EVENTS)}` : "Уся програма міста";
/** Слово до числа без самого числа: «подій», «події». */
export const unit = (n, forms) => plural(n, forms).replace(/^[\d\s]+/, "");
export const phoneHead = (all, label) => `<b>${all.toLocaleString("uk-UA")}</b><span>${unit(all, EVENTS)}<br>${esc(label.toLowerCase())}</span>`;
/** Те саме в екрані телефону: чотири події вечора. */
export const phoneRows = (events, cards, now = new Date()) => events.slice(0, 4).map((e) => {
  const card = cards.find((c) => c.id === e.id) ?? {};
  return `<li class="g-${esc(e.category)}"><span class="st"><b>${esc(timeOf(new Date(e.startsAt), e.tz))}</b><small>${esc(under(e, now))}</small></span>`
    + `<p><b>${esc(displayTitle(e.title))}</b><span>${esc(card.place_name || card.address || CATEGORIES[e.category] || "")}</span></p></li>`;
}).join("");

// Жанри з власною сторінкою міста; решта веде у веб-афішу з фільтром.
const PAGES = { music: ["Концерти", "kontserty"], art: ["Театр і виставки", "teatr"], comedy: ["Стендап", "standup"], kids: ["Дітям", "dityam"],
  games: ["Квізи й ігри", "kvizy", ["kyiv", "lviv", "odesa"]], tours: ["Екскурсії", "ekskursii", ["kyiv"]] };
/** Жанри тижня від найбільшого; «Дітям» останнім. Жанр з однією-двома подіями не показуємо: порожній розділ. */
export function genreLinks(week, city) {
  const count = new Map();
  for (const e of week) count.set(e.category, (count.get(e.category) ?? 0) + 1);
  return [...count].filter(([cat, n]) => n >= 3 && CATEGORIES[cat]).sort((a, b) => (a[0] === "kids") - (b[0] === "kids") || b[1] - a[1]).map(([cat, n]) => {
    const [name, page, cities] = PAGES[cat] ?? [CATEGORIES[cat]];
    const href = page && (!cities || cities.includes(city.slug)) ? `/afisha/${city.slug}/${page}` : `/afisha.html?${city.slug === "kyiv" ? "" : `city=${encodeURIComponent(city.name)}&amp;`}cat=${cat}`;
    return `<li class="g-${cat}"><a href="${href}">${esc(name)}<small aria-label="${plural(n, EVENTS)}">${n.toLocaleString("uk-UA")}</small></a></li>`;
  }).join("");
}
