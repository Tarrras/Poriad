-- Дайджест із сервера з різними приводами (docs/digest-angles.md). Сервер обирає людині один привід на тиждень: рідкісне
-- в її жанрі, поруч із її місцями, нове, відколи заходила, один жанр або, коли нічого кращого, усе місто. І памʼятає, що
-- вже слав: та сама подія не буває головною двічі, привід і жанр чергуються.
--
-- Старі застосунки планують дайджест самі: `slots` у них null, сервер їм його не шле, і для них лишається `winback`.
--
-- РОЗГОРТАННЯ: спершу функція `push` (вона вчить `digest`), потім ця міграція.

alter table private.devices
 add column slots text[],   -- вільний час, `TimeSlot.key`; null — застосунок планує дайджест сам
 add column days text[],    -- про що слати: 'weekend' (четвер), 'weekdays' (понеділок); обирає людина
 add column quiet boolean;  -- тихий дозвіл iOS: сповіщення лягає в Центр без банера

create table private.digest_sends (
 id uuid primary key default gen_random_uuid(), -- іде в пуш; за ним застосунок питає набір
 token text not null references private.devices(token) on delete cascade,
 kind text not null check (kind in ('weekend','weekdays')),
 angle text not null check (angle in ('rare','near','fresh','genre','city')),
 genre text,
 lead uuid references public.events(id) on delete set null,
 event_ids uuid[] not null,
 asleep boolean not null,                       -- не заходила 28 днів на мить відправки: потім `last_seen` уже інший
 holdout boolean not null,                      -- true — не надсилали, лише облік контрольної групи сплячих
 sent_at timestamptz not null default now(),
 opened_at timestamptz,
 back_at timestamptz                            -- перше відкриття застосунку за 7 днів, з пуша чи ні
);
create index digest_sends_token_idx on private.digest_sends(token, sent_at desc);
create index digest_sends_lead_idx on private.digest_sends(lead);
revoke all on private.digest_sends from public, anon, authenticated;

-- ───────────────────────────────────────────── клієнт

-- True — пристрій записано: лише тоді застосунок віддає дайджест серверу. Нові параметри — нова сигнатура, тож стара видаляється: дві перевантажені PostgREST не розрізнить. Випущені
-- застосунки кличуть без них. Тіло — з 20261112120000_cinema_category; додано `slots`, `days`, `quiet` і `back_at`.
drop function public.touch_device(text, text, text, text[]);
drop function private.touch_device(text, text, text, text[]);
create function private.touch_device(p_token text, p_platform text, p_city text, p_interests text[],
 p_slots text[] default null, p_quiet boolean default null, p_days text[] default null) returns boolean
language plpgsql security definer set search_path='' as $$
declare v_interests text[] := coalesce(p_interests, '{}');
 -- nullif: у сесії після запиту PostgREST налаштування лишається порожнім рядком, а не null.
 v_ip text := nullif(nullif(current_setting('request.headers', true), '')::json->>'cf-connecting-ip', '');
begin
 if p_platform is null or p_platform not in ('android','ios') then raise exception 'INVALID_PLATFORM' using errcode='22023'; end if;
 -- Межа повтору в регулярних виразах Postgres — 255, тож довжину FCM-токена міряємо окремо.
 if p_token is null or (p_platform = 'ios' and p_token !~ '^[0-9a-f]{64}$')
   or (p_platform = 'android' and (p_token !~ '^[A-Za-z0-9_:-]+$' or length(p_token) not between 100 and 4096)) then
  raise exception 'INVALID_TOKEN' using errcode='22023';
 end if;
 if p_city is not null and p_city not in ('Київ','Харків','Одеса','Дніпро','Львів') then raise exception 'INVALID_CITY' using errcode='22023'; end if;
 if cardinality(v_interests) > 12 or array_position(v_interests, null) is not null or not v_interests <@ array['music','sport','art','food','games',
   'outdoors','social','comedy','kids','tours','conference','cinema'] then
  raise exception 'INVALID_INTERESTS' using errcode='22023';
 end if;
 if cardinality(p_slots) > 4 or array_position(p_slots, null) is not null
   or not p_slots <@ array['weekday_day','weekday_evening','weekend_day','weekend_evening'] then
  raise exception 'INVALID_SLOTS' using errcode='22023';
 end if;
 if cardinality(p_days) > 2 or array_position(p_days, null) is not null or not p_days <@ array['weekend','weekdays'] then
  raise exception 'INVALID_DAYS' using errcode='22023';
 end if;
 update private.digest_sends set back_at = now() where token = p_token and back_at is null and sent_at > now() - interval '7 days';
 update private.devices set platform = p_platform, city = p_city, interests = v_interests, slots = p_slots, days = p_days, quiet = p_quiet, last_seen = now()
  where token = p_token;
 if found then return true; end if;
 if v_ip is not null then
  delete from private.device_ips where ip = v_ip and at < now() - interval '1 hour';
  if (select count(*) from private.device_ips where ip = v_ip) >= 60 then
   raise warning 'touch_device: too many new devices from one address, not stored';
   return false;
  end if;
  insert into private.device_ips(ip) values (v_ip);
 end if;
 if (select count(*) from private.devices) >= 100000 then
  raise warning 'touch_device: devices ceiling reached, new device not stored';
  return false;
 end if;
 insert into private.devices(token, platform, city, interests, slots, days, quiet) values (p_token, p_platform, p_city, v_interests, p_slots, p_days, p_quiet)
 on conflict (token) do update set platform = excluded.platform, city = excluded.city, interests = excluded.interests,
  slots = excluded.slots, days = excluded.days, quiet = excluded.quiet, last_seen = now();
 return true;
