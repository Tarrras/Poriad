// Створити подію на сторінці (головна й «Організаторам»): людина описує подію реченням і одразу бачить сторінку, яку
// відкриє гість. Нічого не шлемо: речення лишається в браузері, поля розбирає js/announce.js. «Перевірити й
// опублікувати» кладе чернетку туди, де її чекає редактор кабінету, і веде в нього; входити там треба лише на публікації.
import { CATEGORIES, plural, track } from "./poriad.js?v=49";
import { parseEvent, seedDraft, isLong } from "./announce.js?v=49";
import { scene, still } from "./live.js?v=49";

// Чернетка й файли — ключі kabinet.js (`DRAFT`, `FILES`); текст довгого анонсу кабінет забирає звідси сам.
const DRAFT = "poriad.kabinet.draft", FILES = "poriad.kabinet", ANNOUNCE = "poriad.kabinet.announce", TEXT = "poriad.maker";
const EXAMPLES = [
  ["Мафія", "Мафія в п’ятницю о 19:00, 10 людей"],
  ["Майстер-клас", "Майстер-клас з кераміки в суботу о 12:00, 8 місць, 600 грн"],
  ["Квіз", "Квіз у четвер о 19:30, 40 місць, 150 грн"],
  ["Книжковий клуб", "Книжковий клуб у середу о 19:00, 12 місць"],
  ["Концерт", "Квартирник у суботу о 20:00, 30 місць, 200 грн"],
  ["Пробіжка", "Пробіжка й кава після в неділю о 9:00, 20 людей"],
];
const store = { get(key, box = localStorage) { try { return box.getItem(key); } catch { return null; } },
  set(key, value, box = localStorage) { try { value ? box.setItem(key, value) : box.removeItem(key); } catch { /* приватне вікно */ } } };
const longDay = (date, options) => new Intl.DateTimeFormat("uk-UA", { timeZone: "UTC", ...options }).format(new Date(`${date}T12:00:00Z`));

