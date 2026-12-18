// Головна — тиждень міста розділами (DESIGN.md, «Тиждень міста»). Кожна цифра рахується з афіші prod на льоту:
// нічого не вигадуємо, а поки афіша не прийшла, у реченні стоїть «сотні».
import { inWhen, cityOf, CATEGORIES, displayTitle, stubParts, esc, plural, EVENTS, HOLIDAY, holidayEnd } from "./poriad.js?v=45";
import { ensureCards, openEvent, openInstall, bindLocks, applyStores, qr, reveal, seatsOf } from "./ui.js?v=45";
import { scene, alive } from "./live.js?v=45";
import { $, $$, calm, word, setNum, slides, entries, ahead, thisWeek, evening, cityIndex, days, weekday, state, cityPicker, markCity, bootMap, mapWeek } from "./week.js?v=45";

applyStores();
bindLocks();
reveal();

const inCity = (city) => `${/^[АЕЄИІЇОУЮЯ]/.test(city.name) ? "в" : "у"} ${city.in}`;
// Святковий розділ відкривається до slides(): прихований розділ зламав би перфорацію-прогрес.
const seasonEnd = holidayEnd(new Date());
$("#svyata").hidden = !seasonEnd;
slides();

// ---- Квиток рядка: корінець жанру з часом і паперова частина з назвою. Без постерів: обкладинки афіш здебільшого випадкові.
function ticket(e, card) {
  const [time, day] = stubParts({ starts_at: e.startsAt, time_zone: e.tz });
  const seats = card ? seatsOf(card) : "";
  const place = card?.place_name || card?.address || "";
  return `<button class="tk g-${esc(e.category)}" type="button" data-open="${esc(e.id)}">
    <span class="tk-stub"><b>${esc(time)}</b><small>${esc(day)}</small></span>
    <span class="tk-face"><b>${esc(displayTitle(e.title))}</b>${place ? `<span>${esc(place)}</span>` : ""}${seats ? `<span class="tk-seats">${esc(seats)}</span>` : ""}</span>
  </button>`;
}
document.addEventListener("click", (event) => {
  const id = event.target.closest("[data-open]")?.dataset.open;
  if (id) openEvent(id, entries.get(id));
});

// ---- Дані міста
// Вітрина продає вечір 20–32-річним і не дейтинг (PRODUCT.md): у рейках нема дитячих ранків і «побачень».
const OFF_BRAND = /побачен|знайомств|dating|\b\d{2}\s*[-–]\s*\d{2}\s*(рок|р\.)/i;
const grown = (e) => e.category !== "kids" && !OFF_BRAND.test(e.title);
// Сьогодні ввечері пусто — завтра ввечері, далі вихідні. Зустрічі, куди вже записались, першими, далі різні жанри.
function tonight(folded) {
  const upcoming = folded.filter((e) => ahead(e) && grown(e));
  const joined = (e) => e.origin === "community" && e.count > 0;
  const varied = (list) => {
    const sorted = [...list].sort((a, b) => joined(b) - joined(a)), seen = new Set();
    const first = sorted.filter((e) => joined(e) || (!seen.has(e.category) && seen.add(e.category)));
    return [...first, ...sorted.filter((e) => !first.includes(e))];
  };
  for (const [label, test] of [
    ["сьогодні ввечері", (e) => inWhen(e, "today") && evening(e)],
    ["завтра ввечері", (e) => inWhen(e, "tomorrow") && evening(e)],
    ["на вихідних", (e) => inWhen(e, "weekend")],
  ]) {
    const got = upcoming.filter(test);
    if (got.length >= 2) return { label, all: got.length, events: varied(got).slice(0, 12) };
  }
  return { label: "найближчим часом", all: 0, events: varied(upcoming.slice(0, 24)).slice(0, 12) };
}

function genres(week) {
  const groups = new Map();
  for (const e of week) groups.set(e.category, (groups.get(e.category) ?? 0) + 1);
  // «Дітям» — останнім: вітрина продає вечір; кількість лишається чесною.
  // Жанр з однією-двома подіями — не «топ»: смуга з «2» лише показує, що афіша порожня.
  return [...groups.entries()].filter(([, n]) => n >= 3).sort((a, b) => (a[0] === "kids") - (b[0] === "kids") || b[1] - a[1]).slice(0, 5);
}

