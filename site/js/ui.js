// Спільне для лендингу й афіші: квитки подій, шторка події, шторка «У застосунку», поява під час прокрутки.
// Сайт — режим перегляду: дивитися, ділитися й купувати квиток можна тут, а піти, зберегти, нагадати й знайти
// компанію — у застосунку. Кожна така кнопка відкриває шторку з тим, що саме дасть застосунок.
import {
  APP_STORE_URL, PLAY_URL, CATEGORIES, CITIES, channelOf, eveOf, cardsByIds, eventSafety, displayTitle, cardTitle, overline, dayLabel, timeOf, stubParts,
  price, sourceNote, httpsOrNull, ticketHref, esc, otherDays, plural, qrPath, eventUrl, icsFile, googleCalendarUrl, addressLocked, lockedAddressText,
  eventCard, cardTicket, cardRow, cardRows, cardSheet, similarCard, similar, street, aboutHtml, nearWords, discoverWeek, fold, mapStyle,
} from "./poriad.js?v=61";

const ua = navigator.userAgent;
export const isIOS = /iPhone|iPad|iPod/.test(ua) || (navigator.platform === "MacIntel" && navigator.maxTouchPoints > 1);
export const isAndroid = /Android/.test(ua);
/** Підписи платформ — за перемикачем Google Play у poriad.js. */
export const PLATFORMS = PLAY_URL
  ? { short: "iPhone і Android", long: "Для iPhone з iOS 17 і Android 8+.", camera: "телефону" }
  : { short: "Для iPhone", long: "Поки лише для iPhone з iOS 17.", camera: "iPhone" };

// Від кореня сайту: шторки ui.js відкриваються й на сторінках події воркера (/e/{id}), де відносний шлях веде в /e/img.
export const icon = (name, cls = "ico") => `<svg class="${cls}" aria-hidden="true"><use href="/img/icons.svg#i-${name}"/></svg>`;

/** Картки за id з кешем: індекс приходить одразу, картки — порціями, коли їх видно. */
export const cards = new Map();
export async function ensureCards(ids) {
  const missing = ids.filter((id) => !cards.has(id));
  if (missing.length) for (const card of await cardsByIds(missing)) cards.set(card.id, card);
  return ids.map((id) => cards.get(id)).filter(Boolean);
}
export const remember = (list) => list.forEach((card) => cards.set(card.id, card));

/**
 * Фото з джерела; не завантажилось — зникає, і квиток лишається друкованим. Referer не ховаємо: джерело має бачити, що
 * обкладинку показує poriad.app, і мати змогу це закрити (docs/legal-audit-afisha-2026-10-28.md).
 */
export const photo = (card, lazy = true) => `<img src="${esc(card.image_url)}" alt="" ${lazy ? 'loading="lazy" ' : ""}decoding="async" data-photo>`;
// error не спливає, тож ловимо на зануренні: один обробник на всі фото, без onerror в HTML, який CSP не пустить.
document.addEventListener("error", (event) => { if (event.target.matches?.("img[data-photo]")) event.target.remove(); }, true);

const placeOf = (card) => card.place_name || card.address || card.city || "";
const href = (card) => `afisha.html?e=${encodeURIComponent(card.id)}`;
/** «3/8» на корінці — лише з першого учасника: «0/6» на вітрині читається як «нікого» (PRODUCT, принцип 3). */
export const seatsOf = (card) => card.origin === "community" && card.capacity && card.attendee_count > 0 ? `${card.attendee_count}/${card.capacity}` : null;
/** «Збираємо 5/8» — подія з порогом, що ще збирається (docs/gathering.md); без учасників — «Збираємо 8», як seatsOf. */
export const gatherOf = (card) => card.origin === "community" && card.status !== "cancelled" && card.gather_state === "gathering" && card.gather_min
  ? (card.attendee_count > 0 ? `${Math.min(card.attendee_count, card.gather_min)}/${card.gather_min}` : `${card.gather_min}`) : null;
const stamp = (text, cls = "", glyph = null) => `<span class="stamp ${cls}">${glyph ? icon(glyph) : ""}${esc(text)}</span>`;

