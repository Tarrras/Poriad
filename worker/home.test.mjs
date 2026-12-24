// Головна з живою афішею й карта сайту: node worker/home.test.mjs
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import worker, { fillPage, sitemap } from "./index.mjs";
import { base, env } from "./fixtures.mjs";
import { holidayEnd } from "../site/js/poriad.js";

const html = readFileSync(new URL("../site/index.html", import.meta.url), "utf8");
const store = new Map();
globalThis.caches = { default: { match: async (r) => store.get(r.url)?.clone(), put: async (r, response) => { store.set(r.url, response.clone()); } } };
const pending = [], ctx = { waitUntil: (p) => pending.push(p) };
let db = 200, own = 200;
const soon = new Date(Date.now() + 864e5).toISOString().slice(0, 10);
const week = ["music", "comedy", "music", "music"].map((genre, i) => [`00000000-0000-4000-8000-00000000000${i}`, 50.45, 30.52 + i / 50, genre, `${soon}T1${6 + i}:00:00Z`, "Europe/Kyiv", `Вечір ${i}`, "import", "", 0, 0]);
globalThis.fetch = async (request) => {
  const url = String(request.url ?? request);
  if (url === "https://poriad.app/") return new Response(html, { headers: { "content-type": "text/html; charset=utf-8", etag: '"x"' } });
  if (url.endsWith("/indexed_event_ids")) return new Response(JSON.stringify([base.id, "<script>"]), { status: own });
  if (url.endsWith("/event_cards_by_ids")) return new Response("[]");
  return new Response(JSON.stringify({ index: week, cards: [] }), { status: db });
};
const get = async (path) => { const r = await worker.fetch(new Request(`https://poriad.app${path}`), env, ctx); const text = await r.text(); await Promise.all(pending); return [r, text]; };

// Кожна мітка сторінки має пару, а ключ без даних лишає запасне.
assert.equal(html.match(/<!--ssr:/g).length, html.match(/<!--\/ssr-->/g).length);
assert.equal(fillPage("<b><!--ssr:a-->ні<!--/ssr--></b><!--ssr:b-->так<!--/ssr-->", { a: "$& 5 ₴", b: "" }), "<b>$& 5 ₴</b>так");

// База впала — сторінка ціла, у кеш не лягла; з CSP і без чужого etag.
db = 500;
let [r, text] = await get("/");
assert.equal(text, html);
assert.ok(r.headers.get("content-security-policy") && !r.headers.get("etag"));
assert.equal(store.has("https://poriad.app/?ssr"), false);

db = 200;
[r, text] = await get("/index.html?utm_source=x");
assert.equal(r.status, 200);
assert.ok(store.has("https://poriad.app/?ssr"), "вдала сторінка — в кеш, один на всі мітки реклами");
assert.ok(!/<!--ssr:head-->/.test(text), "заголовок програми вставлено");
// Перший кадр ішов першому відвідувачу, не чекаючи бази; число в ньому — уже в сторінці з кешу.
[, text] = await get("/");
assert.ok(/data-count>\d/.test(text), "число подій тижня вже в готовій сторінці");
assert.ok(/data-pg>[\s\S]*?\/e\/00000000/.test(text), "програма вечора — посиланнями на сторінки подій");
// Святкові сторінки кожного міста — посиланнями з головної, але лише в сезон.
for (const c of ["kyiv", "lviv", "odesa", "dnipro", "kharkiv"]) assert.equal(text.includes(`<li><a href="/afisha/${c}/novorichni-vystavy">`), !!holidayEnd(new Date()), c);

// Карта сайту: міста, лише справжні id подій; святкові розділи — лише в сезон; неповну не кешуємо.
own = 500;
await get("/sitemap.xml");
assert.equal(store.has("https://poriad.app/sitemap.xml"), false);
own = 200;
[r, text] = await get("/sitemap.xml");
assert.match(r.headers.get("content-type"), /xml/);
assert.ok(text.includes(`<loc>https://poriad.app/e/${base.id}</loc>`) && !text.includes("<script>"));
assert.equal(text.split(`/e/${base.id}<`).length, 2, "подія, спільна для кількох міст, — один раз");
assert.ok(sitemap([], new Date("2026-12-22")).includes("/afisha/kyiv/svyata"));
assert.ok(!sitemap([], new Date("2026-06-01")).includes("/afisha/kyiv/svyata"));
assert.ok(sitemap([], new Date("2026-12-22")).includes("/afisha/lviv/klasyka<") && !sitemap([], new Date("2026-12-22")).includes("/afisha/dnipro/klasyka"));
