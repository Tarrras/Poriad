// Сторінки міст (/afisha/{місто}[/{розділ}]): node worker/cities.test.mjs. Лише афіша, лише те, що попереду, готовий
// HTML з розміткою.
import assert from "node:assert/strict";
import worker, { cityResponse, cityPage, eventPage, sitemap, venueResponse } from "./index.mjs";
import { VENUES, VENUE_OF } from "./venues.mjs";
import { holidayEnd } from "../site/js/poriad.js";
import { base, now, env, ctx } from "./fixtures.mjs";

const cityNow = new Date("2026-10-30T09:00:00Z"); // пт, 12:00 у Києві
const cityIds = ["d4000000-0000-4000-8000-000000000001", "d4000000-0000-4000-8000-000000000002", "d4000000-0000-4000-8000-000000000003",
  "d4000000-0000-4000-8000-000000000004", "d4000000-0000-4000-8000-000000000005"];
const entry = (id, category, startsAt, title, origin = "import") => [id, 50.45, 30.52, category, startsAt, "Europe/Kyiv", title, origin, "Concert.ua", null, 0];
const cityIndex = [
  entry(cityIds[0], "music", "2026-10-30T07:00:00Z", "Ранок, що вже почався"),
  entry(cityIds[1], "comedy", "2026-10-30T16:00:00Z", "СТЕНДАП \"ВЕЧІР\""),
  entry(cityIds[2], "games", "2026-10-30T17:00:00Z", "Настолки від людей", "community"),
  entry(cityIds[3], "music", "2026-10-31T17:00:00Z", "Концерт </script><b>"),
  entry(cityIds[4], "art", "2026-11-01T15:00:00Z", "Вистава"),
];
const cityCards = Object.fromEntries(cityIndex.map(([id, , , category, starts_at, , title, origin]) => [id,
  { id, title, category, starts_at, time_zone: "Europe/Kyiv", city: "Київ", address: "Хрещатик, 1", place_name: "Палац", price_min: 300, canonical_url: "https://concert.ua/x", image_url: "https://storage.concert.ua/p.jpg", origin }]));
let discoverBody = null, ownIds = [], spots = [];
const urls = [];
globalThis.fetch = async (url, init) => {
  urls.push(url);
  if (url.endsWith("/discover_events")) { discoverBody = JSON.parse(init.body); return new Response(JSON.stringify({ index: cityIndex, cards: [] }), { status: 200 }); }
  if (url.endsWith("/indexed_event_ids")) return new Response(JSON.stringify(ownIds), { status: 200 });
  if (url.endsWith("/event_cards_by_ids")) return new Response(JSON.stringify(JSON.parse(init.body).p_ids.map((id) => cityCards[id])), { status: 200 });
  if (url.endsWith("/place_cards")) return new Response(JSON.stringify(spots), { status: spots ? 200 : 500 });
  return new Response("{}", { status: 404 });
};
const week = await cityResponse("kyiv", "", env, cityNow);
const weekHtml = await week.text();
assert.equal(week.status, 200);
assert.ok(urls.length === 4 && urls.every((url) => url.startsWith(`${env.SUPABASE_URL}/rest/v1/rpc/`)), "база — з env воркера (dev чи prod), а не prod із poriad.js");
assert.ok(weekHtml.includes("<h1>Афіша <em>Києва</em></h1>") && weekHtml.includes("<title>Афіша Києва: події й заходи на тиждень — Поряд</title>"));
const description = weekHtml.match(/<meta name="description" content="([^"]*)"/)[1];
assert.ok(description.startsWith("3 події в Києві на найближчий тиждень") && description.endsWith("оновлюємо щодня.") && description.length <= 160, description);
assert.ok(weekHtml.includes('rel="canonical" href="https://poriad.app/afisha/kyiv"'));
assert.ok(weekHtml.includes('name="robots" content="index, follow"'), "три події — сторінку індексуємо");
assert.ok(!weekHtml.includes("Настолки від людей"), "зустрічі людей — лише за посиланням");
ownIds = [cityIds[2]];
const withOwn = await (await cityResponse("kyiv", "", env, cityNow)).text();
ownIds = [];
assert.ok(withOwn.includes("Настолки від людей") && withOwn.includes(`href="/e/${cityIds[2]}"`), "подія з кабінету (indexed_event_ids) — поруч з афішею");
assert.ok(!weekHtml.includes("Ранок, що вже почався"), "те, що почалось, — ні");
assert.ok(weekHtml.includes("Стендап «Вечір»") && /<b>18:00<\/b><small>стендап<\/small>.*?<span>Палац<\/span><em>від 300 ₴<\/em>/.test(weekHtml), "назва й час — як у застосунку, у поясі події");
assert.ok(weekHtml.includes(`href="/e/${cityIds[1]}" rel="nofollow"`), "рядок веде на сторінку події; афіша продавців у нас noindex, обхід на неї не тратимо");
assert.ok(withOwn.includes(`href="/e/${cityIds[2]}"><`), "подія з кабінету — у пошуку, за нею йти можна");
const ld = JSON.parse(weekHtml.match(/<script type="application\/ld\+json">([\s\S]*?)<\/script>/)[1]);
const [items, crumbs] = ld["@graph"];
assert.equal(items.itemListElement.length, 3);
assert.deepEqual(crumbs.itemListElement.map((c) => c.item), ["https://poriad.app/", "https://poriad.app/afisha/kyiv"]);
assert.equal(items.itemListElement[0].item.offers.price, 300);
assert.ok(!items.itemListElement.some(({ item }) => "image" in item), "постер продавця в розмітку для Google не віддаємо");
assert.ok(!weekHtml.includes("</script><b>"), "назва в розмітці не закриває скрипт");
assert.equal(discoverBody.p_cards, 0, "індекс без карток: картки — лише для показаних");

