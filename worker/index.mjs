// Cloudflare Worker перед GitHub Pages на весь домен (`poriad.app/*`): сторінка події `poriad.app/e/{id}` з прев'ю
// для Telegram, сторінки міст і файли, за якими iOS і Android перевіряють, що посилання належать застосунку. Решту
// бере з Pages і додає до HTML заголовки безпеки: токен входу в localStorage бачить кожна сторінка домену. Дані —
// публічний RPC `event_details`, той самий, що бачить гість у застосунку: приховані й приватні події він не віддає.

// Назви, дати й ціна — ті самі правила, що на сайті (site/js/poriad.js, порт TitleRules і формату застосунку).
// wrangler збирає цей імпорт у воркер; той самий файл сайт віддає браузеру.
import { displayTitle, overline, stubParts, price, httpsOrNull, ticketHref, esc, linkify, CATEGORIES, playUrl, discover, cardsByIds, toEntry, fold, soonFirst, tierFirst, inWhen, dayLabel, timeOf, cityOf, plural, EVENTS, icsFile, payNote, payWhen, payWay, PAY_ONLINE_FINE, refundText, addressLocked, lockedAddressText, offerPeople, nightDay, nightTime, nightStub, nightGroups, CITIES, discoverArgs, HOLIDAY, holidayEnd } from "../site/js/poriad.js";
import { tonight, weekOf, programRows, genreLinks, allText } from "../site/js/program.js";
import { kabinetPage } from "./kabinet.mjs";
import { track } from "./track.mjs";
import { VENUES, VENUE_OF } from "./venues.mjs";
export { esc };

// Мітка ct: завантаження зі сторінок подій (event) і з запрошень (invite) окремо від сайту (site/js/poriad.js).
const appStoreUrl = (ct) => `https://apps.apple.com/app/apple-store/id6813543772?pt=129478154&ct=${ct}&mt=8`;
// Порожньо, коли в site/js/poriad.js вимкнено PLAY_LIVE: тоді кнопку Google Play не показуємо. Мітка utm — та сама.
const IOS_APP_ID = "QTYQMJ94D2.app.poriad.ios";
// Play Console → Test and release → App integrity → App signing: SHA-256 ключа підпису застосунку
// (збірки з Play) і ключа завантаження (локальні prodRelease). Без них Android відкриває посилання в браузері.
const ANDROID_CERT_FINGERPRINTS = [
  "E4:3A:7F:9B:CF:4B:A5:BE:77:92:7D:80:00:4A:A9:56:D1:00:B0:42:43:FD:DC:7B:B5:61:EA:C8:91:9E:C1:00",
  "34:B7:9F:9D:37:41:74:DC:66:54:E3:6C:3E:CE:AB:04:E2:ED:5C:60:8F:49:8B:0C:6D:C4:7C:2F:78:EA:06:03",
];
const CACHE_SECONDS = 300;
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
// Анонс з Instagram закладу (джерело `instagram`), як `Listing.fromInstagram` у застосунку.
const INSTAGRAM = /^https:\/\/(www\.)?instagram\.com\//;
// Токен «Покликати з собою» (docs/invites.md): 128 біт у base64url.
const INVITE = /^[A-Za-z0-9_-]{22}$/;
// Хеш єдиного вбудованого скрипта (кнопка «Поділитися» внизу layout: ділиться адресою без запрошення — хто ділиться
// зі сторінки, той не кличе); worker/headers.test.mjs звіряє його з текстом. Не експорт: workerd приймає з модуля
// лише обробники.
const SHARE_SCRIPT_HASH = "sha256-jSzQzkOzijHE4QQonaYxQFjt59YF0NEivzZqmyVNC6g=";

// ---- CSP: кожен маршрут збирає свою з частин. Обкладинки — з сайтів продавців, тож img-src https:; маячок Cloudflare
// Web Analytics Cloudflare вставляє в сторінку сам (скрипт зі static.cloudflareinsights.com, дані — на
// cloudflareinsights.com); решта — лише свій домен. Жодних inline-скриптів і стилів, крім хешу «Поділитися».
const BASE = {
  "default-src": "'self'", "img-src": "'self' https: data:", "script-src": "'self' https://static.cloudflareinsights.com",
  "connect-src": "'self' https://cloudflareinsights.com", "style-src": "'self'", "font-src": "'self'",
  "object-src": "'none'", "base-uri": "'none'", "form-action": "'none'", "frame-ancestors": "'none'",
};
const SHARE = { "script-src": `'${SHARE_SCRIPT_HASH}'` };
// MapLibre (site/vendor): тайли й шрифти — OpenFreeMap, воркери й картинки іконок — з blob:.
const MAP = { "connect-src": "https://tiles.openfreemap.org", "worker-src": "blob:", "child-src": "blob:", "img-src": "blob:" };
// Адреси в редакторі події (site/js/geo.js) — у Photon напряму: запити з Workers він відхиляє.
const GEO = { "connect-src": "https://photon.komoot.io" };
// Вхід, запис і RPC зі сторінки — у Supabase напряму; фото й відео подій — з його сховища.
const supabase = (env) => ({ "connect-src": env.SUPABASE_URL });
const storage = (env) => ({ "media-src": env.SUPABASE_URL && `${env.SUPABASE_URL}/storage/v1/object/public/` });
// Кабінет перевіряє вибране відео (тривалість, постер) до вивантаження — з blob:.
const LOCAL_MEDIA = { "media-src": "blob:" };
// Скріншот оплати в розмові — з приватного бакета з токеном людини, тож показуємо його з blob:.
const PROOFS = { "img-src": "blob:" };

/** Частини CSP → рядок: значення однієї директиви склеюються, порожні пропускаються. */
function csp(...parts) {
  const out = {};
  for (const part of parts) for (const [name, value] of Object.entries(part)) if (value) out[name] = out[name] ? `${out[name]} ${value}` : value;
  return Object.entries(out).map(([name, value]) => `${name} ${value}`).join("; ");
}
const CSP = {
  event: (env) => csp(BASE, SHARE, supabase(env), storage(env), PROOFS),
  city: () => csp(BASE, SHARE),
  // Сторінка закладу чи артиста з «Замовити» (docs/orders.md): форма запиту входить і пише в Supabase напряму.
  profile: (env) => csp(BASE, SHARE, supabase(env)),
  pages: (env) => csp(BASE, MAP, supabase(env), storage(env), LOCAL_MEDIA),
  // Кабінет (worker/kabinet.mjs) тримає токен організатора: картинки — лише свої, сховище й прев'ю з blob:, а не будь-який https.
  kabinet: (env) => csp({ ...BASE, "img-src": "'self' data:" }, MAP, GEO, supabase(env), storage(env), LOCAL_MEDIA,
    { "img-src": env.SUPABASE_URL && `${env.SUPABASE_URL}/storage/v1/object/public/` }),
};

const securityHeaders = (policy) => ({
  "strict-transport-security": "max-age=31536000",
  "x-content-type-options": "nosniff",
  "x-frame-options": "DENY",
  "referrer-policy": "strict-origin-when-cross-origin",
  "content-security-policy": policy,
});

// ---- Маршрути: перший збіг шляху. Новий маршрут — рядок тут (обробник отримує request, env, ctx і збіг регулярки).
const readOnly = (handler) => (request, ...rest) =>
  request.method === "GET" || request.method === "HEAD" ? handler(request, ...rest) : new Response(null, { status: 405 });
const ROUTES = [
  [/^\/(?:index\.html)?$/, homeRoute],
  [/^\/sitemap\.xml$/, readOnly(sitemapRoute)],
  [/^\/\.well-known\/apple-app-site-association$/, () => json(appleAssociation())],
  [/^\/\.well-known\/assetlinks\.json$/, () => json(androidAssociation())],
  [/^\/afisha\//, readOnly(cityRoute)],
  [/^\/e\/([^/]+)\.ics$/, readOnly(icsRoute)],
  [/^\/e\/([^/]+)\/?$/, readOnly(eventRoute)],
  [/^\/(p|a)\/([^/]+)\/?$/, readOnly(profileRoute)],
  [/^\/w\/([^/]+)\/?$/, readOnly(wallRoute)],
  [/^\/kabinet(?:\.html)?$/, readOnly(async (request, env) => kabinetPage(await pages(request, env, CSP.kabinet(env))))],
  [/^\/api\/week$/, readOnly(weekRoute)],
  [/^\/api\/t$/, track],
];

export default {
  async fetch(request, env, ctx) {
    const { pathname } = new URL(request.url);
    for (const [path, handler] of ROUTES) {
      const match = pathname.match(path);
      if (match) return handler(request, env, ctx, match);
    }
    return pages(request, env);
  },
};

/**
 * Решта сайту — GitHub Pages: запит воркера у власну зону Cloudflare шле на origin з DNS, а не знову у воркер
 * (не вмикати global_fetch_strictly_public — тоді він піде через інтернет назад сюди). У `wrangler dev --env dev`
 * origin — локальна тека site/ (assets). До HTML додаємо заголовки безпеки, решту (js, css, шрифти) не чіпаємо.
 */
async function pages(request, env, policy = CSP.pages(env)) {
  const response = await (env.ASSETS ? env.ASSETS.fetch(request) : fetch(request));
  if (!response.headers.get("content-type")?.startsWith("text/html")) return response;
  const out = new Response(response.body, response);
  for (const [name, value] of Object.entries(securityHeaders(policy))) out.headers.set(name, value);
  return out;
}

async function eventRoute(request, env, ctx, match) {
  const url = new URL(request.url);
  // Запрошення: сторінка з ім'ям того, хто кличе, особиста — повз спільний кеш в обидва боки. Невідомий чи
  // протухлий токен дає звичайну сторінку з кешу.
  const by = url.searchParams.get("by");
  const inviter = by && INVITE.test(by) ? await inviterOf(by, match[1], env) : null;
  if (inviter) return eventResponse(match[1], env, { by, name: inviter });

  // Telegram, месенджери й люди відкривають одне посилання хвилями: кеш на краю, а не запит у базу щоразу.
  // Ключ у нижньому регістрі: UUID приймаємо без огляду на регістр, тож варіанти однієї адреси не оминають кеш.
  const cacheKey = new Request(url.origin + url.pathname.toLowerCase());
  const cached = await caches.default.match(cacheKey);
  if (cached) return cached;
  const response = await eventResponse(match[1], env);
  if (response.status === 200 || response.status === 404) ctx.waitUntil(caches.default.put(cacheKey, response.clone()));
  return response;
}

/**
 * Тиждень міста для головної (site/js/home.js → discoverWeek): той самий `discover_events`, що бачить гість, але з кешу
 * на краю. Холодний запит у базу на prod іде 3+ с, з кешу — десятки мілісекунд. Кеш, старший за хвилину, віддаємо
 * одразу й оновлюємо у фоні; збій бази при оновленні лишає старий. Місто — лише зі списку: інших запитів маршрут не робить.
 */
const WEEK_FRESH_MS = 60_000;
export async function weekRoute(request, env, ctx, _match, now = Date.now()) {
  const city = new URL(request.url).searchParams.get("city");
  if (!CITIES.some((c) => c.name === city)) return new Response(null, { status: 404 });
  const key = new Request(`https://poriad.app/api/week?city=${encodeURIComponent(city)}`);
  const fill = async () => {
    const upstream = await fetch(`${env.SUPABASE_URL}/rest/v1/rpc/discover_events`, {
      method: "POST", headers: { apikey: env.SUPABASE_KEY, "content-type": "application/json" }, body: JSON.stringify(discoverArgs(city)),
    });
    if (!upstream.ok) throw new Error(`discover_events ${upstream.status}`);
    const response = new Response(await upstream.text(), {
      headers: { "content-type": "application/json", "cache-control": "public, max-age=60, s-maxage=900", "x-filled": String(now) },
    });
    await caches.default.put(key, response.clone());
    return response;
  };
  const cached = await caches.default.match(key);
  if (cached) {
    if (now - Number(cached.headers.get("x-filled")) > WEEK_FRESH_MS) ctx.waitUntil(fill().catch(() => {}));
    return cached;
  }
  return fill().catch(() => new Response(null, { status: 502 }));
}

/**
 * Головна: сторінка з Pages, у яку між мітками `<!--ssr:…-->` вставлено живу афішу Києва, — пошуковик бачить події, жанри
 * й розмітку без скриптів. Верх сторінки шлемо одразу, а рядки — коли відповість база (холодний запит іде 3+ с), тож
 * людина не чекає на білому екрані. Збій чи запізно — лишається те, що в самій сторінці, і в кеш таке не потрапляє.
 */
const HOME_WAIT_MS = 6_000;
async function homeRoute(request, env, ctx) {
  if (request.method !== "GET") return pages(request, env);
  const { origin } = new URL(request.url);
  const key = new Request(`${origin}/?ssr`);
  const cached = await caches.default.match(key);
  if (cached) return cached;
  // Без If-None-Match: 304 від Pages не мав би тіла, куди вставляти.
  const page = await pages(new Request(`${origin}/`), env);
  const source = page.status === 200 ? await page.clone().text() : "";
  // Перший кадр іде одразу, не чекаючи бази: число подій йому допише js/home.js, а в кеш лягає вже живе.
  const cut = source.indexOf("<!--ssr:", source.indexOf('id="tonight"'));
  if (cut < 0) return page;
  const headers = new Headers(page.headers);
  for (const name of ["etag", "last-modified", "content-length"]) headers.delete(name);
  headers.set("cache-control", `public, max-age=${CACHE_SECONDS}`);
  const { readable, writable } = new TransformStream();
  const send = async () => {
    const out = writable.getWriter(), text = new TextEncoder();
    await out.write(text.encode(source.slice(0, cut)));
    const parts = await Promise.race([homeParts(env, ctx, origin).catch(() => null), new Promise((r) => { setTimeout(r, HOME_WAIT_MS, null); })]);
    const rest = parts ? fillPage(source.slice(cut), parts) : source.slice(cut);
    await out.write(text.encode(rest));
    await out.close();
    if (parts) await caches.default.put(key, new Response(fillPage(source, parts), { headers }));
  };
  ctx.waitUntil(send().catch(() => {}));
  return new Response(readable, { headers });
}

/** `<!--ssr:ключ-->запасне<!--/ssr-->` → живе; ключа нема чи він порожній — лишається запасне. */
export const fillPage = (page, parts) => page.replace(/<!--ssr:([a-z-]+)-->([\s\S]*?)<!--\/ssr-->/g, (_, key, spare) => parts[key] || spare);

async function homeParts(env, ctx, origin, now = new Date()) {
  const response = await weekRoute(new Request(`${origin}/api/week?city=${encodeURIComponent("Київ")}`), env, ctx, null);
  if (!response.ok) return null;
  const { index, cards } = await response.json();
  const folded = soonFirst(fold(index.map(toEntry))).filter((e) => CATEGORIES[e.category]);
  const { label, page, all, events } = tonight(folded, now);
  const missing = events.map((e) => e.id).filter((id) => !cards.some((c) => c.id === id));
  const known = [...cards, ...(missing.length ? await cardsByIds(missing, { url: env.SUPABASE_URL, key: env.SUPABASE_KEY }) : [])];
  const shown = events.map((e) => known.find((c) => c.id === e.id)).filter(Boolean);
  const ld = { "@context": "https://schema.org", "@type": "ItemList", name: `${label} у Києві`, numberOfItems: shown.length,
    itemListElement: shown.map((card, i) => ({ "@type": "ListItem", position: i + 1, item: eventLd(card) })) };
  const week = weekOf(folded, now), kyiv = cityOf("Київ");
  return { count: week.length ? plural(week.length, EVENTS) : "", head: `${label} у Києві`, all: allText(page, all), program: programRows(events, known, now), genres: genreLinks(week, kyiv),
    ld: shown.length ? `<script type="application/ld+json">${JSON.stringify(ld).replace(/</g, "\\u003c")}</script>` : "" };
}

/**
 * Карта сайту: сторінки міст (святкові — лише в сезон) з датою, бо афіша на них міняється щодня, і події організаторів,
 * яким можна в пошук (`indexed_event_ids`). Афіші продавців тут нема: їхні сторінки в нас noindex.
 */
async function sitemapRoute(request, env, ctx) {
  const key = new Request(`${new URL(request.url).origin}/sitemap.xml`);
  const cached = await caches.default.match(key);
  if (cached) return cached;
  const now = new Date(), to = new Date(+now + 90 * 864e5).toISOString();
  let whole = true;
  const own = await Promise.all(Object.values(CITY_PAGES).map(([name]) => fetch(`${env.SUPABASE_URL}/rest/v1/rpc/indexed_event_ids`, {
    method: "POST", headers: { apikey: env.SUPABASE_KEY, "content-type": "application/json" }, body: JSON.stringify({ p_city: name, p_to: to }),
  }).then((r) => { if (!r.ok) throw new Error("db"); return r.json(); }).catch(() => { whole = false; return []; })));
  const response = new Response(sitemap(own.flat().filter((id) => UUID.test(id)), now), {
    headers: { "content-type": "application/xml; charset=utf-8", "cache-control": "public, max-age=3600" } });
  if (whole) ctx.waitUntil(caches.default.put(key, response.clone()));
  return response;
}
export function sitemap(events, now) {
  const today = new Intl.DateTimeFormat("en-CA", { timeZone: "Europe/Kyiv", year: "numeric", month: "2-digit", day: "2-digit" }).format(now);
  const end = holidayEnd(now);
  const daily = ["", "afisha.html", ...Object.keys(CITY_PAGES).flatMap((s) => Object.entries(FACETS).filter(([, f]) => offered(s, f, end)).map(([k]) => k)
    .concat(nextMonths(now).flatMap((m) => [m, `kontserty/${m}`]), Object.keys(VENUES[s])).map((k) => here(s, k).slice(1)))];
  return `<?xml version="1.0" encoding="UTF-8"?>
<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
${daily.map((path) => `  <url><loc>https://poriad.app/${path}</loc><lastmod>${today}</lastmod></url>`).join("\n")}
${["organizatoram", ...new Set(events.map((id) => `e/${id}`))].map((path) => `  <url><loc>https://poriad.app/${path}</loc></url>`).join("\n")}
</urlset>
`;
}

/** Ім'я того, хто кличе, або null: збій бази тут не помилка, а звичайна сторінка. */
async function inviterOf(token, id, env) {
  if (!UUID.test(id)) return null;
  try {
    const response = await fetch(`${env.SUPABASE_URL}/rest/v1/rpc/invite_inviter`, {
      method: "POST",
      headers: { apikey: env.SUPABASE_KEY, "content-type": "application/json" },
      body: JSON.stringify({ p_token: token, p_event_id: id }),
    });
    const name = response.ok ? (await response.json())?.[0]?.name : null;
    return typeof name === "string" && name.trim() ? name.trim() : null;
  } catch {
    return null;
  }
}

const eventRpc = (name, id, env) => fetch(`${env.SUPABASE_URL}/rest/v1/rpc/${name}`, {
  method: "POST",
  headers: { apikey: env.SUPABASE_KEY, "content-type": "application/json" },
  body: JSON.stringify({ p_event_id: id }),
});

/** «Додати в календар» після запису з вебу: нагадування за 3 години — листа-нагадування нема (docs/organizers-1.5.md, 1.1). */
async function icsRoute(request, env, ctx, match) {
  const lost = () => new Response("Подію не знайдено", { status: 404, headers: { "content-type": "text/plain; charset=utf-8", "cache-control": "public, max-age=60" } });
  if (!UUID.test(match[1])) return lost();
  const upstream = await eventRpc("event_details", match[1], env);
  if (!upstream.ok) return new Response(null, { status: 503, headers: { "cache-control": "no-store" } });
  const rows = await upstream.json().catch(() => null);
  const event = Array.isArray(rows) ? rows[0] : null;
  if (!event) return lost();
  return new Response(icsFile(event, new Date(), "PT3H"), {
    headers: { "content-type": "text/calendar; charset=utf-8", "content-disposition": `attachment; filename="poriad-${event.id}.ics"`,
      "cache-control": `public, max-age=${CACHE_SECONDS}`, "x-content-type-options": "nosniff" },
  });
}

/** [invite] — `{ by, name }` запрошення, що вже пройшло перевірку: сторінка особиста й не кешується спільно. */
export async function eventResponse(id, env, invite = null) {
  const policy = CSP.event(env);
  if (!UUID.test(id)) return html(notFoundPage(), 404, policy);
  const rpc = (name) => eventRpc(name, id, env);
  // Склад — доповнення, як і укриття: його несе картка, а не event_details; збій чи стара база лише ховають блок.
  // Групи «Йдемо разом» на афішу — теж: питаємо паралельно, бо тип події ще невідомий; у кімнати людей їх нема.
  // Чи бачать сторінку пошуковики (події з кабінету, 20261208120000) — теж доповнення: збій лишає noindex.
  const [upstream, safety, cards, groups, indexed] = await Promise.all([rpc("event_details"), rpc("event_safety").catch(() => null),
    cardsByIds([id], { url: env.SUPABASE_URL, key: env.SUPABASE_KEY }).catch(() => []),
    fetch(`${env.SUPABASE_URL}/rest/v1/rpc/companions`, {
      method: "POST", headers: { apikey: env.SUPABASE_KEY, "content-type": "application/json" }, body: JSON.stringify({ p_parent_id: id }),
    }).then((r) => (r.ok ? r.json() : [])).catch(() => []),
    rpc("event_indexed").then((r) => (r.ok ? r.json() : false)).catch(() => false)]);
  // Помилку бази не кешуємо й не видаємо за «подію не знайдено».
  if (!upstream.ok) return html(notFoundPage("Не вдалося завантажити подію. Спробуйте ще раз за хвилину."), 503, policy);
  const rows = await upstream.json();
  if (!Array.isArray(rows) || rows.length === 0) return html(notFoundPage(), 404, policy);
  // Злиту подію (docs/event-offers.md, R2) база віддає під живим id: стара адреса переїжджає назавжди.
  const live = String(rows[0].id ?? "");
  if (UUID.test(live) && live.toLowerCase() !== id.toLowerCase()) {
    return Response.redirect(`https://poriad.app/e/${live}${invite ? `?by=${invite.by}` : ""}`, 301);
  }
  // Безпека (укриття й комендантська) — доповнення: збій чи стара база без event_safety лише ховають секцію.
  const safe = safety?.ok ? await safety.json().catch(() => null) : null;
  return html(eventPage({ ...rows[0], artists: cards[0]?.artists, place_id: cards[0]?.place_id, curfew: safe?.curfew ?? null, companions: groups, indexed: indexed === true }, new Date(), safe?.shelters ?? [], invite),
    200, policy, Boolean(invite));
}

