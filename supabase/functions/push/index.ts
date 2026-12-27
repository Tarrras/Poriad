// Edge Function `push`: тригери бази кличуть її на нове повідомлення в чаті, новий запит на
// участь чи приєднання до відкритої події, на скасування й перенесення події (docs/event-change-push.md),
// на нову подію організатора й зведення нових подій закладів та артистів (docs/follows.md), на зміну афіші, за
// якою людина стежить (docs/event-offers.md, R6–R7: адресатів, текст і час уже вибрала база), на новий збір «Йдемо
// разом» тим, хто зберіг афішу (docs/companions.md), на «Хочу піти з компанією» (docs/return-hooks.md), на нову подію від
// людей у «Моїх місцях» пристрою (docs/my-places.md), а щопʼятниці — пуш повернення на пристрій, з якого місяць не
// відкривали застосунок (docs/guest-channel.md), а учаснику — про рішення організатора й місце з черги
// (docs/organizers-1.5.md, 1.1) і лист після запису з сайту (`web_join`, лише листом), а щопонеділка — звіт
// організаторам (`report`, лише листом, docs/organizer-tools.md), а учасникам і організатору — «зібралась», «не набралось» і
// «бракує» події з порогом (`gather`, docs/gathering.md), а на запит на приватну подію зі сторінки закладу чи
// артиста — два листи (`service_request`, docs/orders.md).
// Вона вирішує, кому слати, бере токени й шле у FCM (Android) і APNs (iOS). Хто не має жодного пристрою, отримує лист
// (Resend), але лише там, де від нього чекають відповіді чи змінилась його подія: `MAIL_KINDS` у mail.ts.
// Тихі години для «Стежити» (22:00–09:00 за Києвом) тримає база в `private.notify_push`, ще до виклику: сюди нічний
// пуш приходить уже вранці — і лист теж.
//
// Секрети функції (`supabase secrets set …`):
//   PUSH_SECRET           — той самий рядок, що у Vault як push_function_secret
//   FCM_SERVICE_ACCOUNT   — JSON сервісного акаунта Firebase (роль Firebase Cloud Messaging API Admin)
//   APNS_KEY              — вміст .p8 ключа APNs (PEM)
//   APNS_KEY_ID, APNS_TEAM_ID, APNS_BUNDLE_ID
//   APNS_SANDBOX          — "true" лише для dev-збірок з Xcode; будь-що інше — production
//   RESEND_API_KEY        — ключ Resend для листів тим, у кого нема застосунку
//   MAIL_FROM             — відправник, за замовчуванням «Поряд» <noreply@poriad.app>
// SUPABASE_URL і SUPABASE_SERVICE_ROLE_KEY середовище дає саме.

import { createClient } from "npm:@supabase/supabase-js@2.118.0";
import * as jose from "npm:jose@5.10.0";
import { artistText, companionText, DIGEST_ANGLES, DIGEST_GENRES, DIGEST_PERIOD, digestText, isTrip, organizerText, placeText, UUID, winbackText, zoneText, type ArtistLine, type DigestAngle, type EventLine, type PlaceLine, type Trip } from "./follow_text.ts";
import { mailText, nightDecisionMail, nightRequestMail, reportMail, route, serviceRequestMails, type MailKind, type NightMail, type Report, type TokenRow } from "./mail.ts";

type Payload =
  | { type: "message"; message_id: string; event_id: string }
  | { type: "request" | "joined"; event_id: string; user_id: string }
  // Запис з сайту (20261206120000): людині user_id — лист із посиланням на подію.
  | { type: "web_join"; event_id: string; user_id: string }
  // Тригери `event_members` (20261119120000): рішення щодо людини user_id.
  | { type: "decision"; kind: Decision; event_id: string; user_id: string }
  | { type: "event"; kind: EventKind; event_id: string }
  // Черга `private.event_change_pushes`: event_id — що відкриває тап (подія або супутник людини).
  | { type: "change"; kind: EventKind; change: Change; event_id: string; title: string; body: string; user_ids: string[] }
  | { type: "follow"; kind: "organizer"; event_id: string }
  // Зведення `notify_place_follows`: одна людина, скільки нового, у скількох закладах і найближчі події.
  | { type: "follow"; kind: "place"; user_id: string; total: number; place_count: number; places: { id: string; n: number }[]; event_ids: string[] }
  // Те саме для артистів: `notify_artist_follows` — людині; `notify_radar_devices` — пристрою гостя (токен замість людини).
  | ({ type: "follow"; kind: "artist"; total: number; artist_count: number; artists: { id: string; n: number }[]; event_ids: string[] }
    & ({ user_id: string } | { token: string; platform: Token["platform"] }))
  // `notify_saved_companions`: збори афіші event_id, найближчий першим, і хто її зберіг — їх уже вибрала база.
  | { type: "companion"; event_id: string; companion_ids: string[]; user_ids: string[] }
  // «Хочу піти з компанією»: адресатів і текст уже вибрала база (`push_company`); event_id — що відкриває тап.
  | { type: "company"; event_id: string; title: string; body: string; user_ids: string[] }
  // `send_winbacks`: пристрій без пошуку людини, місто й події його вихідних уже вибрала база.
  | { type: "winback"; token: string; platform: Token["platform"]; step: 1 | 2; city: string; total: number; titles: string[] }
  // `send_digests` (docs/digest-angles.md): привід, головну подію й скільки їх уже вибрала база; digest_id — за чим застосунок питає набір.
  // Поїздка (`trip`) — ще й поля `Trip`: `city` тоді — дім, `lead` — подія, на яку веде тап.
  | ({ type: "digest"; token: string; platform: Token["platform"]; digest_id: string; kind: string; angle: DigestAngle; genre?: string; city: string; total: number; title: string; starts_at: string; time_zone: string } & Partial<Trip>)
  // `notify_zone_devices`: нова подія від людей у зоні пристрою; event_id — найближча, total — скільки нових разом.
  | { type: "zone"; token: string; platform: Token["platform"]; event_id: string; total: number }
  // `send_organizer_reports`: кому звіт уже вибрала база; лист кожному свій.
  | { type: "report"; user_ids: string[] }
  // Поріг «Зберемо — проведемо» (20261212120000): тригер рішення й крон. forced — «Проводимо попри все».
  | { type: "gather"; change: GatherChange; event_id: string; forced?: boolean }
  // Запит на приватну подію (20261213120000): лише листами, пуша застосунки ще не знають.
  | { type: "service_request"; request_id: string }
  // «Сцени» (docs/scenes.md): нова заявка — лист закладу, рішення — організатору.
  | { type: "night_request" | "night_decision"; request_id: string };

