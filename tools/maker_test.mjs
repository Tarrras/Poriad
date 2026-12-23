// Речення організатора → чернетка події (site/js/announce.js): node tools/maker_test.mjs
import assert from "node:assert/strict";
import { parseEvent, seedDraft, isLong } from "../site/js/announce.js";

// Вівторок, 22 грудня 2026, 18:00 у Києві.
const now = new Date("2026-12-22T16:00:00Z");
const parse = (text) => { const e = parseEvent(text, now); return Object.fromEntries(Object.entries(e).filter(([, v]) => v)); };

for (const [text, want] of [
  ["Мафія в п’ятницю о 19:00, Дерибасівська 10, 10 людей",
    { title: "Мафія", category: "games", address: "Дерибасівська 10", date: "2026-12-25", time: "19:00", capacity: 10 }],
  ["Мафія щоп'ятниці о 19:00, Дерибасівська, 10", { title: "Мафія", category: "games", address: "Дерибасівська 10", date: "2026-12-25", time: "19:00", weekly: true }],
  ["мафія на Дерибасівській 10 у п'ятницю", { title: "Мафія", category: "games", address: "Дерибасівській 10", date: "2026-12-25" }],
  ["Квіз 28 грудня о 19.30, бар Хармс, 200 грн, 40 місць", { title: "Квіз", category: "games", address: "бар Хармс", date: "2026-12-28", time: "19:30", capacity: 40, price: "200" }],
  ["Пробіжка й кава після, неділя 9:00, парк Шевченка, Харків", { title: "Пробіжка й кава після", category: "sport", city: "Харків", address: "парк Шевченка", date: "2026-12-27", time: "09:00" }],
  ["Книжковий клуб завтра о 7 вечора", { title: "Книжковий клуб", category: "social", date: "2026-12-23", time: "19:00" }],
  ["Майстер-клас з кераміки 05.01 12:00 у Львові, вул. Краківська 5", { title: "Майстер-клас з кераміки", category: "art", city: "Львів", address: "вул. Краківська 5", date: "2027-01-05", time: "12:00" }],
  ["🎭 МАФІЯ ЩОП’ЯТНИЦІ 🎭\nПочаток о 19:00\nВхід 150 грн\n#мафія", { title: "Мафія", category: "games", date: "2026-12-25", time: "19:00", price: "150", weekly: true }],
  // Сьогодні вівторок, 18:00: година минула — наступний вівторок, ще попереду — сьогодні.
  ["Настолки у вівторок о 17:00", { title: "Настолки", category: "games", date: "2026-12-29", time: "17:00" }],
  ["Настолки у вівторок о 20:00", { title: "Настолки", category: "games", date: "2026-12-22", time: "20:00" }],
  // Не вигадуємо: «серед людей» — не середа, 31 лютого нема, 25:00 нема.
  ["Лекція про життя серед людей", { title: "Лекція про життя серед людей", category: "conference" }],
  ["", {}],
]) assert.deepEqual(parse(text), want, text);
assert.equal(parseEvent("Похід 31 лютого о 25:00", now).date, "");
assert.equal(parseEvent("Похід 31 лютого о 25:00", now).time, "");

const draft = seedDraft("Квартирник у суботу о 23:00, 200 грн", "Одеса", now);
assert.deepEqual([draft.city, draft.startDate, draft.endDate, draft.endTime, draft.paid], ["Одеса", "2026-12-26", "2026-12-27", "01:00", true], "кінець — через дві години, вже завтра");
assert.ok(!("capacity" in seedDraft("Мафія", "Київ", now)), "без числа місць лишається типове з кабінету");
assert.equal(seedDraft("Мафія, місць лише 12", "Київ", now).capacity, 12);
assert.ok(!("capacity" in seedDraft("Чекаємо на людей: 28 грудня о 19:00", "Київ", now)), "дата — не кількість місць");
assert.ok(isLong("Мафія\nо 19:00") && !isLong("Мафія о 19:00\n"));
console.log("ok");