export function eventPage(e, now, shelters = [], invite = null) {
  const link = `https://poriad.app/e/${e.id}`;
  // Запрошення несе токен далі: у застосунок кнопкою й банером Safari, у стори — міткою invite.
  const by = invite ? `?by=${invite.by}` : "";
  const ct = invite ? "invite" : "event";
  const title = displayTitle(e.title);
  const tz = e.time_zone || "Europe/Kyiv";
  const citySlug = Object.keys(CITY_PAGES).find((s) => CITY_PAGES[s][0] === e.city), venue = VENUE_OF.get(e.place_id);
  // Імпорт часто вже пише місто в адресі: «Київ, …, м. Київ» читається як помилка.
  const place = e.address && e.city && e.address.includes(e.city) ? e.address : [e.city, e.address].filter(Boolean).join(", ");
  const imported = e.origin === "import";
  // Оголошення: афіша з кас і подія організатора без запису (`origin = 'partner'`, 20261129120000) — «Квитки за
  // посиланням» чи «Вільний вхід». Ні місць, ні «Йду»; продавців і стану з кас у неї нема.
  const listed = e.origin !== "community";
  // Стан афіші з усіх продавців (docs/event-offers.md R4, R11). База без фази 4 його не віддає — тоді, як і
  // застосунок, читаємо import_status: знята — «не знайшли в продажу».
  const state = imported ? (STATES[e.state] ? e.state : e.import_status === "withdrawn" ? "unknown" : "scheduled") : null;
  const cancelled = e.status === "cancelled" || state === "cancelled";
  // Скасована, відкладена чи ніде не продається: сторінка не показує її живою з кнопкою «Квитки».
  const withdrawn = state === "postponed" || state === "unknown";
  const moved = state === "scheduled" && e.previous_starts_at ? longDate(e.previous_starts_at, e.time_zone) : null;
  const past = new Date(e.ends_at || e.starts_at) < now;
  // Запис з вебу — на спільнотну подію, що ще не почалась; база каже те саме (EVENT_STARTED, EVENT_CANCELLED).
  const open = !listed && !cancelled && !past && new Date(e.starts_at) > now;
  const image = httpsOrNull(e.image_url);
  // Фото й відео організатора (docs/organizers-1.5.md, 1.3) замість обкладинки; лише https, як і обкладинка.
  const media = (Array.isArray(e.media) ? e.media : [])
    .map((m) => ({ kind: m?.kind, url: httpsOrNull(m?.url), poster: httpsOrNull(m?.poster) }))
    .filter((m) => m.url && (m.kind === "photo" || m.kind === "video")).slice(0, 5);
  const ticketUrl = listed ? httpsOrNull(e.canonical_url) : null;
  const instagram = imported && INSTAGRAM.test(e.canonical_url ?? "");
  const category = CATEGORIES[e.category] ? e.category : "social";
  const when = overline(e, now);
  const [stubTime, stubDay] = stubParts(e, now);
  const maps = `https://www.google.com/maps/dir/?api=1&destination=${Number(e.latitude)},${Number(e.longitude)}`;
  // Адреса лише учасникам: координати гостя — центр клітинки, не місце. Сторінка кешується однаковою для всіх, тож
  // адресу й маршрут учаснику підставляє site/js/join.js, коли база їх віддала.
  const locked = addressLocked(e);
  // Супутник «Йдемо разом»: посилання на афішу, на яку йдуть. UUID перевіряємо — рядок з бази йде в href.
  const parent = UUID.test(e.companion_of ?? "") ? { id: e.companion_of, title: displayTitle(e.companion_of_title || "подію") } : null;
  const cost = price(e);
  const spots = !imported && e.capacity ? `Учасників: ${e.attendee_count} з ${e.capacity}` : !imported && e.attendee_count > 0 ? `Учасників: ${e.attendee_count}` : null;
  // Скасована онлайн-подія: організатор повертає гроші (Умови, «Оплата онлайн»), розмова про це лишається відкритою.
  const notice = past ? "Ця подія вже минула." : cancelled ? (imported ? STATES.cancelled
      : e.gather_state === "unmet" ? `Не набралось ${Number(e.gather_min)} людей — подію скасовано.`
      : e.pay_online ? "Подію скасовано. Якщо ви вже оплатили, організатор має повернути гроші — напишіть йому в розмові." : "Подію скасовано.")
    : withdrawn ? STATES[state] : moved ? `Перенесено: було ${moved}. Якщо нова дата не підходить, квиток повертають там, де купували.` : null;
  const live = !cancelled && !withdrawn && !past;
  // Подія з кабінету (база вирішує, `event_indexed`) — для пошуковиків, з розміткою schema.org/Event. Запрошення — ні.
  const indexed = e.indexed === true && live && !imported && !invite;
  // Промокод (docs/promo-pins-2026-11.md): база віддає його, лише поки діє. Корінець — кнопка «Скопіювати» (site/js/promo.js).
  const promo = live && e.promo_code ? `<div class="ticket promo cat-${category}"><div class="face"><small>Промокод</small>
      <p><b>${esc(e.promo_code)}</b>${e.promo_note ? ` · ${esc(e.promo_note)}` : ""}</p><span class="done" role="status"></span></div>
      <button class="stub" type="button" data-promo="${esc(e.promo_code)}" data-event="${esc(e.id)}">${icon("ticket")}Скопіювати</button></div>` : "";
  // Групи «Йдемо разом» на цю афішу: спершу приєднатися до наявної (запис за посиланням, без застосунку), свою — у
  // застосунку. UUID перевіряємо — рядок з бази йде в href.
  const groups = listed && live ? (Array.isArray(e.companions) ? e.companions : []).filter((g) => UUID.test(g?.id ?? "") && g.starts_at) : [];
  // Склад: імена ведуть на сторінку артиста. UUID перевіряємо — рядок з бази йде в href.
  const artists = (Array.isArray(e.artists) ? e.artists : []).filter((a) => a?.name && UUID.test(a.id ?? ""));
  // «Не знайшли» — без тривоги: ми не знаємо, що сталось. Перенесена жива — теж не червоним.
  const calm = !past && !cancelled && (state === "unknown" || Boolean(moved));
  // Продавці: основний першим. Без даних фази 4 — лише основний з полів події.
  const offers = (Array.isArray(e.offers) && e.offers.length ? e.offers
    : [{ source: e.source_name, url: e.canonical_url, price_min: e.price_min, is_free: e.is_free, live: !withdrawn && !cancelled }])
    .filter((o) => o && o.source && httpsOrNull(o.url));
  const liveOffers = offers.filter((o) => o.live !== false);
  // Підпис афіші — усі живі продавці через кому, як у застосунку (docs/event-offers.md, питання 5).
  const sellers = [...new Set(liveOffers.map((o) => o.source))].join(", ") || e.source_name;
  const facts = [
    ["Коли", overline(e, now, true), null],
    ["Де", place.split(", ")[0] || e.city, locked ? lockedAddressText(e) : place],
    ...(spots ? [["Учасники", spots.replace("Учасників: ", ""), null]] : []),
    // Ціна від людей (1.7) — поруч з учасниками. Коли платять — під ціною, одразу; решта — за ⓘ біля неї (власник 05.11).
    ...(!spots || (!listed && cost) ? [["Ціна", cost || "Уточнюйте", !listed && cost ? payWhen(e) : null, !listed && cost ? payNote(e) : null]] : []),
    [imported ? "Джерело" : "Організовує", imported ? sellers || "Афіша" : e.organizer_name || "Організатор", null],
  ];

  return layout({
    // «Тарас кличе тебе: …» — і в прев'ю месенджера.
    title: invite ? `${invite.name} кличе тебе: ${title}` : title,
    description: [when, place].filter(Boolean).join(" · "),
    // Серія подій з однією назвою у видачі різниться датою; опис організатора — теж для видачі, прев'ю в месенджері коротке.
    seo: indexed ? { title: `${title}: ${longDate(e.starts_at, tz)?.replace(/^\S+, | о .*$/g, "")}, ${e.city}`,
      description: `${[longDate(e.starts_at, tz), place].filter(Boolean).join(" · ")}. ${(e.description ?? "").replace(/\s+/g, " ").trim()}`.slice(0, 160) } : null,
    afisha: citySlug ? here(citySlug, "") : undefined,
    image: image || media.find((m) => m.kind === "photo")?.url || og(!listed && !cancelled ? "invite" : citySlug),
    url: link,
    // Решта — лише за посиланням: швидкі зустрічі з застосунку, «Лише за посиланням», запрошення (політика, «Сайт»).
    head: `${indexed ? `<meta name="robots" content="index, follow">
<link rel="canonical" href="${link}">
<script type="application/ld+json">${JSON.stringify(ownLd(e, link, media.find((m) => m.kind === "photo")?.url ?? image)).replace(/</g, "\\u003c")}</script>` : `<meta name="robots" content="noindex">`}
<meta name="apple-itunes-app" content="app-id=6813543772, affiliate-data=ct=${ct}&amp;pt=129478154, app-argument=${link}${by}">
${ticketUrl && imported ? `<link rel="canonical" href="${esc(ticketUrl)}">` : ""}`,
    // Обкладинка — сам квиток (design-wow-1.5): фото, назва display, надруковані поля й корінець жанру за перфорацією
    // з вирізами. Жанр, «Від людей» / «Афіша» і вік друкуються на корінці; продавці — у «Джерело». Дата — на корінці панелі дії.
    // Промокод (над «Квитки»: спершу копіюють код), панель дії й кнопки — в .hold: на широкому екрані це липка колонка
    // праворуч, у вузькому панель стає останньою й липне донизу (web.css, «Сторінка події»).
    body: `<article class="sheet-box">
  <header class="cover-big ticket v cat-${category}" data-tilt>${media.length ? mediaCarousel(media, category) : `<div class="art cat-${category}">${icon(category, "glyph")}${image ? `<img class="fill" src="${esc(image)}" alt=""><img src="${esc(image)}" alt="">` : ""}</div>`}${past || cancelled ? "" : `<span class="until" data-until="${esc(e.starts_at)}" aria-hidden="true" hidden></span>`}
    ${invite ? `<p class="quiet"><b>${esc(invite.name)}</b> кличе тебе</p>` : ""}<h1${title.length > 64 ? ` class="long"` : ""}>${esc(title)}</h1>
    <div class="facts">${facts.map(([label, value, sub, info]) => `<div><span class="overline">${label}</span><b${label === "Учасники" ? " data-spots" : ""}>${esc(value)}${info
      ? ` <button class="info" type="button" popovertarget="fact-info" aria-label="Як платити">${icon("info")}</button>` : ""}</b>${sub && sub !== value ? `<small${label === "Де" && locked ? " data-address-hidden" : ""}>${esc(sub)}</small>` : ""}${info
      ? `<div class="info-pop" id="fact-info" popover>${esc(info)}</div>` : ""}</div>`).join("")}</div>
    <p class="stub"><span class="kind">${icon(category)}${esc(CATEGORIES[category])}</span><small>${listed && !instagram ? "Афіша" : "Від людей"}${e.min_age ? ` · ${Number(e.min_age)}+` : ""}</small></p>
  </header>
  <div class="hold">
    ${notice ? `<p class="notice${calm ? " calm" : ""}">${notice}</p>` : ""}
    ${parent ? `<p class="note">Разом на: <a href="/e/${parent.id}">${esc(parent.title)}</a></p>` : ""}
    ${promo}
    ${live && !listed ? gatherBlock(e) : ""}
    <div class="bar"><div class="ticket cat-${category}"><div class="face"><div class="top"><div class="meta">${listed ? "" : `<b class="stamp" data-going hidden></b>`}${spots && !cost ? `<small>Учасники</small><span data-spots>${esc(spots.replace("Учасників: ", ""))}</span>`
        : `${cost || !spots ? `<small>${!listed && cost ? `Ціна · ${payWay(e)}` : "Ціна"}</small>` : ""}<span>${esc(cost || spots || "Вхід уточнюйте")}</span>`}</div>
      ${ticketUrl && live ? `<a class="btn primary" href="${esc(ticketHref(ticketUrl))}" rel="nofollow noopener">${instagram ? "Анонс в Instagram" : `Квитки${e.source_name ? ` на ${esc(e.source_name)}` : ""}`}</a>`
        : listed && !imported && live ? `<p class="closed">Вхід без запису</p>`
        : listed ? `<a class="btn primary" href="/app?from=${ct}">Завантажити «Поряд»</a>`
        : open ? `<button class="btn primary" type="button" data-join>Йду</button>` : `<p class="closed">Запис на цю подію закрито</p>`}</div>
      ${listed && live ? (groups.length ? `<a class="btn secondary" href="#company">${icon("people")}Шукаю компанію · ${groups.length}</a>`
        : `<button class="btn secondary" type="button" data-lock="company">${icon("people")}Шукаю компанію</button>`) : ""}
      ${open ? `<a class="open-app" href="poriad://event/${e.id}${by}">Уже є застосунок? Відкрити</a>` : ""}</div>
      <div class="stub" role="img" aria-label="${esc(overline(e, now, true))}"><b class="t">${esc(stubTime)}</b><small>${esc(stubDay)}</small></div></div></div>
    <div class="actions">
      <a ${locked ? "data-route hidden" : `href="${maps}"`} rel="noopener"><i>${icon("pin")}</i>Маршрут</a>
      <button type="button" data-share><i>${icon("share")}</i>Поділитися з другом</button>
      ${listed ? "" : `<button type="button" data-copy-link hidden><i>${icon("link")}</i>Скопіювати посилання</button>`}
      <a href="poriad://event/${e.id}${by}"><i>${icon("external")}</i>У застосунку</a>
      <a href="${citySlug ? here(citySlug, "") : "/afisha.html"}" data-afisha><i>${icon("map")}</i>Афіша${citySlug ? ` ${esc(cityOf(e.city).of)}` : ""}</a>
    </div>
    ${!imported && e.pay_online ? `<p class="fine">${esc(PAY_ONLINE_FINE)}${e.refund_policy ? ` ${esc(refundText(e.refund_policy))}` : ""}</p>`
      : !imported && e.approval_required ? `<p class="fine">Участь за підтвердженням організатора.</p>` : ""}
    ${instagram ? `<p class="fine">Це ваша подія? <a href="mailto:hello@poriad.app?subject=${esc(encodeURIComponent(`Моя подія в «Поряд»: ${link}`))}">Напишіть нам</a>: перенесемо її у ваш кабінет або приберемо того ж дня.</p>` : ""}
    ${!listed && (live || (cancelled && e.pay_online && !past)) && UUID.test(e.organizer_id ?? "") ? `<button class="btn secondary ask" type="button" data-ask>${icon("chat")}Написати організатору</button>` : ""}
  </div>
  <div class="detail">
    ${imported && !past ? sellersSection(live ? liveOffers : offers, !live, e.checked_at, e.time_zone) : ""}
    ${groups.length ? companionsSection(groups, now) : ""}
    ${artists.length ? `<div class="block"><h2>Хто виступає</h2><div class="artist-chips">${artists.map((a) => `<a class="chip" href="/a/${a.id}">${esc(a.name)}</a>`).join("")}</div></div>` : ""}
    ${venue ? `<div class="block"><h2>Ще в цьому місці</h2><div class="artist-chips"><a class="chip" href="${here(venue.city, venue.slug)}">${esc(venue.name)}: уся афіша</a></div></div>` : ""}
    ${e.description ? `<div class="block"><h2>Опис</h2><p class="description">${linkify(e.description)}</p></div>` : ""}
    ${live ? safetySection(shelters, e, now) : ""}
    <div class="app-only"><b>Раптом забудете? <span class="nw">Ми <em>нагадаємо</em></span></b>
      <ul class="pushes" data-cycle aria-label="Що надішле застосунок">${push(category, "За годину", title, `Початок о ${timeOf(new Date(e.starts_at), tz)} · ${place.split(", ")[0] || e.city || ""}`)}
        ${push("art", "Зміни", "Подію перенесли", "Скажемо одразу, щойно зміниться час чи місце")}${push("social", "Компанія", "Шукаю компанію", "Знайдіть, з ким піти, або приєднайтеся до збору")}</ul>
      <div class="stores">${storeButtons(ct)}</div></div>
  </div>
</article>
${listed ? (live ? `<script type="module" src="/js/event.js?v=57"></script>` : "") : `${joinSheet(e, ct, now)}
<script type="module" src="/js/join.js?v=57"></script>`}${promo ? `
<script type="module" src="/js/promo.js?v=57"></script>` : ""}`,
  });
}

