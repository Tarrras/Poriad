// Сторінки закладу й артиста (/p/{id}, /a/{id}): node worker/profile.test.mjs. Рядок і події — з бази воркера,
// скасоване не показуємо, сторінка лише за посиланням.
import assert from "node:assert/strict";
import worker, { profileResponse } from "./index.mjs";
import { env, ctx } from "./fixtures.mjs";

const now = new Date("2026-10-30T09:00:00Z"); // пт, 12:00 у Києві
const id = "b2000000-0000-4000-8000-000000000001";
const card = (n, extra) => ({ id: `d5000000-0000-4000-8000-00000000000${n}`, title: `Вечір ${n}`, category: "music", starts_at: `2026-10-3${n}T17:00:00Z`,
  time_zone: "Europe/Kyiv", city: "Київ", address: "Хрещатик, 22", place_name: "Кафе <b>", origin: "community", is_free: true, ...extra });
const cards = [card(0, { starts_at: "2026-10-01T07:00:00Z", ends_at: "2026-11-20T17:00:00Z", title: "Виставка" }), card(1), card(2, { status: "cancelled" })];
const calls = [];
let row = [{ id, name: "Кафе <b>", city: "Київ", address: "Хрещатик, 22", latitude: 50.45, longitude: 30.52 }];
let services = []; // page_services; null — база відповіла помилкою
let nights = []; // open_nights; null — помилка
globalThis.fetch = async (url, init) => {
  calls.push([url, init.body]);
  if (url.includes("/rpc/page_services")) return new Response(JSON.stringify(services ?? {}), { status: services ? 200 : 500 });
  if (url.includes("/rpc/open_nights")) return new Response(JSON.stringify(nights ?? {}), { status: nights ? 200 : 500 });
  return new Response(JSON.stringify(url.includes("/rpc/") ? cards : row), { status: 200 });
};

const page = await profileResponse("p", id, env, now);
const html = await page.text();
assert.equal(page.status, 200);
assert.deepEqual(calls.map(([url]) => url.replace(env.SUPABASE_URL, "")),
  [`/rest/v1/places?id=eq.${id}&select=id,name,city,address,latitude,longitude,slug,owner_id,place_card`, "/rest/v1/rpc/place_events"]);
