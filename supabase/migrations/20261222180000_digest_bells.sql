-- Дзвоник на тижні (docs/digest-bell.md): людина сама ставить мить дайджесту на одну з 14 зупинок, а не обирає між двома
-- днями. Зупинка 0 — неділя ввечері, 1 — понеділок зранку … 13 — неділя зранку (`DigestBell` у core/domain); дзвоник каже
-- про все до наступного, а без нього — до кінця неділі.
--
-- РОЗГОРТАННЯ: спершу функція `push` (вона вчить нові `kind`), потім ця міграція.

alter table private.devices add column bells integer[]; -- зупинки, щонайбільше дві; null — застосунок планує дайджест сам
update private.devices set bells = (select array_agg(case d when 'weekend' then 8 else 0 end) from unnest(days) d) where days is not null;
drop function public.touch_device(text,text,text,text[],text[],boolean,text[]);
drop function private.touch_device(text,text,text,text[],text[],boolean,text[]);
drop function private.digest_due(text,timestamptz);
alter table private.devices drop column days;
alter table private.digest_sends drop constraint digest_sends_kind_check,
 add constraint digest_sends_kind_check check (kind ~ '^(weekend|weekdays|[0-9]{1,2}(-[0-9]{1,2})?)$');

-- Звідки розповідає дзвоник тижня p_monday: вечірній — із завтра, ранковий — із 13:00 того ж дня. Дзеркало `DigestBell.tells`.
create function private.bell_from(p_bell integer, p_monday date) returns timestamptz language sql immutable set search_path='' as $$
 select (p_monday + p_bell / 2 + case p_bell % 2 when 0 then time '00:00' else time '13:00' end) at time zone 'Europe/Kyiv';
$$;
-- `DigestPeriod.key`.
create function private.bell_period(p_bell integer, p_until integer) returns text language sql immutable set search_path='' as $$
 select case when p_bell = 8 and p_until is null then 'weekend' when p_bell = 0 and p_until = 8 then 'weekdays' else p_bell::text || coalesce('-' || p_until, '') end;
$$;

-- Тіло — з 20261222120000_digest_angles; `days` стали `bells`.
create function private.touch_device(p_token text, p_platform text, p_city text, p_interests text[],
 p_slots text[] default null, p_quiet boolean default null, p_bells integer[] default null) returns boolean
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
 update private.devices set platform = p_platform, city = p_city, interests = v_interests, slots = p_slots, bells = p_bells, quiet = p_quiet, last_seen = now()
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
 insert into private.devices(token, platform, city, interests, slots, bells, quiet) values (p_token, p_platform, p_city, v_interests, p_slots, p_bells, p_quiet)
 on conflict (token) do update set platform = excluded.platform, city = excluded.city, interests = excluded.interests,
  slots = excluded.slots, bells = excluded.bells, quiet = excluded.quiet, last_seen = now();
 return true;
end $$;
create function public.touch_device(p_token text, p_platform text, p_city text, p_interests text[],
 p_slots text[] default null, p_quiet boolean default null, p_bells integer[] default null) returns boolean
language sql security invoker set search_path='' as $$ select private.touch_device(p_token, p_platform, p_city, p_interests, p_slots, p_quiet, p_bells); $$;