// Що сторінка каже про стан афіші — ті самі слова, що в застосунку (strings.xml, state_*_hint).
/**
 * Поріг «Зберемо — проведемо» (docs/gathering.md): «Відбудеться, якщо збереться N» і місця квиточками. Сторінка в кеші
 * однакова для всіх; свіже число, «Ви в списку» і «Покликати друзів» підставляє site/js/join.js (paintGather).
 */
export function gatherBlock(e) {
  if (e.gather_min == null || !["gathering", "gathered"].includes(e.gather_state)) return "";
  if (e.gather_state === "gathered") return `<p class="gather done" data-gather="gathered">${icon("check")}Набралось — подія відбудеться</p>`;
  const n = Number(e.gather_min), m = Math.min(n, Math.max(0, Number(e.attendee_count) || 0));
  const category = CATEGORIES[e.category] ? e.category : "social";
  return `<div class="gather cat-${category}" data-gather="gathering" data-min="${n}" data-by="${esc(e.gather_by)}" data-tz="${esc(e.time_zone || "Europe/Kyiv")}">
      <b>Відбудеться, якщо збереться ${n}</b><span data-gather-sub>${esc(gatherSub(e))}</span>
      ${n <= 40 ? `<span class="seats" aria-hidden="true">${"<i class=\"on\"></i>".repeat(m)}${"<i></i>".repeat(n - m)}</span>` : ""}
      <p class="mine" data-gather-mine hidden></p>
      <button class="btn secondary" type="button" data-gather-share hidden>${icon("share")}Покликати друзів</button>
    </div>`;
}
/** «Вже 5 · ще 3 до чт, 12 груд., 12:00» — те саме пише join.js після запису. */
export function gatherSub(e) {
  const n = Number(e.gather_min), m = Math.max(0, Number(e.attendee_count) || 0), k = Math.max(0, n - m);
  const by = new Intl.DateTimeFormat("uk-UA", { timeZone: e.time_zone || "Europe/Kyiv", weekday: "short", day: "numeric", month: "short", hour: "2-digit", minute: "2-digit" }).format(new Date(e.gather_by));
  return m ? `Вже ${m}${k ? ` · ще ${k}` : ""} до ${by}` : `Ще ${k} до ${by}`;
}

const STATES = {
  scheduled: null,
  cancelled: "Подію скасовано: продавець позначив її скасованою. Квиток повертають там, де купували.",
  postponed: "Подію відкладено, нової дати ще нема. Квиток повертають там, де купували, або тримають до нової дати.",
  unknown: "Не знайшли в продажу: жоден продавець більше не продає квитки на цю дату. Можливо, подію скасували чи перенесли — перевірте у продавця.",
};

/** «чт, 22 жовтня о 19:30» у поясі події. */
function longDate(iso, tz) {
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return null;
  const options = { weekday: "short", day: "numeric", month: "long", hour: "2-digit", minute: "2-digit" };
  try { return new Intl.DateTimeFormat("uk-UA", { ...options, timeZone: tz || "Europe/Kyiv" }).format(date); }
  catch { return new Intl.DateTimeFormat("uk-UA", { ...options, timeZone: "Europe/Kyiv" }).format(date); }
}

/**
 * Квитки афіші (R10–R11): рядок на кожного продавця з ціною й посиланням — атрибуція кожного (§8). Не в силі —
 * «Якщо купили квиток» з усіма, де могли купити, без цін. «Перевірено» — датою: сторінку кешують, «сьогодні» застаріло б.
 */
function sellersSection(offers, refund, checkedAt, tz) {
  if (offers.length === 0) return "";
  const rows = offers.map((o) => {
    const cost = refund ? null : price(o);
    return `<a class="row" href="${esc(ticketHref(o.url))}" rel="nofollow noopener"><i>${icon("ticket")}</i><div class="txt"><b>${esc(o.source)}</b>${cost ? `<small>${esc(cost)}</small>` : ""}</div></a>`;
  }).join("");
  const checked = checkedAt ? longDate(checkedAt, tz) : null;
  return `<div class="block"><h2>${refund ? "Якщо купили квиток" : "Квитки"}</h2><div class="rows">${rows}</div>${checked ? `<p class="fine">Перевірено ${esc(checked)}.</p>` : ""}</div>`;
}

// Правила Мінкульту з 11.09.2026: про найближче укриття повідомляють заздалегідь, зокрема на сайті.
const SHELTER_KINDS = { metro: "Метро", underpass: "Підземний перехід", parking: "Підземний паркінг", basement: "Укриття" };

/** «Безпека», як у шторці афіші й застосунку: комендантська міста (усі міста) і найближчі укриття (поки Київ). */
/**
 * «Уже шукають компанію»: групи «Йдемо разом» на цю афішу — коли й де збір, скільки вільно. Рядок веде на сторінку
 * групи, де записуються з вебу; «Зібрати свою» — шторка застосунку (event.js), як «Шукаю компанію» без груп.
 */
function companionsSection(groups, now) {
  const rows = groups.map((g) => {
    const free = Math.max(0, Number(g.capacity) - Number(g.attendee_count || 0));
    const seats = Number(g.capacity) > 0 ? (free ? `вільно ${plural(free, ["місце", "місця", "місць"])}` : "місць нема") : null;
    return `<a class="row" href="/e/${g.id}"><i>${icon("people")}</i><div class="txt"><small>${esc(["Збір: " + overline(g, now, true), seats].filter(Boolean).join(" · "))}</small>
      <b>${esc(String(g.meet_note ?? "").trim() || "Йдемо разом")}</b></div></a>`;
  }).join("");
  return `<div class="block" id="company"><h2>Уже шукають компанію · ${groups.length}</h2><div class="rows">${rows}</div>
    <p class="fine">Запис у групу — за посиланням, без застосунку.</p>
    <button class="btn secondary" type="button" data-lock="company">${icon("people")}Зібрати свою групу</button></div>`;
}

function safetySection(shelters, e, now) {
  const list = Array.isArray(shelters) ? shelters : [];
  const hours = e.curfew?.starts && e.curfew?.ends ? `${esc(e.curfew.starts)}–${esc(e.curfew.ends)}` : null;
  if (!list.length && !hours) return "";
  const note = hours ? curfewNote(e, e.curfew, now) : null;
  const curfew = !hours ? "" : `<div class="row"><i>${icon("clock")}</i><div class="txt">${note
    ? `<small>Комендантська в місті · ${hours}</small><b>${note.left ? `Закінчиться о ${note.endsAt}, до комендантської лишиться ${durationWords(note.left)}`
      : `Закінчиться о ${note.endsAt}, уже під час комендантської`}</b>`
    : `<span>Комендантська в місті: ${hours}</span>`}</div></div>`;
  const rows = list.map((s) => {
    const extras = [s.hours, s.accessible ? "Є пандус" : null].filter(Boolean).map(esc).join(" · ");
    return `<a class="row" href="https://www.google.com/maps/dir/?api=1&destination=${Number(s.latitude)},${Number(s.longitude)}&travelmode=walking" rel="noopener">
      <i>${icon("shield")}</i><div class="txt"><small>${esc(SHELTER_KINDS[s.kind] || "Укриття")} · ${Number(s.distance_m)} м${extras ? ` · ${extras}` : ""}</small><b>${esc(s.address)}</b></div></a>`;
  }).join("");
  return `<div class="block safety"><h2>Безпека</h2><div class="rows">${curfew}${rows}</div>${list.length ? `<p class="fine">Укриття — за відкритими даними КМДА (CC BY).</p>` : ""}</div>`;
}