type EventKind = "moved" | "cancelled";
type Decision = "approved" | "declined" | "promoted";
const DECISIONS: readonly string[] = ["approved", "declined", "promoted"];
const EVENT_KINDS: readonly string[] = ["moved", "cancelled"];
// Точна зміна афіші — окремим полем: випущені клієнти знають лише kind, нові рахують зміну в аналітиці.
type Change = "cancelled" | "postponed" | "moved" | "corrected";
const CHANGES: readonly string[] = ["cancelled", "postponed", "moved", "corrected"];
type GatherChange = "gathered" | "unmet" | "gather_short";
const GATHER_CHANGES: readonly string[] = ["gathered", "unmet", "gather_short"];

// who — лише для листа: за ким стежить людина.
type Push = { kind: "chat" | "question" | "request" | "joined" | "going" | "organizer" | "place" | "artist" | "companion" | "company" | "winback" | "digest" | "zone" | EventKind | Decision; digestId?: string; angle?: string; period?: string; trip?: string; home?: string; saturday?: string; eventId?: string; placeId?: string; artistId?: string; threadId?: string; change?: Change | GatherChange; step?: number; title: string; body: string; key: string; who?: string; mail?: ThreadMail; host?: string; note?: string };
type Token = { token: string; platform: "android" | "ios" };
// Розмова на двох шле пуш виду `question` (застосунки його знають), а лист — за тим, хто кому написав (mail.ts).
type ThreadMail = "question" | "answer" | "proof";

const PREVIEW = 120;
// Скільки запитів до провайдерів водночас і скільки чекати кожен: тригер кличе функцію
// через pg_net, і одна зависла відповідь APNs не має тримати розсилку решті.
const CONCURRENCY = 10;
const TIMEOUT_MS = 10_000;
// Скільки людей у одному запиті за токенами: id ідуть у рядок адреси, а їх може бути сотні.
const TOKEN_CHUNK = 100;
// Resend приймає до 100 листів одним запитом.
const MAIL_BATCH = 100;

Deno.serve(async (req) => {
  if (req.method !== "POST") return json({ error: "method" }, 405);
  const secret = Deno.env.get("PUSH_SECRET");
  if (!secret || !sameSecret(req.headers.get("x-push-secret") ?? "", secret)) return json({ error: "forbidden" }, 403);

  let payload: Payload;
  try { payload = (await req.json()) as Payload; } catch { return json({ error: "bad json" }, 400); }
  if (!isPayload(payload)) return json({ error: "bad payload" }, 400);
  const db = createClient(Deno.env.get("SUPABASE_URL")!, Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!);
  if (payload.type === "report") return json(await sendReports(db, payload.user_ids));
  if (payload.type === "service_request") return json(await sendServiceRequest(db, payload.request_id));
  if (payload.type === "night_request" || payload.type === "night_decision") return json(await sendNight(db, payload.request_id, payload.type === "night_decision"));

  let push: Push | null;
  const list: Token[] = [];
  let recipients: string[] = [];
  let mailTo: string[] = [];
  if (payload.type === "winback") {
    // Повернення йде на пристрій, а не людині: токен і платформа вже в запиті.
    const text = winbackText(payload.step, payload.city, payload.total, payload.titles);
    push = { kind: "winback", step: payload.step, title: text.title, body: text.body, key: `winback:${payload.step}` };
    list.push({ token: payload.token, platform: payload.platform });
  } else if (payload.type === "digest") {
    const text = digestText(payload, payload.title, when(payload.starts_at, payload.time_zone));
    push = { kind: "digest", digestId: payload.digest_id, angle: payload.angle, period: payload.kind, title: text.title, body: text.body, key: "digest",
      ...(payload.angle === "trip" ? { trip: payload.lead, home: payload.city, saturday: payload.saturday } : {}) };
    list.push({ token: payload.token, platform: payload.platform });
  } else if (payload.type === "follow" && payload.kind === "artist" && "token" in payload) {
    // Радар гостя (docs/artist-radar.md): артисти пристрою без акаунта, токен уже в запиті.
    ({ push } = await forArtists(db, payload));
    if (!push) return json({ sent: 0, reason: "no recipients" });
    list.push({ token: payload.token, platform: payload.platform });
  } else if (payload.type === "zone") {
    // «Мої місця» (docs/my-places.md): зони живуть на пристрої, токен уже в запиті.
    ({ push } = await forZone(db, payload));
    if (!push) return json({ sent: 0, reason: "no recipients" });
    list.push({ token: payload.token, platform: payload.platform });
  } else {
    ({ push, recipients } = payload.type === "message" ? await forMessage(db, payload)
      : payload.type === "event" ? await forEvent(db, payload)
      : payload.type === "change" ? forChange(payload)
      : payload.type === "companion" ? await forCompanion(db, payload)
      : payload.type === "company" ? await forCompany(db, payload)
      : payload.type === "decision" ? await forDecision(db, payload)
      : payload.type === "web_join" ? await forWebJoin(db, payload)
      : payload.type === "gather" ? await forGather(db, payload)
      : payload.type === "follow" ? await forFollow(db, payload) : await forRequest(db, payload));
    if (!push || recipients.length === 0) return json({ sent: 0, reason: "no recipients" });
    const tokens: TokenRow[] = [];
    for (let i = 0; i < recipients.length; i += TOKEN_CHUNK) {
      const { data } = await db.from("push_tokens").select("token,platform,user_id,features").in("user_id", recipients.slice(i, i + TOKEN_CHUNK));
      tokens.push(...((data ?? []) as TokenRow[]));
    }
    const routed = route(push, recipients, tokens);
    list.push(...routed.devices);
    mailTo = routed.mailTo;
    // Розмова — не частіше за лист на годину на розмову: пишуть і по 20 повідомлень на хвилину. Організатору й тому,
    // хто питав, — окремі лічильники, інакше відповідь на свіже питання мовчала б годину.
    if (push.kind === "question" && mailTo.length > 0) {
      const { data: due } = await db.rpc("question_mail_due", { p_event: push.eventId, p_thread: push.threadId, p_to_asker: push.mail === "answer" });
      if (due !== true) mailTo = [];
    }
    if (list.length === 0 && mailTo.length === 0) return json({ sent: 0, reason: "no tokens" });
  }
  const message = push;

  const stale: string[] = [], forgotten: string[] = [];
  let sent = 0;
  // Пул з CONCURRENCY воркерів: беруть наступний токен зі спільного індексу.
  let next = 0;
  const worker = async () => {
    while (next < list.length) {
      const t = list[next++];
      try {
        const ok = t.platform === "android" ? await sendFcm(t.token, message) : await sendApns(t.token, message);
        if (ok === "stale") stale.push(t.token);
        else if (ok === "forget") forgotten.push(t.token);
        else if (ok) sent++;
      } catch (e) {
        console.error("push failed", t.platform, String(e));
      }
    }
  };
  await Promise.all(Array.from({ length: Math.min(CONCURRENCY, list.length) }, worker));
  // Токени, які провайдер уже не знає, прибираємо: інакше вони лишаються назавжди. Той самий токен може бути й
  // пристроєм каналу повернення, а `private` PostgREST не відкриває — тож через RPC.
  if (stale.length > 0) {
    await db.from("push_tokens").delete().in("token", stale);
    for (const token of stale) { await db.rpc("forget_device", { p_token: token }); await db.rpc("forget_radar", { p_token: token }); }
  }
  for (const token of forgotten) { await db.rpc("forget_device", { p_token: token }); await db.rpc("forget_radar", { p_token: token }); }
  const mail = mailTo.length > 0 ? await sendMails(db, mailTo, message) : { mailed: 0 };
  return json({ sent, ...mail, stale: stale.length + forgotten.length, recipients: recipients.length });
});