-- Тіло — з 20261222120000_digest_angles. Вікно тепер своє в кожного: від дзвоника p_bell до наступного дзвоника людини.
--   select * from private.digest_due(8, '2026-12-24 18:00+02');  -- перегляд наперед
create function private.digest_due(p_bell integer, p_now timestamptz default now())
returns table(token text, platform text, kind text, asleep boolean, holdout boolean, city text, angle text, genre text, total integer, lead uuid, event_ids uuid[])
language sql stable security definer set search_path='' as $$
 with week as (
  -- Вечір неділі каже вже про наступний тиждень.
  select date_trunc('week', p_now at time zone 'Europe/Kyiv')::date + case p_bell when 0 then 7 else 0 end as monday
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
   coalesce(private.bell_from(nxt.bell, week.monday), (week.monday + 7)::timestamp at time zone 'Europe/Kyiv') as t
  from private.devices d cross join week cross join lateral (select min(b) as bell from unnest(d.bells) b where b > p_bell) nxt
  where d.slots is not null and d.city is not null and d.last_seen > p_now - interval '84 days'
   and p_bell = any(d.bells)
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
 select distinct on (s.token) s.token, d.platform, d.kind, d.asleep, d.asleep and abs(pg_catalog.hashtext(s.token)::bigint) % 5 = 0, d.city,
  s.angle, s.genre, s.total, s.ids[1], s.ids
 from sets s join dev d on d.token = s.token
 where s.untold and s.total >= case s.angle when 'rare' then 1 else 3 end
  and (not d.asleep or s.angle in ('rare','near','fresh'))
 order by s.token,
  exists (select 1 from past p where p.token = s.token and p.n = 1 and p.angle = s.angle),
  exists (select 1 from past p where p.token = s.token and p.n <= 3 and p.genre = s.genre),
  array_position(array['rare','near','fresh','genre','city'], s.angle), s.total, s.genre;
$$;

-- О 10:00 і 18:00 за Києвом, щодня: ті самі години, що в локального дайджесту. Годину перевіряє сама функція, тож перехід
-- на зимовий час пуш не зсуває. [p_now] — для тестів.
-- ponytail: один виклик `push` на пристрій і стеля 5000 на дзвоник; далі — пакетами по токенах.
create or replace function private.send_digests(p_now timestamptz default now()) returns integer
language plpgsql security definer set search_path='' as $$
declare v_local timestamp := p_now at time zone 'Europe/Kyiv'; v_day integer := extract(isodow from v_local); v_bell integer; v_row record; v_id uuid; v_sent integer := 0;
begin
 v_bell := case extract(hour from v_local)::integer when 18 then v_day * 2 % 14 when 10 then v_day * 2 - 1 end;
 if v_bell is null then return 0; end if;
 perform pg_catalog.pg_advisory_xact_lock(pg_catalog.hashtextextended('send_digests', 0));
 for v_row in
  select due.*, e.title, e.starts_at, e.time_zone from private.digest_due(v_bell, p_now) due join public.events e on e.id = due.lead limit 5000
 loop
  insert into private.digest_sends(token, kind, angle, genre, lead, event_ids, asleep, holdout, sent_at)
  values (v_row.token, v_row.kind, v_row.angle, v_row.genre, v_row.lead, v_row.event_ids, v_row.asleep, v_row.holdout, p_now) returning id into v_id;
  continue when v_row.holdout;
  perform private.notify_push(jsonb_strip_nulls(jsonb_build_object('type','digest','token',v_row.token,'platform',v_row.platform,'digest_id',v_id,
   'kind',v_row.kind,'angle',v_row.angle,'genre',v_row.genre,'city',v_row.city,'total',v_row.total,
   'title',v_row.title,'starts_at',v_row.starts_at,'time_zone',v_row.time_zone)));
  v_sent := v_sent + 1;
 end loop;
 return v_sent;
end $$;
revoke all on function private.touch_device(text,text,text,text[],text[],boolean,integer[]), public.touch_device(text,text,text,text[],text[],boolean,integer[]),
 private.digest_due(integer,timestamptz), private.send_digests(timestamptz), private.bell_from(integer,date), private.bell_period(integer,integer)
 from public, anon, authenticated;
grant execute on function private.touch_device(text,text,text,text[],text[],boolean,integer[]), public.touch_device(text,text,text,text[],text[],boolean,integer[])
 to anon, authenticated;

-- UTC: 10:00 і 18:00 за Києвом улітку й узимку.
do $$ begin
 if exists (select 1 from pg_extension where extname = 'pg_cron') then
  execute $cron$select cron.schedule('send-digests', '14 7,8,15,16 * * *', 'select private.send_digests()')$cron$;
 end if;
end $$;