/** Друк корінця: година табличними цифрами, день, а в зустрічі від людей — місця «3/8». `qr` — знак над годиною. */
export function stubPrint(card, { row = false, qr = "" } = {}) {
  const [time, day] = stubParts(card);
  const seats = seatsOf(card);
  const label = `${overline(card, new Date(), true)}${seats ? `, учасників ${seats}` : ""}`;
  const small = `<small>${esc(day)}</small>${seats ? `<span class="seats">${icon("people")}${esc(seats)}</span>` : ""}`;
  return `<div class="stub" role="img" aria-label="${esc(label)}">${qr}<b class="t">${esc(time)}</b>${row ? `<span class="side">${small}</span>` : small}</div>`;
}

/** Вертикальний квиток (PosterCard): обкладинка 4:5 зі штампом і ціною або друкована сторона; корінець 52 знизу. */
/** Живий відлік на обкладинці за 3 години до старту (js/live.js рахує щосекунди). */
const soon = (card) => `<span class="until" data-until="${esc(card.starts_at)}" data-within="10800000" aria-hidden="true" hidden></span>`;

export function poster(card, entry) {
  const image = httpsOrNull(card.image_url);
  const more = otherDays(entry?.sessions);
  const cost = price(card);
  const gather = gatherOf(card);
  const mark = card.status === "cancelled" ? ["Скасовано", "danger"] : gather ? [`Збираємо ${gather}`, ""] : card.origin === "community" ? ["Від людей", ""] : null;
  return `<article class="ticket v poster cat-${esc(card.category)}${image ? "" : " bare"}" data-id="${esc(card.id)}" data-ui>
  <a class="face" href="${href(card)}">
    ${image ? `<div class="cover">${photo(card)}${mark ? stamp(mark[0], `photo ${mark[1]}`) : ""}${cost ? `<span class="price">${esc(cost)}</span>` : ""}${soon(card)}</div>`
      : `<div class="printed">${mark ? stamp(mark[0], mark[1]) : ""}${soon(card)}</div>`}
    <h3>${esc(cardTitle(card))}</h3>
    <div class="where"><span class="dot"></span><span>${esc(placeOf(card))}</span></div>
    ${!image && cost ? `<div class="note">${esc(cost)}</div>` : ""}
    <div class="note">${more ? `Ще ${more} ${more === 1 ? "день" : more < 5 ? "дні" : "днів"} · ` : ""}${esc(sourceNote(card))}</div>
  </a>
  <button class="save" type="button" data-lock="save" aria-label="Зберегти в застосунку">${icon("bookmark")}</button>
  ${stubPrint(card, { row: true })}
</article>`;
}

export const skeletons = (n) => Array.from({ length: n }, () =>
  `<div class="ticket v poster skeleton" aria-hidden="true"><div class="face"><div class="cover"></div><div class="bar wide"></div><div class="bar"></div><div class="bar short"></div></div><div class="stub"></div></div>`).join("");

/** Великий горизонтальний квиток (EventHeroCard) для стрічки «Не пропустіть»: на корінці «зберегти» й час. */
export const heroCard = (card) => `<article class="ticket hero-ticket cat-${esc(card.category)}" data-id="${esc(card.id)}" data-ui>
  <a class="face" href="${href(card)}"><div class="cover">${photo(card)}${card.status === "cancelled" ? stamp("Скасовано", "photo danger") : ""}${price(card) ? `<span class="price">${esc(price(card))}</span>` : ""}${soon(card)}</div>
    <h3>${esc(cardTitle(card))}</h3><div class="where"><span class="dot"></span><span>${esc(placeOf(card))}</span></div>
    <div class="note"><span class="genre-word">${esc(CATEGORIES[card.category] || "Подія")}</span> · ${esc(sourceNote(card))}</div></a>
  <div class="stub"><button class="save" type="button" data-lock="save" aria-label="Зберегти в застосунку">${icon("bookmark")}</button>
    <div role="img" aria-label="${esc(overline(card, new Date(), true))}"><b class="t">${esc(stubParts(card)[0])}</b><small>${esc(stubParts(card)[1])}</small></div></div>
</article>`;

/** Малий корінець рядка (StubTile): година й дата числом на плитці кольору жанру. */
export function stubTile(card) {
  const [time, day] = stubParts(card, new Date(), true);
  return `<div class="ticket v stub-tile cat-${esc(card.category)}" aria-hidden="true" data-ui><div class="face"><b class="t">${esc(time)}</b></div><div class="stub"><small>${esc(day)}</small></div></div>`;
}

