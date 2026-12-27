-- «Куди завгодно»: подія, прямий потяг до неї й потяг назад (дизайн docs/superpowers/specs/2026-12-24-kudy-zavhodno-design.md,
-- розділ «Підбір»; огляд — docs/code/how-it-works.md). Усі правила — в одній функції `private.trip_matches`: з неї беруть
-- екран, рядок артиста й «Підбірка». Час вона бере лише з `p_now`: `now()` стоїть тільки в обгортках `public.*`.
-- Повторний запуск безпечний.

drop function if exists private.in_curfew(text, timestamptz);

-- Без `p_events` — найкраща поїздка кожного міста, лише «заради цього їдуть» (trip = 2). З `p_events` — рядок на кожну з
-- цих подій, хоч який у неї відбір; решта правил та сама. Рядки йдуть у порядку показу, `in_city` — місце події в її місті.
create or replace function private.trip_matches(p_home text, p_saturday date, p_interests text[] default '{}', p_events uuid[] default null,
 p_now timestamptz default now())
returns table(city text, lead uuid, spares uuid[], loaded_at timestamptz,
 out_departs timestamptz, out_arrives timestamptz, out_number text, out_fast boolean,
 night_departs timestamptz, night_arrives timestamptz, night_number text, night_fast boolean, night_same_day boolean,
 sunday_departs timestamptz, sunday_arrives timestamptz, sunday_number text, sunday_fast boolean, sunday_same_day boolean, in_city bigint)