// «Місця»: лише на головній міста; порожньо чи збій — без блоку.
assert.ok(!weekHtml.includes("Куди прийти без події"));
spots = [{ id: cityIds[0], name: "Скеля <1>", kind: "скеледром" }, { id: "../x", name: "Чуже", kind: "?" }];
const withSpots = await (await cityResponse("kyiv", "", env, cityNow)).text();
assert.ok(withSpots.includes("<h2>Куди прийти без події</h2>") && withSpots.includes(`<a href="/p/${cityIds[0]}">Скеля &lt;1&gt; <small>скеледром</small></a>`) && !withSpots.includes("Чуже"));
urls.length = 0;
assert.ok(!(await (await cityResponse("kyiv", "sohodni", env, cityNow)).text()).includes("Куди прийти без події") && !urls.some((url) => url.endsWith("/place_cards")));
spots = null;
const noSpots = await cityResponse("kyiv", "", env, cityNow);
assert.ok(noSpots.status === 200 && !(await noSpots.text()).includes("Куди прийти без події"), "збій місць не валить афішу");
spots = [];

const today = await (await cityResponse("kyiv", "sohodni", env, cityNow)).text();
assert.ok(today.includes("<h1>Куди піти в\u00a0Києві <em>сьогодні</em></h1>") && today.includes("<h2>Сьогодні, 30 жовтня</h2>") && today.includes("Стендап «Вечір»") && !today.includes("Вистава"));
assert.ok(today.includes('content="noindex, follow"'), "тонку сторінку пошуковику не пропонуємо");
const weekend = await (await cityResponse("kyiv", "vykhidni", env, cityNow)).text();
assert.ok(weekend.includes("Концерт &lt;/script&gt;&lt;b&gt;") && weekend.includes("Вистава") && !weekend.includes("Стендап «Вечір»"), "вихідні — субота й неділя");
await cityResponse("kyiv", "kontserty", env, cityNow);
assert.equal(discoverBody.p_category, "music", "категорію фільтрує сервер");
const standup = cityPage("kharkiv", "standup", [], 0, cityNow);
assert.ok(standup.includes("<title>Стендап у Харкові: афіша на жовтень–листопад 2026 — Поряд</title>"), "місяці вікна з роком у заголовку");
assert.ok(cityPage("odesa", "standup", [], 0, new Date("2026-12-23T09:00:00Z")).includes("<title>Стендап в Одесі: афіша на грудень 2026 – січень 2027 — Поряд</title>"));
const theatre = cityPage("kyiv", "teatr", [{ ...cityCards[cityIds[1]], place_name: "Театр Франка" }, { ...cityCards[cityIds[1]], place_name: "Театр Франка" }, cityCards[cityIds[1]]], 3, cityNow);
assert.ok(theatre.includes("<title>Театри Києва: афіша вистав на жовтень–листопад 2026 — Поряд</title>")
  && /name="description" content="[^"]*на найближчий місяць\. Театр Франка, Палац\./.test(theatre), "у театрів в описі — сцени, найчастіша першою");
