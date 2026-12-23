// Сцени «Організаторам» (docs/design-live.md, «Одна подія»), рушій — js/film.js. Подія, яку людина описує в полі, стоїть посеред
// кола місць і проходить увесь свій шлях: посилання в чаті, запис, повне коло, черга, лист про зміну, мапа міста, наступні дати.
// Гості вигадані, і підпис про це стоїть у кадрі. Мапа й мітки на ній — справжня афіша міста.
import { CATEGORIES, displayTitle, plural } from "./poriad.js?v=53";
import { icon } from "./ui.js?v=53";
import { $, $$, calm } from "./week.js?v=53";
import { start, pose, cue, each, clearFilm, css, tall } from "./film.js?v=53";
import { el, shell, lerp, clamp, ringPose, stacks, pin, card } from "./evening.js?v=53";

// ---- Небо: доба подій — світанок, день, вечір зустрічі, ніч над містом і знову світанок. [момент, зеніт, верх, обрій, світло]
const SKY = [
  [0, "1B2350", "54407F", "CC6C70", "FFC48C"], [1.5, "17335E", "2C5C80", "5B8C9A", "F0C490"], [2.8, "183A66", "2F6284", "6A9298", "F4CB92"],
  [3.9, "20265A", "5C3F7A", "C8685F", "FFB765"], [5.2, "1B1840", "47306C", "A84E6E", "EE8A5C"], [6.4, "12132F", "2A2558", "6B3F70", "C46A5C"],
  [7.4, "0A0A1C", "14132F", "2A2148", "5A3B5C"], [8.7, "0F1533", "28305F", "6A4E82", "D98A86"], [10, "1B2350", "54407F", "CC6C70", "FFC48C"],
];
const NAMES = "Оля Макс Ірина Дмитро Аня Тимур Лєна Вова Соня Юля Ігор Катя Назар Віка Олег Марта Данило Ліза Антон Зоя Роман Інна Артем Рита Павло Ніна Степан Єва Богдан Ада Влад Тая Марко Настя Юра Поліна Гліб Леся Захар Мія".split(" ");
const HUES = ["art", "music", "comedy", "social", "sport", "games", "kids", "tours", "food", "outdoors", "conference"];
const world = $("[data-world]"), slab = $("[data-slab]");
// Перший кадр: розсип повідомлень довкола події, далі кожне сідає в коло гостем, а криві літери «хаосу» стають у рядок.
// Грає раз за відвідини, від першого показаного кадру; перебудова сцени (інша місткість) його не починає знову.
const SAY = ["Я буду!", "Можна +1?", "О котрій?", "Є ще місця?", "Запишіть мене", "А де це?", "Скільки коштує?", "Я теж іду"];
const MESS = [[[-196, -300, -7], [214, -346, 6], [-238, -150, 5], [236, -196, -8], [222, -40, 7], [-214, 8, -6], [20, -196, -5], [-30, -14, 6]],
  [[-112, -196, -7], [112, -204, 6], [-128, -128, 5], [122, -126, -8], [112, -44, 7], [-120, -52, -6], [10, -150, -5], [-6, 6, 6]]];
const HOLD = 1.7, GAP = .24, FLY = .75;
let since = 0;

let cap = 10, first = null, city = null, map = null, hall = null, dates = null, plane = null;
/** Місць у колі стільки, скільки в події, але не більше сорока: далі облич уже не видно, лишається число. */
export const seatsOf = (capacity) => Math.min(NAMES.length, Math.max(4, Math.round(Number(capacity) || 10)));
/** До шістнадцяти місць — одне коло, більше — два. [кут, частка радіуса] */
export function seatAt(i, n) {
  const rows = n > 16 ? [Math.round(n * .36), n - Math.round(n * .36)] : [n], r = i < rows[0] ? 0 : 1;
  return [((r ? i - rows[0] : i) + r * .5) / rows[r] * Math.PI * 2, rows.length > 1 ? [.66, 1.08][r] : 1];
}
/** Гості сідають не підряд: крок, взаємно простий із числом місць, обходить усі по разу. */
export function filling(n) {
  const gcd = (a, b) => (b ? gcd(b, a % b) : a);
  let step = Math.max(1, Math.round(n * .38));
  while (gcd(step, n) !== 1) step++;
  return Array.from({ length: n }, (_, i) => i * step % n);
}
const token = (name, hue, cls = "") => `<div class="gu ${cls}"><b class="g-${hue}"><i>${name[0]}</i><small>${name}</small></b><u class="g-${hue}"></u></div>`;