language sql stable set search_path='' as $$
 with w as (
  select (p_saturday - 1 + time '17:00') at time zone 'Europe/Kyiv' as out_from,
   (p_saturday + time '11:00') at time zone 'Europe/Kyiv' as first_start,
   (p_saturday + 1 + time '00:00') at time zone 'Europe/Kyiv' as sunday,
   (p_saturday + 1 + time '01:30') at time zone 'Europe/Kyiv' as night_until,
   (p_saturday + 1 + time '14:00') at time zone 'Europe/Kyiv' as last_start,
   (p_saturday + 2 + time '00:00') at time zone 'Europe/Kyiv' as monday,
   (p_saturday + 2 + time '01:30') at time zone 'Europe/Kyiv' as back_until,
   (p_saturday + 2 + time '08:00') at time zone 'Europe/Kyiv' as home_by,
   -- Запас біля комендантської: дорога на вокзал після неї й дорога з вокзалу до неї.
   interval '30 minutes' as to_station, interval '15 minutes' as from_station
 ), curfews as materialized (
  -- `open_for` — година початку, відлічена від кінця комендантської. Від кінця рахуємо й потяги: тоді однаково, починається
  -- вона до півночі чи після. Міста без рядка тут нема, і перевірки нижче дають null: ні комендантської, ні запасу.
  select c.city, c.ends::interval as ends, c.starts - c.ends::interval as open_for from public.city_curfews c
 ), routes as materialized (
  select t.city, least(o.loaded_at, b.loaded_at) as loaded_at,
   (p_saturday + 1 + coalesce(c.ends + w.to_station, '05:00')) at time zone 'Europe/Kyiv' as morning,
   c.ends, c.open_for - w.from_station as arrive_by
  from w cross join private.trip_cities t
  join private.train_routes o on o.from_city = p_home and o.to_city = t.city
  join private.train_routes b on b.from_city = t.city and b.to_city = p_home
  left join curfews c on c.city = t.city
  where least(o.loaded_at, b.loaded_at) >= p_now - interval '7 days'
 ), outs as materialized (
  select r.city, t.departs_at, t.arrives_at, t.number, t.fast
  from w cross join routes r join private.train_runs t on t.from_city = p_home and t.to_city = r.city
  left join curfews h on h.city = p_home
  where t.departs_at >= w.out_from and t.departs_at > p_now and t.arrives_at < w.last_start
   and ((t.departs_at at time zone 'Europe/Kyiv')::time - h.ends >= w.to_station and (t.departs_at at time zone 'Europe/Kyiv')::time - h.ends < h.open_for) is not false
   and ((t.arrives_at at time zone 'Europe/Kyiv')::time - r.ends <= r.arrive_by) is not false
 ), backs as materialized (
  -- Чекати потяг уночі можна до 01:30, і в суботу, і в неділю; після того — аж уранці.
  select r.city, t.departs_at, t.arrives_at, t.number, t.fast
  from w cross join routes r join private.train_runs t on t.from_city = r.city and t.to_city = p_home
  left join curfews h on h.city = p_home
  where t.departs_at > w.first_start and t.departs_at <= w.back_until and t.arrives_at <= w.home_by
   and (t.departs_at <= w.night_until or t.departs_at >= r.morning)
   and ((t.arrives_at at time zone 'Europe/Kyiv')::time - h.ends <= h.open_for - w.from_station) is not false
 ), home as materialized (
  -- Що є вдома. Минулі події мають import_status 'stale', і вони теж рахуються; зняті й зведені копії — 'withdrawn'.
  select h.id, h.starts_at, private.title_key(h.title) as key
  from w join public.events h on h.starts_at between w.first_start - interval '60 days' and w.last_start + interval '60 days'
  where h.city = p_home and h.status = 'published' and h.import_status is distinct from 'withdrawn'
 ), fit as materialized (
  -- `link_only` навмисно false: події міст лише для поїздок ховає саме ця позначка. Відбір міг застаріти після зміни
  -- події, тому дитяче, кіно й «18+» перевіряємо тут.
  select e.id, e.city, e.starts_at, e.starts_at >= w.sunday as on_sunday, e.trip, private.title_key(e.title) as key,
   coalesce(e.category = any(p_interests), false) as mine
  from w join public.events e on e.starts_at between w.first_start and w.last_start
  where e.origin = 'import' and e.status = 'published' and private.is_discoverable(e.origin, e.import_status, e.quality, false)
   and (e.trip >= 1 or e.id = any(p_events)) and e.city in (select r.city from routes r)
   and e.category not in ('kids', 'cinema') and e.title !~ '18 ?\+'
   and not exists (select 1 from home h where h.key = private.title_key(e.title) and h.starts_at between e.starts_at - interval '60 days' and e.starts_at + interval '60 days')
   and not exists (select 1 from public.event_artists a join public.event_artists ha on ha.artist_id = a.artist_id join home h on h.id = ha.event_id
    where a.event_id = e.id and h.starts_at between e.starts_at - interval '60 days' and e.starts_at + interval '60 days')
 ), trips as (
  -- Кінець події — початок плюс 3 години (`ends_at` в імпорті здебільшого типовий), і ще година до потяга.
  select f.*, r.loaded_at, o.departs_at as out_departs, o.arrives_at as out_arrives, o.number as out_number, o.fast as out_fast,
   n.departs_at as night_departs, n.arrives_at as night_arrives, n.number as night_number, n.fast as night_fast, n.departs_at <= d.day_over as night_same_day,
   s.departs_at as sunday_departs, s.arrives_at as sunday_arrives, s.number as sunday_number, s.fast as sunday_fast, s.departs_at <= d.day_over as sunday_same_day
  from w cross join fit f join routes r on r.city = f.city
  cross join lateral (select b.* from outs b where b.city = f.city and b.arrives_at <= f.starts_at - interval '2 hours'
   order by b.departs_at desc, b.arrives_at limit 1) o
  cross join lateral (select ((o.arrives_at at time zone 'Europe/Kyiv')::date + 1 + time '01:30') at time zone 'Europe/Kyiv' as day_over) d
  -- Нічний — той, що раніше вдома, а не той, що раніше виїжджає: повільний потяг може виїхати першим і приїхати на 9 годин
  -- пізніше. Після недільної події потяг один, за тим самим правилом; у який стовпець він піде, вирішує день прибуття.
  left join lateral (select b.* from backs b where b.city = f.city and b.departs_at >= f.starts_at + interval '4 hours' and (f.on_sunday or b.departs_at <= w.night_until)
   order by b.arrives_at, b.departs_at desc limit 1) n on not f.on_sunday or n.arrives_at >= w.monday
  left join lateral (select b.* from backs b where b.city = f.city and b.departs_at >= f.starts_at + interval '4 hours' and (f.on_sunday or b.departs_at > w.night_until)
   order by case when f.on_sunday then b.arrives_at end, b.arrives_at < w.monday desc, b.departs_at desc, b.arrives_at limit 1) s on not f.on_sunday or s.arrives_at < w.monday
  where (case when p_events is null then f.trip = 2 else f.id = any(p_events) end) and coalesce(n.departs_at, s.departs_at) is not null
 ), best as (
  -- Міста між собою — за дорогою, а в одному місті вечірня подія (від 17:00) важливіша за коротшу дорогу: до ранкової
  -- вистави часто швидший потяг, і вона ховала б вечір, заради якого їдуть.
  select t.*, row_number() over (order by t.mine desc, h.same_day desc, h.ride, t.city, t.starts_at, t.id) as place,
   row_number() over (partition by t.city order by t.mine desc, h.same_day desc, h.evening desc, h.ride, t.starts_at, t.id) as in_city
  from trips t cross join lateral (select coalesce(t.night_same_day, false) or coalesce(t.sunday_same_day, false) as same_day,
   (t.starts_at at time zone 'Europe/Kyiv')::time >= '17:00' as evening, t.out_arrives - t.out_departs as ride) h
 )
 select b.city, b.id,
  -- Запасна має встигати на ті самі потяги: на обидва назад, бо людина ще може перемкнути. Інший сеанс тієї ж вистави — не запасна.
  array(select x.id from (select distinct on (f.key) f.* from fit f where f.city = b.city and f.trip >= 1 and f.key <> b.key
     and f.starts_at >= b.out_arrives + interval '2 hours' and f.starts_at + interval '4 hours' <= least(b.night_departs, b.sunday_departs)
     order by f.key, f.trip desc, f.starts_at, f.id) x
   order by x.trip desc, x.mine desc, x.starts_at, x.id limit 2),
  b.loaded_at, b.out_departs, b.out_arrives, b.out_number, b.out_fast,
  b.night_departs, b.night_arrives, b.night_number, b.night_fast, b.night_same_day,
  b.sunday_departs, b.sunday_arrives, b.sunday_number, b.sunday_fast, b.sunday_same_day, b.in_city
 from best b where p_events is not null or b.in_city = 1
 order by b.place;
