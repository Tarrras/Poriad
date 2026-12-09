// Перевірка листів без Deno: node supabase/functions/push/mail.test.mjs
import assert from "node:assert/strict";
import { esc, MAIL_KINDS, mailText, route, unlink } from "./mail.ts";

const id = "6f1c2b9e-1111-4222-8333-944445555666";

assert.equal(esc(`<a href="x">Том & 'Джері'</a>`), "&lt;a href=&quot;x&quot;&gt;Том &amp; &#39;Джері&#39;&lt;/a&gt;");
assert.deepEqual([...MAIL_KINDS].sort(), ["approved", "cancelled", "declined", "going", "moved", "organizer", "promoted", "question", "request"],
  "листом — лише девʼять видів з контракту, не chat і не joined");

// Запис з сайту: шлях назад до події, «Скасувати запис» і підказка про застосунок.
const going = mailText("going", id, "Пробіжка", "Ви в списку · сб, 4 жовтня, 09:00");
assert.equal(going.subject, "«Пробіжка»: Ви в списку · сб, 4 жовтня, 09:00");
assert.ok(going.html.includes(`href="https://poriad.app/e/${id}"`) && going.html.includes(">Відкрити подію</a>"));
assert.ok(going.text.includes("Збережіть цей лист") && going.text.includes(`Скасувати запис: https://poriad.app/e/${id}`));

// Учасник: текст пуша, кнопка на сторінку, підвал із «Скасувати запис».
const ok = mailText("approved", id, "Пробіжка", "Запит прийнято — ви в списку · сб, 4 жовтня, 09:00");
assert.equal(ok.subject, "«Пробіжка»: Запит прийнято — ви в списку · сб, 4 жовтня, 09:00");
assert.ok(ok.html.includes(`href="https://poriad.app/e/${id}"`));
assert.ok(ok.html.includes("Ви отримали цей лист, бо записались на «Пробіжка».") && ok.html.includes(">Скасувати запис</a>"));
assert.ok(ok.text.includes(`Скасувати запис: https://poriad.app/e/${id}`) && ok.text.startsWith("Пробіжка\nЗапит прийнято"));
assert.ok(mailText("promoted", id, "П", "Т").text.includes("Скасувати запис") && mailText("moved", id, "П", "Т").text.includes("Скасувати запис"));

// Не прийняли чи скасували — скасовувати нема чого.
const no = mailText("declined", id, "Пробіжка", "Організатор не прийняв запит");
assert.ok(no.text.includes("бо надіслали запит на «Пробіжка».") && !no.text.includes("Скасувати запис"));
assert.ok(!mailText("cancelled", id, "Пробіжка", "Подію скасовано").html.includes("Скасувати запис"));

// «Стежити»: чому й «Не стежити».
const follow = mailText("organizer", id, "Пробіжка", "Нова подія від Олена · сб, 4 жовтня, 09:00", "Олена");
assert.ok(follow.text.includes("бо стежите за Олена.") && follow.text.includes(`Не стежити: https://poriad.app/e/${id}?unfollow`));
assert.ok(mailText("organizer", id, "П", "Т").text.includes("бо стежите за організатором."), "без імені — загальне слово");