// ---- Хто отримує

// Повідомлення: організатор і підтверджені учасники, крім автора й тих, хто заблокований з автором в будь-який бік.
async function forMessage(db: ReturnType<typeof createClient>, p: Extract<Payload, { type: "message" }>) {
  const { data: m } = await db.from("event_messages").select("id,event_id,author_id,body,thread_user_id,image,payment_details").eq("id", p.message_id).maybeSingle();
  if (!m) return { push: null, recipients: [] };
  const { data: e } = await db.from("events").select("id,title,organizer_id,status").eq("id", m.event_id).maybeSingle();
  if (!e || e.status !== "published") return { push: null, recipients: [] };
  const { data: author } = await db.from("profiles").select("display_name").eq("id", m.author_id).maybeSingle();
  // «Запитати організатора»: розмова на двох, дзвонить лише другій стороні; тап відкриває саме її.
  if (m.thread_user_id) {
    const fromOrganizer = m.author_id === e.organizer_id;
    const other = (fromOrganizer ? m.thread_user_id : e.organizer_id) as string | null;
    const recipients = other ? await withoutBlocked(db, [other], m.author_id as string) : [];
    const who = (author?.display_name as string | undefined)?.trim() || "Хтось";
    const text = String(m.body).slice(0, PREVIEW);
    return {
      push: {
        kind: "question" as const, eventId: e.id as string, threadId: m.thread_user_id as string, title: e.title as string,
        // Скріншот оплати (20261125130000) шле лише людина; організатор звіряє з банком і тисне «Оплату отримано».
        // Реквізити — лише в розмові, під застереженням: на заблокованому екрані їх не показуємо, як і в листі.
        body: fromOrganizer
          ? (m.payment_details ? "Організатор надіслав, як оплатити — відкрийте розмову" : `Організатор написав: ${text}`)
          : m.image ? `Скріншот оплати від ${who}` : `${who} питає: ${text}`,
        key: m.id as string, mail: (fromOrganizer ? "answer" : m.image ? "proof" : "question") as ThreadMail,
      },
      recipients,
    };
  }
  const { data: members } = await db.from("event_members").select("user_id").eq("event_id", e.id).eq("status", "approved");
  const people = new Set<string>((members ?? []).map((r) => r.user_id as string));
  if (e.organizer_id) people.add(e.organizer_id as string);
  people.delete(m.author_id as string);
  const recipients = await withoutBlocked(db, [...people], m.author_id as string);
  const name = (author?.display_name as string | undefined)?.trim() || "Учасник";
  return {
    push: {
      kind: "chat" as const, eventId: e.id as string, title: e.title as string,
      body: `${name}: ${String(m.body).slice(0, PREVIEW)}`, key: m.id as string,
    },
    recipients,
  };
}

// Запит або приєднання до відкритої події: лише організатор.
async function forRequest(db: ReturnType<typeof createClient>, p: Extract<Payload, { type: "request" | "joined" }>) {
  const { data: e } = await db.from("events").select("id,title,organizer_id,status,pay_online").eq("id", p.event_id).maybeSingle();
  if (!e || e.status !== "published" || !e.organizer_id || e.organizer_id === p.user_id) return { push: null, recipients: [] };
  const { data: who } = await db.from("profiles").select("display_name").eq("id", p.user_id).maybeSingle();
  const recipients = await withoutBlocked(db, [e.organizer_id as string], p.user_id);
  const name = (who?.display_name as string | undefined)?.trim() || "Хтось";
  return {
    push: {
      kind: p.type, eventId: e.id as string, title: e.title as string,
      // Оплата онлайн: заявка — це «чекає реквізитів»; організатор надсилає їх у розмові.
      body: p.type === "request" ? (e.pay_online ? `${name} хоче прийти — напишіть, як оплатити` : `${name} просить приєднатися`)
        : `${name} приєднується до події`, key: `${e.id}:${p.user_id}`,
    },
    recipients,
  };
}

// Рішення щодо людини. Між тригером і доставкою могли заблокувати одне одного — тоді мовчимо.
async function forDecision(db: ReturnType<typeof createClient>, p: Extract<Payload, { type: "decision" }>) {
  const { data: e } = await db.from("events").select("id,title,organizer_id,status,starts_at,time_zone,pay_online").eq("id", p.event_id).maybeSingle();
  if (!e || e.status !== "published" || !e.organizer_id || e.organizer_id === p.user_id) return { push: null, recipients: [] };
  const at = when(e.starts_at as string, e.time_zone as string);
  const body = {
    // Оплата онлайн: схвалення — це «Оплату отримано».
    approved: e.pay_online ? `Оплату підтверджено — ви в списку · ${at}` : `Запит прийнято — ви в списку · ${at}`,
    declined: "Організатор не прийняв запит",
    promoted: `Звільнилось місце — ви в списку · ${at}`,
  }[p.kind];
  const recipients = await withoutBlocked(db, [p.user_id], e.organizer_id as string);
  return { push: { kind: p.kind, eventId: e.id as string, title: e.title as string, body, key: `${e.id}:${p.kind}:${p.user_id}` }, recipients };
}

// Запис з сайту: стан — з рядка учасника, бо до доставки людина могла вже скасувати. Лише листом (mail.ts, route).
async function forWebJoin(db: ReturnType<typeof createClient>, p: Extract<Payload, { type: "web_join" }>) {
  const [{ data: e }, { data: m }] = await Promise.all([
    db.from("events").select("id,title,status,starts_at,time_zone,gather_state,gather_min,gather_by").eq("id", p.event_id).maybeSingle(),
    db.from("event_members").select("status").eq("event_id", p.event_id).eq("user_id", p.user_id).maybeSingle(),
  ]);
  if (!e || e.status !== "published" || !m) return { push: null, recipients: [] };
  const at = when(e.starts_at as string, e.time_zone as string);
  const body = m.status === "approved" ? `Ви в списку · ${at}` : `Заявку надіслано, організатор відповість · ${at}`;
  const note = e.gather_state === "gathering"
    ? `Подія відбудеться, якщо до ${when(e.gather_by as string, e.time_zone as string)} збереться ${e.gather_min}. Ми напишемо, як вирішиться.` : undefined;
  return { push: { kind: "going" as const, eventId: e.id as string, title: e.title as string, body, note, key: `${e.id}:going:${p.user_id}` }, recipients: [p.user_id] };
}

