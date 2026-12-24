// Сторінка події (worker eventPage): «З ким піти», «Зберегти», «Стежити» відкривають ту саму шторку, що й на /afisha, — з
// квитком події, QR на комп'ютері й «Уже є застосунок? Відкрити подію» на iPhone; збій картки — шторка без квитка. Мапа
// місця й рейка «Схоже цими днями» — теж спільні з афішею (ui.js, enliven).
import { ensureCards, cards, openInstall, enliven } from "./ui.js?v=61";
import { alive } from "./live.js?v=61";

alive();
enliven(document);

const id = location.pathname.split("/")[2].toLowerCase();
document.querySelectorAll("[data-lock]").forEach((button) => button.addEventListener("click", async () => {
  await ensureCards([id]).catch(() => []);
  openInstall(button.dataset.lock, cards.get(id) ?? null, button.dataset.name);
}));
