// Рушій кадру без склейок: головна («Один вечір», js/evening.js) й «Організаторам» («Одна подія», js/hall.js). Прокрутка рухає час `s` від 0 до LONG: небо
// (js/sky.js), камера, телефон, квитки й мітки стоять у спільному 3D-просторі `.world` і переходять зі сцени в сцену без
// склейок. Пози — таблиці keys нижче: [момент, поза]; між ними інтерполяція, відсутнє поле лишається з попередньої пози.
// Дрібні події всередині сцен (натиск, сповіщення) вмикає cue() класом, рух у них — у film.css.
import { track } from "./poriad.js?v=60";
import { $, $$, calm } from "./week.js?v=60";
import { sky } from "./sky.js?v=60";

const film = $("[data-film]"), set = $("[data-set]"), world = $("[data-world]");
/** Скільки часу `s` триває весь кадр. Скільки для цього гортати, каже висота .film у film.css. */
const LONG = 11;
const page = document.documentElement.dataset.page, root = document.documentElement.classList, SEEN = `poriad.film.${page}`;
const clamp = (v, a = 0, b = 1) => Math.min(b, Math.max(a, v));
const smooth = (x) => x * x * x * (x * (x * 6 - 15) + 10);
export let tall = false; // вузький екран: інша розкадровка
let u = 1, vh = 1, goal = 0, s = 0, mx = 0, my = 0, tx = 0, ty = 0, seen = true;

/** Пози об'єкта в часі: x, y, z, rx, ry, rz, k (масштаб), o (прозорість) і будь-які свої змінні. */
const tracks = [], cues = [], frames = [];
export function pose(el, keys, paint = null) {
  let last = { x: 0, y: 0, z: 0, rx: 0, ry: 0, rz: 0, k: 1, o: 1 };
  tracks.push({ el, keys: keys.map(([at, p]) => [at, last = { ...last, ...p }]), paint });
}
export const cue = (el, from, to, cls = "on") => cues.push({ el, from, to, cls, is: null });
export const each = (fn) => frames.push(fn);
/** Слова сцен: data-beat="від,до" в розмітці. */
const beats = () => {
  let from, to;
  for (const b of $$("[data-beat]")) { [from, to] = b.dataset.beat.split(",").map(Number); cue(b, from, to); }
  for (const b of $$("[data-leap]")) cue(b, Number(b.dataset.leap) || -1, from); // у фіналі кадру вихід уже поруч
};
/** Прибрати предмети попередньої розкадровки; слова лишаються. */
export function clearFilm() { tracks.length = cues.length = frames.length = 0; beats(); }
/** Слова, небо й камера працюють одразу; предмети стають у кадр, коли готові. `again` — екран став вузьким чи широким. */
export function start(stops, again) {
  mess();
  $$("[data-beat]:not(.b-first) :is(h1, h2)").forEach(words); // перший екран стоїть одразу, без скрипта: від нього залежить LCP
  if (!cues.length) beats();
  roll(stops);
  leave();
  requestAnimationFrame(() => requestAnimationFrame(() => document.body.classList.add("lit")));
  let was = tall;
  addEventListener("resize", () => { if (tall !== was) { was = tall; again(); } });
}
export function sample(keys, at) {
  if (at <= keys[0][0]) return keys[0][1];
  for (let i = 1; i < keys.length; i++) if (at < keys[i][0]) {
    const [a, p] = keys[i - 1], [b, q] = keys[i], e = smooth((at - a) / (b - a)), out = {};
    for (const n in q) out[n] = p[n] + (q[n] - p[n]) * e;
    return out;
  }
  return keys.at(-1)[1];
}
export const css = (p) => `translate3d(${p.x.toFixed(2)}px,${p.y.toFixed(2)}px,${p.z.toFixed(2)}px) rotateX(${p.rx.toFixed(3)}deg) rotateY(${p.ry.toFixed(3)}deg) rotateZ(${p.rz.toFixed(3)}deg) scale(${p.k.toFixed(4)})`;