// Поріг: учасники й організатор. Випущені застосунки знають лише moved і cancelled — показують готовий текст і
// відкривають подію; точна подія — у change. Між тригером і доставкою стан міг змінитись — тоді мовчимо. Як і в
// скасуванні, онлайн-подія — ще й ті, чия заявка чекала.
async function forGather(db: ReturnType<typeof createClient>, p: Extract<Payload, { type: "gather" }>) {
  const none = { push: null, recipients: [] };
  const { data: e } = await db.from("events").select("id,title,organizer_id,status,time_zone,pay_online,gather_state,gather_min,gather_by,offline_taken").eq("id", p.event_id).maybeSingle();
  if (!e || !e.organizer_id || e.gather_state !== (p.change === "gather_short" ? "gathering" : p.change)
    || e.status !== (p.change === "unmet" ? "cancelled" : "published")) return none;
  const paid = p.change === "unmet" && e.pay_online === true;
  const { data: members } = await db.from("event_members").select("user_id,status").eq("event_id", e.id).in("status", paid ? ["approved", "requested"] : ["approved"]);
  const n = e.gather_min as number;
  const missing = n - (members ?? []).filter((r) => r.status === "approved").length - (e.offline_taken as number);
  if (p.change === "gather_short" && missing <= 0) return none;
  const body = {
    gathered: p.forced ? "Організатор проводить подію попри все — вона відбудеться" : `Набралось ${n} — подія відбудеться`,
    unmet: `Подію скасовано: не набралось ${n} людей`,
    gather_short: `Бракує ${missing} ${missing === 1 ? "людини" : "людей"} до ${when(e.gather_by as string, e.time_zone as string)}. Покличте друзів`,
  }[p.change];
  const host = e.organizer_id as string;
  const people = (members ?? []).map((r) => r.user_id as string).filter((id) => id !== host);
  const recipients = await withoutBlocked(db, people, host);
  if (!p.forced) recipients.push(host);
  return {
    push: { kind: p.change === "unmet" ? "cancelled" as const : "moved" as const, change: p.change, eventId: e.id as string, title: e.title as string, body, key: `${e.id}:${p.change}`, host },
    recipients,
  };
}

// Скасування й перенесення: підтверджені учасники, крім організатора й тих, хто заблокований з ним
// у будь-який бік. Скасована онлайн-подія — ще й ті, чия заявка чекала: вони могли вже оплатити.
async function forEvent(db: ReturnType<typeof createClient>, p: Extract<Payload, { type: "event" }>) {
  const { data: e } = await db.from("events").select("id,title,organizer_id,status,starts_at,time_zone,pay_online").eq("id", p.event_id).maybeSingle();
  if (!e || !e.organizer_id || e.status !== (p.kind === "cancelled" ? "cancelled" : "published")) return { push: null, recipients: [] };
  const paid = p.kind === "cancelled" && e.pay_online === true;
  const { data: members } = await db.from("event_members").select("user_id").eq("event_id", e.id).in("status", paid ? ["approved", "requested"] : ["approved"]);
  const people = (members ?? []).map((r) => r.user_id as string).filter((id) => id !== e.organizer_id);
  const recipients = await withoutBlocked(db, people, e.organizer_id as string);
  const body = {
    moved: `Перенесено на ${when(e.starts_at as string, e.time_zone as string)}`,
    // Умови, «Оплата онлайн»: скасував організатор — він повертає гроші; розмова про оплату лишається відкритою.
    cancelled: paid ? "Подію скасовано. Якщо ви вже оплатили, організатор має повернути гроші — напишіть йому в розмові" : "Подію скасовано",
  }[p.kind];
  // Ключ з часом: друге перенесення — нове сповіщення, а не тиха заміна першого.
  return { push: { kind: p.kind, eventId: e.id as string, title: e.title as string, body, key: `${e.id}:${p.kind}:${Date.now()}` }, recipients };
}

// Зміна афіші: база вже прибрала заблокованих і вибрала текст (заголовок — назва події чи супутника).
function forChange(p: Extract<Payload, { type: "change" }>) {
  return {
    push: { kind: p.kind, change: p.change, eventId: p.event_id, title: p.title, body: p.body, key: `${p.event_id}:${p.change}:${Date.now()}` },
    recipients: p.user_ids,
  };
}

// Підписки. Організатор: його підписники, крім заблокованих з ним у будь-який бік. Заклади: одна людина,
// яку вже вибрала база (нове, ліміт на добу) — тут лише текст.
async function forFollow(db: ReturnType<typeof createClient>, p: Extract<Payload, { type: "follow" }>) {
  return p.kind === "organizer" ? forOrganizer(db, p) : p.kind === "artist" ? forArtists(db, p) : forPlaces(db, p);
}

// ponytail: підписників не більше 1000 — стільки віддає PostgREST за раз; більше — сторінками.
async function forOrganizer(db: ReturnType<typeof createClient>, p: Extract<Payload, { type: "follow"; kind: "organizer" }>) {
  const { data: e } = await db.from("events").select("id,title,organizer_id,status,origin,companion_of,link_only,starts_at,time_zone").eq("id", p.event_id).maybeSingle();
  // Супутник — не оголошення організатора, тригер його й не кличе; тут друга перевірка на випадок ручного виклику.
  // «Лише за посиланням» (у т. ч. з нічної черги, якщо подію сховали після тригера) — нікому.
  if (!e || e.origin !== "community" || e.status !== "published" || e.link_only || !e.organizer_id || e.companion_of) return { push: null, recipients: [] };
  const { data: follows } = await db.from("follows").select("user_id").eq("target_kind", "organizer").eq("target_id", e.organizer_id);
  const people = (follows ?? []).map((r) => r.user_id as string).filter((id) => id !== e.organizer_id);
  const recipients = await withoutBlocked(db, people, e.organizer_id as string);
  const { data: who } = await db.from("profiles").select("display_name").eq("id", e.organizer_id).maybeSingle();
  const name = ((who?.display_name as string | undefined) ?? "").trim();
  const text = organizerText(e.title as string, name, when(e.starts_at as string, e.time_zone as string));
  return { push: { kind: "organizer" as const, eventId: e.id as string, title: text.title, body: text.body, key: `organizer:${e.id}`, who: name }, recipients };
}

