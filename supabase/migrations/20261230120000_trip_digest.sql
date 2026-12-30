-- Привід `trip` у «Підбірці» (docs/digest-angles.md): поїздка потягом на вихідні, на які УЗ щойно відкрила продаж. Пріоритет
-- перед рештою приводів, раз на 14 днів, ніколи двічі про ту саму подію. Лише пристроям зі `trips`: старі збірки
-- відкрити поїздку з пуша не вміють. Повторний запуск безпечний.
--
-- РОЗГОРТАННЯ: спершу функція `push` (вона вчить `trip`; деплой з `--no-verify-jwt`), потім ця міграція.
--
-- Номер — після 20261228182000, 20261228183000 і 20261228190000: ті латають `digest_due` і `touch_device`, а тут їхні тіла
-- повні, з тими самими латками. Нова латка цих функцій у `main` — перенести й сюди, інакше ця міграція її затре.

alter table private.devices add column if not exists trips boolean not null default false; -- збірка вміє відкрити поїздку з пуша, і дім поїздок — це `city`
alter table private.digest_sends add column if not exists saturday date; -- лише в `trip`: про які вихідні
alter table private.digest_sends drop constraint if exists digest_sends_angle_check,
 add constraint digest_sends_angle_check check (angle in ('rare','near','fresh','genre','city','trip'));

-- Новий параметр — нова сигнатура: дві перевантажені PostgREST не розрізнить.
drop function if exists public.touch_device(text,text,text,text[],text[],boolean,integer[]);
drop function if exists private.touch_device(text,text,text,text[],text[],boolean,integer[]);
drop function if exists private.digest_due(integer,timestamptz);

-- Тіло — з 20261222180000_digest_bells і 20261228183000_device_limits (межі гостьових пристроїв); додано `trips`.
create or replace function private.touch_device(p_token text, p_platform text, p_city text, p_interests text[],
 p_slots text[] default null, p_quiet boolean default null, p_bells integer[] default null, p_trips boolean default false) returns boolean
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
 if cardinality(p_bells) > 2 or array_position(p_bells, null) is not null or not p_bells <@ array[0,1,2,3,4,5,6,7,8,9,10,11,12,13] then
  raise exception 'INVALID_BELLS' using errcode='22023';
 end if;
 update private.digest_sends set back_at = now() where token = p_token and back_at is null and sent_at > now() - interval '7 days';
 update private.devices set platform = p_platform, city = p_city, interests = v_interests, slots = p_slots, bells = p_bells, quiet = p_quiet, trips = coalesce(p_trips, false), last_seen = now()
  where token = p_token;
 if found then return true; end if;
 if v_ip is not null then
  delete from private.device_ips where ip = v_ip and at < now() - interval '1 hour';
  if (select count(*) from private.device_ips where ip = v_ip) >= 300 then
   raise warning 'touch_device: too many new devices from one address, not stored';
   return false;
  end if;
  insert into private.device_ips(ip) values (v_ip);
 end if;
 if private.rows_about('private.devices') >= private.device_ceiling() then
  raise warning 'touch_device: devices ceiling reached, new device not stored';
  return false;
 end if;
 insert into private.devices(token, platform, city, interests, slots, bells, quiet, trips)
 values (p_token, p_platform, p_city, v_interests, p_slots, p_bells, p_quiet, coalesce(p_trips, false))
 on conflict (token) do update set platform = excluded.platform, city = excluded.city, interests = excluded.interests,
  slots = excluded.slots, bells = excluded.bells, quiet = excluded.quiet, trips = excluded.trips, last_seen = now();
 return true;
end $$;
create or replace function public.touch_device(p_token text, p_platform text, p_city text, p_interests text[],
 p_slots text[] default null, p_quiet boolean default null, p_bells integer[] default null, p_trips boolean default false) returns boolean
language sql security invoker set search_path='' as $$ select private.touch_device(p_token, p_platform, p_city, p_interests, p_slots, p_quiet, p_bells, p_trips); $$;