/** Клік по квитку відкриває шторку, кнопка «зберегти» — шторку застосунку. Посилання лишається справжнім. */
export function bindCards(root, entryOf = () => null) {
  root.addEventListener("click", (event) => {
    if (event.metaKey || event.ctrlKey || event.shiftKey || event.button !== 0) return;
    const lock = event.target.closest("[data-lock]");
    const target = event.target.closest("[data-id]");
    if (!target) return;
    event.preventDefault();
    const card = cards.get(target.dataset.id);
    if (lock) openInstall(lock.dataset.lock, card);
    else openEvent(target.dataset.id, entryOf(target.dataset.id));
  });
}

// ---- Шторки

function dialog(cls, close) {
  const el = document.createElement("dialog");
  el.className = cls;
  document.body.append(el);
  // Клік по затемненню (сам <dialog>, не його вміст) закриває. Типовий close — тут, а не в параметрі: замикання
  // в значенні параметра не бачить el з тіла функції (ReferenceError).
  el.addEventListener("click", (event) => { if (event.target === el) (close ?? (() => el.close()))(); });
  return el;
}

let eventDialog, installDialog;

/** Шторка події. Історія браузера: «Назад» закриває шторку, а посилання `?e=` можна скопіювати. */
export async function openEvent(id, entry = null) {
  eventDialog ??= setupEventDialog();
  const card = cards.get(id);
  eventDialog.innerHTML = `<div class="sheet-box"><button class="round close" type="button" data-close aria-label="Закрити">${icon("close")}</button><div class="sheet-scroll"></div></div>`;
  eventDialog.querySelector("[data-close]").onclick = closeEvent;
  if (!eventDialog.open) eventDialog.showModal();
  const url = new URL(location.href);
  url.searchParams.set("e", id);
  if (history.state?.event) history.replaceState({ event: id }, "", url);
  else {
    // Відкрито за посиланням `?e=`: під шторку кладемо сторінку без події, щоб «Назад» лишав людину на сайті.
    const under = new URL(location.href);
    under.searchParams.delete("e");
    history.replaceState(null, "", under);
    history.pushState({ event: id }, "", url);
  }
  try {
    const [full] = card ? [card] : await ensureCards([id]);
    if (!full) throw new Error("not found");
    renderEvent(full, entry);
  } catch {
    eventDialog.querySelector(".sheet-scroll").innerHTML = `<div class="detail lost"><div class="empty"><b>Подію не знайдено</b>
      <span>Її могли приховати, або вона вже минула.</span><button class="btn secondary" type="button" data-close>Повернутися до афіші</button></div></div>`;
    eventDialog.querySelectorAll("[data-close]").forEach((b) => { b.onclick = closeEvent; });
  }
}

function setupEventDialog() {
  const el = dialog("event-sheet", () => closeEvent());
  el.addEventListener("cancel", (event) => { event.preventDefault(); closeEvent(); });
  el.addEventListener("close", () => { document.title = baseTitle; });
  addEventListener("popstate", () => { if (!history.state?.event && el.open) el.close(); });
  return el;
}
const baseTitle = document.title;

function closeEvent() {
  if (history.state?.event) history.back();
  else eventDialog.close();
}

