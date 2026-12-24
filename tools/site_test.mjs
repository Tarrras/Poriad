// Правила сайту, що мають збігатися із застосунком: node tools/site_test.mjs
import assert from "node:assert/strict";
import { displayTitle, overline, inWhen, fold, soonFirst, tierFirst, otherDays, plural, EVENTS, price, qrPath, icsFile, googleCalendarUrl, SUPABASE, onMap, addressLocked, sourceNote,
  cardWhen, cardUntil, cardText, aboutHtml, street, shownDescription, seatWords, nearWords, eventCard, similar, eveOf } from "../site/js/poriad.js";

// Проєкт Supabase: node-скрипти й poriad.app — prod, локальний сайт, емулятор і LAN — dev (кожен ?host — окремий
// екземпляр модуля).
assert.equal(SUPABASE.url, "https://tzdogzdvctlumsqlqskr.supabase.co");
const dev = ["localhost", "127.0.0.1", "10.0.2.2", "10.1.2.3", "192.168.1.5", "172.16.0.1", "172.31.255.2"];
const prod = ["poriad.app", "localhost.evil.com", "10.0.2.2.evil.com", "172.15.0.1", "172.32.0.1", "192.169.0.1", "11.0.0.1"];
for (const [hostname, ref] of [...dev.map((h) => [h, "ojadoyxeahepycpmjuvf"]), ...prod.map((h) => [h, "tzdogzdvctlumsqlqskr"])]) {
  globalThis.location = { hostname };
  assert.equal((await import(`../site/js/poriad.js?${hostname}`)).SUPABASE.url, `https://${ref}.supabase.co`, hostname);
}
delete globalThis.location;

// Ті самі випадки, що TitleRulesTest (core/domain).
for (const [raw, shown] of [
  ["СТЕНДАП ПЕРЕВІРКА", "Стендап Перевірка"], ["ВЕЧІР У ТЕАТРІ", "Вечір у Театрі"], ["У ТЕАТРІ", "У Театрі"],
  ["КОНЦЕРТ: У ПОШУКАХ РИТМУ", "Концерт: У Пошуках Ритму"], ["DJ SET", "DJ SET"], ["ГУРТ CRAZY TRAIN", "Гурт Crazy Train"],
  ["КІНО 3D ДЛЯ ДІТЕЙ", "Кіно 3D для Дітей"], ["ДІМ", "ДІМ"], ["СТЕНДАП (acoustic)", "СТЕНДАП (acoustic)"],
  ['Шоу "Не проблема"', "Шоу «Не проблема»"], ["Клуб “Бувальщина” у Modi", "Клуб «Бувальщина» у Modi"],
  ['Екран 5" у кіно', 'Екран 5" у кіно'], ["П'ятниця, м'ясо, В'ячеслав", "П’ятниця, м’ясо, В’ячеслав"],
  ["Прем`єра. Мар´яна", "Прем’єра. Мар’яна"], ["Клуб 'Модi'", "Клуб 'Модi'"],
  ['ШОУ "НЕ ПРОБЛЕМА" П\'ЯТНИЦЯ', "Шоу «Не Проблема» П’ятниця"],
]) assert.equal(displayTitle(raw), shown, raw);

// Середа, 8 жовтня 2026, 15:00 у Києві.
const now = new Date("2026-10-08T12:00:00Z");
const tz = "Europe/Kyiv";
const at = (iso) => ({ starts_at: iso, ends_at: null, time_zone: tz });
assert.equal(overline(at("2026-10-08T16:00:00Z"), now), "Сьогодні · 19:00");
assert.equal(overline(at("2026-10-08T21:30:00Z"), now), "Завтра · 00:30", "день — у поясі події, не UTC");
assert.equal(overline(at("2026-10-10T15:00:00Z"), now), "У суботу · 18:00");
assert.match(overline(at("2026-10-23T16:00:00Z"), now), /^пт, 23 жовт\.? · 19:00$/);
assert.equal(overline({ ...at("2026-08-06T09:00:00Z"), ends_at: "2026-10-31T16:00:00Z" }, now), "до 31 жовтня");
assert.equal(overline({ ...at("2026-10-08T11:00:00Z"), ends_at: "2026-10-08T14:00:00Z" }, now), "Триває зараз");

const e = (startsAt, extra = {}) => ({ id: startsAt, startsAt, tz, lat: 50.45, lng: 30.52, title: "Концерт", origin: "import", ...extra });
assert.ok(inWhen(e("2026-10-08T18:00:00Z"), "today", now));
assert.ok(!inWhen(e("2026-10-08T22:00:00Z"), "today", now), "01:00 9 жовтня за Києвом — вже завтра");
assert.ok(inWhen(e("2026-10-09T10:00:00Z"), "tomorrow", now));
assert.ok(inWhen(e("2026-10-10T10:00:00Z"), "weekend", now) && inWhen(e("2026-10-11T20:00:00Z"), "weekend", now));
assert.ok(!inWhen(e("2026-10-12T08:00:00Z"), "weekend", now) && !inWhen(e("2026-10-09T10:00:00Z"), "weekend", now));
assert.ok(inWhen(e("2026-10-11T10:00:00Z"), "weekend", new Date("2026-10-11T08:00:00Z")), "у неділю вихідні — сьогодні");
assert.ok(inWhen(e("2026-10-08T14:00:00Z"), "evening", now), "17:00 за Києвом (14:00 UTC) — уже вечір");
assert.ok(!inWhen(e("2026-10-08T13:59:00Z"), "evening", now) && !inWhen(e("2026-10-08T08:00:00Z"), "evening", now), "16:59 і ранок — ні");
assert.ok(inWhen(e("2026-10-08T20:30:00Z"), "evening", now), "23:30 сьогодні — вечір");
assert.ok(!inWhen(e("2026-10-08T21:30:00Z"), "evening", now) && !inWhen(e("2026-10-09T16:00:00Z"), "evening", now), "00:30 і завтрашній вечір — ні");

