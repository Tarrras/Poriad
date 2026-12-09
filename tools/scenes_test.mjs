// «Сцени» без браузера: node tools/scenes_test.mjs (форма вечора, рядки, історія організатора, чернетка події).
import assert from "node:assert/strict";
import { nightDay, nightTime, nightStub, nightTerms, nightGroups } from "../site/js/poriad.js";
import { nightDraft, historyText, nightLine, nightEventDraft, newNightRequests } from "../site/js/kabinet.js";

const today = "2026-12-09";

// Щотижневий повтор: дати через 7 днів; безкоштовно — без суми; порожні поля — null.
assert.deepEqual(nightDraft({ place: "p1", day: "2026-12-15", from: "19:00", to: "", weeks: "4", terms: "free", price: "300", note: "  " }, today).args,
  { p_place: "p1", p_days: ["2026-12-15", "2026-12-22", "2026-12-29", "2027-01-05"], p_time_from: "19:00", p_time_to: null,
    p_capacity: null, p_terms: "free", p_price: null, p_note: null });
assert.deepEqual(nightDraft({ place: "p1", day: today, from: "20:00", to: "02:00", capacity: "40", terms: "rent", price: "3000", note: " Зала " }, today).args,
  { p_place: "p1", p_days: [today], p_time_from: "20:00", p_time_to: "02:00", p_capacity: 40, p_terms: "rent", p_price: 3000, p_note: "Зала" });
for (const [fields, why] of [
  [{ day: "" }, "без дати"], [{ day: "2026-12-08" }, "минула"], [{ from: "" }, "без початку"], [{ to: "19:00" }, "кінець = початок"],
  [{ capacity: "0" }, "місткість 0"], [{ capacity: "2001" }, "місткість понад 2000"], [{ terms: "min_check", price: "" }, "чек без суми"],
  [{ terms: "rent", price: "1.5" }, "сума не ціла"], [{ note: "я".repeat(401) }, "довга примітка"], [{ day: "2027-05-20", weeks: "12" }, "далі пів року"],
]) assert.ok(nightDraft({ place: "p1", day: "2026-12-15", from: "19:00", terms: "free", ...fields }, today).error, why);

// Рядки: день, час, місткість, умови.
const night = { id: "n1", day: "2026-12-22", time_from: "19:00", time_to: "01:00", capacity: 40, terms: "min_check", price: 250, note: null };
assert.equal(nightDay("2026-12-22"), "вт, 22 грудня");
assert.equal(nightTime(night), "19:00–01:00");
assert.equal(nightTime({ ...night, time_to: null }), "з 19:00");
assert.deepEqual(nightStub(night), { label: "мін. чек з гостя", value: "250 ₴" });
assert.equal(nightTerms({ ...night, terms: "rent", price: 3000 }), "Оренда 3 000 ₴");
assert.equal(nightTerms({ ...night, terms: "free", price: null }), "Безкоштовно");
assert.equal(nightLine(night), "вт, 22 грудня · 19:00–01:00 · до 40 людей · Мін. чек з гостя 250 ₴");
assert.equal(nightLine({ ...night, capacity: null, terms: "free" }), "вт, 22 грудня · 19:00–01:00 · Безкоштовно");

// Однакові вечори — одна картка; інший час чи заклад — окрема.
const place = { id: "p1" };
assert.deepEqual(nightGroups([{ ...night, place }, { ...night, id: "n2", day: "2026-12-29", place }, { ...night, id: "n3", time_from: "12:00", place },
  { ...night, id: "n4", place: { id: "p2" } }]).map((g) => g.map((n) => n.id)), [["n1", "n2"], ["n3"], ["n4"]]);

// Історія організатора — та сама фраза, що в листі закладу.
assert.equal(historyText({ events: 3, people: 41, upcoming: 1 }), "У «Поряд»: проведено подій — 3, записалось людей — 41, попереду — 1");
assert.equal(historyText({ events: 2, people: 0, upcoming: 0 }), "У «Поряд»: проведено подій — 2");
assert.equal(historyText({ events: 0, people: 0, upcoming: 0 }), "У «Поряд» ще не проводили подій");

// «Створити подію тут»: адреса закладу з назвою, точка вже на мапі; після опівночі — кінець наступного дня.
const base = { title: "", city: "Київ", address: "", lat: null, lon: null, placed: false, startDate: "", startTime: "", endDate: "", endTime: "", capacity: 10 };
const venue = { name: "Бар «Тиша»", address: "вул. Тестова, 1", city: "Львів", lat: 49.84, lon: 24.03 };
assert.deepEqual(nightEventDraft(night, venue, base), { ...base, city: "Львів", address: "Бар «Тиша», вул. Тестова, 1", lat: 49.84, lon: 24.03,
  placed: true, startDate: "2026-12-22", startTime: "19:00", endDate: "2026-12-23", endTime: "01:00", capacity: 40 });
const open = nightEventDraft({ ...night, time_to: null, capacity: null }, { ...venue, city: "Ужгород", address: null }, base);
assert.ok(open.city === "Київ" && open.address === "Бар «Тиша»" && open.endDate === "" && open.endTime === "" && open.capacity === 10,
  "місто поза списком — з налаштувань; без кінця й місткості — як у порожній формі");
assert.equal(nightEventDraft({ ...night, time_to: "23:00" }, venue, base).endDate, "2026-12-22");

// Лічильник біля «Сцени» — лише нові заявки на вечори закладу.
assert.equal(newNightRequests({ nights: [{ requests: [{ status: "new" }, { status: "accepted" }] }, { requests: [{ status: "new" }, { status: "declined" }] }] }), 2);
assert.equal(newNightRequests(null), 0);

console.log("scenes ok");
