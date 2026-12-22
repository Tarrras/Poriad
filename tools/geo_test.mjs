// Адреси кабінету (site/js/geo.js): node tools/geo_test.mjs
import assert from "node:assert/strict";
import { addressAt, findAddress, places } from "../site/js/geo.js";

const feature = (props, lon = 30.52, lat = 50.45) => ({ properties: { countrycode: "UA", ...props }, geometry: { coordinates: [lon, lat] } });
let calls = [], answer = () => new Response(JSON.stringify({ features: [] }));
globalThis.fetch = async (url) => { calls.push(new URL(url)); return answer(); };
const give = (features) => { calls = []; answer = () => new Response(JSON.stringify({ features })); };

// Підказки: центр міста форми, назви як в OSM, місто форми першим.
const photon = [
  feature({ street: "вулиця Хрещатик", housenumber: "22", district: "Центр", city: "Боярка" }),
  feature({ street: "вулиця Хрещатик", housenumber: "22", district: "Центр", city: "Київ" }),
  feature({ name: "Ощадбанк", street: "вулиця Хрещатик", housenumber: "22", district: "Центр", city: "Київ" }),
  feature({ street: "вулиця Хрещатик", housenumber: "22", district: "Центр", city: "Київ" }),
  feature({ name: "Москва", countrycode: "RU", city: "Москва" }),
  feature({ name: "Пекарня Протісто", city: "Київ" }),
  feature({ name: "Академмістечко", street: "вулиця Академіка Єфремова", district: "Академмістечко", city: "Київ" }),
  { properties: { name: "Без точки" } },
];
give(photon);
const list = await findAddress("  Хрещатик   22", "Київ");
const sent = calls[0];
assert.equal(sent.origin + sent.pathname, "https://photon.komoot.io/api/");
assert.deepEqual(["q", "lat", "lon", "lang"].map((k) => sent.searchParams.get(k)), ["Хрещатик 22", "50.4501", "30.5234", "default"]);
assert.deepEqual(list.map((p) => [p.label, p.detail]), [
  ["вулиця Хрещатик, 22", "Центр, Київ"],
  ["вулиця Хрещатик, 22", "Ощадбанк, Центр, Київ"],
  ["Пекарня Протісто", "Київ"],
  ["вулиця Академіка Єфремова", "Академмістечко, Київ"],
  ["вулиця Хрещатик, 22", "Центр, Боярка"],
], "місто форми першим, без повторів, виключених країн і рядків без точки");
assert.deepEqual(Object.keys(list[0]), ["label", "detail", "city", "lat", "lon"]);
calls = [];
assert.deepEqual(await findAddress(" аб ", "Київ"), []);
assert.equal(calls.length, 0, "дві літери нічого не звужують — не питаємо");

// Заклад за назвою: рамка міста, без вулиць і зупинок; назва — підказка, адреса — деталь.
give(photon);
const venues = await findAddress("протісто", "Київ", true);
assert.equal(calls[0].searchParams.get("bbox"), "30.0734,50.1501,30.9734,50.7501");
assert.deepEqual(calls[0].searchParams.getAll("osm_tag"), ["!highway", "!railway", "!public_transport", "!place", "!boundary", "!landuse"]);
assert.deepEqual(venues.map((p) => [p.label, p.detail]), [
  ["Ощадбанк", "вулиця Хрещатик, 22"], ["Пекарня Протісто", ""], ["Академмістечко", "вулиця Академіка Єфремова"],
], "без назви — не заклад");
assert.equal(places([feature({ name: "Я".repeat(150) })], "Київ", true)[0].label.length, 120, "назва в межах add_my_place");

// Крапка на мапі: будинок перед вулицею й парком.
give([
  feature({ name: "Парк Шевченка", city: "Київ" }),
  feature({ street: "вулиця Володимирська", district: "Шевченківський район", city: "Київ" }),
  feature({ street: "вулиця Володимирська", housenumber: "60", district: "Шевченківський район", city: "Київ" }, 30.5131, 50.4417),
]);
assert.deepEqual(await addressAt(50.441712345, 30.513098765),
  { label: "вулиця Володимирська, 60", detail: "Шевченківський район, Київ", city: "Київ", lat: 50.4417, lon: 30.5131 });
assert.equal(calls[0].origin + calls[0].pathname, "https://photon.komoot.io/reverse");
assert.deepEqual(["lat", "lon", "limit", "lang"].map((k) => calls[0].searchParams.get(k)), ["50.44171", "30.51310", "5", "default"]);
give([feature({ name: "Москва", countrycode: "RU" }), feature({})]);
assert.equal(await addressAt(55.75, 37.61), null, "виключені країни й рядки без назви — нічого");

// Photon не відповів: підказок нема, адресу вписують руками.
answer = () => new Response("busy", { status: 503 });
assert.deepEqual(await findAddress("саксаганського", "Львів"), []);
assert.equal(await addressAt(49.84, 24.03), null);
answer = () => { throw new TypeError("offline"); };
assert.equal(await addressAt(49.84, 24.03), null);

console.log("geo ok");