function renderEvent(card, entry) {
  const title = displayTitle(card.title), category = CATEGORIES[card.category] ? card.category : "social";
  document.title = `${title} — Поряд`;
  // Оголошення — афіша з кас і подія організатора без запису (`partner`): квитки за посиланням або вільний вхід.
  const imported = card.origin === "import", listed = card.origin !== "community", cancelled = card.status === "cancelled";
  const ticket = listed ? httpsOrNull(card.canonical_url) : null;
  const at = `${Number(card.latitude)},${Number(card.longitude)}`;
  const locked = addressLocked(card);
  const sessions = entry?.sessions?.length > 1 ? entry.sessions : null;
  const artists = card.artists ?? [], image = httpsOrNull(card.image_url), gather = gatherOf(card);
  const e = { ...card, category };
  const words = eventCard(e, { tag: "h2", cancelled, sellers: imported && card.source_name ? [card.source_name] : [] });
  const about = `${aboutHtml(card)}${artists.length ? `<h3>Хто виступає</h3><div class="artist-chips">${artists.map((a) =>
    `<button type="button" data-lock="artist" data-name="${esc(a.name)}">${esc(a.name)}${icon("bell")}</button>`).join("")}</div>` : ""}${image ? `<img class="shot" src="${esc(image)}" alt="" loading="lazy" decoding="async" data-photo>` : ""}`;
  const more = sessions ? otherDays(sessions) : 0;
  if (more) words.till = `ще ${plural(more, ["дата", "дати", "дат"])}`;

  eventDialog.innerHTML = `<div class="sheet-box"><div class="sheet-scroll"><div class="card-page g-${category}">
  ${cardTicket(e, words, { category, live: !cancelled, off: cancelled,
    art: `<div class="art cat-${category}">${icon(category, "glyph")}${image ? photo(card, false) : ""}</div>`,
    top: `<button class="round back" type="button" data-close aria-label="Закрити">${icon("close")}</button>
      <button class="round share" type="button" data-share aria-label="Поділитися">${icon("share")}</button>
      <button class="round bookmark" type="button" data-lock="save" aria-label="Зберегти">${icon("bookmark")}</button>`,
    stub: sessions ? ["button", 'type="button" popovertarget="card-dates"'] : cancelled ? null : ["button", 'type="button" data-lock="remind"'] })}
  ${gather ? `<div class="gather"><b>Відбудеться, якщо збереться ${Number(card.gather_min)}</b><span>${card.attendee_count > 0 ? `Вже ${esc(gather.replace("/", " з "))}` : `Ще ${Number(card.gather_min)}`}</span></div>` : ""}
  <div class="card-text">${words.chips}${words.about}
    ${about ? `<button class="card-more" type="button" popovertarget="card-about">Детальніше${icon("chevron", "ico go")}</button>` : ""}</div>
  ${words.rows}
  <div data-similar data-event="${esc(card.id)}" data-city="${esc(card.city ?? "")}" data-category="${category}" data-starts="${esc(card.starts_at)}" data-tz="${esc(card.time_zone || "Europe/Kyiv")}" data-title="${esc(card.title)}"${cancelled ? " data-off" : ""}></div>
  <div class="card-foot"><p>${esc(sourceNote(card))}</p><a href="mailto:hello@poriad.app?subject=${esc(encodeURIComponent(`Скарга на подію: ${eventUrl(card)}`))}">Поскаржитись</a></div>
  <div class="ticket app-only" data-ui>
    <div class="face"><b>У застосунку ця подія — не просто сторінка</b>
      <ul><li>${icon("bell")}Збережіть, і ми нагадаємо напередодні</li><li>${icon("people")}«Шукаю компанію» — знайдіть, з ким піти</li>
        <li>${icon("bookmark")}«Мої події» й експорт у календар</li><li>${icon("map")}Мапа: що ще відбувається поряд</li></ul>
      <button class="btn primary" type="button" data-lock="app">Завантажити «Поряд»</button></div>
    <div class="stub">${icon("ticket")}</div>
  </div>
  <div class="card-bar"><div class="say"><b>${words.word}</b>${words.note ? `<p>${words.note}</p>` : ""}</div>
    ${cancelled && !ticket ? "" : ticket ? `<a class="btn primary" data-ticket href="${esc(ticketHref(ticket))}" target="_blank" rel="noopener nofollow">${cancelled ? "Повернути квиток" : "Купити квиток"}</a>`
      : card.origin === "partner" ? `<p class="closed">Вхід без запису</p>`
      : `<button class="btn primary" type="button" data-lock="join">${card.approval_required ? "Подати заявку" : "Приєднатися"}</button>`}</div>
  ${about ? cardSheet({ id: "card-about", category, title: "Про подію", body: about }) : ""}
  ${cardSheet({ id: "card-place", category, title: esc(card.place_name || (locked ? "" : street(card)) || card.city || "Місце"),
    note: locked ? esc(lockedAddressText(card)) : esc((card.address && card.address !== card.place_name ? card.address : card.city) ?? ""),
    body: `${locked ? "" : `<div class="card-map" data-lat="${Number(card.latitude)}" data-lng="${Number(card.longitude)}" hidden></div>
      <div class="card-go"><a class="btn primary" href="https://www.google.com/maps/dir/?api=1&destination=${at}" target="_blank" rel="noopener">Маршрут</a>
        <a class="btn secondary" href="https://www.google.com/maps/search/?api=1&query=${at}" target="_blank" rel="noopener">На мапі</a></div>`}
      <div class="safety" hidden></div>
      ${card.place_id ? cardRows([cardRow({ icon: "bell", title: "Скажемо, коли тут з’явиться щось нове", end: `<button class="act" type="button" data-lock="follow">Стежити</button>` })]) : ""}` })}
  ${listed ? "" : cardSheet({ id: "card-people", category, title: "Хто йде", note: card.capacity ? `${Number(card.attendee_count) || 0} з ${Number(card.capacity)} місць` : "",
    body: `${cardRows([cardRow({ icon: "person", title: esc(card.organizer_name || "Організатор"), sub: "організовує" })])}<p class="fine">Імена бачать лише ті, хто йде.</p>` })}
  ${sessions ? cardSheet({ id: "card-dates", category, title: "Дати", note: `Дат у прокаті: ${sessions.length}`, body: `<div class="sessions">${sessions.slice(0, 12).map((s) =>
    `<button type="button" data-session="${esc(s.id)}"${s.id === card.id ? ' aria-current="true"' : ""}>${esc(dayLabel(new Date(s.startsAt), s.tz))} · ${esc(timeOf(new Date(s.startsAt), s.tz))}</button>`).join("")}
    ${sessions.length > 12 ? `<span>і ще ${sessions.length - 12}</span>` : ""}</div>
    <button class="btn secondary" type="button" data-lock="remind">${icon("calendar-add")}Додати в календар</button>` }) : ""}
  </div></div></div>`;

  eventDialog.querySelector("[data-close]").onclick = closeEvent;
  const heading = eventDialog.querySelector(".card-ticket h2");
  Object.assign(heading, { id: "sheet-title", tabIndex: -1 });
  eventDialog.setAttribute("aria-labelledby", "sheet-title");
  heading.focus({ preventScroll: true });
  eventDialog.querySelector("[data-share]").onclick = () => share(card);
  eventDialog.querySelectorAll("[data-session]").forEach((button) => {
    button.onclick = () => { if (button.dataset.session !== card.id) openEvent(button.dataset.session, entry); };
  });
  eventDialog.querySelectorAll("[data-lock]").forEach((button) => {
    button.onclick = () => openInstall(button.dataset.lock, card, button.dataset.name);
  });
  // Картка рейки відкриває подію тут же; нова вкладка — як звичайне посилання.
  eventDialog.querySelector("[data-similar]").onclick = (event) => {
    const near = event.target.closest("[data-id]");
    if (!near || event.metaKey || event.ctrlKey || event.shiftKey) return;
    event.preventDefault();
    openEvent(near.dataset.id);
  };
  enliven(eventDialog);
  renderSafety(card);
}