// ---- Слайди
function paintWeek(week) {
  setNum($('[data-num="week"]'), week.length);
  $('[data-unit="week"]').textContent = `${word(week.length, EVENTS)}.`;
  $('[data-rc="week"]').textContent = week.length.toLocaleString("uk-UA");
}

// Біжучий рядок: найближчі події, двічі поспіль — так петля без шва.
function paintTicker(folded) {
  const list = folded.filter((e) => ahead(e) && grown(e)).slice(0, 28);
  const el = $("[data-ticker]");
  el.hidden = list.length < 6;
  const run = list.map((e) => {
    const [time, day] = stubParts({ starts_at: e.startsAt, time_zone: e.tz });
    return `<span class="g-${esc(e.category)}"><i></i>${esc(day)} ${esc(time)}<b>${esc(displayTitle(e.title))}</b></span>`;
  }).join("");
  el.innerHTML = `<div class="ticker-run">${run}${run}</div>`;
  el.firstElementChild.style.setProperty("--dur", `${list.length * 3.4}s`);
}
function paintTop(top) {
  const max = top[0]?.[1] || 1;
  $("[data-ranks]").innerHTML = top.map(([cat, n], i) => `<li class="g-${cat}"><a href="afisha.html${cityQuery({ cat })}">
    <span class="rk">${i + 1}</span><span class="nm">${esc(CATEGORIES[cat])}</span><b class="ct">${n.toLocaleString("uk-UA")}</b></a></li>`).join("");
  $$("[data-ranks] li").forEach((li, i) => { li.style.setProperty("--w", (top[i][1] / max).toFixed(3)); li.style.setProperty("--i", i); });
  $('[data-rc="top"]').textContent = top[0] ? CATEGORIES[top[0][0]] : "—";
}
// Сповіщення-приклади: формати — з пушів застосунку, назви й числа — з живої афіші міста. Перші два живі, решта сталі.
function paintPushes(city, folded, events, cards) {
  const push = (stamp, tone, title, body) => `<li class="g-${tone}" data-live><img src="icon.png" alt="" width="36" height="36">
    <p><small><i>${stamp}</i>Поряд</small><b>${esc(title)}</b><span>${esc(body)}</span></p></li>`;
  const out = [];
  const soon = events.map((e) => [e, cards.find((c) => c.id === e.id)]).find(([, c]) => c?.place_name);
  if (soon) out.push(push("За годину", soon[0].category, displayTitle(soon[0].title), `Початок за годину · ${soon[1].place_name}`));
  const weekend = folded.filter((e) => ahead(e) && grown(e) && inWhen(e, "weekend"));
  if (weekend.length >= 3) {
    const lead = weekend.slice(0, 2).map((e) => displayTitle(e.title)).join(", ");
    out.push(push("Вихідні", "comedy", `${city.name}: ${plural(weekend.length, EVENTS)} на вихідних`, `${lead} та ще ${weekend.length - 2}`));
  }
  $$("[data-pushes] [data-live]").forEach((li) => li.remove());
  $("[data-pushes]").insertAdjacentHTML("afterbegin", out.join(""));
}

