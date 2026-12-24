// Сторінка події без Cloudflare: node worker/event.test.mjs
import assert from "node:assert/strict";
import { eventPage, eventResponse, esc, curfewNote } from "./index.mjs";
import { base, now, shelters, env, detailsOk } from "./fixtures.mjs";

const community = eventPage(base, now);
/** Панель дії картки: ціна чи місця й одна головна кнопка. */
const bar = (html) => html.slice(html.indexOf('class="card-bar"'), html.indexOf('class="card-rest"'));
assert.ok(!community.includes("<script>alert"), "назва екранується");
assert.ok(community.includes('<b><span data-seats="line">5 з 8 місць</span></b><small><span data-seats="free">ще 3 вільні</span></small>'), "місця — рядком картки, скільки лишилось — під ним");
assert.ok(community.includes("19:00"), "час у зоні події, а не UTC");
assert.ok(!community.includes('src="javascript:'), "лише https-зображення");
// Прев'ю в месенджері: подія від людей без фото кличе, скасована й афіша — ні; фото організатора важливіше за нашу картку.
const preview = (event) => eventPage(event, now).match(/og:image" content="([^"?]*)/)[1].replace("https://poriad.app/img/", "");
const photo = "https://db.invalid/storage/v1/object/public/p.jpg";
assert.deepEqual([base, { ...base, status: "cancelled" }, { ...base, origin: "import" }, { ...base, media: [{ kind: "photo", url: photo }] }].map(preview), ["og-invite.png", "og-kyiv.png", "og-kyiv.png", photo], "прев'ю");
assert.ok(community.includes("poriad://event/a1000000-0000-4000-8000-000000000005"));
assert.ok(community.includes('name="robots" content="noindex"'));
// Січнева подія в грудні: рік є у фактах, а на вузький корінець не влазить.
const january = eventPage({ ...base, starts_at: "2027-01-09T15:00:00Z", ends_at: null }, new Date("2026-12-23T09:00:00Z"));
assert.ok(january.includes("9 січня 2027") && !january.includes("2027 Р."));
// Подія з кабінету (event_indexed) — пошуковикам, з розміткою; запрошення й минула — ні.
const own = eventPage({ ...base, indexed: true, image_url: "https://db.invalid/storage/v1/object/public/p.jpg", price_min: 200 }, now);
assert.ok(own.includes('name="robots" content="index, follow"') && own.includes(`rel="canonical" href="https://poriad.app/e/${base.id}"`));
const ownLd = JSON.parse(own.match(/<script type="application\/ld\+json">([\s\S]*?)<\/script>/)[1]);
assert.equal(ownLd["@type"], "Event");
assert.deepEqual([ownLd.organizer.name, ownLd.offers.price, ownLd.offers.url, ownLd.image[0]], ["Олена", 200, `https://poriad.app/e/${base.id}`, "https://db.invalid/storage/v1/object/public/p.jpg"]);
assert.ok(!own.includes("<script>alert(1)</script>"), "назва в розмітці екранована");
const seoTitle = own.match(/<title>([^<]*)/)[1], ogTitle = own.match(/og:title" content="([^"]*)/)[1];
assert.ok(/: \d+ [а-яіїєґ]+, Київ — Поряд$/.test(seoTitle) && !ogTitle.includes("Київ") && seoTitle.startsWith(ogTitle.slice(0, 12)), "у видачі назва з датою й містом: серія з однією назвою не зливається; у месенджері — коротка");
assert.ok(eventPage({ ...base, indexed: true }, now, [], { by: "AAAAAAAAAAAAAAAAAAAAAA", name: "Тарас" }).includes('content="noindex"'), "запрошення — лише за посиланням");
assert.ok(eventPage({ ...base, indexed: true }, new Date("2026-10-05T00:00:00Z")).includes('content="noindex"'), "минула — ні");

const imported = eventPage({ ...base, origin: "import", canonical_url: "https://concert.ua/x", source_name: "Concert.ua", price_min: 450.4, organizer_name: "Concert.ua" }, now);
assert.ok(imported.includes('rel="canonical" href="https://concert.ua/x"'));
assert.ok(imported.includes('class="btn primary" href="https://concert.ua/x?utm_source=poriad"'), "кнопка квитків — з міткою, canonical — без");
assert.ok(imported.includes("<small>від 450 ₴</small>") && bar(imported).includes("<b>Від 450 ₴</b>"), "ціна — на панелі й у продавця");
assert.ok(!imported.includes("data-seats") && !imported.includes("card-people"), "в імпорті місць нема");
assert.ok(!imported.includes("Це ваша подія?"), "афіша сайту — без рядка для власника");
// Анонс з Instagram закладу: кнопка веде на пост, власник забирає чи прибирає подію листом.
const insta = eventPage({ ...base, origin: "import", canonical_url: "https://www.instagram.com/p/1/", source_name: "Instagram" }, now);
assert.ok(insta.includes(">Анонс в Instagram</a>") && !insta.includes("Купити квиток"));
assert.ok(insta.includes(`href="mailto:hello@poriad.app?subject=${encodeURIComponent(`Моя подія в «Поряд»: https://poriad.app/e/${base.id}`)}"`));

// Ціна від людей (1.7): точна, на панелі дії; під нею — коли платять: передоплата чи на зустрічі, поза «Поряд» (05.11).
const priced = eventPage({ ...base, price_min: 1500 }, now);
assert.ok(priced.includes('<span data-seats="line">5 з 8 місць</span>'), "місця лишаються рядком");
// Як платити — за ⓘ біля ціни, у спливному вікні (popover), а не текстом під сумою (власник 05.11).
assert.ok(bar(priced).includes('<b>1\u00a0500 ₴</b><p>Оплата на зустрічі <button class="info" type="button" popovertarget="fact-info" aria-label="Як платити">'), "на панелі — ціна й коли платять");
assert.ok(priced.includes('<span class="info-pop" id="fact-info" popover>Платите організатору на зустрічі. «Поряд» не приймає оплату й не відповідає за неї.</span>'));
const prepaid = eventPage({ ...base, price_min: 300, prepay: true }, now);
assert.ok(bar(prepaid).includes('<b>300 ₴</b><p>Передоплата <button class="info"')
  && prepaid.includes("Організатор попросить заплатити заздалегідь і сам напише, як і коли. «Поряд» не приймає оплату й не відповідає за неї."), "передоплата: підпис на панелі й ⓘ");
assert.ok(!priced.includes("без передоплати"), "передоплату поза «Поряд» не виключаємо");

assert.ok(!/від 1/i.test(priced), "від людей — без «від»");
assert.ok(bar(community).includes("<b>Безкоштовно</b>") && !community.includes("fact-info"), "безкоштовна — без ціни й пояснення, як платити");

// Оплата онлайн (docs/organizer-events.md): підпис і застереження «Поряд не відповідає» — раз на сторінці (у розмові —
// під реквізитами, chat.js); у шторці — рядок довіри й смуга заявки з сумою.
const online = eventPage({ ...base, price_min: 300, approval_required: true, pay_online: true, refund_policy: "before_48h" }, now);
assert.ok(bar(online).includes("<p>Оплата онлайн <button") && online.includes('<span class="info-pop" id="fact-info" popover>Оплата онлайн організатору</span>'));
assert.equal(online.split("«Поряд» не приймає оплату й не відповідає за неї.").length - 1, 2, "на сторінці й у кроці згоди перед заявкою — не на кожному кроці");
// Перед заявкою — умови й правила повернення (20261125170000_pay_online_safety).
assert.ok(online.includes('data-step="pay"') && online.includes("data-pay-agree") && online.includes("за 48 год до початку. Скасує організатор — поверне все."),
  "згода платника з правилами повернення");
const cancelledOnline = eventPage({ ...base, price_min: 300, approval_required: true, pay_online: true, refund_policy: "cancel_only", status: "cancelled",
  organizer_id: "c3000000-0000-4000-8000-000000000003" }, now);
assert.ok(cancelledOnline.includes("організатор має повернути гроші") && cancelledOnline.includes("data-ask>") && cancelledOnline.includes(" data-cancelled"),
  "скасована онлайн-подія — про повернення й розмова відкрита");
assert.ok(online.includes(' data-pay-online data-price="300">') && !online.includes("Організатор підтверджує кожного гостя.") && community.includes("Організатор підтверджує кожного гостя."), "замість загального рядка — про оплату");
assert.ok(online.includes("data-trust hidden") && online.includes("data-pay-bar hidden"), "довіра й стан заявки — у розмові");
assert.ok(!priced.includes("data-pay-online") && !priced.includes('data-step="pay"'), "на місці — без шторки оплати онлайн і кроку згоди");
assert.ok(online.includes('<input class="sr" type="file" accept="image/*" data-proof>') && online.includes("Скріншот бачите лише ви й організатор."),
  "скріншот оплати — лише онлайн, поле файлу досяжне з клавіатури");
assert.ok(!priced.includes("data-proof"), "на місці скріншотів нема");
// «Написати організатору» — подія від людей з організатором, ще не минула; розмова — у шторці.
const host = { ...base, organizer_id: "c3000000-0000-4000-8000-000000000003" };
assert.ok(eventPage(host, now).includes("data-ask>") && community.includes('data-step="ask"') && community.includes("data-open-ask"));
assert.ok(!community.includes("data-ask>"), "без організатора писати нікому");
assert.ok(!imported.includes("data-ask>"), "в афіші організатора нема");
assert.ok(!eventPage(host, new Date("2026-10-05T00:00:00Z")).includes("data-ask>"), "минула — без кнопки");

// Адреса лише учасникам (20261207120000): гостю — місто й обіцянка, без маршруту за координатами клітинки.
const hidden = { ...base, address: "", address_hidden: true, latitude: 50.45, longitude: 30.55 };
const locked = eventPage(hidden, now);
assert.ok(!locked.includes("google.com/maps") && !locked.includes("30.55"), "координати клітинки нікуди не йдуть");
assert.equal(locked.split("<span data-address-hidden>Адресу покажемо, щойно організатор підтвердить участь</span>").length - 1, 2, "обіцянка — в рядку картки й у шторці місця");
assert.ok(locked.includes('<a class="btn primary" data-route hidden rel="noopener">') && !locked.includes("card-map"), "маршрут — прихований, без href: його вмикає join.js учаснику");
assert.ok(eventPage({ ...hidden, approval_required: false }, now).includes("Адресу покажемо, щойно запишетеся"));
assert.ok(locked.includes('<meta name="description" content="') && !locked.includes("Хрещатик"));
assert.ok(eventPage({ ...base, address_hidden: true }, now).includes("google.com/maps"), "організатор чи учасник — з адресою, як звичайна");
assert.ok(!community.includes("data-address-hidden") && !community.includes("data-route"));

const withShelters = eventPage(base, now, shelters);
assert.ok(withShelters.includes("<small>Метро за 66 м</small>"), "найближче укриття — підписом до місця");
assert.ok(withShelters.includes("<b>Метро · 66 м</b><small>ст. м. «Контрактова &lt;b&gt;» · є пандус</small>") && withShelters.includes("КМДА"), "і рядком у шторці місця");
assert.ok(!withShelters.includes("<b>»"), "адреса укриття екранується");
const unsafe = /Метро|Укриття|КМДА|Комендантська/;
assert.doesNotMatch(community, unsafe, "без даних рядків нема");
assert.doesNotMatch(eventPage({ ...base, status: "cancelled", curfew: { starts: "00:00", ends: "05:00" } }, now, shelters), unsafe, "скасованій — ні");
// Комендантська — у всіх містах, навіть без укриттів; запас після події — як у застосунку (CurfewRules.note).
const curfew = { starts: "00:00", ends: "05:00" };
const night = eventPage({ ...base, curfew }, now);
assert.ok(night.includes("<b>Комендантська в місті: 00:00–05:00</b><small>Закінчиться о 22:00, до комендантської лишиться 2 год</small>"), "кінець о 22:00 — 2 год до 00:00");
assert.ok(!night.includes("КМДА"), "без укриттів — без підпису про дані КМДА");
assert.ok(eventPage({ ...base, curfew: { starts: "23:00", ends: "05:00" } }, now).includes("Закінчиться о 22:00, до комендантської лишиться 1 год"));
assert.ok(eventPage({ ...base, curfew: { starts: "21:30", ends: "05:00" } }, now).includes("Закінчиться о 22:00, уже під час комендантської"));
assert.ok(eventPage({ ...base, ends_at: "2026-10-04T09:00:00Z", starts_at: "2026-10-04T07:00:00Z", curfew }, now).includes("<b>Комендантська в місті: 00:00–05:00</b></span>"),
  "вдень (понад 4 год до неї) — лише години");
assert.equal(curfewNote({ ...base, ends_at: "2026-10-04T21:15:00Z" }, curfew, now).left, 0, "00:15 — уже під час");
assert.equal(curfewNote({ ...base, ends_at: "2026-10-04T20:20:00Z" }, curfew, now).left, 40, "23:20 — 40 хв");
assert.equal(curfewNote({ ...base, starts_at: "2026-10-01T16:00:00Z" }, curfew, now), null, "прокат на кілька днів — без рядка");
assert.equal(curfewNote({ ...base, ends_at: null }, curfew, now), null, "без кінця — без рядка");
assert.equal(curfewNote(base, { starts: "x", ends: "05:00" }, now), null, "зламані години — без рядка");
// «Шукаю компанію» — друга дія афішної події, шторкою з event.js; на зустрічі людей і минулій — нема.
const company = eventPage({ ...base, origin: "import", canonical_url: "https://concert.ua/x", source_name: "Concert.ua" }, now);
assert.ok(company.includes('data-lock="company">') && company.includes('<script type="module" src="/js/event.js?v=60"></script>'));
assert.ok(bar(company).includes(">Купити квиток</a>") && !bar(company).includes("data-lock") && company.includes('<button class="card-row" type="button" data-lock="company">'), "квитки — головна дія, компанія — рядком картки");
assert.ok(!community.includes('data-lock="company"') && community.includes('popovertarget="card-people"'), "зустріч людей — без неї, там «Хто йде»");
assert.ok(!eventPage({ ...base, origin: "import", canonical_url: "https://concert.ua/x" }, new Date("2026-10-05T00:00:00Z")).includes('data-lock="company"'), "минула — ні");
assert.ok(eventPage({ ...base, status: "cancelled" }, now).includes("Подію скасовано."));
assert.ok(eventPage(base, new Date("2026-10-05T00:00:00Z")).includes("вже минула"));
const companion = eventPage({ ...base, title: "Йдемо разом: Концерт", companion_of: "b2000000-0000-4000-8000-000000000001", companion_of_title: "Концерт <b>" }, now);
assert.ok(companion.includes('Разом на: <a href="/e/b2000000-0000-4000-8000-000000000001">Концерт &lt;b&gt;</a>'), "супутник веде на афішу");
assert.ok(!eventPage({ ...base, companion_of: "javascript:alert(1)" }, now).includes("Разом на"), "лише uuid у href");
assert.ok(!community.includes("Разом на"), "звичайна подія без рядка");
assert.ok(eventPage({ ...base, title: "СТЕНДАП \"ПЕРЕВІРКА\"" }, now).includes("<h1>Стендап «Перевірка»</h1>"), "назва — як у застосунку");
// Нагадування про афішу приходить напередодні: сьогоднішній події його вже не обіцяємо.
const today = eventPage({ ...base, origin: "import", canonical_url: "https://concert.ua/x", source_name: "Concert.ua", starts_at: new Date(+now + 36e5).toISOString() }, now);
assert.ok(imported.includes("<i>Напередодні</i>") && !imported.includes("<i>За годину</i>") && !today.includes("<i>Напередодні</i>") && !today.includes("нагадаємо"));
assert.ok(community.includes("<i>За годину</i>"), "про свій запис — за годину");
assert.ok(bar(imported).includes('href="https://concert.ua/x?utm_source=poriad" rel="nofollow noopener" data-ticket>Купити квиток</a>'), "головна дія афіші — квитки в джерела");
assert.ok(community.includes("data-join>Йду</button>") && !community.includes("Приєднатися в застосунку"), "зустріч людей — запис просто на сторінці (1.5)");
// База без фази 4: знята — «не знайшли в продажу», без тривоги й без кнопки квитків.
const withdrawn = eventPage({ ...base, origin: "import", canonical_url: "https://concert.ua/x", source_name: "Concert.ua", import_status: "withdrawn" }, now, shelters);
assert.ok(withdrawn.includes('class="notice calm">Не знайшли в продажу'), "знята з афіші — нейтрально");
assert.ok(!withdrawn.includes("Купити квиток"), "і без кнопки квитків");
assert.doesNotMatch(withdrawn, unsafe, "і без укриттів");
assert.ok(withdrawn.includes(">Якщо купили квиток</h2>") && withdrawn.includes('<a class="card-row" href="https://concert.ua/x?utm_source=poriad"')
  && bar(withdrawn).includes('popovertarget="card-tickets">Повернути квиток</button>'), "куди по повернення");

// Фаза 4: стан і всі продавці (docs/event-offers.md R11).
const afisha = { ...base, origin: "import", canonical_url: "https://concert.ua/x", source_name: "Concert.ua", price_min: 400, import_status: "live" };
const offers = [
  { source: "Concert.ua", url: "https://concert.ua/x", price_min: 400, live: true },
  { source: "Karabas <b>", url: "https://karabas.com/y", price_min: 450, live: true },
  { source: "Badseller", url: "https://badseller.net/z", price_min: 300, live: false },
  { source: "Http", url: "http://evil.example/", live: true },
];
const many = eventPage({ ...afisha, state: "scheduled", offers, checked_at: "2026-09-28T06:00:00Z" }, now);
assert.ok(many.includes("<p>Афіша · Concert.ua, Karabas &lt;b&gt;<small>Перевірено") && bar(many).includes('popovertarget="card-tickets">2 продавці'), "джерела внизу картки — усі живі продавці, екрановано; на панелі — скільки їх");
assert.ok(many.includes(">Квитки</h2>") && many.includes("<b>Karabas &lt;b&gt;</b><small>від 450 ₴</small>") && many.includes('href="https://karabas.com/y?utm_source=poriad"'), "рядок і ціна кожного, з міткою для продавця");
assert.ok(!many.includes("badseller.net") && !many.includes("evil.example"), "знятий продавець і не-https — без рядка");
assert.ok(many.includes("Перевірено пн, 28 вересня о 09:00."), "перевірено — датою в поясі події");
assert.ok(bar(many).includes('<a class="btn primary" href="https://concert.ua/x?utm_source=poriad"'), "головна кнопка — основний продавець");
const cancelledAfisha = eventPage({ ...afisha, state: "cancelled", offers }, now, shelters);
assert.ok(cancelledAfisha.includes('class="notice">Подію скасовано: продавець'), "скасована — червоним, з поясненням");
assert.ok(cancelledAfisha.includes(">Якщо купили квиток</h2>") && cancelledAfisha.includes("badseller.net") && cancelledAfisha.includes('class="stamp danger">Скасовано</b>'), "повернення — у кожного, де могли купити");
assert.ok(!cancelledAfisha.includes("Купити квиток") && !/від 4\d0/i.test(cancelledAfisha), "без кнопки й цін");
assert.ok(eventPage({ ...afisha, state: "postponed", offers }, now).includes("Подію відкладено, нової дати ще нема"));
const movedAfisha = eventPage({ ...afisha, state: "scheduled", previous_starts_at: "2026-10-03T16:00:00Z", offers }, now);
assert.ok(movedAfisha.includes('class="notice calm">Перенесено: було сб, 3 жовтня о 19:00.'), "перенесена — стара дата, без тривоги");
assert.ok(bar(movedAfisha).includes(">Купити квиток</a>"), "перенесена жива — з квитками");
assert.ok(!eventPage({ ...afisha, state: "cancelled", offers }, new Date("2026-10-05T00:00:00Z")).includes("card-tickets"), "минула — без продавців");
assert.ok(!community.includes("card-tickets"), "кімната людей — без продавців");
assert.equal(esc(`"'<&>`), "&quot;&#39;&lt;&amp;&gt;");

// Старий id злитої події: 301 на живу, а не друга копія сторінки.
globalThis.fetch = detailsOk;
const moved = await eventResponse("c3000000-0000-4000-8000-000000000001", env);
assert.equal(moved.status, 301);
assert.equal(moved.headers.get("location"), `https://poriad.app/e/${base.id}`);
assert.equal((await eventResponse(base.id, env)).status, 200, "живий id — сторінка");

// Подія організатора без запису (origin = 'partner'): оголошення з «Квитками» чи «Вхід без запису», без «Йду» й місць.
const venue = { ...base, title: "Джаз у кафе", origin: "partner", capacity: null, attendee_count: 0, approval_required: false, organizer_name: "Кафе Тест",
  canonical_url: "https://tickets.example/jazz", price_min: 300 };
const ticketed = eventPage(venue, now);
assert.ok(ticketed.includes('href="https://tickets.example/jazz') && bar(ticketed).includes(">Купити квиток</a>"), "кнопка квитків веде на сторінку продажу");
assert.ok(!ticketed.includes("data-join") && !ticketed.includes("/js/join.js") && !ticketed.includes("data-seats"), "ні «Йду», ні місць");
assert.ok(ticketed.includes("<p>Організатор · Кафе Тест</p>") && bar(ticketed).includes("<b>Від 300 ₴</b>"), "організатор і ціна «від»");
assert.ok(!ticketed.includes('rel="canonical"') && !ticketed.includes("Афіша ·") && !ticketed.includes("card-tickets"), "не афіша з кас: без продавців і canonical на них");
const walkIn = eventPage({ ...venue, canonical_url: null, price_min: null, is_free: true }, now);
assert.ok(walkIn.includes('<p class="closed">Вхід без запису</p>') && walkIn.includes("Безкоштовно") && !walkIn.includes("data-join"), "вільний вхід");
assert.ok(eventPage({ ...venue, canonical_url: null, status: "cancelled" }, now).includes("Подію скасовано."), "скасована — словами організатора");

// Склад («Хто виступає»): імена з картки ведуть на сторінку артиста; без складу чи зі збоєм картки сторінка та сама.
const lineup = [{ id: "d4000000-0000-4000-8000-000000000001", name: "Гурт <b>", kind: "group", role: "performer" },
  { id: "javascript:alert(1)", name: "Без сторінки" }];
const staged = eventPage({ ...venue, artists: lineup }, now);
assert.ok(staged.includes('<h3>Хто виступає</h3><div class="artist-chips"><a class="chip" href="/a/d4000000-0000-4000-8000-000000000001">Гурт &lt;b&gt;</a></div>'),
  "ім'я екрановано й веде на /a/{id}; лише uuid у href");
assert.ok(staged.includes('data-lock="artist" data-name="Гурт &lt;b&gt;"'), "«Стежити» — рядком картки");
assert.ok(eventPage({ ...base, artists: lineup }, now).includes("Хто виступає") && eventPage({ ...afisha, artists: lineup }, now).includes("Хто виступає"), "і від людей, і в афіші з кас");
assert.equal(eventPage({ ...base, artists: [] }, now), community, "порожній склад — сторінка без змін");
assert.equal(eventPage({ ...base, artists: "x" }, now), community, "сміття замість складу — теж");
const withCards = (cards) => async (url, init) => url.endsWith("/event_cards_by_ids")
  ? (assert.deepEqual(JSON.parse(init.body), { p_ids: [base.id] }), cards()) : detailsOk(url);
globalThis.fetch = withCards(() => new Response(JSON.stringify([{ id: base.id, artists: lineup }])));
assert.ok((await (await eventResponse(base.id, env)).text()).includes('href="/a/d4000000-0000-4000-8000-000000000001">Гурт &lt;b&gt;</a>'), "склад приходить з картки");
for (const cards of [() => new Response("boom", { status: 500 }), () => { throw new Error("мережа"); }, () => new Response(JSON.stringify([{ id: base.id }]))]) {
  globalThis.fetch = withCards(cards);
  const page = await eventResponse(base.id, env);
  assert.ok(page.status === 200 && !(await page.text()).includes("Хто виступає"), "збій картки чи подія без складу — сторінка як була");
}
// Групи «Йдемо разом» на афішу (критика сайту 12.11): спершу приєднатися до наявної, свою — у застосунку.
const groups = [
  { id: "c5000000-0000-4000-8000-000000000001", starts_at: "2026-10-04T15:30:00Z", time_zone: "Europe/Kyiv", meet_note: "Біля <входу>", capacity: 4, attendee_count: 1 },
  { id: "javascript:alert(1)", starts_at: "2026-10-04T15:30:00Z", capacity: 4 },
];
const together = eventPage({ ...afisha, offers, companions: groups }, now);
assert.ok(together.includes('id="card-company"') && together.includes(">Уже шукають компанію · 1</h2>"), "шторка з числом груп; лише uuid");
assert.ok(together.includes('<a class="card-row" href="/e/c5000000-0000-4000-8000-000000000001">') && together.includes("Біля &lt;входу&gt;")
  && together.includes("вільно 3 місця"), "група веде на свою сторінку, примітка екранована, скільки вільно");
assert.ok(together.includes('popovertarget="card-company"') && together.includes("<small>1 шукає компанію</small>") && together.includes('data-lock="company">'),
  "рядок картки веде до груп, «Зібрати свою групу» — шторка застосунку");
const lonely = eventPage({ ...afisha, offers }, now);
assert.ok(!lonely.includes("Уже шукають") && !lonely.includes("card-company") && lonely.includes('data-lock="company">'), "без груп — шторка, як було");
assert.ok(!eventPage({ ...base, companions: groups }, now).includes("Уже шукають"), "у кімнати людей груп нема");
// eventResponse бере справжній годинник: афіша — у майбутньому, інакше вона минула й груп не показує.
const soon = { ...afisha, starts_at: new Date(Date.now() + 3 * 864e5).toISOString(), ends_at: new Date(Date.now() + 3 * 864e5 + 2 * 36e5).toISOString() };
globalThis.fetch = async (url) => new Response(url.endsWith("/event_details") ? JSON.stringify([soon]) : url.endsWith("/companions") ? JSON.stringify(groups) : "{}");
assert.ok((await (await eventResponse(base.id, env)).text()).includes("Уже шукають компанію · 1"), "групи приходять з companions");
globalThis.fetch = async (url) => url.endsWith("/companions") ? new Response("boom", { status: 500 }) : new Response(url.endsWith("/event_details") ? JSON.stringify([soon]) : "{}");
const failed = await eventResponse(base.id, env);
assert.ok(failed.status === 200 && !(await failed.text()).includes("Уже шукають"), "збій груп — сторінка без блоку");

// Промокод (docs/promo-pins-2026-11.md): рядок-корінець із «Скопіювати» над діями, скрипт — лише з ним; на минулій,
// скасованій і без коду — нема.
const promoted = eventPage({ ...afisha, category: "music", promo_code: "PORIAD15", promo_note: "−15% на квитки <b>", promo_until: afisha.starts_at }, now);
assert.ok(promoted.includes('<div class="ticket promo cat-music"><div class="face"><small>Промокод</small>'), "корінець кольору жанру");
assert.ok(promoted.includes("<b>PORIAD15</b> · −15% на квитки &lt;b&gt;</p>"), "код і що дає, текст екранований");
assert.ok(promoted.includes('data-promo="PORIAD15" data-event=') && promoted.includes("Скопіювати</button>"));
assert.ok(promoted.indexOf("data-promo=") > promoted.indexOf('class="card-rows"') && promoted.indexOf("data-promo=") < promoted.indexOf('class="card-bar"'), "під рядками, над панеллю з квитками");
assert.ok(promoted.includes('<script type="module" src="/js/promo.js?v=60"></script>'), "кнопка — файлом з домену, без inline");
assert.ok(eventPage({ ...base, promo_code: "PORIAD15" }, now).includes("<b>PORIAD15</b></p>"), "без «що дає» — лише код, і на події від людей");
for (const [why, e, at] of [["без коду", afisha, now], ["минула", { ...afisha, promo_code: "X1" }, new Date("2026-10-05T00:00:00Z")],
  ["скасована", { ...afisha, promo_code: "X1", status: "cancelled" }, now]]) {
  const page = eventPage(e, at);
  assert.ok(!page.includes("data-promo") && !page.includes("promo.js"), why);
}

console.log("event ok");

// Поріг «Зберемо — проведемо» (docs/gathering.md): блок, квиточки місць і стани.
{
  const gather = { ...base, approval_required: false, gather_min: 6, gather_by: "2026-10-03T16:00:00Z", gather_state: "gathering", category: "games" };
  const page = eventPage(gather, now);
  assert.ok(page.includes("Відбудеться, якщо збереться 6"));
  assert.ok(page.includes("data-gather-sub>Вже 5 · ще 1 до "), "скільки бракує і до коли");
  assert.equal((page.match(/<i class="on"><\/i>/g) ?? []).length, 5, "зайняті місця квиточками");
  assert.ok(page.includes('class="gather cat-games"'), "колір жанру");
  assert.ok(eventPage({ ...gather, gather_state: "gathered" }, now).includes("Набралось — подія відбудеться"));
  const unmet = eventPage({ ...gather, gather_state: "unmet", status: "cancelled" }, now);
  assert.ok(unmet.includes("Не набралось 6 людей — подію скасовано.") && !unmet.includes("data-gather="), "не набралось — лише оголошення");
  assert.ok(!eventPage(base, now).includes("data-gather="), "звичайна подія без блоку");
  assert.ok(eventPage({ ...gather, attendee_count: 0 }, now).includes("data-gather-sub>Ще 6 до "), "без учасників — без «Вже 0»");
}