/**
 * Порт `CurfewRules.note` (core/domain Safety.kt): як кінець події стоїть щодо комендантської. `left` 0 — закінчиться вже
 * під час неї; null — до неї понад 4 год (вдень це шум), події без кінця й прокат довший за 12 год.
 */
export function curfewNote(e, curfew, now) {
  const minute = (t) => { const [h, m] = String(t ?? "").split(":").map(Number); return Number.isInteger(h) && Number.isInteger(m) ? h * 60 + m : null; };
  const start = Date.parse(e.starts_at), end = Date.parse(e.ends_at);
  const from = minute(curfew?.starts), until = minute(curfew?.ends);
  if (from === null || until === null || !(end > now.getTime()) || !(end - start <= 12 * 3600e3)) return null;
  const endsAt = timeOf(new Date(end), e.time_zone || "Europe/Kyiv");
  const local = minute(endsAt);
  if (local === null) return null;
  if (from < until ? local >= from && local < until : local >= from || local < until) return { endsAt, left: 0 };
  const left = (((from - local) % 1440) + 1440) % 1440;
  return left <= 240 ? { endsAt, left } : null;
}
const durationWords = (m) => (m < 60 ? `${m} хв` : m % 60 ? `${Math.floor(m / 60)} год ${m % 60} хв` : `${m / 60} год`);

/**
 * Карусель — прокрутка зі снепом, без скрипта. Відео — наш платний трафік Storage (docs/organizers-1.5.md, 1.3): лише
 * постер і ▶, `preload="none"`, без автозапуску.
 */
function mediaCarousel(media, category) {
  // Перший кадр — одразу, решта — коли догорнуть: у Threads сторінку відкривають на мобільному інтернеті.
  const slides = media.map((m, i) => m.kind === "video"
    ? `<video src="${esc(m.url)}"${m.poster ? ` poster="${esc(m.poster)}"` : ""} controls playsinline preload="none"></video>`
    : `<div class="pic"><img class="fill" src="${esc(m.url)}" alt=""${i ? ` loading="lazy" decoding="async"` : ""}><img src="${esc(m.url)}" alt=""${i ? ` loading="lazy" decoding="async"` : ""}></div>`).join("");
  return `<div class="art media${media.length > 1 ? " many" : ""} cat-${category}"><div class="slides" tabindex="0" aria-label="Фото й відео від організатора">${slides}</div></div>`;
}

/**
 * Шторка «Йду» (docs/organizers-1.5.md, 1.1): розмітка однакова для всіх і кешується зі сторінкою, а вхід, стан запису
 * й «Після запису» вмикає site/js/join.js. Він же робить `?unfollow` з листа, тож шторка є й на закритій події.
 */
function joinSheet(e, ct, now) {
  const ticket = sheetTicket(e, now);
  const organizer = UUID.test(e.organizer_id ?? "") ? e.organizer_id : "";
  const name = e.organizer_name || "Організатор";
  const city = Object.entries(CITY_PAGES).find(([, [n]]) => n === e.city);
  const ages = `${e.min_age ? ` data-min-age="${Number(e.min_age)}"` : ""}${e.max_age ? ` data-max-age="${Number(e.max_age)}"` : ""}`;
  return `<dialog class="install join-sheet" aria-label="Запис на подію" data-event="${e.id}" data-organizer="${organizer}" data-organizer-name="${esc(name)}" data-city="${esc(e.city ?? "")}"${ages}${e.pay_online ? ` data-pay-online data-price="${Number(e.price_min) || ""}"${e.status === "cancelled" ? " data-cancelled" : ""}` : ""}>
<div class="install-box">
  <button class="round" type="button" data-close aria-label="Закрити">${icon("close")}</button>
  <section data-step="start">
    <h2 data-head>Записатися</h2>
    ${ticket("")}
    <button class="btn secondary" type="button" data-google>${icon("google")}Продовжити з Google</button>
    <p class="in-app" data-in-app hidden>Вхід через Google — у Safari чи Chrome. <a data-browser href="/e/${e.id}">Відкрити в браузері</a><small>Не відкрилось? ⋯ → «Відкрити в браузері».</small></p>
    <p class="or"><span>або поштою</span></p>
    <form data-form="email"><label class="field"><span>Ваша пошта</span><input type="email" name="email" autocomplete="email" required></label>
      <button class="btn primary" type="submit">Надіслати код</button></form>
    <p class="fine">Надішлемо код для входу. Пароль не потрібен.</p>
    <p class="fine">Продовжуючи, ви підтверджуєте, що вам уже є 18, і погоджуєтесь з <a href="/terms.html">Умовами користування</a> та <a href="/privacy.html">Політикою конфіденційності</a>.</p>
  </section>
  <section data-step="code" hidden>
    <h2>Код з листа</h2>
    <p class="lead">Надіслали на <b data-email></b>.</p>
    <form data-form="code"><label class="field"><span>Код з листа</span><input name="code" inputmode="numeric" autocomplete="one-time-code" pattern="[0-9]{6,8}" maxlength="8" required></label>
      <button class="btn primary" type="submit">Підтвердити</button></form>
    <p class="links"><button class="link" type="button" data-resend disabled>Надіслати ще раз</button><button class="link" type="button" data-back>Інша пошта</button></p>
  </section>
  ${e.pay_online ? `<section data-step="pay" hidden>
    <h2>Оплата напряму організатору</h2>
    <p class="lead">Заявка — це розмова з організатором: він напише, як оплатити, ви надішлете скріншот, а він підтвердить оплату.</p>
    <ul class="pay-terms">
      <li>Гроші йдуть організатору напряму. «Поряд» не приймає оплату й не відповідає за неї.</li>
      ${e.refund_policy ? `<li>${esc(refundText(e.refund_policy))}</li>` : ""}
      <li>Сумніваєтесь в організаторі — не платіть і поскаржтеся в розмові.</li>
    </ul>
    <button class="btn primary" type="button" data-pay-agree>Погоджуюсь і подаю заявку</button>
    <p class="fine">Докладно — в <a href="/terms.html#online">Умовах, «Оплата онлайн»</a>.</p>
  </section>` : ""}
  <section data-step="profile" hidden>
    <h2>Як вас звати?</h2>
    <form data-form="profile"><label class="field"><span>Імʼя</span><input name="name" autocomplete="name" maxlength="80" required></label>
      <label class="field" data-birth hidden><span>Дата народження</span><input type="date" name="birth"></label>
      ${organizer ? `<label class="kab-check"><input type="checkbox" name="follow" checked><span>Повідомляти про нові події<small>${esc(name)} — листом, відписатися можна з кожного листа</small></span></label>` : ""}
      <button class="btn primary" type="submit">Записатися</button></form>
    <p class="fine">Імʼя побачить організатор.</p>
  </section>
  <section data-step="status" hidden>
    <h2 data-title></h2>
    ${ticket(`<b class="stamp" data-going hidden></b>`)}
    <p class="lead" data-text hidden></p>
    <button class="btn primary" type="button" data-waitlist hidden>Стати в чергу</button>
    <button class="btn primary" type="button" data-open-ask hidden>${icon("chat")}Відкрити розмову</button>
    <button class="btn primary" type="button" data-unfollow hidden>Не стежити</button>
    <a class="btn secondary" href="/e/${e.id}.ics" data-ics hidden>${icon("calendar")}Додати в календар</a>
    <button class="link" type="button" data-leave hidden></button>
    <div class="after" data-after hidden>
      ${organizer ? `<div class="rows"><div class="row"><i>${icon("bell")}</i><div class="txt"><b>${esc(name)}</b><small>Скажемо, коли організатор додасть нову подію</small></div><button class="act" type="button" data-follow>Стежити</button></div></div>` : ""}
      <button class="btn secondary" type="button" data-invite>${icon("share")}Поділитися з другом</button>
      <div class="app-pitch"><b>Нагадаємо за день і скажемо першим, коли звільниться місце</b><p class="fine" data-google-hint hidden>У застосунку увійдіть через Google — цей запис уже буде там.</p><div class="stores">${storeButtons(ct)}</div></div>
    </div>
    ${city ? `<div class="block week" data-week hidden><h2>Цього тижня ${esc(city[1][1])}</h2><div class="rows" data-cards></div><a class="link" href="/afisha/${city[0]}">Афіша ${esc(cityOf(city[1][0]).of)} на тиждень</a></div>` : ""}
  </section>
  <section data-step="ask" hidden>
    <h2>Розмова з організатором</h2>
    <p class="lead">Бачите лише ви й ${esc(name)}. Пошти й телефону одне одного ви не бачите.</p>
    ${e.pay_online ? `<p class="fine" data-trust hidden></p><p class="pay-bar" data-pay-bar hidden><span></span><b></b></p>` : ""}
    <div class="thread" data-thread></div><p class="sr" data-thread-live aria-live="polite"></p>
    ${e.pay_online ? `<div class="proof-box" data-proof-pick hidden><label class="btn secondary proof-pick">${icon("plus")}Надіслати скріншот оплати<input class="sr" type="file" accept="image/*" data-proof></label>
    <p class="fine">Скріншот бачите лише ви й організатор.</p></div>` : ""}
    <form data-form="ask"><label class="field"><span class="sr">Повідомлення</span><textarea name="body" rows="3" maxlength="2000" placeholder="Напишіть організатору" required></textarea></label>
      <button class="btn primary" type="submit">Надіслати</button></form>
  </section>
  <p class="error" data-error role="alert" hidden></p>
  <p class="account" data-account hidden>Ви ввійшли як <b data-account-email></b> · <button class="link" type="button" data-signout>Вийти</button></p>
</div>
</dialog>`;
}

/**
 * Квиток події в шторці «Йду» (design-wow-1.5): на кроці «Записатися» — що саме, на кроці стану на нього падає штамп
 * «ВИ ЙДЕТЕ» / «ЗАПИТ» / «ЧЕРГА» (site/js/join.js). Повтор сторінки — для читача екрана прихований.
 */
function sheetTicket(e, now) {
  const category = CATEGORIES[e.category] ? e.category : "social";
  const [time, day] = stubParts(e, now);
  return (stamp) => `<div class="ticket sheet-ticket cat-${category}" aria-hidden="true"><div class="face"><b class="name">${esc(displayTitle(e.title))}</b><small>${esc(e.address || e.city || "")}</small>${stamp}</div>
      <div class="stub"><b class="t">${esc(time)}</b><small>${esc(day)}</small></div></div>`;
}

export function notFoundPage(message = "Подію не знайдено: її могли приховати або посилання неповне.", calm = false) {
  return layout({
    title: "Поряд — події вашого міста",
    description: "Концерти, настолки, пробіжки й зустрічі поруч із вами на одній мапі.",
    image: og(),
    url: "https://poriad.app/",
    head: `<meta name="robots" content="noindex">`,
    body: `<article class="sheet-box"><div class="detail lost"><p class="notice${calm ? " calm" : ""}">${esc(message)}</p>
  <div class="app-only"><b>Що відбувається поряд сьогодні</b><ul><li>${icon("map")}Афіша п’яти міст на мапі</li><li>${icon("bell")}Нагадування й компанія — у застосунку</li></ul>
    <a class="btn" href="/afisha.html">Відкрити афішу</a><div class="stores">${storeButtons()}</div></div></div></article>`,
  });
}

// ---- Сторінки міст для пошуковиків: `/afisha/{місто}[/{розділ}]`. Веб-афіша малює події в браузері, і пошуковик
// її майже не бачить; тут той самий індекс віддається готовим HTML. Афіша квиткових сервісів і події з кабінету
// (`indexed_event_ids`); швидкі зустрічі людей лишаються доступними за посиланням, як і їхні сторінки.

/** Місто в адресі → назва в базі й «де» для заголовків («у Львові», як у підказках пошуку). */
const CITY_PAGES = { kyiv: ["Київ", "в Києві"], lviv: ["Львів", "у Львові"], odesa: ["Одеса", "в Одесі"], dnipro: ["Дніпро", "в Дніпрі"], kharkiv: ["Харків", "в Харкові"] };
const seasonYears = (end) => `${end.getUTCFullYear() - 1}–${end.getUTCFullYear()}`;
const MONTHS = ["січень", "лютий", "березень", "квітень", "травень", "червень", "липень", "серпень", "вересень", "жовтень", "листопад", "грудень"];
const IN_MONTH = ["січні", "лютому", "березні", "квітні", "травні", "червні", "липні", "серпні", "вересні", "жовтні", "листопаді", "грудні"];
const MONTH_SLUGS = ["sichen", "liutyi", "berezen", "kviten", "traven", "cherven", "lypen", "serpen", "veresen", "zhovten", "lystopad", "hruden"];
const kyivMonth = (date) => { // [рік, місяць з нуля] за Києвом
  const [m, y] = new Intl.DateTimeFormat("en", { month: "numeric", year: "numeric", timeZone: "Europe/Kyiv" }).format(date).split("/").map(Number);
  return [y, m - 1];
};
/** Перше число місяця, 00:00 за Києвом. Годинники переводять наприкінці місяця, тож зсув беремо з самої дати. */
const monthStart = (y, m) => {
  const utc = new Date(Date.UTC(y, m, 1));
  return new Date(+utc - 36e5 * new Intl.DateTimeFormat("en", { hour: "numeric", hourCycle: "h23", timeZone: "Europe/Kyiv" }).format(utc));
};
/** Місяці для заголовка: «грудень 2026 – січень 2027», «лютий–березень 2027». Так шукають: «концерти львів січень 2027». */
const monthsOf = (from, to) => {
  const [[y1, m1], [y2, m2]] = [kyivMonth(from), kyivMonth(to)];
  return y1 !== y2 ? `${MONTHS[m1]} ${y1} – ${MONTHS[m2]} ${y2}` : `${MONTHS[m1]}${m1 === m2 ? "" : `–${MONTHS[m2]}`} ${y1}`;
};
/** «у Дніпрі» після приголосного: «Стендап у Дніпрі», «6 подій у Дніпрі»; «в Одесі» лишається. */
const afterConsonant = (at) => at.replace(/^в (?=[^АЕЄИІЇОУЮЯ])/, "у ");
/**
 * Розділ: чип, заголовок, що беремо й на скільки днів уперед. Категорії — ті, де в кожному місті є з чого вибрати.
 * Святкові (`season`) — до кінця сезону, за назвою (`match`) чи у своєму вікні (`from`/`to`); заголовки — як у підказках
 * Google: «новорічні вистави для дітей київ», «куди піти на новий рік у львові». Решта заголовків — під запити з Search
 Console 19.12: «афіша дніпро сьогодні», «театр дніпро афіша», «дніпро заходи».
 */