function apply(now, dt) {
  for (const t of tracks) {
    const p = sample(t.keys, s), off = p.o < .004;
    if (off !== t.off) { t.off = off; t.el.style.display = off ? "none" : ""; }
    if (off) continue;
    // paint вертає true, коли прозорість ставить сам: opacity на предметі з 3D-дітьми сплющує їх у площину.
    if (t.paint) { if (t.paint(p, now, s)) continue; } else t.el.style.transform = css(p);
    const o = p.o > .996 ? "" : p.o.toFixed(3);
    if (o !== t.o) { t.o = o; t.el.style.opacity = o; }
  }
  for (const c of cues) { const on = s >= c.from && s < c.to; if (on !== c.is) { c.is = on; c.el.classList.toggle(c.cls, on); } }
  for (const f of frames) f(s, now, dt);
}

function layout() {
  tall = root.contains("tall"); // js/boot.js
  vh = parseFloat(document.documentElement.style.getPropertyValue("--vh")) * 100; // не висота вікна: див. js/boot.js
  u = tall ? Math.min(innerWidth / 390, vh / 780) : Math.min(innerWidth / 1360, vh / 860);
  set.style.setProperty("--u", u.toFixed(4));
  // Низький екран (телефон із панелями браузера): слова не стискаються, тож предмети відступають нижче.
  set.style.setProperty("--low", `${tall ? (Math.max(0, 740 - vh) * .42).toFixed(0) : 0}px`);
}
// Зі «зменшити рух» камера не їде: кадр стрибає до середини тих слів, що зараз на екрані.
const stops = calm ? $$("[data-beat]").map((b) => b.dataset.beat.split(",").map(Number)).map(([a, b]) => [Math.max(0, a), (Math.max(0, a) + Math.min(b, 10.6)) / 2]) : [];
const still = (at) => stops.length ? stops.filter(([from]) => from <= at).at(-1)[1] : at;
const follow = () => { const run = film.offsetHeight - vh; goal = run > 1 ? still(clamp((scrollY - film.offsetTop) / run) * LONG) : 0; const end = film.getBoundingClientRect().bottom; seen = end > -80; below ||= end < vh / 2; document.body.classList.toggle("aloft", scrollY < film.offsetTop + Math.max(0, film.offsetHeight - vh) + 40); };

/** `stops` — палітри неба. */
function roll(stops) {
  // Те саме полотно неба світить і у фіналі сторінки: туди воно переїздить, коли фільм уже позаду.
  const canvas = $("[data-sky]"), end = $("[data-fin]");
  let closing = false;
  const paintSky = sky(canvas, stops, () => closing ? .15 : s, calm);
  new IntersectionObserver(([e]) => { closing = e.isIntersecting; (closing ? end : set).prepend(canvas); }).observe(end);
  layout(); follow(); s = goal;
  addEventListener("resize", () => { layout(); follow(); });
  addEventListener("scroll", follow, { passive: true });
  if (matchMedia("(hover: hover)").matches && !calm) addEventListener("pointermove", (e) => { tx = e.clientX / innerWidth - .5; ty = e.clientY / innerHeight - .5; }, { passive: true });
  let was = 0, odd = false;
  const tick = (now) => {
    requestAnimationFrame(tick);
    if (!seen) s = goal; // повернулись знизу: кадр уже стоїть на своєму місці, а не мчить від початку
    if ((!seen && !closing) || document.hidden) { was = now; return; }
    if (closing) { if ((odd = !odd)) paintSky(now, mx, -my); return; }
    const dt = Math.min(.05, (now - was) / 1000); was = now;
    // Прокрутка доганяє палець плавно: колесо миші дає сходинки, а камера має їхати.
    s += (goal - s) * (calm ? 1 : 1 - Math.exp(-dt * 8.5));
    if (Math.abs(goal - s) < .0004) s = goal;
    if (!leapt && s > deep && s - deep < (calm ? 3 : 1.5)) deep = s; // сцени, які перестрибнули, не рахуємо
    if (deep > 1) saw();
    mx += (tx - mx) * (1 - Math.exp(-dt * 3.2)); my += (ty - my) * (1 - Math.exp(-dt * 3.2));
    world.style.transform = `scale3d(${u},${u},${u}) rotateY(${(mx * 5).toFixed(3)}deg) rotateX(${(-my * 3.4).toFixed(3)}deg)`;
    apply(now, dt);
    if ((odd = !odd)) paintSky(now, mx, -my);
  };
  requestAnimationFrame(tick);
}

