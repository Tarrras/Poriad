// Куди ведуть QR-код сайту й кнопки «Завантажити» (poriad.app/app): телефон — одразу в стор, комп’ютер лишається тут, на коді й сторах.
// Мітка джерела для App Store Connect і Play Console (див. poriad.js): QR — qr, сайт і сторінка події — ?from=site, ?from=event.
var ua = navigator.userAgent, from = new URLSearchParams(location.search).get("from") || "";
var ct = /^[a-z]{1,12}$/.test(from) ? from : "qr";
var ios = /iPhone|iPad|iPod/.test(ua) || (navigator.platform === "MacIntel" && navigator.maxTouchPoints > 1);
if (ios) location.replace("https://apps.apple.com/app/apple-store/id6813543772?pt=129478154&mt=8&ct=" + ct);
// Android — у Google Play, щойно його ввімкнено в poriad.js (PLAY_LIVE). Звичайний скрипт, щоб iOS пішов у стор, не чекаючи
// модуля; import() — відносно цього файлу.
else import("./poriad.js?v=58").then(function (m) {
  if (/Android/.test(ua) && m.playUrl(ct)) return location.replace(m.playUrl(ct));
  return import("./ui.js?v=58").then(function (ui) {
    function fill() {
      ui.applyStores();
      document.querySelectorAll(".store").forEach(function (a) { a.href = a.href.replace(/(ct=|utm_campaign%3D)[a-z]+/, "$1" + ct); });
      document.querySelector("[data-qr]").outerHTML = ui.qr("");
    }
    if (document.readyState === "loading") document.addEventListener("DOMContentLoaded", fill); else fill();
  });
});