-- Тіло — з 20261222180000_digest_bells і 20261228182000_digest_batches (порція з `run_digests`); додано `roads` і `ride`.
-- Для пристроїв без `trips` вибір той самий. `enable_nestloop = off` — з 20261228190000_digest_joins: без нього час росте з
-- квадратом кількості пристроїв, і порція на 1000 не вкладається у 120 с (supabase/tests/digest_batches.sql).
--   select * from private.digest_due(8, '2026-12-24 18:00+02');  -- перегляд наперед
create function private.digest_due(p_bell integer, p_now timestamptz default now())
returns table(token text, platform text, kind text, asleep boolean, holdout boolean, city text, angle text, genre text, total integer, lead uuid, event_ids uuid[],
 saturday date, out_departs timestamptz, back text)
language sql stable security definer set search_path='' set enable_nestloop = off as $$
 with week as (
  -- Вечір неділі каже вже про наступний тиждень. `today + 18`: УЗ продає на 20 днів наперед (як у `private.train_json`),
  -- і в продажу має бути вже й понеділок тих вихідних; звідти — назад до суботи.
  select date_trunc('week', n.today)::date + case p_bell when 0 then 7 else 0 end as monday, n.today,
   n.today + 18 - (extract(isodow from n.today + 18)::integer + 1) % 7 as saturday
  from (select (p_now at time zone 'Europe/Kyiv')::date as today) n
 ), pool as materialized (
  -- Прокат із кількох сеансів — одна подія `k`; супутники «Шукаю компанію» — не окремі події.
  select e.id, e.city, lower(btrim(e.title)) as k, e.category, e.starts_at, e.origin, e.location,
   case when l.dow >= 6 then 'weekend_' else 'weekday_' end || case when l.hour >= 17 then 'evening' else 'day' end as slot,
   l.dow = 5 and l.hour >= 17 as friday,
   count(*) over same as sessions, min(e.created_at) over same as born
  from public.events e
  cross join lateral (select extract(isodow from e.starts_at at time zone e.time_zone) as dow, extract(hour from e.starts_at at time zone e.time_zone) as hour) l
  where e.status = 'published' and e.companion_of is null and e.city is not null
   and e.title !~ '18 ?\+' -- віку гостя не знаємо, а `min_age` в афіші завжди типовий
   and e.starts_at >= date_trunc('hour', p_now) + interval '3 hours' and e.starts_at < p_now + interval '30 days'
   and private.is_listed(e.starts_at, e.ends_at, e.title)
   and private.is_discoverable(e.origin, e.import_status, e.quality, e.link_only)
   and (e.organizer_id is null or private.account_active(e.organizer_id))
  window same as (partition by e.city, lower(btrim(e.title)))
 ), supply as (
  select p.city, p.category, count(distinct p.k) as n from pool p group by 1, 2
 ), dev as materialized (
  select d.token, d.platform, d.city, d.interests, d.slots, d.last_seen, d.last_seen <= p_now - interval '28 days' as asleep,
   private.bell_period(p_bell, nxt.bell) as kind, private.bell_from(p_bell, week.monday) as f,
   coalesce(private.bell_from(nxt.bell, week.monday), (week.monday + 7)::timestamp at time zone 'Europe/Kyiv') as t,
   -- За київськими днями, а не годинами: крон приходить із похибкою, а між двома четвергами буває й перехід на літній час.
   d.trips and not exists (select 1 from private.digest_sends s where s.token = d.token and s.angle = 'trip'
    and (s.sent_at at time zone 'Europe/Kyiv')::date > week.today - 14) as rides
  from private.devices d cross join week cross join lateral (select min(b) as bell from unnest(d.bells) b where b > p_bell) nxt
  where d.slots is not null and d.city is not null and d.last_seen > p_now - interval '84 days'
   and p_bell = any(d.bells)
   -- Порція з `run_digests`; поза ним (перегляд, тести) межі порожні — рахуємо всіх.
   and d.token > coalesce(current_setting('digest.after', true), '')
   and (coalesce(current_setting('digest.upto', true), '') = '' or d.token <= current_setting('digest.upto', true))
   and not exists (select 1 from private.digest_sends s where s.token = d.token
    and s.sent_at > p_now - case when d.last_seen <= p_now - interval '28 days' then interval '13 days' else interval '6 hours' end)
 ), fit as materialized (
  select d.token, p.id, p.k, p.category, p.starts_at, p.origin, p.sessions, p.starts_at >= d.f and p.starts_at < d.t as inside,
   p.category = any(d.interests) as mine, cardinality(d.interests) = 0 as any_taste,
   p.sessions <= 2 and s.n <= 6 as rare, s.n as supply,
   p.born > greatest(d.last_seen, p_now - interval '14 days') as fresh
  from dev d join pool p on p.city = d.city join supply s on s.city = p.city and s.category = p.category
  where (p.category not in ('kids','cinema') or p.category = any(d.interests))
   -- Про цю частину тижня людина нічого не казала: на вихідних годиться все, у будні — вечори. Пʼятничний — уже вихідні.
   and (p.slot = any(d.slots) or p.slot like 'weekend%' and not d.slots && array['weekend_day','weekend_evening']
    or p.slot = 'weekday_evening' and (p.friday or not 'weekday_day' = any(d.slots)))
 ), near as (
  select distinct z.token, p.id from dev d join private.zone_areas z on z.token = d.token
  join pool p on p.city = d.city and p.starts_at >= d.f and p.starts_at < d.t and gis.st_covers(z.area, p.location)
 ), cand as (
  select f.*, 'rare' as angle, f.category as genre from fit f where f.mine and f.rare
  union all select f.*, 'near', null from fit f join near n on n.token = f.token and n.id = f.id
  union all select f.*, 'fresh', null from fit f where f.mine and f.fresh
  union all select f.*, 'genre', f.category from fit f where f.inside and (f.mine or f.any_taste)
  union all select f.*, 'city', null from fit f where f.inside
 ), led as (
  select s.token, lower(btrim(e.title)) as k, max(s.sent_at) as at from private.digest_sends s join public.events e on e.id = s.lead group by 1, 2
 ), uniq as (
  select distinct on (c.token, c.angle, c.genre, c.k) c.*,
   exists (select 1 from led l where l.token = c.token and l.k = c.k and l.at > p_now - interval '60 days') as told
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
 ), roads as materialized (
  -- Раз на місто, і лише коли є кому їхати. Події названо поіменно: без списку функція дала б одну на місто, і жанр людини
  -- сховався б за кращою подією. Порожній список, а не null: null — це «найкраща кожного міста».
  select h.city as home, m.city, m.in_city, m.lead, m.out_departs, m.night_departs, m.sunday_departs, m.ordinality as place
  from (select distinct d.city from dev d where d.rides) h cross join week w
  cross join lateral private.trip_matches(h.city, w.saturday, '{}', array(select e.id from public.events e where e.trip = 2
   and e.starts_at >= w.saturday::timestamp at time zone 'Europe/Kyiv' and e.starts_at < (w.saturday + 2)::timestamp at time zone 'Europe/Kyiv'), p_now) with ordinality m
 ), ride as (
  -- Вільний час — правило `fit`. Ніколи двічі про ту саму подію, хоч під іншим написанням: назви — за `title_key`, як у
  -- `trip_matches`, а не за `k`. Порядок — як на дошці: спершу найкраща для людини в кожному місті, потім саме місто.
  select distinct on (x.token) x.* from (select distinct on (d.token, r.city) d.token, r.place, r.lead, e.category as genre, r.out_departs,
   -- Дзеркало `TripRules.backWhen`: «night» — лише місце в перемикачі, а слово — за справжнім виїздом.
   case when b.at is null then case extract(isodow from s.at) when 1 then 'monday_night' else 'sunday' end
    when extract(hour from b.at) >= 21 or extract(hour from b.at) < 5 then 'night'
    when extract(isodow from b.at) = 6 then 'saturday' else 'sunday' end as back
  from dev d join roads r on r.home = d.city join public.events e on e.id = r.lead
  cross join lateral (select case when extract(hour from e.starts_at at time zone 'Europe/Kyiv') >= 17 then 'weekend_evening' else 'weekend_day' end as slot) l
  cross join lateral (select r.night_departs at time zone 'Europe/Kyiv' as at) b
  cross join lateral (select r.sunday_departs at time zone 'Europe/Kyiv' as at) s
  where d.rides and (cardinality(d.interests) = 0 or e.category = any(d.interests))
   and (l.slot = any(d.slots) or not d.slots && array['weekend_day','weekend_evening'])
   and not exists (select 1 from private.digest_sends h join public.events o on o.id = h.lead
    where h.token = d.token and private.title_key(o.title) = private.title_key(e.title))
  order by d.token, r.city, r.in_city) x order by x.token, x.place
 ), past as (
  select s.token, s.angle, s.genre, row_number() over (partition by s.token order by s.sent_at desc) as n from private.digest_sends s
 )
 select distinct on (s.token) s.token, d.platform, d.kind, d.asleep, d.asleep and abs(pg_catalog.hashtext(s.token)::bigint) % 5 = 0, d.city,
  s.angle, s.genre, s.total, s.ids[1], s.ids, case s.angle when 'trip' then week.saturday end, s.out_departs, s.back
 from (select sets.*, null::timestamptz as out_departs, null as back from sets
  union all select r.token, 'trip', r.genre, true, array[r.lead], 1, r.out_departs, r.back from ride r) s
 cross join week join dev d on d.token = s.token
 where s.untold and s.total >= case when s.angle in ('trip','rare') then 1 else 3 end
  and (not d.asleep or s.angle in ('trip','rare','near','fresh'))
 order by s.token, s.angle <> 'trip',
  exists (select 1 from past p where p.token = s.token and p.n = 1 and p.angle = s.angle),
  exists (select 1 from past p where p.token = s.token and p.n <= 3 and p.genre = s.genre),
  array_position(array['rare','near','fresh','genre','city'], s.angle), s.total, s.genre;