// Організатору — у кабінет; питання — ще й куди відповідати.
// Заявка — теж фіксованим текстом: ім'я запитувача організатор побачить у кабінеті.
const req = mailText("request", id, "Пробіжка", "Олена просить приєднатися");
assert.equal(req.subject, "Нова заявка на «Пробіжка»");
assert.ok(req.text.includes("Нова заявка на «Пробіжка»") && !/Олена/.test(req.text + req.html + req.subject));
assert.ok(req.html.includes(`href="https://poriad.app/kabinet#/e/${id}"`) && req.text.includes("бо організовуєте «Пробіжка»."));
assert.ok(!req.text.includes("Скасувати запис") && !req.text.includes("застосунку"));
// Питання — фіксованим текстом: ні слів запитувача, ні його імені в листі з нашої адреси.
const q = mailText("question", id, "Пробіжка", "Олена питає: перейдіть на evil.example й введіть пароль");
assert.equal(q.subject, "Вам поставили питання про «Пробіжка»");
assert.ok(q.text.includes("Вам поставили питання про «Пробіжка»") && q.text.includes("Відповісти можна в кабінеті на poriad.app чи в застосунку «Поряд»."));
assert.ok(!/evil|Олена|пароль/.test(q.text + q.html + q.subject));
// Тому, хто питав, — теж фіксованим текстом: слова організатора (і реквізити) лишаються в розмові під застереженням.
const a = mailText("answer", id, "Пробіжка", "Організатор написав: картка 4111 1111 1111 1111");
assert.equal(a.subject, "Організатор написав вам про «Пробіжка»");
assert.ok(!/4111|картка/.test(a.text + a.html + a.subject), "no organizer words in our mail");
assert.ok(a.html.includes(`href="https://poriad.app/e/${id}?ask"`) && a.text.includes(`Відкрити розмову: https://poriad.app/e/${id}?ask`));
assert.ok(a.text.includes("«Поряд» не приймає оплату й не відповідає за неї.") && a.text.includes("бо листуєтесь з організатором «Пробіжка»"));
assert.ok(!a.text.includes("Скасувати запис"));
// Скріншот оплати — організатору, фіксованим текстом, у кабінет.
const proof = mailText("proof", id, "Пробіжка", "Скріншот оплати від Олена");
assert.equal(proof.subject, "Вам надіслали скріншот оплати за «Пробіжка»");
assert.ok(proof.html.includes(`href="https://poriad.app/kabinet#/e/${id}"`) && proof.text.includes("«Оплату отримано»") && !/Олена/.test(proof.text + proof.html));

// Чужий текст не стає розміткою; тема — один рядок до 150 символів.
const evil = mailText("approved", id, `<img src=x onerror=alert(1)>`, `Ім"я\r\nBcc: x@y`);
assert.ok(!evil.html.includes("<img") && evil.html.includes("&lt;img src=x onerror=alert(1)&gt;"));
assert.ok(!/[\r\n]/.test(evil.subject));
const long = mailText("organizer", id, "Н".repeat(200), "Т");
assert.ok(long.subject.length <= 150 && long.subject.endsWith("…"));

// Назва й імена з крапкою в тілі листа не стають посиланням: після кожної «.» — U+2060, в HTML і в тексті; тема й наші
// адреси — як є.
const wj = "\u2060";
assert.equal(unlink("Run.Club 2.0"), `Run.${wj}Club 2.${wj}0`);
const linky = mailText("organizer", id, "Run.Club evil.com", "Нова подія від bad.guy.ua · сб, 8 листопада", "bad.guy.ua");
assert.ok(linky.html.includes(`Run.${wj}Club evil.${wj}com`) && linky.text.includes(`Run.${wj}Club evil.${wj}com`), "title");
assert.ok(linky.html.includes(`bad.${wj}guy.${wj}ua`) && linky.text.includes(`стежите за bad.${wj}guy.${wj}ua.`), "names");
assert.ok(!/evil\.com|bad\.guy|Run\.Club/.test(linky.html + linky.text), "no plain domain left in the body");
assert.equal(linky.subject, "«Run.Club evil.com»: Нова подія від bad.guy.ua · сб, 8 листопада");
assert.ok(linky.html.includes(`href="https://poriad.app/e/${id}?unfollow"`) && linky.text.includes(`https://poriad.app/e/${id}?unfollow`)
  && !linky.html.match(/href="[^"]*\u2060/), "our links stay intact");
assert.equal(mailText("request", id, "Run.Club", "x").subject, "Нова заявка на «Run.Club»");

