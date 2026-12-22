// Кабінет організатора: node worker/kabinet.test.mjs
import assert from "node:assert/strict";
import worker from "./index.mjs";
import { clientKey } from "./kabinet.mjs";
import { env, ctx } from "./fixtures.mjs";
import { readFileSync } from "node:fs";

const directive = (response, name) => response.headers.get("content-security-policy").split("; ").find((d) => d.startsWith(`${name} `));

// Сторінка — з Pages тим самим запитом, але зі своєю політикою й без індексації.
let asked = [];
globalThis.fetch = async (request) => { asked.push(request); return new Response("<!doctype html>", { headers: { "content-type": "text/html; charset=utf-8" } }); };
for (const path of ["/kabinet", "/kabinet.html"]) {
  asked = [];
  const page = await worker.fetch(new Request(`https://poriad.app${path}`), env, ctx);
  assert.equal(await page.text(), "<!doctype html>");
  assert.equal(asked.length, 1, path);
  assert.equal(page.headers.get("x-robots-tag"), "noindex, nofollow");
  assert.equal(directive(page, "img-src"), "img-src 'self' data: blob: https://db.invalid/storage/v1/object/public/", "картинки — свої й зі сховища, не будь-який https");
  assert.equal(directive(page, "media-src"), "media-src https://db.invalid/storage/v1/object/public/ blob:", "відео зі сховища й перевірка вибраного");
  assert.equal(directive(page, "connect-src"), "connect-src 'self' https://cloudflareinsights.com https://tiles.openfreemap.org https://photon.komoot.io https://db.invalid");
  assert.equal(directive(page, "worker-src"), "worker-src blob:", "мапа");
  assert.equal(directive(page, "script-src"), "script-src 'self' https://static.cloudflareinsights.com");
  assert.ok(!page.headers.get("content-security-policy").includes("unsafe"));
  assert.equal(page.headers.get("x-frame-options"), "DENY");
}
assert.equal((await worker.fetch(new Request("https://poriad.app/kabinet", { method: "POST" }), env, ctx)).status, 405);

// meta-CSP у kabinet.html — друга лінія без воркера: та сама політика, що заголовок prod, плюс dev-проєкт (сайт на
// localhost ходить у dev, а meta й заголовок діють разом), без frame-ancestors (у meta не діє).
const [prod, dev] = [...readFileSync(new URL("./wrangler.toml", import.meta.url), "utf8").matchAll(/SUPABASE_URL = "([^"]+)"/g)].map((m) => m[1]);
const prodPage = await worker.fetch(new Request("https://poriad.app/kabinet"), { ...env, SUPABASE_URL: prod }, ctx);
const expected = prodPage.headers.get("content-security-policy").split("; ").filter((d) => !d.startsWith("frame-ancestors"))
  .map((d) => d.split(" ").flatMap((t) => t.startsWith(prod) ? [t, t.replace(prod, dev)] : [t]).join(" ")).join("; ");
const kabinetHtml = readFileSync(new URL("../site/kabinet.html", import.meta.url), "utf8");
const metaCsp = kabinetHtml.match(/<meta http-equiv="Content-Security-Policy" content="([^"]+)">/)?.[1];
assert.equal(metaCsp, expected, "meta-CSP розійшлася з CSP.kabinet — оновіть kabinet.html");
assert.ok(kabinetHtml.indexOf("Content-Security-Policy") < kabinetHtml.indexOf("<link"), "meta — до стилів і скриптів, інакше їх вона не охопить");
const afisha = await worker.fetch(new Request("https://poriad.app/afisha.html"), env, ctx);
assert.equal(afisha.headers.get("x-robots-tag"), null, "решта сайту індексується як була");

// Ключ на людину: IPv6 — мережа /64 у повній формі, хоч як записано адресу.
assert.equal(clientKey("203.0.113.7"), "203.0.113.7");
assert.equal(clientKey("2001:db8:abcd:12:1:2:3:4"), "2001:db8:abcd:12::/64");
assert.equal(clientKey("2001:0db8:abcd:0012:ffff::1"), "2001:db8:abcd:12::/64", "та сама /64 з іншою адресою й нулями");
assert.equal(clientKey("2001:db8::1"), "2001:db8:0:0::/64", "стиснення :: — нулі");
assert.equal(clientKey("::1"), "0:0:0:0::/64");
assert.equal(clientKey("::ffff:203.0.113.7"), "::ffff:203.0.113.7", "IPv4 у формі IPv6 — як є");
assert.equal(clientKey(null), "local");

console.log("kabinet ok");