// QR: той самий знак poriad.app/app, що друкувався раніше з `npx qrcode` (рівень M), і посилання на подію — версія 4.
assert.equal(qrPath("https://poriad.app/app").path, "M0 0.5h7m1 0h3m3 0h1m1 0h1m1 0h7M0 1.5h1m5 0h1m1 0h3m1 0h1m1 0h1m3 0h1m5 0h1M0 2.5h1m1 0h3m1 0h1m3 0h1m2 0h1m2 0h1m1 0h1m1 0h3m1 0h1M0 3.5h1m1 0h3m1 0h1m1 0h4m1 0h1m1 0h2m1 0h1m1 0h3m1 0h1M0 4.5h1m1 0h3m1 0h1m2 0h1m3 0h4m1 0h1m1 0h3m1 0h1M0 5.5h1m5 0h1m3 0h1m3 0h1m3 0h1m5 0h1M0 6.5h7m1 0h1m1 0h1m1 0h1m1 0h1m1 0h1m1 0h7M8 7.5h5M0 8.5h1m1 0h2m1 0h3m4 0h1m1 0h1m1 0h1m1 0h1m2 0h1m1 0h2M0 9.5h2m2 0h2m2 0h2m1 0h2m3 0h1m2 0h1m3 0h1M0 10.5h1m1 0h1m3 0h1m2 0h1m1 0h2m1 0h1m3 0h1m1 0h1M1 11.5h1m1 0h1m3 0h1m2 0h1m2 0h3m1 0h3m1 0h2M0 12.5h3m1 0h4m5 0h2m2 0h4m1 0h3M2 13.5h1m2 0h1m2 0h1m1 0h2m3 0h1m2 0h3m3 0h1M1 14.5h1m1 0h1m2 0h1m2 0h1m2 0h2m2 0h1m3 0h1m1 0h2M0 15.5h1m3 0h1m2 0h3m2 0h1m2 0h2m2 0h2m3 0h1M2 16.5h1m2 0h7m1 0h1m2 0h9M8 17.5h1m1 0h1m1 0h3m1 0h1m3 0h1m1 0h1m1 0h1M0 18.5h7m1 0h1m1 0h3m3 0h1m1 0h1m1 0h1m1 0h3M0 19.5h1m5 0h1m1 0h1m1 0h1m1 0h1m1 0h3m3 0h1m2 0h2M0 20.5h1m1 0h3m1 0h1m2 0h1m1 0h3m2 0h6m1 0h1M0 21.5h1m1 0h3m1 0h1m1 0h3m1 0h2m3 0h2m1 0h5M0 22.5h1m1 0h3m1 0h1m1 0h1m2 0h3m3 0h2m1 0h1m1 0h2M0 23.5h1m5 0h1m2 0h1m8 0h1m1 0h1m1 0h1M0 24.5h7m1 0h2m2 0h1m1 0h1m2 0h8");
assert.equal(qrPath("https://poriad.app/e/3f2a9c1e-7b4d-4e8a-9c0f-1a2b3c4d5e6f").size, 33);
assert.equal(qrPath("x".repeat(107)), null, "довше за версію 6 — без коду");

// Календар: година від початку, якщо кінця нема (як у застосунку), нагадування за годину, коми екрановано, рядки ≤ 75 байтів.
const gig = { id: "e1", title: "ГУРТ CRAZY TRAIN, ЖИВИЙ ЗВУК: ДОВГА НАЗВА КОНЦЕРТУ ДЛЯ ПЕРЕВІРКИ ЗГОРТАННЯ РЯДКА", starts_at: "2026-10-08T16:00:00Z", ends_at: null, place_name: "Атлас", address: "вул. Січових Стрільців, 37", city: "Київ" };
const ics = icsFile(gig, now);
assert.ok(ics.includes("DTSTART:20261008T160000Z\r\nDTEND:20261008T170000Z\r\n") && ics.includes("TRIGGER:-PT1H"));
assert.ok(ics.replace(/\r\n /g, "").includes("LOCATION:Атлас\\, вул. Січових Стрільців\\, 37\\, Київ"));
assert.ok(ics.split("\r\n").every((line) => new TextEncoder().encode(line).length <= 75));
assert.match(icsFile({ ...gig, place_name: "Центральний будинок художника", address: "вул. Січових Стрільців, 1-5, Центральний Будинок Художника, Київ" }).replace(/\r\n /g, ""),
  /LOCATION:вул. Січових Стрільців\\, 1-5\\, Центральний Будинок Художника\\, Київ\r\n/, "заклад і місто вже в адресі");
assert.match(googleCalendarUrl(gig), /dates=20261008T160000Z%2F20261008T170000Z/);