const OPERA = /(^|[^а-яіїєґ])опер(а|и|ета|ети)([^а-яіїєґ]|$)|балет|лускунчик|лебедин|жізель|травіат|кармен/i;
const CLASSIC = /орган(н|і|$| )|симфон|філармон|вівальді|(^|[^а-яіїєґ])баха?([^а-яіїєґ]|$)|моцарт|шопен|бетховен|гайдн/i;
const PARTY = /вечірк|дискотек|(^|[^a-z])(party|rave|dj)([^a-z]|$)|(^|[^а-яіїєґ])(паті|рейв|техно)([^а-яіїєґ]|$)/i;
// `cities` — де розділ має з чого вибрати (prod, 22.12): лише там на нього ведуть чипи й карта сайту. В інших містах
// адреса відповідає, а поки подій менше трьох, лишається noindex.
const FACETS = {
  "": { chip: "Тиждень", month: { h1: (at, of, m) => `Афіша ${of} на ${MONTHS[m]}`, title: (at, of, m, y) => `Афіша ${of} на ${MONTHS[m]} ${y}: концерти, вистави, події` },
    h1: (at, of) => `Афіша ${of}`, title: (at, of) => `Афіша ${of}: події й заходи на тиждень`, days: 7, lead: "на найближчий тиждень: концерти, театр, стендап, події для дітей" },
  svyata: { chip: "Свята", season: true, match: HOLIDAY, h1: (at) => `Куди піти на новорічні свята ${at}`,
    title: (at, of, years) => `Куди піти на новорічні свята ${at} ${years}`, lead: "на новорічні й різдвяні свята, до 8 січня" },
  "novyi-rik": { chip: "31 грудня", season: true, h1: (at) => `Куди піти на Новий рік ${at}`,
    title: (at, of, years) => `Новий рік ${years.slice(-4)} ${afterConsonant(at)}: куди піти 31 грудня й 1 січня`, lead: "31 грудня й 1 січня",
    from: (end) => new Date(`${end.getUTCFullYear() - 1}-12-31T00:00:00+02:00`), to: (end) => new Date(`${end.getUTCFullYear()}-01-02T00:00:00+02:00`) },
  "novorichni-vystavy": { chip: "Новорічні вистави", season: true, match: HOLIDAY, category: "kids", h1: (at) => `Новорічні вистави для дітей ${at}`,
    title: (at, of, years) => `Новорічні вистави для дітей ${at} ${years}`, lead: "на свята й зимові канікули" },
  "rizdviani-kontserty": { chip: "Різдвяні концерти", season: true, match: HOLIDAY, category: "music", h1: (at) => `Різдвяні концерти ${at}`,
    title: (at, of, years) => `Різдвяні й новорічні концерти ${at} ${years}`, lead: "на новорічні й різдвяні свята" },
  sohodni: { chip: "Сьогодні", h1: (at) => `Куди піти ${at} сьогодні`, title: (at, of) => `Афіша ${of} на сьогодні: куди піти ${at}`, when: "today", days: 1, lead: "ще попереду сьогодні" },
  vykhidni: { chip: "Вихідні", h1: (at) => `Куди піти ${at} на вихідних`, title: (at) => `Куди піти ${at} на вихідних: афіша суботи й неділі`, when: "weekend", days: 8, lead: "на суботу й неділю" },
  zavtra: { chip: "Завтра", h1: (at) => `Куди піти ${at} завтра`, title: (at, of) => `Афіша ${of} на завтра: куди піти ${at}`, when: "tomorrow", days: 2, lead: "на завтра" },
  kontserty: { chip: "Концерти", month: { h1: (at, of, m) => `Концерти ${at} у ${IN_MONTH[m]}`, title: (at, of, m, y) => `Концерти ${at}, ${MONTHS[m]} ${y}: афіша й ціни` },
    h1: (at) => `Концерти ${at}`, title: (at, of, years, months) => `Концерти ${at}: афіша на ${months}`, category: "music", days: 31, lead: "на найближчий місяць" },
  teatr: { chip: "Театр", h1: (at, of) => `Театри ${of}: афіша вистав`, places: true, category: "art",
    title: (at, of, years, months) => `Театри ${of}: афіша вистав на ${months}`, days: 31, lead: "на найближчий місяць" },
  standup: { chip: "Стендап", h1: (at) => `Стендап ${afterConsonant(at)}`, title: (at, of, years, months) => `Стендап ${afterConsonant(at)}: афіша на ${months}`, category: "comedy", days: 31, lead: "на найближчий місяць" },
  dityam: { chip: "Дітям", h1: (at) => `Куди піти з дітьми ${at}`, title: (at, of, years, months) => `Куди піти з дітьми ${at}: афіша на ${months}`, category: "kids", days: 31, lead: "на найближчий місяць" },
  "opera-balet": { chip: "Опера й балет", cities: ["kyiv", "odesa", "kharkiv", "dnipro"], cats: ["music", "art"], match: OPERA, h1: (at) => `Опера й балет ${afterConsonant(at)}`,
    title: (at, of, years, months) => `Опера й балет ${afterConsonant(at)}: афіша на ${months}`, days: 31, lead: "на найближчий місяць" },
  klasyka: { chip: "Орган і класика", cities: ["kyiv", "lviv"], cats: ["music"], match: CLASSIC, h1: (at) => `Органна й класична музика ${at}`,
    title: (at, of, years, months) => `Органна музика й класика ${at}: ${months}`, days: 31, lead: "на найближчий місяць" },
  kvizy: { chip: "Квізи й ігри", cities: ["kyiv", "lviv", "odesa"], category: "games", h1: (at) => `Квізи, мафія й настільні ігри ${at}`,
    title: (at, of, years, months) => `Квізи й мафія ${at}: ігри на ${months}`, days: 31, lead: "на найближчий місяць" },
  vechirky: { chip: "Вечірки", cities: ["kyiv"], cats: ["music", "social"], match: PARTY, h1: (at) => `Вечірки ${at}`,
    title: (at, of, years, months) => `Вечірки ${at}: афіша на ${months}`, days: 31, lead: "на найближчий місяць" },
  ekskursii: { chip: "Екскурсії", cities: ["kyiv"], category: "tours", h1: (at) => `Екскурсії ${at}`,
    title: (at, of, years, months) => `Екскурсії ${at}: афіша на ${months}`, days: 31, lead: "на найближчий місяць" },
};
/** Чи вести на розділ у цьому місті зараз. */
const offered = (slug, facet, end) => (!facet.season || !!end) && (!facet.cities || facet.cities.includes(slug));
/** Місяці, на які ведемо: цей і два наступні. Далі подій мало; сторінка дальшого місяця відповідає, але без посилань. */
const nextMonths = (now) => [0, 1, 2].map((i) => MONTH_SLUGS[(kyivMonth(now)[1] + i) % 12]);
/**
 * Розділ за хвостом адреси: з переліку або місяць — `/afisha/kyiv/sichen`, `/afisha/kyiv/kontserty/sichen`. Адреси місяців
 * без року: щороку та сама сторінка, найближчий такий місяць. Нема такого розділу — null.
 */
function facetOf(key, now) {
  if (Object.hasOwn(FACETS, key)) return FACETS[key];
  const [, base = "", tail] = key.match(/^(?:([a-z-]+)\/)?([a-z]+)$/) ?? [];
  const m = MONTH_SLUGS.indexOf(tail), whole = Object.hasOwn(FACETS, base) ? FACETS[base] : null;
  if (m < 0 || !whole?.month) return null;
  const [year, current] = kyivMonth(now), y = m < current ? year + 1 : year;
  return { chip: MONTHS[m][0].toUpperCase() + MONTHS[m].slice(1), category: whole.category, base, window: [monthStart(y, m), monthStart(y, m + 1)],
    h1: (at, of) => whole.month.h1(at, of, m), title: (at, of) => whole.month.title(at, of, m, y), lead: `на ${MONTHS[m]} ${y}` };
}
const MAX_ROWS = 100; // стеля event_cards_by_ids: сторінка — два запити в базу
const MIN_INDEXED = 3; // менше — тонка сторінка: людям показуємо, пошуковику індексувати не пропонуємо

async function cityRoute(request, env, ctx) {
  const url = new URL(request.url);
  const path = url.pathname.toLowerCase();
  if (path === "/afisha/") return Response.redirect("https://poriad.app/afisha.html", 301);
  if (path.endsWith("/")) return Response.redirect(`https://poriad.app${path.slice(0, -1)}`, 301);
  const [, slug, key = ""] = path.match(/^\/afisha\/([a-z]+)(?:\/([a-z-]+(?:\/[a-z]+)?))?$/) ?? [];
  const venue = Object.hasOwn(CITY_PAGES, slug ?? "") && Object.hasOwn(VENUES[slug], key);
  if (!Object.hasOwn(CITY_PAGES, slug ?? "") || !(venue || facetOf(key, new Date()))) return html(notFoundPage("Такої сторінки афіші нема."), 404, CSP.city());
  const cacheKey = new Request(url.origin + path);
  const cached = await caches.default.match(cacheKey);
  const response = cached ?? await (venue ? venueResponse : cityResponse)(slug, key, env);
  if (!cached && response.status === 200) ctx.waitUntil(caches.default.put(cacheKey, response.clone()));
  return withLabel(response, url.searchParams.get("from"));
}

/**
 * Мітка реклами з адреси (`/afisha/lviv/vykhidni?from=mlvmapa`) — у кнопки стору, як `/app?from=` (site/js/app.js).
 * У кеші одна сторінка на шлях із ct=city: випадкові мітки не обходять кеш і не ходять у базу.
 */
async function withLabel(response, label) {
  if (response.status !== 200 || !/^[a-z]{1,12}$/.test(label ?? "") || label === "city") return response;
  const body = (await response.text()).replaceAll("ct=city&", `ct=${label}&`)
    .replaceAll('utm_campaign%3Dcity"', `utm_campaign%3D${label}"`).replaceAll('/app?from=city"', `/app?from=${label}"`);
  const headers = new Headers(response.headers);
  headers.delete("content-length");
  return new Response(body, { status: 200, headers });
}

export async function cityResponse(slug, key, env, now = new Date()) {
  const facet = facetOf(key, now);
  const db = { url: env.SUPABASE_URL, key: env.SUPABASE_KEY };
  const end = facet.season ? holidayEnd(now) : null;
  if (facet.season && !end) return html(cityPage(slug, key, [], 0, now), 200, CSP.city());
  try {
    const from = Math.max(+now, +(facet.window?.[0] ?? facet.from?.(end) ?? 0));
    const to = (facet.window?.[1] ?? (end ? facet.to?.(end) ?? end : new Date(+now + facet.days * 864e5))).toISOString();
    const [{ index }, listed] = await Promise.all([discover(CITY_PAGES[slug][0], { cards: 0, category: facet.category ?? null, from: from > +now ? new Date(from).toISOString() : null, to, db }),
      ownIds(slug, to, db)]);
    // Те, що ще попереду; сеанси прокату й той самий вечір у двох продавців — один рядок.
    const list = fold(index.filter((e) => (e.origin === "import" || listed.has(e.id)) && Date.parse(e.startsAt) >= from
      && (!facet.when || inWhen(e, facet.when, now)) && (!facet.match || facet.match.test(e.title ?? "")) && (!facet.cats || facet.cats.includes(e.category))));
    // Картки база віддає за часом: закріплену (docs/promo-pins-2026-11.md) позначаємо з індексу.
    const pinned = new Set(list.filter((e) => e.pinned).map((e) => e.id));
    const cards = (await cardsByIds(spread(list, now).map((e) => e.id), db)).filter(isLive).map((c) => (pinned.has(c.id) ? { ...c, pinned: true } : c));
    return html(cityPage(slug, key, cards, list.length, now), 200, CSP.city());
  } catch {
    // Збій бази не кешуємо й не видаємо за порожню афішу.
    return html(notFoundPage("Не вдалося завантажити афішу. Спробуйте ще раз за хвилину."), 503, CSP.city());
  }
}

/** Події з кабінету, яким можна в пошук. Доповнення: збій лишає сторінку з самою афішею. */
const ownIds = (slug, to, db) => fetch(`${db.url}/rest/v1/rpc/indexed_event_ids`, { method: "POST", headers: { apikey: db.key, "content-type": "application/json" },
  body: JSON.stringify({ p_city: CITY_PAGES[slug][0], p_to: to }) }).then((r) => (r.ok ? r.json() : [])).catch(() => []).then((ids) => new Set(Array.isArray(ids) ? ids : []));

/** До сотні рядків порівну між днями, щоб «тиждень» не закінчувався на понеділку. */
function spread(list, now) {
  const days = groupBy(list, (e) => dayLabel(new Date(e.startsAt), e.tz, now));
  const each = Math.max(1, Math.floor(MAX_ROWS / Math.max(days.size, 1)));
  return [...days.values()].flatMap((day) => day.slice(0, each)).slice(0, MAX_ROWS);
}

function groupBy(list, key) {
  const out = new Map();
  for (const x of list) { const k = key(x); if (!out.has(k)) out.set(k, []); out.get(k).push(x); }
  return out;
}

/** Скасоване, відкладене й зняте з продажу у списку «куди піти» не показуємо. */
const isLive = (card) => UUID.test(card.id ?? "") && card.status !== "cancelled" && card.import_status !== "withdrawn"
  && !["cancelled", "postponed", "unknown"].includes(card.state);

const here = (slug, key) => `/afisha/${slug}${key ? `/${key}` : ""}`;
const crumbLd = (list) => ({ "@type": "BreadcrumbList", itemListElement: list.map(([n, item], i) => ({ "@type": "ListItem", position: i + 1, name: n, item: `https://poriad.app${item}` })) });
const listLd = (name, cards) => ({ "@type": "ItemList", name, numberOfItems: cards.length, itemListElement: cards.map((card, i) => ({ "@type": "ListItem", position: i + 1, item: eventLd(card) })) });
const ldScript = (...graph) => `<script type="application/ld+json">${JSON.stringify({ "@context": "https://schema.org", "@graph": graph }).replace(/</g, "\\u003c")}</script>`;
/** Назва місця: у відомих майданчиків — людська (worker/venues.mjs), у решти — як у базі. */
const placeName = (card) => VENUE_OF.get(card.place_id)?.name ?? card.place_name;
/** Усі майданчики міста посиланнями: з кожної сторінки міста пошуковик дістається до кожного театру. */
const venuesBlock = (slug, except) => `<section class="cplaces"><h2>Театри, зали й клуби ${esc(cityOf(CITY_PAGES[slug][0]).of)}</h2>
  <ul>${Object.entries(VENUES[slug]).filter(([k]) => k !== except).map(([k, v]) => `<li><a href="${here(slug, k)}">${esc(v.name)}</a></li>`).join("")}</ul></section>`;