/** Жива частина картки (сторінка /e/{id} і шторка афіші): мапа, щойно відкрили шторку місця, і рейка «Схоже цими днями». */
export function enliven(root) {
  const map = root.querySelector(".card-map");
  if (map) map.closest("[popover]").addEventListener("toggle", (event) => {
    if (event.newState !== "open" || !map.hidden) return;
    map.hidden = false;
    placeMap(map).catch(() => { map.hidden = true; });
  });
  const box = root.querySelector("[data-similar]");
  if (!box) return;
  // Індекс міста — сотні кілобайтів: беремо його, лише коли до рейки догортають.
  const near = new IntersectionObserver(([seen]) => {
    if (!seen.isIntersecting) return;
    near.disconnect();
    showSimilar(box).catch(() => {});
  }, { rootMargin: "400px" });
  near.observe(box);
}

async function placeMap(box) {
  const { loadLibre } = await import("./city.js?v=61");
  await loadLibre();
  const at = [Number(box.dataset.lng), Number(box.dataset.lat)];
  const theme = document.documentElement.dataset.theme;
  const dark = theme === "dark" || (theme !== "light" && matchMedia("(prefers-color-scheme: dark)").matches);
  const map = new maplibregl.Map({ container: box, style: mapStyle(dark), center: at, zoom: 15, interactive: false, attributionControl: { compact: true } });
  new maplibregl.Marker({ color: getComputedStyle(box).getPropertyValue("--g").trim() || "#1B1712" }).setLngLat(at).addTo(map);
}

