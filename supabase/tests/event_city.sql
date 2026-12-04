-- Запускати адміністратором бази. Усе відкочується. Місто події латиницею біля нашого міста — його назва (events_city).
begin;

select set_config('test.host', gen_random_uuid()::text, true);
insert into auth.users(id, email, raw_user_meta_data)
values (current_setting('test.host')::uuid, 'poruch-city-' || current_setting('test.host') || '@example.invalid',
  jsonb_build_object('display_name', 'C', 'birth_date', '1990-01-01'));
insert into public.event_sources(slug, name, kind, base_url) values ('test_event_city', 'Test', 'manual', 'https://example.invalid');

create function pg_temp.add(p_city text, p_lat double precision, p_lon double precision) returns uuid language sql as $$
  insert into public.events(id, organizer_id, title, description, category, city, address, latitude, longitude, starts_at, ends_at,
    time_zone, capacity)
  values (gen_random_uuid(), current_setting('test.host')::uuid, 'Перевірка міста', 'Опис для перевірки міста', 'social', p_city, 'Вулиця, 1',
    p_lat, p_lon, now() + interval '2 days', now() + interval '2 days 3 hours', 'Europe/Kyiv', 10)
  returning id;
$$;
create function pg_temp.city(p_id uuid) returns text language sql as $$ select city from public.events where id = p_id $$;

do $$
declare
  odesa uuid := pg_temp.add('Odesa', 46.4846, 30.7326);
  kyiv uuid := pg_temp.add('Kyiv', 50.4321, 30.5432);
  irpin uuid := pg_temp.add('Ірпінь', 50.5218, 30.2506);
  london uuid := pg_temp.add('London', 51.5074, -0.1278);
  far uuid := pg_temp.add('Poltava', 49.5883, 34.5514);
  imported uuid;
begin
  assert pg_temp.city(odesa) = 'Одеса', 'Odesa → Одеса';
  assert pg_temp.city(kyiv) = 'Київ', 'Kyiv → Київ';
  assert pg_temp.city(irpin) = 'Ірпінь', 'кирилицю не чіпаємо, навіть біля Києва';
  assert pg_temp.city(london) = 'London', 'далеко від наших міст — як є';
  assert pg_temp.city(far) = 'Poltava', 'не наше місто — як є';

  -- Стара збірка править подію: латиниця знову стає назвою міста.
  update public.events set city = 'Kyiv' where id = odesa;
  assert pg_temp.city(odesa) = 'Одеса', 'правка: за координатами, а не за словом';

  -- Імпорт має власні назви міст — його не чіпаємо.
  insert into public.events(id, title, description, category, city, address, latitude, longitude, starts_at, ends_at, time_zone, origin,
    source_id, source_uid, import_status)
  values (gen_random_uuid(), 'Афіша', 'Опис афіші', 'social', 'Odesa', 'Вулиця, 1', 46.4846, 30.7326, now() + interval '2 days',
    now() + interval '2 days 3 hours', 'Europe/Kyiv', 'import', (select id from public.event_sources where slug = 'test_event_city'),
    'test-city-1', 'live')
  returning id into imported;
  assert pg_temp.city(imported) = 'Odesa', 'імпорт як є';
end $$;

rollback;
