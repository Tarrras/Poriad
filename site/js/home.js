// Головна (DESIGN.md, «Сайт»): «Один вечір» (js/evening.js), програма вечора, подія організатора одним реченням
// (js/maker.js) і святковий сезон. Кожна цифра й кожен рядок — з живої афіші; Київ у готовій сторінці вже вставив воркер.
import { cityOf, channelOf, displayTitle, stubParts, esc, plural, EVENTS, HOLIDAY, holidayEnd } from "./poriad.js?v=61";
import { ensureCards, openEvent, applyStores, qr, reveal } from "./ui.js?v=61";
import { tonight, weekOf, dayProgram, programRows, genreLinks, allText, unit, OFF_BRAND } from "./program.js?v=61";
import { maker } from "./maker.js?v=61";
import { $, $$, calm, slides, entries, ahead, cityIndex, state, cityPicker, markCity, inCity, days, dayKey, weekday } from "./week.js?v=61";
import { startEvening, setEvening } from "./evening.js?v=61";
import { alive } from "./live.js?v=61";

applyStores();
reveal();
const seasonEnd = holidayEnd(new Date());
$("#svyata").hidden = !seasonEnd;
slides();
alive();
startEvening();
const event = maker({ from: "home", city: () => state.city });

$$("[data-start]").forEach((a) => a.addEventListener("click", (click) => {
  click.preventDefault();
  $("#podiia").scrollIntoView({ behavior: "instant" });
  $("#mk-text").focus({ preventScroll: true });
}));
// Рядок програми — справжнє посилання на /e/{id}; звичайний клік відкриває картку поверх сторінки.
document.addEventListener("click", (click) => {
  const a = click.target.closest("[data-open]"), entry = entries.get(a?.dataset.open);
  if (!entry || click.metaKey || click.ctrlKey || click.shiftKey || click.button) return;
  click.preventDefault();
  openEvent(entry.id, entry);
});

let shown = null;
async function paintProgram(program, city) {
  shown = program;
  const { label, page, events } = program;
  const cards = await ensureCards(events.map((e) => e.id)).catch(() => []);
  if (shown !== program) return;
  $("[data-pg-head]").textContent = `${label} ${inCity(city)}`;
  $("[data-pg-all]").firstElementChild.textContent = allText(page);
  $("[data-pg-all]").href = `/afisha/${city.slug}${page ? `/${page}` : ""}`;
  $("[data-pg]").innerHTML = programRows(events, cards) || `<li class="oops">На найближчі дні в афіші міста поки порожньо.</li>`;
}

// ---- День програми: сім кнопок із числом подій. Пізно ввечері на сьогодні вже порожньо, тож вибрано той день, що в програмі.
const picker = $("[data-pick]");
let byDay = [];
function paintDays(week, first) {
  byDay = days(week).map((d) => ({ ...d, list: week.filter((e) => dayKey(Date.parse(e.startsAt), e.tz) === d.key) }));
  const on = first && dayKey(Date.parse(first.startsAt), first.tz);
  picker.innerHTML = byDay.map((d, i) => `<button type="button" data-d="${i}" aria-pressed="${d.key === on}"${d.n ? "" : " disabled"}><span>${i === 0 ? "сьогодні" : esc(weekday(d.at, "short"))}</span><b>${d.n.toLocaleString("uk-UA")}</b></button>`).join("");
}
picker.addEventListener("click", (click) => {
  const b = click.target.closest("[data-d]");
  if (!b) return;
  for (const other of picker.children) other.setAttribute("aria-pressed", String(other === b));
  paintProgram(dayProgram(byDay[b.dataset.d].list), cityOf(state.city));
});

