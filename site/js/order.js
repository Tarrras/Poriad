// «Замовити» (docs/orders.md): аркуш запиту на сторінці закладу чи артиста. Розмітку малює воркер (orderSheet) і кешує
// зі сторінкою, а цей скрипт перевіряє поля, входить кодом з пошти (auth.js) і надсилає `request_service`.
// Правила без DOM — експорти, перевірка — `node tools/order_test.mjs`.
import { session, sendCode, verifyCode, rpc } from "./auth.js?v=39";

/** Сьогодні за Києвом, `YYYY-MM-DD`: з цим порівнюємо бажану дату, як і сервер. */
export const kyivToday = (now = new Date()) => new Intl.DateTimeFormat("en-CA", { timeZone: "Europe/Kyiv" }).format(now);

/** Поля форми → `{ args }` для `request_service` або `{ error }` з текстом для людини. */
export function orderDraft(service, { date = "", people = "", message = "", phone = "" }, today = kyivToday()) {
  const text = String(message).trim(), tel = String(phone).trim(), count = String(people).trim();
  if (!text) return { error: "Напишіть, що хочете: привід, місце, побажання." };
  if (text.length > 1000) return { error: "Повідомлення до 1000 символів." };
  if (count && !(/^\d+$/.test(count) && +count >= 1 && +count <= 1000)) return { error: "Скільки людей — число від 1 до 1000." };
  if (date && date < today) return { error: "Ця дата вже минула." };
  if (tel && !/^[+\d\s()-]{5,32}$/.test(tel)) return { error: "Телефон — цифри, пробіли, дужки й +." };
  return { args: { p_service_id: service, p_wish_date: date || null, p_people: count ? +count : null, p_message: text, p_phone: tel || null } };
}

const ERRORS = {
  REQUEST_LIMIT: "Ви вже надіслали запит. Відповідь прийде на пошту.",
  NOT_FOUND: "Ця пропозиція вже недоступна. Оновіть сторінку.",
  REQUEST_INVALID: "Перевірте поля: щось не так із датою, кількістю чи телефоном.",
  OBJECTIONABLE_CONTENT: "У тексті є слова, які ми не пересилаємо. Перепишіть, будь ласка.",
  ACCOUNT_RESTRICTED: "Надіслати запит не вийшло.",
  otp_expired: "Код не підходить або вже застарів. Перевірте лист чи надішліть новий.",
  over_email_send_rate_limit: "Забагато листів за годину. Спробуйте трохи пізніше.",
};
/** Код помилки бази чи входу → текст; невідомий — загальний. */
export const orderError = (code) => ERRORS[code] ?? "Не вийшло надіслати. Перевірте інтернет і спробуйте ще раз.";

/** «Квіз-клуб відповість на ім'я@пошта.» */
export const sentText = (name, email) => `${name || "Організатор"} відповість на ${email || "вашу пошту"}.`;

function start(sheet) {
  const $ = (selector) => sheet.querySelector(selector);
  const forms = { order: $('[data-form="order"]'), email: $('[data-form="email"]'), code: $('[data-form="code"]') };
  let service = null, args = null, email = "";

  const step = (name) => {
    for (const section of sheet.querySelectorAll("[data-step]")) section.hidden = section.dataset.step !== name;
    sheet.querySelectorAll("[data-error]").forEach((p) => { p.textContent = ""; });
    sheet.querySelector(`[data-step="${name}"] input, [data-step="${name}"] textarea, [data-step="${name}"] .btn`)?.focus();
  };
  const fail = (form, text) => { form.querySelector("[data-error]").textContent = text; };
  // Одна дія за раз: кнопка вимкнена, поки чекаємо мережу.
  const busy = async (form, work) => {
    const button = form.querySelector('[type="submit"]');
    if (button.disabled) return;
    button.disabled = true;
    try { await work(); } catch (e) { fail(form, orderError(e?.code)); } finally { button.disabled = false; }
  };

  async function send() {
    try {
      const result = await rpc("request_service", args);
      $("[data-sent-text]").textContent = sentText(sheet.dataset.organizerName, result?.email);
      forms.order.reset();
      step("sent");
    } catch (e) {
      if (e?.code === "session_expired" || e?.code === "AUTH_REQUIRED") { step("email"); return; }
      // Помилка в самому запиті — назад до полів, навіть якщо щойно вводили код.
      if (e?.code === "REQUEST_INVALID" || e?.code === "OBJECTIONABLE_CONTENT") { step("form"); fail(forms.order, orderError(e.code)); return; }
      throw e;
    }
  }

  for (const button of document.querySelectorAll("[data-order]")) {
    button.addEventListener("click", () => {
      service = button.dataset.order;
      $("[data-head]").textContent = `Запит: ${button.dataset.orderTitle}`;
      forms.order.elements.date.min = kyivToday();
      step("form");
      sheet.showModal();
    });
  }
  sheet.querySelectorAll("[data-close]").forEach((b) => b.addEventListener("click", () => sheet.close()));

  forms.order.addEventListener("submit", (event) => {
    event.preventDefault();
    const draft = orderDraft(service, Object.fromEntries(new FormData(forms.order)));
    if (draft.error) { fail(forms.order, draft.error); return; }
    args = draft.args;
    busy(forms.order, async () => ((await session()) ? send() : step("email")));
  });
  forms.email.addEventListener("submit", (event) => {
    event.preventDefault();
    email = forms.email.elements.email.value.trim();
    busy(forms.email, async () => { await sendCode(email); $("[data-email]").textContent = email; step("code"); });
  });
  forms.code.addEventListener("submit", (event) => {
    event.preventDefault();
    busy(forms.code, async () => { await verifyCode(email, forms.code.elements.code.value); forms.code.reset(); await send(); });
  });
  $("[data-back]").addEventListener("click", () => step("email"));
}

const sheet = typeof document === "undefined" ? null : document.querySelector("[data-order-sheet]");
if (sheet) start(sheet);
