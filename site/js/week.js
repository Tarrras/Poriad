// Спільне для головної й «Організаторам» (DESIGN.md, «Сайт»): поява розділів, афіша тижня міста й вибір міста.
import { discoverWeek, fold, soonFirst, CITIES, CATEGORIES } from "./poriad.js?v=59";
import { remember, savedCity } from "./ui.js?v=59";

export const $ = (selector) => document.querySelector(selector);
export const $$ = (selector) => [...document.querySelectorAll(selector)];
export const calm = matchMedia("(prefers-reduced-motion: reduce)").matches;
const DAY = 864e5;

/** Розділи [data-slide]: клас in, коли розділ уперше виглянув знизу (home.css піднімає його вміст). */
export function slides() {
  const seen = new IntersectionObserver((list) => list.forEach(({ target, isIntersecting }) => {
    if (isIntersecting) { target.classList.add("in"); seen.unobserve(target); }
  }), { rootMargin: "0px 0px -12% 0px" });
  $$("[data-slide]").forEach((s) => seen.observe(s));
}

// ---- Афіша тижня міста
export const entries = new Map();
export const ahead = (e) => Date.parse(e.startsAt) > Date.now();
export const dayKey = (ms, tz = "Europe/Kyiv") => new Intl.DateTimeFormat("en-CA", { timeZone: tz, year: "numeric", month: "2-digit", day: "2-digit" }).format(ms);
const indexes = new Map();
export async function cityIndex(name) {
  if (!indexes.has(name)) {
    const { index, cards } = await discoverWeek(name);
    remember(cards);
    const folded = soonFirst(fold(index)).filter((e) => CATEGORIES[e.category]);
    folded.forEach((e) => entries.set(e.id, e));
    indexes.set(name, folded);
  }
  return indexes.get(name);
}
export function days(week) {
  const out = Array.from({ length: 7 }, (_, i) => ({ key: dayKey(Date.now() + i * DAY), at: Date.now() + i * DAY, n: 0 }));
  for (const e of week) { const d = out.find((x) => x.key === dayKey(Date.parse(e.startsAt), e.tz)); if (d) d.n += 1; }
  return out;
}
export const weekday = (ms, form = "long") => new Intl.DateTimeFormat("uk-UA", { timeZone: "Europe/Kyiv", weekday: form }).format(ms);

// ---- Місто: з минулого візиту або Київ. Слово міста в реченні — сам перемикач (button[data-city-name] + [data-cities]).
export const state = { city: CITIES.some((c) => c.name === savedCity.get()) ? savedCity.get() : "Київ" };
export function cityPicker(onChange) {
  const pop = $("[data-cities]");
  pop.innerHTML = CITIES.map((c) => `<button type="button" data-city="${c.name}">${c.name}</button>`).join("");
  pop.addEventListener("click", (event) => {
    const city = event.target.closest("[data-city]")?.dataset.city;
    if (!city) return;
    pop.hidePopover?.();
    if (city !== state.city) { state.city = city; savedCity.set(city); onChange(); }
  });
  // Без Popover API (Safari до 17) — те саме меню атрибутом hidden.
  if (!HTMLElement.prototype.showPopover) {
    pop.hidden = true;
    $("[data-city-name]").addEventListener("click", () => { pop.hidden = !pop.hidden; });
    pop.addEventListener("click", () => { pop.hidden = true; });
  }
}
/** «у Києві», «в Одесі». */
export const inCity = (city) => `${/^[АЕЄИІЇОУЮЯ]/.test(city.name) ? "в" : "у"} ${city.in}`;
export function markCity(city) {
  $$("[data-city-name]").forEach((el) => { el.textContent = el.dataset.cityName === "in" ? city.in : city.name; });
  $$("[data-city]").forEach((b) => b.setAttribute("aria-pressed", b.dataset.city === city.name));
}
