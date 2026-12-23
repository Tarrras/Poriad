// Сцени головної: що стоїть у кадрі «Одного вечора» і як воно рухається (рушій — js/film.js). Квитки, мітки, ціни й числа
// справжні, з афіші вибраного міста. Імена й переписка — приклад, і підпис про це стоїть у самому кадрі.
import { CATEGORIES, displayTitle, esc, price, timeOf, EVENTS } from "./poriad.js?v=57";
import { forEvening, moodDay, unit } from "./program.js?v=57";
import { icon, cards, ensureCards } from "./ui.js?v=57";
import { $, $$, calm, inCity } from "./week.js?v=57";
import { start, pose, cue, each, clearFilm, sample, css, tall } from "./film.js?v=57";

export const el = (html) => { const t = document.createElement("template"); t.innerHTML = html.trim(); return t.content.firstElementChild; };
const clock = (e) => timeOf(new Date(e.startsAt), e.tz);
const place = (e) => cards.get(e.id)?.place_name || cards.get(e.id)?.address || "";
const cost = (e) => { const c = cards.get(e.id); return c ? price(c) ?? "" : ""; };
const world = $("[data-world]");
// Комендантська міста — як у public.city_curfews; укриття застосунок знає лише в Києві (дані КМДА).
const CURFEW = { Київ: 1 };
export const lerp = (a, b, x) => a + (b - a) * x, clamp = (v) => Math.min(1, Math.max(0, v));

// ---- Небо: [момент, зеніт, верх, обрій, світло]
const SKY = [
  [0, "2B1E4F", "8A3F6B", "EE7B4E", "FFC46B"], [1.3, "281C4C", "7A3A6C", "E06A55", "FFB062"], [2.6, "15132F", "2F2558", "7D4470", "C9705C"],
  [4.4, "12122C", "272350", "5E3A6E", "B0606A"], [5.6, "1B1840", "44306A", "A04F72", "E58A66"], [7, "0F1230", "232A58", "4B4582", "8C6A9C"],
  [8.2, "080A18", "10142C", "1C2246", "3A3560"], [9.6, "0B0A16", "17132C", "3A2348", "8A4A4E"], [10.8, "1D1638", "5B2F5E", "C9604F", "FFB763"],
];

// ---- Квиток: лице з назвою, корінець з годиною, зі звороту — колір жанру
export const ticket = (e, tag = "a") => `<${tag} class="tk g-${esc(e.category)}"${tag === "a" ? ` href="/e/${esc(e.id)}" data-open="${esc(e.id)}" tabindex="-1"` : ""}><span class="tk-f"><span class="tk-face"><i>${esc(CATEGORIES[e.category])}</i>`
  + `<b>${esc(displayTitle(e.title))}</b><small>${esc(place(e))}</small></span><span class="tk-stub"><b>${esc(clock(e))}</b><small>${esc(moodDay(e))}</small></span></span>`
  + `<span class="tk-b"><b>${esc(CATEGORIES[e.category])}</b>${icon(e.category)}</span></${tag}>`;

/** Квитки для кільця: вечірні, різних назв, жанри по черзі, короткі назви — щоб їх можна було прочитати на льоту. */
export function ringOf(week, n) {
  const seen = new Set(), by = new Map();
  for (const e of week) {
    const name = displayTitle(e.title).toLowerCase();
    if (!forEvening(e) || name.length > 46 || seen.has(name) || Number(clock(e).slice(0, 2)) < 16) continue;
    seen.add(name);
    by.set(e.category, [...(by.get(e.category) ?? []), e]);
  }
  const out = [], rows = [...by.values()];
  for (let i = 0; out.length < n && rows.some((r) => r.length > i); i++) for (const r of rows) if (r[i] && out.length < n) out.push(r[i]);
  return out;
}