const lviv = cityPage("lviv", "sohodni", [], 0, cityNow);
assert.ok(lviv.includes("Куди піти у Львові сьогодні") && lviv.includes("Тут поки тихо") && lviv.includes('href="/afisha/lviv">Афіша Львова'));
const quiz = cityPage("kyiv", "kvizy", [], 0, cityNow);
assert.ok(quiz.includes("Квізи й мафія в Києві: ігри на жовтень–листопад 2026") && quiz.includes('href="/afisha/lviv/kvizy">Львів') && quiz.includes('href="/afisha/dnipro">Дніпро'),
  "розділ є не в кожному місті: в інші ведемо на афішу міста");
assert.ok(!cityPage("dnipro", "", [], 0, cityNow).includes("/vechirky") && cityPage("kyiv", "", [], 0, cityNow).includes("/afisha/kyiv/vechirky"));
assert.ok(eventPage(base, now).includes('href="/afisha/kyiv"'), "сторінки подій посилаються на міста");

const puts = [];
globalThis.caches = { default: { match: async () => undefined, put: async (key) => { puts.push(key.url); } } };
const go = (path) => worker.fetch(new Request(`https://poriad.app${path}`), env, ctx);
assert.equal((await go("/afisha/kyiv/")).headers.get("location"), "https://poriad.app/afisha/kyiv");
assert.equal((await go("/afisha/")).headers.get("location"), "https://poriad.app/afisha.html");
assert.equal((await go("/afisha/rome")).status, 404);
assert.equal((await go("/afisha/kyiv/constructor")).status, 404, "розділ — лише з переліку");
assert.equal((await go("/afisha/Kyiv/Sohodni")).status, 200);
assert.deepEqual(puts, ["https://poriad.app/afisha/kyiv/sohodni"], "кеш — за шляхом у нижньому регістрі");
assert.ok(weekHtml.includes("ct=city&") && weekHtml.includes('utm_campaign%3Dcity"') && weekHtml.includes('href="/app?from=city"'), "без мітки — city");
const cachedPage = () => new Response(weekHtml, { status: 200, headers: { "content-type": "text/html; charset=utf-8", "content-length": "1" } });
globalThis.caches.default.match = async () => cachedPage();
const labeled = await (await go("/afisha/lviv/vykhidni?from=mlvmapa")).text();
assert.ok(!labeled.includes("ct=city") && !labeled.includes("%3Dcity") && !labeled.includes("from=city"), "мітка реклами — в усіх кнопках");
assert.equal(labeled.split("ct=mlvmapa&").length - 1, 2, "смуга Safari й кнопка App Store");
assert.ok(labeled.includes('utm_campaign%3Dmlvmapa"') && labeled.includes('href="/app?from=mlvmapa"'));
for (const junk of ["MLV", "a-b", "x".repeat(13), "<b>", ""]) assert.equal(await (await go(`/afisha/lviv?from=${encodeURIComponent(junk)}`)).text(), weekHtml, `мітка «${junk}» не проходить`);
assert.equal(puts.length, 1, "сторінка з кешу в кеш не лягає вдруге");
globalThis.caches.default.match = async () => undefined;
globalThis.fetch = async () => new Response("{}", { status: 500 });
const down = await go("/afisha/lviv");
assert.equal(down.status, 503);
assert.equal(down.headers.get("cache-control"), "no-store");
assert.equal(puts.length, 1, "збій бази в кеш не лягає");

