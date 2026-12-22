// «Організаторам» (DESIGN.md, «Сайт»): подію можна створити на першому екрані (js/maker.js), і її промінь одразу
// загоряється в нічному місті (js/city.js). Нижче — шлях посилання від чату до наступної дати й подія серед справжньої
// програми міста. Гості в прикладах вигадані й підписані як приклад; програма й промені — з живої афіші.
import { cityOf, CATEGORIES, displayTitle, esc, inWhen, timeOf } from "./poriad.js?v=47";
import { ensureCards, reveal } from "./ui.js?v=47";
import { scene, still } from "./live.js?v=47";
import { maker } from "./maker.js?v=47";
import { nightCity, beamsOf } from "./city.js?v=47";
import { tonight, programRows } from "./program.js?v=47";
import { $, $$, ahead, calm, slides, state, cityIndex, cityPicker, markCity } from "./week.js?v=47";

reveal();
slides();
const top = $("#start"), wide = () => innerWidth > 900;
let sky = null, program = null, others = [], mine = { category: "games", title: "Мафія", time: "19:00" };

// ---- Ваш промінь: стоїть за карткою події, спалахує заново, коли міняється жанр.
const spot = (city) => ({ lng: city.lng - .002, lat: city.lat + .0015 });
function light() {
  if (!sky) return;
  const at = spot(cityOf(state.city)), [own] = beamsOf([{ ...at, category: mine.category, startsAt: "2000-01-01T00:00:00Z", tz: "Europe/Kyiv" }]);
  // На телефоні текст лежить просто на місті: чужі промені ближче за ~900 м світили б крізь літери.
  const clear = wide() ? others : others.filter((b) => Math.hypot((b.lng - at.lng) * .64, b.lat - at.lat) > .008);
  sky.light([...clear.map((b) => ({ ...b, delay: -1e6 })), { ...own, height: 1500, size: 2.4 }]);
}
const event = maker({ from: "org", city: () => state.city, seen(e) {
  const fresh = e.category !== mine.category;
  mine = e;
  if (fresh) light();
  among();
} });

// Камера обертається довкола вашого променя: перший екран і чотири кроки, на останньому відходить, щоб було видно місто.
const LEGS = [{ bearing: -22, zoom: 15.1, pitch: 70 }, { bearing: 18, zoom: 15.7, pitch: 66 }, { bearing: 58, zoom: 16.1, pitch: 62 }, { bearing: 98, zoom: 15.7, pitch: 66 }, { bearing: 138, zoom: 14.6, pitch: 72 }];
const opened = performance.now();
function view() {
  const steps = $("[data-steps]"), first = steps.offsetTop, leg = steps.offsetHeight / 4;
  const way = scrollY < first ? scrollY / first : 1 + (scrollY - first) / leg, i = Math.min(LEGS.length - 2, Math.max(0, Math.floor(way)));
  const k = Math.min(1, Math.max(0, way - i)), t = k * k * (3 - 2 * k), mix = (key) => LEGS[i][key] + (LEGS[i + 1][key] - LEGS[i][key]) * t;
  const drift = still || matchMedia("(pointer: coarse)").matches ? 0 : 4 * Math.sin((performance.now() - opened) / 8000);
  return { ...spot(cityOf(state.city)), zoom: mix("zoom") - (wide() ? 0 : .5), pitch: mix("pitch"), bearing: mix("bearing") + drift, shift: wide() ? .5 : .62, lift: wide() ? .5 : -.8 };
}
async function boot() {
  const city = cityOf(state.city);
  top.dataset.city = city.slug;
  if (navigator.connection?.saveData) return;
  sky = await nightCity($("[data-sky]"), city, view);
  top.classList.add("live");
  light();
}

// «Створити подію» в шапці й унизу — до поля вгорі, одразу з курсором у ньому.
$$("[data-start]").forEach((a) => a.addEventListener("click", (click) => {
  click.preventDefault();
  scrollTo({ top: 0, behavior: calm ? "auto" : "smooth" });
  $("#mk-text").focus({ preventScroll: true });
}));
const bar = $("header.bar");
const header = () => { bar.classList.toggle("over", top.getBoundingClientRect().bottom > bar.offsetHeight); bar.classList.toggle("deep", scrollY > 24); };
addEventListener("scroll", header, { passive: true });
header();

// ---- Кроки: на широкому екрані сцени переїжджають в один липкий екран праворуч і міняються разом із кроком. На
// телефоні кожна лишається під своїм текстом.
const steps = $$("[data-step]"), screens = $$("[data-scr]"), device = $("[data-device]"), room = matchMedia("(min-width: 901px)");
function seat() {
  screens.forEach((s, i) => (room.matches ? device : steps[i]).append(s));
  $("[data-steps]").classList.toggle("pinned", room.matches);
}
seat();
room.addEventListener("change", seat);
const at = new IntersectionObserver((list) => list.forEach((e) => {
  if (!e.isIntersecting) return;
  const now = steps.indexOf(e.target);
  steps.forEach((s, i) => s.classList.toggle("on", i === now));
  screens.forEach((s, i) => s.classList.toggle("on", i === now));
}), { rootMargin: "-50% 0px -50% 0px" });
steps.forEach((s) => at.observe(s));
screens[0].classList.add("on");

