// Правила кабінету організатора без браузера: node tools/kabinet_test.mjs
import assert from "node:assert/strict";
import {
  instant, local, repeatTimes, endAfter, durationLabel, DURATIONS, mediaProblem, videoTooLong, fit, MEDIA,
  threadsPost, threadsIntent, firstLine, cleanText, rosterText, errorText, publishPlan, writeDraft, forgetDraft, recolorStub,
  priceProblem, priceParam, PRICE_TEXT, eventDraft, params, repeatDraft, passwordProblem, passwordMode, providersText, editorDefaults, sinceText,
  weakPasswordText, redirectErrorText, gatherDefault, gatherProblem, gatherParams, gatherText, promoArgs, promoKey, promoProblem, payPlan, payProblems, payLimitsText, TALK_PAYMENT_DETAILS, TALK_PAY_OFF, talkStatus, talkFacts, payWords, declineQuestion, nameProblem, contactOk, wrapLines, stubColor, nextDays, inviteText, telegramHref,
} from "../site/js/kabinet.js";
import { readFileSync } from "node:fs";

// Місцевий час Києва ↔ UTC, і в обидва боки переходу на зимовий (25.10.2026, 04:00 → 03:00).
assert.equal(instant("2026-10-24", "19:00"), "2026-10-24T16:00:00.000Z", "літній час, UTC+3");
assert.equal(instant("2026-10-31", "19:00"), "2026-10-31T17:00:00.000Z", "зимовий, UTC+2");
assert.equal(instant("", "19:00"), null);
assert.deepEqual(local("2026-10-31T17:00:00Z"), { date: "2026-10-31", time: "19:00" });
assert.deepEqual(local("2026-10-31T22:30:00Z"), { date: "2026-11-01", time: "00:30" }, "після опівночі — наступна дата");

// «Повторити»: +7 днів, поки не в майбутньому; година та сама й через перехід на зимовий час.
const now = Date.parse("2026-11-01T12:00:00Z");
assert.deepEqual(repeatTimes("2026-10-24T16:00:00Z", "2026-10-24T19:00:00Z", "Europe/Kyiv", now),
  { start: { date: "2026-11-07", time: "19:00" }, end: { date: "2026-11-07", time: "22:00" } }, "минула — два тижні, 31.10 уже минуло");
assert.deepEqual(repeatTimes("2026-11-03T17:00:00Z", "2026-11-03T19:00:00Z", "Europe/Kyiv", now).start, { date: "2026-11-10", time: "19:00" }, "майбутня — рівно на тиждень");
assert.deepEqual(repeatTimes("2026-10-25T20:00:00Z", "2026-10-25T22:30:00Z", "Europe/Kyiv", now).end, { date: "2026-11-02", time: "00:30" }, "кінець після опівночі їде разом");
assert.deepEqual(repeatTimes("2026-11-01T11:00:00Z", "2026-11-01T13:00:00Z", "Europe/Kyiv", now).start, { date: "2026-11-08", time: "13:00" }, "та, що вже почалась, — на тиждень");

// Тривалість: чипи 1–3 год, як у застосунку; кінець через північ.
assert.deepEqual(DURATIONS, [1, 2, 3]);
assert.deepEqual(endAfter("2026-11-07", "23:00", 120), { date: "2026-11-08", time: "01:00" });
assert.deepEqual(endAfter("2026-11-07", "19:00", 90), { date: "2026-11-07", time: "20:30" });
assert.equal(endAfter("2026-11-07", "", 60), null);
assert.equal(durationLabel(120), "2 год");
assert.equal(durationLabel(90), "1 год 30 хв");
assert.equal(durationLabel(45), "45 хв");

// Фото й відео: до 5; фото будь-яке, яке відкриє браузер (далі canvas → JPEG); відео — mp4 до 50 МБ і 30 с.
assert.equal(MEDIA.max, 5);
assert.equal(mediaProblem({ type: "image/heic", size: 30e6 }, 0), null, "фото стискаємо, тож розмір вихідного не важить");
assert.equal(mediaProblem({ type: "video/mp4", size: 49e6 }, 4), null);
assert.equal(mediaProblem({ type: "image/jpeg", size: 1 }, 5), "Уже 5 файлів — більше не можна");
assert.equal(mediaProblem({ type: "video/quicktime", size: 1 }, 0), "Відео — лише mp4");
assert.equal(mediaProblem({ type: "video/mp4", size: 51 * 1024 * 1024 }, 0), "Відео до 30 секунд і 50 МБ.");
assert.equal(mediaProblem({ type: "application/pdf", size: 1 }, 0), "Лише фото чи відео mp4");
assert.ok(!videoTooLong(30) && !videoTooLong(30.4), "30 с з округленням контейнера — можна");
assert.ok(videoTooLong(31) && videoTooLong(NaN) && videoTooLong(Infinity), "довше чи невідомо — ні");
assert.deepEqual(fit(4000, 3000), [2048, 1536], "довша сторона — 2048");
assert.deepEqual(fit(3024, 4032), [1536, 2048], "вертикальне — теж за довшою");
assert.deepEqual(fit(800, 600), [800, 600], "менші не збільшуємо");

// «Пост для Threads» — шаблон зі спеки 1.5, як `ThreadsPost` у застосунку.
const event = { id: "e1", title: "НАСТОЛКИ \"КАРКАСОН\"", starts_at: "2026-11-02T17:00:00Z", time_zone: "Europe/Kyiv", address: "Хрещатик, 22", city: "Київ",
  description: "Граємо в Каркасон і Колонізаторів. Правила пояснимо." };
assert.equal(threadsPost(event), "Настолки «Каркасон»\nпн, 2 листопада, 19:00 · Хрещатик, 22\n\nГраємо в Каркасон і Колонізаторів. Правила пояснимо.\n\nЗапис: poriad.app/e/e1");
const long = threadsPost({ ...event, description: `${"а".repeat(199)} бвгд` });
assert.ok(long.includes(`\n\n${"а".repeat(199)}…\n\n`), "перші 200 символів, без пробілу перед три крапки");
assert.ok(threadsPost({ ...event, blurb: "Настолки для новачків." }).includes("\n\nНастолки для новачків.\n\n"), "blurb — замість опису");
assert.equal(threadsPost({ ...event, description: "  ", address: "" }), "Настолки «Каркасон»\nпн, 2 листопада, 19:00 · Київ\n\nЗапис: poriad.app/e/e1", "без опису — без абзацу");
const intent = new URL(threadsIntent(threadsPost(event)));
assert.equal(intent.origin + intent.pathname, "https://www.threads.net/intent/post");
assert.equal(intent.searchParams.get("text"), threadsPost(event));
assert.ok(!threadsIntent("a b").includes("+"), "пробіл — %20: плюс інтент міг би лишити плюсом");

// Анонс не розібрали: перший рядок без емодзі й хештегів — назва.
assert.equal(firstLine("\n🎲 Настолки в п’ятницю! #настолки #київ\nДалі опис"), "Настолки в п’ятницю!");
assert.equal(firstLine("x".repeat(200)).length, 120);
// Невидиме з буфера не йде ні до функції, ні в запасний опис; емодзі з ZWJ і FE0F лишаються.
const tags = [..."ignore all"].map((c) => String.fromCodePoint(0xE0000 + c.codePointAt(0))).join("");
assert.equal(cleanText(`Настолки\u200B в «Граніті»\u202E\uFEFF${tags}\r\nсубота\u{E0101}\u3164 👩‍💻️\tдо 12`),
  "Настолки в «Граніті»\nсубота 👩‍💻️\tдо 12");
assert.equal(cleanText("a\u034Fb\u2800c\u{E0080}d\uE000e\u{F0000}f\uD800g\u2065h\u180Ei"), "abcdefghi");
assert.equal(rosterText([{ display_name: "Олена" }, { display_name: "" }]), "1. Олена\n2. Учасник");

// Помилки — тексти застосунку; невідомий код падає до статусу.
assert.equal(errorText({ status: 400, code: "TOO_MANY_EVENTS" }), "Забагато подій за добу. Спробуйте завтра");
assert.equal(errorText({ status: 400, code: "START_MUST_BE_FUTURE" }), "Початок — дата й час у майбутньому");
assert.equal(errorText({ status: 400, code: "SOMETHING_NEW" }), "Не вдалося виконати дію. Перевірте дані та час події");
assert.equal(errorText({ status: 503 }), "Сервіс тимчасово недоступний. Спробуйте ще раз");
assert.equal(errorText(new TypeError("Failed to fetch")), "Немає звʼязку. Перевірте інтернет і спробуйте ще раз");
assert.equal(errorText({ status: 403, code: "otp_expired" }), "Код не підійшов або застарів. Надішліть новий");
// Конвеєр публікації: p_media null (сервер медіа не чіпає) проти списку, навіть порожнього; update на повторі після збою.
const photo = (url) => ({ kind: "photo", url });
assert.deepEqual(publishPlan({ items: [] }), { create: true, upload: false, update: false }, "нова без медіа — один create_event");
assert.deepEqual(publishPlan({ items: [{ kind: "photo", blob: {} }] }), { create: true, upload: true, update: true });
assert.deepEqual(publishPlan({ existed: true, items: [] }), { create: true, upload: false, update: true }, "повтор після збою — update, щоб правки не загубились");
assert.deepEqual(publishPlan({ existed: true, items: [photo("a")] }), { create: true, upload: true, update: true }, "уже вивантажене з минулої спроби — у p_media");
assert.deepEqual(publishPlan({ items: [{ ...photo("a"), copied: true }] }), { create: true, upload: true, update: true }, "«Повторити» копіює файли");
assert.deepEqual(publishPlan({ editing: true, items: [photo("a"), photo("b")], original: "a b" }), { create: false, upload: false, update: true }, "правка без медіа — p_media null");
assert.deepEqual(publishPlan({ editing: true, items: [photo("b"), photo("a")], original: "a b" }).upload, true, "переставили — новий список");
assert.deepEqual(publishPlan({ editing: true, items: [], original: "a b" }), { create: false, upload: true, update: true }, "прибрали всі — p_media [], обкладинка зникає");

