// Тиждень міста для головної з кешу на краю (/api/week): node worker/week.test.mjs
import assert from "node:assert/strict";
import worker, { weekRoute } from "./index.mjs";
import { env } from "./fixtures.mjs";

const store = new Map();
globalThis.caches = { default: { match: async (r) => store.get(r.url)?.clone(), put: async (r, response) => { store.set(r.url, response); } } };
let calls = [], upstream = 200;
globalThis.fetch = async (url, init) => {
  calls.push({ url, body: JSON.parse(init.body) });
  return new Response(upstream === 200 ? JSON.stringify({ index: [["a"]], cards: [] }) : "{}", { status: upstream });
};
const pending = [];
const ctx = { waitUntil: (p) => pending.push(p) };
const ask = (city, now) => weekRoute(new Request(`https://poriad.app/api/week?city=${encodeURIComponent(city)}`), env, ctx, null, now);

assert.equal((await ask("Москва", 0)).status, 404, "місто не зі списку — без запиту в базу");
assert.equal(calls.length, 0);

const first = await ask("Київ", 1_000);
assert.equal(first.status, 200);
assert.deepEqual(await first.json(), { index: [["a"]], cards: [] });
assert.equal(calls.length, 1);
assert.equal(calls[0].url, `${env.SUPABASE_URL}/rest/v1/rpc/discover_events`, "база — з env воркера");
assert.equal(calls[0].body.p_cards, 24);
assert.ok(Math.abs(calls[0].body.p_south - (50.4501 - 0.15)) < 1e-9, "вікно міста — те саме, що в discover()");

assert.equal((await ask("Київ", 30_000)).status, 200);
assert.equal(calls.length, 1, "свіжий кеш — без запиту в базу");
assert.equal(pending.length, 0);

upstream = 500;
const stale = await ask("Київ", 120_000);
assert.equal(stale.status, 200, "старий кеш віддаємо одразу");
await Promise.all(pending);
assert.equal(calls.length, 2, "і оновлюємо у фоні");
assert.equal((await ask("Київ", 120_000)).status, 200, "збій бази при оновленні лишає старий кеш");

assert.equal((await ask("Львів", 0)).status, 502, "нема кешу й база впала — 502, сайт піде в базу напряму");

assert.equal((await worker.fetch(new Request("https://poriad.app/api/week?city=Київ", { method: "POST" }), env, ctx)).status, 405);
console.log("week ok");