end $$;
create function public.touch_device(p_token text, p_platform text, p_city text, p_interests text[],
 p_slots text[] default null, p_quiet boolean default null, p_days text[] default null) returns boolean
language sql security invoker set search_path='' as $$ select private.touch_device(p_token, p_platform, p_city, p_interests, p_slots, p_quiet, p_days); $$;

-- Набір із пуша: «Підбірка» показує рівно ті події, які він порахував. `id` не вгадати, і в наборі лише публічна афіша,
-- тож досить публічного ключа. Заодно це й облік відкриттів.
create function private.digest_set(p_id uuid) returns jsonb language sql volatile security definer set search_path='' as $$
 update private.digest_sends s set opened_at = coalesce(s.opened_at, now()) where s.id = p_id and not s.holdout
 returning jsonb_strip_nulls(jsonb_build_object('kind', s.kind, 'angle', s.angle, 'genre', s.genre, 'lead', s.lead, 'event_ids', s.event_ids));
$$;
create function public.digest_set(p_id uuid) returns jsonb language sql volatile security invoker set search_path='' as $$
 select private.digest_set(p_id);
$$;
revoke all on function private.touch_device(text,text,text,text[],text[],boolean,text[]), public.touch_device(text,text,text,text[],text[],boolean,text[]),
 private.digest_set(uuid), public.digest_set(uuid) from public, anon, authenticated;
grant execute on function private.touch_device(text,text,text,text[],text[],boolean,text[]), public.touch_device(text,text,text,text[],text[],boolean,text[]),
 private.digest_set(uuid), public.digest_set(uuid) to anon, authenticated;

-- ───────────────────────────────────────────── вибір