export function cityPage(slug, key, cards, total, now) {
  const facet = facetOf(key, now);
  const [name, at] = CITY_PAGES[slug];
  const city = cityOf(name);
  const h1 = facet.h1(at, city.of);
  const url = `https://poriad.app${here(slug, key)}`;
  // Закріплена — першою у своєму дні: дні лишаються за порядком, заголовок дня не бреше.
  const days = groupBy(cards, (c) => dayLabel(new Date(c.starts_at), c.time_zone || "Europe/Kyiv", now, true));
  const end = holidayEnd(now);
  const chips = Object.entries(FACETS).filter(([k, f]) => k !== key && !(k === "" || f.when) && offered(slug, f, end)).map(([k, f]) =>
    `<a class="chip${f.category ? ` cat-${f.category}` : ""}" href="${here(slug, k)}">${f.category ? '<span class="dot"></span>' : f.season ? '<span class="bulb-dot"></span>' : ""}${f.chip}</a>`).join("");
  // Концерти далі за місяць — на сторінках місяців: із «Концертів» ведемо на концерти січня, з решти — на афішу січня.
  const base = facet.base ?? (facet.month ? key : "");
  const months = nextMonths(now).map((m) => (base ? `${base}/${m}` : m)).filter((k) => k !== key).map((k) => `<a class="chip month" href="${here(slug, k)}">${facetOf(k, now).chip}</a>`).join("");
  const others = Object.entries(CITY_PAGES).filter(([s]) => s !== slug).map(([s, [n]]) => `<a href="${here(s, offered(s, facet, end) ? key : "")}">${n}</a>`).join(" · ");
  const afishaHref = `/afisha.html${name === "Київ" ? "" : `?city=${encodeURIComponent(name)}`}`;
  const path = [[`Афіша ${city.of}`, ""], ...(facet.base ? [[FACETS[facet.base].chip, facet.base]] : []), ...(key ? [[facet.chip, key]] : [])];

  return layout({
    title: (facet.season && !end ? null : facet.title?.(at, city.of, end && seasonYears(end), monthsOf(now, new Date(+now + (facet.days ?? 0) * 864e5)))) ?? h1,
    description: cityDescription(facet, at, total, cards),
    image: og(slug),
    url,
    from: "city",
    afisha: here(slug, ""),
    head: `<meta name="robots" content="${cards.length >= MIN_INDEXED ? "index, follow" : "noindex, follow"}">
<link rel="canonical" href="${url}">
<meta name="apple-itunes-app" content="app-id=6813543772, affiliate-data=ct=city&amp;pt=129478154">
${ldScript(listLd(h1, cards), crumbLd([["Поряд", "/"], ...path.map(([n, k]) => [n, here(slug, k)])]))}`,
    week: true,
    body: `${end && !facet.match && cards.some((c) => HOLIDAY.test(c.title ?? "")) ? postmark(end) : ""}<section class="ctop" data-city="${slug}">
  <h1>${hit(h1)}</h1>
  <p class="l-text">${total ? `<b>${esc(plural(total, EVENTS))}</b> ${esc(facet.lead)}. Час, місце й ціна кожної в одному списку: не треба обходити сайти кас і театрів.` : `Афіша ${esc(city.of)}: концерти, театр, стендап і події для дітей.`}</p>
  <div class="acts"><a class="cta pop" href="/app?from=city">Завантажити<i>&nbsp;застосунок</i></a><a class="cta pop alt" href="${afishaHref}">Афіша з фільтрами</a></div>
  ${TICKS}
  <nav class="when" aria-label="Коли">${["sohodni", "zavtra", "vykhidni", ""].map((k) => `<a href="${here(slug, k)}"${k === key ? ' aria-current="page"' : ""}>${FACETS[k].chip}</a>`).join("")}</nav>
</section>
<nav class="genre-nav" aria-label="Розділи афіші">${months}${chips}</nav>
<div class="clist">
  ${cards.length ? [...days].map(([day, list]) => `<section><h2>${esc(heading(day, list[0]))}</h2><ol class="pg">${tierFirst(list).map((c) => cityLine(c, now, end && !facet.match)).join("")}</ol></section>`)
    .toSpliced(1, 0, appCard()).join("")
    : `<div class="empty"><b>Тут поки тихо</b><span>На ці дні в афіші ${esc(city.of)} такого нема.</span><a class="btn secondary" href="${key ? here(slug, "") : afishaHref}">Афіша ${esc(city.of)}</a></div>${appCard()}`}
</div>
${venuesBlock(slug)}
<div class="cfoot">
  ${cards.length && cards.length < total ? `<p>Тут ${cards.length} з ${total}. Решта — <a href="${afishaHref}">в афіші на сайті</a> і в застосунку.</p>` : ""}
  <p>Квитки продають на сайтах продавців, а на події організаторів записуються на сторінці події.</p>
  <p>Проводите подію ${at}? <a href="/organizatoram">Створіть її сторінку</a>: гості записуються за посиланням, список і чергу видно в кабінеті. Безкоштовно.</p>
  <p>Афіша інших міст: ${others}</p>
  ${crumbs(slug, path)}
</div>`,
  });
}

const TICKS = '<ul class="ticks"><li>Оновлюємо щодня</li><li>Без реєстрації</li></ul>';

/** «Поряд › Афіша Києва › Концерти › Січень»: останнє — сама сторінка, без посилання. */
const crumbs = (slug, path) => `<p><a href="/">Поряд</a> › ${path.map(([n, k], i) => (i < path.length - 1 ? `<a href="${here(slug, k)}">${esc(n)}</a>` : esc(n))).join(" › ")}</p>`;

// ---- Майданчик `/afisha/{місто}/{майданчик}` (worker/venues.mjs): «театр франка афіша», «шинник афіша».

export async function venueResponse(slug, key, env, now = new Date()) {
  const db = { url: env.SUPABASE_URL, key: env.SUPABASE_KEY };
  try {
    const [listed, ...lists] = await Promise.all([ownIds(slug, new Date(+now + 365 * 864e5).toISOString(), db),
      ...VENUES[slug][key].ids.map((id) => fetch(`${db.url}/rest/v1/rpc/place_events`, { method: "POST", headers: { apikey: db.key, "content-type": "application/json" }, body: JSON.stringify({ p_place_id: id }) })
        .then((r) => { if (!r.ok) throw new Error("db"); return r.json(); }))]);
    const cards = lists.flat().filter((c) => isLive(c) && (c.origin === "import" || listed.has(c.id))).sort((a, b) => a.starts_at.localeCompare(b.starts_at));
    return html(venuePage(slug, key, oncePerTime(cards), now), 200, CSP.city());
  } catch {
    return html(notFoundPage("Не вдалося завантажити афішу. Спробуйте ще раз за хвилину."), 503, CSP.city());
  }
}

/** Той самий вечір у двох продавців («Вистава „Колесо“» і «Колесо» о 19:00) — один рядок; кожен показ прокату лишається. */
function oncePerTime(cards) {
  const seen = new Map(), norm = (c) => displayTitle(c.title).toLowerCase().replace(/[^\p{L}\p{N}]+/gu, " ").trim();
  return cards.filter((c) => {
    const at = seen.get(c.starts_at) ?? [], title = norm(c);
    if (at.some((t) => t.includes(title) || title.includes(t))) return false;
    seen.set(c.starts_at, [...at, title]);
    return true;
  });
}

export function venuePage(slug, key, cards, now) {
  const venue = VENUES[slug][key], [name] = CITY_PAGES[slug], city = cityOf(name);
  const url = `https://poriad.app${here(slug, key)}`;
  const startOf = (c) => new Date(Math.max(Date.parse(c.starts_at), +now));
  const months = groupBy(cards, (c) => monthsOf(startOf(c), startOf(c)));
  const [first] = cards, second = [...months.values()][1]?.[0];
  const where = [venue.address, name].filter(Boolean).join(", ");
  const cheapest = Math.min(...cards.filter((c) => c.price_min > 0).map((c) => Number(c.price_min)));
  const tickets = Number.isFinite(cheapest) ? `Квитки від ${Math.round(cheapest).toLocaleString("uk-UA")} ₴.` : "";
  // place_events віддає не більше сотні: рівне число там було б неправдою.
  const h1 = `${venue.name}: афіша`, count = cards.length < 100 ? plural(cards.length, EVENTS) : "Понад 100 подій";
  const path = [[`Афіша ${city.of}`, ""], [venue.name, key]];
  // Місто в заголовку, якщо його нема в самій назві: «Театр Франка, Київ», але «Львівська опера».
  const title = `${venue.name}${venue.name.includes(name.slice(0, 4)) || venue.name.includes(city.of.slice(0, 4)) ? "" : `, ${name}`}: афіша${first ? ` на ${monthsOf(startOf(first), startOf(second ?? first))}` : ""}`;
  return layout({
    title,
    description: cards.length ? fitNames(`${count} попереду.`, cards.map((c) => bareTitle(c)), `${tickets} Адреса: ${where}.`.trim()) : `Афіша й розклад: ${venue.name}, ${where}. Нові події з’являються тут щодня.`,
    image: og(slug),
    url,
    from: "city",
    afisha: here(slug, ""),
    head: `<meta name="robots" content="${cards.length ? "index, follow" : "noindex, follow"}">
<link rel="canonical" href="${url}">
<meta name="apple-itunes-app" content="app-id=6813543772, affiliate-data=ct=city&amp;pt=129478154">
${ldScript(listLd(h1, cards), crumbLd([["Поряд", "/"], ...path.map(([n, k]) => [n, here(slug, k)])]))}`,
    week: true,
    body: `<section class="ctop" data-city="${slug}">
  <h1>${hit(h1)}</h1>
  <p class="l-text">${first ? `<b>${esc(count)}</b> попереду. Найближча: ${esc(overline(first, now, true).toLowerCase().replace(/ \d{4}\s*р\./, "").replace(" · ", " о\u00a0"))}, ${esc(titleHere(first).replace(/([^.!?…])$/, "$1."))} ${esc(tickets)}<br>` : ""}Адреса: ${esc(where)}</p>
  <div class="acts"><a class="cta pop" href="/app?from=city">Завантажити<i>&nbsp;застосунок</i></a>${first && Number(first.latitude) ? `<a class="cta quiet" href="https://www.google.com/maps/dir/?api=1&amp;destination=${Number(first.latitude)},${Number(first.longitude)}" rel="noopener">Маршрут</a>` : ""}<a class="cta quiet" href="${here(slug, "")}">Афіша ${esc(city.of)}</a></div>
</section>
<div class="clist">
  ${cards.length ? [...months].map(([month, list]) => `<section><h2>${esc(month[0].toUpperCase() + month.slice(1))}</h2><ol class="pg">${list.map((c) => venueLine(c, now)).join("")}</ol></section>`)
    .toSpliced(1, 0, appCard("Нова дата? <span class=\"nw\">Прийде <em>сповіщення</em></span>", `${icon("bookmark")}«Стежити» за місцем: про нову подію прийде сповіщення`)).join("")
    : `<div class="empty"><b>Поки без подій</b><span>Щойно продавці квитків відкриють нові дати, вони будуть тут.</span><a class="btn secondary" href="${here(slug, "")}">Афіша ${esc(city.of)}</a></div>${appCard()}`}
</div>
${venuesBlock(slug, key)}
<div class="cfoot">
  <p>Розклад зібрано з сайтів продавців квитків, оновлюємо щодня. Це не офіційний сайт закладу: перед виходом перевірте час на сторінці продавця.</p>
  <p>Проводите подію ${CITY_PAGES[slug][1]}? <a href="/organizatoram">Створіть її сторінку</a>: гості записуються за посиланням, список і чергу видно в кабінеті. Безкоштовно.</p>
  ${crumbs(slug, path)}
</div>`,
  });
}

/** На сторінці театру хвіст «(Дніпровський театр ім. Шевченка)» у назві зайвий; «(прем’єра)» лишається. */
const titleHere = (card) => displayTitle(card.title).replace(/\s*\([^)]*(театр|палац|філармон|опер|зал|клуб|центр)[^)]*\)$/i, "");
/** Рядок афіші майданчика: місце відоме, тож на корінці — дата, а під нею день тижня й година. */
function venueLine(card, now) {
  const category = CATEGORIES[card.category] ? card.category : "social";
  const tz = card.time_zone || "Europe/Kyiv", start = new Date(card.starts_at);
  const [big, small] = start < now ? stubParts(card, now, true).map((t) => t.toLowerCase())
    : [new Intl.DateTimeFormat("uk-UA", { timeZone: tz, day: "2-digit", month: "2-digit" }).format(start), `${new Intl.DateTimeFormat("uk-UA", { timeZone: tz, weekday: "short" }).format(start)}, ${timeOf(start, tz)}`];
  return `<li><a class="g-${category}" href="/e/${card.id}"><span class="pg-t"><b>${esc(big)}</b><small>${esc(small)}</small></span>`
    + `<span class="pg-f"><b>${esc(titleHere(card))}</b><span>${esc(CATEGORIES[category])}</span><em>${esc(price(card) ?? "")}</em></span></a></li>`;
}

/** Прийменник не лишається в кінці рядка великого заголовка. */
/** Виділене слово в заголовку сторінки афіші — те, заради чого її шукали: день, свято, жанр, місяць або місто. */
const HIT = /сьогодні|завтра|вихідних|свята|Новий\sрік|дітьми|(?<=^Афіша .*)\S+$|(?<=: )афіша$|^(?!Куди |Афіша )[^\s,:]+(?!.*: афіша$)/;
export const hit = (h1) => esc(tie(h1)).replace(HIT, "<em>$&</em>");
const tie = (text) => text.replace(/ (й|і|в|у|на|з) /g, " $1\u00a0");
/** «п'ятниця, 1 січня 2027 р.» → «П'ятниця, 1 січня»: афіша на місяць, рік зрозумілий; «Сьогодні» → «Сьогодні, 23 грудня». */
const heading = (day, card) => (/\d/.test(day) ? (day[0].toUpperCase() + day.slice(1)).replace(/ \d{4}(\s*р\.)?$/, "")
  : `${day}, ${new Intl.DateTimeFormat("uk-UA", { timeZone: card.time_zone || "Europe/Kyiv", day: "numeric", month: "long" }).format(new Date(card.starts_at))}`);
const appCard = (head = "Що поруч? Видно <em>на&nbsp;мапі</em>", first = `${icon("map")}Афіша міста на мапі, фільтр «сьогодні»`) => `<aside class="capp"><b>${head}</b>
  <ul><li>${first}</li><li>${icon("bell")}Нагадування за годину до початку</li><li>${icon("people")}«Шукаю компанію», якщо нема з&nbsp;ким піти</li></ul>
  <div class="stores">${storeButtons("city")}</div></aside>`;

/** Рядок афіші міста: корінець із часом, назва, місце й ціна — той самий вигляд, що в програмі на головній (home.css, `.pg`). */
function cityLine(card, now, holiday) {
  const category = CATEGORIES[card.category] ? card.category : "social";
  const [stubTime] = stubParts(card, now, true);
  const stamp = holiday && HOLIDAY.test(card.title ?? "");
  return `<li><a class="g-${category}${stamp ? " xm" : ""}" href="/e/${card.id}"><span class="pg-t"><b>${esc(stubTime)}</b><small>${esc(CATEGORIES[category].toLowerCase())}</small></span>`
    + `<span class="pg-f"><b>${esc(displayTitle(card.title))}</b><span>${esc(placeName(card) || card.address || "")}</span><em>${esc(price(card) ?? "")}</em></span>${stamp ? '<svg class="pm" role="img" aria-label="Свята"><use href="#pm"/></svg>' : ""}</a></li>`;
}

/**
 * Опис у видачі: скільки й де, кілька назв (у театрів — найчастіші сцени: так шукають «театр шевченка дніпро афіша»)
 * і що є на сторінці. До 160 знаків, назви лише цілими.
 */