$$;

-- Пошук УЗ із заповненими станціями й датою. Коди продажу інші, ніж у розкладі; поки коду нема — просто сайт.
create or replace function private.uz_url(p_from text, p_to text, p_day date) returns text
language sql stable set search_path='' as $$
 select 'https://booking.uz.gov.ua/' || coalesce((select format('search-trips/%s/%s/list?startDate=%s', a.booking_code, b.booking_code, to_char(p_day, 'YYYY-MM-DD'))
  from private.trip_cities a, private.trip_cities b
  where a.city = p_from and b.city = p_to and a.booking_code is not null and b.booking_code is not null), '');
$$;

create or replace function private.trip_city_json(p_city text) returns jsonb
language sql stable set search_path='' as $$
 select jsonb_build_object('city', t.city, 'to', t.to_form, 'in', t.in_form, 'from', t.from_form, 'latitude', t.latitude, 'longitude', t.longitude)
 from private.trip_cities t where t.city = p_city;
$$;

create or replace function private.trip_event_json(p_id uuid) returns jsonb
language sql stable set search_path='' as $$
 select jsonb_build_object('id', e.id, 'title', e.title, 'category', e.category, 'starts_at', e.starts_at, 'place', coalesce(p.name, e.address),
  'image_url', e.image_url, 'price_from', nullif(ceil(e.price_min)::integer, 0), 'free', coalesce(e.is_free, false), 'why', e.trip_why)
 from public.events e left join public.places p on p.id = e.place_id where e.id = p_id;
$$;

-- Продаж відкривають за 20 днів до виїзду; `sale_from` є, лише поки він закритий. Ціна живе 90 днів, для Інтерсіті — своя.
create or replace function private.train_json(p_from text, p_to text, p_departs timestamptz, p_arrives timestamptz, p_number text, p_fast boolean,
 p_now timestamptz) returns jsonb