// ---- Список наживо: гості записуються, лічильник росте до 10 з 10, далі черга; хтось скасовує — місце йде першому з черги.
const ARRIVE = [["ОК", "Оля К.", "art"], ["М", "Макс", "music"], ["ІР", "Ірина", "comedy", "+1"], ["Д", "Дмитро", "social"],
  ["А", "Аня", "sport"], ["ТС", "Тарас С.", "games"], ["Л", "Лєна", "kids", "додано вами"], ["В", "Вова", "music"], ["С", "Соня", "art"]];
const list = $("[data-list]"), count = $("[data-count]"), queue = $("[data-queue]");
const recount = () => { count.textContent = [...list.children].filter((li) => !li.classList.contains("gone")).reduce((sum, li) => sum + Number(li.dataset.n), 0); };
function add([ini, name, g, tag = ""]) {
  list.insertAdjacentHTML("afterbegin", `<li class="add" data-n="${tag === "+1" ? 2 : 1}"><i class="g-${g}">${ini}</i><span>${name}</span>${tag ? `<small>${tag}</small>` : ""}</li>`);
  recount();
}
function wait(n) {
  queue.textContent = ["", "Ще один у черзі", "Ще двоє в черзі"][n];
  queue.classList.toggle("empty", !n);
}
const ROSTER = [
  () => { list.innerHTML = ""; ARRIVE.slice(0, 5).forEach(add); wait(0); }, // порожнього списку на пів екрана не показуємо
  ...ARRIVE.slice(5).map((p) => () => add(p)),
  null, () => wait(1), () => wait(2), null,
  () => { [...list.children].find((li) => li.textContent.includes("Дмитро"))?.classList.add("gone"); recount(); },
  null, () => { list.querySelector(".gone")?.remove(); wait(1); add(["Ю", "Юля", "games", "з черги"]); }, null, null, null, null,
];
let beat = 0;
$("[data-roster]").classList.toggle("live", !calm);
if (!calm) ROSTER[beat++]();
scene($("[data-roster]"), () => { ROSTER[beat]?.(); beat = (beat + 1) % ROSTER.length; }, 800, 900);

// ---- Чотири найближчі п'ятниці: у кожної дати свій список.
$("[data-weeks]").innerHTML = [10, 8, 5, 2].map((n, i) => {
  const now = new Date(), day = new Date(now.getFullYear(), now.getMonth(), now.getDate() + ((12 - now.getDay()) % 7 || 7) + i * 7);
  return `<li class="g-games"><span class="st"><b>${day.getDate()}</b><small>${esc(day.toLocaleDateString("uk-UA", { month: "short" }).replace(".", ""))}</small></span><p><b>${n} з 10</b><i>${"<u></u>".repeat(n)}${"<s></s>".repeat(10 - n)}</i></p></li>`;
}).join("");

// ---- Подія серед справжньої програми міста.
function among() {
  if (!program) return;
  // Чотири події довкола вашого часу, щоб ваша стала на своє місце, а не посеред чужих 18:00.
  const at = mine.time || "19:00", clock = (e) => timeOf(new Date(e.startsAt), e.tz);
  const split = program.events.filter((e) => clock(e) <= at).length, from = Math.max(0, Math.min(split - 2, program.events.length - 4));
  const events = program.events.slice(from, from + 4), { cards } = program;
  const rows = programRows(events, cards).split("</li>").filter(Boolean).map((r) => `${r}</li>`);
  const genre = CATEGORIES[mine.category] ? mine.category : "none";
  rows.splice(split - from, 0, `<li class="yours"><a class="g-${genre}" href="#start" data-start-here><span class="pg-t"><b>${esc(at)}</b><small>${esc((CATEGORIES[mine.category] ?? "подія").toLowerCase())}</small></span>`
    + `<span class="pg-f"><b>${esc(displayTitle(mine.title || "Ваша подія"))}</b><span>Ваша подія</span><em>${mine.price ? `${esc(String(mine.price))} ₴` : "Безкоштовно"}</em></span></a></li>`);
  $("[data-among]").innerHTML = rows.join("");
}

async function load() {
  const city = cityOf(state.city);
  markCity(city);
  event.repaint();
  const folded = await cityIndex(city.name).catch(() => cityIndex(city.name)).catch(() => []);
  if (city.name !== state.city || !folded.length) return;
  others = beamsOf(folded.filter((e) => ahead(e) && inWhen(e, "today")));
  light();
  const { events } = tonight(folded), cards = await ensureCards(events.map((e) => e.id)).catch(() => []);
  if (city.name !== state.city || !events.length) return;
  program = { events, cards };
  among();
}
cityPicker(() => {
  const city = cityOf(state.city);
  top.dataset.city = city.slug;
  others = [];
  sky?.move(city);
  light();
  load();
});
boot().catch((error) => console.warn("city", error));
load();
