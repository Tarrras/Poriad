// Спільне для сторінок «Тиждень міста» (головна й «Організаторам», DESIGN.md): перфорація-прогрес, поява розділів, числа,
// що рахуються, афіша тижня міста, нічна мапа тижня з днями й вибір міста.
import { discoverWeek, fold, soonFirst, CITIES, CATEGORIES, displayTitle, stubParts, timeOf, esc, plural, mapStyle } from "./poriad.js?v=44";
import { remember, openEvent, savedCity } from "./ui.js?v=44";

export const $ = (selector) => document.querySelector(selector);
export const $$ = (selector) => [...document.querySelectorAll(selector)];
export const calm = matchMedia("(prefers-reduced-motion: reduce)").matches;
const DAY = 864e5;
/** Слово до числа без самого числа: «подій», «події». */
export const word = (n, forms) => plural(n, forms).replace(/^[\d\s  ]+/, "");

// ---- Числа: на розділі, що вперше показався, рахуються від нуля; зміна міста — від поточного до нового.
const ease = (t) => 1 - 2 ** (-10 * t);
function roll(el, from, to) {
  const start = performance.now(), live = el.querySelector("[data-roll]");
  const tick = (now) => {
    const t = Math.min(1, (now - start) / 900);
    live.textContent = Math.round(from + (to - from) * ease(t)).toLocaleString("uk-UA");
    if (t < 1 && el.dataset.to === String(to)) requestAnimationFrame(tick);
  };
  requestAnimationFrame(tick);
}
export function setNum(el, n) {
  const was = Number(el.dataset.to ?? 0);
  el.dataset.to = n;
  el.innerHTML = `<span data-roll aria-hidden="true">${calm || !el.dataset.seen ? "" : was.toLocaleString("uk-UA")}</span><span class="sr">${n.toLocaleString("uk-UA")}</span>`;
  if (calm) el.querySelector("[data-roll]").textContent = n.toLocaleString("uk-UA");
  else if (el.dataset.seen) roll(el, was, n);
}

/** Розділи [data-slide]: клас in, коли розділ уперше з'явився, і сегмент перфорації зверху, що відривається, поки його гортають. */
export function slides() {
  const all = $$("[data-slide]");
  const seen = new IntersectionObserver((list) => list.forEach(({ target, isIntersecting }) => {
    if (!isIntersecting) return;
    target.classList.add("in");
    target.querySelectorAll(".num[data-to]:not([data-seen])").forEach((el) => { el.dataset.seen = 1; if (!calm) roll(el, 0, Number(el.dataset.to)); });
    target.querySelectorAll(".num:not([data-to])").forEach((el) => { el.dataset.seen = 1; });
  }), { threshold: .2 });
  all.forEach((s) => seen.observe(s));
  $("[data-perf]").innerHTML = all.map(() => "<i></i>").join("");
  const segs = $$("[data-perf] i");
  let framed = false;
  const perforate = () => {
    framed = false;
    const mid = innerHeight * .2;
    // Спершу всі виміри, потім усі записи: упереміш кожен сегмент змушував би браузер перераховувати макет.
    const rects = all.map((s) => s.getBoundingClientRect());
    rects.forEach((r, i) => segs[i].style.setProperty("--p", Math.min(1, Math.max(0, (mid - r.top) / r.height)).toFixed(3)));
  };
  addEventListener("scroll", () => { if (!framed) { framed = true; requestAnimationFrame(perforate); } }, { passive: true });
  addEventListener("resize", perforate);
  perforate();
}

// ---- Афіша тижня міста
export const entries = new Map();
export const ahead = (e) => Date.parse(e.startsAt) > Date.now();
export const thisWeek = (e) => ahead(e) && Date.parse(e.startsAt) < Date.now() + 7 * DAY;
export const evening = (e) => Number(timeOf(new Date(e.startsAt), e.tz).slice(0, 2)) >= 17;
const dayKey = (ms, tz = "Europe/Kyiv") => new Intl.DateTimeFormat("en-CA", { timeZone: tz, year: "numeric", month: "2-digit", day: "2-digit" }).format(ms);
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
export function markCity(city) {
  $$("[data-city-name], [data-map-city]").forEach((el) => { el.textContent = city.name; });
  $$("[data-city]").forEach((b) => b.setAttribute("aria-pressed", b.dataset.city === city.name));
}