language sql stable set search_path='' as $$
 select jsonb_build_object('number', p_number, 'departs_at', p_departs, 'arrives_at', p_arrives, 'fast', p_fast, 'url', private.uz_url(p_from, p_to, d.day),
  'sale_from', case when d.day - 20 > d.today then d.day - 20 end,
  'fare', (select f.price from private.train_fares f where f.city_a = least(p_from, p_to) and f.city_b = greatest(p_from, p_to) and f.fast = p_fast
   and f.checked_on >= d.today - 90))
 from (select (p_departs at time zone 'Europe/Kyiv')::date as day, (p_now at time zone 'Europe/Kyiv')::date as today) d;
$$;

create or replace function private.trips_json(p_home text, p_saturday date, p_interests text[], p_events uuid[], p_now timestamptz) returns jsonb
language sql stable set search_path='' as $$
 select coalesce(jsonb_agg(jsonb_build_object(
  'home', private.trip_city_json(p_home), 'city', private.trip_city_json(m.city), 'event', private.trip_event_json(m.lead),
  'out', private.train_json(p_home, m.city, m.out_departs, m.out_arrives, m.out_number, m.out_fast, p_now),
  'backs', (select jsonb_agg(jsonb_build_object('kind', b.kind, 'same_day', b.same_day,
     'run', private.train_json(m.city, p_home, b.departs, b.arrives, b.number, b.fast, p_now)) order by b.departs)
    from (values ('night', m.night_departs, m.night_arrives, m.night_number, m.night_fast, m.night_same_day),
     ('sunday', m.sunday_departs, m.sunday_arrives, m.sunday_number, m.sunday_fast, m.sunday_same_day)) b(kind, departs, arrives, number, fast, same_day)
    where b.departs is not null),
  'spares', coalesce((select jsonb_agg(private.trip_event_json(s.id) order by s.n) from unnest(m.spares) with ordinality s(id, n)), '[]'),
  'timetable', (m.loaded_at at time zone 'Europe/Kyiv')::date) order by m.ordinality), '[]')
 from private.trip_matches(p_home, p_saturday, p_interests, p_events, p_now) with ordinality m;
$$;

-- Чотири вихідні від сьогодні за Києвом; у неділю — вже від наступних.
create or replace function private.trip_board(p_home text, p_interests text[], p_now timestamptz) returns jsonb
language sql stable set search_path='' as $$
 select jsonb_build_object('home', private.trip_city_json(p_home),
  'cities', (select jsonb_agg(private.trip_city_json(t.city) order by t.trips_only, t.city) from private.trip_cities t),
  'weekends', (select jsonb_agg(jsonb_build_object('saturday', s.day, 'trips', private.trips_json(p_home, s.day, p_interests, null, p_now)) order by s.day)
   from (select d.today + (13 - extract(isodow from d.today)::integer) % 7 + 7 * i as day
    from (select (p_now at time zone 'Europe/Kyiv')::date as today) d, generate_series(0, 3) i) s));
$$;

revoke all on function private.trip_matches(text, date, text[], uuid[], timestamptz), private.uz_url(text, text, date),
 private.trip_city_json(text), private.trip_event_json(uuid), private.train_json(text, text, timestamptz, timestamptz, text, boolean, timestamptz),
 private.trips_json(text, date, text[], uuid[], timestamptz), private.trip_board(text, text[], timestamptz) from public, anon, authenticated;

-- ---- RPC

create or replace function public.trips(p_home text, p_interests text[] default '{}') returns jsonb
language plpgsql stable security definer set search_path='' set statement_timeout='8s' as $$
declare v_interests text[] := coalesce(p_interests, '{}');
begin
 if not exists (select 1 from private.trip_cities t where t.city = p_home) then raise exception 'INVALID_CITY' using errcode='22023'; end if;
 if array_ndims(v_interests) > 1 or cardinality(v_interests) > 12 or exists (select 1 from unnest(v_interests) x where x is null) then raise exception 'INVALID_INTERESTS' using errcode='22023'; end if;
 return private.trip_board(p_home, v_interests, now());
end $$;