async function paintTonight(folded, city) {
  const { label, all, events } = tonight(folded);
  const num = $('[data-num="tonight"]');
  num.hidden = !all;
  if (all) setNum(num, all);
  $('[data-unit="tonight"]').textContent = all ? `${word(all, EVENTS)} ${label}` : "Найближчим часом";
  $('[data-rc-label="tonight"]').textContent = label[0].toUpperCase() + label.slice(1);
  $('[data-rc="tonight"]').textContent = all ? all.toLocaleString("uk-UA") : "—";
  const cards = await ensureCards(events.map((e) => e.id)).catch(() => []);
  $('[data-rail="tonight"]').innerHTML = events.map((e) => ticket(e, cards.find((c) => c.id === e.id))).join("");
  paintPushes(city, folded, events, cards);
}
function paintDays(list) {
  const peak = list.reduce((a, b) => (b.n > a.n ? b : a), list[0]), max = peak.n || 1;
  const long = weekday(peak.at);
  const name = peak === list[0] ? "Сьогодні" : peak === list[1] ? "Завтра" : long[0].toUpperCase() + long.slice(1);
  $("[data-peak-say]").innerHTML = peak.n ? `<b>${esc(name)}</b> — найгарячіший день тижня` : "Тиждень по днях";
  $('[data-rc="peak"]').textContent = peak.n ? name.toLowerCase() : "—";
  $("[data-days]").innerHTML = list.map((d, i) => `<li${d === peak && d.n ? ' class="peak"' : ""}>
    <b>${d.n.toLocaleString("uk-UA")}</b><i class="col"></i><span>${i === 0 ? "сьогодні" : esc(weekday(d.at, "short"))}</span></li>`).join("");
  $$("[data-days] li").forEach((li, i) => { li.style.setProperty("--h", Math.max(.04, list[i].n / max).toFixed(3)); li.style.setProperty("--i", i); });
}
async function paintPeople(folded) {
  const people = folded.filter((e) => e.origin === "community" && ahead(e)).sort((a, b) => (b.count > 0) - (a.count > 0));
  $("[data-people-real]").hidden = !people.length;
  if (people.length) setNum($('[data-num="people"]'), people.length);
  $('[data-unit="people"]').textContent = `${word(people.length, ["зустріч", "зустрічі", "зустрічей"])} у місті вже збирають люди`;
  const shown = people.slice(0, 8);
  const rail = $('[data-rail="people"]');
  rail.hidden = !shown.length;
  if (!shown.length) return;
  const cards = await ensureCards(shown.map((e) => e.id)).catch(() => []);
  rail.innerHTML = shown.map((e) => ticket(e, cards.find((c) => c.id === e.id))).join("");
}

// ---- «Від людей»: віяло ваших зустрічей. Це приклад того, що збере сам гість, і так і підписано («Ваша зустріч»), тож
// активності не вигадуємо. Передній квиток наживо заповнюється до черги; чип чи задній квиток тасують віяло. Уперше
// віяло перебирає зустрічі саме, будь-який дотик зупиняє; зі «зменшити рух» усе стоїть.
const KINDS = [
  { chip: "Настолки", g: "games", genre: "Ігри", title: "Настолки в п’ятницю", time: "19:00", day: "п’ятниця", seats: 6 },
  { chip: "Пробіжка", g: "sport", genre: "Спорт", title: "Пробіжка й кава після", time: "09:00", day: "субота", seats: 12 },
  { chip: "Скетчинг", g: "art", genre: "Мистецтво", title: "Скетчинг у кав’ярні", time: "12:00", day: "неділя", seats: 8 },
  { chip: "Джем", g: "music", genre: "Музика", title: "Джем-сейшн у підвалі", time: "21:00", day: "п’ятниця", seats: 10 },
  { chip: "Пікнік", g: "outdoors", genre: "Природа", title: "Пікнік на схилах", time: "14:00", day: "субота", seats: 15 },
];
const fan = $("[data-fan]");
let front = 0, filling = 0, touring = 0;
// Тінь і рух — на кнопці-обгортці: маска вирізів на самому квитку обрізала б тінь.
fan.innerHTML = KINDS.map((k, i) => `<button class="fan-tk" type="button" data-k="${i}"><span class="tk big g-${k.g}">
  <span class="tk-stub"><b>${k.time}</b><small>${k.day}</small></span>
  <span class="tk-face"><b>${k.title}</b><span>Ваша зустріч · ${k.genre}</span>
    <span class="seats" aria-hidden="true">${"<i></i>".repeat(k.seats)}</span><span class="tk-seats" data-seats></span></span></span></button>`).join("");
$("[data-kinds]").innerHTML = KINDS.map((k, i) => `<button type="button" class="g-${k.g}" data-kind="${i}"><i></i>${k.chip}</button>`).join("");

