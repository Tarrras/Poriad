// Посилання в описі (linkify у site/js/poriad.js) — ті самі випадки, що DescriptionLinksTest у core/domain.
import assert from "node:assert/strict";
import { linkify } from "../site/js/poriad.js";
import { eventPage } from "./index.mjs";
import { base, now } from "./fixtures.mjs";

const a = (url, text = url) => `<a href="${url}" target="_blank" rel="noopener nofollow ugc">${text}</a>`;
const ig = (nick) => a(`https://instagram.com/${nick}`, `@${nick}`);

assert.equal(linkify("Разом з @catherine_ergeeva в @union_culture."), `Разом з ${ig("catherine_ergeeva")} в ${ig("union_culture")}.`, "крапка кінця речення — не частина ніка");
assert.equal(linkify("(@hey.odesa)"), `(${ig("hey.odesa")})`, "крапка всередині ніка лишається");
assert.equal(linkify("Пишіть на hello@poriad.app або тарас@ukr.net"), "Пишіть на hello@poriad.app або тарас@ukr.net", "пошта — не нік");
assert.equal(linkify(`@ сама собачка, @. і @${"a".repeat(31)}`), `@ сама собачка, @. і @${"a".repeat(31)}`);
assert.equal(
  linkify("Реєстрація (https://poriad.app/e/1?a=1&b=2). Старий сайт: Http://old.example.com/шлях»,"),
  `Реєстрація (${a("https://poriad.app/e/1?a=1&amp;b=2")}). Старий сайт: ${a("http://old.example.com/шлях", "Http://old.example.com/шлях")}»,`,
  "розділові знаки після адреси — текст, схема малими"
);
assert.equal(linkify("https://medium.com/@poriad"), a("https://medium.com/@poriad"), "нік усередині адреси — частина адреси");
assert.equal(linkify("javascript:alert(1) ftp://x.org mailto:a@b.c"), "javascript:alert(1) ftp://x.org mailto:a@b.c", "інші схеми — текст");
assert.equal(linkify("Рядок 1\nРядок 2"), "Рядок 1\nРядок 2");
assert.equal(linkify(null), "");

// XSS: текст екранується, з адреси не вийти ні лапками, ні тегом.
const xss = linkify(`<img src=x onerror=alert(1)> https://x.com/"onmouseover="alert(1) https://y.com/<script>alert(1)</script> @a'b`);
assert.ok(!/<(img|script)/.test(xss), "теги екрановано");
assert.ok(xss.includes('href="https://x.com/"') && xss.includes("&quot;onmouseover=&quot;alert(1)"), "лапка обриває адресу й лишається текстом");
assert.ok(xss.includes('href="https://y.com/"'), "< обриває адресу");
assert.ok(xss.includes(`${ig("a")}&#39;b`));

const page = eventPage({ ...base, description: "Ведуча @catherine_ergeeva.\nДеталі: https://poriad.app" }, now);
assert.ok(page.includes(`<p class="description">Ведуча ${ig("catherine_ergeeva")}.\nДеталі: ${a("https://poriad.app")}</p>`), "/e/ показує посилання");
assert.ok(eventPage(base, now).includes('<p class="description lead">Рядок 1</p><p class="description">Рядок 2</p>'));
