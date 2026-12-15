// Живі сцени сайту (DESIGN «Живі сцени»): відлік до початку, сповіщення по колу, нахил квитка за курсором. Без
// залежностей: модуль вантажать і сторінки подій від людей, де ui.js нема.
// Без matchMedia (тести join.js у Node) — як «зменшити рух»: нічого не запускаємо.
export const still = globalThis.matchMedia?.("(prefers-reduced-motion: reduce)").matches ?? true;

/** Сцена розділу: крок за кроком, поки розділ на екрані, поза екраном стоїть. Повертає stop: після дотику сцена більше
 *  не вмикається. Зі «зменшити рух» не запускається зовсім. */
export function scene(el, step, every, first = every) {
  let timer = 0, held = still;
  const halt = () => { clearTimeout(timer); timer = 0; };
  const go = (wait) => { timer = setTimeout(() => { step(); go(every); }, wait); };
  new IntersectionObserver(([e]) => { halt(); if (e.isIntersecting && !held) go(first); }, { threshold: .35 }).observe(el);
  return () => { held = true; halt(); };
}

/** «за 42:15» в останню годину, «за 5 год 12 хв» до доби, «за 3 дні» далі (до `within`), «почалось» дві години після
 *  старту, інакше порожньо. */
export function until(startsAt, now = Date.now(), within = 864e5) {
  const d = new Date(startsAt) - now;
  if (!(d > 0)) return d > -72e5 ? "почалось" : "";
  if (d >= within) return "";
  if (d >= 864e5) { const n = Math.round(d / 864e5), k = n % 10, h = n % 100; return `за ${n} ${k === 1 && h !== 11 ? "день" : k >= 2 && k <= 4 && (h < 12 || h > 14) ? "дні" : "днів"}`; }
  const m = Math.floor(d / 6e4), s = Math.floor(d / 1e3) % 60;
  return d < 36e5 ? `за ${m}:${String(s).padStart(2, "0")}` : `за ${Math.floor(m / 60)} год ${m % 60} хв`;
}

/** Число рахується від `from` до `to` за 0,9 с (з «зменшити рух» — одразу кінцеве). */
export function roll(el, to, from = 0) {
  const text = (n) => Math.round(n).toLocaleString("uk-UA");
  el.textContent = text(still ? to : from);
  if (still || from === to) return;
  const start = performance.now();
  const tick = (now) => {
    const t = Math.min(1, (now - start) / 900);
    el.textContent = text(from + (to - from) * (1 - 2 ** (-10 * t)));
    if (t < 1) requestAnimationFrame(tick);
  };
  requestAnimationFrame(tick);
}

/** Нижнє сповіщення перелітає нагору, решта з'їжджають, як на екрані блокування. */
function cyclePush(list) {
  const rows = [...list.children], before = rows.map((li) => li.getBoundingClientRect().top);
  list.prepend(list.lastElementChild);
  rows.forEach((li, i) => {
    if (li === list.firstElementChild) li.animate([{ transform: "translateY(-32px) scale(.94)", opacity: 0 }, { transform: "none", opacity: 1 }], { duration: 650, easing: "cubic-bezier(.3,1.6,.5,1)" });
    else li.animate([{ transform: `translateY(${before[i] - li.getBoundingClientRect().top}px)` }, { transform: "none" }], { duration: 520, easing: "cubic-bezier(.2,.8,.2,1)" });
  });
}

let ticking = 0;
/** Оживляє сторінку: [data-until] рахує до початку щосекунди (нові картки підхоплює сам), [data-cycle] гортає
 *  сповіщення, крапки місць .seats займаються по черзі, [data-tilt] нахиляється за курсором. Повторний виклик безпечний. */
export function alive(root = document) {
  const paint = () => document.querySelectorAll("[data-until]").forEach((el) => {
    const text = until(el.dataset.until, Date.now(), Number(el.dataset.within) || 864e5);
    if (el.textContent !== text) el.textContent = text;
    el.hidden = !text;
    el.classList.toggle("soon", text === "почалось" || text.includes(":"));
  });
  paint();
  ticking ||= setInterval(paint, 1000);
  root.querySelectorAll("[data-cycle]:not([data-cycling])").forEach((list) => { list.dataset.cycling = ""; scene(list, () => cyclePush(list), 2800); });
  root.querySelectorAll(".seats").forEach((row) => [...row.children].forEach((dot, n) => dot.style.setProperty("--i", n)));
  if (still || !matchMedia("(pointer: fine)").matches) return;
  root.querySelectorAll("[data-tilt]:not([data-tilting])").forEach((el) => {
    el.dataset.tilting = "";
    el.addEventListener("pointermove", (event) => {
      const r = el.getBoundingClientRect();
      el.style.setProperty("--rx", `${(((event.clientY - r.top) / r.height) - .5) * -5}deg`);
      el.style.setProperty("--ry", `${(((event.clientX - r.left) / r.width) - .5) * 5}deg`);
    });
    el.addEventListener("pointerleave", () => { el.style.removeProperty("--rx"); el.style.removeProperty("--ry"); });
  });
}

// Сторінки воркера без власного скрипта (/p/, /a/): модуль сам оживляє розмітку з [data-alive].
if (globalThis.document?.querySelector("[data-alive]")) alive();
