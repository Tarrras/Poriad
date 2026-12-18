// «Організаторам» у стилі головної (js/week.js): розділи з перфорацією й нічна мапа міста. На мапі не афіша міста, а
// те, що отримає організатор: його подія крапкою поруч з гостем і картка, яку гість бачить. Приклади — типові події з
// аудиторії сторінки, не справжні записи. MapLibre вантажиться, лише коли розділ мапи наближається.
import { cityOf, CATEGORIES, esc } from "./poriad.js?v=45";
import { reveal } from "./ui.js?v=45";
import { scene } from "./live.js?v=45";
import { $, $$, calm, slides, state, cityPicker, markCity, loadLibre, nightMap } from "./week.js?v=45";

reveal();
slides();

// ---- Перший екран: список наживо. Гості записуються згори, лічильник росте до 10 з 10, далі черга; хтось скасовує,
// і місце йде першому з черги. Це той самий «Приклад списку учасників», лише в русі.
const ARRIVE = [["ОК", "Оля К.", "art"], ["М", "Макс", "music"], ["ІР", "Ірина", "comedy", "+1"], ["Д", "Дмитро", "social"],
  ["А", "Аня", "sport"], ["ТС", "Тарас С.", "games"], ["Л", "Лєна", "kids", "директ"], ["В", "Вова", "music"], ["С", "Соня", "art"]];
const list = $("[data-list]"), count = $("[data-count]"), queue = $("[data-queue]");
const bump = (el) => el.animate([{ transform: "scale(1.3)" }, { transform: "none" }], { duration: 380, easing: "cubic-bezier(.3,1.6,.5,1)" });
function recount() {
  const n = [...list.children].filter((li) => !li.classList.contains("gone")).reduce((sum, li) => sum + Number(li.dataset.n), 0);
  if (count.textContent !== String(n)) { count.textContent = n; bump(count); }
  $("[data-roster]").classList.toggle("full", n >= 10);
}
function add([ini, name, g, tag = ""]) {
  list.insertAdjacentHTML("afterbegin", `<li class="add" data-n="${tag === "+1" ? 2 : 1}"><i class="g-${g}">${ini}</i><span>${name}</span>${tag ? `<small${tag === "з черги" ? ' class="q"' : ""}>${tag}</small>` : ""}</li>`);
  recount();
}
function wait(n) {
  queue.textContent = ["", "Ще один у черзі", "Ще двоє в черзі"][n];
  queue.classList.toggle("empty", !n);
  if (n) bump(queue);
}
const ROSTER = [
  () => list.animate([{ opacity: 1 }, { opacity: 0 }], { duration: 280, fill: "forwards" }).finished.then(() => {
    list.getAnimations().forEach((a) => a.cancel());
    list.innerHTML = "";
    wait(0);
    recount();
  }),
  ...ARRIVE.map((p) => () => add(p)),
  null, () => wait(1), () => wait(2), null,
  () => { [...list.children].find((li) => li.textContent.includes("Дмитро"))?.classList.add("gone"); recount(); },
  null, () => { list.querySelector(".gone")?.remove(); wait(1); add(["Ю", "Юля", "games", "з черги"]); }, null, null, null, null,
];
let beat = 0;
$("[data-roster]").classList.toggle("live", !calm);
scene($("[data-roster]"), () => { ROSTER[beat]?.(); beat = (beat + 1) % ROSTER.length; }, 650, 900);

// Квиток серії: найближчі чотири п’ятниці, щоб дати не застарівали.
const friday = new Date();
friday.setDate(friday.getDate() + ((12 - friday.getDay()) % 7));
$$("[data-dates] i").forEach((el, i) => { el.lastChild.textContent = new Date(friday.getFullYear(), friday.getMonth(), friday.getDate() + 7 * i).getDate(); });

// Болі й чек грають раз, коли їх добре видно, а не коли розділ лише виглянув з-під попереднього.
const play = new IntersectionObserver((list) => list.forEach(({ target, isIntersecting }) => {
  if (isIntersecting) { target.classList.add("play"); play.unobserve(target); }
}), { threshold: .6 });
$$(".pain-tks li, .receipt").forEach((el) => play.observe(el));

// ---- Від поста до запису: кроки йдуть самі, квиток гостя показує кожен. 1 — назва друкується з анонсу, 2 — штамп
// «Опубліковано», 3 — «Йду» і місця займаються. Клік по кроку зупиняє показ.
const how = $("#how"), steps = $$("#how .steps li"), title = $("[data-title]"), gseats = $("[data-gseats]"), go = $("[data-go]");
const TITLE = title.textContent;
let shown = 0;
function showStep(i) {
  const run = ++shown;
  how.dataset.step = i;
  steps.forEach((li, n) => li.classList.toggle("on", n === i));
  title.textContent = TITLE;
  gseats.textContent = i ? "0 з 10 місць" : "";
  if (i === 0) {
    let n = 0;
    const type = () => { if (run !== shown) return; title.textContent = TITLE.slice(0, ++n); if (n < TITLE.length) setTimeout(type, 60); };
    title.textContent = "";
    setTimeout(type, 350);
  }
  if (i === 2) {
    let n = 0;
    const take = () => { if (run !== shown) return; gseats.textContent = `${++n} з 10 місць`; if (n < 8) setTimeout(take, 240); };
    setTimeout(() => { if (run !== shown) return; go.animate([{ transform: "scale(.86)" }, { transform: "none" }], { duration: 420, easing: "cubic-bezier(.3,1.6,.5,1)" }); take(); }, 600);
  }
}
const holdHow = scene(how, () => showStep((Number(how.dataset.step ?? -1) + 1) % steps.length), 5200, 500);
$("#how .steps").addEventListener("click", (event) => {
  const li = event.target.closest("li");
  if (!li || calm) return;
  holdHow();
  how.classList.add("held");
  showStep(steps.indexOf(li));
});