function deal(i) {
  front = i;
  $$("[data-fan] .fan-tk").forEach((t, n) => {
    const slot = (n - i + KINDS.length) % KINDS.length;
    t.dataset.slot = slot;
    t.setAttribute("aria-label", slot ? `Показати: ${KINDS[n].title}` : `Зібрати свою: ${KINDS[n].title}`);
  });
  $$("[data-kinds] button").forEach((b, n) => b.setAttribute("aria-pressed", String(n === i)));
  fill(i);
}
// Місця займаються по одному, далі черга — як у справжній зустрічі, коли місця скінчились.
function fill(i) {
  const k = KINDS[i], tk = fan.children[i], dots = tk.querySelectorAll(".seats i"), label = tk.querySelector("[data-seats]");
  const show = (n) => {
    dots.forEach((d, j) => d.classList.toggle("on", j < n));
    const queue = n - k.seats;
    label.textContent = queue > 0 ? `${k.seats} з ${k.seats} · ${queue} в черзі` : `${n} з ${k.seats} місць`;
    label.classList.toggle("full", queue > 0);
  };
  const run = ++filling;
  if (calm) return show(Math.ceil(k.seats * .6));
  let n = 1;
  show(n);
  const step = () => { if (run !== filling) return; show(++n); if (n < k.seats + 2) setTimeout(step, n < k.seats ? 2400 / k.seats : 700); };
  setTimeout(step, 700);
}
function tour() {
  if (calm) return;
  const run = ++touring;
  const next = () => { if (run !== touring) return; deal((front + 1) % KINDS.length); setTimeout(next, 5600); };
  setTimeout(next, 5600);
}
let touched = false;
const stop = () => { touched = true; touring++; };
fan.addEventListener("click", (event) => {
  const t = event.target.closest("[data-k]");
  if (!t) return;
  stop();
  if (t.dataset.slot === "0") openInstall("create");
  else deal(Number(t.dataset.k));
});
$("[data-kinds]").addEventListener("click", (event) => {
  const b = event.target.closest("[data-kind]");
  if (!b) return;
  stop();
  deal(Number(b.dataset.kind));
});
deal(0);
filling++;
// Поза екраном віяло не крутиться: таймери стоять, доки розділ знову не з'явиться.
new IntersectionObserver(([e]) => {
  if (!e.isIntersecting) { touring++; filling++; return; }
  fill(front);
  if (!touched) tour();
}, { threshold: .4 }).observe(fan);

// ---- «Решта на нас»: справи кабінету закриваються самі, одна за одною, і все спочатку.
const chores = $$("[data-chores] li");
let chore = 0;
if (calm) chores.forEach((li) => li.classList.add("done"));
scene($("[data-chores]"), () => {
  if (chore > chores.length + 1) { chores.forEach((li) => li.classList.remove("done")); chore = 0; return; }
  chores[chore++]?.classList.add("done");
}, 850, 500);

// ---- «Шукаю компанію»: компанія на подію збирається наживо. Хтось проситься, ви берете, далі чат з тими, хто йде.
const who = $("[data-who]"), chat = $("[data-chat]"), left = $("[data-ask-left]");
const pop = (el) => el.animate([{ transform: "translateY(12px) scale(.9)", opacity: 0 }, { transform: "none", opacity: 1 }], { duration: 480, easing: "cubic-bezier(.3,1.6,.5,1)" });
function want([ini, name, g]) {
  who.insertAdjacentHTML("beforeend", `<li><i class="g-${g}">${ini}</i><span>${name}<small>хоче піти з вами</small></span><em>Взяти</em></li>`);
  pop(who.lastElementChild);
}
function take(i) {
  const li = who.children[i];
  li.classList.add("took");
  li.querySelector("em").textContent = "Іде";
  pop(li.querySelector("em"));
  const free = 2 - who.querySelectorAll(".took").length;
  left.textContent = free ? `ще ${free} місце` : "компанія зібрана";
}
function say(text, out = false) {
  chat.insertAdjacentHTML("beforeend", `<p${out ? ' class="out"' : ""}>${text}</p>`);
  pop(chat.lastElementChild);
}
const ASK = [
  () => { who.innerHTML = ""; chat.innerHTML = ""; left.textContent = "2 місця"; },
  () => want(["ОК", "Оля К.", "art"]), null, () => take(0),
  () => want(["М", "Макс", "music"]), null, () => take(1), null,
  () => say("Зустрінемось біля входу о 19:45?"), null, () => say("Так! Я в жовтій куртці", true), null, null, null, null,
];
let asked = 0;
scene($("[data-ask]"), () => { ASK[asked]?.(); asked = (asked + 1) % ASK.length; }, 750, 600);

