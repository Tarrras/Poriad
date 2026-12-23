// Веб-афіша — режим перегляду: місто, дати, категорії, пошук, сітка з довантаженням і мапа.
// Стан — у адресі (?city=&when=&cat=&q=&view=&e=), тож будь-який вигляд можна надіслати посиланням.
import { discover, fold, soonFirst, tierFirst, inWhen, onMap, CITIES, cityOf, CATEGORIES, CATEGORY_COLORS, WHEN, plural, EVENTS, httpsOrNull, mapStyle, displayTitle, cardTitle, timeOf, esc } from "./poriad.js?v=56";
import { scene, alive } from "./live.js?v=56";
import { ensureCards, remember, poster, heroCard, skeletons, bindCards, openEvent, reveal, bindLocks, savedCity, icon, stubTile, isIOS } from "./ui.js?v=56";

bindLocks();

const $ = (selector) => document.querySelector(selector);
const params = new URLSearchParams(location.search);
const PAGE = 24;
const state = {
  city: [params.get("city"), savedCity.get()].find((c) => CITIES.some((x) => x.name === c)) ?? "Київ",
  when: params.get("when") in WHEN ? params.get("when") : null,
  cat: params.get("cat") in CATEGORIES ? params.get("cat") : null,
  q: (params.get("q") || "").slice(0, 120),
  view: params.get("view") === "map" ? "map" : "list",
  index: [], list: [], byId: new Map(), shown: PAGE,
};
let renderToken = 0;

bindCards($("main"), (id) => state.byId.get(id));
$("[data-city]").innerHTML = CITIES.map((c) => `<option value="${c.name}">${c.name}</option>`).join("");
$("[data-city]").value = state.city;
$("[data-q]").value = state.q;

// ---- Керування
$("[data-city]").addEventListener("change", (event) => { state.city = event.target.value; savedCity.set(state.city); load(); });
let typing;
$("[data-q]").addEventListener("input", (event) => {
  clearTimeout(typing);
  typing = setTimeout(() => { state.q = event.target.value.trim().slice(0, 120); load(); }, 350);
});
$("[data-filters]").addEventListener("click", (event) => {
  const chip = event.target.closest("[data-f]");
  if (!chip) return;
  const [kind, value] = chip.dataset.f.split(":");
  state[kind] = state[kind] === value ? null : value;
  state.shown = PAGE;
  render();
});
$("[data-view]").addEventListener("click", (event) => {
  const view = event.target.closest("[data-v]")?.dataset.v;
  if (view && view !== state.view) { state.view = view; render(); }
});
$("[data-more]").addEventListener("click", () => { state.shown += PAGE; renderGrid(true); });
// Довантаження, щойно кнопка «Показати ще» з’являється на екрані.
new IntersectionObserver((entries) => {
  if (entries[0].isIntersecting && !$("[data-more]").hidden && !$("[data-more]").disabled) $("[data-more]").click();
}, { rootMargin: "600px 0px" }).observe($("[data-more]"));

const toolbar = $("[data-toolbar]");
addEventListener("scroll", () => toolbar.classList.toggle("stuck", toolbar.getBoundingClientRect().top <= 80), { passive: true });
// Шапка й панель фільтрів липкі, тож фокус з клавіатури браузер має ставити нижче за обидві (WCAG 2.4.11). Панель
// переноситься в кілька рядків — запас згори (scroll-padding, у web.css 88 px) міряємо, а не вгадуємо.
const header = $("header.bar");
new ResizeObserver(() => { document.documentElement.style.scrollPaddingTop = `${header.offsetHeight + toolbar.offsetHeight + 16}px`; })
  .observe(toolbar);