async function showSimilar(box) {
  const { event: id, city, category, starts, tz, title } = box.dataset;
  const { index } = await discoverWeek(city);
  const rail = similar(fold(index), { id, category, starts_at: starts, time_zone: tz, title });
  if (!rail) return;
  const order = new Map(rail.ids.map((key, n) => [key, n]));
  const list = (await ensureCards(rail.ids)).filter((card) => card.status !== "cancelled").sort((a, b) => order.get(a.id) - order.get(b.id));
  if (list.length < 2 || !box.isConnected) return;
  box.className = "card-rail";
  box.innerHTML = `<h2>${"off" in box.dataset ? "Натомість цими днями" : rail.title}${rail.all ? `<a href="/afisha.html?city=${encodeURIComponent(city)}&cat=${category}">Усі ${rail.all}</a>` : ""}</h2><div>${list.map((card) => similarCard(card)).join("")}</div>`;
}

const SHELTER_KINDS = { metro: "Метро", underpass: "Підземний перехід", parking: "Підземний паркінг", basement: "Укриття" };

/** Безпека — як у застосунку: найближчі укриття (відкриті дані КМДА) і комендантська в шторці місця. Збій лише ховає їх. */
async function renderSafety(card) {
  const block = eventDialog.querySelector(".safety");
  try {
    const safety = await eventSafety(card.id);
    if (!block.isConnected) return;
    const shelters = safety?.shelters ?? [], curfew = safety?.curfew, near = nearWords(shelters);
    if (!shelters.length && !curfew) return;
    const note = eventDialog.querySelector('[popovertarget="card-place"] small');
    if (near && note && !addressLocked(card)) note.textContent = near;
    block.innerHTML = `${cardRows([
      ...shelters.map((s) => cardRow({ icon: "shield", title: `${esc(SHELTER_KINDS[s.kind] || "Укриття")} · ${Number(s.distance_m)} м`, sub: esc([s.address, s.accessible ? "є пандус" : null].filter(Boolean).join(" · ")), tag: "a",
        attrs: `href="https://www.google.com/maps/dir/?api=1&destination=${Number(s.latitude)},${Number(s.longitude)}&travelmode=walking" target="_blank" rel="noopener"` })),
      curfew ? cardRow({ icon: "clock", title: `Комендантська в місті: ${esc(curfew.starts)}–${esc(curfew.ends)}` }) : "",
    ])}${shelters.length ? `<p class="fine">Укриття — за відкритими даними КМДА (CC BY). Адреса веде до маршруту.</p>` : ""}`;
    block.hidden = false;
  } catch { /* блок лишається прихованим */ }
}

export async function share(card) {
  const url = `https://poriad.app/e/${card.id}`;
  const title = displayTitle(card.title);
  if (navigator.share) {
    try { await navigator.share({ title, text: `${title} — ${overline(card)}`, url }); } catch { /* скасовано */ }
    return;
  }
  try { await navigator.clipboard.writeText(url); toast("Посилання скопійовано"); }
  catch { prompt("Посилання на подію", url); }
}

let toastTimer;
export function toast(text) {
  let el = document.querySelector(".toast");
  if (!el) { el = document.createElement("div"); el.className = "toast"; el.setAttribute("role", "status"); document.body.append(el); }
  el.textContent = text;
  el.classList.add("on");
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => el.classList.remove("on"), 2200);
}

// ---- «У застосунку»: що саме дасть застосунок у цю мить, і як його поставити.

const REASONS = {
  save: ["Збережіть на потім", "Подія чекатиме в «Моїх подіях», а напередодні о 18:00 прийде нагадування."],
  remind: ["Нагадаємо вчасно", "Збережіть подію в застосунку, і він нагадає напередодні о 18:00."],
  company: ["Шукаєте, з ким піти?", "Зберіть невелику компанію на цю подію: хто хоче долучитися, надсилає запит, а ви вирішуєте, кого взяти."],
  join: ["Приєднатися — в застосунку", "Одна кнопка, і ви в списку. Немає місць — станете в чергу, і звільнене місце дістанеться першому."],
  follow: ["Стежте за цим місцем", "Скажемо, щойно тут з’явиться нова подія. Так само — за артистами й організаторами."],
  artist: ["Стежте за артистом", "Дізнавайтеся про нові концерти першими: Поряд надішле сповіщення."],
  create: ["Зберіть своїх", "Три кроки: опис, точка на мапі, час і кількість місць. Учасники, черга й чат уже всередині."],
  app: ["Поряд у телефоні", "Афіша міста на мапі, нагадування, компанія для походу й свої зустрічі завжди під рукою."],
};