// ---- Святковий сезон: гірлянда з квитків справжніх святкових подій міста на прищіпках і табло «До Нового року».
// Вогники запалюються по черзі, коли гірлянда вперше на екрані; поза екраном і зі «зменшити рух» усе стоїть.
const LIGHTS = ["#E5487E", "#F2C23A", "#2BAFA3", "#7656E0", "#EE7440", "#3A60D6"];
const newYear = seasonEnd && Date.parse(`${seasonEnd.getUTCFullYear()}-01-01T00:00:00+02:00`);
const garland = $("[data-garland]");
let hung = [], hungFor = "", lit = false;

async function paintHoliday(folded, city) {
  const list = folded.filter((e) => ahead(e) && Date.parse(e.startsAt) < +seasonEnd && HOLIDAY.test(e.title) && !OFF_BRAND.test(e.title));
  const before = Date.now() < newYear;
  // «31 грудня» — як розділ воркера: усе, що 31 грудня й 1 січня, не лише святкове за назвою.
  const nye = before && folded.some((e) => ahead(e) && Math.abs(Date.parse(e.startsAt) - newYear) < 864e5);
  // Лише те, що справді є в афіші міста.
  const kinds = [list.some((e) => e.category === "kids") && "вистави для дітей", list.some((e) => e.category === "music") && "різдвяні концерти",
    list.some((e) => /вертеп/i.test(e.title)) && "вертепи", nye && "де зустріти 31 грудня"].filter(Boolean);
  const say = kinds.length > 1 ? `${kinds.slice(0, -1).join(", ")} й ${kinds.at(-1)}` : kinds[0];
  $("[data-xmas-copy]").textContent = list.length ? `${plural(list.length, EVENTS)} до 8 січня${say ? `: ${say}` : ""}.` : "";
  $("[data-xmas-all]").href = `/afisha/${city.slug}/svyata`;
  $("[data-xmas-ny]").href = `/afisha/${city.slug}/novyi-rik`;
  $("[data-xmas-ny]").hidden = !nye;
  // До 16 квитків рівно по всьому сезону: де подій густо, там і на гірлянді густіше.
  const every = Math.ceil(list.length / 16);
  const picked = list.filter((_, i) => i % every === 0);
  const cards = await ensureCards(picked.map((e) => e.id)).catch(() => []);
  if (city.name !== state.city) return;
  hung = picked.map((e) => [e, cards.find((c) => c.id === e.id)]);
  hungFor = "";
  hang();
}