-- Кому, з яким приводом і яким набором. Нічого не пише, тож це й перегляд наперед:
--   select * from private.digest_due('weekend', '2026-12-24 18:00+02');
--
-- Приводи за силою: `rare` — у вибраному жанрі до 6 подій на місяць, тож досить і однієї; `near` — у «Моїх місцях»;
-- `fresh` — зʼявилось, відколи людина заходила (не давніше 14 днів); `genre` — один жанр у вікні; `city` — усе вікно.
-- Решті треба хоч три події. Головна в наборі — ще не названа, від людей, не прокат, із найрідшого жанру; не раніше ніж
-- за три години після пуша. «Нового» — щонайбільше 12: понад сотня подій — це вже афіша, а не добірка. Спершу — інший привід, ніж минулого разу, і жанр, якого не було в трьох останніх.
-- Сплячим (28–84 дні) — лише сильні приводи й не частіше разу на два тижні; кожен пʼятий із них — контрольна група.
-- Вікна й слоти — дзеркало `DigestRules` (core/domain).
create function private.digest_due(p_kind text, p_now timestamptz default now())
returns table(token text, platform text, asleep boolean, holdout boolean, city text, angle text, genre text, total integer, lead uuid, event_ids uuid[])
language sql stable security definer set search_path='' as $$
 with day as (
  select l.d + (12 - extract(isodow from l.d)::integer) % 7 as friday from (select (p_now at time zone 'Europe/Kyiv')::date as d) l
 ), win as (
  select case p_kind when 'weekend' then (friday + time '17:00') at time zone 'Europe/Kyiv' else p_now end as f,
   case p_kind when 'weekend' then (friday + 3)::timestamp at time zone 'Europe/Kyiv' else (friday + time '17:00') at time zone 'Europe/Kyiv' end as t
  from day
 ), pool as materialized (
  -- Прокат із кількох сеансів — одна подія `k`; супутники «Шукаю компанію» — не окремі події.
  select e.id, e.city, lower(btrim(e.title)) as k, e.category, e.starts_at, e.origin, e.location,
   e.starts_at >= win.f and e.starts_at < win.t as inside,
   case when l.dow >= 6 then 'weekend_' else 'weekday_' end || case when l.hour >= 17 then 'evening' else 'day' end as slot,
   l.dow = 5 and l.hour >= 17 as friday,
   count(*) over same as sessions, min(e.created_at) over same as born
  from public.events e cross join win
  cross join lateral (select extract(isodow from e.starts_at at time zone e.time_zone) as dow, extract(hour from e.starts_at at time zone e.time_zone) as hour) l
  where e.status = 'published' and e.companion_of is null and e.city is not null
   and e.title !~ '18 ?\+' -- віку гостя не знаємо, а `min_age` в афіші завжди типовий
   and e.starts_at > p_now + interval '3 hours' and e.starts_at < p_now + interval '30 days'
   and private.is_listed(e.starts_at, e.ends_at, e.title)
   and private.is_discoverable(e.origin, e.import_status, e.quality, e.link_only)
   and (e.organizer_id is null or private.account_active(e.organizer_id))
  window same as (partition by e.city, lower(btrim(e.title)))
 ), supply as (
  select p.city, p.category, count(distinct p.k) as n from pool p group by 1, 2
 ), dev as materialized (
  select d.token, d.platform, d.city, d.interests, d.slots, d.last_seen, d.last_seen <= p_now - interval '28 days' as asleep
  from private.devices d
  where d.slots is not null and d.city is not null and d.last_seen > p_now - interval '84 days'
   and p_kind = any(d.days)
   and not exists (select 1 from private.digest_sends s where s.token = d.token
    and s.sent_at > p_now - case when d.last_seen <= p_now - interval '28 days' then interval '13 days' else interval '2 days' end)
 ), fit as materialized (
  select d.token, p.id, p.k, p.category, p.starts_at, p.origin, p.sessions, p.inside,
   p.category = any(d.interests) as mine, cardinality(d.interests) = 0 as any_taste,
   p.sessions <= 2 and s.n <= 6 as rare, s.n as supply,
   p.born > greatest(d.last_seen, p_now - interval '14 days') as fresh
  from dev d join pool p on p.city = d.city join supply s on s.city = p.city and s.category = p.category
  where (p.category not in ('kids','cinema') or p.category = any(d.interests))
   -- Слотів цього вікна не обрано: на вихідних годиться все, у будні — вечори.
   and (p.slot = any(d.slots) or case p_kind when 'weekend' then p.friday or not d.slots && array['weekend_day','weekend_evening']
    else p.slot = 'weekday_evening' and not d.slots && array['weekday_day','weekday_evening'] end)
 ), near as (
  select distinct z.token, p.id from dev d join private.zone_areas z on z.token = d.token
  join pool p on p.city = d.city and p.inside and gis.st_covers(z.area, p.location)
 ), cand as (
  select f.*, 'rare' as angle, f.category as genre from fit f where f.mine and f.rare
  union all select f.*, 'near', null from fit f join near n on n.token = f.token and n.id = f.id
  union all select f.*, 'fresh', null from fit f where f.mine and f.fresh
  union all select f.*, 'genre', f.category from fit f where f.inside and (f.mine or f.any_taste)
  union all select f.*, 'city', null from fit f where f.inside
 ), led as (
  select distinct s.token, lower(btrim(e.title)) as k from private.digest_sends s join public.events e on e.id = s.lead
  where s.sent_at > p_now - interval '60 days'
 ), uniq as (
  select distinct on (c.token, c.angle, c.genre, c.k) c.*,
   exists (select 1 from led l where l.token = c.token and l.k = c.k) as told
  from cand c order by c.token, c.angle, c.genre, c.k, c.starts_at, c.id
 ), turns as (
  -- По черзі з кожного жанру: інакше перша дюжина «нового» була б самим театром.
  select u.*, row_number() over (partition by u.token, u.angle, u.genre, u.category
   order by u.told, u.origin <> 'community', u.sessions > 1, u.starts_at, u.id) as turn from uniq u
 ), whole as (
  select u.token, u.angle, u.genre, bool_or(not u.told) as untold,
   array_agg(u.id order by u.told, u.turn, u.origin <> 'community', u.sessions > 1, u.supply, u.starts_at, u.id) as ids
  from turns u group by u.token, u.angle, u.genre
 ), sets as (
  select w.token, w.angle, w.genre, w.untold, cut.ids, cardinality(cut.ids) as total
  from whole w cross join lateral (select case w.angle when 'fresh' then w.ids[1:12] else w.ids end as ids) cut
 ), past as (
  select s.token, s.angle, s.genre, row_number() over (partition by s.token order by s.sent_at desc) as n from private.digest_sends s
 )
 select distinct on (s.token) s.token, d.platform, d.asleep, d.asleep and abs(pg_catalog.hashtext(s.token)::bigint) % 5 = 0, d.city,
  s.angle, s.genre, s.total, s.ids[1], s.ids
 from sets s join dev d on d.token = s.token
 where s.untold and s.total >= case s.angle when 'rare' then 1 else 3 end
  and (not d.asleep or s.angle in ('rare','near','fresh'))
 order by s.token,
  exists (select 1 from past p where p.token = s.token and p.n = 1 and p.angle = s.angle),
  exists (select 1 from past p where p.token = s.token and p.n <= 3 and p.genre = s.genre),
  array_position(array['rare','near','fresh','genre','city'], s.angle), s.total, s.genre;
