// Перевірка текстів пушів про підписки без Deno: node supabase/functions/push/follow_text.test.mjs
import assert from "node:assert/strict";
import { artistText, companionText, organizerText, placeText, plural, winbackText, zoneText, digestText, isTrip, periodText, DIGEST_PERIOD } from "./follow_text.ts";

const forms = (n) => plural(n, "подія", "події", "подій");
assert.deepEqual([1, 2, 4, 5, 11, 12, 14, 21, 22, 25, 101, 111].map(forms),
  ["подія", "події", "події", "подій", "подій", "подій", "подій", "подія", "події", "подій", "подія", "подій"]);

const club = { id: "p1", name: "Клуб", n: 3 };
const bar = { id: "p2", name: "Джаз-бар", n: 1 };
const ev = (id, title) => ({ id, title, when: "пт, 3 жовтня, 19:00" });

// Одна подія: її назва, тап веде на неї й знає заклад.
assert.deepEqual(placeText(1, 1, [{ ...club, n: 1 }], [ev("e1", "Стендап")]), {
  title: "Стендап", body: "Нова подія у «Клуб» · пт, 3 жовтня, 19:00", placeId: "p1", eventId: "e1" });

// Кілька в одному закладі: формула з завдання, тап — на стос закладу.
const many = placeText(3, 1, [club], [ev("e1", "А"), ev("e2", "Б"), ev("e3", "В")]);
assert.equal(many.title, "У «Клуб» 3 нові події");
assert.equal(many.body, "А, Б, В");
assert.equal(many.eventId, undefined, "кілька подій — не одна подія");
assert.equal(many.placeId, "p1");
assert.equal(placeText(5, 1, [club], [ev("e1", "А"), ev("e2", "Б"), ev("e3", "В")]).title, "У «Клуб» 5 нових подій");
assert.equal(placeText(5, 1, [club], [ev("e1", "А"), ev("e2", "Б"), ev("e3", "В")]).body, "А, Б, В та ще 2");

// У кількох закладах: один пуш, заклад-лідер — цільовий.
const across = placeText(4, 2, [club, bar], [ev("e1", "А")]);
assert.equal(across.title, "4 нові події у місцях, за якими ви стежите");
assert.equal(across.body, "«Клуб», «Джаз-бар»");
assert.equal(across.placeId, "p1");
assert.equal(placeText(9, 5, [club, bar, { id: "p3", name: "Галерея", n: 1 }, { id: "p4", name: "Х", n: 1 }], []).body,
  "«Клуб», «Джаз-бар», «Галерея» та ще 2");

// Порожнє нічого не шле; довгий текст обрізається.
assert.equal(placeText(2, 1, [], [ev("e1", "А")]), null);
assert.equal(placeText(0, 0, [club], []), null);
assert.ok(placeText(3, 1, [club], [ev("e1", "х".repeat(100)), ev("e2", "у".repeat(100)), ev("e3", "з".repeat(100))]).body.length <= 180);

assert.deepEqual(organizerText("Пробіжка", "Олена", "сб, 4 жовтня, 09:00"),
  { title: "Пробіжка", body: "Нова подія від Олена · сб, 4 жовтня, 09:00" });
assert.equal(organizerText("Пробіжка", "", "сб").body, "Нова подія · сб");

// Артисти: ім'я в заголовку; назва, що збігається з іменем, не повторюється.
const jerry = { id: "a1", name: "Jerry Heil", n: 2 };
const beast = { id: "a2", name: "Beast", n: 1 };
assert.deepEqual(artistText(1, 1, [{ ...jerry, n: 1 }], [ev("e1", "Jerry Heil")]),
  { title: "Jerry Heil", body: "Нова подія · пт, 3 жовтня, 19:00", artistId: "a1", eventId: "e1" });