const folded = fold([
  e("2026-10-09T16:00:00Z", { id: "a" }), e("2026-10-10T16:00:00Z", { id: "b" }), e("2026-10-10T18:00:00Z", { id: "c" }),
  e("2026-10-09T16:00:00Z", { id: "d", title: "Екскурсія «Концерт»" }),
  e("2026-10-09T16:00:00Z", { id: "x", title: "Інше" }),
  e("2026-10-09T16:00:00Z", { id: "r1", origin: "community" }), e("2026-10-10T16:00:00Z", { id: "r2", origin: "community" }),
]);
assert.deepEqual(folded.map((x) => x.id), ["a", "x", "r1", "r2"], "прокат і дубль продавця згорнуто, кімнати людей — ні");
assert.deepEqual(folded[0].sessions.map((s) => s.id), ["a", "b", "c"]);
assert.equal(otherDays(folded[0].sessions), 1);
// Адреса лише учасникам (20261207120000): в індексі гостя lat і lng — null; у списку подія є, на мапі — ні.
const unpinned = e("2026-10-09T16:00:00Z", { id: "h", origin: "community", lat: null, lng: null });
assert.deepEqual(fold([unpinned, e("2026-10-09T16:00:00Z", { id: "n", lat: null, lng: null })]).map((x) => x.id), ["h", "n"], "без координат — не падає");
assert.deepEqual([onMap(unpinned), onMap(e("2026-10-09T16:00:00Z"))], [false, true]);
assert.deepEqual([addressLocked({ address_hidden: true, address: "" }), addressLocked({ address_hidden: true, address: "Хрещатик, 1" }), addressLocked({ address: "" })], [true, false, false],
  "закрита — лише прихована й без адреси: організатор і учасник її бачать");
assert.match(icsFile({ ...gig, place_name: null, address: "", address_hidden: true }), /\r\nLOCATION:Київ\r\n/, "у календарі — лише місто");

const order = soonFirst([e("2026-08-06T09:00:00Z", { id: "run" }), e("2026-10-08T16:00:00Z", { id: "tonight" }), e("2026-10-09T16:00:00Z", { id: "tomorrow" })], now.getTime());
assert.deepEqual(order.map((x) => x.id), ["tonight", "run", "tomorrow"], "виставка, що йде, — після вечора, але перед завтра");
// Пін (docs/promo-pins-2026-11.md): закріплені — першими, решта в тому самому порядку.
assert.deepEqual(tierFirst([{ id: "a" }, { id: "b", pinned: false }, { id: "c", pinned: true }, { id: "d" }]).map((x) => x.id), ["c", "a", "b", "d"]);
// Щабель сервера: пін, організатор, афіша; усередині — як було.
assert.deepEqual(tierFirst([{ id: "a", tier: 2 }, { id: "o", tier: 1 }, { id: "b", tier: 2 }, { id: "p", tier: 0, pinned: true }]).map((x) => x.id), ["p", "o", "a", "b"]);

assert.equal(plural(1340, EVENTS), "1 340 подій".replace(" ", " "));
assert.equal(plural(21, EVENTS), "21 подія");
assert.equal(plural(3, EVENTS), "3 події");
assert.equal(price({ price_min: 449.6 }), "від 450 ₴");
assert.equal(price({ is_free: true, price_min: 0 }), "Безкоштовно");
assert.equal(price({ origin: "community", price_min: 1500 }), "1\u00a0500 ₴", "від людей — точна ціна (1.7)");
assert.equal(price({ origin: "community" }), null);