// Місяці: адреса без року веде на найближчий такий місяць, вікно — за київською північчю, і взимку, і влітку.
globalThis.fetch = async (url, init) => {
  urls.push(url);
  if (url.endsWith("/discover_events")) { discoverBody = JSON.parse(init.body); return new Response(JSON.stringify({ index: cityIndex, cards: [] }), { status: 200 }); }
  if (url.endsWith("/indexed_event_ids")) return new Response("[]", { status: 200 });
  return new Response(JSON.stringify(JSON.parse(init.body).p_ids.map((id) => cityCards[id])), { status: 200 });
};
const november = await (await cityResponse("kyiv", "lystopad", env, cityNow)).text();
assert.deepEqual([discoverBody.p_from, discoverBody.p_to], ["2026-10-31T22:00:00.000Z", "2026-11-30T22:00:00.000Z"]);
assert.ok(november.includes("<title>Афіша Києва на листопад 2026: концерти, вистави, події</title>") && november.includes("Вистава") && !november.includes("Стендап «Вечір»"), "лише події місяця");
await cityResponse("kyiv", "kontserty/kviten", env, cityNow);
assert.deepEqual([discoverBody.p_from, discoverBody.p_to, discoverBody.p_category], ["2027-03-31T21:00:00.000Z", "2027-04-30T21:00:00.000Z", "music"], "минулий квітень — наступного року");
const october = await (await cityResponse("kyiv", "kontserty/zhovten", env, cityNow)).text();
assert.ok(discoverBody.p_from === null && october.includes("<title>Концерти в Києві, жовтень 2026: афіша й ціни — Поряд</title>") && october.includes('<a href="/afisha/kyiv/kontserty">Концерти</a> › Жовтень'), "цей місяць — від зараз");
assert.ok(weekHtml.includes('href="/afisha/kyiv/zhovten">Жовтень') && weekHtml.includes('href="/afisha/kyiv/hruden">Грудень') && !weekHtml.includes("/afisha/kyiv/sichen"), "з міста ведемо на цей місяць і два наступні");
assert.ok(october.includes('href="/afisha/kyiv/kontserty/lystopad">Листопад') && !october.includes('href="/afisha/kyiv/kontserty/zhovten"'));
assert.equal((await go("/afisha/kyiv/standup/lystopad")).status, 404, "місяці — лише в міста й концертів");
assert.equal((await go("/afisha/kyiv/kontserty/lystopad")).status, 200);

// Майданчики: таблиця без дублів, адреси не перетинаються з розділами, «Secret Place» (місце ховають) у ній нема.
const all = Object.values(VENUES).flatMap((list) => Object.entries(list));
const ids = all.flatMap(([, v]) => v.ids);
assert.ok(ids.every((id) => /^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/.test(id)) && new Set(ids).size === ids.length && VENUE_OF.size === ids.length);
assert.ok(all.every(([slug, v]) => /^[a-z]+(-[a-z]+)*$/.test(slug) && v.name && v.address) && !ids.some((id) => id.startsWith("239e0fea")));
const inMap = [...sitemap([], new Date("2026-12-23")).matchAll(/<loc>([^<]+)/g)].map((m) => m[1]);
assert.equal(new Set(inMap).size, inMap.length, "майданчик, розділ і місяць не ділять адресу");
assert.ok(["/afisha/kyiv/teatr-franka", "/afisha/kyiv/liutyi", "/afisha/odesa/kontserty/sichen"].every((p) => inMap.includes(`https://poriad.app${p}`)) && !inMap.some((u) => u.endsWith("/berezen")));

const [franka, ...frankaToo] = VENUES.kyiv["teatr-franka"].ids;
const show = (id, title, starts_at, over = {}) => ({ id, title, starts_at, category: "art", time_zone: "Europe/Kyiv", city: "Київ", place_id: franka, place_name: "Театр ім. Франка", address: "м. Київ", latitude: 50.44, longitude: 30.52, price_min: 200, canonical_url: "https://concert.ua/x", origin: "import", status: "published", ...over });
let shows = [
  show(cityIds[1], "Вистава «Тигролови»", "2026-11-02T16:00:00Z", { price_min: 1200 }), show(cityIds[0], "ТИГРОЛОВИ", "2026-11-02T16:00:00Z"),
  show(cityIds[2], "Тигролови", "2026-12-05T16:00:00Z"), show(cityIds[3], "Репетиція клубу", "2026-11-03T16:00:00Z", { origin: "community" }),
  show(cityIds[4], "Скасована", "2026-11-04T16:00:00Z", { status: "cancelled" })];