/** `from` — мітка кабінету (`home`, `org`), `city` — місто сторінки зараз, `seen` — що зараз намальовано на сторінці події. */
export function maker({ from, city, seen = () => {} }) {
  const form = document.querySelector("[data-maker]"), field = form.elements.text, page = document.querySelector("[data-pv]");
  const $ = (name) => page.querySelector(`[data-pv-${name}]`);
  const ticket = page.querySelector(".pv-tk"), error = form.querySelector("[data-mk-error]"), kinds = form.querySelector("[data-mk-kinds]");
  const submit = form.querySelector("[type=submit]"), waiting = form.querySelector("[data-mk-draft]"), GO = submit.textContent;

  let saved = null;
  try { saved = JSON.parse(store.get(DRAFT)); } catch { /* зіпсований запис */ }
  if (!saved?.title?.trim()) saved = null;

  function paint(e, by) {
    const genre = CATEGORIES[e.category] ? e.category : "";
    ticket.className = ticket.className.replace(/g-\w+/, `g-${genre || "none"}`);
    $("tag").textContent = CATEGORIES[genre] ?? "Жанр";
    $("title").textContent = e.title || "Назва події";
    $("title").classList.toggle("long", e.title.length > 42);
    $("title").classList.toggle("mid", e.title.length > 16 || /\S{10}/.test(e.title));
    $("by").textContent = by;
    $("time").textContent = e.time || "––:––";
    $("time").classList.toggle("empty", !e.time);
    $("day").textContent = e.date ? longDay(e.date, { weekday: "long", day: "numeric", month: "long" }) : "Дата";
    $("weekly").hidden = !e.weekly;
    $("when").textContent = e.date ? `${longDay(e.date, { day: "numeric", month: "long" })}${e.time ? `, ${e.time}` : ""}` : "Допишіть день і час";
    $("where").textContent = [e.city || city(), e.address].filter(Boolean).join(", ");
    $("price").textContent = e.price ? `${e.price} ₴` : "Безкоштовно";
    $("seats").textContent = plural(e.capacity || 10, ["місце", "місця", "місць"]);
    seen(e);
  }
  const fromDraft = (d) => ({ title: d.title, category: d.category, city: d.city, address: d.address, date: d.startDate, time: d.startTime, capacity: d.capacity, price: d.price, weekly: d.repeat });
  const print = () => { ticket.classList.remove("print"); void ticket.offsetWidth; ticket.classList.add("print"); };

  // Поки людина не торкнулась поля, приклад друкується сам: видно, що речення стає сторінкою.
  let stop = () => {}, demo = 0, run = 0;
  const example = (text) => paint(parseEvent(text), "Приклад сторінки");
  function type() {
    const text = EXAMPLES[demo++ % EXAMPLES.length][1], turn = ++run;
    let n = 0;
    const step = () => {
      if (turn !== run) return;
      field.placeholder = text.slice(0, ++n);
      // Сторінка збирається по цілих словах: з «о 1» вийшла б перша ночі, хоч далі друкується «о 19:00».
      example(n < text.length ? text.slice(0, Math.max(0, text.lastIndexOf(" ", n))) : text);
      if (n < text.length) setTimeout(step, 38);
    };
    print();
    step();
  }
  function hold() {
    stop();
    stop = () => {};
    run++;
    field.placeholder = EXAMPLES[0][1];
  }

  let started = false;
  function start(how) {
    if (!started) track("org_maker", { action: how, from });
    started = true;
  }
  function changed() {
    const text = field.value.trim();
    store.set(TEXT, text);
    error.textContent = "";
    waiting.hidden = !(saved && text);
    submit.textContent = saved ? (text ? "Замінити чернетку" : "Продовжити чернетку") : GO;
    for (const b of kinds.querySelectorAll("button")) b.setAttribute("aria-pressed", String(b.dataset.text === text));
    if (text) paint(parseEvent(field.value), "Збираєте ви");
    else if (saved) paint(fromDraft(saved), "Ваша чернетка");
    else example(field.placeholder);
    bar();
  }

  kinds.insertAdjacentHTML("beforeend", EXAMPLES.map(([name]) => `<button type="button" aria-pressed="false">${name}</button>`).join(""));
  [...kinds.querySelectorAll("button")].forEach((b, i) => { b.dataset.text = EXAMPLES[i][1]; });
  kinds.addEventListener("click", (event) => {
    const b = event.target.closest("button");
    if (!b) return;
    hold();
    field.value = b.dataset.text;
    start("kind");
    print();
    changed();
  });
  // Приклад міг друкуватись: повертаємо афішу до цілого речення.
  field.addEventListener("focus", () => { hold(); changed(); });
  field.addEventListener("input", () => { hold(); start("type"); changed(); });
  field.addEventListener("keydown", (event) => {
    if (event.key !== "Enter" || event.shiftKey || event.isComposing || !field.value.trim() || field.value.includes("\n")) return;
    event.preventDefault();
    form.requestSubmit();
  });
  form.addEventListener("submit", (event) => {
    event.preventDefault();
    const text = field.value.trim();
    if (!text && !saved) {
      error.textContent = "Напишіть, що ви проводите й коли. Решту можна додати далі.";
      field.focus();
      return;
    }
    if (text) {
      if (parseEvent(text).title.length < 3) {
        error.textContent = "Допишіть назву події.";
        field.focus();
        return;
      }
      store.set(DRAFT, JSON.stringify(seedDraft(text, city())));
      store.set(ANNOUNCE, isLong(text) ? text : "", sessionStorage);
      // Файли попередньої чернетки до нової події не належать.
      if (saved) try { indexedDB.deleteDatabase(FILES); } catch { /* приватне вікно */ }
      store.set(TEXT, "");
    }
    track("org_maker", { action: "go", from, long: isLong(text), draft: Boolean(saved && !text) });
    location.assign(`kabinet?from=${from}#/new`);
  });

  // Почата подія йде за людиною по сторінці.
  const strip = Object.assign(document.createElement("aside"), { className: "mk-bar g-none", hidden: true });
  strip.setAttribute("aria-label", "Почата подія");
  strip.innerHTML = `<span class="st"><b></b><small></small></span><p></p><button class="cta" type="button">Продовжити</button>`;
  strip.querySelector("button").addEventListener("click", () => form.requestSubmit());
  document.body.append(strip);
  let away = false;
  function bar() {
    const mine = Boolean(field.value.trim() || saved);
    strip.hidden = !(mine && away);
    if (strip.hidden) return;
    const e = field.value.trim() ? parseEvent(field.value) : fromDraft(saved);
    strip.className = `mk-bar g-${CATEGORIES[e.category] ? e.category : "none"}`;
    strip.querySelector(".st b").textContent = e.time || "––:––";
    strip.querySelector(".st small").textContent = e.date ? longDay(e.date, { weekday: "short", day: "numeric" }) : "дата";
    strip.querySelector("p").textContent = e.title || "Ваша подія";
  }
  new IntersectionObserver(([e]) => { away = !e.isIntersecting; bar(); }).observe(form);

  // Повернулись із кабінету кнопкою «Назад»: сторінка з кешу браузера не знає про нову чернетку.
  addEventListener("pageshow", (event) => { if (event.persisted) location.reload(); });

  field.value = store.get(TEXT) ?? "";
  if (saved) form.querySelector("[data-mk-title]").textContent = saved.title;
  changed();
  if (!field.value && !saved && !still) stop = scene(form, type, 6500, 700);
  return { repaint: changed };
}