// Плашка застосунку: після першої прокрутки; хрестик ховає до кінця сеансу. На iPhone її робота — системний банер Safari
// (meta apple-itunes-app), тож двох запрошень не буде; над мапою плашка теж не висить.
const appBar = isIOS ? null : $("[data-app-bar]");
if (isIOS) $("[data-app-bar]").remove();
else {
  const dismissed = () => { try { return sessionStorage.getItem("poriad.appbar") === "0"; } catch { return false; } };
  addEventListener("scroll", () => { if (scrollY > 500 && !dismissed() && state.view !== "map") appBar.classList.remove("gone"); }, { passive: true });
  $("[data-dismiss]").addEventListener("click", () => { appBar.classList.add("gone"); try { sessionStorage.setItem("poriad.appbar", "0"); } catch { /* приватне вікно */ } });
}

// ---- Дані
const indexCache = new Map(), fileTitle = document.title;
async function load() {
  const city = cityOf(state.city);
  $("[data-title]").innerHTML = `Афіша <em>${city.of}</em>`;
  // Пошуковик відкриває сторінку без міста: йому лишаємо заголовок з файла, з назвами всіх п'яти.
  document.title = city.name === "Київ" ? fileTitle : `Афіша ${city.of} на мапі — Поряд`;
  $("[data-grid]").innerHTML = skeletons(8);
  // «Не пропустіть» з'являвся над сіткою вже після неї й штовхав сторінку вниз (CLS 0,33–0,39): місце — одразу, сірими
  // квитками; подій з фото менше трьох — рейка зникає, як і раніше.
  if (state.view !== "map" && !state.when && !state.cat && !state.q) {
    $("[data-rail-wrap]").hidden = false;
    $("[data-rail]").innerHTML = Array.from({ length: 3 }, () =>
      `<div class="ticket hero-ticket skeleton" aria-hidden="true"><div class="face"><div class="cover"></div><div class="bar wide"></div><div class="bar"></div></div><div class="stub"></div></div>`).join("");
  }
  $("[data-count]").textContent = "Завантажуємо…";
  const key = `${city.name}|${state.q}`;
  const token = ++renderToken;
  try {
    if (!indexCache.has(key)) {
      const { index, cards: first } = await discover(city.name, { text: state.q, cards: 24 });
      remember(first);
      indexCache.set(key, index);
    }
    if (token !== renderToken) return;
    state.index = indexCache.get(key);
    state.shown = PAGE;
    paintBoard();
    await render();
  } catch {
    if (token !== renderToken) return;
    $("[data-count]").textContent = "Немає з’єднання";
    $("[data-grid]").innerHTML = `<div class="empty"><b>Афіша не завантажилась</b><span>Перевірте з’єднання й спробуйте ще раз.</span>
      <button class="btn secondary" type="button" data-retry>Спробувати ще</button></div>`;
    $("[data-retry]").onclick = load;
  }
}

// ---- Табло «Далі»: найближчі старти міста по одному, як на вокзалі, з живим відліком. Не залежить від фільтрів.
const board = $("[data-board]");
let next = [], at = 0;
function paintBoard() {
  const now = Date.now();
  next = fold(state.index).filter((e) => { const d = new Date(e.startsAt) - now; return d > 0 && d < 864e5; })
    .sort((a, b) => new Date(a.startsAt) - new Date(b.startsAt)).slice(0, 8);
  at = 0;
  flip(false);
}
function flip(turn = true) {
  const e = next[at % next.length];
  board.classList.toggle("on", Boolean(e));
  if (!e) { board.innerHTML = ""; return; }
  board.innerHTML = `<button class="row cat-${esc(e.category)}" type="button" aria-label="Далі: ${esc(displayTitle(e.title))} о ${timeOf(new Date(e.startsAt), e.tz)}">
    <small>Далі</small><b>${timeOf(new Date(e.startsAt), e.tz)}</b><span class="what"><span class="dot"></span>${esc(displayTitle(e.title))}</span>
    <span class="until" data-until="${esc(e.startsAt)}" aria-hidden="true"></span></button>`;
  alive(board);
  if (turn) board.firstElementChild.animate([{ transform: "rotateX(-80deg)", opacity: 0 }, { transform: "none", opacity: 1 }], { duration: 480, easing: "cubic-bezier(.2,.8,.2,1)" });
}
// Під курсором чи фокусом табло стоїть: інакше подія мінялася б просто перед кліком.
scene(board, () => { if (next.length > 1 && !board.matches(":hover, :focus-within")) { at++; flip(); } }, 3800);
board.addEventListener("click", () => { const e = next[at % next.length]; if (e) openEvent(e.id, e); });