// ---- Мапа тижня (.stubmap[data-map]). Поки вантажиться справжня мапа — сузір'я з SVG: кожна подія тижня — крапка
// кольору жанру, крапки загоряються день за днем, сьогоднішні вечірні пульсують. Межі — 8–92 перцентиль координат: одна
// подія за містом не стискає мапу. Події одного залу лягають квіточкою навколо нього (золотий кут), а не в одну крапку.
function cityMap(week) {
  const keys = days([]).map((d) => d.key);
  const pts = week.filter((e) => e.lat != null && e.lng != null);
  if (pts.length < 3) return "";
  const k = Math.cos((pts[0].lat * Math.PI) / 180);
  const at = (arr, p) => arr[Math.min(arr.length - 1, Math.floor(p * arr.length))];
  const xs = pts.map((e) => e.lng * k).sort((a, b) => a - b), ys = pts.map((e) => -e.lat).sort((a, b) => a - b);
  let [x0, x1, y0, y1] = [at(xs, .08), at(xs, .92), at(ys, .08), at(ys, .92)];
  const pad = Math.max(x1 - x0, y1 - y0, .01) * .12;
  x0 -= pad; x1 += pad; y0 -= pad; y1 += pad;
  // Координати — у 0…1000 від кута мапи: дрібні градуси з великим зсувом малюються повільно.
  const s = 1000 / Math.max(x1 - x0, y1 - y0), r = 9.5, f = (n) => n.toFixed(1);
  const X = (x) => (x - x0) * s, Y = (y) => (y - y0) * s;
  const groups = keys.map(() => []), rings = [], seenAt = new Map();
  for (const e of pts) {
    const i = keys.indexOf(dayKey(Date.parse(e.startsAt), e.tz));
    if (i < 0) continue;
    const spot = `${e.lat.toFixed(4)},${e.lng.toFixed(4)}`, n = seenAt.get(spot) ?? 0;
    seenAt.set(spot, n + 1);
    const far = r * 2.3 * Math.sqrt(n), turn = n * 2.39996;
    const dot = `cx="${f(X(e.lng * k) + far * Math.cos(turn))}" cy="${f(Y(-e.lat) + far * Math.sin(turn))}" class="g-${esc(e.category)}"`;
    groups[i].push(`<circle ${dot} r="${f(r)}"/>`);
    if (i === 0 && evening(e) && rings.length < 14) rings.push(`<circle ${dot} r="${f(r)}" stroke-width="${f(r * .5)}"/>`);
  }
  return `<svg class="dots" viewBox="0 0 ${f((x1 - x0) * s)} ${f((y1 - y0) * s)}" preserveAspectRatio="xMidYMid meet" aria-hidden="true">
    ${groups.map((g, i) => `<g class="d${i}">${g.join("")}</g>`).join("")}<g class="rings">${rings.join("")}</g></svg>`;
}

