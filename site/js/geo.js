// Адреси для кабінету — публічний Photon (komoot), той самий геокодер, що в застосунку (PhotonGeoSearchRepository).
// Питаємо просто з браузера, а не через воркер: запити з Cloudflare Workers Photon відхиляє (521).
// Тест — tools/geo_test.mjs.
import { cityOf } from "./poriad.js?v=56";

const LIMIT = 6;
const EXCLUDED = new Set(["RU"]);
// Пошук закладу за назвою: лише в межах міста (~33 км від центру) і без вулиць, зупинок і районів, бо Photon за назвою
// «Gagarin Plaza» інакше віддає вулиці Гагаріна з усього світу.
const AROUND = 0.3;
const NOT_VENUE = ["highway", "railway", "public_transport", "place", "boundary", "landuse"];

async function ask(path, params) {
  // Назви з OSM як є: без цього Photon бере мову браузера, і в події опиняється «Odesa».
  params.set("lang", "default");
  const response = await fetch(`https://photon.komoot.io${path}?${params}`, { signal: AbortSignal.timeout(6000) });
  if (!response.ok) throw new Error(`photon ${response.status}`);
  return (await response.json()).features ?? [];
}

/** Набране → `[{label, detail, city, lat, lon}]`, місто форми першим; для закладу `label` — назва, `detail` — адреса. Збій — []. */
export async function findAddress(text, city, venue = false) {
  const q = text.trim().replace(/\s+/g, " ").slice(0, 100), c = cityOf(city);
  if (q.length < 3) return [];
  // Із запасом: частину рядків відкидаємо.
  const params = new URLSearchParams({ q, lat: c.lat, lon: c.lng, limit: LIMIT * 2 });
  if (venue) {
    params.set("bbox", [c.lng - AROUND * 1.5, c.lat - AROUND, c.lng + AROUND * 1.5, c.lat + AROUND].map((x) => x.toFixed(4)).join(","));
    for (const tag of NOT_VENUE) params.append("osm_tag", `!${tag}`);
  }
  try { return places(await ask("/api/", params), city, venue); } catch { return []; }
}

/** Адреса крапки або null. Як `placeAt` у застосунку: спершу будинок, потім вулиця, потім назва (найближчим часто є парк). */
export async function addressAt(lat, lon) {
  try {
    const features = (await ask("/reverse", new URLSearchParams({ lat: lat.toFixed(5), lon: lon.toFixed(5), limit: 5 }))).filter(allowed);
    const has = (f, ...keys) => keys.every((k) => f.properties?.[k]);
    const best = features.find((f) => has(f, "street", "housenumber")) ?? features.find((f) => has(f, "street")) ?? features[0];
    return best ? places([best], "")[0] ?? null : null;
  } catch { return null; }
}

const allowed = (f) => !EXCLUDED.has(String(f.properties?.countrycode).toUpperCase());

/** Рядки Photon → підказки: вулиця з будинком, інакше назва; без виключених країн і повторів. Заклад — назва й адреса. */
export function places(features, city, venue = false) {
  const seen = new Set();
  const out = [];
  for (const f of features) {
    const { properties: p = {}, geometry } = f, [lon, lat] = geometry?.coordinates ?? [];
    if (!allowed(f) || !Number.isFinite(lat) || !Number.isFinite(lon)) continue;
    const address = p.street && p.housenumber ? `${p.street}, ${p.housenumber}` : p.street;
    const label = venue ? p.name?.slice(0, 120) : address || p.name;
    if (!label) continue;
    const detail = venue ? address ?? "" : [...new Set([p.name, p.district, p.city])].filter((part) => part && part !== label).join(", ");
    if (seen.has(label + detail)) continue;
    seen.add(label + detail);
    out.push({ label, detail, city: p.city ?? "", lat, lon });
  }
  // Стабільне сортування: місто форми — першим, решта в порядку Photon.
  return out.sort((a, b) => (b.city === city) - (a.city === city)).slice(0, LIMIT);
}