// ---- Афішка події: те саме, що на сторінці гостя, дрібніше. Текст ставить dress().
const mini = `<div class="mp g-games" data-my-g><p><b data-my="kind">Ігри</b><small data-my="day"></small></p><strong data-my="title">Мафія</strong><em data-my="time">19:00</em></div>`;
const chat = `<div class="sc sc-chat"><p class="ct-top"><i class="g-games" data-my-g data-my="letter">М</i><span><b>Чат ваших людей</b><small>приклад</small></span></p><div class="ct-in">
  <p class="bb in">коли наступного разу?</p><p class="bb me">Записуйтесь тут</p>
  <div class="bb me lk">${mini}<p><b data-my="title">Мафія</b><small>poriad.app/e/…</small></p><i class="dot"></i></div>
  <p class="bb in then">записалась!</p><p class="bb in then">я теж іду</p></div></div>`;
const page = `<div class="sc sc-page"><p class="pg-u">${icon("lock")}poriad.app/e/…</p>${mini}<dl><div><dt>Коли</dt><dd data-my="when"></dd></div><div><dt>Де</dt><dd data-my="where"></dd></div></dl>
  <div class="pg-go"><p><b data-my="price">Безкоштовно</b><small data-my="seats">10 місць</small></p><b class="ido"><span>Йду</span><span>${icon("check")}Ви йдете</span><i class="dot"></i></b></div></div>`;
const story = `<div class="sc sc-story"><p class="so-b"><i></i><i></i><i></i></p>${mini}<p class="so-l">${icon("link")}Записатись</p></div>`;
const bio = `<div class="sc sc-bio"><p class="bi-h"><i class="g-games" data-my-g data-my="letter">М</i></p><p class="bi-n">Ваша сторінка</p><p class="bi-t">Збираємось щотижня. Запис на найближчу:</p><p class="bi-l">${icon("link")}poriad.app/e/…</p>
  <div class="bi-g">${["g-art:art", "g-music:music", "g-comedy:comedy", "g-sport:sport", "g-social:people", "g-games:games", "g-kids:chat", "g-food:food", "g-tours:tours"].map((t) => { const [g, i] = t.split(":"); return `<i class="${g}">${icon(i)}</i>`; }).join("")}</div></div>`;

// ---- Що ще вміє кабінет: малюнки до карток останнього кільця (li[data-can])
export const ART = {
  approve: `<div class="f-inv"><i class="g-art">О</i><b>Записати?</b><i class="g-sport">${icon("check")}</i></div>`,
  address: `<div class="f-addr"><i></i>${icon("lock")}</div>`,
  plus: `<div class="f-zero">+1</div>`,
  min: `<div class="f-push"><b>Зібралось 6 з 8</b><span>рішення о 18:00</span></div>`,
  sources: `<div class="f-src"><p><b>Instagram</b><i></i></p><p><b>Telegram</b><i></i></p><p><b>Threads</b><i></i></p></div>`,
  page: `<div class="f-page"><i></i><b>Ваш заклад</b><u class="g-music"></u><u class="g-comedy"></u><u class="g-art"></u></div>`,
  tickets: `<div class="f-bell">${icon("ticket")}<b>Квитки</b>${icon("external")}</div>`,
  repeat: `<div class="f-deck"><i class="g-comedy"></i><i class="g-music"></i><i><b>Ще раз</b></i></div>`,
  story: `<div class="f-story"><i>${icon("games")}</i><b>19:00</b></div>`,
  paste: `<div class="f-paste"><i></i><i></i><i></i><b>Подія готова</b></div>`,
  talk: `<div class="f-chat"><b>Є ще місця?</b><b>Є, два</b></div>`,
  weekly: `<div class="f-push"><b>Ваш тиждень</b><span>щопонеділка в пошті</span></div>`,
};