assert.equal(artistText(1, 1, [{ ...jerry, n: 1 }], [ev("e1", "Jerelo")]).body, "Нова подія: Jerelo · пт, 3 жовтня, 19:00");
const two = artistText(2, 1, [jerry], [ev("e1", "А"), ev("e2", "Б")]);
assert.equal(two.title, "Jerry Heil: 2 нові події");
assert.equal(two.body, "пт, 3 жовтня, 19:00 · пт, 3 жовтня, 19:00");
assert.equal(two.eventId, undefined, "кілька подій — не одна подія");
assert.equal(two.artistId, "a1");
assert.equal(artistText(5, 1, [jerry], [ev("e1", "А"), ev("e2", "Б"), ev("e3", "В")]).body.endsWith("та ще 2"), true);
const across2 = artistText(3, 2, [jerry, beast], [ev("e1", "А")]);
assert.equal(across2.title, "3 нові події в артистів, за якими ви стежите");
assert.equal(across2.body, "Jerry Heil, Beast");
assert.equal(artistText(2, 1, [], [ev("e1", "А")]), null);
assert.equal(artistText(0, 0, [jerry], []), null);

// Повернення: шаблони дайджесту, «та ще» лише коли є решта.
assert.deepEqual(winbackText(1, "Київ", 40, ["Імпровізаційне шоу «Королі Крінжу»", "Червона Шапочка"]),
  { title: "Київ: 40 подій на вихідних", body: "Імпровізаційне шоу «Королі Крінжу», Червона Шапочка та ще 38" });
assert.equal(winbackText(2, "Львів", 22, ["А", "Б"]).title, "Є куди на вихідних. Львів: 22 події");
assert.equal(winbackText(1, "Одеса", 2, ["А", "Б"]).body, "А, Б");

// Компанія на збережену подію: один збір — «Хтось», кілька — скільки людей і найближчий збір.
assert.deepEqual(companionText("Океан Ельзи", 1, "сб, 8 листопада о 18:30"),
  { title: "Океан Ельзи", body: "Хтось шукає компанію на цю подію · збір сб, 8 листопада о 18:30" });
assert.equal(companionText("А", 2, "сб, 8 листопада о 18:30").body, "2 людини шукають компанію на цю подію · найближчий збір сб, 8 листопада о 18:30");
assert.equal(companionText("А", 5, "т").body.startsWith("5 людей шукають"), true);
assert.equal(companionText("А", 21, "т").body.startsWith("21 людина шукає"), true);

assert.deepEqual(zoneText("Настолки", "Тарас", "пт, 31 жовтня о 19:00", 1),
  { title: "Настолки", body: "Біля вас · пт, 31 жовтня о 19:00 · збирає Тарас" });
assert.equal(zoneText("Настолки", "", "пт", 3).body, "Біля вас · пт · і ще 2 нові");
assert.equal(zoneText("Настолки", "Оля", "пт", 6).body, "Біля вас · пт · збирає Оля · і ще 5 нових");

// Дайджест: заголовок каже привід, текст — справжню подію, «ще» лише коли є решта.
const digest = (angle, total, extra = {}) => digestText({ angle, kind: "weekend", city: "Одеса", total, ...extra }, "Дегустація", "сб, 26 грудня о 12:00");
assert.deepEqual(digest("rare", 1, { genre: "food" }), { title: "Дегустація", body: "Їжа в Одесі · сб, 26 грудня о 12:00" });
assert.equal(digest("rare", 3, { genre: "games", city: "Львів" }).body, "Ігри у Львові · сб, 26 грудня о 12:00 · і ще 2");
assert.deepEqual(digest("fresh", 9), { title: "Одеса: 9 нових подій для вас", body: "Дегустація — сб, 26 грудня о 12:00 · і ще 8" });
assert.equal(digest("near", 3).title, "Біля вас на вихідних: 3 події");
assert.equal(digest("genre", 5, { genre: "comedy", city: "Київ" }).title, "Стендап у Києві на вихідних: 5 подій");
assert.equal(digest("genre", 21, { genre: "music", city: "Львів", kind: "weekdays" }).title, "Музика у Львові в будні: 21 подія");
assert.equal(digest("city", 83, { city: "Київ" }).title, "Київ на вихідних: 83 події");
// Слова — дзеркало `DigestRulesTest`: зупинка дзвоника, а через «-» — наступного.
assert.deepEqual(["0", "1", "7", "weekend", "10", "11", "12", "13", "weekdays", "0-11", "4-8", "3-6"].map(periodText),
  ["на тиждень", "цього тижня", "цього тижня", "на вихідних", "на вихідних", "сьогодні й завтра", "завтра", "сьогодні", "у будні", "до суботи", "до пʼятниці", "до четверга"]);
