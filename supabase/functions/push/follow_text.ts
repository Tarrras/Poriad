// Тексти пушів про підписки (docs/follows.md). Окремо від index.ts: чиста логіка без Deno й мережі,
// тож її перевіряє `node supabase/functions/push/follow_text.test.mjs`.

export type PlaceLine = { id: string; name: string; n: number };
export type ArtistLine = { id: string; name: string; n: number };
export type EventLine = { id: string; title: string; when: string };

export type FollowText = { title: string; body: string; placeId?: string; artistId?: string; eventId?: string };

const BODY_MAX = 180;

/** Українські форми числівника: 1 подія, 2–4 події, 5+ подій; 11–14 — завжди «подій». */
export function plural(n: number, one: string, few: string, many: string): string {
  const last = n % 10, tens = n % 100;
  if (last === 1 && tens !== 11) return one;
  if (last >= 2 && last <= 4 && !(tens >= 12 && tens <= 14)) return few;
  return many;
}

const newEvents = (n: number) => `${n} ${plural(n, "нова подія", "нові події", "нових подій")}`;

function clip(text: string): string {
  return text.length <= BODY_MAX ? text : `${text.slice(0, BODY_MAX - 1).trimEnd()}…`;
}

/**
 * Один пуш про нові події закладів, за якими стежить людина. [places] — найзавантаженіший першим (з
 * `notify_place_follows`), [events] — найближчі події за часом, до трьох; [total] і [placeCount] — скільки
 * їх усього. Одна подія — її назва; кілька в одному закладі — «У «…» 3 нові події»; у кількох — підсумок.
 * Тап: одна подія веде на неї, решта — на стос найзавантаженішого закладу на мапі.
 */
export function placeText(total: number, placeCount: number, places: PlaceLine[], events: EventLine[]): FollowText | null {
  const lead = places[0];
  if (!lead || total < 1) return null;
  if (total === 1 && events[0]) {
    return { title: events[0].title, body: clip(`Нова подія у «${lead.name}» · ${events[0].when}`), placeId: lead.id, eventId: events[0].id };
  }
  if (placeCount <= 1) {
    const rest = total - events.length;
    const titles = events.map((e) => e.title).join(", ") + (rest > 0 ? ` та ще ${rest}` : "");
    return { title: `У «${lead.name}» ${newEvents(total)}`, body: clip(titles), placeId: lead.id };
  }
  const shown = places.slice(0, 3);
  const more = placeCount - shown.length;
  const names = shown.map((p) => `«${p.name}»`).join(", ") + (more > 0 ? ` та ще ${more}` : "");
  return { title: `${newEvents(total)} у місцях, за якими ви стежите`, body: clip(names), placeId: lead.id };
}

/** Нова спільнотна подія організатора: назва події й від кого. */
export function organizerText(eventTitle: string, organizerName: string, when: string): FollowText {
  return { title: eventTitle, body: clip(organizerName ? `Нова подія від ${organizerName} · ${when}` : `Нова подія · ${when}`) };
}

/**
 * Один пуш про нові події артистів, за якими стежить людина (docs/artists-discovery-2026-10.md).
 * [artists] — найзавантаженіший першим, [events] — найближчі, до трьох; [total] і [artistCount] — скільки
 * їх усього. Заголовок — ім'я артиста: людина стежила за ним, а не за назвою вистави. Одна подія — її назва
 * й час (назву пропускаємо, коли вона збігається з іменем: «Jerry Heil» двічі не кажемо). Тап: одна подія
 * веде на неї, решта — на сторінку найзавантаженішого артиста.
 */
export function artistText(total: number, artistCount: number, artists: ArtistLine[], events: EventLine[]): FollowText | null {
  const lead = artists[0];
  if (!lead || total < 1) return null;
  if (total === 1 && events[0]) {
    const e = events[0];
    const same = e.title.trim().toLowerCase() === lead.name.trim().toLowerCase();
    return { title: lead.name, body: clip(same ? `Нова подія · ${e.when}` : `Нова подія: ${e.title} · ${e.when}`), artistId: lead.id, eventId: e.id };
  }
  if (artistCount <= 1) {
    const rest = total - events.length;
    const times = events.map((e) => e.when).join(" · ") + (rest > 0 ? ` та ще ${rest}` : "");
    return { title: `${lead.name}: ${newEvents(total)}`, body: clip(times), artistId: lead.id };
  }
  const shown = artists.slice(0, 3);
  const more = artistCount - shown.length;
  const names = shown.map((a) => a.name).join(", ") + (more > 0 ? ` та ще ${more}` : "");
  return { title: `${newEvents(total)} в артистів, за якими ви стежите`, body: clip(names), artistId: lead.id };
}

