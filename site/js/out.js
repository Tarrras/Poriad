// Куди люди йдуть із сайту: стори, /app, канал міста, каса (`web_out`, docs/analytics.md). Один слухач на сторінку, бо шторки
// й картки малюються пізніше; перехід не затримуємо (keepalive у track). Каса — лише посилання з data-ticket: решта чужих адрес
// (маршрут, опис організатора) — не покупка.
import { track } from "./poriad.js?v=61";

const PAGES = [[/^\/(index\.html)?$/, "home"], [/^\/organizatoram/, "org"], [/^\/afisha\/[^/]+/, "city"], [/^\/afisha/, "afisha"], [/^\/e\//, "event"]];

/** Натиснуте посилання й адреса сторінки → параметри `web_out` або null, якщо людина лишається на сайті. */
export function outbound(href, page, ticket = false) {
  let to, at;
  try { to = new URL(href, page); at = new URL(page); } catch { return null; }
  const where = ticket ? "ticket" : to.hostname === "apps.apple.com" ? "appstore" : to.hostname === "play.google.com" ? "play"
    : to.hostname === "t.me" && to.pathname.startsWith("/poriad_") ? "telegram" : to.origin === at.origin && to.pathname === "/app" ? "app" : null;
  if (!where) return null;
  const from = PAGES.find(([path]) => path.test(at.pathname))?.[1] ?? "other";
  return { to: where, from, ...(from === "event" && { event_id: at.pathname.split("/")[2].toLowerCase() }),
    ...(ticket && { seller: to.hostname.replace(/^www\./, "").replace(/\W/g, "-") }) };
}

globalThis.document?.addEventListener("click", (click) => {
  const a = click.target.closest("a[href]"), props = a && outbound(a.href, location.href, "ticket" in a.dataset);
  if (props) track("web_out", props);
});