async function forPlaces(db: ReturnType<typeof createClient>, p: Extract<Payload, { type: "follow"; kind: "place" }>) {
  const { data: rows } = await db.from("places").select("id,name").in("id", p.places.map((x) => x.id));
  const names = new Map((rows ?? []).map((r) => [r.id as string, r.name as string]));
  const places: PlaceLine[] = p.places.filter((x) => names.has(x.id)).map((x) => ({ id: x.id, name: names.get(x.id)!, n: x.n }));
  const { data: found } = await db.from("events").select("id,title,status,import_status,link_only,ends_at,starts_at,time_zone").in("id", p.event_ids);
  // Між прогоном бази й доставкою міг минути час: скасовану чи вже минулу подію не рекламуємо.
  const live = new Map((found ?? []).filter((e) => e.status === "published" && !e.link_only && e.import_status !== "withdrawn" && new Date(e.ends_at as string).getTime() > Date.now()).map((e) => [e.id as string, e]));
  const events: EventLine[] = p.event_ids.filter((id) => live.has(id)).map((id) => {
    const e = live.get(id)!;
    return { id, title: e.title as string, when: when(e.starts_at as string, e.time_zone as string) };
  });
  const text = events.length > 0 ? placeText(p.total, p.place_count, places, events) : null;
  if (!text) return { push: null, recipients: [] };
  return {
    push: { kind: "place" as const, eventId: text.eventId, placeId: text.placeId, title: text.title, body: text.body, key: `place:${text.placeId}:${Date.now()}` },
    recipients: [p.user_id],
  };
}

async function forArtists(db: ReturnType<typeof createClient>, p: Extract<Payload, { type: "follow"; kind: "artist" }>) {
  const { data: rows } = await db.from("artists").select("id,name").in("id", p.artists.map((x) => x.id));
  const names = new Map((rows ?? []).map((r) => [r.id as string, r.name as string]));
  const artists: ArtistLine[] = p.artists.filter((x) => names.has(x.id)).map((x) => ({ id: x.id, name: names.get(x.id)!, n: x.n }));
  const { data: found } = await db.from("events").select("id,title,status,import_status,link_only,ends_at,starts_at,time_zone").in("id", p.event_ids);
  // Як для закладів: скасовану чи вже минулу подію між прогоном бази й доставкою не рекламуємо.
  const live = new Map((found ?? []).filter((e) => e.status === "published" && !e.link_only && e.import_status !== "withdrawn" && new Date(e.ends_at as string).getTime() > Date.now()).map((e) => [e.id as string, e]));
  const events: EventLine[] = p.event_ids.filter((id) => live.has(id)).map((id) => {
    const e = live.get(id)!;
    return { id, title: e.title as string, when: when(e.starts_at as string, e.time_zone as string) };
  });
  const text = events.length > 0 ? artistText(p.total, p.artist_count, artists, events) : null;
  if (!text) return { push: null, recipients: [] };
  return {
    push: { kind: "artist" as const, eventId: text.eventId, artistId: text.artistId, title: text.title, body: text.body, key: `artist:${text.artistId}:${Date.now()}` },
    recipients: "user_id" in p ? [p.user_id] : [],
  };
}

// Хтось шукає компанію на збережену афішу: людей уже вибрала база. Між прогоном і доставкою збір могли скасувати
// чи заповнити — такий не називаємо; живих не лишилось — пуша нема. Тап — на найближчий живий збір.
async function forCompanion(db: ReturnType<typeof createClient>, p: Extract<Payload, { type: "companion" }>) {
  const none = { push: null, recipients: [] };
  const { data: parent } = await db.from("events").select("id,title,status").eq("id", p.event_id).maybeSingle();
  if (!parent || parent.status !== "published") return none;
  const { data: rows } = await db.from("events").select("id,status,companion_of,starts_at,time_zone,capacity").in("id", p.companion_ids);
  const { data: members } = await db.from("event_members").select("event_id").in("event_id", p.companion_ids).eq("status", "approved");
  const taken = new Map<string, number>();
  for (const m of members ?? []) taken.set(m.event_id as string, (taken.get(m.event_id as string) ?? 0) + 1);
  const byId = new Map((rows ?? []).map((c) => [c.id as string, c]));
  const live = p.companion_ids.map((id) => byId.get(id)).filter((c) => !!c && c.status === "published" && c.companion_of === p.event_id
    && new Date(c.starts_at as string).getTime() > Date.now() && (taken.get(c.id as string) ?? 0) < (c.capacity as number));
  const first = live[0];
  if (!first) return none;
  const text = companionText(parent.title as string, live.length, when(first.starts_at as string, first.time_zone as string));
  return { push: { kind: "companion" as const, eventId: first.id as string, title: text.title, body: text.body, key: `companion:${p.event_id}` }, recipients: p.user_ids };
}

// Намір, «хоче піти з вами» чи збіг: текст від бази. Між викликом і доставкою (тихі години) подія могла початись чи
// зникнути — тоді мовчимо.
async function forCompany(db: ReturnType<typeof createClient>, p: Extract<Payload, { type: "company" }>) {
  const { data: e } = await db.from("events").select("id,status,starts_at").eq("id", p.event_id).maybeSingle();
  if (!e || e.status !== "published" || new Date(e.starts_at as string).getTime() <= Date.now()) return { push: null, recipients: [] };
  return { push: { kind: "company" as const, eventId: p.event_id, title: p.title, body: p.body, key: `company:${p.event_id}` }, recipients: p.user_ids };
}

// Подія могла згаснути, поки пуш чекав ранку в черзі тихих годин.
async function forZone(db: ReturnType<typeof createClient>, p: Extract<Payload, { type: "zone" }>) {
  const { data: e } = await db.from("events").select("id,title,organizer_id,status,origin,link_only,starts_at,time_zone").eq("id", p.event_id).maybeSingle();
  if (!e || e.origin !== "community" || e.status !== "published" || e.link_only || new Date(e.starts_at as string).getTime() <= Date.now()) return { push: null };
  const { data: who } = await db.from("profiles").select("display_name").eq("id", e.organizer_id).maybeSingle();
  const text = zoneText(e.title as string, ((who?.display_name as string | undefined) ?? "").trim(), when(e.starts_at as string, e.time_zone as string), p.total);
  return { push: { kind: "zone" as const, eventId: e.id as string, title: text.title, body: text.body, key: `zone:${e.id}` } };
}

function when(iso: string, zone: string): string {
  const opts: Intl.DateTimeFormatOptions = { weekday: "short", day: "numeric", month: "long", hour: "2-digit", minute: "2-digit" };
  try { return new Date(iso).toLocaleString("uk-UA", { ...opts, timeZone: zone }); } catch { return new Date(iso).toLocaleString("uk-UA", opts); }
}

async function withoutBlocked(db: ReturnType<typeof createClient>, people: string[], other: string): Promise<string[]> {
  if (people.length === 0) return [];
  const { data: blocks } = await db.from("user_blocks").select("user_id,blocked_id")
    .or(`user_id.eq.${other},blocked_id.eq.${other}`);
  const excluded = new Set<string>();
  for (const b of blocks ?? []) {
    excluded.add(b.user_id as string);
    excluded.add(b.blocked_id as string);
  }
  return people.filter((id) => !excluded.has(id));
}