/**
 * Хтось шукає компанію на афішу, яку людина зберегла (docs/companions.md). Заголовок — назва афіші: її людина
 * впізнає. Імені організатора нема, як і в картках «Шукають компанію»: його видно на сторінці збору, куди веде тап.
 * [count] — скільки живих зборів, [when] — зустріч найближчого.
 */
export function companionText(eventTitle: string, count: number, when: string): { title: string; body: string } {
  const who = count === 1 ? "Хтось шукає" : `${count} ${plural(count, "людина шукає", "людини шукають", "людей шукають")}`;
  return { title: eventTitle, body: clip(`${who} компанію на цю подію · ${count === 1 ? "збір" : "найближчий збір"} ${when}`) };
}

/**
 * Нова подія від людей у «Моїх місцях» пристрою (docs/my-places.md). Заголовок — назва події, як у пуша організатора;
 * [total] більше одного — скільки ще нових поруч, вони чекають у застосунку.
 */
export function zoneText(eventTitle: string, organizerName: string, when: string, total: number): FollowText {
  const who = organizerName ? ` · збирає ${organizerName}` : "";
  const more = total > 1 ? ` · і ще ${total - 1} ${plural(total - 1, "нова", "нові", "нових")}` : "";
  return { title: eventTitle, body: clip(`Біля вас · ${when}${who}${more}`) };
}

/**
 * Пуш повернення (docs/guest-channel.md): ті самі шаблони, що в локального дайджесту (`Copy.digest_title`,
 * `digest_title_3`, `digest_more`; на Android — strings.xml), щоб людина чула один голос. Крок 1 — заголовок
 * першої пʼятниці драбини, крок 2 — третьої. Назви сирі, як у решті пушів.
 */
export function winbackText(step: 1 | 2, city: string, total: number, titles: string[]): { title: string; body: string } {
  const count = `${total} ${plural(total, "подія", "події", "подій")}`;
  const rest = total - titles.length;
  return {
    title: step === 1 ? `${city}: ${count} на вихідних` : `Є куди на вихідних. ${city}: ${count}`,
    body: clip(titles.join(", ") + (rest > 0 ? ` та ще ${rest}` : "")),
  };
}

export type DigestAngle = "rare" | "near" | "fresh" | "genre" | "city" | "trip";
export const DIGEST_ANGLES: readonly string[] = ["rare", "near", "fresh", "genre", "city", "trip"];

const IN_CITY: Record<string, string> = { "Київ": "в Києві", "Харків": "в Харкові", "Одеса": "в Одесі", "Дніпро": "в Дніпрі", "Львів": "у Львові" };
// «Музика в Києві», але «Спорт у Києві»: як у шапці «Підбірки» (`CollectionScreenState.placed`).
function placed(name: string, city: string): string {
  const place = IN_CITY[city] ?? "", vowel = "аеєиіїоуюя";
  return !vowel.includes(name.slice(-1)) && place.startsWith("в ") && !vowel.includes(place[2].toLowerCase()) ? `${name} у${place.slice(1)}` : `${name} ${place}`;
}
// Назви — як у фільтрах застосунку (strings.xml).
const GENRES: Record<string, string> = {
  music: "Музика", sport: "Спорт", art: "Мистецтво", food: "Їжа", games: "Ігри", outdoors: "На природі", social: "Зустрічі",
  comedy: "Стендап", kids: "Дітям", tours: "Екскурсії", conference: "Конференції", cinema: "Кіно",
};
export const DIGEST_GENRES: readonly string[] = Object.keys(GENRES);

// `DigestPeriod.key` (core/domain): два слова старших версій або зупинка дзвоника й, через «-», наступного.
export const DIGEST_PERIOD = /^(weekend|weekdays|(\d|1[0-3])(-(\d|1[0-3]))?)$/;
const UNTIL_DAY = ["понеділка", "вівторка", "середи", "четверга", "пʼятниці", "суботи", "неділі"];
// Про що каже дзвоник у мить, коли дзвонить: ті самі слова, що в `DigestPeriod.words` і strings.xml.
export function periodText(kind: string): string {
  if (kind === "weekend") return "на вихідних";
  if (kind === "weekdays") return "у будні";
  const [bell, until] = kind.split("-").map(Number);
  if (until !== undefined) return `до ${UNTIL_DAY[until >> 1]}`;
  return bell === 0 ? "на тиждень" : bell < 8 ? "цього тижня" : bell < 11 ? "на вихідних" : ["сьогодні й завтра", "завтра", "сьогодні"][bell - 11];
}