async function render() {
  syncUrl();
  const { index, when, cat } = state;
  const byDate = index.filter((e) => inWhen(e, when));
  const byCat = index.filter((e) => !cat || e.category === cat);
  state.list = tierFirst(soonFirst(fold(byDate.filter((e) => !cat || e.category === cat))));
  state.byId = new Map(state.list.map((e) => [e.id, e]));

  const total = fold(index).length;
  $("[data-count]").textContent = state.q ? `Знайдено: ${plural(total, EVENTS)}` : `${plural(total, EVENTS)} з квиткових сервісів${index.some((e) => e.origin === "community") ? " і від людей" : " і майданчиків"}`;

  // Чипи: кількість дат — у вибраній категорії, кількість категорій — у вибраних датах.
  const dateCounts = Object.fromEntries(Object.keys(WHEN).map((w) => [w, fold(byCat.filter((e) => inWhen(e, w))).length]));
  const catCounts = {};
  for (const e of fold(byDate)) catCounts[e.category] = (catCounts[e.category] ?? 0) + 1;
  const chip = (f, label, count, extra = "") =>
    `<button class="chip ${extra}" type="button" data-f="${f}" aria-pressed="${state[f.split(":")[0]] === f.split(":")[1]}">${label}${count != null ? ` <span class="count">${count}</span>` : ""}</button>`;
  // Вибрані фільтри стоять на початку ряду (категорія, потім дата), як у застосунку: на вузькому екрані їх видно без гортання.
  const dateChip = ([w, label]) => chip(`when:${w}`, label, dateCounts[w]);
  const catChip = ([k, label]) => chip(`cat:${k}`, `<span class="dot"></span>${label}`, catCounts[k] ?? 0, `cat-${k}`);
  const dates = Object.entries(WHEN), cats = Object.entries(CATEGORIES).filter(([k]) => catCounts[k] || k === cat)
    .sort(([a], [b]) => (catCounts[b] ?? 0) - (catCounts[a] ?? 0));
  $("[data-filters]").innerHTML = [
    ...cats.filter(([k]) => k === cat).map(catChip),
    ...dates.filter(([w]) => w === when).map(dateChip),
    ...dates.filter(([w]) => w !== when).map(dateChip),
    `<span class="sep"></span>`,
    ...cats.filter(([k]) => k !== cat).map(catChip),
  ].join("");
  $("[data-filters]").scrollLeft = 0;
  document.querySelectorAll("[data-v]").forEach((b) => b.setAttribute("aria-pressed", b.dataset.v === state.view));
  $("[data-map-wrap]").hidden = state.view !== "map";
  document.body.classList.toggle("map-on", state.view === "map");
  if (state.view === "map") appBar?.classList.add("gone");
  $("[data-list-wrap]").hidden = state.view === "map";
  const title = [when && WHEN[when], cat && CATEGORIES[cat]].filter(Boolean).join(" · ");
  $("[data-list-title]").textContent = state.q ? `«${state.q}»` : title || "Усі події";
  $("[data-list-count]").textContent = plural(state.list.length, EVENTS);

  if (state.view === "map") { $("[data-rail-wrap]").hidden = true; return renderMap(); }
  await Promise.all([renderRail(), renderGrid()]);
}