let seed = 11;
const rnd = (a, b) => { seed = (seed * 16807) % 2147483647; return a + (b - a) * ((seed - 1) / 2147483646); };
// Дріт провисає між квитками; вогники сидять на дроті під його нахилом, квитки висять у найнижчій точці.
function hang() {
  const narrow = innerWidth < 640;
  const pad = parseFloat(getComputedStyle(garland.closest(".slide")).paddingLeft);
  const key = `${narrow}|${pad}|${hung.length}`;
  if (!hung.length || key === hungFor) return;
  hungFor = key;
  seed = 11;
  const n = hung.length, step = narrow ? 172 : 236, w = narrow ? 140 : 184, y0 = 18, sag = narrow ? 30 : 40;
  const W = pad * 2 + n * step, H = narrow ? 292 : 338, hook = (k) => pad + k * step;
  let d = `M0 2Q${pad / 2} ${y0 + 8} ${hook(0)} ${y0}`;
  for (let k = 0; k < n; k++) d += `Q${hook(k) + step / 2} ${y0 + 2 * sag} ${hook(k + 1)} ${y0}`;
  d += `Q${hook(n) + pad / 2} ${y0 + 8} ${W} 2`;
  // Змінні — через style.setProperty: CSP сайту (style-src 'self') відкидає атрибути style у розмітці.
  const bulbs = [], hangs = [];
  for (let k = 0; k < n; k++) for (const t of [0.2, 0.8]) {
    const i = bulbs.length;
    bulbs.push({ x: `${(hook(k) + step * t).toFixed(1)}px`, y: `${(y0 + 4 * sag * t * (1 - t)).toFixed(1)}px`,
      r: `${(Math.atan(4 * sag * (1 - 2 * t) / step) * 180 / Math.PI).toFixed(1)}deg`, g: LIGHTS[i % LIGHTS.length], on: `${i * 55}ms`,
      tw: `${rnd(1.6, 3.4).toFixed(2)}s`, "tw-d": `-${rnd(0, 3).toFixed(2)}s` });
  }
  const tickets = hung.map(([e, card], k) => {
    const [time, day] = stubParts({ starts_at: e.startsAt, time_zone: e.tz });
    const place = card?.place_name || card?.address || "";
    hangs.push({ w: `${w}px`, x: `${hook(k) + step / 2 - w / 2}px`, y: `${y0 + sag + 7}px`, r0: `${rnd(-3, 3).toFixed(1)}deg`,
      a: `${rnd(1.3, 2.6).toFixed(1)}deg`, d: `${rnd(3.2, 4.8).toFixed(2)}s`, dl: `-${rnd(0, 4).toFixed(2)}s` });
    return `<button class="gt g-${esc(e.category)}" type="button" data-open="${esc(e.id)}">` +
      `<span class="pin" aria-hidden="true"></span><span class="gt-stub"><b>${esc(time)}</b><small>${esc(day)}</small></span>` +
      `<span class="gt-face"><b>${esc(displayTitle(e.title))}</b>${place ? `<span>${esc(place)}</span>` : ""}</span></button>`;
  }).join("");
  garland.innerHTML = `<div class="gl-track"><svg class="gl-wire" width="${W}" height="${H}" aria-hidden="true"><path d="${d}"/><path d="${d}"/></svg>` +
    `${'<span class="bulb"><i></i><b></b></span>'.repeat(bulbs.length)}${tickets}</div>`;
  const put = (el, vars) => Object.entries(vars).forEach(([k, v]) => el.style.setProperty(`--${k}`, v));
  const track = garland.firstElementChild;
  track.style.width = `${W}px`;
  put(track, { "gl-h": `${H}px` });
  garland.querySelectorAll(".bulb").forEach((el, i) => put(el, bulbs[i]));
  garland.querySelectorAll(".gt").forEach((el, i) => put(el, hangs[i]));
  garland.classList.remove("lit", "twinkle");
  if (calm) garland.classList.add("lit", "twinkle");
  else if (lit) light();
}
function light() {
  garland.classList.add("lit");
  setTimeout(() => garland.classList.add("twinkle"), garland.querySelectorAll(".bulb").length * 55 + 700);
}