function cityDescription(facet, at, total, cards) {
  const count = plural(total, EVENTS);
  const head = `${count} ${/[аяї]$/.test(count) ? at : afterConsonant(at)} ${facet.lead}.`;
  // «Сьогодні» — у більшості запитів: «вистави київ сьогодні», «концерти харків сьогодні».
  const tail = facet.days > 8 ? "Сьогодні, завтра й далі: час, місце й ціна." : "Час, місце й ціна кожної, оновлюємо щодня.";
  return fitNames(head, facet.places
    ? [...groupBy(cards.filter((c) => c.place_name), placeName)].sort((a, b) => b[1].length - a[1].length).map(([place]) => place)
    : cards.map(bareTitle), tail);
}
/** Назва без хвоста в дужках: «Гамлет (Малий театр)». */
const bareTitle = (card) => displayTitle(card.title).replace(/\s*\([^)]*\)$/, "");
/** Опис до 160 знаків: між початком і кінцем — до трьох назв, лише цілими. */
function fitNames(head, names, tail) {
  const picked = [];
  for (const name of [...new Set(names)].slice(0, 6)) {
    if (picked.length < 3 && head.length + [...picked, name].join(", ").length + tail.length + 3 <= 160) picked.push(name);
  }
  return [head, picked.length ? `${picked.join(", ")}.` : "", tail].filter(Boolean).join(" ");
}

/**
 * Поштовий штемпель «Свята»: кільце з написом і сезоном, нерівне чорнило (фільтр). Круглий, щоб не плутати з прямокутним
 * штампом стану квитка (DESIGN.md). Символ — у самій сторінці: фільтр із зовнішнього спрайта Chrome не малює.
 */
const postmark = (end) => `<svg class="pm-defs" width="0" height="0" aria-hidden="true"><defs>
  <filter id="ink" x="-8%" y="-8%" width="116%" height="116%"><feTurbulence type="fractalNoise" baseFrequency="1.3" numOctaves="1" seed="4" result="n"/>
    <feDisplacementMap in="SourceGraphic" in2="n" scale=".9" xChannelSelector="R" yChannelSelector="G" result="d"/>
    <feColorMatrix in="n" type="matrix" values="0 0 0 0 0  0 0 0 0 0  0 0 0 0 0  0 0 0 -1.6 1.55" result="m"/><feComposite in="d" in2="m" operator="in"/></filter>
  <path id="pm-ring" d="M32 32m-22.6 0a22.6 22.6 0 1 1 45.2 0a22.6 22.6 0 1 1-45.2 0"/>
  <symbol id="pm" viewBox="0 0 64 64"><g filter="url(#ink)">
    <circle cx="32" cy="32" r="29.8" fill="none" stroke="currentColor" stroke-width="2.4"/>
    <text font-family="Sofia Sans Condensed, sans-serif" font-weight="800" font-size="7.6" fill="currentColor"><textPath href="#pm-ring" textLength="140" lengthAdjust="spacing">НОВИЙ РІК · РІЗДВО · ${end.getUTCFullYear() - 1}/${String(end.getUTCFullYear()).slice(2)} ·</textPath></text>
    <path d="M14.5 24.6H49.5M14.5 39.4H49.5" stroke="currentColor" stroke-width="1.4"/>
    <text x="32" y="36" text-anchor="middle" font-family="Sofia Sans Condensed, sans-serif" font-weight="800" font-size="12" letter-spacing=".4" fill="currentColor">СВЯТА</text>
  </g></symbol></defs></svg>`;

/** Святкова подія в афіші міста в сезоні — з поштовим штемпелем «Свята» (символ `#pm` додає `layout`). */
function cityRow(card, now, where = true, live = false, holiday = false) {
  const category = CATEGORIES[card.category] ? card.category : "social";
  const [stubTime, stubDay] = stubParts(card, now, true);
  const meta = [timeOf(new Date(card.starts_at), card.time_zone || "Europe/Kyiv"), CATEGORIES[category], where && (card.place_name || card.address), price(card)].filter(Boolean).join(" · ");
  const stamp = holiday && HOLIDAY.test(card.title ?? "");
  return `<a class="row${stamp ? " xm" : ""}" href="/e/${card.id}">${stamp ? '<svg class="pm" role="img" aria-label="Свята"><use href="#pm"/></svg>' : ""}<div class="ticket v stub-tile cat-${category}" aria-hidden="true"><div class="face"><b class="t">${esc(stubTime)}</b></div><div class="stub"><small>${esc(stubDay)}</small></div></div>
    <div class="txt"><small>${esc(meta)}</small><b>${esc(displayTitle(card.title))}</b></div>${live ? `<span class="until" data-until="${esc(card.starts_at)}" aria-hidden="true" hidden></span>` : ""}</a>`;
}

/** Найближча подія сторінки закладу чи артиста — великим квитком з постером і відліком (за тиждень — днями). */
function nextUp(card, now, where) {
  const category = CATEGORIES[card.category] ? card.category : "social";
  const [stubTime, stubDay] = stubParts(card, now, true);
  const image = httpsOrNull(card.image_url);
  const meta = [timeOf(new Date(card.starts_at), card.time_zone || "Europe/Kyiv"), CATEGORIES[category], where && (card.place_name || card.address), price(card)].filter(Boolean).join(" · ");
  return `<a class="next-up ticket cat-${category}" href="/e/${card.id}" data-tilt>
    <span class="art">${icon(category, "glyph")}${image ? `<img src="${esc(image)}" alt="" loading="lazy">` : ""}</span>
    <span class="face"><b>${esc(displayTitle(card.title))}</b><small>${esc(meta)}</small><span class="until" data-until="${esc(card.starts_at)}" data-within="604800000" aria-hidden="true" hidden></span></span>
    <span class="stub"><b class="t">${esc(stubTime)}</b><small>${esc(stubDay)}</small></span></a>`;
}

/**
 * schema.org/Event сторінки події з кабінету: те саме, що в рядку списку, плюс опис, фото й організатор — це його
 * власні матеріали, а не постер продавця. Квиток чи запис — на самій сторінці.
 */
function ownLd(e, link, image) {
  return { "@context": "https://schema.org", ...eventLd({ ...e, canonical_url: e.canonical_url || link }),
    ...(e.description ? { description: e.description.slice(0, 500) } : {}), ...(image ? { image: [image] } : {}),
    ...(e.organizer_name ? { organizer: { "@type": "Organization", name: e.organizer_name } } : {}) };
}

/**
 * schema.org/Event для рядка списку: квиток — у продавця, ціна — лише коли відома. Без `image`: постер продавця в нашій
 * розмітці Google показав би у видачі під poriad.app (docs/legal-audit-afisha-2026-10-28.md).
 */
function eventLd(card) {
  const ticket = httpsOrNull(card.canonical_url);
  const cost = card.is_free ? 0 : card.price_min > 0 ? Number(card.price_min) : null;
  return {
    "@type": "Event", name: displayTitle(card.title), url: `https://poriad.app/e/${card.id}`,
    startDate: card.starts_at, ...(card.ends_at ? { endDate: card.ends_at } : {}),
    eventStatus: "https://schema.org/EventScheduled", eventAttendanceMode: "https://schema.org/OfflineEventAttendanceMode",
    location: { "@type": "Place", name: placeName(card) || card.address || card.city,
      address: { "@type": "PostalAddress", ...(card.address ? { streetAddress: card.address } : {}), addressLocality: card.city, addressCountry: "UA" } },
    ...(ticket && cost !== null ? { offers: { "@type": "Offer", url: ticket, price: cost, priceCurrency: "UAH" } } : {}),
  };
}

// ---- Сторінка закладу `/p/{id}` й артиста `/a/{id}` — посилання для біо в Instagram і Threads
// (docs/creation-platform-plan-2026-11.md, етап 1). Рядок — з таблиці, яку гість читає і в застосунку; події —
// `place_events` / `artist_events`: афіша й події власника одним списком. Лише за посиланням (noindex), як сторінки подій.
// Замість id в адресі може стояти коротка адреса власника (`slug`, міграція 20261128120000): UUID у її межі не влазить.
const SLUG = /^[a-z0-9][a-z0-9-]{1,30}[a-z0-9]$/;
const PROFILES = {
  p: { table: "places", select: "id,name,city,address,latitude,longitude,slug,owner_id", rpc: "place_events", arg: "p_place_id", ct: "place", lost: "Заклад не знайдено: посилання неповне або його прибрали." },
  a: { table: "artists", select: "id,name,kind,slug,owner_id", rpc: "artist_events", arg: "p_artist_id", ct: "artist", lost: "Артиста не знайдено: посилання неповне або його прибрали." },
};
const ARTIST_KINDS = { group: "Гурт", company: "Колектив", show: "Шоу", club: "Клуб" };

async function profileRoute(request, env, ctx, match) {
  const url = new URL(request.url);
  const cacheKey = new Request(url.origin + url.pathname.toLowerCase().replace(/\/$/, ""));
  const cached = await caches.default.match(cacheKey);
  if (cached) return cached;
  const response = await profileResponse(match[1], match[2], env);
  if (response.status === 200 || response.status === 404) ctx.waitUntil(caches.default.put(cacheKey, response.clone()));
  return response;
}

export async function profileResponse(kind, key, env, now = new Date()) {
  const spec = PROFILES[kind], policy = CSP.profile(env);
  const name = String(key).toLowerCase();
  const by = UUID.test(name) ? "id" : SLUG.test(name) ? "slug" : null;
  if (!by) return html(notFoundPage(spec.lost), 404, policy);
  const headers = { apikey: env.SUPABASE_KEY, "content-type": "application/json" };
  try {
    const row = await fetch(`${env.SUPABASE_URL}/rest/v1/${spec.table}?${by}=eq.${name}&select=${spec.select}`, { headers });
    if (!row.ok) throw new Error("db");
    const [who] = await row.json();
    if (!who) return html(notFoundPage(spec.lost), 404, policy);
    const owned = UUID.test(who.owner_id ?? "");
    const extra = (rpc, body) => fetch(`${env.SUPABASE_URL}/rest/v1/rpc/${rpc}`, { method: "POST", headers, body: JSON.stringify(body) })
      .then((r) => (r.ok ? r.json() : [])).catch(() => []);
    const [events, services, nights] = await Promise.all([
      fetch(`${env.SUPABASE_URL}/rest/v1/rpc/${spec.rpc}`, { method: "POST", headers, body: JSON.stringify({ [spec.arg]: who.id }) }),
      // Пропозиції й вільні вечори — доповнення: збій лишає сторінку з подіями.
      owned ? extra("page_services", { p_owner: who.owner_id }) : [],
      owned && kind === "p" ? extra("open_nights", { p_place: who.id }) : [],
    ]);
    if (!events.ok) throw new Error("db");
    const list = (x) => (Array.isArray(x) ? x : []);
    return html(profilePage(kind, who, (await events.json()).filter(isLive), now, list(services), list(nights)), 200, policy);
  } catch {
    // Збій бази не кешуємо й не видаємо за «не знайдено».
    return html(notFoundPage("Не вдалося завантажити сторінку. Спробуйте ще раз за хвилину."), 503, policy);
  }
}

export function profilePage(kind, who, cards, now, services = [], nights = []) {
  const { ct } = PROFILES[kind];
  const place = kind === "p";
  const name = String(who.name ?? "");
  const where = !place ? "" : who.address && who.city && who.address.includes(who.city) ? who.address : [who.city, who.address].filter(Boolean).join(", ");
  const count = cards.length ? `${plural(cards.length, EVENTS)} попереду` : "Найближчих подій поки нема";
  const lead = [where, count].filter(Boolean).join(". ");
  // Пошук у застосунку знаходить лише тих, у кого є майбутні події: без подій «знайдіть у пошуку» не радимо.
  const citySlug = place ? Object.keys(CITY_PAGES).find((s) => CITY_PAGES[s][0] === who.city) : null;
  // Найближчий початок — великим квитком нагорі, решта — по днях. Те, що вже йде (виставка, прокат), — під «Сьогодні».
  const next = cards.find((c) => Date.parse(c.starts_at) > +now) ?? null;
  const days = groupBy(cards.filter((c) => c !== next), (c) => dayLabel(new Date(Math.max(Date.parse(c.starts_at), +now)), c.time_zone || "Europe/Kyiv", now, true));
  const url = `https://poriad.app/${kind}/${SLUG.test(who.slug ?? "") ? who.slug : who.id}`;
  return layout({
    title: place ? `${name}: афіша` : `${name}: найближчі події`,
    description: lead,
    image: og(kind === "o" ? "invite" : citySlug),
    url,
    from: ct,
    // Сторінку, яку веде власник і на якій є події, бачать пошуковики; решта — лише за посиланням.
    head: `${who.owner_id && (cards.length || services.length || nights.length) ? `<meta name="robots" content="index, follow">
<link rel="canonical" href="${url}">` : `<meta name="robots" content="noindex, follow">`}
<meta name="apple-itunes-app" content="app-id=6813543772, affiliate-data=ct=${ct}&amp;pt=129478154">`,
    body: `<article class="sheet-box" data-alive><div class="detail">
  <div class="block"><p class="overline">${esc(place ? ["Заклад", who.city].filter(Boolean).join(" · ") : ARTIST_KINDS[who.kind] ?? "Артист")}</p><h1>${esc(name)}</h1>
    <p class="lead">${esc(lead)}.</p></div>
  <div class="actions">
    ${place ? `<a href="https://www.google.com/maps/dir/?api=1&destination=${Number(who.latitude)},${Number(who.longitude)}" rel="noopener"><i>${icon("pin")}</i>Маршрут</a>` : ""}
    <button type="button" data-share><i>${icon("share")}</i>Поділитися</button>
    <a href="${citySlug ? `/afisha/${citySlug}` : "/afisha.html"}"><i>${icon("map")}</i>Афіша${citySlug ? ` ${esc(cityOf(who.city).of)}` : ""}</a>
  </div>
  ${cards.length ? `${next ? nextUp(next, now, !place) : ""}${[...days].map(([day, list]) => `<section class="block"><h2>${esc(day)}</h2><div class="rows">${list.map((c) => cityRow(c, now, !place, true)).join("")}</div></section>`).join("")}`
    : `<div class="empty"><b>Поки без подій</b><span>Щойно з’явиться нова, вона буде тут і в застосунку.</span></div>`}
  ${offersBlock(services)}
  ${nightsBlock(nights)}
  <div class="app-only"><b>Нова дата? <span class="nw">Прийде <em>сповіщення</em></span></b>
    <ul><li>${icon("bell")}${cards.length ? `Знайдіть «${esc(name)}» у пошуку й натисніть «Стежити»: про нову подію прийде сповіщення`
      : "«Стежити» за закладами й артистами: про нову подію прийде сповіщення"}</li><li>${icon("people")}«Шукаю компанію», якщо нема з ким піти</li><li>${icon("map")}Що ще відбувається поряд — на мапі</li></ul>
    <div class="stores">${storeButtons(ct)}</div></div>
</div></article>
<script type="module" src="/js/live.js?v=57"></script>${services.length ? `${orderSheet(name)}
<script type="module" src="/js/order.js?v=57"></script>` : ""}`,
  });
}