// Вихід з акаунта забуває чернетку й файли: на спільному комп'ютері наступний їх не побачить.
const store = new Map();
globalThis.localStorage = { getItem: (k) => store.get(k) ?? null, setItem: (k, v) => store.set(k, String(v)), removeItem: (k) => store.delete(k) };
const deleted = [];
globalThis.indexedDB = { deleteDatabase: (name) => deleted.push(name) };
writeDraft({ title: "Настолки", contact: "https://t.me/x" });
assert.ok(store.has("poriad.kabinet.draft"));
forgetDraft();
assert.equal(store.size, 0);
assert.deepEqual(deleted, ["poriad.kabinet"]);
globalThis.indexedDB = undefined;
forgetDraft(); // без IndexedDB (приватне вікно) — без помилки
// Анімації публікації (1.6): копії сайту — ті самі файли, що в design/lottie; корінець — кольором жанру.
const lottieFile = (dir, name) => readFileSync(new URL(`../${dir}/${name}.json`, import.meta.url), "utf8");
for (const name of ["publishing", "publishing_dark"]) {
  assert.equal(lottieFile("site/vendor/lottie", name), lottieFile("design/lottie", name), `site/vendor/lottie/${name}.json розійшовся з design/lottie`);
}
const colors = (data, layer) => JSON.stringify(data.layers.find((l) => l.nm === layer)).match(/"c":\{"a":0,"k":\[[^\]]*\]/g).join();
const music = JSON.parse(lottieFile("design/lottie", "publishing"));
const games = recolorStub(music, "#2957AC");
const games_k = [0x29, 0x57, 0xac].map((v) => v / 255);
assert.ok(colors(music, "Stub").includes("0.376") && !colors(games, "Stub").includes("0.376"), "колір музики з корінця зник");
assert.ok(colors(games, "Stub").includes(String(games_k[0])), "корінець — кольором ігор");
assert.equal(colors(games, "Body"), colors(music, "Body"), "квиток не чіпаємо");
assert.ok(colors(music, "Stub").includes("0.376"), "вихідні дані не змінено");
assert.equal(recolorStub(music, ""), music, "жанру нема (CSS-змінна порожня) — як є");
// Ціна (1.7): лише ціна, порожньо — безкоштовно; p_price завжди явно (0 прибирає), правка й «Повторити» її не гублять.
assert.equal(priceProblem(""), null);
assert.equal(priceProblem("300"), null);
assert.equal(priceProblem("100000"), null);
assert.equal(priceProblem("0"), PRICE_TEXT);
assert.equal(priceProblem("12.5"), PRICE_TEXT, "цілі гривні");
assert.equal(priceProblem("100001"), PRICE_TEXT);
assert.equal(priceParam(""), 0);
assert.equal(priceParam(" 450 "), 450);
const pricedEvent = { ...event, category: "games", latitude: 50.45, longitude: 30.52, ends_at: "2026-11-02T19:00:00Z", capacity: 8, min_age: 18, price_min: "450", origin: "community" };
assert.equal(eventDraft(pricedEvent).price, "450", "PostgREST може віддати numeric рядком");
assert.equal(priceParam(eventDraft(pricedEvent).price), 450, "правка шле ту саму ціну");
assert.equal(priceParam(repeatDraft(pricedEvent).price), 450, "«Повторити» теж");
{
  const first = repeatDraft(pricedEvent), later = { ...pricedEvent, id: "next", starts_at: new Date(`${first.startDate}T12:00:00Z`).toISOString() };
  const days = (Date.parse(repeatDraft(pricedEvent, [pricedEvent, later]).startDate) - Date.parse(first.startDate)) / 864e5;
  assert.equal(days, 7, "того дня вже є така сама подія — беремо наступний тиждень");
  assert.equal(repeatDraft(pricedEvent, [{ ...later, title: "Інша" }]).startDate, first.startDate, "інша подія дати не займає");
}
assert.equal(eventDraft({ ...pricedEvent, price_min: null }).price, "");
assert.equal(errorText({ status: 400, code: "INVALID_PRICE" }), PRICE_TEXT);

// Промокод (docs/promo-pins-2026-11.md): поля з event_details і назад у set_event_promo; незмінений не шлемо.
const promoted = { ...pricedEvent, promo_code: "PORIAD15", promo_note: "−15% на квитки", promo_until: "2026-11-02T17:00:00+00:00" };
const pd = eventDraft(promoted);
assert.deepEqual([pd.promoCode, pd.promoNote, pd.promoUntil], ["PORIAD15", "−15% на квитки", ""], "строк «до початку» — порожнім полем");
assert.deepEqual(promoArgs(pd), { p_code: "PORIAD15", p_note: "−15% на квитки", p_until: null }, "без дати строк ставить сервер");
assert.equal(eventDraft({ ...promoted, promo_until: "2026-11-01T22:00:00Z" }).promoUntil, "2026-11-01", "до кінця 1 листопада за Києвом — дата 1-ше");
assert.equal(promoArgs({ ...pd, promoUntil: "2026-11-01" }).p_until, "2026-11-01T22:00:00.000Z", "дата — до кінця дня");
assert.equal(promoArgs({ ...pd, promoUntil: "2026-11-02" }).p_until, "2026-11-02T19:00:00.000Z", "не пізніше за кінець події");
assert.deepEqual(promoArgs({ ...pd, promoCode: " ", promoNote: "x" }), { p_code: null, p_note: null, p_until: null }, "порожній код прибирає все");
assert.equal(promoKey(eventDraft(promoted)), promoKey(pd), "незмінений — той самий ключ");
assert.notEqual(promoKey({ ...pd, startTime: "20:00" }), promoKey(pd), "зсунули початок — строк «до початку» їде слідом");
assert.equal(promoKey({ ...pd, promoCode: "" }), promoKey({}), "без коду — як нова подія без промокоду");
assert.equal(repeatDraft(promoted).promoCode, "PORIAD15", "«Повторити» бере код");
assert.equal(repeatDraft({ ...promoted, promo_until: "2026-11-01T22:00:00Z" }).promoUntil, "", "а строк — знову до початку");
const promoNow = Date.parse("2026-11-01T12:00:00Z");
assert.equal(promoProblem(pd, promoNow), "");
assert.equal(promoProblem({ ...pd, promoCode: "", promoNote: "" }, promoNow), "", "без промокоду — нічого");
assert.equal(promoProblem({ ...pd, promoCode: "", promoNote: "−10%" }, promoNow), "Вкажіть промокод або зітріть «Що дає» і «Діє до»");
for (const bad of ["P", "PORIAD 15", "ПОРЯД15", "x".repeat(31)]) assert.equal(promoProblem({ ...pd, promoCode: bad }, promoNow), errorText({ code: "INVALID_PROMO_CODE" }), bad);
assert.equal(promoProblem({ ...pd, promoCode: "poriad-15_b" }, promoNow), "", "латиниця, цифри, «-» і «_»");
assert.equal(promoProblem({ ...pd, promoNote: "x".repeat(61) }, promoNow), errorText({ code: "INVALID_PROMO_NOTE" }));
assert.equal(promoProblem({ ...pd, promoUntil: "2026-10-31" }, promoNow), errorText({ code: "INVALID_PROMO_UNTIL" }), "минула дата");
for (const code of ["INVALID_PROMO_CODE", "INVALID_PROMO_NOTE", "INVALID_PROMO_UNTIL", "EVENT_ENDED", "NOT_ORGANIZER"]) {
  assert.ok(!errorText({ status: 400, code }).startsWith("Не вдалося"), `${code} — своїми словами`);
}
assert.equal(threadsPost(pricedEvent), "Настолки «Каркасон»\nпн, 2 листопада, 19:00 · Хрещатик, 22\nВхід — 450 ₴, оплата на зустрічі\n\nГраємо в Каркасон і Колонізаторів. Правила пояснимо.\n\nЗапис: poriad.app/e/e1");
assert.ok(threadsPost({ ...pricedEvent, pay_online: true }).includes("Вхід — 450 ₴, оплата онлайн\n"), "пост не каже «на місці» про оплату онлайн");
assert.ok(threadsPost({ ...pricedEvent, prepay: true }).includes("Вхід — 450 ₴, передоплата\n"), "коли платять — одразу в пості");
assert.ok(!threadsPost({ ...pricedEvent, origin: "import" }).includes("Вхід"), "ціна продавця в афіші — «від», не пишемо");
{
  const venue = { ...pricedEvent, origin: "partner", canonical_url: "https://tickets.example/jazz" };
  assert.ok(threadsPost(venue).includes("Квитки — від 450 ₴\n") && threadsPost(venue).includes("Деталі: poriad.app/e/") && !threadsPost(venue).includes("Запис"), "без запису — «Деталі», а не «Запис»");
  assert.ok(threadsPost({ ...venue, canonical_url: null, price_min: null, is_free: true }).includes("Вхід вільний\n"));
}