// Telegram-пост (tools/telegram_post.mjs): «Від людей» першими, решта порівну на два дні, у дні — різні категорії.
{
  const { pick, format, fit, send, CHANNELS } = await import("./telegram_post.mjs");
  const ev = (id, startsAt, category, origin = "import", source = "concert_ua") =>
    ({ id, startsAt, tz, category, origin, source, lat: 50 + id.charCodeAt(0) / 1000, lng: 30.52, title: "ВЕЧІР У ТЕАТРІ" });
  const sat = "2026-10-24T", sun = "2026-10-25T";
  const weekend = [
    ev("a", sat + "08:00:00Z", "music"), { ...ev("g", sat + "08:30:00Z", "comedy"), lat: 50.097 }, ev("b", sat + "09:00:00Z", "music"),
    ev("c", sat + "10:00:00Z", "art", "import", "badseller"), ev("d", sun + "08:00:00Z", "music"), ev("e", sun + "09:00:00Z", "comedy"),
    ev("f", sun + "12:00:00Z", "social", "community", null),
  ];
  assert.deepEqual(pick(weekend, [5, 5]).map((e) => e.id), ["f", "a", "c", "d", "e"], "людей першими, далі по дві на день різних категорій і закладів");
  const evening = ["a", "b", "c", "d"].map((id) => ev(id, sat + "15:00:00Z", "art")).concat(ev("m", sat + "16:00:00Z", "music"), ev("n", sat + "16:00:00Z", "music"), ev("s", sat + "16:30:00Z", "comedy"));
  assert.deepEqual(pick(evening, [5, 7]).map((e) => e.category).sort(), ["art", "art", "comedy", "music", "music"], "третє коло лише до мінімуму");
  const cards = new Map([["a", { place_name: 'Клуб "Х" & Co', price_min: 300, blurb: 'Бах "наживо" & свічки' }], ["c", { is_free: true, price_min: 0 }], ["d", { is_free: true, price_min: 0 }],
    ["e", { is_free: true, price_min: 0, offers: [{ is_free: true, price_min: 0 }, { is_free: false, price_min: 550 }] }], ["f", { organizer_name: "Марта" }]]);
  const text = format("Львів", "weekend", pick(weekend, [5, 5]), cards);
  assert.match(text, /^<b>Вихідні, 24 і 25 жовтня<\/b>\nНа вихідних у Львові є куди піти: концерти, мистецтво, стендап і зустрічі 👇\n\n<b>Від людей<\/b>\n🤝 <b>Нд 14:00<\/b> <a href="https:\/\/poriad\.app\/e\/f">Вечір у Театрі<\/a>\nЗбирає Марта\n\n<b>Субота<\/b>\n🎵 <b>11:00<\/b> <a href="https:\/\/poriad\.app\/e\/a">Вечір у Театрі<\/a>\nБах &quot;наживо&quot; &amp; свічки\nКлуб &quot;Х&quot; &amp; Co · від 300 ₴\n\n/, "люди першими, далі афіша по днях; речення «що це» під назвою");
  assert.match(text, /\n\n<b>Неділя<\/b>\n🎵 <b>10:00<\/b> <a href="https:\/\/poriad\.app\/e\/d">Вечір у Театрі<\/a>\nБезкоштовно\n/, "Concert.ua: нуль-заглушки виправлено");
  assert.match(text, /\/e\/c">Вечір у Театрі<\/a>\n\n/, "is_free з інших джерел — без «Безкоштовно»");
  assert.match(text, /\/e\/e">Вечір у Театрі<\/a>\n\n/, "нуль Concert.ua поряд із платним продавцем — не безкоштовно");
  assert.match(text, /\nБільше подій на мапі в <a href="https:\/\/poriad\.app\/app\?from=tgl">«Поряд»<\/a>\. Нема з ким піти\? На кожній події є «Шукаю компанію»\.$/);
  assert.doesNotMatch(text, /[—–]|уся афіша|решта афіші/i, "без тире й без обіцянки повноти");
  assert.match(format("Київ", "today", [ev("a", sat + "16:00:00Z", "music")], new Map()), /^<b>Субота, 24 жовтня<\/b>\nСьогодні в Києві є куди піти: концерти 👇\n\n🎵 <b>19:00<\/b> /);
  assert.match(format("Київ", "today", [ev("p", sat + "15:00:00Z", "games", "community", null), ev("a", sat + "16:00:00Z", "music")], new Map()),
    /👇\n\n<b>Від людей<\/b>\n🎲 <b>18:00<\/b> .*\n\n<b>Афіша<\/b>\n🎵 <b>19:00<\/b> /, "сьогодні з людьми — два блоки");
  assert.match(format("Одеса", "weekend", [ev("a", sat + "16:00:00Z", "music")], new Map()), /\nНа вихідних в Одесі є куди піти/);
  const long = Array.from({ length: 10 }, (_, i) => ({ ...ev(String.fromCharCode(97 + i), sat + `${10 + i}:00:00Z`, "music"), title: "Дуже довга назва ".repeat(40) }));
  const fitted = fit("Київ", "weekend", long, new Map());
  assert.ok(fitted.length < long.length && format("Київ", "weekend", fitted, new Map()).replace(/<[^>]+>/g, "").length <= 4096, "пост влазить у 4096 символів Bot API");
  // Адреса лише учасникам: координат в індексі нема, а в пості — ні порожнього рядка, ні адреси.
  const secret = { ...ev("h", sat + "15:00:00Z", "games", "community", null), lat: null, lng: null };
  assert.deepEqual(pick([secret, ev("a", sat + "16:00:00Z", "music")], [1, 5]).map((x) => x.id), ["h", "a"]);
  assert.match(format("Київ", "today", [secret], new Map([["h", { organizer_name: "Марта", address: "", address_hidden: true }]])), /<\/a>\nЗбирає Марта\n\nБільше подій/);
  for (const [, tag] of Object.values(CHANNELS)) assert.match(tag, /^[a-z]{1,12}$/, "site/app.html відкидає іншу мітку");
  // 23.12.2026 Київ лишився без добірки через один «fetch failed». Відмову Bot API не повторюємо: вона не мине.
  const real = [globalThis.fetch, globalThis.setTimeout], down = () => { throw new TypeError("fetch failed"); };
  const tries = async (...answers) => {
    let calls = 0;
    globalThis.fetch = async () => answers[calls++]();
    globalThis.setTimeout = (next) => next();
    try { await send("@test", { text: "" }); return [calls, "надіслано"]; } catch (error) { return [calls, error.message]; }
    finally { [globalThis.fetch, globalThis.setTimeout] = real; }
  };
  const ok = () => Response.json({ ok: true }), refused = () => Response.json({ ok: false, description: "chat not found" }, { status: 400 });
  assert.deepEqual(await tries(ok), [1, "надіслано"]);
  assert.deepEqual(await tries(down, ok), [2, "надіслано"]);
  assert.deepEqual(await tries(down, down), [2, "fetch failed"]);
  assert.deepEqual(await tries(refused), [1, "Bot API 400: chat not found"]);
}
console.log("ok");

// CSP сайту (worker/index.mjs) мовчки блокує inline: style="…", on…=, <script> без src (крім JSON-LD) і javascript: —
// і в сторінках, і в HTML, який складають скрипти. Скрипт — файлом у js/, стиль — класом, обробник — addEventListener.
{
  const { readdirSync, readFileSync } = await import("node:fs");
  const site = new URL("../site/", import.meta.url);
  const files = [...readdirSync(site).filter((f) => f.endsWith(".html")), ...readdirSync(new URL("js/", site)).filter((f) => f.endsWith(".js")).map((f) => `js/${f}`)];
  const banned = [[/\sstyle=["'`$]/i, "style="], [/\son[a-z]+=["'`$]/i, "on…="], [/<script\b(?![^>]*\ssrc=)(?![^>]*application\/ld\+json)/i, "<script> без src"], [/javascript:/i, "javascript:"]];
  const bad = ['<p style="x">', '<img onerror="this.remove()">', "`<a onclick=${f}>`", "<script>alert(1)</script>", '<script type="module">', '<a href="javascript:void 0">'];
  assert.ok(bad.every((html) => banned.some(([re]) => re.test(html))), "сканер ловить кожен вид");
  assert.ok(![`<script src="js/a.js?v=12"></script>`, '<script type="application/ld+json">{}</script>', "el.style.cursor = 'x'", "b.onclick = close"].some((ok) => banned.some(([re]) => re.test(ok))));
  for (const file of files) {
    const text = readFileSync(new URL(file, site), "utf8");
    for (const [re, what] of banned) assert.ok(!re.test(text), `site/${file}: ${what} (${text.match(re)?.[0]}) — CSP це заблокує`);
  }
}
console.log("csp ok");

// film.css лежить на сторінках разом із табло й карткою події, де теж є стан чи стрілка «go»: голе .go щосекунди стискало цифру.
{
  const { readFileSync } = await import("node:fs");
  assert.doesNotMatch(readFileSync(new URL("../site/film.css", import.meta.url), "utf8"), /(^|[},])\s*\.go\b/m, "film.css: .go лише всередині .who");
}

// Подія з кабінету без запису — від організатора, а не з афіші.
assert.equal(sourceNote({ origin: "partner", organizer_name: "Клуб" }), "Організатор · Клуб");
assert.equal(sourceNote({ origin: "import", source_name: "Concert.ua", organizer_name: "Concert.ua" }), "Афіша · Concert.ua");
assert.equal(sourceNote({ origin: "community" }), "Від людей");
assert.equal(sourceNote({ origin: "import", source_name: "Instagram", canonical_url: "https://www.instagram.com/p/X/" }), "Від людей");

// ---- «Один вечір» (js/evening.js): слова й картки лежать у розмітці, а предмети під них — у коді; одне без одного — порожній кадр.
{
  const { moodDay, weekOf } = await import("../site/js/program.js");
  const { CITIES } = await import("../site/js/poriad.js");
  const { existsSync, readFileSync } = await import("node:fs");
  const read = (path) => readFileSync(new URL(`../site/${path}`, import.meta.url), "utf8");
  const page = read("index.html"), code = read("js/evening.js"), css = read("film.css");
  const cans = [...page.matchAll(/data-can="(\w+)" data-g="(\w+)"/g)].map((m) => m[1]);
  assert.equal(new Set(cans).size, 12);
  const art = code.slice(code.indexOf("const ART"), code.indexOf("const card ="));
  for (const can of cans) assert.ok(art.includes(`  ${can}: (`), `нема малюнка для «${can}»`);
  const beats = [...page.matchAll(/data-beat="([-\d.]+),([\d.]+)"/g)].map((m) => [Number(m[1]), Number(m[2])]);
  assert.ok(beats.length === 7 && beats.every(([a, b], i) => a < b && (!i || a > beats[i - 1][1])), "слова двох сцен не стоять разом");
  assert.match(css, /\.js \.film \{ height: calc\(800 \* var\(--vh\)\)/);
  // Вбудований браузер (Telegram) міняє висоту вікна під час прокрутки: від живої svh сторінка стрибає під пальцем (js/boot.js).
  assert.doesNotMatch([css, read("org.css"), read("home.css")].join("\n").replace(/^\.js \.set \{.*$/m, ""), /\d[sd]vh/);
  assert.match(read("js/boot.js"), /setProperty\("--vh"/);
  // Вихід із кадру веде до справжнього розділу, а boot.js і film.js знають, яка це сторінка.
  for (const [html, name] of [[page, "home"], [read("organizatoram.html"), "org"]]) {
    const to = html.match(/href="#(\w+)" data-leap/)?.[1];
    assert.ok(to && html.includes(`id="${to}" tabindex="-1"`) && html.includes("data-play") && html.includes(`data-page="${name}"`), name);
  }
  for (const { slug } of CITIES) for (const size of ["", "-560"]) assert.ok(existsSync(new URL(`../site/img/night/${slug}${size}.webp`, import.meta.url)), slug + size);
  const now = new Date("2026-12-22T21:30:00+02:00"), at = (id, startsAt, tz) => ({ id, startsAt, tz, category: "social", title: id });
  const week = [at("la", "2026-12-23T05:00:00+02:00", "America/Los_Angeles"), at("к", "2026-12-23T19:00:00+02:00", "Europe/Kiev"), at("л", "2026-12-24T19:00:00+02:00", "Europe/Kyiv")];
  assert.deepEqual(weekOf(week, now).map((e) => [e.id, moodDay(e, now)]), [["к", "завтра"], ["л", "четвер"]], "чужий годинник тижня не показуємо");
}

// ---- «Одна подія» (js/hall.js): слова сцен у розмітці, предмети в коді; коло місць рахується з місткості події.
{
  const { readFileSync } = await import("node:fs");
  const page = readFileSync(new URL("../site/organizatoram.html", import.meta.url), "utf8");
  const none = { querySelector: () => null, querySelectorAll: () => [], addEventListener() {}, documentElement: { dataset: {}, classList: { contains: () => false } } };
  const kept = [globalThis.document, globalThis.matchMedia];
  globalThis.document = none; globalThis.matchMedia = () => ({ matches: false, addEventListener() {} });
  const { ART, seatsOf, seatAt, filling, later, ahead } = await import("../site/js/hall.js");
  [globalThis.document, globalThis.matchMedia] = kept;
  const cans = [...page.matchAll(/data-can="(\w+)" data-g="\w+"/g)].map((m) => m[1]);
  assert.deepEqual(cans.toSorted(), Object.keys(ART).toSorted(), "картка кабінету без малюнка або навпаки");
  const beats = [...page.matchAll(/data-beat="([-\d.]+),([\d.]+)"/g)].map((m) => [Number(m[1]), Number(m[2])]);
  assert.ok(beats.length === 9 && beats.every(([a, b], i) => a < b && (!i || a > beats[i - 1][1])), "слова двох сцен не стоять разом");
  assert.deepEqual([seatsOf("8"), seatsOf(""), seatsOf(1), seatsOf(500)], [8, 10, 4, 40]);
  for (let n = 4; n <= 40; n++) {
    assert.equal(new Set(filling(n)).size, n, `${n} місць: гості сідають по одному`);
    assert.equal(new Set(filling(n).map((i) => seatAt(i, n).map((x) => x.toFixed(4)).join())).size, n, `${n} місць: двоє на одному`);
  }
  assert.deepEqual([later("19:00"), later("23:45")], ["19:30", "00:15"]);
  assert.ok(ahead(10).length === 12 && ahead(10)[0] === 10 && ahead(7).every((x, i, all) => !i || x <= all[i - 1]));
  // Подача: перший екран називає біль і прибирає його; у заголовку виділене щонайбільше одне слово, головна кнопка одна на всіх.
  for (const [html, pain] of [[page, "хаос"], [readFileSync(new URL("../site/index.html", import.meta.url), "utf8"), "гадати"]]) {
    assert.ok(html.match(/<h1>.*<\/h1>/)[0].includes(`<em data-mess>${pain}</em>`) && /<button class="cta pop" type="submit">/.test(html), pain);
    for (const [, h] of html.matchAll(/<h[12][^>]*>(.*?)<\/h[12]>/g)) assert.ok((h.match(/<em/g) ?? []).length <= 1, h);
  }
  const ids = [...page.matchAll(/ id="([^"]+)"/g)].map((m) => m[1]);
  assert.equal(new Set(ids).size, ids.length, "двічі той самий id");
}

// ---- Прев’ю посилань: у кожного міста своя картка; понад 300 КБ WhatsApp велику картинку не показує.
{
  const { statSync } = await import("node:fs");
  const { CITIES } = await import("../site/js/poriad.js");
  for (const name of ["", "-org", "-invite", ...CITIES.map((c) => `-${c.slug}`)])
    assert.ok(statSync(new URL(`../site/img/og${name}.png`, import.meta.url)).size < 300e3, `og${name}.png: node tools/store_creative.mjs og`);
}

// ---- Вихід із сайту (js/out.js, web_out): стори, /app, канал і каса. Чужі адреси, маршрут і розділи сайту — не вихід.
{
  const { outbound } = await import("../site/js/out.js");
  const { CITIES, channelOf, APP_STORE_URL, PLAY_URL } = await import("../site/js/poriad.js");
  const { readFileSync } = await import("node:fs");
  const home = "https://poriad.app/?x=1", id = "4D391F01-4906-51c4-ba64-01d0981bad2b", event = `https://poriad.app/e/${id}`;
  assert.deepEqual([APP_STORE_URL, PLAY_URL, "app?from=site", channelOf(CITIES[1])].map((href) => outbound(href, home)),
    ["appstore", "play", "app", "telegram"].map((to) => ({ to, from: "home" })));
  assert.deepEqual(outbound("https://www.concert.ua/uk/event/x?utm_source=poriad", event, true), { to: "ticket", from: "event", event_id: id.toLowerCase(), seller: "concert-ua" });
  assert.deepEqual(["/afisha.html", "/afisha/kyiv/sohodni", "/organizatoram", "/p/x"].map((path) => outbound("/app?from=x", `https://poriad.app${path}`).from), ["afisha", "city", "org", "other"]);
  for (const href of ["/afisha/kyiv", "https://t.me/someone", "https://www.google.com/maps/dir/", "https://example.com/app", "mailto:hello@poriad.app", "http://["]) assert.equal(outbound(href, home), null, href);
  // Канал кожного міста є і в питаннях головної, і в schema.org.
  const page = readFileSync(new URL("../site/index.html", import.meta.url), "utf8");
  for (const city of CITIES) assert.ok(page.includes(`href="${channelOf(city)}"`) && page.includes(`"${channelOf(city)}"`), city.name);
}

// ---- /app: комп’ютер лишається на сторінці з кодом і сторами. Колись звідси вело на якір лендингу, якого вже не було.
{
  const { readFileSync } = await import("node:fs");
  const read = (path) => readFileSync(new URL(`../site/${path}`, import.meta.url), "utf8");
  const targets = [...read("js/app.js").matchAll(/location\.replace\(([^\n]*)/g)].map((m) => m[1]);
  assert.ok(targets.length === 2 && targets[0].startsWith('"https://apps.apple.com/') && targets[1].startsWith("m.playUrl(ct)"), "/app веде лише в стори");
  assert.match(read("app.html"), /<h1.*data-store href="https:\/\/apps\.apple\.com.*<span data-qr>/s);
  assert.equal(read("index.html").match(/href="app\?from=site"/g).length, 4, "кнопки сайту мають мітку сайту, а не QR");
}

// ---- День на головній: заголовок називає той день, чиї події під ним (js/program.js).
{
  const { tonight, dayProgram, dayWord, allText } = await import("../site/js/program.js");
  for (const page of ["sohodni", "zavtra", "vykhidni", ""]) assert.ok(/^Афіша /.test(allText(page)) && !/\d/.test(allText(page)), "на сторінці дня інше число: у програмі лише вечір");
  const now = new Date("2026-12-22T21:30:00+02:00"), tz = "Europe/Kyiv"; // вівторок, пізній вечір
  const at = (id, startsAt, category = "music") => ({ id, startsAt, tz, category, title: id, origin: "import", count: 0 });
  const late = at("а", "2026-12-22T22:00:00+02:00"), wed = [at("б", "2026-12-23T18:00:00+02:00"), at("в", "2026-12-23T19:00:00+02:00", "comedy"), at("г", "2026-12-23T11:00:00+02:00")];
  const first = tonight([late, ...wed, at("ґ", "2026-12-23T19:30:00+02:00"), at("д", "2026-12-23T20:00:00+02:00")], now);
  assert.deepEqual([first.label, dayWord(first.events[0], now)], ["Завтра ввечері", "завтра"], "на сьогодні вже порожньо — програма про завтра");
  assert.deepEqual(["24", "25", "26", "29"].map((d) => dayWord(at("д", `2026-12-${d}T18:00:00+02:00`), d === "29" ? new Date("2026-12-23T12:00:00+02:00") : now)), ["в четвер", "в п’ятницю", "в суботу", "у вівторок"]);
  assert.deepEqual([dayProgram(wed, now).label, dayProgram(wed, now).all, dayProgram(wed.slice(1), now).label], ["Завтра ввечері", 2, "Завтра"], "одна вечірня подія — показуємо весь день");
}

// Картка події — ті самі випадки, що EventCardRulesTest і SimilarRulesTest (core/domain).
{
  const event = (extra = {}) => ({ id: "e", title: "Сороміцько", description: "", city: "Київ", address: "", category: "standup", origin: "import",
    starts_at: "2026-12-22T17:00:00Z", ends_at: "2026-12-22T19:00:00Z", time_zone: "Europe/Kyiv", ...extra });
  const long = "слово ".repeat(40), shown = shownDescription(event({ description: long }));
  assert.ok(shown.length <= 201 && shown.endsWith("…"), "чужий опис — лише початок");
  assert.equal(shownDescription(event({ description: long, origin: "community" })), long.trim(), "свій — увесь");
  for (const [extra, lead, text] of [
    [{ description: "Історик розповість про різдвяну страву ім. Шевченка. Потім скуштуємо." }, "Історик розповість про різдвяну страву ім. Шевченка", "Потім скуштуємо."],
    [{ description: "Лялькова казка на сорок хвилин. Після вистави діти малюють.", blurb: "Казка" }, "Казка", "Лялькова казка на сорок хвилин. Після вистави діти малюють."],
    [{ description: "Лялькова казка на сорок хвилин." }, "Лялькова казка на сорок хвилин", ""],
    [{ description: long }, "", shown],
    [{}, "", ""],
  ]) assert.deepEqual(cardText(event(extra)), { lead, text }, JSON.stringify(extra).slice(0, 80));
  const copy = "Сороміцько! — стендап, 22 грудня о 19:00, Будинок Кіно, Київ.", titled = { description: copy, title: "Сороміцько!" };
  assert.deepEqual(cardText(event(titled)), { lead: "", text: copy }, "опис, що лише повторює назву, великим не читається");
  assert.deepEqual(cardText(event({ ...titled, blurb: "Казка" })), { lead: "Казка", text: "" });
  assert.equal(cardText(event({ ...titled, pitch: "Вечір відвертих історій." })).lead, "Вечір відвертих історій");

  assert.equal(aboutHtml(event({ description: "Казка-шоу для родини.\n\nТривалість — <b>година</b>." })),
    '<p class="description lead">Казка-шоу для родини.</p><p class="description">Тривалість — &lt;b&gt;година&lt;/b&gt;.</p>');
  assert.ok(!aboutHtml(event({ description: "Квитки: https://concert.ua/x\nРешта." })).includes("lead"), "рядок з посиланням не виділяємо");
  assert.ok(!aboutHtml(event({ description: long })).includes("lead"));
  assert.equal(aboutHtml(event()), "");

  for (const [address, line] of [["Будинок Кіно, вул. Саксаганського, 6, Київ", "Саксаганського, 6"], ["MODI Art and Wine Gallery, Мала Житомирська, 17, Київ", "Мала Житомирська, 17"],
    ["Театр на Подолі, Андріївський узвіз, 20-Б, Київ", "Андріївський узвіз, 20-Б"], ["ВДНГ, павільйон 1, пр-т Академіка Глушкова, 1, Київ", "пр-т Академіка Глушкова, 1"],
    ["Будинок офіцерів, вул.Грушевського 30/1, Київ", "Грушевського 30/1"], ["вул. Ярославська, 12", "Ярославська, 12"], ["МЦКМ, Київ", null], ["", null]]) assert.equal(street(event({ address })), line, address);

  const at = new Date("2026-12-21T10:00:00Z"), own = { origin: "community" };
  assert.deepEqual([cardWhen(event(), at), cardUntil(event(), at), cardUntil(event(own), at)], ["Завтра, 19:00", "", "до 21:00"], "кінець одноденного імпорту вигаданий — не показуємо");
  assert.equal(cardUntil(event({ ends_at: "2026-12-30T17:00:00Z" }), at), "до 30 грудня", "виставка каже свій строк");
  assert.equal(cardWhen(event(), new Date("2026-12-22T10:00:00Z")), "Сьогодні, 19:00");
  assert.equal(cardWhen(event(), new Date("2026-12-22T18:00:00Z")), "Триває зараз");
  assert.equal(cardWhen(event({ ends_at: "2026-12-30T17:00:00Z" }), new Date("2026-12-23T10:00:00Z")), "До 30 грудня");
  assert.equal(cardWhen(event(), new Date("2026-12-15T10:00:00Z")), "Вт, 22 грудня, 19:00");

  assert.deepEqual(seatWords({ capacity: 8, attendee_count: 5 }), { line: "5 з 8 місць", free: "ще 3 вільні", left: "Вільних місць: 3" });
  assert.equal(seatWords({ capacity: 8, attendee_count: 8 }).free, "далі черга");
  assert.equal(seatWords({ attendee_count: 5 }), null);
  const room = event({ ...own, capacity: 8, attendee_count: 5, organizer_name: "Олена" });
  assert.ok(eventCard(room, { now: at }).rows.includes("ще 3 вільні") && eventCard(room, { now: at }).stamp[0] === "Лишилось 3");
  for (const closed of [{ past: true }, { cancelled: true }]) {
    const { rows, stamp } = eventCard(room, { now: at, ...closed });
    assert.ok(rows.includes("5 з 8 місць") && !rows.includes("вільн") && stamp?.[0] !== "Лишилось 3", `${Object.keys(closed)}: вільних місць не обіцяємо`);
  }
  // Афіша віку не знає: 18 там — значення бази за замовчуванням, і «18+» стояло навіть на дитячих виставах. Як hasAgeLimit (Event.kt).
  const chips = (extra) => eventCard(event(extra), { now: at }).chips;
  assert.equal(chips({ origin: "import", min_age: 18 }), "");
  assert.ok(chips({ origin: "import", min_age: 21 }).includes("21+") && chips({ origin: "import", min_age: 18, max_age: 35 }).includes("18–35 років"));
  assert.ok(chips({ origin: "community", min_age: 18 }).includes("18+"), "до людей записуються з 18: це справжнє обмеження");
  // Нагадування про збережене — як savedEventsGetADayBeforeReminderAtSix (ReminderRulesTest).
  assert.equal(new Date(eveOf({ starts_at: "2026-09-17T16:00:00Z", time_zone: "Europe/Kyiv" })).toISOString(), "2026-09-16T15:00:00.000Z");
  assert.equal(nearWords([{ kind: "metro", distance_m: 66 }, { kind: "shelter", distance_m: 240 }, { kind: "shelter", distance_m: 24 }]), "Укриття за 24 м");
  assert.equal(nearWords([{ kind: "metro", distance_m: 66 }]), "Метро за 66 м");
  assert.equal(nearWords(null), "");

  const near = (id, startsAt, category = "standup", title = id) => ({ id, title, category, startsAt });
  const evening = [near("a", "2026-12-22T18:00:00Z"), near("b", "2026-12-24T17:00:00Z")];
  assert.deepEqual(similar([...evening, near("e", "2026-12-22T17:00:00Z"), near("copy", "2026-12-23T17:00:00Z", "standup", "Сороміцько!"), near("far", "2026-12-27T17:00:00Z")], event(), at),
    { title: "Схоже цими днями", ids: ["a", "b"], all: 0 }, "той самий жанр за три дні; сама подія, її повтор і далекі — ні");
  assert.deepEqual(similar([evening[0], near("m", "2026-12-22T19:00:00Z", "music"), near("day", "2026-12-22T09:00:00Z", "music"), near("kids", "2026-12-22T17:30:00Z", "kids")], event(), at),
    { title: "Того ж вечора", ids: ["a", "m"], all: 0 }, "жанру замало — що ще того вечора, без дитячого");
  assert.equal(similar([evening[0]], event(), at), null, "одна подія — не рейка");
}
console.log("card ok");