// Табло: перекидні цифри, як на вокзалі; опівночі 31 грудня перекидається на рік. #opivnich — останні 12 секунд року.
const board = $("[data-board]");
const shift = location.hash === "#opivnich" ? newYear - 12000 - Date.now() : 0;
const UNITS = { d: ["день", "дні", "днів"], h: ["година", "години", "годин"], m: ["хвилина", "хвилини", "хвилин"], s: ["секунда", "секунди", "секунд"] };
const cell = `<span class="fl"><span class="top"></span><span class="bot"></span><span class="ft"></span><span class="fb"></span></span>`;
let boardMode = "", ticking = 0;
function flip(fl, ch, first) {
  const [top, bot, ft, fb] = fl.children;
  const old = top.textContent;
  if (old === ch) return;
  if (first || calm || document.hidden) { top.textContent = bot.textContent = ch; return; }
  ft.textContent = bot.textContent = old;
  fb.textContent = top.textContent = ch;
  fl.classList.remove("go");
  void fl.offsetWidth;
  fl.classList.add("go");
  fb.addEventListener("animationend", () => { bot.textContent = ch; fl.classList.remove("go"); }, { once: true });
}
function tick() {
  const left = newYear - Date.now() - shift, done = left <= 0, first = boardMode !== String(done);
  if (first) {
    boardMode = String(done);
    board.classList.toggle("done", done);
    board.innerHTML = done
      ? `<p class="nyb-cap">З Новим роком!</p><div class="flaps" aria-hidden="true"><div class="nyb-u"><div data-u="y">${cell.repeat(4)}</div></div></div>`
      : `<p class="nyb-cap">До Нового року</p><div class="flaps" aria-hidden="true">${Object.keys(UNITS).map((u) =>
        `<div class="nyb-u"><div data-u="${u}">${cell}${cell}</div><small data-l="${u}"></small></div>`).join('<i class="colon"></i>')}</div>`;
  }
  if (done) {
    const year = String(seasonEnd.getUTCFullYear());
    board.querySelectorAll("[data-u=y] .fl").forEach((fl, i) => flip(fl, year[i], false));
    board.setAttribute("aria-label", `З Новим роком! ${year}`);
    return;
  }
  const s = Math.floor(left / 1000);
  const parts = { d: Math.floor(s / 86400), h: Math.floor(s / 3600) % 24, m: Math.floor(s / 60) % 60, s: s % 60 };
  for (const [u, v] of Object.entries(parts)) {
    const t = String(Math.min(v, 99)).padStart(2, "0");
    board.querySelectorAll(`[data-u=${u}] .fl`).forEach((fl, i) => flip(fl, t[i], first));
    board.querySelector(`[data-l=${u}]`).textContent = word(v, UNITS[u]);
  }
  board.setAttribute("aria-label", `До Нового року ${plural(parts.d, UNITS.d)} ${plural(parts.h, UNITS.h)} ${plural(parts.m, UNITS.m)}`);
}
if (seasonEnd) {
  tick();
  new IntersectionObserver(([e]) => {
    garland.classList.toggle("idle", !e.isIntersecting);
    if (e.isIntersecting && !lit) { lit = true; if (!calm) light(); }
  }, { threshold: .3 }).observe(garland);
  new IntersectionObserver(([e]) => {
    clearInterval(ticking);
    if (e.isIntersecting) { tick(); ticking = setInterval(tick, 1000); }
  }).observe(board);
  new ResizeObserver(hang).observe(document.documentElement);
}

alive();

const cityQuery = (extra = {}) => {
  const params = new URLSearchParams(extra);
  if (state.city !== "Київ") params.set("city", state.city);
  return params.toString() ? `?${params}` : "";
};
cityPicker(() => load());

function failed() {
  $('[data-rail="tonight"]').innerHTML = `<div class="oops"><b>Афіша зараз не відповідає</b><button class="cta" type="button" data-retry>Спробувати ще</button></div>`;
  $("[data-retry]").onclick = load;
}

async function load() {
  const city = cityOf(state.city);
  markCity(city);
  $$("[data-city-in]").forEach((el) => { el.textContent = inCity(city); });
  $$("[data-city-of]").forEach((el) => { el.textContent = city.of; });
  $$("[data-all]").forEach((a) => { a.href = `afisha.html${cityQuery()}`; });
  bootMap(city);
  let folded;
  // Запит афіші на prod іде ~3 с і зрідка падає за таймаутом (500) — одна тиха повторна спроба.
  try { folded = await cityIndex(city.name).catch(() => cityIndex(city.name)); } catch { failed(); return; }
  if (city.name !== state.city) return;
  const week = folded.filter(thisWeek), top = genres(week);
  paintWeek(week);
  mapWeek(city, week);
  paintTicker(folded);
  paintTop(top);
  paintDays(days(week));
  await Promise.all([paintTonight(folded, city), paintPeople(folded), seasonEnd && paintHoliday(folded, city)]);
}

// QR — лише там, де його є чим сканувати: на телефоні замість нього знак.
if (matchMedia("(min-width: 901px)").matches) $("[data-recap-qr]").innerHTML = qr("poriad.app/app");
load();