assert.ok(html.includes(`property="og:url" content="https://poriad.app/p/${id}"`), "без короткої адреси — id");
assert.equal(calls[1][1], JSON.stringify({ p_place_id: id }));
assert.ok(html.includes("<h1>Кафе &lt;b&gt;</h1>") && html.includes("Заклад · Київ") && !html.includes("<b>\""), "назва екранована");
assert.ok(html.includes("Київ, Хрещатик, 22. 2 події попереду."), "скасоване не рахуємо");
assert.ok(html.includes("<h2>Сьогодні</h2>") && html.includes("Виставка"), "те, що триває, — під «Сьогодні»");
const hero = html.match(/<a class="next-up[^]*?<\/a>/)?.[0] ?? "";
assert.ok(hero.includes("Вечір 1") && hero.includes('data-until="2026-10-31T17:00:00Z"') && html.includes('src="/js/live.js'), "найближчий початок — великим квитком з відліком");
assert.ok(html.includes("20:00 · Музика · Безкоштовно") || html.includes("19:00 · Музика · Безкоштовно"), "у рядку закладу назву закладу не повторюємо");
assert.ok(html.includes('content="noindex, follow"') && html.includes("ct=place&") && html.includes('href="/app?from=place"'));
row = [{ ...row[0], owner_id: "c1000000-0000-4000-8000-000000000001" }];
const owned = await (await profileResponse("p", id, env, now)).text();
assert.ok(owned.includes('content="index, follow"') && owned.includes(`rel="canonical" href="https://poriad.app/p/${id}"`), "сторінку власника з подіями — пошуковикам");

// «Замовити» (docs/orders.md): пропозиції власника — блок, аркуш запиту й скрипт; без власника про них не питаємо.
const owner = "c1000000-0000-4000-8000-000000000001";
assert.ok(!html.includes("Замовити для своїх") && !html.includes("order.js"), "без пропозицій — ні блоку, ні скрипту");
services = [{ id: "e1000000-0000-4000-8000-000000000001", title: "Квіз <для> команди", people_min: 20, people_max: 60, price_from: 8000, description: "Дві години" },
  { id: "e1000000-0000-4000-8000-000000000002", title: "Свято", people_max: 21, price_from: null }];
calls.length = 0;
const offered = await profileResponse("p", id, env, now);
const offers = await offered.text();
assert.deepEqual(JSON.parse(calls.find(([url]) => url.endsWith("/rpc/page_services"))[1]), { p_owner: owner });
assert.ok(offers.includes("<h2 id=\"offers-title\">Замовити для своїх</h2>") && offers.includes("<h3>Квіз &lt;для&gt; команди</h3>"), "назва екранована");
assert.ok(offers.includes("20–60 людей") && offers.includes("8\u00a0000 ₴") && offers.includes("до 21 людини") && offers.includes("за запитом"));
assert.ok(offers.includes('data-order="e1000000-0000-4000-8000-000000000001"') && offers.includes("data-order-sheet") && offers.includes('src="/js/order.js'));
assert.ok(offered.headers.get("content-security-policy").includes(env.SUPABASE_URL), "форма запиту ходить у Supabase");
services = null;
const failed = await profileResponse("p", id, env, now);
assert.equal(failed.status, 200, "збій пропозицій не валить сторінку");
assert.ok(!(await failed.text()).includes("Замовити для своїх"));
services = [];

// «Сцени» (docs/scenes.md): вільні вечори закладу — однакові однією карткою з датами, заявка в кабінеті.
const night = (n, extra) => ({ id: `f1000000-0000-4000-8000-00000000000${n}`, day: `2026-11-0${n}`, time_from: "19:00", time_to: "23:00",
  capacity: 40, terms: "min_check", price: 250, note: "Зала <й> проєктор", status: "open", ...extra });
nights = [night(3), night(4, { day: "2026-11-10" }), night(5, { time_to: null, terms: "free", price: null, note: null, capacity: null })];
calls.length = 0;
const venue = await (await profileResponse("p", id, env, now)).text();
assert.deepEqual(JSON.parse(calls.find(([url]) => url.endsWith("/rpc/open_nights"))[1]), { p_place: id });
assert.ok(venue.includes('<h2 id="nights-title">Провести тут свою подію</h2>') && venue.includes("Зала &lt;й&gt; проєктор"), "примітка екранована");
assert.equal(venue.match(/class="ticket offer"/g).length, 2, "два однакові вечори — одна картка");
assert.ok(venue.includes('href="/kabinet#/scenes/f1000000-0000-4000-8000-000000000004">вт, 10 листопада</a>') && venue.includes("<small>мін. чек з гостя</small><b class=\"t\">250 ₴</b>"));
assert.ok(venue.includes("<h3>з 19:00</h3>") && venue.includes("<b class=\"t\">Безкоштовно</b>") && venue.includes("до 40 людей"));
assert.ok(!venue.includes("order.js"), "вечори без пропозицій — без скрипту запиту");
nights = null;
const nightsFailed = await profileResponse("p", id, env, now);
assert.ok(nightsFailed.status === 200 && !(await nightsFailed.text()).includes("Провести тут"), "збій вечорів не валить сторінку");
nights = [];
calls.length = 0;
await profileResponse("a", id, env, now);
assert.ok(!calls.some(([url]) => url.includes("open_nights")), "в артиста вечорів не питаємо");
calls.length = 0;
row = [{ ...row[0], owner_id: "not-a-uuid" }];
await profileResponse("p", id, env, now);
assert.ok(!calls.some(([url]) => url.includes("page_services")), "власник не uuid — у базу не ходимо");

row = [{ ...row[0], owner_id: undefined }];
assert.ok(html.includes('href="/afisha/kyiv"') && html.includes("destination=50.45,30.52") && html.includes("data-share"));

// «Місця»: картка закладу — сторінка для пошуковиків навіть без подій і власника.
const spot = { genre: "sport", kind: "скеледром <і> падл", about: "Спробувати <трасу>.\n\nЄ зал.", now: "До <31> грудня виставка.", price: "350 грн", hours: null, link: "https://www.instagram.com/x/?a=1&b=2", phone: "+380671234567", checked_at: "2026-10-26" };
const events = cards.splice(0);
row = [{ id, name: "Dynamica", city: "Одеса", address: "Дача, 1", latitude: 46.4, longitude: 30.7, place_card: spot }];
const spotted = await (await profileResponse("p", id, env, now)).text();
assert.ok(spotted.includes("<title>Dynamica: скеледром &lt;і&gt; падл, Одеса") && spotted.includes("Спробувати &lt;трасу&gt;.</p><p class=\"lead\">Є зал.</p><h2>Зараз тут</h2><p class=\"lead\">До &lt;31&gt; грудня"), "вид і опис екрановані");
assert.ok(spotted.includes('content="index, follow"') && spotted.includes(`rel="canonical" href="https://poriad.app/p/${id}"`));
assert.ok(spotted.includes('href="https://www.instagram.com/x/?a=1&amp;b=2"') && spotted.includes("Instagram закладу") && spotted.includes('href="tel:+380671234567">+380 67 123 45 67<'));
assert.ok(spotted.includes("Дані за 26 жовтня.") && spotted.includes(`href="/kabinet?from=place#/account/${id}"`));
assert.ok(!spotted.includes("Поки без подій") && !spotted.includes("Найближчих подій поки нема"));
row = [{ ...row[0], owner_id: owner, place_card: { ...spot, link: "javascript:alert(1)", price: null, checked_at: "?" } }];
const odd = await (await profileResponse("p", id, env, now)).text();
assert.ok(!odd.includes("javascript:") && !odd.includes("Заберіть сторінку") && !odd.includes("Дані за") && odd.includes("Ціну уточніть у закладі"), "у власника забирати нічого, чужу схему не показуємо");
row = [{ ...row[0], owner_id: null, place_card: null }];
const plain = await (await profileResponse("p", id, env, now)).text();
assert.ok(plain.includes("Поки без подій") && plain.includes('content="noindex, follow"') && !plain.includes("Про місце"), "без картки — як було");
cards.push(...events);

row = [{ id, name: "Гурт Тест", kind: "group" }];
calls.length = 0;
const artist = await (await profileResponse("a", id, env, now)).text();
assert.equal(calls[1][1], JSON.stringify({ p_artist_id: id }));
row = [{ id, name: "Мафія Тест", kind: "club" }];
assert.ok((await (await profileResponse("a", id, env, now)).text()).includes('<p class="overline">Клуб</p>'), "клуб без закладу — сторінка /a/");
assert.ok(artist.includes('<p class="overline">Гурт</p>') && artist.includes("· Кафе &lt;b&gt; ·") && !artist.includes("Маршрут"), "в артиста рядок каже, де");

// Коротка адреса: рядок шукаємо за slug, події — за його id; адреса сторінки — коротка.
row = [{ id, name: "Гурт Тест", kind: "group", slug: "hurt-test" }];
calls.length = 0;
const short = await (await profileResponse("a", "Hurt-Test", env, now)).text();
assert.equal(calls[0][0], `${env.SUPABASE_URL}/rest/v1/artists?slug=eq.hurt-test&select=id,name,kind,slug,owner_id`);
assert.equal(calls[1][1], JSON.stringify({ p_artist_id: id }));
assert.ok(short.includes('property="og:url" content="https://poriad.app/a/hurt-test"'));

row = [];
assert.equal((await profileResponse("p", id, env, now)).status, 404);
assert.equal((await profileResponse("p", "nema-takoho", env, now)).status, 404);
for (const junk of ["x", "ab", "-abc", "abc-", "a_b", "кафе", "a".repeat(33), "a&select=*", `${id}x`]) {
  calls.length = 0;
  assert.equal((await profileResponse("a", junk, env, now)).status, 404, junk);
  assert.equal(calls.length, 0, `«${junk}» — у базу не ходимо`);
}

const puts = [];
globalThis.caches = { default: { match: async () => undefined, put: async (key) => { puts.push(key.url); } } };
const go = (path, init) => worker.fetch(new Request(`https://poriad.app${path}`, init), env, ctx);
row = [{ id, name: "Гурт Тест", kind: null }];
assert.equal((await go(`/a/${id.toUpperCase()}/`)).status, 200);
assert.equal((await go("/a/Hurt-Test")).status, 200);
assert.deepEqual(puts, [`https://poriad.app/a/${id}`, "https://poriad.app/a/hurt-test"], "кеш — за шляхом у нижньому регістрі, без риски");
assert.equal((await go(`/p/${id}`, { method: "POST" })).status, 405);
globalThis.fetch = async () => new Response("{}", { status: 500 });
const down = await go(`/p/${id}`);
assert.equal(down.status, 503);
assert.equal(down.headers.get("cache-control"), "no-store");
console.log("profile ok");