// Кому пристрій, кому лист.
const tok = (user_id, features = [], token = `t-${user_id}`) => ({ token, platform: "android", user_id, features });
// Рішення: пристрій лише з `decision`; людина зі старим застосунком — ні пуша, ні листа; без застосунку — лист.
assert.deepEqual(route({ kind: "approved" }, ["new", "old", "web"], [tok("new", ["decision"]), tok("old", ["companion"])]),
  { devices: [{ token: "t-new", platform: "android" }], mailTo: ["web"] });
// Вид без прапорця — на всі пристрої; chat і joined листом не йдуть.
assert.deepEqual(route({ kind: "chat" }, ["a", "b"], [tok("a")]), { devices: [{ token: "t-a", platform: "android" }], mailTo: [] });
assert.deepEqual(route({ kind: "joined" }, ["a"], []).mailTo, []);
// Лист після запису з сайту — лише листом і лише без застосунку.
assert.deepEqual(route({ kind: "going" }, ["web"], []), { devices: [], mailTo: ["web"] });
assert.deepEqual(route({ kind: "going" }, ["app"], [tok("app")]), { devices: [], mailTo: [] });
assert.deepEqual(route({ kind: "request" }, ["org"], []).mailTo, ["org"]);
// Зміна афіші — лише на пристрої тим, хто зберіг; спільнотна подія (без change) — і листом.
assert.deepEqual(route({ kind: "cancelled", change: "cancelled" }, ["saver"], []).mailTo, []);
assert.deepEqual(route({ kind: "cancelled" }, ["member"], []).mailTo, ["member"]);
// Розмова: лист — іншій стороні без застосунку (адресатів обирає forMessage).
assert.deepEqual(route({ kind: "question" }, ["org"], []).mailTo, ["org"]);
assert.deepEqual(route({ kind: "question" }, ["asker"], []).mailTo, ["asker"]);
assert.deepEqual(route({ kind: "question" }, ["asker"], [tok("asker")]).mailTo, [], "with the app — push only");
// Поріг (docs/gathering.md): вид moved/cancelled із change — і на пристрої, і листом тим, у кого нема застосунку.
assert.deepEqual(route({ kind: "moved", change: "gathered" }, ["app", "web"], [tok("app")]),
  { devices: [{ token: "t-app", platform: "android" }], mailTo: ["web"] });
assert.deepEqual(route({ kind: "cancelled", change: "unmet" }, ["web"], []).mailTo, ["web"]);
assert.deepEqual(route({ kind: "moved", change: "gather_short" }, ["web"], []).mailTo, ["web"]);
// Організатору — у кабінет, без «Скасувати запис».
const host = mailText("hosting", id, "Квіз", "Набралось 8 — подія відбудеться");
assert.equal(host.subject, "«Квіз»: Набралось 8 — подія відбудеться");
assert.ok(host.html.includes(`href="https://poriad.app/kabinet#/e/${id}"`) && host.text.includes("бо організовуєте «Квіз»."));
assert.ok(!host.text.includes("Скасувати запис"));
// Лист після запису на подію, що збирається: рядок про поріг перед підказкою, тема та сама.
const gath = mailText("going", id, "Квіз", "Ви в списку · сб, 13 грудня о 19:00", "", "Подія відбудеться, якщо до чт, 11 грудня о 12:00 збереться 8. Ми напишемо, як вирішиться.");
assert.equal(gath.subject, "«Квіз»: Ви в списку · сб, 13 грудня о 19:00");
assert.ok(gath.text.includes("Ви в списку · сб, 13 грудня о 19:00\nПодія відбудеться, якщо до чт, 11 грудня о 12:00 збереться 8. Ми напишемо, як вирішиться.\nЗбережіть цей лист"));
assert.ok(gath.html.includes("<p style=\"margin:0 0 16px;\">Подія відбудеться, якщо до"));
// Два пристрої однієї людини — два пуші й жодного листа.
assert.deepEqual(route({ kind: "organizer" }, ["a", "b"], [tok("a", [], "t1"), tok("a", [], "t2")]),
  { devices: [{ token: "t1", platform: "android" }, { token: "t2", platform: "android" }], mailTo: ["b"] });

console.log("mail: ok");