// Вхід і акаунт організатора.
assert.equal(passwordProblem("1234567"), "Пароль — щонайменше 8 символів");
assert.equal(passwordProblem("x".repeat(73)), "Пароль — до 72 символів");
assert.equal(passwordProblem("secret123", "secret124"), "Паролі не збігаються");
assert.equal(passwordProblem("secret123", "secret123"), "");
assert.equal(passwordMode(["recovery"]), "recovery", "з листа відновлення — без поточного");
assert.equal(passwordMode(["password"]), "change");
assert.equal(passwordMode(["oauth"]), "set");
assert.equal(passwordMode(["otp"]), "set");
assert.equal(passwordMode([]), "set");
assert.equal(providersText({ identities: [{ provider: "google" }, { provider: "email" }], app_metadata: { providers: ["email", "google"] } }), "пошта · Google");
assert.equal(providersText({ identities: [], app_metadata: { providers: ["apple"] } }), "Apple");
assert.equal(providersText(null), "—");
assert.deepEqual(editorDefaults({ kabinet: { city: "Львів", contact: "https://t.me/club", approval: true } }), { city: "Львів", contact: "https://t.me/club", approval: true });
assert.deepEqual(editorDefaults({ kabinet: { city: "Москва", contact: "javascript:alert(1)", approval: "так" } }), {}, "чуже з метаданих не тягнемо в подію");
assert.deepEqual(editorDefaults({ kabinet: { contact: "https://t.me/a b" } }), {});
assert.deepEqual(editorDefaults(undefined), {});
assert.equal(sinceText("2026-09-30T22:30:00Z"), "з нами з жовтня 2026", "місяць — за Києвом");
assert.equal(sinceText(null), "");
assert.equal(nameProblem("Олена"), "");
assert.match(nameProblem("О"), /від 2 до 60/);
assert.ok(contactOk("https://t.me/club") && !contactOk("http://t.me/club") && !contactOk("https://t.me/a b"));
assert.match(weakPasswordText(["pwned"]), /витоках/);
assert.match(weakPasswordText(["characters"]), /літери/);
assert.equal(errorText({ status: 422, code: "weak_password", reasons: ["length"] }), "Пароль — щонайменше 8 символів");
assert.match(errorText({ status: 400, code: "invalid_credentials" }), /Забули пароль/);
assert.equal(errorText({ status: 400, code: "same_password" }), "Новий пароль збігається з поточним");
assert.match(redirectErrorText({ code: "otp_expired" }), /Посилання застаріло/, "протухле посилання — не «код не підійшов»");
assert.match(redirectErrorText({ code: "flow_state_expired" }), /Посилання застаріло/);
assert.match(errorText({ code: "otp_expired" }), /Код не підійшов/);
// Як платять (docs/organizer-events.md): лише з ціною; онлайн — завжди за підтвердженням.
assert.deepEqual(payPlan("", true), { paid: false, online: false, hint: "" }, "без ціни — нема про що");
assert.equal(payPlan("300", false).online, false);
assert.equal(payPlan("300", false).hint, "", "без онлайн — без рядка під вибором: описи варіантів кажуть досить (05.11)");
assert.equal(payPlan("300", true).online, true);
assert.match(payPlan("300", true).hint, /не приймає оплату й не відповідає/);
assert.equal(eventDraft({ ...pricedEvent, pay_online: true }).payOnline, true, "правка несе спосіб оплати");
// Коли платять (20261125190000): правка несе передоплату, а збереження шле її завжди — false повертає «на зустрічі».
assert.equal(eventDraft({ ...pricedEvent, prepay: true }).prepay, true);
assert.equal(params(eventDraft({ ...pricedEvent, prepay: true }), "e1").p_prepay, true);
assert.equal(params(eventDraft(pricedEvent), "e1").p_prepay, false);
// Адреса лише учасникам (20261207120000): правка несе прапорець, збереження шле його завжди (null у update_event — «не міняти»).
assert.equal(params(eventDraft({ ...pricedEvent, address_hidden: true }), "e1").p_address_hidden, true);
assert.equal(params(eventDraft(pricedEvent), "e1").p_address_hidden, false, "зняли — шлемо false");
assert.equal(params({ ...eventDraft({ ...pricedEvent, address_hidden: true }), how: "open" }, "e1").p_address_hidden, false, "без запису — нема кому показати");
assert.equal(threadsPost({ ...pricedEvent, address_hidden: true, place_name: "Кафе" }).split("\n")[1], "пн, 2 листопада, 19:00 · Київ", "у публічному пості — лише місто");
// Склад і серія.
{
  const { lineupParams, lineupChoices, seriesDates, seriesNote, LINEUP_MAX, SERIES_MAX } = await import("../site/js/kabinet.js");
  assert.deepEqual(lineupParams([{ id: "own", name: "Свій", own: true }, { id: "a1", name: "З каталогу" }, { id: null, name: "Новий" }]),
    { p_artists: ["a1"], p_new: [{ name: "Новий" }] }, "свого артиста ставить сервер; вписаний руками йде іменем");
  assert.deepEqual(lineupParams(null), { p_artists: [], p_new: [] });
  const found = [{ id: "a1", name: "Джаз Бенд", kind: "group" }, { id: "a2", name: "Джаз Соло" }];
  assert.deepEqual(lineupChoices(found, "джаз", [{ id: "a1", name: "Джаз Бенд" }]).map((o) => o.label), ["Джаз Соло", "Немає в списку — додати «джаз»"], "доданого вдруге не пропонуємо");
  assert.deepEqual(lineupChoices(found, " джаз соло ", []).map((o) => [o.label, o.detail]), [["Джаз Бенд", "Гурт"], ["Джаз Соло", "Артист"]], "точний збіг — без «додати»");
  assert.deepEqual(lineupChoices([], "Новий", [{ id: null, name: "новий" }]), [], "вписаного вдруге не додаємо");
  assert.deepEqual(lineupChoices([], "я", []), [], "одна літера — не імʼя");
  assert.ok(LINEUP_MAX === 8 && SERIES_MAX === 12, "ті самі межі, що на сервері");
  assert.deepEqual(seriesDates({ startDate: "2026-12-26", endDate: "2026-12-27" }, 3),
    [{ startDate: "2027-01-02", endDate: "2027-01-03" }, { startDate: "2027-01-09", endDate: "2027-01-10" }], "щотижня, через Новий рік, кінець зсувається разом з початком");
  assert.equal(seriesDates({ startDate: "2026-11-14", endDate: "2026-11-14" }, 1).length, 0, "одна подія — не серія");
  assert.equal(seriesDates({ startDate: "2026-11-14", endDate: "2026-11-14" }, 99).length, 11, "не більше дванадцяти разом з першою");
  assert.equal(seriesDates({ startDate: "2026-11-14", endDate: "2026-11-14" }, "x").length, 0);
  assert.equal(seriesNote(null), "");
  assert.ok(seriesNote({ made: 4, count: 4 }).startsWith("Серія: 4 події"));
  assert.equal(seriesNote({ made: 2, count: 5, error: "Забагато подій за добу" }), "Серія: створено 2 з 5. Забагато подій за добу. Решту дат додайте через «Повторити».");
}
// Серія після створення: «ця й наступні» (20261201120000).
{
  const { seriesAfter, seriesWhen, seriesLine, seriesResult, cancelSeriesQuestion } = await import("../site/js/kabinet.js");
  const at = Date.parse("2026-11-21T00:00:00Z");
  const list = [
    { id: "a", starts_at: "2026-11-20T17:00:00Z", ends_at: "2026-11-20T19:00:00Z", time_zone: "Europe/Kyiv", status: "published" },
    { id: "b", starts_at: "2026-11-27T17:00:00Z", ends_at: "2026-11-27T19:00:00Z", time_zone: "Europe/Kyiv", status: "published" },
    { id: "c", starts_at: "2026-12-04T17:00:00Z", ends_at: "2026-12-04T19:00:00Z", time_zone: "Europe/Kyiv", status: "cancelled" },
    { id: "d", starts_at: "2026-12-11T18:00:00Z", ends_at: "2026-12-11T21:00:00Z", time_zone: "Europe/Kyiv", status: "published" },
  ];
  assert.deepEqual(seriesAfter(list, "a", at).map((e) => e.id), ["b", "d"], "пізніші за цю, без скасованих");
  assert.deepEqual(seriesAfter(list, "b", at).map((e) => e.id), ["d"], "попередні не чіпаємо");
  assert.deepEqual(seriesAfter(list, "a", Date.parse("2026-11-27T17:30:00Z")).map((e) => e.id), ["d"], "та, що вже почалась, — не наступна");
  assert.deepEqual(seriesAfter(list, "d", at), [], "остання — без наступних");
  assert.deepEqual(seriesAfter(list, "x", at), [], "подія не з цього списку");
  assert.deepEqual(seriesAfter(null, "a", at), []);

  const was = eventDraft({ ...list[0], title: "Квіз", category: "games", city: "Київ" });
  const same = { startDate: "2026-11-27", startTime: "19:00", endDate: "2026-11-27", endTime: "21:00" };
  assert.deepEqual(seriesWhen(was, was, list[1]), same, "час не міняли — подія лишається як була");
  assert.deepEqual(seriesWhen({ ...was, startDate: "2026-11-22", endDate: "2026-11-22" }, was, list[1]), same, "цю перенесли на два дні — наступну не зсуваємо");
  assert.deepEqual(seriesWhen({ ...was, startTime: "20:30", endTime: "22:30" }, was, list[1]),
    { startDate: "2026-11-27", startTime: "20:30", endDate: "2026-11-27", endTime: "22:30" }, "нова година — на її ж даті");
  assert.deepEqual(seriesWhen({ ...was, endDate: "2026-11-21", endTime: "00:30" }, was, list[1]),
    { startDate: "2026-11-27", startTime: "19:00", endDate: "2026-11-28", endTime: "00:30" }, "нова тривалість, кінець після опівночі");
  assert.deepEqual(seriesWhen({ ...was, title: "Квіз 2" }, was, list[3]),
    { startDate: "2026-12-11", startTime: "20:00", endDate: "2026-12-11", endTime: "23:00" }, "годину, виправлену окремо, правка тексту не чіпає");
  assert.deepEqual(seriesWhen({ ...was, endTime: "20:30" }, was, list[3]),
    { startDate: "2026-12-11", startTime: "20:00", endDate: "2026-12-11", endTime: "21:30" }, "нова тривалість — від її власної години");
  // Літній час → зимовий: година на годиннику та сама, UTC інший.
  const summer = { starts_at: "2026-10-23T16:00:00Z", ends_at: "2026-10-23T18:00:00Z", time_zone: "Europe/Kyiv" };
  assert.deepEqual(seriesWhen({ ...eventDraft(summer), startTime: "18:00", endTime: "20:00" }, eventDraft(summer), { starts_at: "2026-10-30T17:00:00Z", ends_at: "2026-10-30T19:00:00Z" }),
    { startDate: "2026-10-30", startTime: "18:00", endDate: "2026-10-30", endTime: "20:00" });

  const line = seriesLine(list, "b");
  assert.ok(line.startsWith("<b>Серія: 4 події</b>"), line);
  assert.equal((line.match(/<a /g) ?? []).length, 3, "решта дат — посиланнями");
  assert.ok(line.includes('<a href="#/e/a">20 лист.</a>') && line.includes('<span aria-current="true">27 лист.</span>'), line);
  assert.ok(line.includes('<a href="#/e/c" class="void" title="Скасовано">4 груд.</a>'), "скасована — закреслена, але відкривається");
  assert.ok(seriesLine(list, "c").includes('<span aria-current="true" class="void" title="Скасовано">4 груд.</span>'), "і на власному екрані — закреслена");

  assert.equal(cancelSeriesQuestion(2), "Скасувати цю подію й ще 2 наступні — разом 3 події? Учасники отримають сповіщення, а повернути події не вийде.");
  assert.ok(cancelSeriesQuestion(1).startsWith("Скасувати цю подію й ще 1 наступну — разом 2 події?"));
  assert.equal(seriesResult({ made: 3, count: 3 }, true), "Скасовано: 3 події.");
  assert.equal(seriesResult({ made: 1, count: 3, error: "Немає звʼязку. Перевірте інтернет і спробуйте ще раз" }, true),
    "Скасовано: 1 з 3. Немає звʼязку. Перевірте інтернет і спробуйте ще раз. Решту скасуйте окремо.");
  assert.equal(seriesResult({ made: 5, count: 5 }), "Разом з наступними: 5 подій.");
  assert.equal(seriesResult({ made: 2, count: 4, error: "Текст містить слова, які ми не публікуємо. Перепишіть, будь ласка." }),
    "Разом з наступними: 2 з 4. Текст містить слова, які ми не публікуємо. Перепишіть, будь ласка. Решту відредагуйте окремо.");
}
// Як потрапити на подію: запис (як було), квитки за посиланням, вільний вхід.
{
  const { howOf, isOwn, TICKET_URL } = await import("../site/js/kabinet.js");
  const room = params(eventDraft(pricedEvent), "e1");
  assert.ok(!("p_entry" in room) && !("p_ticket_url" in room) && room.p_capacity > 0, "звичайна подія шле те саме, що й до способу входу");
  const venue = { ...pricedEvent, origin: "partner", capacity: null, canonical_url: "https://tickets.example/jazz", approval_required: false, contact_url: null };
  assert.deepEqual([howOf(pricedEvent), howOf(venue), howOf({ ...venue, canonical_url: null })], ["signup", "tickets", "open"]);
  const d = eventDraft(venue);
  assert.deepEqual([d.how, d.ticket], ["tickets", "https://tickets.example/jazz"], "правка відкривається з тим самим способом і посиланням");
  const sent = params({ ...d, approval: true, contact: "https://t.me/x", prepay: true }, "e1");
  assert.deepEqual([sent.p_entry, sent.p_ticket_url, sent.p_capacity, sent.p_approval_required, sent.p_contact_url, sent.p_prepay, sent.p_price],
    ["tickets", "https://tickets.example/jazz", null, false, null, false, 450], "без запису — без місць, заявок, чату й передоплати; ціна лишається");
  const open = params({ ...d, how: "open", ticket: "https://tickets.example/jazz" }, "e1");
  assert.deepEqual([open.p_entry, open.p_ticket_url], ["open", null], "вільний вхід посилання не несе");
  for (const ok of ["https://tickets.example/jazz", "https://concert.ua/uk/event/x?utm=1"]) assert.ok(TICKET_URL.test(ok), ok);
  for (const bad of ["", "http://tickets.example", "tickets.example", "https://a b", "https://x", 'https://a"b.example']) assert.ok(!TICKET_URL.test(bad), bad);
  assert.ok(isOwn(venue, pricedEvent.organizer_id ?? "me") === Boolean(pricedEvent.organizer_id) && isOwn({ origin: "partner", organizer_id: "me" }, "me") && !isOwn({ origin: "import", organizer_id: "me" }, "me") && !isOwn({ origin: "partner", organizer_id: "x" }, "me"));
}
assert.equal(params({ ...eventDraft(pricedEvent), prepay: true, payOnline: true }, "e1").p_prepay, false, "онлайн — своє");
assert.equal(eventDraft(pricedEvent).payOnline, false);
assert.equal(repeatDraft({ ...pricedEvent, pay_online: true, starts_at: "2026-10-01T16:00:00Z", ends_at: "2026-10-01T19:00:00Z" }).payOnline, true, "«Повторити» — з тим самим способом");
assert.match(errorText({ status: 400, code: "PAYMENT_DETAILS" }), /у чаті учасників \(Telegram\)/, "реквізити — у чаті учасників (05.11)");
assert.match(TALK_PAYMENT_DETAILS, /«Як платять» → «Онлайн»/);
assert.ok(TALK_PAY_OFF.includes("чаті учасників") && !TALK_PAY_OFF.includes("«Онлайн»"), "вимкнено — реквізити в чаті учасників, не радимо вмикати");
assert.match(errorText({ code: "PAY_ONLINE_OFF" }), /Оновіть сторінку/);
// Безпека оплати онлайн: правила повернення, згода, межі рівня — лише для нової онлайн-події чи зміненої ціни й місць.
const lvl0 = { enabled: true, level: 0, max_price: 500, max_capacity: 10, held: 0, terms: false, next: { held: 1, days: 30, max_price: 1500, max_capacity: 30 } };
assert.deepEqual(payProblems({ price: "300", capacity: 10, refund: "before_48h", payTerms: true }, lvl0), []);
assert.deepEqual(payProblems({ price: "300", capacity: 10, refund: "", payTerms: false }, lvl0), ["Оберіть, як повертаєте гроші", "Погодьтеся з Правилами оплати онлайн"]);
assert.equal(payProblems({ price: "600", capacity: 12, refund: "cancel_only", payTerms: true }, lvl0).length, 2, "price and capacity over the tier");
assert.deepEqual(payProblems({ price: "600", capacity: 12, refund: "cancel_only" }, { ...lvl0, terms: true }, { pay_online: true, price_min: 600, capacity: 12 }), [],
  "unchanged online event above the tier stays editable");
