// Перший кадр: клас js вмикає анімації появи (.reveal). Якщо скрипт сторінки за 3 с не стартував (window.poriadReady
// ставить ui.js), клас знімаємо — і сторінка показує все без анімацій. Окремим файлом: CSP сайту не пускає inline.
document.documentElement.classList.add("js");
setTimeout(function () { if (!window.poriadReady) document.documentElement.classList.remove("js"); }, 3000);

// Кадр із прокруткою (js/film.js) на головній згорнуто завжди: під першим екраном одразу програма, а кадр грає з кнопки «Як
// це працює». На «Організаторам» згортаємо лише той, який людина вже бачила. Тут, а не в модулі: висоту сторінки треба знати
// до першого кадру. «Назад» і перезавантаження лишають те, що було, інакше браузер відновив би прокрутку не туди.
(function () {
  var page = document.documentElement.dataset.page, key = "poriad.film." + page, brief = page === "home";
  if (!page) return;
  try {
    var nav = performance.getEntriesByType("navigation")[0];
    if (!nav || !/^(reload|back_forward)$/.test(nav.type)) sessionStorage.setItem(key, brief || localStorage.getItem(key) ? "1" : "");
    brief = !!sessionStorage.getItem(key);
  } catch (e) { /* приватне вікно без сховища: як для нової людини */ }
  if (brief) document.documentElement.classList.add("brief");
})();

// --vh — сота частка висоти екрана, від якої рахується все у потоці сторінки. Не svh: вбудовані браузери (Telegram) ховають
// панелі під час прокрутки і щокадру міняють висоту вікна, а з нею і svh; кадр на 8 екранів тоді кидав сторінку під пальцем.
// Тому на дотикових екранах міряємо лише на самому верху сторінки й після повороту. Тут же tall — розкадровка для вузького екрана:
// поставлений пізніше, він перескладав би перший екран на очах.
(function () {
  var wide = 0, touch = matchMedia("(pointer: coarse)");
  function measure() {
    if (scrollY > 0 && innerWidth === wide && touch.matches) return;
    wide = innerWidth;
    document.documentElement.style.setProperty("--vh", innerHeight / 100 + "px");
    document.documentElement.classList.toggle("tall", innerWidth < 760 || innerWidth / innerHeight < .8);
  }
  measure();
  addEventListener("resize", measure);
})();

// Меню шапки на вузькому екрані (details.nav-more) розкривається й без скрипта; тут лише закриваємо його: тапом повз,
// вибором пункту (якір на цій же сторінці лишив би аркуш відкритим поверх розділу) і Esc — з фокусом назад на кнопку.
document.addEventListener("click", function (e) {
  var open = document.querySelector(".nav-more[open]");
  if (open && (!open.contains(e.target) || e.target.closest(".nav-pop a"))) open.open = false;
});
document.addEventListener("keydown", function (e) {
  var open = document.querySelector(".nav-more[open]");
  if (e.key === "Escape" && open) { open.open = false; open.querySelector("summary").focus(); }
});