// ---- Подія людини на всіх предметах
const long = (date, o) => new Intl.DateTimeFormat("uk-UA", { timeZone: "UTC", ...o }).format(new Date(`${date}T12:00:00Z`));
const friday = () => { const d = new Date(), to = new Date(Date.UTC(d.getFullYear(), d.getMonth(), d.getDate() + ((12 - d.getDay()) % 7 || 7))); return to.toISOString().slice(0, 10); };
export const later = (time) => { const [h, m] = time.split(":").map(Number), t = (h * 60 + m + 30) % 1440; return `${String(Math.floor(t / 60)).padStart(2, "0")}:${String(t % 60).padStart(2, "0")}`; };
/** Скільки гостей на датах наперед: найближча повна, далі дедалі менше. */
export const ahead = (n) => [1, .9, .7, .6, .4, .3, .3, .2, .1, .1, 0, 0].map((x) => Math.round(x * n));
const of = (n) => (n % 10 === 1 && n % 100 !== 11 ? "місця" : "місць");

export function dress(e, where) {
  const title = displayTitle(e.title || "Ваша подія"), genre = CATEGORIES[e.category] ? e.category : "none", date = e.date || friday(), time = e.time || "19:00";
  const seats = Number(e.capacity) || 10;
  const text = { title, time, kind: CATEGORIES[genre] ?? "Подія", letter: title.replace(/[^\p{L}\p{N}]/gu, "").slice(0, 1).toUpperCase() || "П", day: long(date, { weekday: "long" }),
    when: `${long(date, { day: "numeric", month: "long" })}, ${time}`, where: [e.city || where, e.address].filter(Boolean).join(", "), price: e.price ? `${e.price} ₴` : "Безкоштовно", seats: plural(seats, ["місце", "місця", "місць"]), later: later(time) };
  if (seats !== cap || !hall) { cap = seats; build(); }
  if (date !== first) { first = date; dates.forEach((d, i) => { const at = new Date(Date.parse(`${date}T12:00:00Z`) + i * 6048e5).toISOString().slice(0, 10); d.querySelector("[data-d]").textContent = long(at, { day: "numeric", month: "long" }); }); }
  for (const n of $$("[data-my]")) if (n.textContent !== text[n.dataset.my]) n.textContent = text[n.dataset.my];
  for (const n of $$("[data-my-g]")) n.className = n.className.replace(/g-\w+/, `g-${genre}`);
  for (const n of $$(".mp strong")) { n.classList.toggle("mid", title.length > 14 || /\S{9}/.test(title)); n.classList.toggle("long", title.length > 34 || /\S{14}/.test(title)); }
}

export function startHall() {
  const word = $("[data-mess]"), title = word.closest("h1");
  title.setAttribute("aria-label", title.textContent.replace(/\s+/g, " ").trim()); // читач екрана не має вимовляти слово по літерах
  word.innerHTML = [...word.textContent].map((c) => `<i>${c}</i>`).join("");
  start(SKY, build);
}
/** Афіша міста готова: під подією лягає його мапа. */
export function setCity(week, to) { city = to; map = week; build(); }