/** Штамп, який квиток отримав би в застосунку після цієї дії (`eventState`; DESIGN.md: штамп — лише стан). */
function stateAfter(reason, card) {
  if (card.status === "cancelled") return ["Скасовано", "danger"];
  if (reason === "join") return card.approval_required ? ["Запит надіслано", "accent", "queue"] : ["Ви йдете", "success", "check"];
  return { remind: eveOf(card) > Date.now() ? ["Нагадаємо напередодні", "", "bell"] : null, company: ["Шукаю компанію", "", "people"], follow: ["Ви стежите", "", "check"], artist: ["Ви стежите", "", "check"] }[reason];
}

/** Квиток події в шторці: штамп стану, назва, місце; на корінці — QR на poriad.app/e/{id} (на телефоні — лише час). */
function passTicket(card, reason) {
  const state = stateAfter(reason, card);
  return `<div class="ticket pass cat-${esc(card.category)}" data-ui>
    <div class="face">${state ? stamp(...state) : ""}<b class="name">${esc(displayTitle(card.title))}</b>
      <div class="where"><span class="dot"></span><span>${esc(placeOf(card))}</span></div>
      <div class="note"><span class="genre-word">${esc(CATEGORIES[card.category] || "Подія")}</span> · ${esc(sourceNote(card))}</div></div>
    ${stubPrint(card, { qr: qrSvg(eventUrl(card)) })}
  </div>`;
}

