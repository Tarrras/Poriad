// Політ над нічним містом — перший екран головної (DESIGN.md, «Сайт»): місто стоїть липким тлом на весь екран, прокрутка
// веде камеру від панорами до трьох справжніх подій вечора й назад до застосунку. Промені — події вибраного дня, квитки
// висять на променях. Без WebGL чи зі збоєм мапи лишаються текст і програма нижче.
import { cityOf, displayTitle, esc, inWhen, plural, price, timeOf, CATEGORIES, EVENTS, WEEKDAY_ON } from "./poriad.js?v=47";
import { ensureCards } from "./ui.js?v=47";
import { alive, still } from "./live.js?v=47";
import { nightCity, beamsOf, between } from "./city.js?v=47";
import { forEvening } from "./program.js?v=47";
import { $, $$, ahead, days, dayKey, weekday, state } from "./week.js?v=47";

const root = $("[data-flight]"), tags = $("[data-tags]"), picker = $("[data-pick]");
const legs = $$("[data-leg]"), hero = legs[0], stops = legs.slice(1, -1);
const wide = () => innerWidth > 900;
const touch = matchMedia("(pointer: coarse)").matches;

let sky = null, city = cityOf(state.city), events = [], tonight = [], day = 0, small = [], big = [], opened = performance.now(), lean = 0;

// ---- Камера
let marks = [];
function measure() {
  marks = legs.map((el) => el.offsetTop + Math.min(el.offsetHeight, innerHeight) / 2);
  sky?.wake();
}
/** Де ми в польоті: 0 — перший екран, 1…3 — події, останній — застосунок. Біля кожного камера стоїть, між ними летить. */
function where() {
  const y = scrollY - root.offsetTop + innerHeight / 2;
  let i = 0;
  while (i < marks.length - 2 && y > marks[i + 1]) i++;
  const t = Math.min(1, Math.max(0, ((y - marks[i]) / (marks[i + 1] - marks[i]) - .14) / .72));
  return i + (still ? Math.round(t) : t);
}
const panorama = () => ({ lng: city.lng, lat: city.lat - .0034, zoom: wide() ? 14.6 : 13.9, pitch: 74, bearing: -14, shift: 0, lift: wide() ? .13 : -.16 });
const TURN = [24, -58, 104];
function leg(i) {
  if (i <= 0) return panorama();
  if (i > stops.length) return { ...panorama(), zoom: wide() ? 14.1 : 13.6, pitch: 70, bearing: 64, lift: .1 };
  const e = tonight[i - 1];
  if (!e) return { ...panorama(), zoom: 14.9, bearing: TURN[i - 1] };
  return { lng: e.lng, lat: e.lat, zoom: wide() ? 16 : 15.6, pitch: 63, bearing: TURN[i - 1], shift: wide() ? .4 : 0, lift: wide() ? .16 : -.22 };
}
function view() {
  const p = where(), i = Math.floor(p), at = p === i ? leg(i) : between(leg(i), leg(i + 1), p - i);
  // Легке кружляння, поки людина не гортає: на телефоні — лише перші секунди, щоб не їсти батарею.
  const age = (performance.now() - opened) / 1000, drift = still ? 0 : touch ? Math.max(0, 1 - age / 12) : 1;
  return { ...at, bearing: at.bearing + Math.sin(age / 7) * 3.2 * drift + lean };
}
if (!touch && !still) root.addEventListener("pointermove", (event) => { lean = (event.clientX / innerWidth - .5) * 5; sky?.wake(); });

// ---- Квитки на променях
const ticket = (e, card, kind) => {
  const cost = price(card ?? {}), where = card?.place_name || card?.address || "";
  return `<a class="tag ${kind} g-${esc(e.category)}" href="/e/${esc(e.id)}" data-open="${esc(e.id)}"><span class="tag-t"><b>${esc(timeOf(new Date(e.startsAt), e.tz))}</b>`
    + `${kind === "big" ? `<small>${esc((CATEGORIES[e.category] ?? "").toLowerCase())}</small>` : ""}</span><span class="tag-f"><b>${esc(displayTitle(e.title))}</b>`
    + `${kind === "big" ? `<span>${esc(where)}</span><em>${cost ? `<i>${esc(cost)}</i>` : ""}<i data-until="${esc(e.startsAt)}"></i></em>` : ""}</span></a>`;
};
const cross = (a, b, gap = 14) => a.left < b.right + gap && a.right > b.left - gap && a.top < b.bottom + gap && a.bottom > b.top - gap;
/** Квиток стоїть корінцем на вершині променя. */
function place(el, { x, y }) {
  const w = el.offsetWidth, h = el.offsetHeight, edge = wide() ? 28 : 12;
  el.style.setProperty("translate", `${Math.round(Math.min(root.clientWidth - w - edge, Math.max(edge, x - 28)))}px ${Math.round(Math.max(wide() ? 92 : 112, y - h))}px`);
}