$$;

-- Тіло — з 20261222180000_digest_bells; додано поля поїздки.
create or replace function private.send_digests(p_now timestamptz default now()) returns integer
language plpgsql security definer set search_path='' as $$
declare v_local timestamp := p_now at time zone 'Europe/Kyiv'; v_day integer := extract(isodow from v_local); v_bell integer; v_row record; v_id uuid; v_sent integer := 0;
begin
 v_bell := case extract(hour from v_local)::integer when 18 then v_day * 2 % 14 when 10 then v_day * 2 - 1 end;
 if v_bell is null then return 0; end if;
 perform pg_catalog.pg_advisory_xact_lock(pg_catalog.hashtextextended('send_digests', 0));
 for v_row in
  select due.*, e.title, e.starts_at, e.time_zone, case due.angle when 'trip' then e.city end as to_city from private.digest_due(v_bell, p_now) due join public.events e on e.id = due.lead limit 5000
 loop
  insert into private.digest_sends(token, kind, angle, genre, lead, event_ids, saturday, asleep, holdout, sent_at)
  values (v_row.token, v_row.kind, v_row.angle, v_row.genre, v_row.lead, v_row.event_ids, v_row.saturday, v_row.asleep, v_row.holdout, p_now) returning id into v_id;
  continue when v_row.holdout;
  perform private.notify_push(jsonb_strip_nulls(jsonb_build_object('type','digest','token',v_row.token,'platform',v_row.platform,'digest_id',v_id,
   'kind',v_row.kind,'angle',v_row.angle,'genre',v_row.genre,'city',v_row.city,'total',v_row.total,
   'title',v_row.title,'starts_at',v_row.starts_at,'time_zone',v_row.time_zone,
   'to_city',v_row.to_city,'saturday',v_row.saturday,'out_departs',v_row.out_departs,'back',v_row.back,
   'lead',case v_row.angle when 'trip' then v_row.lead end)));
  v_sent := v_sent + 1;
 end loop;
 return v_sent;
end $$;
revoke all on function private.touch_device(text,text,text,text[],text[],boolean,integer[],boolean), public.touch_device(text,text,text,text[],text[],boolean,integer[],boolean),
 private.digest_due(integer,timestamptz), private.send_digests(timestamptz) from public, anon, authenticated;
grant execute on function private.touch_device(text,text,text,text[],text[],boolean,integer[],boolean), public.touch_device(text,text,text,text[],text[],boolean,integer[],boolean) to anon, authenticated;