// Дні під мапою: «Тиждень» або один день, крапки інших днів тьмяніють.
function paintPick(list) {
  const date = (ms, o) => new Intl.DateTimeFormat("uk-UA", { timeZone: "Europe/Kyiv", ...o }).format(ms);
  const [a, b] = [list[0].at, list[6].at];
  $("[data-range]").textContent = date(a, { month: "long" }) === date(b, { month: "long" })
    ? `${date(a, { day: "numeric" })}–${date(b, { day: "numeric", month: "long" })}`
    : `${date(a, { day: "numeric", month: "long" })} – ${date(b, { day: "numeric", month: "long" })}`;
  $("[data-pick]").innerHTML = `<button type="button" data-d="-1">Тиждень</button>${list.map((d, i) =>
    `<button type="button" data-d="${i}"><span>${i === 0 ? "сьогодні" : esc(weekday(d.at, "short"))}</span><b>${d.n.toLocaleString("uk-UA")}</b></button>`).join("")}`;
  pick(-1);
}
function pick(d) {
  $("[data-map]").dataset.day = d;
  $$("[data-pick] button").forEach((b) => b.setAttribute("aria-pressed", String(Number(b.dataset.d) === d)));
  const shown = d < 0 ? .92 : ["case", ["==", ["get", "day"], d], .95, .08];
  live?.setPaintProperty("week", "circle-opacity", shown);
  live?.setPaintProperty("week", "circle-stroke-opacity", shown);
}
// Уперше тиждень програється сам, день за днем, коли мапа на екрані; будь-який дотик до мапи чи днів зупиняє показ.
let playing = 0, played = false;
function tour() {
  if (calm || played) return;
  const box = $("[data-map]");
  const io = new IntersectionObserver(([e]) => {
    if (!e.isIntersecting) return;
    io.disconnect();
    played = true;
    const run = ++playing;
    for (let i = 0; i <= 7; i++) setTimeout(() => { if (run === playing) pick(i < 7 ? i : -1); }, 600 + i * 520);
  }, { threshold: .5 });
  io.observe(box);
}
$("[data-pick]")?.addEventListener("click", (event) => {
  const b = event.target.closest("[data-d]");
  if (!b) return;
  playing++;
  pick(Number(b.dataset.d));
});

// Жива мапа: той самий MapLibre і стиль, що в афіші, лише нічний. Вантажиться разом з афішею, а не після неї: поки
// запит іде, на корінці вже вулиці й річка, крапки падають, щойно прийшли дані. Прокрутку сторінки не перехоплює:
// колесо не масштабує, на телефоні один палець гортає сторінку, два — мапу.
let live = null, libre = null, booting = null;
export const loadLibre = () => libre ??= new Promise((resolve, reject) => {
  const css = Object.assign(document.createElement("link"), { rel: "stylesheet", href: "vendor/maplibre-gl@4.7.1/maplibre-gl.css" });
  const js = Object.assign(document.createElement("script"), { src: "vendor/maplibre-gl@4.7.1/maplibre-gl.js" });
  js.onload = resolve;
  js.onerror = () => { libre = null; reject(new Error("maplibre")); };
  document.head.append(css, js);
});
// Кольори жанрів — з home.css, щоб мапа й квитки не розійшлись.
function genreColors() {
  const probe = document.body.appendChild(document.createElement("i")), out = [];
  for (const cat of Object.keys(CATEGORIES)) {
    probe.className = `g-${cat}`;
    const color = getComputedStyle(probe).getPropertyValue("--g").trim();
    if (color) out.push(cat, color);
  }
  probe.remove();
  return out;
}
function weekPoints(week) {
  const keys = days([]).map((d) => d.key), seenAt = new Map();
  return week.filter((e) => e.lat != null && e.lng != null).flatMap((e) => {
    const day = keys.indexOf(dayKey(Date.parse(e.startsAt), e.tz));
    if (day < 0) return [];
    // Події одного залу — квіточкою навколо нього: з наближенням розходяться, і кожну можна натиснути.
    const spot = `${e.lat.toFixed(4)},${e.lng.toFixed(4)}`, n = seenAt.get(spot) ?? 0;
    seenAt.set(spot, n + 1);
    const far = .0011 * Math.sqrt(n), turn = n * 2.39996;
    const [time, when] = stubParts({ starts_at: e.startsAt, time_zone: e.tz });
    return [{ type: "Feature", properties: { id: e.id, category: e.category, day, when: `${when} ${time}`, title: displayTitle(e.title) },
      geometry: { type: "Point", coordinates: [e.lng + (far * Math.cos(turn)) / Math.cos((e.lat * Math.PI) / 180), e.lat + far * Math.sin(turn)] } }];
  });
}
function fit(map, features, duration = 0) {
  const at = (arr, p) => arr[Math.min(arr.length - 1, Math.floor(p * arr.length))];
  const xs = features.map((f) => f.geometry.coordinates[0]).sort((a, b) => a - b);
  const ys = features.map((f) => f.geometry.coordinates[1]).sort((a, b) => a - b);
  map.fitBounds([[at(xs, .05), at(ys, .05)], [at(xs, .95), at(ys, .95)]], { padding: 28, duration, maxZoom: 13.5 });
}
export const bootMap = (city) => booting ??= loadLibre().then(() => makeMap(city)).catch(() => null);
/** Тиждень міста на мапі: дні під мапою, крапки подій, камера на місто. */
export async function mapWeek(city, week) {
  // Сузір'я з SVG — лише якщо мапа ще не встигла чи не змогла завантажитись.
  if (!live) $("[data-dots]").innerHTML = cityMap(week);
  paintPick(days(week));
  const features = weekPoints(week);
  const map = await bootMap(city);
  if (!map || city.name !== state.city) return;
  map.getSource("week").setData({ type: "FeatureCollection", features });
  // Мапа вже на екрані — камера плавно сідає на місто, а не стрибає.
  if (features.length >= 3) fit(map, features, calm ? 0 : 900);
  else map.jumpTo({ center: [city.lng, city.lat], zoom: 11 });
  pick(Number($("[data-map]").dataset.day));
  tour();
}
/** Нічна мапа міста: те саме для мапи тижня й прикладу на «Організаторам». Річка й парки світліші, райони підписані вже
 *  здалеку, щоб з першого погляду було видно, що це саме це місто. */