/** «Не пропустіть»: найближчі з фото — лише на чистій афіші, без фільтрів і пошуку. Закріплена в місті — першою, далі від організаторів. */
async function renderRail() {
  const wrap = $("[data-rail-wrap]");
  if (state.when || state.cat || state.q) { wrap.hidden = true; return; }
  // Вечір і дорослі події першими: сайт продає вечір, дитячі ранки — у категорії «Дітям».
  const rank = (e) => (e.category === "kids" ? 2 : 0) + (Number(timeOf(new Date(e.startsAt), e.tz).slice(0, 2)) >= 17 ? 0 : 1);
  // Закріплена — лише якщо й так сьогодні чи завтра: підпис рейки не бреше (docs/promo-pins-2026-11.md).
  const soon = tierFirst(state.list.filter((e) => (inWhen(e, "today") || inWhen(e, "tomorrow")) && new Date(e.startsAt) > Date.now())
    .sort((a, b) => rank(a) - rank(b))).slice(0, 30);
  const got = (await ensureCards(soon.map((e) => e.id))).filter((c) => httpsOrNull(c.image_url)).slice(0, 10);
  wrap.hidden = got.length < 3;
  $("[data-rail]").innerHTML = got.map(heroCard).join("");
  alive($("[data-rail]"));
}

/** Сітка: заново після зміни фільтрів, або `append` — наступна порція до вже показаних. */
async function renderGrid(append = false) {
  const token = renderToken;
  const grid = $("[data-grid]"), more = $("[data-more]");
  if (!state.list.length) {
    grid.innerHTML = `<div class="empty"><b>${state.q ? `За запитом «${esc(state.q)}» подій нема` : "Тут поки тихо"}</b><span>${state.q ? "Спробуйте інше слово або назву місця." : "На ці дні в цій категорії подій поки нема."}</span>
      <button class="btn secondary" type="button" data-reset>${state.q ? "Очистити пошук" : "Скинути фільтри"}</button></div>`;
    $("[data-reset]").onclick = () => { Object.assign(state, { when: null, cat: null, shown: PAGE }); if (state.q) { state.q = ""; $("[data-q]").value = ""; load(); } else render(); };
    more.hidden = true;
    return;
  }
  const from = append ? state.shown - PAGE : 0;
  const slice = state.list.slice(from, state.shown);
  more.disabled = true;
  if (!append) grid.innerHTML = skeletons(Math.min(8, slice.length));
  try {
    const got = await ensureCards(slice.map((e) => e.id));
    if (token !== renderToken) return;
    const html = got.map((card) => poster(card, state.byId.get(card.id))).join("");
    if (append) grid.insertAdjacentHTML("beforeend", html);
    else grid.innerHTML = html;
    grid.querySelectorAll(".poster:not(.reveal)").forEach((el, i) => { el.classList.add("reveal"); el.style.setProperty("--d", `${(i % 4) * 0.05}s`); });
    reveal(grid);
    alive(grid);
  } finally {
    more.disabled = false;
  }
  more.hidden = state.shown >= state.list.length;
}

function syncUrl() {
  const url = new URL(location.href);
  const set = (k, v) => (v ? url.searchParams.set(k, v) : url.searchParams.delete(k));
  set("city", state.city === "Київ" ? null : state.city);
  set("when", state.when); set("cat", state.cat); set("q", state.q); set("view", state.view === "map" ? "map" : null);
  history.replaceState(history.state, "", url);
}

// ---- Мапа: MapLibre зі свого домену (site/vendor), лише коли людина її відкрила. Стиль — порт стилю застосунку,
// тайли OpenFreeMap.
let mapReady;
function loadMap() {
  return mapReady ??= new Promise((resolve, reject) => {
    const css = Object.assign(document.createElement("link"), { rel: "stylesheet", href: "vendor/maplibre-gl@4.7.1/maplibre-gl.css" });
    const js = Object.assign(document.createElement("script"), { src: "vendor/maplibre-gl@4.7.1/maplibre-gl.js" });
    js.onload = () => {
      const city = cityOf(state.city);
      // Мапа у своєму вигляді займає весь екран під фільтрами, тож пересувається одним пальцем, як у застосунку.
      const map = new maplibregl.Map({ container: $("[data-map]"), style: mapStyle(dark), center: [city.lng, city.lat], zoom: 11.3, attributionControl: { compact: true }, dragRotate: false });
      map.addControl(new maplibregl.NavigationControl({ showCompass: false }), "top-right");
      map.on("load", () => { setupLayers(map); resolve(map); });
      matchMedia("(prefers-color-scheme: dark)").addEventListener("change", () => {
        if (isDark() === dark) return;
        dark = isDark(); tint();
        // Новий стиль скидає джерела й шари; обробники кліків прив'язані до id шарів і лишаються.
        map.once("style.load", () => addLayers(map));
        map.setStyle(mapStyle(dark));
      });
      map.on("moveend", () => updateHere(map));
      map.on("error", (e) => console.warn("map", e.error?.message));
    };
    js.onerror = () => { mapReady = null; reject(new Error("maplibre")); };
    document.head.append(css, js);
  });
}