// ---- Телефон. Екрани намальовані розміткою, а не знімком: вони міняються просто в кадрі.
const bar = `<div class="ph-st"><b data-clock>17:42</b><i class="isle"></i><span><svg viewBox="0 0 18 12"><path d="M1 8h2v3H1zM5.500 6h2v5h-2zM10 3.500h2V11h-2zM14.500 1h2v10h-2z"/></svg><svg viewBox="0 0 26 12"><rect x=".5" y=".5" width="21" height="11" rx="3.500" fill="none" stroke="currentColor" opacity=".4"/><rect x="2" y="2" width="18" height="8" rx="2"/><path d="M23 4v4c1-.3 1.500-1 1.500-2S24 4.300 23 4z" opacity=".5"/></svg></span></div>`;
const tabs = (on) => `<div class="tb"><span>${["home:Головна", "map:Мапа", "ticket:Мої події", "person:Профіль"].map((t, i) => { const [n, l] = t.split(":"); return `<em${i === on ? ' class="on"' : ""}>${icon(n)}${l}</em>`; }).join("")}</span><b>${icon("plus")}</b></div>`;
const row = (e) => `<div class="rt g-${esc(e.category)}"><span><b>${esc(clock(e))}</b><small>${esc(moodDay(e))}</small></span><p><b>${esc(displayTitle(e.title))}</b><small>${esc(place(e))}</small><em>${esc(cost(e))}</em></p></div>`;

/** Корпус телефона з товщиною; `screens` — екрани .sc, котрий видно, каже клас на корпусі. */
export const shell = (screens) => el(`<div class="phone" aria-hidden="true"><i class="ph-sh"></i>${"<i class='ph-e'></i>".repeat(7)}<div class="ph-b"><div class="scr" data-ui>${screens}${bar}<i class="hi"></i></div><i class="gl"></i></div></div>`);
const phone = () => shell(`<div class="sc sc-home"><div class="hm" data-hm></div>${tabs(0)}</div><div class="sc sc-map" data-scmap></div><div class="sc sc-event" data-ev></div><div class="sc sc-lock" data-lock></div><div class="sc sc-night" data-night></div>`);

const pane = (n, label, list) => `<div class="pane"><div class="h-big"><p><b data-roll="${n}">0</b><span>${esc(unit(n, EVENTS))}<br>${esc(label.toLowerCase())}</span></p>${row(list[0])}</div><p class="h-h">У місті</p>${list.slice(1, 6).map(row).join("")}</div>`;
const homeScreen = (city, first, list, rest) => `<p class="h-city">${esc(city.name)}<svg viewBox="0 0 14 9"><path d="m1.500 1.500 5.500 5.500 5.500-5.500"/></svg><i>${icon("search")}</i></p>
  <p class="h-tabs"><b>Афіша</b><span>Від людей</span></p><p class="h-chips" data-on="${first.label.startsWith("Завтра") ? 1 : 0}"><span>Сьогодні</span><span>Завтра</span><span>Вихідні<i class="dot"></i></span></p>
  <div class="panes">${pane(first.all, first.label, list)}${rest.length > 5 ? pane(rest.length, "на вихідних", rest) : ""}</div>`;

const eventScreen = (e) => `<div class="e-top"><i>${icon("arrow")}</i><i>${icon("bookmark")}</i></div><div class="e-slot"></div>
  <div class="e-acts">${["calendar:Календар", "pin:Маршрут", "share:Покликати", "map:На мапі"].map((t) => { const [n, l] = t.split(":"); return `<span><i>${icon(n)}</i>${l}</span>`; }).join("")}</div>
  <div class="e-bar"><p><small>Квитки</small><b>${esc(cost(e) || "На сайті продавця")}</b></p><b class="buy">Купити квиток</b><b class="seek"><span>${icon("people")}Хочу піти з компанією</span><i class="dot"></i></b></div>
  <div class="sheet"><p class="sh-h">Хто ще хоче піти</p><p class="sh-s">Бачать лише ті, хто теж шукає. Імена для прикладу.</p>
    ${[["О", "Оля", "стендап, музика", "social"], ["М", "Марко", "ігри, музика", "games"], ["Т", "Тая", "мистецтво, стендап", "music"]].map(([a, n, w, g], i) => `<div class="who w${i}"><i class="g-${g}">${a}</i><p><b>${n}</b><small>спільне з вами: ${w}</small></p><b class="go"><span>Піти разом</span><span>Чекаємо відповіді</span><span>Ви йдете разом</span></b></div>`).join("")}</div>`;

