-- «Куди завгодно»: міста поїздок. Події міст `trips_only` з імпорту — лише за посиланням: їх показують тільки поїздки,
-- а всі видачі й пуші вже поважають `events.link_only` (20261203120000). Повторний запуск безпечний.

create table if not exists private.trip_cities (
 city text primary key,
 to_form text not null,
 in_form text not null,
 from_form text not null,
 latitude double precision not null,
 longitude double precision not null,
 stations integer[] not null,
 booking_code integer,
 trips_only boolean not null
);
revoke all on private.trip_cities from public, anon, authenticated;

insert into private.trip_cities (city, to_form, in_form, from_form, latitude, longitude, stations, booking_code, trips_only) values
 ('Київ', 'до Києва', 'у Києві', 'з Києва', 50.4501, 30.5234, '{22000}', 2200001, false),
 ('Львів', 'до Львова', 'у Львові', 'зі Львова', 49.8397, 24.0297, '{23200}', 2218000, false),
 ('Одеса', 'до Одеси', 'в Одесі', 'з Одеси', 46.4825, 30.7233, '{23600}', 2208001, false),
 ('Харків', 'до Харкова', 'у Харкові', 'з Харкова', 49.9935, 36.2304, '{22100}', 2204001, false),
 ('Дніпро', 'до Дніпра', 'у Дніпрі', 'з Дніпра', 48.4647, 35.0462, '{22700}', 2210700, false),
 ('Вінниця', 'до Вінниці', 'у Вінниці', 'з Вінниці', 49.2328, 28.4810, '{22200}', null, true),
 ('Івано-Франківськ', 'до Івано-Франківська', 'в Івано-Франківську', 'з Івано-Франківська', 48.9226, 24.7111, '{23000}', 2218200, true),
 ('Чернівці', 'до Чернівців', 'у Чернівцях', 'з Чернівців', 48.2921, 25.9358, '{23500}', null, true),
 ('Тернопіль', 'до Тернополя', 'у Тернополі', 'з Тернополя', 49.5535, 25.5948, '{23300}', null, true),
 ('Луцьк', 'до Луцька', 'у Луцьку', 'з Луцька', 50.7472, 25.3254, '{23060}', null, true),
 ('Рівне', 'до Рівного', 'у Рівному', 'з Рівного', 50.6199, 26.2516, '{23400}', null, true),
 ('Ужгород', 'до Ужгорода', 'в Ужгороді', 'з Ужгорода', 48.6208, 22.2879, '{20095}', null, true),
 ('Хмельницький', 'до Хмельницького', 'у Хмельницькому', 'з Хмельницького', 49.4230, 26.9871, '{22300}', null, true),
 ('Житомир', 'до Житомира', 'у Житомирі', 'з Житомира', 50.2547, 28.6587, '{22400}', null, true),
 ('Полтава', 'до Полтави', 'у Полтаві', 'з Полтави', 49.5883, 34.5514, '{22590,22580}', null, true),
 ('Черкаси', 'до Черкас', 'у Черкасах', 'з Черкас', 49.4444, 32.0598, '{23340}', null, true)
on conflict (city) do update set to_form = excluded.to_form, in_form = excluded.in_form, from_form = excluded.from_form,
 latitude = excluded.latitude, longitude = excluded.longitude, stations = excluded.stations,
 booking_code = excluded.booking_code, trips_only = excluded.trips_only;

insert into public.city_curfews (city, starts, ends)
select city, '00:00', '05:00' from private.trip_cities where trips_only
on conflict (city) do nothing;

-- Тригер, а не правка імпорту: upsert `private.ingest_offers` про позначку не знає й переписує місто.
create or replace function private.trip_city_link_only() returns trigger
language plpgsql security definer set search_path='' as $$
begin
 if exists (select 1 from private.trip_cities t where t.city = new.city and t.trips_only) then
  new.link_only := true;
 elsif tg_op = 'UPDATE' then
  -- Джерело виправило місто: подію знову видно. Інших причин ховати імпорт нема.
  if exists (select 1 from private.trip_cities t where t.city = old.city and t.trips_only) then
   new.link_only := false;
  end if;
 end if;
 return new;
end $$;
revoke all on function private.trip_city_link_only() from public, anon, authenticated;

drop trigger if exists events_trip_city on public.events;
create trigger events_trip_city before insert or update of city, origin on public.events
 for each row when (new.origin = 'import') execute function private.trip_city_link_only();

update public.events e set link_only = true
from private.trip_cities t
where t.city = e.city and t.trips_only and e.origin = 'import' and not e.link_only;

-- Тіло — з 20261202130000_find_places_aliases. Без названого міста пошук «Ваш заклад» у кабінеті не показує майданчиків міст
-- лише для поїздок: афіші там нема, і сторінка закладу обіцяла б те, чого не буде. З названим містом — як і було.
create or replace function private.find_places(p_text text, p_city text) returns jsonb language plpgsql stable security definer set search_path='' as $$
declare q text := nullif(btrim(p_text), ''); k text; kt text;
begin
 if q is null or length(q) < 2 then return '[]'::jsonb; end if;
 if length(q) > 120 then raise exception 'INVALID_SEARCH_TEXT' using errcode='22023'; end if;
 k := nullif(private.artist_key(q), ''); kt := nullif(private.artist_key(coalesce(private.search_translit(q), '')), '');
 return coalesce((select jsonb_agg(jsonb_strip_nulls(jsonb_build_object('id',t.id,'name',t.name,'city',t.city,'address',t.address,
   'taken', case when t.taken then true end)) order by t.rank, t.name)
  from (select p.id, p.name, p.city, p.address, p.owner_id is not null and p.owner_id <> auth.uid() as taken,
         case when lower(p.name) like lower(q) || '%' then 0 else 1 end as rank
        from public.places p
        where (p.city = p_city or p_city is null and p.city not in (select t.city from private.trip_cities t where t.trips_only))
          and (p.name ilike '%' || q || '%' or p.name ilike '%' || private.search_translit(q) || '%'
            or (p.latitude, p.longitude) in (select v.latitude, v.longitude from public.venues v
              where v.source = 'manual' and (v.norm_name like '%' || k || '%' or v.norm_name like '%' || kt || '%')))
        order by rank, p.name limit 8) t), '[]'::jsonb);
end $$;