/** На першому екрані — кілька подій дня: лише там, де квиток не лягає на текст, слово міста чи інший квиток. */
function settle() {
  if (!sky || where() > .15) return;
  const max = wide() ? 4 : 2, taken = [$(".hero-say"), picker, $("header.bar")].map((el) => el.getBoundingClientRect());
  const word = sky.word.box();
  if (word) taken.push({ left: word.left, right: word.right, top: word.top, bottom: word.top + (word.bottom - word.top) * .72 });
  let shown = 0;
  for (const s of small) {
    const p = shown < max && sky.top(s.beam), w = s.el.offsetWidth, h = s.el.offsetHeight;
    const box = p && { left: p.x - 28, right: p.x - 28 + w, top: p.y - h, bottom: p.y };
    s.on = Boolean(box) && box.left > 12 && box.right < innerWidth - 12 && !taken.some((t) => cross(box, t));
    if (s.on) { taken.push(box); shown += 1; }
  }
}
function follow() {
  const p = where(), near = Math.round(p);
  if (root.dataset.at !== String(near)) root.dataset.at = near;
  sky.word.alpha = Math.max(0, 1 - p * 3.2);
  for (const s of small) {
    const at = s.on && p < .3 && sky.top(s.beam);
    if (at) place(s.el, at);
    s.el.classList.toggle("on", Boolean(at));
  }
  big.forEach((s, i) => {
    const on = near === i + 1 && Math.abs(p - near) < .22, at = on && sky.top(s.beam);
    if (at) place(s.el, at);
    s.el.classList.toggle("on", Boolean(at));
    s.el.tabIndex = on ? 0 : -1;
  });
}

// ---- День: промені, квитки й речення
const onDay = (d) => { const key = dayKey(Date.now() + d * 864e5); return events.filter((e) => dayKey(Date.parse(e.startsAt), e.tz) === key); };
const spoken = (d) => (d === 0 ? "сьогодні" : d === 1 ? "завтра" : WEEKDAY_ON[(new Date(dayKey(Date.now() + d * 864e5)).getUTCDay() + 6) % 7].toLowerCase());
async function show(d) {
  day = d;
  const list = onDay(d);
  $("[data-count]").textContent = plural(list.length, EVENTS);
  $("[data-when]").textContent = spoken(d);
  for (const b of picker.children) b.setAttribute("aria-pressed", String(Number(b.dataset.d) === d));
  if (!sky) return;
  const near = tonight.filter(Boolean), beams = beamsOf([...list, ...near.filter((e) => !list.some((x) => x.id === e.id))]);
  sky.light(beams);
  const beamAt = (e) => beams.find((b) => b.events.some((x) => x.id === e.id));
  // По одному квитку на жанр, далі решта: на панорамі видно, що події різні.
  const seen = new Set(), fit = list.filter((e) => e.lat != null && forEvening(e));
  const first = fit.filter((e) => !seen.has(e.category) && seen.add(e.category));
  const chosen = [...first, ...fit.filter((e) => !first.includes(e))].slice(0, 14);
  const cards = await ensureCards(near.map((e) => e.id)).catch(() => []);
  if (day !== d) return;
  tags.innerHTML = chosen.map((e) => ticket(e, null, "small")).join("") + near.map((e) => ticket(e, cards.find((c) => c.id === e.id), "big")).join("");
  const els = [...tags.children];
  small = chosen.map((e, i) => ({ el: els[i], beam: beamAt(e), on: false }));
  // Біля самої події вершина променя за краєм кадру: квиток висить нижче, над дахом.
  big = near.map((e, i) => ({ el: els[chosen.length + i], beam: { ...beamAt(e), height: 120 } }));
  alive();
  sky.wake();
  setTimeout(settle, still ? 60 : 900);
}
picker.addEventListener("click", (click) => {
  const b = click.target.closest("[data-d]");
  if (b) show(Number(b.dataset.d));
});

/** Три події для польоту: різні жанри й різні місця, щоб камера справді летіла. */
function choose(program) {
  const far = (a, b) => Math.hypot((a.lng - b.lng) * .64, a.lat - b.lat) > .004;
  const spots = [...program, ...events.filter((e) => inWhen(e, "today") || inWhen(e, "tomorrow"))].filter((e) => e.lat != null && forEvening(e));
  const out = [];
  for (const strict of [true, false]) for (const e of spots) {
    if (out.length < stops.length && !out.includes(e) && out.every((x) => far(x, e) && (!strict || x.category !== e.category))) out.push(e);
  }
  return out;
}

/** Мапа вантажиться одразу, ще до афіші: поки йде запит, місто вже видно. */
export async function boot() {
  root.dataset.city = city.slug;
  measure();
  new ResizeObserver(() => { measure(); settle(); }).observe(root);
  if (navigator.connection?.saveData) return;
  try {
    sky = await nightCity($("[data-sky]"), { lng: city.lng, lat: city.lat }, view);
  } catch (error) { console.warn("city", error); return; }
  sky.onFrame(follow);
  sky.word.set(city.name.toUpperCase(), panorama(), { wide: wide() ? .47 : .86, high: wide() ? .36 : .2 });
  root.classList.add("live");
  if (events.length) show(day);
}
export function setCity(next) {
  if (next.name === city.name) return;
  city = next;
  root.dataset.city = city.slug;
  events = []; tonight = []; small = []; big = [];
  tags.innerHTML = "";
  if (!sky) return;
  sky.move({ lng: city.lng, lat: city.lat });
  sky.light([]);
  sky.word.set(city.name.toUpperCase(), panorama(), { wide: wide() ? .47 : .86, high: wide() ? .36 : .2 });
}
/** `week` — афіша тижня міста, `program` — події вечора з програми нижче. */
export function setWeek(week, program) {
  events = week.filter(ahead);
  tonight = choose(program);
  const list = days(events);
  picker.innerHTML = list.map((d, i) => `<button type="button" data-d="${i}" aria-pressed="false"><span>${i === 0 ? "сьогодні" : esc(weekday(d.at, "short"))}</span><b>${d.n.toLocaleString("uk-UA")}</b></button>`).join("");
  // Пізно ввечері на сьогодні вже порожньо — показуємо перший день, де є куди піти.
  return show(Math.max(0, list.findIndex((d) => d.n >= 3)));
}