// ---- Мітки на мапі: події поруч складаються в стос, як у застосунку. Знімок 2200×2200, центр міста, масштаб 13.
const SIDE = 2200, WORLD = 512 * 2 ** 13;
const merc = (lat) => Math.log(Math.tan(Math.PI / 4 + lat * Math.PI / 360)) / (2 * Math.PI);
export const spot = (e, city) => [SIDE / 2 + (e.lng - city.lng) / 360 * WORLD, SIDE / 2 - (merc(e.lat) - merc(city.lat)) * WORLD];
export function stacks(week, city, near = 74) {
  const out = [];
  for (const e of week) {
    if (e.lat == null || e.lng == null) continue;
    const [x, y] = spot(e, city);
    if (x < 420 || y < 420 || x > SIDE - 420 || y > SIDE - 420) continue;
    const at = out.find((p) => Math.hypot(p.x - x, p.y - y) < near);
    if (at) at.list.push(e); else out.push({ x, y, list: [e] });
  }
  return out;
}
export const pin = (like) => (p, i) => {
  const cats = [...new Set(p.list.map((e) => e.category))], fun = p.list.filter((e) => e.category === like).length;
  if (fun) cats.sort((a, b) => (b === like) - (a === like));
  return `<div class="pn${p.list.length > 1 ? " many" : ""}${fun ? " fun" : ""}" data-x="${p.x.toFixed(0)}" data-y="${p.y.toFixed(0)}" data-i="${i}"><i class="pn-g g-${cats[0]}"></i><span class="pn-t">${cats.slice(0, 3).reverse().map((c) => `<i class="g-${c}${c === like ? " mine" : ""}">${p.list.length > 1 ? "" : icon(c)}</i>`).join("")}${p.list.length > 1 ? `<b>${p.list.length}</b>${fun ? `<b class="fn">${fun}</b>` : ""}` : ""}</span></div>`;
};

// ---- Усе, що вміє застосунок: картки другого кільця
const DISTRICTS = { Київ: ["Поділ", "Печерськ", "Оболонь"], Львів: ["Галицький", "Франківський", "Личаківський"], Одеса: ["Приморський", "Київський", "Пересипський"], Дніпро: ["Центральний", "Соборний", "Шевченківський"], Харків: ["Шевченківський", "Київський", "Салтівський"] };
const ART = {
  follow: () => `<div class="f-bell">${icon("bell")}<b>Стежите</b></div>`,
  queue: () => `<div class="f-seats">${"<i></i>".repeat(8)}</div>`,
  invite: () => `<div class="f-inv"><i class="g-kids">О</i><b>Оля кличе тебе</b></div>`,
  near: (city) => `<div class="f-chips">${(DISTRICTS[city.name] ?? []).map((d, i) => `<b${i ? "" : ' class="on"'}>${d}</b>`).join("")}</div>`,
  deck: () => `<div class="f-deck"><i class="g-comedy"></i><i class="g-music"></i><i><b>Так</b></i></div>`,
  digest: () => `<div class="f-push"><b>Є куди на вихідних</b><span>щопʼятниці ввечері</span></div>`,
  chat: () => `<div class="f-chat"><b>Я біля входу</b><b>Бачу вас!</b></div>`,
  create: () => `<div class="f-steps">${"<i></i>".repeat(4)}</div>`,
  offline: () => `<div class="f-off">${icon("ticket")}</div>`,
  address: () => `<div class="f-addr"><i></i>${icon("lock")}</div>`,
  paste: () => `<div class="f-paste"><i></i><i></i><i></i><b>Подія готова</b></div>`,
  ads: () => `<div class="f-zero">0</div>`,
};
export const card = (li, art) => `<div class="fc g-${li.dataset.g}"><div class="fc-f"><div class="fc-a">${art}</div><h3>${li.querySelector("h3").innerHTML}</h3><p>${li.querySelector("p").innerHTML}</p></div><span class="fc-b">${li.dataset.g === "none" ? "" : icon(li.dataset.g)}</span></div>`;

// ---- Кільце: предмети стоять по колу, коло повільно крутиться. r — радіус, tilt — нахил, off — на скільки повернуте.
export const ringPose = (i, n, a, r, tilt) => {
  const w = a + i / n * Math.PI * 2, x = Math.sin(w) * r, z = Math.cos(w) * r;
  return { x, y: z * tilt, z, ry: w * 180 / Math.PI, deep: (1 - Math.cos(w)) / 2 };
};