/** «Замовити для своїх» (docs/orders.md): пропозиції власника сторінки; без них — нічого. */
export function offersBlock(services) {
  if (!services.length) return "";
  return `<section class="block offers" aria-labelledby="offers-title"><h2 id="offers-title">Замовити для своїх</h2>
    <p class="offers-lead">Приватна подія для вашої компанії, команди чи свята</p>
    <div class="offer-list">${services.map((s) => {
      const people = offerPeople(s.people_min, s.people_max), free = s.price_from != null && Number(s.price_from) === 0;
      // Корінець несе ціну, як квиток; без ціни — «за запитом».
      const stub = s.price_from == null ? `<small>Ціна</small><b class="t">за запитом</b>`
        : free ? `<b class="t">Безкоштовно</b>` : `<small>від</small><b class="t">${Number(s.price_from).toLocaleString("uk-UA")} ₴</b>`;
      return `<article class="ticket offer"><div class="face"><h3>${esc(s.title)}</h3>${people ? `<p class="offer-people">${icon("people")}${esc(people)}</p>` : ""}${s.description ? `<p class="about">${linkify(s.description)}</p>` : ""}
      <button class="btn secondary" type="button" data-order="${esc(s.id)}" data-order-title="${esc(s.title)}">Залишити запит</button></div>
      <div class="stub">${stub}</div></article>`;
    }).join("")}</div></section>`;
}

/** «Сцени» (docs/scenes.md): вільні вечори закладу для організаторів; заявка — у кабінеті, там видно й історію. */
export function nightsBlock(nights) {
  if (!nights.length) return "";
  return `<section class="block offers nights" aria-labelledby="nights-title"><h2 id="nights-title">Провести тут свою подію</h2>
    <p class="offers-lead">Вільні вечори для квізів, лекцій, концертів і зустрічей. Заявку подаєте з кабінету організатора.</p>
    <div class="offer-list">${nightGroups(nights).map((list) => {
      const n = list[0], people = offerPeople(null, n.capacity), t = nightStub(n);
      return `<article class="ticket offer"><div class="face"><h3>${esc(nightTime(n))}</h3>${people ? `<p class="offer-people">${icon("people")}${esc(people)}</p>` : ""}${n.note ? `<p class="about">${linkify(n.note)}</p>` : ""}
      <p class="night-days">${list.map((d) => `<a class="btn secondary small" href="/kabinet#/scenes/${esc(d.id)}">${esc(nightDay(d.day))}</a>`).join("")}</p></div>
      <div class="stub">${t.label ? `<small>${esc(t.label)}</small>` : ""}<b class="t">${esc(t.value)}</b></div></article>`;
    }).join("")}</div></section>`;
}

/** Аркуш запиту: однаковий для всіх і кешується зі сторінкою; вхід, поля й відповідь веде site/js/order.js. */
function orderSheet(name) {
  return `<dialog class="install join-sheet order-sheet" aria-labelledby="order-head" data-order-sheet data-organizer-name="${esc(name)}">
<div class="install-box">
  <button class="round" type="button" data-close aria-label="Закрити">${icon("close")}</button>
  <section data-step="form">
    <h2 id="order-head" data-head>Запит</h2>
    <form data-form="order" novalidate>
      <div class="order-two"><label class="field"><span>Коли</span><input type="date" name="date"></label>
        <label class="field"><span>Скільки людей</span><input type="number" name="people" inputmode="numeric" min="1" max="1000"></label></div>
      <label class="field"><span>Що хочете</span><textarea name="message" rows="4" maxlength="1000" required placeholder="Привід, місце, побажання"></textarea></label>
      <label class="field"><span>Телефон, якщо зручніше</span><input type="tel" name="phone" autocomplete="tel" maxlength="32"></label>
      <p class="error" data-error role="alert"></p>
      <button class="btn primary" type="submit">Надіслати запит</button>
    </form>
    <p class="fine">Організатор побачить ваше ім’я, пошту й те, що ви напишете. Відповідь прийде на пошту.</p>
  </section>
  <section data-step="email" hidden>
    <h2>Куди відповісти</h2>
    <p class="lead">Увійдіть кодом з пошти — на неї організатор і відповість.</p>
    <form data-form="email"><label class="field"><span>Ваша пошта</span><input type="email" name="email" autocomplete="email" required></label>
      <p class="error" data-error role="alert"></p>
      <button class="btn primary" type="submit">Надіслати код</button></form>
    <p class="fine">Продовжуючи, ви підтверджуєте, що вам уже є 18, і погоджуєтесь з <a href="/terms.html">Умовами користування</a> та <a href="/privacy.html">Політикою конфіденційності</a>.</p>
  </section>
  <section data-step="code" hidden>
    <h2>Код з листа</h2>
    <p class="lead">Надіслали на <b data-email></b>.</p>
    <form data-form="code"><label class="field"><span>Код з листа</span><input name="code" inputmode="numeric" autocomplete="one-time-code" pattern="[0-9]{6,8}" maxlength="8" required></label>
      <p class="error" data-error role="alert"></p>
      <button class="btn primary" type="submit">Підтвердити й надіслати</button></form>
    <p class="links"><button class="link" type="button" data-back>Інша пошта</button></p>
  </section>
  <section data-step="sent" hidden>
    <h2 data-sent-head>Запит надіслано</h2>
    <p class="lead" data-sent-text></p>
    <button class="btn" type="button" data-close>Готово</button>
  </section>
</div></dialog>`;
}

/**
 * Жива стіна за посиланням (docs/walls.md): чия, де й до котрої. Самих слів сторінка не показує: їх читають на місці,
 * через камеру. Кеш — лише в браузері: вигляд залежить від пристрою (Android і комп'ютер стін не вміють).
 */
async function wallRoute(request, env, _ctx, match) {
  return wallResponse(match[1], env, /iPhone/.test(request.headers.get("user-agent") ?? ""));
}

const WALL_GONE = "Цього напису вже немає. Стіни живуть добу, а потім знову просто стіни.";

export async function wallResponse(id, env, iphone, now = new Date()) {
  if (!UUID.test(id)) return html(notFoundPage(WALL_GONE, true), 404);
  let answer;
  try {
    answer = await fetch(`${env.SUPABASE_URL}/rest/v1/rpc/wall_mark`, {
      method: "POST", headers: { apikey: env.SUPABASE_KEY, "content-type": "application/json" }, body: JSON.stringify({ p_id: id }),
    });
    const body = await answer.json();
    if (answer.ok && body?.id) return html(wallPage(body, env, iphone, now), 200, undefined, true);
    // База каже WALL_GONE з кодом P0001 (HTTP 400): усе інше — збій, а не «напису нема».
    if (body?.message === "WALL_GONE") return html(notFoundPage(WALL_GONE, true), 404);
  } catch { /* нижче */ }
  return html(notFoundPage("Не вдалося відкрити стіну. Спробуйте ще раз за хвилину."), 503);
}

export function wallPage(w, env, iphone, now) {
  const link = `https://poriad.app/w/${w.id}`, gift = w.kind === "drop", who = w.author_name || "Хтось";
  const hours = Math.max(1, Math.ceil((new Date(w.expires_at) - now) / 36e5));
  const until = `${new Intl.DateTimeFormat("uk", { day: "numeric", month: "long", timeZone: "Europe/Kyiv" }).format(new Date(w.expires_at))}, ${timeOf(new Date(w.expires_at), "Europe/Kyiv")}`;
  const photo = `${env.SUPABASE_URL}/storage/v1/object/public/wall-files/${w.photo_path}`;
  const title = gift ? `${w.detail} — за цією стіною` : `${who} лишає вам напис на стіні`;
  const facts = [["Зникне", until], ["Лишилося", gift ? String(Number(w.left) || 0) : `${hours} год`]];
  const route = `https://maps.apple.com/?ll=${Number(w.latitude)},${Number(w.longitude)}&amp;q=${encodeURIComponent("Жива стіна")}`;
  return layout({
    title, description: `Прочитати можна лише на місці, через камеру. До ${until}.`, image: photo, url: link, from: "wall",
    // Смарт-банер у Safari відкриває застосунок або App Store.
    head: `<meta name="robots" content="noindex">
<meta name="apple-itunes-app" content="app-id=6813543772, affiliate-data=ct=wall&amp;pt=129478154, app-argument=${link}">`,
    body: `<article class="sheet-box">
  <header class="cover-big ticket v cat-art"><div class="art"><img class="fill" src="${esc(photo)}" alt=""><img src="${esc(photo)}" alt="Ця стіна"></div>
    ${gift ? `<p class="quiet"><b>${esc(who)}</b> ховає за цією стіною</p><h1>${esc(w.detail)}</h1>` : `<p class="quiet">Напис на цій стіні лишає</p><h1>${esc(who)}</h1>`}
    <div class="facts">${facts.map(([label, value]) => `<div><span class="overline">${label}</span><b>${esc(value)}</b></div>`).join("")}</div>
    <p class="stub"><span class="kind">${icon("pin")}Жива стіна</span><small>${gift ? "Подарунок" : "Від людей"}</small></p>
  </header>
  <div class="hold">
    ${iphone ? `<a class="btn primary" href="poriad://wall/${w.id}">Відкрити в застосунку</a>` : `<p class="notice calm">Живі стіни працюють на iPhone з iOS 18. Відкрийте це посилання там.</p>`}
    <a class="btn ${iphone ? "secondary" : "primary"}" href="${route}" rel="noopener">${icon("pin")}Маршрут до стіни</a>
  </div>
  <div class="detail">
    <div class="block"><h2>${gift ? "Як забрати" : "Як прочитати"}</h2><p class="description">Станьте перед цією стіною й наведіть на неї камеру в застосунку «Поряд». ${gift ? "Постукайте, і цегла розступиться." : "Літери висунуться прямо з цегли."}</p></div>
    <div class="app-only"><b>Ще нема «Поряд»?</b>
      <ul><li>${icon("external")}Завантажте застосунок і відкрийте це посилання ще раз</li></ul>
      <div class="stores"><a class="store" href="${appStoreUrl("wall")}">${icon("apple")}<span><small>Завантажити в</small>App Store</span></a></div></div>
  </div>
</article>`,
  });
}

/** Сповіщення у форматі пушу застосунку (як «Застосунок пише першим» на головній); текст екрануємо тут. */
const push = (genre, tag, title, text) => `<li class="g-${genre}"><img src="/icon.png" alt="" width="36" height="36"><p><small><i>${esc(tag)}</i>Поряд</small><b>${esc(title)}</b><span>${esc(text)}</span></p></li>`;

function storeButtons(ct = "event") {
  const play = playUrl(ct);
  return `<a class="store" href="${appStoreUrl(ct)}">${icon("apple")}<span><small>Завантажити в</small>App Store</span></a>
    ${play ? `<a class="store play" href="${play}">${icon("play")}<span><small>Завантажити з</small>Google Play</span></a>` : ""}`;
}

const icon = (name, cls = "ico") => `<svg class="${cls}" aria-hidden="true"><use href="/img/icons.svg#i-${name}"/></svg>`;

// Google показує близько 60 знаків заголовка, а назву сайту пише й сам: до довгого заголовка «— Поряд» не додаємо.
const pageTitle = (title) => (title.length > 52 ? title : `${title} — Поряд`);

// Картки-прев'ю посилань (tools/store_creative.mjs og): загальна, міст і «Вас запрошують» для подій від людей без фото.
const og = (name) => "https://poriad.app/img/og" + (name ? `-${name}` : "") + ".png?v=57";

function layout({ title, description, image, url, head, body, from = "event", week = false, seo = null, afisha = "/afisha.html" }) {
  return `<!doctype html>
<html lang="uk">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<title>${esc(pageTitle(seo?.title ?? title))}</title>
<meta name="description" content="${esc(seo?.description ?? description)}">
<meta property="og:type" content="website">
<meta property="og:site_name" content="Поряд">
<meta property="og:title" content="${esc(title)}">
<meta property="og:description" content="${esc(description)}">
<meta property="og:image" content="${esc(image)}">${image.startsWith("https://poriad.app/img/og") ? `
<meta property="og:image:width" content="1200">
<meta property="og:image:height" content="630">` : ""}
<meta property="og:url" content="${esc(url)}">
<meta name="twitter:card" content="summary_large_image">
<meta name="theme-color" content="#F3EEE4" media="(prefers-color-scheme: light)">
<meta name="theme-color" content="#14110D" media="(prefers-color-scheme: dark)">
${head}
<link rel="preload" href="/fonts/sofia-sans-condensed-800.woff2" as="font" type="font/woff2" crossorigin>
<link rel="stylesheet" href="/tokens.css?v=57">
<link rel="stylesheet" href="/web.css?v=57">${week ? '\n<link rel="stylesheet" href="/home.css?v=57">' : ""}
<link rel="icon" href="/icon.png">
</head>
<body class="${week ? "week-page city-page" : "event-page"}">
<header class="bar"><a class="brand" href="/"><img src="/icon.png" alt="">Поряд</a>
  <nav aria-label="Розділи"><a href="${afisha}">Афіша</a><a href="/organizatoram">Організаторам</a></nav>
  <a class="get" href="/app?from=${from}">Завантажити</a></header>
<main${week ? "" : ' class="event-shell"'}>${body}</main>
<footer class="tear"><div class="wrap">
  <div class="top"><p>Поряд&nbsp;— афіша міста й зустрічі від людей. Питання, скарги й запити правовласників пишіть на пошту, відповідаємо протягом 24 годин.</p><a href="#">Нагору ↑</a></div>
  <a class="mail" href="mailto:hello@poriad.app">hello@poriad.app</a>
  <div class="meta"><nav aria-label="Документи"><a href="/afisha.html">Афіша</a><a href="/organizatoram">Організаторам</a><a href="/privacy.html">Конфіденційність</a><a href="/terms.html">Умови</a></nav>
    <span>${Object.entries(CITY_PAGES).map(([s, [n]]) => `<a href="/afisha/${s}">${n}</a>`).join(" · ")}</span></div>
</div></footer>
<script>
document.querySelector("[data-share]")?.addEventListener("click", async () => {
  const url = location.origin + location.pathname;
  const data = { title: document.querySelector("h1")?.textContent || document.title, url };
  if (navigator.share) { try { await navigator.share(data); } catch {} return; }
  try { await navigator.clipboard.writeText(url); alert("Посилання скопійовано"); } catch { prompt("Посилання на подію", url); }
});
</script>
</body>
</html>`;
}

function appleAssociation() {
  return { applinks: { details: [{ appIDs: [IOS_APP_ID], components: [{ "/": "/e/*" }, { "/": "/w/*" }] }] } };
}

function androidAssociation() {
  return [{
    relation: ["delegate_permission/common.handle_all_urls"],
    target: { namespace: "android_app", package_name: "app.poriad.android", sha256_cert_fingerprints: ANDROID_CERT_FINGERPRINTS },
  }];
}

function html(body, status, policy = csp(BASE), personal = false) {
  // 404 — на хвилину: випадкові /e/<uuid> інакше щоразу ходили б у базу. 503 не кешуємо: збій бази мине.
  // Сторінка запрошення — лише браузеру того, хто відкрив: проміжні кеші її не тримають.
  const cache = personal ? `private, max-age=${CACHE_SECONDS}` : status === 200 ? `public, max-age=${CACHE_SECONDS}`
    : status === 404 ? "public, max-age=60" : "no-store";
  return new Response(body, {
    status,
    headers: { "content-type": "text/html; charset=utf-8", "cache-control": cache, ...securityHeaders(policy) },
  });
}

function json(body) {
  return new Response(JSON.stringify(body), {
    headers: { "content-type": "application/json", "cache-control": "public, max-age=3600", ...securityHeaders(csp(BASE)) },
  });
}