// ---- Святковий сезон: гірлянда з квитків справжніх святкових подій міста на прищіпках і табло «До Нового року».
// Вогники запалюються по черзі, коли гірлянда вперше на екрані; поза екраном і зі «зменшити рух» усе стоїть.
const LIGHTS = ["#E5487E", "#F2C23A", "#2BAFA3", "#7656E0", "#EE7440", "#3A60D6"];
const newYear = seasonEnd && Date.parse(`${seasonEnd.getUTCFullYear()}-01-01T00:00:00+02:00`);
const garland = $("[data-garland]");
let hung = [], hungFor = "", lit = false;

async function paintHoliday(folded, city) {
  const list = folded.filter((e) => ahead(e) && Date.parse(e.startsAt) < +seasonEnd && HOLIDAY.test(e.title) && !OFF_BRAND.test(e.title));
  const before = Date.now() < newYear;
  // «31 грудня» — як розділ воркера: усе, що 31 грудня й 1 січня, не лише святкове за назвою.
  const nye = before && folded.some((e) => ahead(e) && Math.abs(Date.parse(e.startsAt) - newYear) < 864e5);
  // Лише те, що справді є в афіші міста.
  const kinds = [list.some((e) => e.category === "kids") && "вистави для дітей", list.some((e) => e.category === "music") && "різдвяні концерти",
    list.some((e) => /вертеп/i.test(e.title)) && "вертепи", nye && "де зустріти 31 грудня"].filter(Boolean);
  const say = kinds.length > 1 ? `${kinds.slice(0, -1).join(", ")} й ${kinds.at(-1)}` : kinds[0];
  $("[data-xmas-copy]").textContent = list.length ? `${plural(list.length, EVENTS)} до 8 січня${say ? `: ${say}` : ""}.` : "";
  $("[data-xmas-all]").href = `/afisha/${city.slug}/svyata`;
  $("[data-xmas-ny]").href = `/afisha/${city.slug}/novyi-rik`;
  $("[data-xmas-ny]").hidden = !nye;
  // До 16 квитків рівно по всьому сезону: де подій густо, там і на гірлянді густіше.
  const every = Math.ceil(list.length / 16);
  const picked = list.filter((_, i) => i % every === 0);
  const cards = await ensureCards(picked.map((e) => e.id)).catch(() => []);
  if (city.name !== state.city) return;
  hung = picked.map((e) => [e, cards.find((c) => c.id === e.id)]);
  hungFor = "";
  hang();
}