$$;

-- Четвер, 18:00 за Києвом — про вихідні, понеділок, 17:00 — про будні: ті самі години, що в локального дайджесту.
-- Годину перевіряє сама функція, тож перехід на зимовий час пуш не зсуває. [p_now] — для тестів.
-- ponytail: один виклик `push` на пристрій і стеля 5000, як у `send_winbacks`; далі — пакетами по токенах.
create function private.send_digests(p_now timestamptz default now()) returns integer
language plpgsql security definer set search_path='' as $$
declare v_local timestamp := p_now at time zone 'Europe/Kyiv'; v_kind text; v_row record; v_id uuid; v_sent integer := 0;
begin
 v_kind := case when extract(isodow from v_local) = 4 and extract(hour from v_local) = 18 then 'weekend'
  when extract(isodow from v_local) = 1 and extract(hour from v_local) = 17 then 'weekdays' end;
 if v_kind is null then return 0; end if;
 perform pg_catalog.pg_advisory_xact_lock(pg_catalog.hashtextextended('send_digests', 0));
 for v_row in
  select due.*, e.title, e.starts_at, e.time_zone from private.digest_due(v_kind, p_now) due join public.events e on e.id = due.lead limit 5000
 loop
  insert into private.digest_sends(token, kind, angle, genre, lead, event_ids, asleep, holdout, sent_at)
  values (v_row.token, v_kind, v_row.angle, v_row.genre, v_row.lead, v_row.event_ids, v_row.asleep, v_row.holdout, p_now) returning id into v_id;
  continue when v_row.holdout;
  perform private.notify_push(jsonb_strip_nulls(jsonb_build_object('type','digest','token',v_row.token,'platform',v_row.platform,'digest_id',v_id,
   'kind',v_kind,'angle',v_row.angle,'genre',v_row.genre,'city',v_row.city,'total',v_row.total,
   'title',v_row.title,'starts_at',v_row.starts_at,'time_zone',v_row.time_zone)));
  v_sent := v_sent + 1;
 end loop;
 return v_sent;
end $$;
revoke all on function private.digest_due(text,timestamptz), private.send_digests(timestamptz) from public, anon, authenticated;

-- Кому сервер шле дайджест, тому `winback` не потрібен: сплячих веде `digest_due`. Тіло — з 20261030140000_guest_winback.
create or replace function private.winback_due(p_now timestamptz default now())
returns table(token text, platform text, step smallint, holdout boolean, city text, interests text[])
language sql stable security definer set search_path='' as $$
 select d.token, d.platform, w.step, abs(hashtext(d.token)::bigint) % 5 = 0, d.city, d.interests
 from private.devices d
 cross join lateral (select case
   when d.last_seen <= p_now - interval '28 days' and d.last_seen > p_now - interval '35 days' then 1
   when d.last_seen <= p_now - interval '56 days' and d.last_seen > p_now - interval '63 days' then 2
  end::smallint as step) w
 where w.step is not null and d.slots is null
  and not exists (select 1 from private.winback_sends s where s.token = d.token and s.step = w.step and s.sent_at > d.last_seen);
$$;

do $$ begin
 if exists (select 1 from pg_extension where extname = 'pg_cron') then
  execute $cron$select cron.schedule('send-digests', '14 * * * 1,4', 'select private.send_digests()')$cron$;
 end if;
end $$;