assert.equal(digest("city", 56, { city: "Київ", kind: "0" }).title, "Київ на тиждень: 56 подій");
assert.equal(digest("city", 5, { city: "Київ", kind: "weekdays" }).title, "Київ у будні: 5 подій");
assert.deepEqual(["weekend", "0", "13", "4-11", "14", "", "friday", "1-", "1-2-3"].map((k) => DIGEST_PERIOD.test(k)), [true, true, true, true, false, false, false, false, false]);
const long = digestText({ angle: "city", kind: "weekend", city: "Київ", total: 4 }, "Я".repeat(400), "сб, 26 грудня о 12:00").body;
assert.equal(long.length, 180);
assert.equal(long.endsWith("… — сб, 26 грудня о 12:00 · і ще 3"), true, "довга назва не зʼїдає час і число");

// Поїздка: куди й коли — у заголовку, потяги — у тексті; усі години київські, хоч у якому поясі сервер.
const ride = { to_city: "Львів", saturday: "2027-01-09", out_departs: "2027-01-09T06:37:00+00:00", back: "night", lead: "3f2504e0-4f89-41d3-9a0c-0305e82c3301" };
const trip = (extra = {}, title = "Rock Legends: Strings & Piano") =>
  digestText({ angle: "trip", kind: "weekend", genre: "music", city: "Київ", total: 1, ...ride, ...extra }, title, "сб, 9 січня о 19:30");
assert.deepEqual(trip(), { title: "Львів, 9–10 січня: Rock Legends: Strings & Piano", body: "Туди сб о 08:37, назад уночі. Потяги вже в продажу" });
assert.equal(trip({ back: "saturday" }).body, "Туди сб о 08:37, назад у суботу. Потяги вже в продажу");
assert.equal(trip({ back: "sunday", out_departs: "2027-01-08T19:10:00Z" }).body, "Туди пт о 21:10, назад у неділю. Потяги вже в продажу");
assert.equal(trip({ back: "monday_night" }).body, "Туди сб о 08:37, назад у ніч на понеділок. Потяги вже в продажу");
assert.equal(trip({ out_departs: "2027-04-03T05:37:00Z" }).body.startsWith("Туди сб о 08:37"), true, "улітку зсув три години");
assert.equal(trip({ saturday: "2027-07-31" }).title, "Львів, 31 липня – 1 серпня: Rock Legends: Strings & Piano");
assert.equal(trip({ saturday: "2027-01-02", to_city: "Івано-Франківськ" }).title.startsWith("Івано-Франківськ, 2–3 січня: "), true);
const far = trip({ to_city: "Івано-Франківськ" }, "Я".repeat(200)).title;
assert.equal(far.length, 180);
assert.equal(far.startsWith("Івано-Франківськ, 9–10 січня: ЯЯ") && far.endsWith("Я…"), true, "довга назва не зʼїдає місто й дати");
assert.equal(isTrip(ride), true);
for (const broken of [{ lead: undefined }, { lead: "x" }, { saturday: undefined }, { saturday: "9 січня" }, { saturday: "2027-13-45" }, { back: "x" }, { back: "toString" }, { back: undefined },
  { out_departs: undefined }, { out_departs: "вранці" }, { to_city: undefined }, { to_city: "" }, { to_city: "Л".repeat(61) }]) {
  assert.equal(isTrip({ ...ride, ...broken }), false, JSON.stringify(broken));
}

console.log("follow_text: ok");
