-- «Поїхати» в артистів (дизайн «Куди завгодно», «Входи», п. 3; docs/artist-radar.md). `artist_radar` отримує дім поїздок
-- `p_home` і віддає `trip` — найближчу дату артиста, яка складається в поїздку. `radar_events` не чіпаємо: з неї йдуть
-- пуші, а міста лише для поїздок мають бути тільки в рядку «Поки не у вашому місті». Повторний запуск безпечний.

-- Одна сигнатура: з двома PostgREST не знав би, яку кликати на старий виклик із двома параметрами.
drop function if exists public.artist_radar(uuid[], text);
create or replace function public.artist_radar(p_ids uuid[], p_city text, p_home text default null)
returns jsonb language plpgsql stable security definer set search_path='' as $$
declare v_ids uuid[] := coalesce(p_ids, '{}');
begin
 if cardinality(v_ids) > 200 then raise exception 'INVALID_ARTISTS' using errcode='22023'; end if;
 if cardinality(v_ids) = 0 then return '[]'::jsonb; end if;
 return coalesce((
  with ev as (select * from private.radar_events(v_ids)),
  -- `ev` і ще події міст лише для поїздок: там вони «лише за посиланням», тому позначку знімаємо тільки з них — решта
  -- таких подій прихована навмисно.
  away as materialized (
   select x.artist_id, x.event_id as id, x.city, x.starts_at from ev x
   union all
   select ea.artist_id, e.id, e.city, e.starts_at
   from private.trip_cities t
   join public.events e on e.city = t.city
   join public.event_artists ea on ea.event_id = e.id
   where t.trips_only and ea.artist_id = any(v_ids) and e.origin = 'import' and e.link_only and e.status = 'published'
    and e.companion_of is null and private.is_listed(e.starts_at, e.ends_at, e.title)
    and private.is_discoverable(e.origin, e.import_status, e.quality, false)
  ),
  -- Вихідні, на які вистачає розкладу (36 днів — `DAYS` у tools/timetable/crawl.py), і лише з датами цих артистів.
  -- Нема таких чи дім не з 16 міст — `trip_matches` не кличемо взагалі.
  weekends as (
   select d.day - (extract(isodow from d.day)::integer - 6) as saturday, array_agg(distinct a.id) as ids
   from away a
   cross join lateral (select (a.starts_at at time zone 'Europe/Kyiv')::date as day) d
   where extract(isodow from d.day) >= 6 and d.day <= (now() at time zone 'Europe/Kyiv')::date + 36
    and exists (select 1 from private.trip_cities t where t.city = p_home)
   group by 1
  ),
  -- Раз на вихідні з усіма подіями, а не на кожного артиста.
  trips as materialized (
   select m.lead from weekends w cross join lateral private.trip_matches(p_home, w.saturday, '{}', w.ids) m
  )
  select jsonb_agg(jsonb_strip_nulls(jsonb_build_object(
   'id', a.id, 'name', a.name, 'kind', a.kind,
   'next', (select jsonb_build_object('id', x.event_id, 'title', x.title, 'starts_at', greatest(x.starts_at, now()), 'time_zone', x.time_zone, 'category', x.category)
            from ev x where x.artist_id = a.id and x.city = p_city order by x.starts_at, x.event_id limit 1),
   'in_city', (select count(distinct lower(btrim(x.title)) || '|' || coalesce(x.place_id::text, ''))
               from ev x where x.artist_id = a.id and x.city = p_city),
   'elsewhere', (select jsonb_agg(jsonb_build_object('city', c.city, 'starts_at', c.first_at) order by c.first_at)
                 from (select x.city, min(greatest(x.starts_at, now())) as first_at from away x
                       where x.artist_id = a.id and x.city is distinct from p_city and x.city is not null
                       group by x.city order by min(x.starts_at) limit 3) c),
   'trip', (select jsonb_build_object('id', x.id, 'city', x.city, 'starts_at', x.starts_at) from away x
            where x.artist_id = a.id and x.id in (select t.lead from trips t) order by x.starts_at, x.id limit 1)
  )) order by a.name)
  from public.artists a where a.id = any(v_ids)), '[]'::jsonb);
end $$;
revoke all on function public.artist_radar(uuid[], text, text) from public;
grant execute on function public.artist_radar(uuid[], text, text) to anon, authenticated;