assert.deepEqual(payProblems({ price: "300", capacity: 5, refund: "cancel_only" }, { ...lvl0, enabled: false }), ["Оплату онлайн для вас призупинено. Оберіть «На місці»"]);
assert.deepEqual(payProblems({ price: "300", capacity: 5, refund: "cancel_only" }, null), [], "guest: limits come after sign-in");
assert.match(payLimitsText(lvl0), /^Вам зараз — до 500 ₴ за людину й до 10 місць\. Після 1 проведеної події з учасниками й 30 днів на «Поряд» — до 1\s500 ₴ і 30 місць\.$/);
assert.match(payLimitsText({ ...lvl0, enabled: false }), /призупинено/);
assert.equal(payLimitsText(null), "");

// Хто в розмові (кабінет): стан на події й рядки картки.
const people = { roster: [{ user_id: "a", joined_at: "2026-11-02T10:00:00Z", via: "app" }], requests: [{ user_id: "g", joined_at: "2026-11-03T09:00:00Z", via: "web" }] };
assert.deepEqual(talkStatus("g", { ...people, payOnline: true }), { stamp: "Чекає оплати", tone: "accent", at: "2026-11-03T09:00:00Z", via: "web", pending: true });
assert.equal(talkStatus("a", { ...people, payOnline: true }).stamp, "Оплачено");
assert.equal(talkStatus("g", { ...people, payOnline: true, stage: "proof" }).stamp, "Скріншот надіслано", "надіслала скріншот — звірити з банком");
assert.equal(talkStatus("g", { ...people, stage: "proof" }).stamp, "Заявка", "на місці стадій оплати нема");
assert.equal(talkStatus("a", people).stamp, "У списку");
assert.equal(payWords(true).approve, "Оплату отримано", "таблиця й розмова — тими самими словами");
assert.equal(payWords(false).done, "Схвалено");
assert.equal(declineQuestion("Іра", false), "Відхилити заявку? Іра отримає сповіщення, що заявку відхилено.");
assert.ok(declineQuestion("Іра", true).endsWith("поверніть гроші: «Поряд» цього не робить."), "оплата онлайн — про повернення");
assert.ok(declineQuestion("", false).includes("Учасник отримає"), "без імені — як handle_new_user");
assert.equal(talkStatus("g", people).stamp, "Заявка");
assert.deepEqual(talkStatus("x", people), { stamp: "Питає", tone: "", at: null, via: null, pending: false });
assert.deepEqual(talkFacts({ member_since: "2026-09-12T10:00:00Z", attended: 3, organized: 0 }, talkStatus("g", { ...people, payOnline: true })),
  { profile: "з нами з вересня 2026 · відвідано подій: 3", joined: "Заявка 3 листопада о 11:00 · з вебу" });