export async function nightMap(container, center, zoom) {
  const map = new maplibregl.Map({ container, style: mapStyle(true), center, zoom,
    attributionControl: { compact: true }, scrollZoom: false, dragRotate: false, touchPitch: false, dragPan: !matchMedia("(pointer: coarse)").matches });
  map.touchZoomRotate.disableRotation();
  map.addControl(new maplibregl.NavigationControl({ showCompass: false }), "top-right");
  map.on("error", (e) => console.warn("map", e.error?.message));
  await new Promise((resolve) => map.once("load", resolve));
  for (const [layer, prop, value] of [["water", "fill-color", "#1B3140"], ["waterway", "line-color", "#1B3140"],
    ["park", "fill-color", "#15211A"], ["woodland", "fill-color", "#15211A"]]) map.setPaintProperty(layer, prop, value);
  map.setLayerZoomRange("label-district", 10.5, 24);
  map.setLayoutProperty("label-city", "visibility", "none");
  container.querySelector(".maplibregl-compact-show")?.classList.remove("maplibregl-compact-show");
  return map;
}
async function makeMap(city) {
  const map = await nightMap($("[data-livemap]"), [city.lng, city.lat], 11);
  map.addSource("week", { type: "geojson", data: { type: "FeatureCollection", features: [] } });
  map.addLayer({ id: "week", type: "circle", source: "week", paint: {
    "circle-color": ["match", ["get", "category"], ...genreColors(), "#F6F0E4"],
    "circle-radius": ["interpolate", ["linear"], ["zoom"], 10, 3, 13, 5.5, 16, 9],
    "circle-stroke-width": ["interpolate", ["linear"], ["zoom"], 10, .5, 14, 1.5], "circle-stroke-color": "#0F0F13",
    "circle-opacity-transition": { duration: 350 }, "circle-stroke-opacity-transition": { duration: 350 } } });
  const tip = new maplibregl.Popup({ closeButton: false, closeOnClick: false, offset: 10, className: "week-tip" });
  map.on("mousemove", "week", (event) => {
    const f = event.features[0];
    map.getCanvas().style.cursor = "pointer";
    tip.setLngLat(f.geometry.coordinates).setHTML(`<b>${esc(f.properties.title)}</b><span>${esc(f.properties.when)}</span>`).addTo(map);
  });
  map.on("mouseleave", "week", () => { map.getCanvas().style.cursor = ""; tip.remove(); });
  map.on("click", "week", (event) => {
    const box = [[event.point.x - 5, event.point.y - 5], [event.point.x + 5, event.point.y + 5]];
    const ids = [...new Set(map.queryRenderedFeatures(box, { layers: ["week"] }).map((f) => f.properties.id))];
    if (ids.length === 1) openEvent(ids[0], entries.get(ids[0]));
    else map.easeTo({ center: event.lngLat, zoom: map.getZoom() + 2 });
  });
  map.on("mousedown", () => { playing++; });
  map.on("touchstart", () => { playing++; });
  live = map;
  $("[data-map]").classList.add("live");
  return map;
}