export const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/** Поїздка (`trip`): куди, субота тих вихідних, виїзд, слово про потяг назад (його обирає база) і подія, на яку їдуть. */
export type Trip = { to_city: string; saturday: string; out_departs: string; back: string; lead: string };
const BACKS = new Map([["night", "уночі"], ["saturday", "у суботу"], ["sunday", "у неділю"], ["monday_night", "у ніч на понеділок"]]);
export function isTrip(o: Record<string, unknown>): boolean {
  return typeof o.to_city === "string" && o.to_city.length >= 1 && o.to_city.length <= 60
    && typeof o.saturday === "string" && /^\d{4}-\d{2}-\d{2}$/.test(o.saturday) && Number.isFinite(Date.parse(o.saturday))
    && typeof o.out_departs === "string" && Number.isFinite(Date.parse(o.out_departs))
    && typeof o.back === "string" && BACKS.has(o.back) && typeof o.lead === "string" && UUID.test(o.lead);
}

/** «Потяги вже в продажу» — правда за побудовою: база бере лише вихідні, на які УЗ уже продає й понеділок. */
function tripText(t: Trip, eventTitle: string): { title: string; body: string } {
  const say = (at: Date, timeZone: string, o: Intl.DateTimeFormatOptions) => at.toLocaleString("uk-UA", { timeZone, ...o });
  const saturday = new Date(t.saturday), sunday = new Date(saturday.getTime() + 86_400_000);
  const date = (at: Date) => say(at, "UTC", { day: "numeric", month: "long" });
  const days = saturday.getUTCMonth() === sunday.getUTCMonth() ? `${saturday.getUTCDate()}–${date(sunday)}` : `${date(saturday)} – ${date(sunday)}`;
  const out = new Date(t.out_departs);
  const departs = `${say(out, "Europe/Kyiv", { weekday: "short" })} о ${say(out, "Europe/Kyiv", { hour: "2-digit", minute: "2-digit" })}`;
  return { title: clip(`${t.to_city}, ${days}: ${eventTitle}`), body: `Туди ${departs}, назад ${BACKS.get(t.back)}. Потяги вже в продажу` };
}

/**
 * Дайджест (docs/digest-angles.md): заголовок — привід, з яким база обрала цей набір, текст — справжня подія з нього й
 * скільки ще. [total] — рівно стільки, скільки покаже «Підбірка».
 */
export function digestText(
  d: { angle: DigestAngle; kind: string; genre?: string; city: string; total: number } & Partial<Trip>, eventTitle: string, when: string,
): { title: string; body: string } {
  if (d.angle === "trip") return tripText(d as Trip, eventTitle);
  const count = `${d.total} ${plural(d.total, "подія", "події", "подій")}`;
  // «Одеса в будні», але «Київ у будні».
  const span = (before: string) => `${before} ${"аеєиіїоуюя".includes(before.slice(-1)) ? periodText(d.kind).replace(/^у /, "в ") : periodText(d.kind)}`;
  const genre = placed(GENRES[d.genre ?? ""] ?? "", d.city);
  const more = d.total > 1 ? ` · і ще ${d.total - 1}` : "";
  // Рідкісне цінне саме собою: заголовком стає подія. «Рідко в місті» не кажемо — рідко лише в нашій афіші.
  if (d.angle === "rare") return { title: eventTitle, body: `${genre} · ${when}${more}` };
  const title = d.angle === "near" ? `${span("Біля вас")}: ${count}`
    : d.angle === "fresh" ? `${d.city}: ${d.total} ${plural(d.total, "нова подія", "нові події", "нових подій")} для вас`
    : d.angle === "genre" ? `${span(genre)}: ${count}`
    : `${span(d.city)}: ${count}`;
  // Обрізаємо назву, а не хвіст: «коли» і «скільки ще» мають лишитись.
  const room = BODY_MAX - when.length - more.length - 3;
  const name = eventTitle.length <= room ? eventTitle : `${eventTitle.slice(0, room - 1).trimEnd()}…`;
  return { title, body: `${name} — ${when}${more}` };
}