// Зсув точки від центру міста (градуси) і відстань від гостя — щоб кожен приклад стояв у своєму місці.
const KINDS = [
  { chip: "Мафія", cat: "games", title: "Мафія щоп’ятниці", time: "19:00", day: "п’ятниця", seats: "8 з 10 місць", far: 400, at: [.002, -.004] },
  { chip: "Майстер-клас", cat: "art", title: "Майстер-клас з кераміки", time: "12:00", day: "субота", seats: "6 з 8 місць", far: 650, at: [.009, -.012] },
  { chip: "Клуб", cat: "social", title: "Книжковий клуб", time: "19:30", day: "середа", seats: "9 з 12 місць", far: 300, at: [-.006, .005] },
  { chip: "Пробіжка", cat: "sport", title: "Пробіжка з кавою після", time: "09:00", day: "неділя", seats: "14 з 20 місць", far: 900, at: [-.011, -.008] },
];
let kind = 0, map = null, pin = null, me = null;

function spots(city) {
  const k = KINDS[kind];
  const ev = [city.lng + k.at[1], city.lat + k.at[0]];
  // Гість — на південний захід від події, за k.far метрів.
  const d = k.far / 111320 / Math.SQRT2;
  return { ev, me: [ev[0] - d / Math.cos((ev[1] * Math.PI) / 180), ev[1] - d] };
}

function paintKind() {
  const k = KINDS[kind];
  const tk = $("[data-demo-tk]");
  tk.className = `tk sample demo-tk g-${k.cat}`;
  tk.innerHTML = `<span class="tk-stub"><b>${k.time}</b><small>${k.day}</small></span>
    <span class="tk-face"><small>${esc(CATEGORIES[k.cat])} · ${k.far} м від вас</small><b>${esc(k.title)}</b><span class="tk-seats">${k.seats}</span><i>Йду</i></span>`;
  $$("[data-kinds] button").forEach((b, i) => b.setAttribute("aria-pressed", String(i === kind)));
  if (!map) return;
  const city = cityOf(state.city), { ev, me: at } = spots(city);
  pin.getElement().className = `ev g-${k.cat}`;
  pin.getElement().innerHTML = `<span class="ev-pin"><svg class="ico" aria-hidden="true"><use href="img/icons.svg#i-${k.cat}"/></svg></span>`;
  pin.setLngLat(ev);
  me.setLngLat(at);
  map.getSource("walk").setData({ type: "Feature", geometry: { type: "LineString", coordinates: [at, ev] } });
  // Камера — між гостем і подією, з місцем під карткою внизу.
  map.fitBounds([at, ev], { padding: { top: 70, bottom: $("[data-demo-tk]").offsetHeight + 60, left: 70, right: 70 }, maxZoom: 14.6, duration: calm ? 0 : 1100 });
}

$("[data-kinds]").innerHTML = KINDS.map((k, i) => `<button type="button" data-k="${i}"><span class="dot g-${k.cat}"></span><b>${k.chip}</b></button>`).join("");
let holdMap = () => {};
$("[data-kinds]").addEventListener("click", (event) => {
  const b = event.target.closest("[data-k]");
  if (!b) return;
  holdMap();
  kind = Number(b.dataset.k);
  paintKind();
});
paintKind();


async function boot() {
  const city = cityOf(state.city);
  await loadLibre();
  map = await nightMap($("[data-livemap]"), [city.lng, city.lat], 14);
  map.addSource("walk", { type: "geojson", data: { type: "Feature", geometry: { type: "LineString", coordinates: [] } } });
  map.addLayer({ id: "walk", type: "line", source: "walk", layout: { "line-cap": "round" },
    paint: { "line-color": "#F6F0E4", "line-width": 3, "line-opacity": .75, "line-dasharray": [0, 2] } });
  me = new maplibregl.Marker({ element: Object.assign(document.createElement("i"), { className: "me" }) });
  pin = new maplibregl.Marker({ element: document.createElement("div"), anchor: "bottom" });
  me.setLngLat([city.lng, city.lat]).addTo(map);
  pin.setLngLat([city.lng, city.lat]).addTo(map);
  // Приклади йдуть по колу, поки мапа на екрані; будь-який дотик до мапи чи типів зупиняє показ.
  holdMap = scene($("[data-demo]"), () => { kind = (kind + 1) % KINDS.length; paintKind(); }, 3400, 2600);
  for (const type of ["mousedown", "touchstart"]) map.on(type, () => holdMap());
  $("[data-demo]").classList.add("live");
  paintKind();
}

cityPicker(() => {
  const city = cityOf(state.city);
  markCity(city);
  holdMap();
  if (map) { map.jumpTo({ center: [city.lng, city.lat] }); paintKind(); }
});
markCity(cityOf(state.city));

const near = new IntersectionObserver(([e]) => {
  if (!e.isIntersecting) return;
  near.disconnect();
  boot().catch(() => {});
}, { rootMargin: "600px 0px" });
near.observe($("[data-demo]"));