// ---- Перший кадр: розсип «куди підемо?». Поки афіша вантажиться, повідомлення висять; далі з кожного вилітає квиток
// справжньої події, підіймається телефон, а криві літери «гадати» стають у рядок. Грає раз за відвідини.
const SAY = ["Куди підемо?", "Хто зі мною?", "Що є сьогодні?", "А на вихідних?", "Квитки ще є?", "Знову вдома?", "Є щось цікаве?", "О котрій?"];
// [x, y, нахил, частка кола, де стане його квиток]
const MESS = [[[-60, 236, -4, .92], [452, 128, 6, .23], [-486, 136, -7, .69], [-318, 318, 5, .85], [548, 236, 7, .15], [-536, 256, -5, .77], [262, 322, -6, .08], [196, 122, 4, .38]],
  [[-54, 118, -5, .92], [88, 72, 6, .23], [-92, 46, -6, .69], [-88, 194, 5, .85], [98, 212, 7, .15], [-98, 270, -5, .77], [72, 280, -6, .08], [84, 142, 4, .38]]];
const HOLD = 1700, GAP = 110;
let born = 0, last = null, since = 0, told = calm;
function chatter() {
  if (told) return;
  const says = SAY.map((t) => el(`<p class="say" aria-hidden="true">${t}</p>`)), at = MESS[tall ? 1 : 0], k = tall ? .72 : 1;
  world.append(...says);
  each((s, now) => {
    if (told) return;
    since ||= now;
    if (born && now > born + 400) document.body.classList.add("tidy");
    if (born && now > born + 2600) { told = true; says.forEach((b) => b.remove()); return; }
    says.forEach((b, i) => {
      const [x, y, rz] = at[i], go = born ? clamp((now - born - i * GAP) / 380) : 0;
      b.style.transform = `translate3d(${x}px,${(y + Math.sin(now / 800 + i * 2) * 7).toFixed(1)}px,${110 + i * 6}px) translate(-50%,-50%) rotateZ(${rz}deg) scale(${(k * (1 + go * .3)).toFixed(3)})`;
      b.style.opacity = (clamp((now - since - 250 - i * 80) / 200) * (1 - go) * (1 - clamp((s - .15) * 3))).toFixed(2);
    });
  });
}
export const startEvening = () => { start(SKY, () => last && setEvening(...last)); if (calm) document.body.classList.add("tidy"); chatter(); };
/** Зібрати сцену для міста. `first` — програма вечора, `week` — афіша тижня. */
export async function setEvening(week, first, city) {
  last = [week, first, city];
  const mine = last;
  const ring = ringOf(week, tall ? 9 : 13), list = [...new Set([...first.events, ...ring])].slice(0, 6);
  const rest = week.filter((e) => /^(сб|нд)/.test(new Intl.DateTimeFormat("uk-UA", { timeZone: "Europe/Kyiv", weekday: "short" }).format(Date.parse(e.startsAt))));
  const eve = [...new Set([...ringOf(rest, 6), ...rest])];
  await ensureCards([...ring, ...list, ...eve.slice(0, 6)].map((e) => e.id)).catch(() => []);
  if (last !== mine) return;
  clearFilm();
  born = calm ? -1e4 : told ? performance.now() : Math.max(performance.now(), (since || performance.now()) + HOLD);
  // Одна подія веде крізь увесь вечір. Стендап із ціною — найкраща; і щоб закінчилась за ≤ 4 год до комендантської: лише тоді
  // застосунок про неї нагадує (CurfewRules, core/domain Safety.kt).
  const from = CURFEW[city.name] ?? 0, late = (e) => Number(clock(e).slice(0, 2)) >= 18 + from, pool = [...first.events, ...week.filter(forEvening)];
  const hero = [(e) => e.category === "comedy" && cost(e) && late(e), (e) => cost(e) && late(e), late, () => true].reduce((got, test) => got ?? pool.find(test), undefined);
  if (!hero || !list.length) return;
  const pins = stacks(week, city, tall ? 150 : 74), like = hero.category, funny = week.filter((e) => e.category === like).length;
  const [hx, hy] = spot(hero, city);

  world.replaceChildren();
  const plane = el(`<div class="land" aria-hidden="true"><i class="land-m"></i><i class="halo"></i>${pins.map(pin(like)).join("")}</div>`);
  plane.querySelector(".land-m").style.setProperty("background-image", `url(/img/night/${city.slug}.webp)`);
  plane.querySelectorAll(".pn").forEach((p) => {
    p.style.setProperty("left", `${p.dataset.x}px`); p.style.setProperty("top", `${p.dataset.y}px`);
    p.style.setProperty("--d", `${(Math.hypot(p.dataset.x - SIDE / 2, p.dataset.y - SIDE / 2) / 1500).toFixed(2)}s`);
  });
  const ph = phone(), orbit = el(`<div class="orbit">${ring.map((e) => ticket(e)).join("")}</div>`);
  const early = timeOf(new Date(Date.parse(hero.startsAt) - 18e5), hero.tz);
  const star = el(ticket(hero, "div")); star.classList.add("star");
  const talk = el(`<div class="talk" aria-hidden="true">${[`Зустрінемось біля входу о ${early}?`, "Так! Я в жовтій шапці", "Тоді не загубимось"].map((t, i) => `<p class="${i % 2 ? "me" : ""}">${t}</p>`).join("")}</div>`);
  const push = el(`<div class="push" aria-hidden="true">${[["Завтра о " + clock(hero), displayTitle(hero.title), "напередодні"], ["Початок за годину", "Квиток уже на екрані", "у день події"], ["Перенесено на пʼятницю, 19:30", "Подія, яку ви зберегли", "якщо щось змінилось"]].map(([a, b, c]) => `<p><img src="/icon.png" alt=""><span><b>${esc(a)}</b><small>${esc(b)}</small></span><em>${c}</em></p>`).join("")}</div>`);
  const all = el(`<div class="orbit able" aria-hidden="true">${$$("[data-can]").map((li) => card(li, ART[li.dataset.can](city))).join("")}</div>`);
  world.append(plane, orbit, all, ph, star, talk, push);
  chatter();

  // Фінал сторінки: ті самі квитки пливуть унизу. Смуга подвоєна, щоб рух не мав шва.
  const strip = ringOf(week, 12).map((e) => ticket(e)).join("");
  $("[data-strip]").innerHTML = `<div>${strip}${strip}</div>`;
  $("[data-found-like]").textContent = CATEGORIES[like].toLowerCase();
  $("[data-hm]").innerHTML = homeScreen(city, first, list, eve);
  const flat = $("[data-scmap]");
  flat.innerHTML = `<p class="m-find">${icon("search")}Подія, місце або тема</p><div class="m-pins">${pins.map(pin(like)).join("")}</div>${tabs(1)}`;
  flat.style.setProperty("background-image", `url(/img/night/${city.slug}.webp)`);
  flat.querySelectorAll(".pn").forEach((p) => { p.style.setProperty("left", `${(p.dataset.x - SIDE / 2) * .536}px`); p.style.setProperty("top", `${(p.dataset.y - SIDE / 2) * .536}px`); });
  $("[data-ev]").innerHTML = eventScreen(hero);
  $("[data-lock]").innerHTML = `<div class="wl g-${hero.category}"><p><i>${esc(CATEGORIES[hero.category])}</i><b>${esc(displayTitle(hero.title))}</b><small>${esc(place(hero))}</small></p><div class="qr-x">${qrArt()}</div><p class="wl-s"><b>${esc(clock(hero))}</b><small>${esc(moodDay(hero))}</small></p></div><p class="wl-h">Квиток на весь екран: на вході лише показати</p>`;
  const [h, m] = clock(hero).split(":").map(Number), end = Math.min(h + 2, 23), left = 24 + from - end - (m ? 1 : 0);
  $("[data-night]").innerHTML = `<p class="n-h">${esc(displayTitle(hero.title))}</p><div class="n-c"><small>До комендантської лишиться</small><b>${[left && `${left} год`, m && `${60 - m} хв`].filter(Boolean).join(" ")}</b><i><u></u></i><p><span>${end}:${String(m).padStart(2, "0")} кінець</span><span>0${from}:00</span></p></div>
    ${city.name === "Київ" ? [["Метро", "180 м"], ["Підземний перехід", "240 м"], ["Підземний паркінг", "410 м"]].map(([k, v]) => `<div class="n-s">${icon("shield")}<b>${k}</b><span>${v}</span></div>`).join("") + '<p class="n-f">Відстані для прикладу</p>'
      : `<div class="n-s">${icon("pin")}<b>${esc(place(hero) || displayTitle(hero.title))}</b></div><div class="n-s">${icon("map")}<b>Маршрут</b></div>`}`;

  scenes({ plane, ph, orbit, all, star, talk, push, hx, hy, n: ring.length, total: week.length, funny });
}