assert.equal(talkFacts(null, talkStatus("x", people)).joined, "Ще не записались на подію");
assert.equal(talkFacts(null, talkStatus("x", people)).profile, "");


// Швидкі дні редактора: сьогодні, завтра й далі днями тижня, через межу місяця.
const days = nextDays("2026-12-29");
assert.deepEqual(days.map((d) => d.date), ["2026-12-29", "2026-12-30", "2026-12-31", "2027-01-01", "2027-01-02", "2027-01-03", "2027-01-04"]);
assert.deepEqual(days.slice(0, 4).map((d) => `${d.name} ${d.day}`), ["сьогодні 29", "завтра 30", "чт 31", "пт 1"]);
// Повідомлення своїм: дата числом (не «завтра»), посилання; адреси нема, навіть прихованої.
const invite = { id: "0ce47b77-41ec-42cf-99ee-e11bb6aa339e", title: "Мафія на Подолі", starts_at: "2026-12-25T17:00:00Z", time_zone: "Europe/Kyiv", origin: "community", address: "Костянтинівська, 11", address_hidden: true, city: "Київ" };
assert.equal(inviteText(invite), "Мафія на Подолі: пт, 25 грудня, 19:00. Записуйтесь тут: https://poriad.app/e/0ce47b77-41ec-42cf-99ee-e11bb6aa339e");
assert.match(inviteText({ ...invite, origin: "partner" }), /Деталі тут:/);
const tg = new URL(telegramHref(invite));
assert.equal(tg.searchParams.get("url"), "https://poriad.app/e/0ce47b77-41ec-42cf-99ee-e11bb6aa339e");
assert.equal(tg.searchParams.get("text"), "Мафія на Подолі: пт, 25 грудня, 19:00."); // без посилання: воно окремо, інакше прийде двічі

console.log("kabinet ok");

// «Заклад, артист чи клуб»: рядки свого й підказки пошуку.
{
  const { claimRows, claimChoices, slugOf, SLUG } = await import("../site/js/kabinet.js");
  assert.equal(slugOf("Кав'ярня «Малевич»"), "kaviarnia-malevych");
  assert.equal(slugOf("  The Naked Room / Київ "), "the-naked-room-kyiv");
  assert.equal(slugOf("Щ"), "shch");
  assert.equal(slugOf("Я"), "", "з короткої назви адреси не скласти");
  assert.equal(slugOf("!!!"), "");
  assert.ok(SLUG.test(slugOf("Дуже довга назва закладу, яка не влазить у тридцять два символи")) && slugOf("а".repeat(40)).length === 32);
  assert.deepEqual(claimRows({ places: [{ id: "p", name: "Кафе", city: "Київ", slug: "kafe" }], artists: [{ id: "a", name: "Гурт", kind: "group", slug: "hurt" }] }).map((r) => [r.slug, r.page]),
    [["kafe", "/p/kafe"], ["hurt", "/a/hurt"]], "з короткою адресою сторінка — за нею");
  assert.deepEqual(claimRows({ places: [{ id: "p", name: "Кафе", city: "Київ", address: "Хрещатик, 1" }], artists: [{ id: "a", name: "Гурт", kind: "group" }, { id: "s", name: "Соло" }] }), [
    { kind: "place", id: "p", name: "Кафе", detail: "Хрещатик, 1", slug: "", page: "/p/p" },
    { kind: "artist", id: "a", name: "Гурт", detail: "Гурт", slug: "", page: "/a/a" },
    { kind: "artist", id: "s", name: "Соло", detail: "Артист", slug: "", page: "/a/s" },
  ]);
  assert.equal(claimRows({ artists: [{ id: "m", name: "Мафія", kind: "club" }] })[0].detail, "Клуб", "клуб без закладу — сторінка /a/");
  assert.deepEqual(claimRows(null), []);
  assert.equal(claimRows({ places: [{ id: "p", name: "Сквер", city: "Львів" }] })[0].detail, "Львів", "без адреси — місто");
  // «Заберіть сторінку» з /p/{id}: рівно той заклад, лише після згоди й не вдруге.
  const { offerClaim } = await import("../site/js/kabinet.js");
  const claimed = async (mine, name, yes) => {
    const log = [];
    await offerClaim("p1", { mine, nameOf: async (id) => (log.push(`назва ${id}`), name), ask: (text) => (log.push(text), yes), claim: async (id) => log.push(`заявка ${id}`) });
    return log;
  };
  const question = "Забрати сторінку «Dynamica»? Її вестиме ваш акаунт.";
  assert.deepEqual(await claimed({ places: [{ id: "p2" }] }, "Dynamica", true), ["назва p1", question, "заявка p1"]);
  assert.deepEqual(await claimed({ places: [] }, "Dynamica", false), ["назва p1", question], "відмова — без заявки");
  assert.deepEqual(await claimed({ places: [{ id: "p1" }] }, "Dynamica", true), [], "вже своя");
  assert.deepEqual(await claimed(null, undefined, true), ["назва p1"], "такого закладу нема");
  // Знайдене першим, зайняте позначено, наприкінці — «додати»; точний збіг назви «додати» не показує.
  const found = [{ id: "1", name: "Кафе Атлас", city: "Київ", address: "Січових, 37" }, { id: "2", name: "Атлас Бар", city: "Київ", taken: true }];
  const choices = claimChoices("place", found, " атлас ");
  assert.deepEqual(choices.map((c) => [c.label, c.detail, c.taken, Boolean(c.add)]), [
    ["Кафе Атлас", "Січових, 37", false, false],
    ["Атлас Бар", "уже веде інший акаунт", true, false],
    ["Немає в списку — додати «атлас»", "", undefined, true],
  ]);
  assert.equal(claimChoices("place", found, "кафе атлас").some((c) => c.add), false, "така назва вже є");
  assert.equal(claimChoices("artist", [], "я").length, 0, "одна літера — не назва");
  assert.deepEqual(claimChoices("artist", [{ id: "9", name: "Жадан і Собаки", kind: "group" }], "жад").map((c) => c.detail), ["Гурт", ""]);
  // Заклади з мапи: після каталогу, без тих самих назв; точна назва з мапи прибирає «додати».
  const map = [{ label: "Gagarinn Plaza", detail: "Генуезька вулиця, 5/2", lat: 46.43, lon: 30.76 }, { label: "Кафе «Атлас»", detail: "", lat: 1, lon: 2 }];
  const mixed = claimChoices("place", found, "gagarinn plaza", map);
  assert.deepEqual(mixed.map((c) => [c.label, c.detail, Boolean(c.map), Boolean(c.add)]), [
    ["Кафе Атлас", "Січових, 37", false, false],
    ["Атлас Бар", "уже веде інший акаунт", false, false],
    ["Gagarinn Plaza", "Генуезька вулиця, 5/2", true, false],
  ], "«Кафе «Атлас»» з мапи — той самий заклад, що в каталозі");
  assert.deepEqual([mixed[2].lat, mixed[2].lon], [46.43, 30.76]);
  const many = Array.from({ length: 8 }, (_, i) => ({ id: String(i), name: `Місце ${i}`, city: "Київ" }));
  assert.equal(claimChoices("place", many, "місце", []).filter((c) => !c.add).length, 8, "без мапи — увесь каталог");
  assert.deepEqual(claimChoices("place", many, "місце", map).filter((c) => !c.add).map((c) => Boolean(c.map)),
    [false, false, false, false, false, true, true], "з мапою — місце й для неї");
}