let seed = 11;
const rnd = (a, b) => { seed = (seed * 16807) % 2147483647; return a + (b - a) * ((seed - 1) / 2147483646); };
// Дріт провисає між квитками; вогники сидять на дроті під його нахилом, квитки висять у найнижчій точці.
function hang() {
  const narrow = innerWidth < 640;
  const pad = parseFloat(getComputedStyle(garland.closest(".l-sec")).paddingLeft);
  const key = `${narrow}|${pad}|${hung.length}`;
  if (!hung.length || key === hungFor) return;
  hungFor = key;
  seed = 11;
  const n = hung.length, step = narrow ? 172 : 236, w = narrow ? 140 : 184, y0 = 18, sag = narrow ? 30 : 40;
  const W = pad * 2 + n * step, H = narrow ? 292 : 338, hook = (k) => pad + k * step;
  let d = `M0 2Q${pad / 2} ${y0 + 8} ${hook(0)} ${y0}`;
  for (let k = 0; k < n; k++) d += `Q${hook(k) + step / 2} ${y0 + 2 * sag} ${hook(k + 1)} ${y0}`;
  d += `Q${hook(n) + pad / 2} ${y0 + 8} ${W} 2`;
  // Змінні — через style.setProperty: CSP сайту (style-src 'self') відкидає атрибути style у розмітці.
  const bulbs = [], hangs = [];
  for (let k = 0; k < n; k++) for (const t of [0.2, 0.8]) {
    const i = bulbs.length;
    bulbs.push({ x: `${(hook(k) + step * t).toFixed(1)}px`, y: `${(y0 + 4 * sag * t * (1 - t)).toFixed(1)}px`,
      r: `${(Math.atan(4 * sag * (1 - 2 * t) / step) * 180 / Math.PI).toFixed(1)}deg`, g: LIGHTS[i % LIGHTS.length], on: `${i * 55}ms`,
      tw: `${rnd(1.6, 3.4).toFixed(2)}s`, "tw-d": `-${rnd(0, 3).toFixed(2)}s` });
  }
  const tickets = hung.map(([e, card], k) => {
    const [time, day] = stubParts({ starts_at: e.startsAt, time_zone: e.tz });
    const place = card?.place_name || card?.address || "";
    hangs.push({ w: `${w}px`, x: `${hook(k) + step / 2 - w / 2}px`, y: `${y0 + sag + 7}px`, r0: `${rnd(-3, 3).toFixed(1)}deg`,
      a: `${rnd(1.3, 2.6).toFixed(1)}deg`, d: `${rnd(3.2, 4.8).toFixed(2)}s`, dl: `-${rnd(0, 4).toFixed(2)}s` });
    return `<button class="gt g-${esc(e.category)}" type="button" data-open="${esc(e.id)}">` +
      `<span class="pin" aria-hidden="true"></span><span class="gt-stub"><b>${esc(time)}</b><small>${esc(day)}</small></span>` +
      `<span class="gt-face"><b>${esc(displayTitle(e.title))}</b>${place ? `<span>${esc(place)}</span>` : ""}</span></button>`;
  }).join("");
  garland.innerHTML = `<div class="gl-track"><svg class="gl-wire" width="${W}" height="${H}" aria-hidden="true"><path d="${d}"/><path d="${d}"/></svg>` +
    `${'<span class="bulb"><i></i><b></b></span>'.repeat(bulbs.length)}${tickets}</div>`;
  const put = (el, vars) => Object.entries(vars).forEach(([k, v]) => el.style.setProperty(`--${k}`, v));
  const track = garland.firstElementChild;
  track.style.width = `${W}px`;
  put(track, { "gl-h": `${H}px` });
  garland.querySelectorAll(".bulb").forEach((el, i) => put(el, bulbs[i]));
  garland.querySelectorAll(".gt").forEach((el, i) => put(el, hangs[i]));
  garland.classList.remove("lit", "twinkle");
  if (calm) garland.classList.add("lit", "twinkle");
  else if (lit) light();
}
function light() {
  garland.classList.add("lit");
  setTimeout(() => garland.classList.add("twinkle"), garland.querySelectorAll(".bulb").length * 55 + 700);
}