// ---- Вхід: секрет порівнюємо за постійний час, тіло перевіряємо до будь-якого запиту в базу.

function sameSecret(given: string, expected: string): boolean {
  const a = new TextEncoder().encode(given), b = new TextEncoder().encode(expected);
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a[i] ^ b[i];
  return diff === 0;
}

const isUuid = (v: unknown): v is string => typeof v === "string" && UUID.test(v);
const isText = (v: unknown): v is string => typeof v === "string" && v.length >= 1 && v.length <= 300;
const isCount = (v: unknown): v is number => Number.isInteger(v) && (v as number) >= 1 && (v as number) <= 100_000;
// Ті самі перевірки, що в `touch_device`.
const FCM_TOKEN = /^[A-Za-z0-9_:-]{100,4096}$/;
// Токен пристрою без людини (канал повернення, радар гостя): формат — як у `touch_device` і `set_radar`.
function isDevice(token: unknown, platform: unknown): boolean {
  return platform === "ios" ? typeof token === "string" && /^[0-9a-f]{64,200}$/.test(token)
    : platform === "android" && typeof token === "string" && FCM_TOKEN.test(token);
}
const CITIES: readonly string[] = ["Київ", "Харків", "Одеса", "Дніпро", "Львів"];

function isPayload(p: unknown): p is Payload {
  if (!p || typeof p !== "object") return false;
  const o = p as Record<string, unknown>;
  if (o.type === "message") return typeof o.message_id === "string" && UUID.test(o.message_id) && typeof o.event_id === "string" && UUID.test(o.event_id);
  if (o.type === "request" || o.type === "joined" || o.type === "web_join") return typeof o.event_id === "string" && UUID.test(o.event_id) && typeof o.user_id === "string" && UUID.test(o.user_id);
  if (o.type === "decision") return typeof o.kind === "string" && DECISIONS.includes(o.kind) && isUuid(o.event_id) && isUuid(o.user_id);
  if (o.type === "event") return typeof o.kind === "string" && EVENT_KINDS.includes(o.kind) && typeof o.event_id === "string" && UUID.test(o.event_id);
  if (o.type === "change") {
    return typeof o.kind === "string" && EVENT_KINDS.includes(o.kind) && typeof o.change === "string" && CHANGES.includes(o.change)
      && isUuid(o.event_id) && isText(o.title) && isText(o.body)
      && Array.isArray(o.user_ids) && o.user_ids.length >= 1 && o.user_ids.length <= 10_000 && o.user_ids.every(isUuid);
  }
  if (o.type === "follow" && o.kind === "organizer") return isUuid(o.event_id);
  if (o.type === "companion") {
    return isUuid(o.event_id) && Array.isArray(o.companion_ids) && o.companion_ids.length >= 1 && o.companion_ids.length <= 20
      && o.companion_ids.every(isUuid)
      && Array.isArray(o.user_ids) && o.user_ids.length >= 1 && o.user_ids.length <= 10_000 && o.user_ids.every(isUuid);
  }
  if (o.type === "company") {
    return isUuid(o.event_id) && isText(o.title) && isText(o.body)
      && Array.isArray(o.user_ids) && o.user_ids.length >= 1 && o.user_ids.length <= 10_000 && o.user_ids.every(isUuid);
  }
  if (o.type === "follow" && o.kind === "place") {
    return isUuid(o.user_id) && isCount(o.total) && isCount(o.place_count)
      && Array.isArray(o.places) && o.places.length >= 1 && o.places.length <= 5
      && o.places.every((x) => !!x && typeof x === "object" && isUuid((x as Record<string, unknown>).id) && isCount((x as Record<string, unknown>).n))
      && Array.isArray(o.event_ids) && o.event_ids.length >= 1 && o.event_ids.length <= 3 && o.event_ids.every(isUuid);
  }
  if (o.type === "follow" && o.kind === "artist") {
    return (isUuid(o.user_id) || isDevice(o.token, o.platform)) && isCount(o.total) && isCount(o.artist_count)
      && Array.isArray(o.artists) && o.artists.length >= 1 && o.artists.length <= 5
      && o.artists.every((x) => !!x && typeof x === "object" && isUuid((x as Record<string, unknown>).id) && isCount((x as Record<string, unknown>).n))
      && Array.isArray(o.event_ids) && o.event_ids.length >= 1 && o.event_ids.length <= 3 && o.event_ids.every(isUuid);
  }
  if (o.type === "zone") return isDevice(o.token, o.platform) && isUuid(o.event_id) && isCount(o.total);
  if (o.type === "gather") return typeof o.change === "string" && GATHER_CHANGES.includes(o.change) && isUuid(o.event_id) && (o.forced === undefined || typeof o.forced === "boolean");
  if (o.type === "service_request" || o.type === "night_request" || o.type === "night_decision") return isUuid(o.request_id);
  if (o.type === "report") return Array.isArray(o.user_ids) && o.user_ids.length >= 1 && o.user_ids.length <= 1000 && o.user_ids.every(isUuid);
  if (o.type === "digest") {
    return isDevice(o.token, o.platform) && isUuid(o.digest_id) && typeof o.kind === "string" && DIGEST_PERIOD.test(o.kind)
      && typeof o.angle === "string" && DIGEST_ANGLES.includes(o.angle)
      && (o.angle === "rare" || o.angle === "genre" || o.angle === "trip" ? typeof o.genre === "string" && DIGEST_GENRES.includes(o.genre) : o.genre === undefined)
      && (o.angle !== "trip" || isTrip(o))
      && typeof o.city === "string" && CITIES.includes(o.city) && isCount(o.total)
      && typeof o.title === "string" && o.title.length >= 1 && o.title.length <= 200
      && typeof o.starts_at === "string" && Number.isFinite(Date.parse(o.starts_at)) && typeof o.time_zone === "string";
  }
  if (o.type === "winback") {
    return isDevice(o.token, o.platform)
      && (o.step === 1 || o.step === 2) && typeof o.city === "string" && CITIES.includes(o.city) && isCount(o.total)
      && Array.isArray(o.titles) && o.titles.length >= 1 && o.titles.length <= 2
      && o.titles.every((t) => typeof t === "string" && t.length >= 1 && t.length <= 200);
  }
  return false;
}

// ---- FCM HTTP v1 (Android). Лише data: застосунок сам малює сповіщення своїм каналом і веде на подію.

let fcmToken: { value: string; expires: number } | null = null;