function build() {
  clearFilm();
  const n = seatsOf(cap), order = filling(n), T = tall;
  world.querySelectorAll(":scope > :not([data-slab])").forEach((x) => x.remove());
  const group = (cls, html) => el(`<div class="orbit ${cls}" aria-hidden="true">${html}</div>`);
  hall = group("hall", `<i class="floor"></i>${order.map(() => '<i class="hole"></i>').join("")}${order.map((_, i) => token(NAMES[i], HUES[i % HUES.length])).join("")}${token("Софія", "comedy")}${token("Денис", "kids")}${SAY.map((t) => `<p class="say">${t}</p>`).join("")}`);
  const post = group("post", order.map(() => `<i class="ml"><svg viewBox="0 0 64 44"><path d="M3 5l29 21L61 5"/></svg></i>`).join(""));
  const ph = shell(chat + page), so = shell(story), bi = shell(bio);
  ph.classList.add("s-chat"); so.classList.add("s-story"); bi.classList.add("s-bio");
  const note = el(`<div class="push" aria-hidden="true"><p><img src="/icon.png" alt=""><span><b>Ви в списку</b><small><span data-my="title"></span>, <span data-my="time"></span></small></span><em>лист</em></p></div>`);
  const free = el(`<div class="push" aria-hidden="true"><p><img src="/icon.png" alt=""><span><b>Місце звільнилося</b><small>Софіє, ви в списку</small></span><em>лист</em></p></div>`);
  const run = group("dates", ahead(cap).map((k) => `<div class="dt"><p class="g-games" data-my-g><small data-d></small><b data-my="time"></b></p><span><b>${k} з ${cap}</b><i>${"<u></u>".repeat(10)}</i></span></div>`).join(""));
  const all = group("able", $$("[data-can]").map((li) => card(li, ART[li.dataset.can])).join(""));
  const mark = el(`<div class="mark" aria-hidden="true"><i class="halo"></i><div class="tk"><span class="tk-f g-games" data-my-g><span class="tk-face"><i>Ваша подія</i><b data-my="title"></b><small data-my="where"></small></span><span class="tk-stub"><b data-my="later"></b><small data-my="day"></small></span></span></div></div>`);
  plane = map ? el(`<div class="land" aria-hidden="true"><i class="land-m"></i>${stacks(map, city, T ? 150 : 74).filter((p) => Math.hypot(p.x - 1100, p.y - 1100) > 90).map(pin("")).join("")}</div>`) : null;
  if (plane) {
    plane.querySelector(".land-m").style.setProperty("background-image", `url(/img/night/${city.slug}.webp)`);
    plane.querySelectorAll(".pn").forEach((p) => {
      p.style.setProperty("left", `${p.dataset.x}px`); p.style.setProperty("top", `${p.dataset.y}px`);
      p.style.setProperty("--d", `${(Math.hypot(p.dataset.x - 1100, p.dataset.y - 1100) / 1500).toFixed(2)}s`);
    });
    world.prepend(plane);
  }
  world.append(hall, post, bi, so, ph, note, free, mark, run, all);
  dates = [...run.children]; first = null;
  dates.forEach((d, i) => { const k = Math.round(ahead(cap)[i] / cap * 10); d.querySelectorAll("u").forEach((u, j) => u.classList.toggle("in", j < k)); });
  $$("[data-cap]").forEach((x) => { x.textContent = cap; }); $("[data-cap-of]").textContent = of(cap);
  scenes({ n, order, post, ph, so, bi, note, free, run, all, mark });
  again?.();
}
let again = null;
/** Після перебудови кадру предмети знову треба вдягнути в подію. */
export const onBuild = (fn) => { again = fn; };