-- Одна поїздка на вже обрану подію (артист, пуш); null — не складається.
create or replace function public.trip(p_home text, p_event_id uuid) returns jsonb
language plpgsql stable security definer set search_path='' as $$
declare v_event uuid := private.live_event_id(p_event_id); v_day date;
begin
 if not exists (select 1 from private.trip_cities t where t.city = p_home) then raise exception 'INVALID_CITY' using errcode='22023'; end if;
 select (e.starts_at at time zone 'Europe/Kyiv')::date into v_day from public.events e where e.id = v_event;
 -- Остання субота до дня події: будній день у вікно тих вихідних не потрапить.
 return private.trips_json(p_home, v_day - (extract(isodow from v_day)::integer + 1) % 7, '{}', array[v_event], now())->0;
end $$;

-- Чи ще в силі збережені поїздки. Обхід бачить 36 днів від свого дня: це DAYS у tools/timetable/crawl.py, міняти разом.
-- Поза ними, за розкладом, старшим за 7 діб, і там, де обхід пропустив незрозумілий рядок (`skipped`), «нема в базі» не
-- означає «нема». Скасування й перенос від розкладу не залежать.
-- Стан події — той самий, що на її картці (`private.event_client_state`): два екрани не мають казати різне. «Не знайшли в
-- продажу» — мʼяка примітка, яка нічого не прибирає, тож іде після переносу й зниклого потяга: вона не сміє їх сховати.
-- УЗ часто зсуває прибуття на кілька хвилин: до 30 хвилин — той самий потяг, інакше картка збрехала б, що його нема.
create or replace function public.check_trips(p_trips jsonb) returns jsonb
language plpgsql stable security definer set search_path='' as $$
begin
 if p_trips is null or jsonb_typeof(p_trips) <> 'array' or jsonb_array_length(p_trips) > 20
  or exists (select 1 from jsonb_to_recordset(p_trips) as r(id uuid, starts_at timestamptz, home text, city text,
   out_departs timestamptz, out_arrives timestamptz, back_departs timestamptz, back_arrives timestamptz) where not (r is not null)) then
  raise exception 'INVALID_TRIPS' using errcode='22023';
 end if;
 return coalesce((select jsonb_agg(jsonb_build_object('id', r.id, 'state', case
   when e.status <> 'published' or c.state = 'cancelled' then 'cancelled'
   when c.state = 'postponed' then 'postponed'
   when e.starts_at <> r.starts_at or e.city <> r.city then 'moved'
   when d.known = 2 and d.gone is not null then d.gone
   when e.id is null or e.import_status = 'withdrawn' or c.state = 'unknown' then 'off_sale'
   when d.known < 2 or not d.found then 'unknown'
   else 'ok' end))
  from jsonb_to_recordset(p_trips) as r(id uuid, starts_at timestamptz, home text, city text,
   out_departs timestamptz, out_arrives timestamptz, back_departs timestamptz, back_arrives timestamptz)
  left join public.events e on e.id = private.live_event_id(r.id) and e.origin = 'import'
  cross join lateral private.event_client_state(e.id, e.origin, e.starts_at, e.import_status) c
  cross join lateral (select count(*) as known, bool_and(f.found) as found, max(x.gone) filter (where not f.found and t.skipped = 0) as gone
   from (values ('out_gone', r.home, r.city, r.out_departs, r.out_arrives), ('back_gone', r.city, r.home, r.back_departs, r.back_arrives)) x(gone, from_city, to_city, departs, arrives)
   join private.train_routes t on t.from_city = x.from_city and t.to_city = x.to_city and t.loaded_at >= now() - interval '7 days'
    and (x.departs at time zone 'Europe/Kyiv')::date - (t.loaded_at at time zone 'Europe/Kyiv')::date between 0 and 36
   cross join lateral (select exists (select 1 from private.train_runs u where u.from_city = x.from_city and u.to_city = x.to_city and u.departs_at = x.departs
    and u.arrives_at between x.arrives - interval '30 minutes' and x.arrives + interval '30 minutes') as found) f) d), '[]');
exception when data_exception then
 raise exception 'INVALID_TRIPS' using errcode='22023';
end $$;

revoke all on function public.trips(text, text[]), public.trip(text, uuid), public.check_trips(jsonb) from public, anon, authenticated;
grant execute on function public.trips(text, text[]), public.trip(text, uuid), public.check_trips(jsonb) to anon, authenticated;