// ---- Вихід із кадру. Згорнутий кадр (клас brief ставить boot.js ще до першого кадру) — лише перший екран, а під ним одразу
// сторінка; розгортає його кнопка. На якій сцені люди йдуть — `web_film` (docs/analytics.md): найдальша сцена в ту мить,
// коли сторінку сховали чи закрили.
let deep = 0, leapt = 0, below = false, played = false, told = "";
const again = root.contains("brief");
const scene = (at) => $$("[data-beat]").filter((b) => parseFloat(b.dataset.beat) <= at).length;
let saw = () => { saw = () => {}; try { localStorage.setItem(SEEN, "1"); } catch { /* приватне вікно */ } };

function leave() {
  $("[data-leap]").addEventListener("click", (click) => {
    click.preventDefault();
    leapt = scene(s);
    saw();
    const to = $(click.currentTarget.getAttribute("href")), go = () => { to.scrollIntoView({ behavior: "instant" }); to.focus({ preventScroll: true }); follow(); s = goal; };
    if (document.startViewTransition && !calm) document.startViewTransition(go); else go();
  });
  for (const button of $$("[data-play]")) button.addEventListener("click", () => {
    played = true;
    root.remove("brief");
    try { sessionStorage.setItem(SEEN, ""); } catch { /* приватне вікно */ }
    layout();
    scrollTo({ top: film.offsetTop, behavior: "instant" }); // друга кнопка стоїть нижче кадру
    if (calm) scrollTo({ top: at(1.5), behavior: "instant" }); else play();
  });
  document.addEventListener("visibilitychange", () => {
    if (!document.hidden) return;
    const props = { from: page, scene: scene(deep), below, again, ...(played && { play: true }), ...(leapt && { skip: leapt }) }, line = JSON.stringify(props);
    if (line !== told) track("web_film", props);
    told = line;
  });
}

const at = (s) => film.offsetTop + (film.offsetHeight - vh) * s / LONG;
/** Кадр грає сам, як відео, приблизно три секунди на сцену. Дотик, коліщатко чи клавіша одразу віддають прокрутку людині. */
function play() {
  const hand = new AbortController(), end = at(10.2);
  for (const e of ["wheel", "touchstart", "pointerdown", "keydown"]) addEventListener(e, () => hand.abort(), { passive: true, signal: hand.signal });
  let y = scrollY, was = 0;
  const step = (now) => {
    if (hand.signal.aborted) return;
    if (was) y += Math.min(.05, (now - was) / 1000) * (end - at(0)) / 10.2 * .42;
    was = now;
    scrollTo({ top: Math.min(y, end), behavior: "instant" });
    if (y < end) requestAnimationFrame(step); else hand.abort();
  };
  requestAnimationFrame(step);
}

/** Слово-біль у головному заголовку стоїть криво, доки сцена не наведе лад (клас tidy на body). Читач екрана чує його цілим. */
function mess() {
  const word = $("[data-mess]");
  word.setAttribute("role", "img"); word.setAttribute("aria-label", word.textContent);
  word.innerHTML = [...word.textContent].map((c) => `<i>${c}</i>`).join("");
}

/** Слова заголовка виїжджають з-під рядка одне за одним. */
function words(el) {
  let i = 0;
  const walk = (node) => [...node.childNodes].forEach((n) => {
    if (n.nodeType === 1) return walk(n);
    if (n.nodeType !== 3 || !n.data.trim()) return;
    const box = document.createDocumentFragment();
    for (const part of n.data.split(/([ \n]+)/)) {
      if (!part.trim()) { if (part) box.append(" "); continue; }
      const w = document.createElement("span"), inner = document.createElement("span");
      w.className = "w"; inner.textContent = part; inner.style.setProperty("--i", i++); w.append(inner); box.append(w);
    }
    n.replaceWith(box);
  });
  walk(el);
}