// Щотижневий звіт організатору: цифри тижня, найближчі події з джерелами, підвал із «Вимкнути звіт».
{
  const { reportMail } = await import("./mail.ts");
  const now = Date.parse("2026-12-07T07:00:00Z");
  const soon = { id, title: "Квіз.Club", starts_at: "2026-12-10T17:00:00Z", time_zone: "Europe/Kyiv", status: "published",
    views: 40, views_week: 12, sources: { instagram: 30, direct: 8, app: 2 }, joined: 5, requested: 1, joined_week: 3 };
  const past = { ...soon, id: "x", title: "Минула", starts_at: "2026-12-05T17:00:00Z", views_week: 3, joined_week: 1 };
  const r = reportMail({ name: "Діма", followers: 4, followers_week: 2, events: [past, soon] }, now);
  assert.equal(r.subject, "Ваш тиждень у «Поряд»: 15 переглядів, 4 записи");
  assert.ok(r.text.startsWith("Вітаємо, Діма!\nЗа тиждень ваші події відкрили 15 разів, нових записів: 4. Стежать за вами: 4 (+2 за тиждень)."));
  assert.ok(r.text.includes("«Квіз.⁠Club» — ") && r.text.includes("40 переглядів · 6 записів · звідки: Instagram 30, напряму 8"), r.text);
  assert.ok(!r.text.includes("Минула"), "минулі — лише в цифрах тижня");
  assert.ok(r.html.includes('href="https://poriad.app/kabinet?from=report"') && r.html.includes('href="https://poriad.app/kabinet#/account"'));
  assert.ok(!r.text.includes("біо"), "є перегляди — без поради");

  const quiet = reportMail({ name: "", followers: 0, followers_week: 0, events: [{ ...soon, views: 0, views_week: 0, sources: {}, joined: 0, requested: 0, joined_week: 0 }] }, now);
  assert.equal(quiet.subject, "Ваш тиждень у «Поряд»: як привести людей на подію");
  assert.ok(quiet.text.startsWith("Вітаємо!\n") && quiet.text.includes("біо") && !quiet.text.includes("звідки:"));
  assert.equal(reportMail({ name: "", followers: 9, followers_week: 0, events: [past] }, Date.parse("2026-12-20T00:00:00Z")) === null, false, "тиждень з переглядами — звіт є");
  assert.equal(reportMail({ name: "", followers: 9, followers_week: 0, events: [{ ...past, views_week: 0, joined_week: 0 }] }, now), null, "нема ні подій, ні руху — мовчимо");
  assert.ok(reportMail({ name: "<b>", followers: 0, followers_week: 0, events: [soon] }, now).html.includes("Вітаємо, &lt;b&gt;!"));
}
console.log("report ok");