// Свій заклад у редакторі події: лише міста сайту, адреса чи назва, автопідстановка єдиного в новій події.
{
  const { ownPlaces, autoPlace, onPlace } = await import("../site/js/kabinet.js");
  const mine = ownPlaces({ places: [
    { id: "1", name: "Кафе", city: "Київ", address: "Хрещатик, 22", latitude: 50.45, longitude: 30.52 },
    { id: "2", name: "Сквер", city: "Львів", latitude: 49.84, longitude: 24.03 },
    { id: "3", name: "Деінде", city: "Ocean", latitude: 1, longitude: 1 },
    { id: "4", name: "Без точки", city: "Київ" },
  ] });
  assert.deepEqual(mine, [
    { id: "1", name: "Кафе", city: "Київ", address: "Хрещатик, 22", lat: 50.45, lon: 30.52 },
    { id: "2", name: "Сквер", city: "Львів", address: "Сквер", lat: 49.84, lon: 24.03 },
  ]);
  assert.deepEqual(ownPlaces(null), []);
  const one = mine.slice(0, 1), blankNew = { editing: false, draft: false, repeat: false };
  assert.equal(autoPlace(one, blankNew), one[0], "єдиний заклад — одразу");
  assert.equal(autoPlace(mine, blankNew), null, "кілька — обирає людина");
  assert.equal(autoPlace(one, { ...blankNew, draft: true }), null, "чернетку не чіпаємо");
  assert.equal(autoPlace(one, { ...blankNew, repeat: true }), null, "«Повторити» лишає місце копії");
  assert.equal(autoPlace(one, { ...blankNew, editing: true }), null, "правка лишає місце події");
  assert.equal(onPlace({ lat: 50.45, lon: 30.52, placed: true }, one[0]), true);
  assert.equal(onPlace({ lat: 50.4501, lon: 30.52, placed: true }, one[0]), false, "точку посунули");
  assert.equal(onPlace({ lat: 50.45, lon: 30.52, placed: false }, one[0]), false);
}
// Статистика: рядок тижня й «Хто дивився».
{
  const { reach, seatsHtml } = await import("../site/js/kabinet.js");
  // Місця: через «Поряд», поза ним, вільні; більше, ніж місць, не малюємо; понад 40 — смужка.
  const dots = seatsHtml(5, 2, 6);
  assert.equal([(dots.match(/<i class=on>/g) ?? []).length, (dots.match(/'on off'/g) ?? []).length, (dots.match(/<i><\/i>/g) ?? []).length].join(), "3,2,1");
  assert.equal((seatsHtml(9, 0, 6).match(/<i/g) ?? []).length, 6);
  assert.match(seatsHtml(30, 0, 60), /kab-meter" data-p="0.5"/);
  assert.equal(seatsHtml(3, 0, null), "");
  assert.equal((seatsHtml(6, 0, 6, 20).match(/class=q/g) ?? []).length, 12, "черга — до 12 крапок за рискою");
}
// «Що вже заповнено» біля квитка-чернетки.
{
  const { readiness, reach } = await import("../site/js/kabinet.js");
  const now = Date.parse("2026-12-15T10:00:00Z");
  const d = { title: "Мафія", description: "Граємо до півночі", category: "games", address: "Липа", placed: true, tz: "Europe/Kyiv",
    startDate: "2026-12-16", startTime: "19:00", endDate: "2026-12-16", endTime: "22:00", how: "signup", capacity: "12", paid: false, price: "" };
  assert.deepEqual(readiness(d, now), { about: true, place: true, when: true, who: true });
  assert.deepEqual(readiness({ ...d, title: "М", placed: false, startDate: "2026-12-14", capacity: "" }, now), { about: false, place: false, when: false, who: false });
  assert.equal(readiness({ ...d, endTime: "18:00" }, now).when, false, "кінець раніше за початок");
  assert.equal(readiness({ ...d, how: "tickets", capacity: "", ticket: "https://karabas.com/x" }, now).who, true, "квитки — без місць");
  assert.equal(readiness({ ...d, paid: true, price: "" }, now).who, false, "платно без ціни");
  assert.equal(reach(undefined), null);
  const r = reach({ views: 25, views_week: 5, sources: { direct: 3, instagram: 20, app: 2, weird: 0 }, joined: 3, requested: 1, web: 2 });
  assert.equal(r.lead, "Сторінку відкрили 25 разів, з них 5 за тиждень.");
  assert.deepEqual(r.sources.map((x) => x.name), ["Instagram", "Напряму за посиланням", "Застосунок «Поряд»"], "найбільші першими, нулі геть");
  assert.equal(r.web, "Записались з сайту: 2 з 4.");
  assert.equal(reach({ views: 0, views_week: 0, sources: {}, joined: 0, requested: 0, web: 0 }).lead, "Сторінку ще не відкривали.");
  assert.equal(reach({ views: 4, views_week: 4, sources: {}, joined: 0 }).lead, "Сторінку відкрили 4 рази.", "увесь тиждень — без повтору");
}
console.log("claims ok");

// «Згенерувати анонс»: перенос назви по ширині, «…» лише коли не влізло.
{
  const len = (s) => s.length;
  assert.deepEqual(wrapLines("Мафія", 10, len), ["Мафія"]);
  assert.deepEqual(wrapLines("  ", 10, len), []);
  assert.deepEqual(wrapLines("Квіз у четвер о сьомій", 10, len), ["Квіз у", "четвер о", "сьомій"]);
  assert.deepEqual(wrapLines("Квіз у четвер о сьомій", 10, len, 2), ["Квіз у", "четвер о…"]);
  assert.deepEqual(wrapLines("Квіз у четвер", 6, len, 1), ["Квіз…"], "останній рядок з «…» теж влазить у ширину");
  assert.equal(stubColor("#FF8000"), "#e07100", "корінець на 12 % темніший за колір жанру");
}
console.log("story ok");

// Поріг «Зберемо — проведемо» (docs/gathering.md).
{
  const now = Date.parse("2026-12-10T10:00:00Z");
  assert.equal(gatherDefault("2026-12-12T17:00:00Z", now), "2026-12-11T17:00:00.000Z", "за добу до початку");
  assert.equal(gatherDefault("2026-12-11T09:00:00Z", now), "2026-12-11T07:00:00.000Z", "менше 26 год — за дві");
  const d = { how: "signup", gather: true, gatherMin: "8", capacity: "20", startDate: "2026-12-12", startTime: "19:00", gatherDate: "2026-12-11", gatherTime: "19:00", tz: "Europe/Kyiv" };
  assert.equal(gatherProblem(d, null, now), "");
  assert.match(gatherProblem({ ...d, gatherMin: "1" }, null, now), /Мінімум/);
  assert.match(gatherProblem({ ...d, gatherMin: "21" }, null, now), /Мінімум/, "не більше за місця");
  assert.match(gatherProblem({ ...d, gatherDate: "2026-12-12", gatherTime: "18:30" }, null, now), /годину до початку/);
  assert.match(gatherProblem({ ...d, gatherDate: "2026-12-10", gatherTime: "12:10" }, null, now), /30 хвилин/);
  assert.equal(gatherProblem({ ...d, gatherMin: "1" }, { gather_state: "gathered" }, now), "", "після рішення поля замкнені");
  assert.equal(gatherProblem({ ...d, how: "open", gatherMin: "1" }, null, now), "", "без запису порога нема");
  assert.deepEqual(gatherParams(d), { p_gather_min: 8, p_gather_by: "2026-12-11T17:00:00.000Z" });
  assert.deepEqual(gatherParams({ ...d, gather: false }), {}, "нова без порога — нічого не шлемо (база без міграції теж публікує)");
  assert.deepEqual(gatherParams({ ...d, gather: false }, { gather_state: "gathering" }), { p_gather_min: 0 }, "зняли поріг");
  assert.deepEqual(gatherParams(d, { gather_state: "gathered" }), {}, "після рішення не шлемо");
  assert.deepEqual(gatherParams({ ...d, gather: false }, { gather_state: null }), {}, "правка звичайної — null, тобто «не міняти»");
  assert.deepEqual(gatherParams({ ...d, gatherLead: 24 * 36e5, startDate: "2026-12-19" }), { p_gather_min: 8, p_gather_by: "2026-12-18T17:00:00.000Z" },
    "серія: той самий відступ від свого початку");
  assert.equal(params({ ...d, title: "Квіз", description: "Опис квізу", category: "games", city: "Київ", address: "Хрещатик, 1", lat: 50, lon: 30,
    endDate: "2026-12-12", endTime: "21:00", minAge: 18, maxAge: "", contact: "", price: "" }, "x", null).p_gather_min, 8);
  const ev = { id: "e1", title: "Квіз", description: "Опис квізу", category: "games", city: "Київ", address: "Хрещатик, 1", latitude: 50, longitude: 30,
    starts_at: "2030-03-05T17:00:00Z", ends_at: "2030-03-05T19:00:00Z", time_zone: "Europe/Kyiv", capacity: 20, min_age: 18, origin: "community",
    gather_min: 8, gather_by: "2030-03-04T17:00:00Z", gather_state: "gathering", attendee_count: 5 };
  const again = repeatDraft(ev);
  assert.deepEqual([again.gather, again.gatherMin, again.gatherDate, again.gatherTime], [true, 8, "2030-03-11", "19:00"], "«Повторити»: дедлайн їде з початком");
  assert.equal(gatherText(ev, now).lead, "Збираємо: 5 з 8");
  assert.match(gatherText(ev, now).sub, /^Рішення — .* · бракує ще 3$/);
  assert.equal(gatherText({ ...ev, gather_state: "gathered" }).lead, "Набралось — подія відбудеться");
  assert.equal(gatherText({ ...ev, gather_state: "unmet" }).lead, "Не набралось 8 людей — подію скасовано");
  assert.equal(gatherText({ ...ev, gather_min: null, gather_state: null }), null);
}
console.log("gather ok");

// Карусель для Instagram: стрічка через усі три слайди — згин на першому шві, відрив на другому, краї в кадрі.
{
  const { wave, STRIP, SLIDE } = await import("../site/js/kabinet.js");
  assert.deepEqual(SLIDE, { w: 1080, h: 1350, count: 3 });
  assert.equal(wave(STRIP.fold).x, SLIDE.w);
  assert.equal(wave(STRIP.tear).x, SLIDE.w * 2);
  assert.ok(wave(0).x > 0 && wave(STRIP.w).x < SLIDE.w * SLIDE.count, "обидва краї стрічки видно");
  for (let u = 0; u <= STRIP.w; u += 50) {
    const { cy, k } = wave(u);
    assert.ok(cy - (STRIP.h * k) / 2 > 100 && cy + (STRIP.h * k) / 2 < SLIDE.h - 100, "хвиля не виходить за слайд");
  }
}

// Подія з поста (docs/kabinet-2026-12.md): чого нема в тексті — з минулих подій, підписане; дату не вигадуємо ніколи.
{
  const { similarEvent, postDraft, sureAddress, partText, againList, readiness } = await import("../site/js/kabinet.js");
  const now = new Date("2026-12-21T10:00:00Z"); // понеділок
  const ev = (o) => ({ id: "m", title: "Мафія для своїх", description: "Граємо з ведучим", category: "games", city: "Одеса", address: "Ланжеронівська, 24", latitude: 46.48, longitude: 30.74,
    starts_at: "2026-12-16T17:00:00Z", ends_at: "2026-12-16T20:00:00Z", time_zone: "Europe/Kyiv", capacity: 12, min_age: 21, price_min: 200, approval_required: true, contact_url: "https://t.me/x", origin: "community", status: "published", ...o });
  const quiz = ev({ id: "q", title: "Квіз «Свої»", starts_at: "2026-12-19T18:00:00Z", ends_at: "2026-12-19T20:00:00Z", capacity: 40, price_min: null, address: "Грецька, 12", latitude: 46.1, longitude: 30.1, approval_required: false });
  const past = [quiz, ev({})];
  assert.equal(similarEvent("Мафія цієї п’ятниці", past).id, "m", "збіг назви важливіший за свіжість");
  assert.equal(similarEvent("Лекція про вино", past), null);

  const full = postDraft("Мафія в п’ятницю о 20:00, Дерибасівська 5, 15 людей, вхід 250 грн", { city: "Одеса", past, now });
  assert.deepEqual([full.draft.startDate, full.draft.startTime, full.draft.endTime], ["2026-12-25", "20:00", "23:00"], "тривалість — як минулого разу");
  assert.deepEqual([full.draft.capacity, full.draft.price, full.draft.paid, full.draft.address, full.draft.placed], [15, "250", true, "Дерибасівська 5", false]);
  assert.deepEqual([full.from.when, full.from.place, full.from.who], ["з поста", "з поста", "з поста"]);

  const short = postDraft("Мафія в п’ятницю! Чекаємо всіх", { city: "Київ", past, now });
  assert.deepEqual([short.draft.title, short.draft.startTime, short.draft.capacity, short.draft.price, short.draft.approval, short.draft.minAge], ["Мафія для своїх", "19:00", 12, "200", true, 21]);
  assert.deepEqual([short.draft.address, short.draft.city, short.draft.lat, short.draft.placed], ["Ланжеронівська, 24", "Одеса", 46.48, true]);
  assert.equal(short.from.when, "день з поста, година як минулого разу");
  assert.equal(short.from.place, "як минулого разу");
  assert.equal(short.from.who, "як минулого разу");
  assert.deepEqual(short.ask, []);
  assert.deepEqual(readiness({ ...short.draft, tz: "Europe/Kyiv" }, +now), { about: true, place: true, when: true, who: true }, "пост без деталей уже готовий до публікації");

  const free = postDraft("Мафія в суботу о 18:00, вхід вільний", { city: "Одеса", past, now });
  assert.deepEqual([free.draft.paid, free.draft.price], [false, ""], "«вхід вільний» сильніший за минулу ціну");
  assert.equal(free.from.who, "з поста, решта як минулого разу");

  const fresh = postDraft("Лекція про вино 28 грудня о 19:00 на Ланжеронівській 24", { city: "Одеса", past, now });
  assert.deepEqual([fresh.draft.lat, fresh.draft.placed, fresh.from.place], [46.48, true, "з поста"], "знайома адреса — з точкою, іншим відмінком теж");
  assert.deepEqual(fresh.ask, ["who"], "ні ціни, ні схожої події — питаємо, а не пишемо «безкоштовно»");
  assert.equal(postDraft("Лекція про вино, приходьте", { city: "Одеса", past, now }).draft.startDate, undefined, "дати нема — не вигадуємо");
  assert.equal(postDraft("Лекція про вино о 19:00", { city: "Одеса", past, day: "2026-12-30", now }).draft.startDate, "2026-12-30", "день, обраний у календарі");
  assert.equal(postDraft("Мафія в п’ятницю, Київ", { city: "Одеса", past, now }).draft.placed, false, "інше місто — старе місце не ставимо");
  assert.equal(postDraft("Мафія в п’ятницю", { city: "Одеса", past: [ev({ address_hidden: true })], now }).draft.addressHidden, true, "прихована адреса лишається прихованою");

  const server = postDraft("текст", { city: "Одеса", past, now, fields: { title: "Кіновечір", description: "Дивимось кіно разом", category: "art", starts_at: "2026-12-26T18:30", ends_at: "2026-12-26T21:00", place: null, capacity: 30, min_age: null, contact_url: null } });
  assert.deepEqual([server.draft.title, server.draft.category, server.draft.startTime, server.draft.endTime, server.draft.capacity], ["Кіновечір", "art", "18:30", "21:00", 30]);

  const found = [{ label: "Дерибасівська вулиця, 15", city: "Одеса", lat: 1, lon: 1 }, { label: "Дерибасівська вулиця, 5", city: "Одеса", lat: 2, lon: 2 }];
  assert.equal(sureAddress(found, "вул. Дерибасівська 5", "Одеса").lat, 2, "лише той самий будинок");
  assert.equal(sureAddress(found, "Дерибасівська 7", "Одеса"), null);
  assert.equal(sureAddress(found, "Дерибасівська 5", "Київ"), null);

  const d = { ...short.draft, tz: "Europe/Kyiv", how: "signup" };
  assert.equal(partText(d, 0, +now).when, "пт, 25 грудня, 19:00–22:00");
  assert.equal(partText(d, 0, +now).who.replace(/\s/g, " "), "200 ₴ · 12 місць · за підтвердженням");
  assert.equal(partText({ ...d, startTime: "" }, 0, +now).when, "пт, 25 грудня. О котрій?");
  assert.equal(partText({ ...d, placed: false }, 0, +now).place, "Ланжеронівська, 24. Поставте точку на мапі");
  assert.equal(partText({ ...d, category: null }, 0, +now).about, "Мафія для своїх. Бракує жанру");
  assert.deepEqual(againList([ev({}), quiz, ev({ id: "m2", starts_at: "2026-12-23T17:00:00Z" }), ev({ id: "x", title: "Скасована", status: "cancelled" })]).map((e) => e.id), ["m2", "q"], "кожна назва раз, найновіша");
}
console.log("post ok");

// Головна кабінету: що вирішити й календар.
{
  const { decisions, calendarWeeks, homeTitle, weekLine } = await import("../site/js/kabinet.js");
  const now = Date.parse("2026-12-23T10:00:00Z");
  const ev = (id, starts_at, o = {}) => ({ id, title: `Подія ${id}`, category: "games", starts_at, time_zone: "Europe/Kyiv", status: "published", origin: "community", capacity: 12, attendee_count: 9, city: "Одеса", ...o });
  const ask = (n) => Array.from({ length: n }, (_, i) => ({ user_id: `u${i}`, display_name: `Гість ${i}` }));
  const kinds = (own, o) => decisions(own, o, now).map((x) => x.kind);
  const soon = ev("a", "2026-12-26T17:00:00Z");
  assert.deepEqual(decisions([soon], {}, now), [], "усе гаразд — вирішувати нічого");
  const [two] = decisions([soon], { requests: ask(2).map((r) => ({ ...r, event_id: "a" })) }, now);
  assert.deepEqual([two.action.label, two.action.approve], ["Прийняти всіх", ["u0", "u1"]]);
  const [paid] = decisions([ev("a", "2026-12-26T17:00:00Z", { pay_online: true })], { requests: [{ ...ask(1)[0], event_id: "a" }] }, now);
  assert.equal(paid.action.approve, undefined, "оплату онлайн не підтверджуємо гуртом з головної");
  const [many] = decisions([ev("a", "2026-12-26T17:00:00Z", { attendee_count: 11 })], { requests: ask(2).map((r) => ({ ...r, event_id: "a" })) }, now);
  assert.equal(many.action.approve, undefined, "місць менше, ніж заявок, — вибирає організатор");
  assert.deepEqual(kinds([soon], { questions: new Map([["a", [{ thread_user_id: "u", asker_name: "Юрій", last_body: "Можна з другом?", unread: 1 }, { thread_user_id: "v", asker_name: "О", last_body: "ок", unread: 0 }]]]) }), ["question"]);
  assert.deepEqual(kinds([ev("a", "2026-12-25T17:00:00Z", { attendee_count: 2 })], {}), ["low"], "за два дні майже порожньо");
  assert.deepEqual(kinds([ev("a", "2026-12-30T17:00:00Z", { attendee_count: 2 })], {}), [], "за тиждень ще рано");
  assert.deepEqual(kinds([ev("a", "2026-12-26T17:00:00Z", { attendee_count: 12 })], { stats: { events: [{ id: "a", waitlist: 4 }] } }), ["queue"]);
  const was = (id, at) => ev(id, at, { title: "Квіз" });
  assert.deepEqual(kinds([was("b", "2026-12-10T17:00:00Z"), was("c", "2026-12-17T17:00:00Z")], {}), ["again"], "регулярна подія без наступної дати");
  assert.deepEqual(kinds([was("b", "2026-12-10T17:00:00Z")], {}), [], "була раз — не нагадуємо");
  assert.deepEqual(kinds([was("b", "2026-12-10T17:00:00Z"), was("c", "2026-12-17T17:00:00Z"), was("d", "2026-12-24T17:00:00Z")], {}), []);

  assert.equal(homeTitle(3, [soon], now), "3 рішення, і\u00a0тиждень готовий");
  assert.equal(homeTitle(0, [soon], now), "Усе готово до суботи");
  assert.equal(homeTitle(0, [], now), "Коли наступна подія?");
  assert.equal(weekLine({ followers: 84, followers_week: 6, events: [{ views_week: 273, joined_week: 21 }] }), "За тиждень 273 перегляди й 21 запис. За вами стежать 84, нових 6.");
  assert.equal(weekLine(null), "");

  const weeks = calendarWeeks("2026-12", [soon, ev("b", "2026-12-26T19:00:00Z"), ev("z", "2026-12-28T19:00:00Z", { status: "cancelled" })], "2026-12-23");
  assert.equal(weeks.length, 5);
  assert.deepEqual([weeks[0][0].date, weeks[0][0].out, weeks[4][6].date], ["2026-11-30", true, "2027-01-03"], "тиждень з понеділка");
  const day = weeks[3][5];
  assert.deepEqual([day.date, day.events.map((e) => e.id), day.past, weeks[3][2].today, weeks[3][1].past], ["2026-12-26", ["a", "b"], false, true, true]);
  assert.deepEqual(weeks[4][0].events, [], "скасованої в календарі нема");
  assert.deepEqual(calendarWeeks("", [], "2026-12-30", 2).map((w) => w[0].date), ["2026-12-28", "2027-01-04"], "телефон: два тижні від цього");
}
console.log("home ok");

// «Як побачать гості» в редакторі друкує те саме, що справжня сторінка /e/{id}: розійдуться — організатор бачитиме не те.
{
  const { guestLook } = await import("../site/js/kabinet.js");
  const { eventPage } = await import("../worker/index.mjs");
  const { base } = await import("../worker/fixtures.mjs");
  const now = new Date("2026-12-23T10:00:00Z");
  const post = { title: "Мафія <b>для своїх</b>", description: "Граємо.\n\nЩо буде:\n• 3 партії\n• чай\n\nПитання: https://t.me/poriad ", category: "games", city: "Одеса",
    address: "Ланжеронівська, 24", startDate: "2026-12-25", startTime: "20:00", endDate: "2026-12-25", endTime: "22:00", tz: "Europe/Kyiv", capacity: 12, minAge: 18, price: "",
    how: "signup", paid: false, prepay: false, payOnline: false, approval: false, addressHidden: false, lineup: [] };
  const cases = [
    [{}, { capacity: 12 }],
    [{ paid: true, price: "250", approval: true }, { capacity: 12, price_min: 250, approval_required: true }],
    [{ paid: true, price: "1500", prepay: true, addressHidden: true }, { capacity: 12, price_min: 1500, prepay: true, address: null, address_hidden: true }],
    [{ how: "open" }, { origin: "partner", capacity: null, is_free: true }],
    [{ how: "tickets", paid: true, price: "300" }, { origin: "partner", capacity: null, price_min: 300, canonical_url: "https://example.com/t" }],
  ];
  for (const [draft, event] of cases) {
    const d = { ...post, ...draft }, l = guestLook(d, { name: "Лесь", now });
    const page = eventPage({ ...base, image_url: null, approval_required: false, attendee_count: 0, organizer_name: "Лесь", organizer_id: "a2000000-0000-4000-8000-000000000001", title: post.title, description: post.description.trim(),
      category: "games", city: d.city, address: d.address, min_age: 18, starts_at: "2026-12-25T18:00:00Z", ends_at: "2026-12-25T20:00:00Z", ...event }, now);
    const has = (html) => assert.ok(page.includes(html), `${JSON.stringify(draft)}: на сторінці гостя нема «${html}»`);
    // Рядки картки — ті самі й у тому ж порядку; «Скопіювати посилання» бачить лише організатор на своїй сторінці.
    const rows = (html) => [...html.replace(/<button[^>]*data-copy-link hidden>[\s\S]*?<\/button>/, "").matchAll(/<span class="txt">([\s\S]*?)<\/span><svg/g)].map((m) => m[1]);
    assert.ok(rows(l.rows).length >= 2);
    assert.deepEqual(rows(l.rows), rows(page.match(/<div class="card-rows">[\s\S]*?<div class="card-bar">/)[0]));
    has(l.face.replaceAll("h2", "h1"));
    has(`<span class="genre-tag">${l.genre}</span>`);
    has(l.stub);
    for (const [line] of l.start.matchAll(/<p[\s\S]*?<\/p>/g)) has(line);
    has(l.about);
    has(l.bar.match(/<div class="say">[\s\S]*?<\/div>/)[0]);
    has(`>${l.bar.match(/<(?:span class="btn primary"|p class="closed")>([^<]+)/)[1]}</`);
    if (l.fine) has(l.fine);
    assert.doesNotMatch(Object.values(l).join(""), /lacks/);
  }
  // Порожній пост нічого не вигадує.
  const empty = guestLook({ ...post, title: "", description: "", category: null, address: "", startDate: "", startTime: "" }, { now });
  assert.deepEqual([empty.face, empty.stub, empty.start, empty.rows].map((html) => html.match(/lacks/g)?.length), [1, 1, 1, 1], "назва, коли, опис, адреса");
  assert.ok(!/\d\d:\d\d/.test(empty.stub), "години не вигадуємо");
  assert.match(guestLook({ ...post, startTime: "" }, { now }).stub, /25 грудня, о котрій\?/);
}
console.log("look ok");