globalThis.fetch = async (url, init) => {
  if (url.endsWith("/indexed_event_ids")) return new Response("[]", { status: 200 });
  const place = JSON.parse(init.body).p_place_id;
  if (frankaToo.includes(place)) return new Response("[]", { status: 200 });
  assert.equal(place, franka);
  return new Response(JSON.stringify(shows), { status: 200 });
};
const venue = await (await venueResponse("kyiv", "teatr-franka", env, cityNow)).text();
assert.ok(venue.includes("<title>Театр Франка, Київ: афіша на листопад–грудень 2026 — Поряд</title>") && venue.includes("<h1>Театр Франка: <em>афіша</em></h1>"), venue.match(/<title>.*/)[0]);
assert.ok(venue.includes("<b>2 події</b> попереду") && venue.includes("<h2>Листопад 2026</h2>") && venue.includes("<h2>Грудень 2026</h2>"), "той самий вечір у двох продавців — один рядок, інший день лишається");
assert.ok(!venue.includes("Репетиція клубу") && !venue.includes("Скасована"));
assert.ok(/<b>02\.11<\/b><small>пн, 18:00<\/small>/.test(venue) && venue.includes('content="index, follow"') && venue.includes('rel="canonical" href="https://poriad.app/afisha/kyiv/teatr-franka"'));
assert.ok(venue.includes("destination=50.44,30.52") && venue.includes("площа Івана Франка, 3, Київ") && venue.includes("Це не офіційний сайт закладу"));
const venueLd = JSON.parse(venue.match(/<script type="application\/ld\+json">([\s\S]*?)<\/script>/)[1])["@graph"];
assert.ok(venueLd[0].itemListElement.length === 2 && venueLd[0].itemListElement[0].item.location.name === "Театр Франка", "назва місця — людська, не з бази");
assert.ok(venue.includes('href="/afisha/kyiv/teatr-na-podoli"') && !venue.includes('<li><a href="/afisha/kyiv/teatr-franka"') && weekHtml.includes('<li><a href="/afisha/kyiv/teatr-franka"'), "майданчики міста — посиланнями з кожної його сторінки");
shows = [];
const quiet = await (await venueResponse("kyiv", "teatr-franka", env, cityNow)).text();
assert.ok(quiet.includes('content="noindex, follow"') && quiet.includes("Поки без подій") && quiet.includes("<title>Театр Франка, Київ: афіша — Поряд</title>"));
assert.equal((await go("/afisha/lviv/teatr-franka")).status, 404, "майданчик — лише у своєму місті");
const atFranka = eventPage({ ...base, city: "Київ", place_id: franka }, now);
assert.ok(/<a class="card-row" href="\/afisha\/kyiv\/teatr-franka">.*?уся афіша<\/small>/.test(atFranka) && atFranka.includes('id="card-place-title">Театр Франка</h2>') && !eventPage(base, now).includes("уся афіша"));
// Назва місця в картці — та сама, що в застосунку й шторці афіші (з бази), а не пошукова зі словника майданчиків.
const named = eventPage({ ...base, city: "Київ", place_id: franka, place_name: "Театр імені Івана Франка" }, now);
assert.ok(named.includes('id="card-place-title">Театр імені Івана Франка</h2>') && !named.includes(">Театр Франка<") && named.includes('href="/afisha/kyiv/teatr-franka"'));