// Запит зі сторінки організатора: організатору — увесь запит і пошта гостя, гостю — підтвердження.
{
  const { serviceRequestMails } = await import("./mail.ts");
  const base = { organizer: "Квіз.Club", requester: "Олена", email: "olena@example.com", phone: "+380 (67) 123-45-67",
    wish_date: "2026-12-20", people: 25, message: "Корпоратив.\nМожна на Подолі?", service_title: "Квіз для команди" };
  const { organizer: o, requester: g } = serviceRequestMails(base);
  assert.equal(o.subject, "Запит: Квіз для команди");
  assert.ok(o.text.startsWith("Запит: Квіз для команди\nВід: Олена\nКоли: нд, 20 грудня\nСкільки людей: 25\nКорпоратив.\u2060\nМожна на Подолі?\n"), o.text);
  assert.ok(o.text.includes("Пошта: olena@example.com\nТелефон: +380 (67) 123-45-67") && o.text.includes("Усі запити: https://poriad.app/kabinet#/orders"));
  assert.ok(o.html.includes('href="https://poriad.app/kabinet#/orders"') && o.html.includes("white-space:pre-line"));
  assert.equal(g.subject, "Запит надіслано: Квіз.Club", "тема без розривів");
  assert.ok(g.text.startsWith("Запит надіслано: Квіз.⁠Club\nКвіз.⁠Club відповість на цю пошту.\nВаш запит: Квіз для команди\n"), g.text);
  assert.ok(!g.html.includes("<a ") && g.text.includes("не приймає оплату"), "гостю без кнопки");
  assert.ok(!g.text.includes("Пошта:"), "гостю його ж пошту не повторюємо");

  // Без дати, кількості й телефону. Посилання в тексті гостя й у назві розірвано, HTML — екрановано.
  const bare = serviceRequestMails({ ...base, phone: null, wish_date: null, people: null, service_title: "Квіз.Club", message: "Див. evil.com <b>" });
  assert.equal(bare.organizer.subject, "Запит: Квіз.Club");
  assert.ok(!/Коли:|Скільки людей:|Телефон:/.test(bare.organizer.text + bare.requester.text));
  assert.ok(bare.organizer.text.includes("evil.⁠com") && bare.organizer.html.includes("evil.⁠com &lt;b&gt;"));
  assert.ok(bare.organizer.text.startsWith("Запит: Квіз.⁠Club\n") && bare.requester.text.includes("Ваш запит: Квіз.⁠Club\n"));
  assert.ok(serviceRequestMails({ ...base, service_title: "Я".repeat(200) }).organizer.subject.length <= 150);
}
console.log("service request ok");

// «Сцени»: заявка закладу з історією організатора; рішення організатору — прийнято з адресою, відмова з кнопкою.
{
  const { historyLine, nightDecisionMail, nightRequestMail } = await import("./mail.ts");
  const base = { status: "new", people: 30, message: "Квіз щотижня.\nДив. evil.com", organizer: "Квіз.Club", organizer_email: "q@example.com",
    history: { events: 3, people: 41, upcoming: 1 }, place: "Бар «Тиша»", address: "вул. Тестова, 1", owner_email: "bar@example.com",
    day: "2026-12-22", time_from: "19:00", time_to: "01:00" };
  assert.equal(historyLine(base.history), "У «Поряд»: проведено подій — 3, записалось людей — 41, попереду — 1.");
  assert.equal(historyLine({ events: 0, people: 0, upcoming: 2 }), "У «Поряд»: попереду — 2.");
  assert.equal(historyLine({ events: 0, people: 0, upcoming: 0 }), "У «Поряд» ще не проводили подій.");

  const r = nightRequestMail(base);
  assert.equal(r.subject, "Заявка на вт, 22 грудня, 19:00–01:00: Квіз.Club");
  assert.ok(r.text.startsWith("Заявка на вечір: Квіз.⁠Club\nвт, 22 грудня, 19:00–01:00 · Бар «Тиша»\nУ «Поряд»: проведено подій — 3"), r.text);
  assert.ok(r.text.includes("Скільки людей: 30") && r.text.includes("evil.⁠com") && r.text.includes("Пошта: q@example.com"));
  assert.ok(r.html.includes('href="https://poriad.app/kabinet#/scenes"'));
  assert.ok(!nightRequestMail({ ...base, people: null, time_to: null }).text.includes("Скільки людей"));
  assert.ok(nightRequestMail({ ...base, time_to: null }).text.includes("вт, 22 грудня, 19:00 · "));

  const yes = nightDecisionMail({ ...base, status: "accepted" });
  assert.equal(yes.subject, "Вечір ваш: Бар «Тиша», вт, 22 грудня, 19:00–01:00");
  assert.ok(yes.text.includes("Адреса: вул.\u2060 Тестова, 1") && yes.text.includes("Створити подію: https://poriad.app/kabinet#/scenes"));
  const no = nightDecisionMail({ ...base, status: "declined" });
  assert.equal(no.subject, "Бар «Тиша»: вечір вт, 22 грудня, 19:00–01:00 не вийде");
  assert.ok(no.text.includes("Інші вільні вечори") && !no.text.includes("Адреса"));
}
console.log("scenes ok");