// Тема мапи — як у сторінки: чорнильні кластери вдень, паперові вночі. Перемкнули тему системи — мапа міняє стиль слідом
// (раніше лишалась тією, з якою відкрилась).
const isDark = () => document.documentElement.dataset.theme === "dark" || (document.documentElement.dataset.theme !== "light" && matchMedia("(prefers-color-scheme: dark)").matches);
let dark = isDark(), ink, ground;
const tint = () => { ink = dark ? "#F6F0E4" : "#1B1712"; ground = dark ? "#14110D" : "#FFFDF8"; };
tint();

/** Кластер — теж квиток (DESIGN.md): 46×28, радіус 7, півкруглі вирізи 4,5 з боків, заливка чорнилом, край 2 кольором поверхні. */
function ticketImage(fill, edge, s = 2) {
  const w = 48, h = 30, r = 7, n = 4.5, x0 = 1, y0 = 1, x1 = w - 1, y1 = h - 1, cy = h / 2;
  const canvas = Object.assign(document.createElement("canvas"), { width: w * s, height: h * s });
  const g = canvas.getContext("2d");
  g.scale(s, s);
  g.beginPath();
  g.moveTo(x0 + r, y0); g.lineTo(x1 - r, y0); g.arcTo(x1, y0, x1, y0 + r, r);
  g.lineTo(x1, cy - n); g.arc(x1, cy, n, -Math.PI / 2, Math.PI / 2, true);
  g.lineTo(x1, y1 - r); g.arcTo(x1, y1, x1 - r, y1, r);
  g.lineTo(x0 + r, y1); g.arcTo(x0, y1, x0, y1 - r, r);
  g.lineTo(x0, cy + n); g.arc(x0, cy, n, Math.PI / 2, -Math.PI / 2, true);
  g.lineTo(x0, y0 + r); g.arcTo(x0, y0, x0 + r, y0, r);
  g.closePath();
  g.fillStyle = fill; g.fill();
  g.lineWidth = 2; g.strokeStyle = edge; g.stroke();
  return { width: w * s, height: h * s, data: g.getImageData(0, 0, w * s, h * s).data };
}

function addLayers(map) {
  map.addImage("ticket", ticketImage(ink, ground), { pixelRatio: 2 });
  map.addSource("events", { type: "geojson", data: geojson(), cluster: true, clusterRadius: 60, clusterMaxZoom: 15 });
  map.addLayer({ id: "clusters", type: "symbol", source: "events", filter: ["has", "point_count"],
    layout: { "icon-image": "ticket", "icon-size": ["interpolate", ["linear"], ["get", "point_count"], 2, 1, 60, 1.3],
      "icon-allow-overlap": true, "icon-ignore-placement": true, "text-allow-overlap": true,
      "text-field": ["get", "point_count_abbreviated"], "text-font": ["Noto Sans Bold"], "text-size": ["interpolate", ["linear"], ["get", "point_count"], 2, 13, 60, 16] },
    paint: { "text-color": ground } });
  map.addLayer({ id: "points", type: "circle", source: "events", filter: ["!", ["has", "point_count"]],
    paint: { "circle-color": ["match", ["get", "category"], ...Object.entries(CATEGORY_COLORS).flat(), ink],
      "circle-radius": ["interpolate", ["linear"], ["zoom"], 11, 7, 16, 10], "circle-stroke-width": 3, "circle-stroke-color": ground } });
}
function setupLayers(map) {
  addLayers(map);
  map.on("click", "clusters", async (event) => {
    const feature = event.features[0], source = map.getSource("events"), id = feature.properties.cluster_id;
    const zoom = await source.getClusterExpansionZoom(id);
    // Усі події в одній точці (заклад з афішею) — одразу список, а не зум до даху будинку.
    const leaves = zoom > 15 ? await source.getClusterLeaves(id, 100, 0) : [];
    if (leaves.length && new Set(leaves.map((f) => f.geometry.coordinates.join())).size === 1) {
      map.easeTo({ center: feature.geometry.coordinates, zoom: Math.max(map.getZoom(), 14) });
      showStack(leaves.map((f) => f.properties.id));
    } else map.easeTo({ center: feature.geometry.coordinates, zoom: zoom + 0.3 });
  });
  map.on("click", "points", (event) => {
    const box = [[event.point.x - 6, event.point.y - 6], [event.point.x + 6, event.point.y + 6]];
    const ids = [...new Set(map.queryRenderedFeatures(box, { layers: ["points"] }).map((f) => f.properties.id))];
    if (ids.length === 1) openEvent(ids[0], state.byId.get(ids[0]));
    else showStack(ids);
  });
  for (const layer of ["clusters", "points"]) {
    map.on("mouseenter", layer, () => { map.getCanvas().style.cursor = "pointer"; });
    map.on("mouseleave", layer, () => { map.getCanvas().style.cursor = ""; });
  }
}