let icsUrl;
/** «Нагадати» на сайті теж працює: файл .ics із нагадуванням за годину або Google Календар. */
function calendarLinks(card) {
  if (icsUrl) URL.revokeObjectURL(icsUrl);
  icsUrl = URL.createObjectURL(new Blob([icsFile(card)], { type: "text/calendar;charset=utf-8" }));
  const file = displayTitle(card.title).replace(/[\\/:*?"<>|]+/g, " ").replace(/\s+/g, " ").trim().slice(0, 60) || "poriad";
  return `<div class="cal"><a class="btn secondary" href="${icsUrl}" download="${esc(file)}.ics">${icon("calendar")}Додати в календар</a>
    <a class="btn secondary" href="${esc(googleCalendarUrl(card))}" target="_blank" rel="noopener">Google Календар</a></div>`;
}

export function openInstall(reason = "app", card = null, name = null) {
  installDialog ??= dialog("install");
  let [title, lead] = REASONS[reason] || REASONS.app;
  if (reason === "follow" && card?.place_name) title = `Стежте за «${card.place_name}»`;
  if (reason === "artist" && name) title = `Стежте за ${name}`;
  const calendar = (reason === "remind" || reason === "save") && card && card.status !== "cancelled";
  // «Напередодні» на сьогоднішню подію вже минуло: застосунок не нагадає, тож і не обіцяємо.
  const eve = card && eveOf(card) > Date.now();
  if (card && !eve && reason === "save") lead = "Подія чекатиме в «Моїх подіях».";
  if (calendar && reason === "remind") lead = `Додайте подію у свій календар: нагадування спрацює за годину до початку.${eve ? " А застосунок нагадає напередодні." : ""}`;
  if (calendar && reason === "save") lead += " Без застосунку можна додати її в календар.";
  const city = !["join", "create"].includes(reason) && CITIES.find((c) => c.name === card?.city);
  installDialog.innerHTML = `<div class="install-box">
  <button class="round" type="button" data-close aria-label="Закрити">${icon("close")}</button>
  ${card ? "" : `<img class="app-icon" src="icon.png" alt="">`}
  <h2>${esc(title)}</h2><p class="lead">${esc(lead)}</p>
  ${card ? passTicket(card, reason) : `<ul><li><i>${icon("bell")}</i>Нагадування й п’ятничний дайджест вихідних</li>
    <li><i>${icon("people")}</i>«Шукаю компанію» і чат учасників</li>
    <li><i>${icon("map")}</i>Мапа подій навколо вас і свої зустрічі</li></ul>`}
  ${calendar ? calendarLinks(card) : ""}
  ${card && isIOS ? `<a class="btn secondary open-app" href="poriad://event/${esc(card.id)}">Уже є застосунок? Відкрити подію</a>` : ""}
  <div class="get"><div class="stores">${storeLink()}<small>${PLATFORMS.long.slice(0, -1)}</small></div>
    ${card ? `<small class="scan">Наведіть камеру ${PLATFORMS.camera} на корінець, і подія відкриється на телефоні</small>` : qr(`Наведіть камеру ${PLATFORMS.camera}`)}</div>
  ${city ? `<a class="tg-link" href="${channelOf(city)}" target="_blank" rel="noopener">Застосунок потім? Події ${esc(city.of)} щодня в Telegram</a>` : ""}
</div>`;
  installDialog.querySelector("[data-close]").onclick = () => installDialog.close();
  if (!installDialog.open) installDialog.showModal();
}

const appStoreBadge = () => `<a class="store" href="${APP_STORE_URL}" target="_blank" rel="noopener">${icon("apple")}<span><small>Завантажити в</small>App Store</span></a>`;
const playBadge = (cls = "store") => `<a class="${cls}" href="${PLAY_URL}" target="_blank" rel="noopener">${icon("play")}<span><small>Завантажити з</small>Google Play</span></a>`;
/** Значки сторів: на Android Google Play першим; поки Play вимкнено — лише App Store. */
export const storeLink = () => !PLAY_URL ? appStoreBadge() : isAndroid ? playBadge() + appStoreBadge() : appStoreBadge() + playBadge();

/** Статична розмітка лендингу: значок Google Play поруч із кожним `[data-store]` і підписи `[data-platforms]`. */
export function applyStores(root = document) {
  if (!PLAY_URL) return;
  root.querySelectorAll("[data-store]").forEach((a) => a.insertAdjacentHTML(isAndroid ? "beforebegin" : "afterend", playBadge(a.className)));
  root.querySelectorAll("[data-platforms]").forEach((el) => { el.textContent = PLATFORMS[el.dataset.platforms]; });
}

/** QR-код посилання; без `label` він прихований від екранного читача, бо підпис стоїть поруч. */
function qrSvg(url, label = null) {
  const code = qrPath(url);
  return code ? `<svg class="code" viewBox="0 0 ${code.size} ${code.size}" shape-rendering="crispEdges" ${label ? `role="img" aria-label="QR-код: ${esc(label)}"` : 'aria-hidden="true"'}><path stroke="currentColor" d="${code.path}"/></svg>` : "";
}
/** QR на poriad.app/app: сторінка сама веде в потрібний стор. */
export const qr = (caption) => `<div class="qr">${qrSvg("https://poriad.app/app", "poriad.app/app")}<small>${esc(caption)}</small></div>`;

// ---- Дрібне спільне

/** Поява блоків під час прокрутки. Без IntersectionObserver усе видно одразу. */
export function reveal(root = document) {
  window.poriadReady = true;
  const items = root.querySelectorAll(".reveal:not(.in)");
  if (!("IntersectionObserver" in window)) { items.forEach((el) => el.classList.add("in")); return; }
  const io = new IntersectionObserver((entries) => entries.forEach((e) => {
    if (e.isIntersecting) { e.target.classList.add("in"); io.unobserve(e.target); }
  }), { rootMargin: "0px 0px -8% 0px" });
  items.forEach((el) => io.observe(el));
}

/** Кнопки «Завантажити» з `data-lock` поза картками. */
export function bindLocks(root = document) {
  root.querySelectorAll("[data-lock]:not([data-id] [data-lock])").forEach((el) => {
    if (el.dataset.lock === "app" && el.href && (isIOS || (isAndroid && PLAY_URL))) { el.href = isIOS ? APP_STORE_URL : PLAY_URL; return; }
    el.addEventListener("click", (event) => { event.preventDefault(); openInstall(el.dataset.lock); });
  });
}

/** Місто, яке людина вибирала минулого разу. Сховище може бути недоступне — тоді Київ. */
export const savedCity = {
  get() { try { return localStorage.getItem("poriad.city"); } catch { return null; } },
  set(name) { try { localStorage.setItem("poriad.city", name); } catch { /* приватне вікно */ } },
};