// Табло: перекидні цифри, як на вокзалі; опівночі 31 грудня перекидається на рік. #opivnich — останні 12 секунд року.
const board = $("[data-board]");
const shift = location.hash === "#opivnich" ? newYear - 12000 - Date.now() : 0;
const UNITS = { d: ["день", "дні", "днів"], h: ["година", "години", "годин"], m: ["хвилина", "хвилини", "хвилин"], s: ["секунда", "секунди", "секунд"] };
const cell = `<span class="fl"><span class="top"></span><span class="bot"></span><span class="ft"></span><span class="fb"></span></span>`;
let boardMode = "", ticking = 0;
function flip(fl, ch, first) {
  const [top, bot, ft, fb] = fl.children;
  const old = top.textContent;
  if (old === ch) return;
  if (first || calm || document.hidden) { top.textContent = bot.textContent = ch; return; }
  ft.textContent = bot.textContent = old;
  fb.textContent = top.textContent = ch;
  fl.classList.remove("go");
  void fl.offsetWidth;
  fl.classList.add("go");
  fb.addEventListener("animationend", () => { bot.textContent = ch; fl.classList.remove("go"); }, { once: true });
}
function tick() {
  const left = newYear - Date.now() - shift, done = left <= 0, first = boardMode !== String(done);
  if (first) {
    boardMode = String(done);
    board.classList.toggle("done", done);
    board.innerHTML = done
      ? `<p class="nyb-cap">З Новим роком!</p><div class="flaps" aria-hidden="true"><div class="nyb-u"><div data-u="y">${cell.repeat(4)}</div></div></div>`
      : `<p class="nyb-cap">До Нового року</p><div class="flaps" aria-hidden="true">${Object.keys(UNITS).map((u) =>
        `<div class="nyb-u"><div data-u="${u}">${cell}${cell}</div><small data-l="${u}"></small></div>`).join('<i class="colon"></i>')}</div>`;
  }
  if (done) {
    const year = String(seasonEnd.getUTCFullYear());
    board.querySelectorAll("[data-u=y] .fl").forEach((fl, i) => flip(fl, year[i], false));
    board.setAttribute("aria-label", `З Новим роком! ${year}`);
    return;
  }
  const s = Math.floor(left / 1000);
  const parts = { d: Math.floor(s / 86400), h: Math.floor(s / 3600) % 24, m: Math.floor(s / 60) % 60, s: s % 60 };
  for (const [u, v] of Object.entries(parts)) {
    const t = String(Math.min(v, 99)).padStart(2, "0");
    board.querySelectorAll(`[data-u=${u}] .fl`).forEach((fl, i) => flip(fl, t[i], first));
    board.querySelector(`[data-l=${u}]`).textContent = unit(v, UNITS[u]);
  }
  board.setAttribute("aria-label", `До Нового року ${plural(parts.d, UNITS.d)} ${plural(parts.h, UNITS.h)} ${plural(parts.m, UNITS.m)}`);
}
if (seasonEnd) {
  tick();
  new IntersectionObserver(([e]) => {
    garland.classList.toggle("idle", !e.isIntersecting);
    if (e.isIntersecting && !lit) { lit = true; if (!calm) light(); }
  }, { threshold: .3 }).observe(garland);
  new IntersectionObserver(([e]) => {
    clearInterval(ticking);
    if (e.isIntersecting) { tick(); ticking = setInterval(tick, 1000); }
  }).observe(board);
  new ResizeObserver(hang).observe(document.documentElement);
}

cityPicker(() => load());
// QR — лише там, де його є чим сканувати.
if (matchMedia("(min-width: 901px)").matches) $("[data-qr]").outerHTML = qr("Наведіть камеру телефона");

function failed() {
  if ($("[data-pg]").children.length && state.city === "Київ") return; // готова програма від воркера
  $("[data-pg]").innerHTML = `<li class="oops">Афіша зараз не відповідає<button class="cta" type="button" data-retry>Спробувати ще</button></li>`;
  $("[data-retry]").onclick = load;
}

async function load() {
  const city = cityOf(state.city);
  markCity(city);
  event.repaint();
  $("[data-city-at]").textContent = inCity(city).split(" ")[0];
  $$("[data-city-in]").forEach((el) => { el.textContent = inCity(city); });
  $("[data-tg]").href = channelOf(city);
  $("[data-tg-of]").textContent = city.of;
  $$("[data-all]").forEach((a) => { a.href = `afisha.html${city.name === "Київ" ? "" : `?city=${encodeURIComponent(city.name)}`}`; });
  let folded;
  // Запит афіші на prod іде ~3 с і зрідка падає за таймаутом (500) — одна тиха повторна спроба.
  try { folded = await cityIndex(city.name).catch(() => cityIndex(city.name)); } catch { failed(); return; }
  if (city.name !== state.city) return;
  const week = weekOf(folded);
  $("[data-gn]").innerHTML = genreLinks(week, city);
  const first = tonight(folded);
  $("[data-count]").textContent = plural(week.length, EVENTS);
  setEvening(week, first, city);
  paintDays(week, first.events[0]);
  await Promise.all([paintProgram(first, city), seasonEnd && paintHoliday(folded, city)]);
}
load();
