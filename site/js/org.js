// «Організаторам» (docs/design-live.md, «Одна подія»): подію можна створити на першому екрані (js/maker.js), а далі та сама подія
// проходить увесь шлях у кадрі js/hall.js. Нижче — вона ж серед справжньої програми міста.
import { cityOf, CATEGORIES, CITIES, displayTitle, esc, timeOf } from "./poriad.js?v=61";
import { ensureCards, reveal } from "./ui.js?v=61";
import { maker } from "./maker.js?v=61";
import { tonight, programRows, weekOf } from "./program.js?v=61";
import { ringOf, ticket } from "./evening.js?v=61";
import { startHall, setCity, dress, onBuild } from "./hall.js?v=61";
import { $, $$, slides, state, cityIndex, cityPicker, markCity } from "./week.js?v=61";

reveal();
slides();
let program = null, mine = { category: "games", title: "Мафія", time: "19:00", capacity: 10 };
onBuild(() => dress(mine, state.city));
startHall();
const event = maker({ from: "org", city: () => state.city, seen(e) {
  mine = e;
  // Місто з речення веде за собою мапу й програму.
  if (e.city !== state.city && CITIES.some((c) => c.name === e.city)) { state.city = e.city; load(); return; }
  dress(mine, state.city);
  // Приклад друкується сам: список, який уже на екрані, не перебудовуємо, бо рядки різної висоти зсувають сторінку під пальцем.
  if ($("#mk-text").value || $("[data-among]").getBoundingClientRect().top > innerHeight) among();
} });

// «Створити подію» в шапці й унизу: до поля вгорі, одразу з курсором у ньому. Кадр сам відмотується назад. Клавіатура iPhone
// відкривається лише з самого дотику, тож слова першого кадру показуємо, не чекаючи прокрутки: сховане поле фокуса не бере.
$$("[data-start]").forEach((a) => a.addEventListener("click", (click) => {
  click.preventDefault();
  scrollTo({ top: 0, behavior: "instant" });
  $(".b-make").classList.add("on");
  $("#mk-text").focus({ preventScroll: true });
}));

// ---- Подія серед справжньої програми міста.
function among() {
  if (!program) return;
  // Чотири події довкола вашого часу, щоб ваша стала на своє місце, а не посеред чужих 18:00.
  const at = mine.time || "19:00", clock = (e) => timeOf(new Date(e.startsAt), e.tz);
  const split = program.events.filter((e) => clock(e) <= at).length, from = Math.max(0, Math.min(split - 2, program.events.length - 4));
  const rows = programRows(program.events.slice(from, from + 4), program.cards).split("</li>").filter(Boolean).map((r) => `${r}</li>`);
  const genre = CATEGORIES[mine.category] ? mine.category : "none";
  rows.splice(split - from, 0, `<li class="yours"><a class="g-${genre}" href="#start"><span class="pg-t"><b>${esc(at)}</b><small>${esc((CATEGORIES[mine.category] ?? "подія").toLowerCase())}</small></span>`
    + `<span class="pg-f"><b>${esc(displayTitle(mine.title || "Ваша подія"))}</b><span>Ваша подія</span><em>${mine.price ? `${esc(String(mine.price))} ₴` : "Безкоштовно"}</em></span></a></li>`);
  $("[data-among]").innerHTML = rows.join("");
}

async function load() {
  const city = cityOf(state.city);
  markCity(city);
  event.repaint();
  const folded = await cityIndex(city.name).catch(() => cityIndex(city.name)).catch(() => []);
  if (city.name !== state.city) return;
  $(".flight").hidden = !folded.length;
  if (!folded.length) return;
  const week = weekOf(folded), { events } = tonight(folded), strip = ringOf(week, 12);
  setCity(week, city);
  const cards = await ensureCards([...events, ...strip].map((e) => e.id)).catch(() => []);
  if (city.name !== state.city || !events.length) return;
  const row = strip.map((e) => ticket(e)).join("");
  $("[data-strip]").innerHTML = `<div>${row}${row}</div>`;
  program = { events, cards };
  among();
}
cityPicker(() => load());
load();