// Свята: розділи живуть з 15.11 до 8.01; «Свята» й «Новорічні вистави» — за назвою, «31 грудня» — за вікном.
assert.equal(holidayEnd(new Date("2026-11-14T12:00:00Z")), null);
assert.equal(holidayEnd(new Date("2026-12-18T12:00:00Z")).toISOString(), "2027-01-08T22:00:00.000Z");
assert.equal(holidayEnd(new Date("2027-01-08T21:00:00Z")).toISOString(), "2027-01-08T22:00:00.000Z", "8 січня ще сезон");
assert.equal(holidayEnd(new Date("2027-01-08T22:00:00Z")), null, "з 9 січня за Києвом — ні");
const xmasNow = new Date("2026-12-30T09:00:00Z");
const xmasIndex = [
  entry(cityIds[0], "kids", "2026-12-30T12:00:00Z", "Новорічна вистава «Снігова королева»"),
  entry(cityIds[1], "music", "2026-12-31T19:00:00Z", "Christmas Jazz"),
  entry(cityIds[2], "comedy", "2026-12-31T18:00:00Z", "Стендап у новорічну ніч"),
  entry(cityIds[3], "art", "2027-01-01T15:00:00Z", "Гамлет"),
  entry(cityIds[4], "art", "2027-01-02T15:00:00Z", "Вертеп"),
];
const xmasCards = Object.fromEntries(xmasIndex.map(([id, , , category, starts_at, , title]) => [id, { ...cityCards[id], title, category, starts_at }]));
globalThis.fetch = async (url, init) => {
  if (url.endsWith("/discover_events")) {
    discoverBody = JSON.parse(init.body);
    return new Response(JSON.stringify({ index: xmasIndex.filter(([, , , , startsAt]) => startsAt < discoverBody.p_to), cards: [] }), { status: 200 });
  }
  if (url.endsWith("/indexed_event_ids")) return new Response("[]", { status: 200 });
  return new Response(JSON.stringify(JSON.parse(init.body).p_ids.map((id) => xmasCards[id])), { status: 200 });
};
const holidays = await (await cityResponse("kyiv", "svyata", env, xmasNow)).text();
assert.ok(holidays.includes("<h1>Куди піти на\u00a0Різдво й\u00a0<em>Новий рік</em> у\u00a0Києві</h1>") && holidays.includes("<title>Куди піти на Різдво й Новий рік у Києві 2026–2027 — Поряд</title>"));
assert.ok(holidays.includes("Снігова королева") && holidays.includes("Christmas Jazz") && holidays.includes("Вертеп") && holidays.includes("Стендап у новорічну ніч") && !holidays.includes("Гамлет"), "святкове — за назвою");
assert.equal(discoverBody.p_to, "2027-01-08T22:00:00.000Z", "до кінця сезону");
assert.ok(holidays.includes('href="/afisha/kyiv/novorichni-vystavy"') && holidays.includes('href="/afisha/lviv/svyata">Львів'));
const nye = await (await cityResponse("kyiv", "novyi-rik", env, xmasNow)).text();
assert.ok(nye.includes("<h1>Куди піти на\u00a0<em>Новий рік</em> в\u00a0Києві</h1>") && nye.includes("Christmas Jazz") && nye.includes("Гамлет") && !nye.includes("Снігова королева") && !nye.includes("Вертеп"), "31 грудня й 1 січня — усе");
assert.equal(discoverBody.p_to, "2027-01-01T22:00:00.000Z");
// Штемпель «Свята» — на святкових рядках звичайної афіші міста; у святкових розділах святкове все, і штемпеля нема.
const plainWeek = await (await cityResponse("kyiv", "", env, xmasNow)).text();
assert.equal((plainWeek.match(/<svg class="pm"/g) ?? []).length, 4, "Снігова королева, Christmas Jazz, новорічний стендап, Вертеп; Гамлет — ні");
assert.ok(plainWeek.includes('<symbol id="pm"') && plainWeek.includes("НОВИЙ РІК · РІЗДВО · 2026/27") && !/class="g-[a-z]+ xm"[^>]*>(?:(?!<\/a>)[\s\S])*Гамлет/.test(plainWeek));
assert.ok(plainWeek.includes('<span class="bulb-dot"></span>Свята') && plainWeek.includes('<span class="dot"></span>Новорічні вистави'), "чип сезону з вогником");
assert.ok(!holidays.includes('class="pm"') && !holidays.includes('<symbol id="pm"'), "у розділі «Свята» без штемпелів");
await cityResponse("kyiv", "novorichni-vystavy", env, xmasNow);
assert.equal(discoverBody.p_category, "kids");
const offSeason = new Date("2026-06-01T09:00:00Z");
const calls = discoverBody;
// Адреса свята живе роками, а у видачі Google лишається тижнями після нього: звідти ведемо на живе, 302, без бази.
const movesTo = async (key, now) => { const r = await cityResponse("kyiv", key, env, new Date(now)); return [r.status, r.headers.get("location")]; };
for (const [key, now, to] of [["novyi-rik", "2027-01-01T22:00:00Z", "/svyata"], ["novyi-rik", "2027-01-08T22:00:00Z", ""], ["svyata", "2026-06-01T09:00:00Z", ""],
  ["novorichni-vystavy", "2027-01-08T22:00:00Z", "/dityam"], ["rizdviani-kontserty", "2027-01-08T22:00:00Z", "/kontserty"],
  ["den-zakokhanykh", "2027-02-14T22:00:00Z", ""], ["den-zakokhanykh", "2026-06-01T09:00:00Z", ""]]) {
  assert.deepEqual(await movesTo(key, now), [302, `https://poriad.app/afisha/kyiv${to}`], `${key} ${now}`);
}
assert.equal(discoverBody, calls);
assert.equal((await cityResponse("kyiv", "novyi-rik", env, new Date("2027-01-01T21:59:00Z"))).status, 200, "1 січня до півночі — ще афіша");
assert.ok(!(await (await cityResponse("kyiv", "", env, offSeason)).text()).includes("/afisha/kyiv/svyata"), "поза сезоном святкових чипів нема");
const second = new Date("2027-01-02T09:00:00Z");
const afterNye = await (await cityResponse("kyiv", "", env, second)).text();
assert.ok(!afterNye.includes("/afisha/kyiv/novyi-rik") && afterNye.includes("/afisha/kyiv/svyata") && !sitemap([], second).includes("/novyi-rik<"), "з 2 січня на «31 грудня» не ведемо");

