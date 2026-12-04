-- Місто події латиницею → наше місто за координатами (docs/code/data.md, «Photon»).
-- Застосунки до 1.5.2 питали Photon мовою телефона: англійський iPhone писав «Odesa», «Kyiv». Комендантська, пуші й
-- радар шукають за назвою міста, тож такі події їх не отримували. Старі збірки ще довго будуть у людей — база
-- виправляє сама.

-- ponytail: той самий список і ті самі 25 км, що HomeLocation.covered / around у core/domain. Нове місто — в обидва.
create or replace function private.covered_city(p_lat double precision, p_lon double precision)
returns text language sql immutable set search_path = '' as $$
  select city from (
    select c.city, 2 * 6371 * asin(sqrt(power(sin(radians(p_lat - c.lat) / 2), 2)
      + cos(radians(c.lat)) * cos(radians(p_lat)) * power(sin(radians(p_lon - c.lon) / 2), 2))) km
    from (values ('Київ', 50.4501, 30.5234), ('Харків', 49.9935, 36.2304), ('Одеса', 46.4825, 30.7233),
      ('Дніпро', 48.4647, 35.0462), ('Львів', 49.8397, 24.0297)) c(city, lat, lon)
  ) d where km <= 25 order by km limit 1;
$$;

create or replace function private.event_city() returns trigger language plpgsql set search_path = '' as $$
begin
  -- Лише латиниця: «Ірпінь» біля Києва лишається Ірпенем, «London» — Лондоном.
  if new.city !~ '[А-Яа-яІіЇїЄєҐґ]' then
    new.city := coalesce(private.covered_city(new.latitude, new.longitude), new.city);
  end if;
  return new;
end $$;

drop trigger if exists events_city on public.events;
create trigger events_city before insert or update of city, latitude, longitude on public.events
  for each row when (new.origin <> 'import') execute function private.event_city();

-- Те, що вже записалось (prod 03.12: 4 «Odesa», 2 «Kyiv») і стара заглушка «Поруч зі мною» з місцем у Києві.
update public.events set city = private.covered_city(latitude, longitude)
where origin <> 'import' and (city !~ '[А-Яа-яІіЇїЄєҐґ]' or city = 'Поруч зі мною')
  and private.covered_city(latitude, longitude) is not null;