const geojson = () => ({ type: "FeatureCollection", features: state.list.filter(onMap).map((e) => ({
  type: "Feature", geometry: { type: "Point", coordinates: [e.lng, e.lat] }, properties: { id: e.id, category: e.category } })) });

let mapCity = null;
async function renderMap() {
  try {
    const map = await loadMap();
    map.resize();
    map.getSource("events").setData(geojson());
    updateHere(map);
    if (mapCity !== state.city) {
      const city = cityOf(state.city);
      if (mapCity) map.flyTo({ center: [city.lng, city.lat], zoom: 11.3, duration: 1200 });
      mapCity = state.city;
    }
  } catch {
    $("[data-map]").innerHTML = `<div class="empty"><b>Мапа не завантажилась</b><span>Список подій працює й без неї.</span></div>`;
  }
}

/** Список під мапою: скільки подій у видимій частині — одна кнопка, яка відкриває їх стосом. */
function updateHere(map) {
  const bounds = map.getBounds();
  const ids = state.list.filter((e) => onMap(e) && bounds.contains([e.lng, e.lat])).map((e) => e.id);
  const here = $("[data-here]");
  here.textContent = ids.length ? `${plural(ids.length, EVENTS)} тут · списком` : "Тут поки тихо. Віддаліть мапу";
  here.disabled = !ids.length;
  here.onclick = () => showStack(ids);
}

/** Кілька подій в одній точці (заклад з афішею) або видима частина мапи — список поруч із мапою. */
async function showStack(ids) {
  $(".stack")?.remove();
  const panel = document.createElement("div");
  panel.className = "stack";
  panel.innerHTML = `<header><span>${ids.length > 100 ? `Тут ${plural(ids.length, EVENTS)}, найближчі 100` : `Тут подій: ${ids.length}`}</span><button type="button" aria-label="Закрити">${icon("close")}</button></header>`;
  $("[data-map]").append(panel);
  panel.querySelector("button").onclick = () => panel.remove();
  const got = (await ensureCards(ids.slice(0, 100))).sort((a, b) => Date.parse(a.starts_at) - Date.parse(b.starts_at));
  panel.insertAdjacentHTML("beforeend", got.map((card) => `<a class="mini" href="afisha.html?e=${encodeURIComponent(card.id)}" data-id="${esc(card.id)}">${stubTile(card)}
    <div><b>${esc(cardTitle(card))}</b><span>${esc(card.place_name || card.address || "")}</span></div></a>`).join(""));
}

// Подія за посиланням `?e=` відкривається поверх афіші.
const deepLink = params.get("e");
load().then(() => { if (deepLink) openEvent(deepLink, state.byId.get(deepLink)); });
reveal();