async function fcmAccessToken(): Promise<{ token: string; project: string } | null> {
  const raw = Deno.env.get("FCM_SERVICE_ACCOUNT");
  if (!raw) return null;
  const account = JSON.parse(raw) as { client_email: string; private_key: string; project_id: string; token_uri?: string };
  if (fcmToken && fcmToken.expires > Date.now() + 60_000) return { token: fcmToken.value, project: account.project_id };
  const key = await jose.importPKCS8(account.private_key, "RS256");
  const assertion = await new jose.SignJWT({ scope: "https://www.googleapis.com/auth/firebase.messaging" })
    .setProtectedHeader({ alg: "RS256", typ: "JWT" })
    .setIssuer(account.client_email)
    .setAudience(account.token_uri ?? "https://oauth2.googleapis.com/token")
    .setIssuedAt()
    .setExpirationTime("1h")
    .sign(key);
  const res = await fetch(account.token_uri ?? "https://oauth2.googleapis.com/token", {
    method: "POST",
    signal: AbortSignal.timeout(TIMEOUT_MS),
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({ grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer", assertion }),
  });
  if (!res.ok) throw new Error(`fcm oauth ${res.status}: ${await res.text()}`);
  const body = await res.json() as { access_token: string; expires_in: number };
  fcmToken = { value: body.access_token, expires: Date.now() + body.expires_in * 1000 };
  return { token: body.access_token, project: account.project_id };
}

async function sendFcm(token: string, push: Push): Promise<boolean | "stale"> {
  const auth = await fcmAccessToken();
  if (!auth) { console.warn("FCM_SERVICE_ACCOUNT is not set; skipping android"); return false; }
  const res = await fetch(`https://fcm.googleapis.com/v1/projects/${auth.project}/messages:send`, {
    method: "POST",
    signal: AbortSignal.timeout(TIMEOUT_MS),
    headers: { Authorization: `Bearer ${auth.token}`, "Content-Type": "application/json" },
    body: JSON.stringify({
      message: {
        token,
        // Лише задані поля: FCM приймає в data тільки рядки. Заклад — для пуша про кілька подій.
        data: {
          kind: push.kind, title: push.title, body: push.body, key: push.key,
          ...(push.eventId ? { eventId: push.eventId } : {}), ...(push.placeId ? { placeId: push.placeId } : {}),
          ...(push.artistId ? { artistId: push.artistId } : {}), ...(push.threadId ? { threadId: push.threadId } : {}),
          ...(push.change ? { change: push.change } : {}),
          ...(push.step ? { step: String(push.step) } : {}), ...(push.digestId ? { digestId: push.digestId, angle: push.angle!, period: push.period! } : {}),
          ...(push.trip ? { trip: push.trip, home: push.home!, saturday: push.saturday! } : {}),
        },
        android: { priority: "high" },
      },
    }),
  });
  if (res.ok) return true;
  const text = await res.text();
  // «Мертвий» токен — лише UNREGISTERED або INVALID_ARGUMENT про сам токен. INVALID_ARGUMENT про
  // payload (задовге тіло, не-рядок у data) не привід стерти всі Android-токени за один прохід.
  let code = "", message = "";
  try { const err = JSON.parse(text)?.error; code = err?.details?.find((d: { errorCode?: string }) => d.errorCode)?.errorCode ?? ""; message = err?.message ?? ""; } catch { /* не JSON */ }
  if (res.status === 404 || code === "UNREGISTERED" || (code === "INVALID_ARGUMENT" && /registration token/i.test(message))) return "stale";
  throw new Error(`fcm ${res.status}: ${text}`);
}

// ---- APNs (iOS). Alert-пуш: систему малює сама, тап веде на подію через userInfo.

const APNS_TOKEN = /^[0-9a-f]{64,200}$/i;

let apnsJwt: { value: string; issued: number } | null = null;

async function apnsAuth(): Promise<{ jwt: string; topic: string; host: string } | null> {
  const key = Deno.env.get("APNS_KEY"), keyId = Deno.env.get("APNS_KEY_ID"), teamId = Deno.env.get("APNS_TEAM_ID"), topic = Deno.env.get("APNS_BUNDLE_ID");
  if (!key || !keyId || !teamId || !topic) return null;
  // Apple приймає токен до години; оновлюємо кожні 40 хвилин.
  if (!apnsJwt || Date.now() - apnsJwt.issued > 40 * 60_000) {
    const pk = await jose.importPKCS8(key.replace(/\\n/g, "\n"), "ES256");
    const jwt = await new jose.SignJWT({}).setProtectedHeader({ alg: "ES256", kid: keyId }).setIssuer(teamId).setIssuedAt().sign(pk);
    apnsJwt = { value: jwt, issued: Date.now() };
  }
  // Production за замовчуванням: забутий секрет на проді не має слати TestFlight/App Store-токени в sandbox.
  const sandbox = Deno.env.get("APNS_SANDBOX") === "true";
  return { jwt: apnsJwt.value, topic, host: sandbox ? "https://api.sandbox.push.apple.com" : "https://api.push.apple.com" };
}

async function sendApns(token: string, push: Push): Promise<boolean | "stale" | "forget"> {
  const auth = await apnsAuth();
  if (!auth) { console.warn("APNS_* are not set; skipping ios"); return false; }
  // Токен іде в шлях URL: лише hex, інакше це не токен APNs, а спроба підмінити запит.
  if (!APNS_TOKEN.test(token)) { console.warn("invalid apns token format; skipping"); return false; }
  const res = await fetch(`${auth.host}/3/device/${token}`, {
    method: "POST",
    signal: AbortSignal.timeout(TIMEOUT_MS),
    headers: {
      authorization: `bearer ${auth.jwt}`,
      "apns-topic": auth.topic,
      "apns-push-type": "alert",
      "apns-priority": "10",
      // Зміна події — окрема група: повідомлення чату не має витіснити «подію скасовано». Новіший пуш про
      // ті самі заклади заміняє попередній, крок 2 повернення — крок 1. Розмова з організатором — кожне окремо
      // (id повідомлення): `question:<подія>:<людина>` довший за 64 байти, які дозволяє APNs; групує thread-id.
      "apns-collapse-id": push.kind === "winback" || push.kind === "digest" ? push.kind : push.kind === "question" ? push.key : push.kind === "place" ? `place:${push.placeId}` : push.kind === "artist" ? `artist:${push.artistId}` : EVENT_KINDS.includes(push.kind) ? `${push.eventId}:state` : DECISIONS.includes(push.kind) ? `${push.eventId}:decision` : push.eventId!,
    },
    body: JSON.stringify({
      aps: { alert: { title: push.title, body: push.body }, sound: "default", "thread-id": push.kind === "winback" || push.kind === "digest" ? "digest" : push.kind === "question" ? `question:${push.eventId}:${push.threadId}` : push.eventId ?? (push.artistId ? `artist:${push.artistId}` : `place:${push.placeId}`) },
      kind: push.kind, eventId: push.eventId, placeId: push.placeId, artistId: push.artistId, threadId: push.threadId, change: push.change, step: push.step, digestId: push.digestId, angle: push.angle, period: push.period, trip: push.trip, home: push.home, saturday: push.saturday, key: push.key,
    }),
  });
  if (res.ok) return true;
  const text = await res.text();
  // Лише 410 / Unregistered — токен мертвий. BadDeviceToken означає розбіжність середовищ
  // (sandbox ↔ production): стерти токен тут — втратити справний пристрій через конфіг.
  if (res.status === 410 || text.includes("Unregistered")) return "stale";
  // Пристрій каналу повернення записує будь-хто з публічним ключем, тож фальшивий токен інакше отримував би
  // кожен крок. Забуваємо лише пристрій каналу: push_tokens людини тут не чіпаємо (див. вище про середовища).
  if ((push.kind === "winback" || push.kind === "digest") && text.includes("BadDeviceToken")) return "forget";
  throw new Error(`apns ${res.status}: ${text}`);
}

// ---- Листи (Resend). Лист однаковий для всіх адресатів: у ньому нема нічого особистого, крім адреси.

// Організатору (поріг) — свій лист: кнопка в кабінет і «бо організовуєте».
async function sendMails(db: ReturnType<typeof createClient>, people: string[], push: Push): Promise<{ mailed: number; mail_error?: string }> {
  const mail = mailText((push.mail ?? push.kind) as MailKind, push.eventId!, push.title, push.body, push.who, push.note);
  const letters = (await confirmedEmails(db, people.filter((id) => id !== push.host))).map((to) => ({ to, ...mail }));
  if (push.host && people.includes(push.host)) {
    const hosting = mailText("hosting", push.eventId!, push.title, push.body);
    letters.push(...(await confirmedEmails(db, [push.host])).map((to) => ({ to, ...hosting })));
  }
  return deliver(letters);
}

/** Звіт організатору: кожному свої цифри. Нема чого звітувати (`reportMail` → null) — листа нема. */
async function sendReports(db: ReturnType<typeof createClient>, people: string[]): Promise<{ mailed: number; mail_error?: string }> {
  const letters: { to: string; subject: string; html: string; text: string }[] = [];
  for (let i = 0; i < people.length; i += CONCURRENCY) {
    const batch = await Promise.all(people.slice(i, i + CONCURRENCY).map(async (id) => {
      const [{ data: stats, error }, email] = await Promise.all([db.rpc("organizer_report", { p_user: id }), confirmedEmails(db, [id])]);
      if (error) { console.error("report failed", id.slice(0, 8), error.code); return null; }
      const mail = stats ? reportMail(stats as Report) : null;
      return mail && email[0] ? { to: email[0], ...mail } : null;
    }));
    for (const letter of batch) if (letter) letters.push(letter);
  }
  return deliver(letters);
}

/** Запит на приватну подію: організатору (Reply-To — пошта гостя) і підтвердження гостю. Без пошти гостя не шлемо нічого. */
async function sendServiceRequest(db: ReturnType<typeof createClient>, id: string): Promise<{ mailed: number; mail_error?: string }> {
  const { data: r } = await db.from("service_requests").select("organizer_id,requester_id,service_title,wish_date,people,message,phone").eq("id", id).maybeSingle();
  if (!r) return { mailed: 0 };
  const [{ data: people }, [to], [from]] = await Promise.all([
    db.from("profiles").select("id,display_name").in("id", [r.organizer_id, r.requester_id]),
    confirmedEmails(db, [r.organizer_id]), confirmedEmails(db, [r.requester_id]),
  ]);
  const host = people?.find((p) => p.id === r.organizer_id), guest = people?.find((p) => p.id === r.requester_id);
  if (!host || !guest || !from) return { mailed: 0 };
  const mails = serviceRequestMails({ organizer: host.display_name, requester: guest.display_name, email: from,
    phone: r.phone, wish_date: r.wish_date, people: r.people, message: r.message, service_title: r.service_title });
  return deliver([...(to ? [{ to, reply_to: from, ...mails.organizer }] : []), { to: from, ...mails.requester }]);
}

// Дані листа дає база одним рядком (`night_request_mail`, лише service_role): пошта там уже тільки підтверджена.
async function sendNight(db: ReturnType<typeof createClient>, id: string, decision: boolean): Promise<{ mailed: number; mail_error?: string }> {
  const { data: n } = await db.rpc("night_request_mail", { p_id: id }) as { data: NightMail | null };
  if (!n) return { mailed: 0 };
  if (!decision) return n.owner_email ? deliver([{ to: n.owner_email, ...(n.organizer_email ? { reply_to: n.organizer_email } : {}), ...nightRequestMail(n) }]) : { mailed: 0 };
  if (n.status === "new" || !n.organizer_email) return { mailed: 0 };
  return deliver([{ to: n.organizer_email, ...(n.status === "accepted" && n.owner_email ? { reply_to: n.owner_email } : {}), ...nightDecisionMail(n) }]);
}

// Лише підтверджена пошта: інакше лист піде на чужу адресу, яку хтось вписав при реєстрації.
async function confirmedEmails(db: ReturnType<typeof createClient>, people: string[]): Promise<string[]> {
  const emails: string[] = [];
  for (let i = 0; i < people.length; i += CONCURRENCY) {
    const users = await Promise.all(people.slice(i, i + CONCURRENCY).map((id) => db.auth.admin.getUserById(id)));
    for (const { data } of users) if (data.user?.email && data.user.email_confirmed_at) emails.push(data.user.email);
  }
  return emails;
}

async function deliver(letters: { to: string; subject: string; html: string; text: string; reply_to?: string }[]): Promise<{ mailed: number; mail_error?: string }> {
  if (letters.length === 0) return { mailed: 0 };
  const key = Deno.env.get("RESEND_API_KEY");
  if (!key) { console.warn("RESEND_API_KEY is not set; skipping mail"); return { mailed: 0, mail_error: "RESEND_API_KEY is not set" }; }
  const from = Deno.env.get("MAIL_FROM") || "«Поряд» <noreply@poriad.app>";
  let mailed = 0, failed = 0;
  for (let i = 0; i < letters.length; i += MAIL_BATCH) {
    const batch = letters.slice(i, i + MAIL_BATCH);
    try {
      const res = await fetch("https://api.resend.com/emails/batch", {
        method: "POST",
        signal: AbortSignal.timeout(TIMEOUT_MS),
        headers: { Authorization: `Bearer ${key}`, "Content-Type": "application/json" },
        body: JSON.stringify(batch.map(({ to, subject, html, text, reply_to }) => ({ from, to: [to], subject, html, text, reply_to }))),
      });
      if (res.ok) mailed += batch.length;
      // Без тіла: Resend повторює в помилці адреси.
      else { failed += batch.length; console.error("resend failed", res.status); await res.body?.cancel(); }
    } catch (e) {
      failed += batch.length;
      console.error("resend failed", String(e));
    }
  }
  return failed > 0 ? { mailed, mail_error: `${failed} not sent` } : { mailed };
}

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json" } });
}