// Свята одного дня: 14 лютого й 8 березня з двома днями перед ними, рік — найближчий; показуємо за 60 днів.
const valentine = await (await cityResponse("kyiv", "den-zakokhanykh", env, second)).text();
assert.deepEqual([discoverBody.p_from, discoverBody.p_to], ["2027-02-11T22:00:00.000Z", "2027-02-14T22:00:00.000Z"]);
assert.ok(valentine.includes("<title>Куди піти на 14 лютого 2027 в Києві: День закоханих — Поряд</title>") && valentine.includes("<em>14 лютого</em>"), valentine.match(/<title>.*|<h1>.*/g).join());
assert.ok(afterNye.includes('href="/afisha/kyiv/den-zakokhanykh">') && sitemap([], second).includes("/afisha/lviv/den-zakokhanykh<") && !sitemap([], second).includes("/vosme-bereznia<"));

// Розділ на день: «вистави київ сьогодні». Чип — на сторінці міста й свого розділу, не на чужих.
const plays = await (await cityResponse("kyiv", "teatr/sohodni", env, second)).text();
assert.deepEqual([discoverBody.p_category, discoverBody.p_to], ["art", "2027-01-05T09:00:00.000Z"]);
assert.ok(plays.includes('<a href="/afisha/kyiv/teatr">Театр</a> › Вистави сьогодні') && plays.includes('href="/afisha/kyiv/teatr/liutyi"'));
assert.ok(afterNye.includes('href="/afisha/kyiv/teatr/sohodni"') && !valentine.includes("/teatr/sohodni"));
const family = await (await cityResponse("kyiv", "dityam/vykhidni", env, second)).text();
assert.ok(family.includes("Куди піти з дітьми в Києві на вихідних") && family.includes('href="/afisha/kyiv/sichen"') && !family.includes("/dityam/sichen"), "у «Дітям» місяців нема");
assert.ok((await (await cityResponse("lviv", "teatr/liutyi", env, second)).text()).includes("<title>Театри Львова: афіша вистав на лютий 2027 — Поряд</title>"));
assert.equal((await worker.fetch(new Request("https://poriad.app/afisha/odesa/rizdviani-kontserty"), env, ctx)).status, 200, "розділ з дефісом");

// Пін (docs/promo-pins-2026-11.md): база ставить закріплену першою в індексі з 15-ю позицією 1, а картки віддає за часом.
// На сторінці закріплена — перша у своєму дні; дні й решта — за часом, без позначки.
const pinIndex = [[...entry(cityIds[4], "art", "2026-10-30T18:00:00Z", "Закріплена вистава"), null, null, null, 1], ...cityIndex.slice(0, 4)];
const pinCards = { ...cityCards, [cityIds[4]]: { ...cityCards[cityIds[4]], title: "Закріплена вистава", starts_at: "2026-10-30T18:00:00Z" } };
globalThis.fetch = async (url, init) => new Response(JSON.stringify(url.endsWith("/discover_events") ? { index: pinIndex, cards: [] }
  : JSON.parse(init.body).p_ids.map((id) => pinCards[id]).sort((a, b) => a.starts_at.localeCompare(b.starts_at))), { status: 200 });
const pinned = await (await cityResponse("kyiv", "", env, cityNow)).text();
const body = pinned.slice(pinned.indexOf("<main")), at = (title) => body.indexOf(title);
assert.ok(at("Закріплена вистава") > 0 && at("Закріплена вистава") < at("Стендап «Вечір»"), "закріплена — перша сьогодні, хоч і пізніша");
assert.ok(at("Стендап «Вечір»") < at("Концерт &lt;/script&gt;"), "наступний день — після, за часом");
assert.ok(!pinned.includes("Реклама"), "без позначки");
console.log("cities ok");