function scenes({ n, order, post, ph, so, bi, note, free, run, all, mark }) {
  const T = tall, d = (a, b) => T ? b : a;
  // На низькому телефоні поле займає більше кадру, тож коло з афішею стоїть нижче.
  const low = T && innerHeight < 700 ? 44 : 0;

  // Афіша події: у першому кадрі стоїть у колі, далі ховається в посилання, вертається в коло, лягає міткою на мапу.
  pose(slab, [
    [0, { x: d(326, 0), y: d(-40, 236 + low), z: 0, ry: d(-16, -10), k: d(.92, .5) }],
    [.5, { ry: d(-4, 0), y: d(-66, 206) }],
    [1.12, { x: d(330, 0), y: d(70, 230), z: 60, ry: 0, k: .16 }], [1.18, { o: 0 }],
    [3.4, { x: d(-290, 0), y: d(-60, 130), z: 60, ry: 0, k: d(.66, .44), o: 0 }], [3.46, { o: 1 }],
    [3.95, { x: d(310, 0), y: d(-18, 84), z: 0, ry: -360, k: d(.64, .5) }],
    [4.78, { ry: -350 }],
    [5.08, { x: d(-384, -56), y: d(-6, 116), k: d(.58, .4), ry: -368 }],
    [5.86, { ry: -354 }],
    [6.1, { x: d(310, 0), y: d(-30, 90), k: d(.62, .48), ry: -360 }],
    [6.42, { ry: -720 }],
    [6.86, { ry: -714 }],
    [7.24, { x: d(300, 0), y: d(40, 150), k: .05, ry: -720 }], [7.27, { o: 0 }],
    [9.42, { x: 0, y: d(100, 150), z: d(-120, -100), k: .1, o: 0, ry: -900 }], [9.48, { o: 1 }],
    [9.95, { k: d(.62, .46), ry: -1080 }],
  ], (p, now) => { slab.style.transform = css(calm ? p : { ...p, y: p.y + Math.sin(now / 1400) * 5 * p.k, ry: p.ry + Math.sin(now / 2300) * 3 }); });
  cue(slab, 3.6, 8, "busy"); cue(slab, 6.26, 8, "moved"); cue(slab, 9.4, 99, "last");

  // ---- Коло місць. Порожнє місце лишається на підлозі, гість прилітає й сідає на нього.
  const holes = [...hall.querySelectorAll(".hole")], guests = [...hall.querySelectorAll(".gu")], next = guests.splice(n), floor = hall.querySelector(".floor"), says = [...hall.querySelectorAll(".say")];
  const size = n > 28 ? .62 : n > 16 ? .74 : n > 11 ? .88 : 1, filled = $("[data-filled]"), live = slab.querySelector("[data-live]");
  const FROM = 3.7, SPAN = .82, landed = (i) => FROM + i / n * SPAN;
  const turn = (s) => s * .55 - 1.1;
  // Хто піде: той, хто в цю мить сидить спереду праворуч, щоб це було видно.
  const near = (i) => { const w = seatAt(order[i], n)[0] + turn(5.4) - .7; return Math.cos(w) + (seatAt(order[i], n)[1] > .8 ? .2 : 0); };
  const quits = order.map((_, i) => i).reduce((a, b) => near(b) > near(a) ? b : a);
  let shown = -1;
  const put = (node, x, y, z, ry, k, o) => {
    const off = o < .01;
    if (node.off !== off) { node.off = off; node.style.display = off ? "none" : ""; }
    if (off) return;
    node.style.transform = `translate3d(${x.toFixed(1)}px,${y.toFixed(1)}px,${z.toFixed(1)}px) rotateY(${ry.toFixed(1)}deg) scale(${k.toFixed(3)})`;
    if (node.o !== o) { node.o = o; node.style.setProperty("--o", o.toFixed(2)); }
  };
  const ease = (x) => x * x * (3 - 2 * x), hop = (s, from, len) => clamp((s - from) / len);
  pose(hall, [
    [0, { x: d(326, 0), y: d(204, 344 + low), z: 0, R: d(296, 158), t: .25, k: d(.92, .62) }],
    [.4, { R: d(296, 158) }],
    [.95, { R: d(620, 330), y: d(330, 420), o: 0 }],
    [3.3, { x: d(310, 0), y: d(160, 226), R: d(520, 260), t: .3, k: d(1, .66), o: 0 }],
    [3.75, { R: d(300, 150), o: 1 }],
    [4.78, { R: d(306, 154) }],
    [5.08, { x: d(-384, -56), y: d(150, 226), R: d(226, 116), k: d(.86, .54) }],
    [5.86, {}],
    [6.1, { x: d(310, 0), y: d(140, 222), R: d(306, 152), t: .4, k: d(.96, .64) }],
    [6.86, {}],
    [7.24, { x: d(300, 0), y: d(60, 160), R: 6, k: .1 }], [7.27, { o: 0 }],
  ], (p, now, s) => {
    const a = turn(s) + (calm ? 0 : Math.sin(now / 5200) * .22 * clamp(1 - s * 2)), kk = p.k * size;
    const spot = (i) => { const [w, q] = seatAt(i, n), x = Math.sin(w + a), z = Math.cos(w + a); return [p.x + x * p.R * q, p.y + z * p.R * q * p.t, z * p.R * q, x * 20]; };
    floor.style.transform = `translate3d(${p.x.toFixed(1)}px,${(p.y + 6).toFixed(1)}px,0) rotateX(${(90 - Math.atan(p.t) * 180 / Math.PI).toFixed(1)}deg) scale(${(p.R / 300 * (n > 16 ? 1.3 : 1.2)).toFixed(3)})`;
    floor.style.opacity = p.o.toFixed(2);
    if (s < .9 && !since) since = now;
    const t = calm ? 99 : since ? (now - since) / 1000 : 0, fly = (i) => (t - HOLD - i * GAP) / FLY;
    if (t > HOLD + 1) document.body.classList.add("tidy");
    says.forEach((b, i) => {
      const f = clamp(fly(i)), e = ease(f), [mx, my, rz] = MESS[T ? 1 : 0][i], [x, y, z] = spot(order[i % n]);
      const o = s < 1 ? clamp((t - .3 - i * .08) * 5) * (1 - clamp((f - .72) / .28)) * p.o : 0, off = o < .01;
      if (b.off !== off) { b.off = off; b.style.display = off ? "none" : ""; }
      if (off) return;
      b.style.transform = `translate3d(${lerp(p.x + mx, x, e).toFixed(1)}px,${(lerp(p.y + my + Math.sin(now / 800 + i * 2) * 7, y - 50 * kk, e) - Math.sin(f * Math.PI) * 50).toFixed(1)}px,${lerp(90 + i * 8, z + 8, e).toFixed(1)}px) translate(-50%,-50%) rotateZ(${lerp(rz, 0, e).toFixed(2)}deg) scale(${lerp(d(1, .66), .45 * kk, e).toFixed(3)})`;
      b.style.opacity = o.toFixed(2);
    });
    let sat = 0;
    order.forEach((seat, i) => {
      const [x, y, z, ry] = spot(seat);
      const up = s < 3 && i < SAY.length ? ease(clamp((fly(i) - .7) / .45)) : 0;
      put(holes[i], x, y, z, ry, kk, p.o * (1 - up));
      const f = hop(s, landed(i), .2), e = ease(f), gone = i === quits ? ease(hop(s, 5.3, .16)) : 0;
      if (f > .9 && !gone) sat++;
      if (s < 3) return put(guests[i], x, y, z, ry, kk * lerp(.4, 1, up), up * p.o);
      if (!f) return put(guests[i], 0, 0, 0, 0, 1, 0);
      const from = i ? [p.x + (x - p.x) * 2.5, p.y - d(520, 420) - i % 3 * 70, z * 1.5 + 240] : [d(-290, 0), d(150, 200), 80];
      put(guests[i], lerp(from[0], x, e) + gone * 40, lerp(from[1], y, e) - Math.sin(f * Math.PI) * 90 - gone * 260, lerp(from[2], z, e) + gone * 80, lerp(ry - 400, ry, e) + gone * 160, kk * lerp(.7, 1, e), Math.min(1, f * 5) * p.o * (1 - gone));
    });
    // Черга стоїть праворуч від кола й тягнеться вглиб. Перший переходить на вільне місце, другий підступає.
    const [qx, qy, qz, qr] = spot(order[quits]), step = d(50, 34);
    next.forEach((g, j) => {
      const come = ease(hop(s, 4.92 + j * .07, .2)), go = j ? 0 : ease(hop(s, 5.46, .2)), up = j ? ease(hop(s, 5.6, .14)) : 0;
      const x0 = p.x + p.R + d(96, 58) + (j - up) * step + (1 - come) * 420, y0 = p.y - (j - up) * d(34, 22), z0 = 20 - (j - up) * 110;
      if (go > .9) sat++;
      put(g, lerp(x0, qx, go), lerp(y0, qy, go) - Math.sin(go * Math.PI) * 130, lerp(z0, qz, go), lerp(-8, qr, go), kk, Math.min(1, come * 3) * p.o * (j ? 1 - clamp((s - 6) * 6) : 1));
    });
    if (sat !== shown) { shown = sat; const now2 = Math.round(sat / n * cap); if (filled) filled.textContent = now2; live.textContent = `${now2} з ${cap}`; }
    // Листи: з афіші до кожного.
    [...post.children].forEach((m, i) => {
      const f = hop(s, 6.34 + i / n * .22, .22), e = ease(f), [x, y, z] = spot(order[i]);
      put(m, lerp(p.x, x, e), lerp(p.y - 150, y - 104 * kk, e) - Math.sin(f * Math.PI) * 150, lerp(20, z + 6, e), 0, kk * lerp(.4, 1, e), Math.min(1, f * 6) * p.o);
    });
    return true;
  });

  each((s) => { const off = s < 6.3 || s > 7.2; if (off !== post.hidden) post.hidden = off; });

  // ---- Телефон гостя й дві сторінки, де стоїть те саме посилання.
  pose(ph, [
    [.45, { x: d(330, 0), y: 820, z: 0, rx: 24, k: d(.84, .66), o: 0 }], [.5, { o: 1 }],
    [1.16, { y: d(24, 150), rx: 0, ry: d(-3, 0) }], [1.95, { y: d(16, 144), ry: d(3, 0) }],
    [2.36, { x: d(-290, 0), y: d(24, 128), ry: d(17, 0), k: d(.92, .66) }], [3.35, { y: d(16, 124), ry: d(9, 0) }],
    [3.8, { x: d(-860, -420), z: -260, ry: 62 }], [3.84, { o: 0 }],
  ]);
  const side = (node, dir) => pose(node, [
    [.55, { x: d(330, 0), y: 860, z: -140, ry: 0, k: d(.76, .55), o: 0 }], [.6, { o: 1 }],
    [1.3, { x: d(330, 0) + dir * d(214, 116), y: d(34, 156), ry: dir * -26, rz: dir * 2 }], [1.95, { ry: dir * -20, y: d(26, 150) }],
    [2.4, { x: d(330, 0) + dir * d(420, 300), y: d(860, 760), ry: dir * -60 }], [2.45, { o: 0 }],
  ]);
  side(so, 1); side(bi, -1);
  cue(ph, 0, 2.26, "s-chat"); cue(ph, 2.26, 99, "s-page"); cue(ph, 1.2, 99, "said"); cue(ph, 1.55, 99, "heard"); cue(ph, 2.12, 99, "tap-link"); cue(ph, 2.72, 99, "tap-go"); cue(ph, 2.82, 99, "going");
  pose(note, [[2.9, { x: d(-262, 0), y: d(284, 330), z: 110, ry: d(14, 0), k: d(1, .84) }], [3.4, { y: d(262, 320), z: 150, ry: d(8, 0) }]]);
  cue(note, 2.98, 3.4);
  pose(free, [[5.6, { x: d(-370, 0), y: d(-122, 44), z: 60, ry: d(8, 0), k: d(1, .8) }], [5.95, { y: d(-138, 36), z: 90 }]]);
  cue(free, 5.64, 5.94);

  // ---- Подія на мапі міста, серед справжніх.
  if (plane) {
    pose(plane, [
      [6.8, { x: d(300, 0), y: d(60, 160), z: -500, rx: 60, rz: -30, k: d(.8, .5), o: 0 }],
      [7.3, { z: 0, rx: 56, rz: -16, k: d(1.12, .72), o: 1 }],
      [8.1, { rx: 50, rz: 8, k: d(1.5, .95) }],
      [8.45, { k: d(2.1, 1.4), o: 0 }],
    ], (p) => {
      plane.style.transform = css(p);
      plane.style.setProperty("--rx", `${-p.rx.toFixed(2)}deg`); plane.style.setProperty("--rz", `${-p.rz.toFixed(2)}deg`); plane.style.setProperty("--k", (d(1, .82) / p.k).toFixed(3));
      plane.style.setProperty("--a", p.o.toFixed(3));
      return true;
    });
    cue(plane, 7.2, 9, "up");
  }
  pose(mark, [[7.12, { x: d(300, 0), y: d(60, 160), z: 40, k: .1, o: 0 }], [7.16, { o: 1 }], [7.42, { k: d(.74, .6) }], [8.12, { k: d(.86, .68) }], [8.4, { z: 260, k: d(1.3, 1) }], [8.44, { o: 0 }]]);
  cue(mark, 7.3, 8.2, "late");

  // ---- Наступні дати: камера їде вздовж тижнів.
  run.hidden = true;
  each((s) => {
    const off = s < 8.2 || s > 9.62;
    if (off !== run.hidden) run.hidden = off;
    if (off) return;
    // Приїздять і виїздять рухом, а не прозорістю: крізь напівпрозорі картки видно сусідні.
    const go = lerp(-1.4, 4.4, clamp((s - 8.24) / 1.2)), away = (1 - ease(clamp((s - 8.22) / .3))) * 900 + clamp((s - 9.34) / .26) ** 2 * 1100;
    dates.forEach((c, i) => {
      const t = i - go, back = t < 0;
      put(c, away + d(214, -56) + t * (back ? d(90, 40) : d(128, 62)), d(84, 210) - t * (back ? d(700, 560) : d(84, 46)), 60 - t * (back ? 160 : 190), -18 + (back ? t * 16 : 0), d(1, .7), back && t < -1.05 ? 0 : clamp(9 - t));
    });
  });

  // ---- Кільце можливостей кабінету.
  const cards = [...all.children], m = cards.length, R = d(660, 330);
  all.hidden = true;
  each((s, now) => {
    const off = s < 9.4;
    if (off !== all.hidden) all.hidden = off;
    if (off) return;
    const open = clamp((s - 9.45) / .75), e = 1 - (1 - open) ** 3, a = (calm ? 0 : now * .00005) - (s - 9.5) * 2.2 + (1 - e) * 2;
    cards.forEach((c, i) => {
      const p = ringPose(i, m, a, R * lerp(.12, 1, e), .1);
      c.style.transform = `translate3d(${p.x.toFixed(1)}px,${(p.y + d(48, 130)).toFixed(1)}px,${p.z.toFixed(1)}px) rotateY(${p.ry.toFixed(2)}deg) scale(${(lerp(.2, d(.57, .5), e)).toFixed(3)})`;
      c.style.opacity = Math.min(1, e * 3).toFixed(2); c.style.setProperty("--dim", (p.deep * .7).toFixed(3));
    });
  });
}
