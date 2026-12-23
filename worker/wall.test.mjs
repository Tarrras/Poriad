// Сторінка живої стіни за посиланням (docs/walls.md). node worker/wall.test.mjs
import assert from "node:assert/strict";
import worker, { wallResponse } from "./index.mjs";
import { now, env, ctx } from "./fixtures.mjs";

const id = "5a110000-0000-4000-8000-000000000003";
const note = { id, kind: "note", text: "ЗНОВ\nПОВЗ?", detail: null, author_name: "Оля <b>", latitude: 46.48, longitude: 30.72, link_only: true,
  photo_path: `u1/${id}/photo.jpg`, map_path: `u1/${id}/wall.map`, expires_at: "2026-09-29T07:30:00.123456+00:00", left: null };
const answer = (body, status = 200) => { globalThis.fetch = async () => new Response(JSON.stringify(body), { status }); };

answer(note);
const page = await wallResponse(id, env, true, now), text = await page.text();
assert.equal(page.status, 200);
assert.match(page.headers.get("cache-control"), /^private/, "чуже посилання не осідає в спільному кеші");
assert.ok(!text.includes("ЗНОВ") && !text.includes("ПОВЗ"), "слів напису на сторінці нема: їх читають на місці");
assert.ok(!text.includes("wall.map"), "мапу стіни сторінка не показує");
assert.ok(text.includes("Оля &lt;b&gt;") && !text.includes("Оля <b>"));
assert.ok(text.includes("29 вересня, 10:30") && text.includes("20 год"), "час — київський");
assert.ok(text.includes(`href="poriad://wall/${id}"`) && text.includes(`app-argument=https://poriad.app/w/${id}`));
assert.ok(text.includes(`og:image" content="${env.SUPABASE_URL}/storage/v1/object/public/wall-files/u1/${id}/photo.jpg"`));
assert.ok(text.includes('content="noindex"') && !text.includes("play.google.com"));

const elsewhere = await (await wallResponse(id, env, false, now)).text();
assert.ok(!elsewhere.includes("poriad://") && elsewhere.includes("працюють на iPhone"), "на Android і комп'ютері кнопка застосунку мертва");

answer({ ...note, kind: "drop", detail: "Кава за стіною", author_name: "Кавʼярня", left: 7 });
const gift = await (await wallResponse(id, env, true, now)).text();
assert.ok(gift.includes("<h1>Кава за стіною</h1>") && gift.includes("<b>7</b>"));

answer({ code: "P0001", message: "WALL_GONE" }, 400);
const gone = await wallResponse(id, env, true, now);
assert.equal(gone.status, 404);
assert.ok((await gone.text()).includes("знову просто стіни"));
answer({ message: "timeout" }, 500);
assert.equal((await wallResponse(id, env, true, now)).status, 503, "збій бази — не «напису нема»");
globalThis.fetch = async () => { throw new Error("чужий id у базу не йде"); };
assert.equal((await wallResponse("x", env, true, now)).status, 404);
assert.equal((await worker.fetch(new Request(`https://poriad.app/w/${id}`, { method: "POST" }), env, ctx)).status, 405);