/** Малюнок коду на квитку — не справжній QR: сканувати його нема чого. */
function qrArt() {
  let x = 7, out = "";
  for (let r = 0; r < 21; r++) for (let c = 0; c < 21; c++) {
    x = (x * 1103515245 + 12345) & 0x7fffffff;
    const eye = (a, b) => r >= a && r < a + 7 && c >= b && c < b + 7, ring = (a, b) => { const p = r - a, q = c - b; return p === 0 || q === 0 || p === 6 || q === 6 || (p > 1 && p < 5 && q > 1 && q < 5); };
    const on = eye(0, 0) ? ring(0, 0) : eye(0, 14) ? ring(0, 14) : eye(14, 0) ? ring(14, 0) : (x >> 8) % 100 < 47;
    if (on) out += `M${c} ${r}h1v1h-1z`;
  }
  return `<svg viewBox="0 0 21 21"><path d="${out}"/></svg>`;
}

function scenes({ plane, ph, orbit, all, star, talk, push, hx, hy, n, total, funny }) {
  const T = tall, d = (a, b) => T ? b : a;
  const C = SIDE / 2, dx = C - hx, dy = C - hy;

  // Телефон іде крізь увесь вечір.
  pose(ph, [
    [0, { x: 0, y: d(478, 344), z: -40, rx: d(36, 30), k: d(1, .74) }],
    [.62, { y: d(420, 306), rx: d(30, 24) }],
    [1.2, { x: d(300, 0), y: d(26, 178), z: 0, rx: 0, ry: d(-20, -8), rz: d(1.5, 0), k: d(.9, .74) }],
    [2.05, { ry: d(-9, 6), y: d(18, 170) }],
    [2.75, { x: 0, y: 60, z: d(160, 60), rx: 54, ry: 0, rz: -28, k: d(1.25, 1) }],
    [2.95, { z: d(420, 220), k: d(1.9, 1.5), o: 0 }],
    [4.5, { x: d(-900, -460), y: 30, z: -200, rx: 0, ry: 50, rz: 0, k: d(.9, .74), o: 0 }],
    [4.62, { o: 1 }],
    [5.15, { x: d(-290, 0), y: d(24, 178), z: 0, ry: d(17, 0) }],
    [6.35, { ry: d(9, 0), y: d(18, 172) }],
    [7, { x: d(300, 0), ry: d(-372, -360), y: d(24, 186) }],
    [7.75, { ry: d(-368, -360) }],
    [8.35, { x: d(-330, 0), y: d(20, 190), ry: d(-344, -360) }],
    [9.15, { ry: d(-350, -360) }],
    [9.75, { x: 0, y: d(96, 130), z: d(-120, -100), ry: -360, k: d(.5, .42) }],
    [11, { ry: -360 }],
  ], (p, now) => { const x = 1 - clamp((now - born) / 1500); ph.style.transform = css({ ...p, y: p.y + x ** 4 * 620 }); });
  cue(ph, 0, 2.02, "s-home"); cue(ph, 2.02, 4.4, "s-map"); cue(ph, 4.4, 6.62, "s-event"); cue(ph, 6.62, 7.95, "s-lock"); cue(ph, 7.95, 9.45, "s-night"); cue(ph, 9.45, 99, "s-end");
  cue(ph, .55, 99, "live"); cue(ph, 1.6, 99, "tap-1"); cue(ph, 5.12, 99, "tap-seek"); cue(ph, 5.3, 99, "ask"); cue(ph, 5.62, 99, "asked"); cue(ph, 5.86, 99, "yes"); cue(ph, 8.3, 99, "curf");
  // Число на екрані дораховує, коли телефон підіймається, і ще раз після дотику до «Вихідні».
  ph.querySelectorAll("[data-roll]").forEach((b, i) => { let up = false; const at = i ? 1.6 : 0; each((s) => { if (s >= at !== up) { up = !up; if (up) count(b, 0, Number(b.dataset.roll), 1000); } }); });

  // Кільце справжніх квитків; з прокруткою вони злітаються в телефон.
  const tks = [...orbit.children], R = d(690, 320), size = d(.66, .5);
  const from = told ? [] : MESS[T ? 1 : 0].map(([x, y, , part], i) => [Math.round(part * n) % n, x, y, i]);
  const inside = [[0, { x: 0, y: d(300, 240), z: -40 }], [1.2, { x: d(300, 0), y: d(26, 178), z: 0 }]];
  each((s, now) => {
    const out = s > 1.5;
    if (out !== orbit.hidden) orbit.hidden = out;
    if (out) return;
    const a = (calm ? 0 : now * .00007) + s * 1.5, to = sample(inside, s), pop = clamp((now - born) / 1900);
    tks.forEach((t, i) => {
      const word = from.find(([at]) => at === i); // квиток, що вилітає з повідомлення
      const come = word ? clamp((now - born - 60 - word[3] * GAP) / 1300) : clamp(pop * 2.1 - i / n * 1.1), rise = 1 - (1 - come) ** 4;
      const p = ringPose(i, n, a - (word ? 0 : (1 - rise) * 1.4), R * (word ? 1 : lerp(1.7, 1, rise)), .085);
      if (word && rise < 1) { p.x = lerp(word[1], p.x, rise); p.y = lerp(word[2] - d(150, 128), p.y, rise); p.z = lerp(100, p.z, rise); p.ry += (1 - rise) * 200; }
      const go = clamp((s - .28 - i / n * .5) / .46), e = go * go * (3 - 2 * go);
      const k = lerp(size, .1, e) * (word ? lerp(.35, 1, rise) : 1), x = lerp(p.x, to.x, e), z = lerp(p.z, to.z + 10, e), y = lerp(p.y + d(150, 128) + (word ? 0 : (1 - rise) * 500), to.y, e) - Math.sin(go * Math.PI) * 170;
      t.style.transform = `translate3d(${x.toFixed(1)}px,${y.toFixed(1)}px,${z.toFixed(1)}px) rotateY(${lerp(p.ry, Math.round(p.ry / 360) * 360, e).toFixed(2)}deg) rotateZ(${(Math.sin(i * 2.4) * 5 * (1 - e)).toFixed(2)}deg) rotateX(${(Math.sin(now / 1900 + i) * 3).toFixed(2)}deg) scale(${k.toFixed(3)})`;
      t.style.setProperty("--dim", (p.deep * .34 * (1 - e)).toFixed(3));
      t.style.setProperty("--o", go > .9 ? ((1 - go) * 10).toFixed(2) : (word ? clamp(come * 6) : rise).toFixed(2));
    });
  });

  // Місто з висоти. Площина нахилена, а мітки стоять рівно: їм повертають зворотний кут.
  const tilt = (p) => {
    plane.style.transform = `${css(p)} translate(${p.cx.toFixed(1)}px,${p.cy.toFixed(1)}px)`;
    plane.style.setProperty("--rx", `${-p.rx.toFixed(2)}deg`); plane.style.setProperty("--rz", `${-p.rz.toFixed(2)}deg`); plane.style.setProperty("--k", (d(1, .82) / p.k).toFixed(3));
    plane.style.setProperty("--a", p.o.toFixed(3));
    return true;
  };
  pose(plane, [
    [2.35, { x: 0, y: d(60, 100), z: -500, rx: 54, rz: -28, k: d(.7, .42), o: 0, cx: 0, cy: 0 }],
    [2.95, { x: d(270, 0), y: d(60, 170), z: 0, k: d(1.02, .62), o: 1 }],
    [3.6, { x: d(330, 0), rx: 56, rz: -8, k: d(1.16, .74), y: d(70, 190) }],
    [4.15, { rx: 48, rz: 10, k: d(1.7, 1.1), cx: dx, cy: dy }],
    [4.6, { rx: 38, k: d(2.5, 1.7), o: .25 }],
    [4.9, { o: 0 }],
    [7.85, { x: d(250, 0), y: d(420, 210), z: d(-160, -760), rx: d(68, 62), rz: -34, k: d(1.5, 1.4), o: 0 }],
    [8.4, { o: .95, rz: -20, y: d(330, 160) }],
    [9.2, { rz: -6, o: .95 }],
    [9.6, { o: 0, y: d(460, 260) }],
  ], tilt);
  cue(plane, 2.72, 5, "up"); cue(plane, 3.5, 5, "only"); cue(plane, 8, 9.6, "late");
  const halo = plane.querySelector(".halo");
  halo.style.setProperty("left", `${hx}px`); halo.style.setProperty("top", `${hy}px`);
  const num = $("[data-found]"), of = $("[data-found-of]");
  let mode = 0;
  each((s) => { const m = s > 3.55 && s < 4.6 ? 2 : s > 2.75 ? 1 : 0; if (m !== mode) { if (m) { count(num, mode === 2 ? funny : mode ? total : 0, m === 2 ? funny : total, 900); of.textContent = `${unit(m === 2 ? funny : total, EVENTS)} на\u00a0мапі`; } mode = m; } });

  // Вибрана подія: з мітки — квитком до камери, з камери — на екран телефону.
  pose(star, [
    [4.02, { x: d(290, 0), y: d(40, 100), z: 40, ry: -200, k: .08, o: 0 }], [4.1, { o: 1 }],
    [4.62, { x: d(0, 0), y: d(10, 120), z: d(260, 120), ry: 0, rz: -3, k: d(1.12, .9) }],
    [5.15, { x: d(-290, 0), y: d(-118, 60), z: 30, ry: d(17, 0), rz: 0, k: d(1.16, .95) }],
    [6.35, { x: d(-290, 0), y: d(-124, 54), ry: d(9, 0) }],
    [6.75, { x: d(0, 0), y: d(-220, -40), z: 200, ry: 90, k: d(.8, .7), o: 1 }], [6.8, { o: 0 }],
  ]);
  cue(star, 5.1, 99, "wide");
  pose(talk, [[6, { x: d(-262, -104), y: d(196, 214), z: 150, ry: d(12, 0), k: d(1, .86) }], [6.6, { y: d(150, 180), z: 200, ry: d(6, 0) }]]);
  cue(talk, 6.02, 6.52);
  pose(push, [[6.9, { x: d(300, 0), y: d(-40, 90), z: 130, ry: d(-14, 0), k: d(1, .84) }], [7.9, { y: d(-90, 50), z: 190, ry: d(-7, 0) }]]);
  cue(push, 7.02, 7.9);

  // Друге кільце: усе, що вміє застосунок.
  const fcs = [...all.children], m = fcs.length, R2 = d(660, 330);
  all.hidden = true;
  each((s, now) => {
    const off = s < 9.3;
    if (off !== all.hidden) all.hidden = off;
    if (off) return;
    const open = clamp((s - 9.35) / .75), e = 1 - (1 - open) ** 3, a = (calm ? 0 : now * .00005) - (s - 9.4) * 2.2 + (1 - e) * 2;
    fcs.forEach((c, i) => {
      const p = ringPose(i, m, a, R2 * lerp(.12, 1, e), .1);
      c.style.transform = `translate3d(${p.x.toFixed(1)}px,${(p.y + d(48, 130)).toFixed(1)}px,${p.z.toFixed(1)}px) rotateY(${p.ry.toFixed(2)}deg) scale(${(lerp(.2, d(.57, .5), e)).toFixed(3)})`;
      c.style.opacity = Math.min(1, e * 3).toFixed(2); c.style.setProperty("--dim", (p.deep * .7).toFixed(3));
    });
  });

  each((s) => { const c = $("[data-clock]"), min = Math.round(17 * 60 + 42 + s * 34), t = `${Math.floor(min / 60)}:${String(min % 60).padStart(2, "0")}`; if (c.textContent !== t) c.textContent = t; });
}

/** Число дораховує до нового значення. */
export function count(node, from, to, ms) {
  if (calm) { node.textContent = to.toLocaleString("uk-UA"); return; }
  const t0 = performance.now(), run = node.run = {};
  const step = (now) => {
    if (node.run !== run) return;
    const x = clamp((now - t0) / ms);
    node.textContent = Math.round(lerp(from, to, 1 - (1 - x) ** 4)).toLocaleString("uk-UA");
    if (x < 1) requestAnimationFrame(step);
  };
  requestAnimationFrame(step);
}
