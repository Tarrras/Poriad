// «Замовити» без браузера: node tools/order_test.mjs (аркуш запиту, рядки пропозиції, кабінет).
import assert from "node:assert/strict";
import { orderDraft, orderError, sentText, kyivToday } from "../site/js/order.js";
import { offerPeople, offerPrice, offerFacts } from "../site/js/poriad.js";
import { serviceDraft, requestFacts, replyHref, newRequests } from "../site/js/kabinet.js";

// Сьогодні за Києвом: о 23:30 UTC 9 грудня в Києві вже 10-те.
assert.equal(kyivToday(new Date("2026-12-09T23:30:00Z")), "2026-12-10");

// Запит: лише повідомлення обовʼязкове; порожні поля — null.
assert.deepEqual(orderDraft("s1", { message: "  Корпоратив  " }, "2026-12-09").args,
  { p_service_id: "s1", p_wish_date: null, p_people: null, p_message: "Корпоратив", p_phone: null });
assert.deepEqual(orderDraft("s1", { date: "2026-12-20", people: "25", message: "x", phone: " +38 (067) 123-45-67 " }, "2026-12-09").args,
  { p_service_id: "s1", p_wish_date: "2026-12-20", p_people: 25, p_message: "x", p_phone: "+38 (067) 123-45-67" });
assert.match(orderDraft("s1", { message: "  " }).error, /Напишіть/);
assert.match(orderDraft("s1", { message: "x".repeat(1001) }).error, /1000/);
for (const people of ["0", "1001", "2.5", "abc"]) assert.match(orderDraft("s1", { message: "x", people }).error, /число/, people);
assert.match(orderDraft("s1", { message: "x", date: "2026-12-08" }, "2026-12-09").error, /минула/);
assert.equal(orderDraft("s1", { message: "x", date: "2026-12-09" }, "2026-12-09").error, undefined, "сьогодні можна");
assert.match(orderDraft("s1", { message: "x", phone: "call me" }).error, /Телефон/);

assert.match(orderError("REQUEST_LIMIT"), /вже надіслали/);
assert.match(orderError("OBJECTIONABLE_CONTENT"), /Перепишіть/);
assert.match(orderError("whatever"), /інтернет/);
assert.equal(sentText("Дон", "a@b.c"), "Дон відповість на a@b.c.");
assert.equal(sentText("", null), "Організатор відповість на вашу пошту.");

// Рядок пропозиції: родовий відмінок за останнім числом, «від»/«до» без пари.
assert.equal(offerPeople(20, 60), "20–60 людей");
assert.equal(offerPeople(10, 21), "10–21 людини");
assert.equal(offerPeople(11, 11), "11 людей");
assert.equal(offerPeople(21, null), "від 21 людини");
assert.equal(offerPeople(null, 1), "до 1 людини");
assert.equal(offerPeople(null, null), "");
assert.equal(offerPrice(8000), "від 8 000 ₴");
assert.equal(offerPrice(0), "безкоштовно");
assert.equal(offerPrice(null), "");
assert.equal(offerFacts({ people_min: 20, people_max: 60, price_from: 8000 }), "20–60 людей · від 8 000 ₴");

// Кабінет: межі пропозиції — як у базі (SERVICE_INVALID).
assert.deepEqual(serviceDraft({ title: " Квіз ", people_min: "20", people_max: "60", price_from: "8000" }).args,
  { p_title: "Квіз", p_description: null, p_people_min: 20, p_people_max: 60, p_price_from: 8000 });
assert.deepEqual(serviceDraft({ title: "Квіз", price_from: "0" }).args.p_price_from, 0, "безкоштовно — це 0, не порожньо");
assert.match(serviceDraft({ title: "Кв" }).error, /Назва/);
assert.match(serviceDraft({ title: "Квіз", people_min: "60", people_max: "20" }).error, /Людей/);
assert.match(serviceDraft({ title: "Квіз", people_min: "0" }).error, /Людей/);
assert.match(serviceDraft({ title: "Квіз", price_from: "99.5" }).error, /Ціна/);
assert.match(serviceDraft({ title: "Квіз", description: "x".repeat(601) }).error, /Опис/);

assert.equal(requestFacts({ wish_date: "2026-12-25", people: 25 }), "пт, 25 грудня · 25 людей");
assert.equal(requestFacts({ wish_date: null, people: 1 }), "1 людина");
assert.equal(requestFacts({}), "");
assert.equal(replyHref({ requester_email: "a@b.c", service_title: "Квіз & пиво" }), `mailto:a@b.c?subject=${encodeURIComponent("Ваш запит: Квіз & пиво")}`);
assert.equal(newRequests({ requests: [{ status: "new" }, { status: "archived" }, { status: "new" }] }), 2);
assert.equal(newRequests(null), 0);

console.log("order: ok");
