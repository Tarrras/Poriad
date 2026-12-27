-- Запускати адміністратором бази. Усе відкочується. Поїздки на вихідні (20261225130000, дизайн «Куди завгодно», розділ
-- «Підбір»): рядок на кожне правило. Правила беруть час лише з `p_now`, тож годинник тут сталий: четвер 24.12.2037, 12:00,
-- а субота — 09.01.2038 (ті самі дні тижня, що 24.12.2026 і 09.01.2027). У ті роки на dev нема ні справжніх подій, ні
-- рейсів, тому подій, які саме пише імпорт, тест не чіпає й не замикає (до відкату тримає лише рядки розкладу). Лише обгортки `public.*` живуть справжнім `now()` — вони в кінці.
begin;

create function pg_temp.thu() returns timestamptz language sql immutable as $$ select timestamptz '2037-12-24 12:00+02' $$;
-- '09 08:37' — субота 9 січня 2038, 08:37 за Києвом; 08 — пʼятниця, 10 — неділя, 11 — понеділок. З місяцем — '03-27 08:37'.
create function pg_temp.at(p text) returns timestamptz language sql immutable as $$
 select ('2038-' || case when length(p) = 8 then '01-' else '' end || p)::timestamp at time zone 'Europe/Kyiv' $$;

insert into public.event_sources(slug, name, kind, base_url) values ('test_trips', 'Test', 'manual', 'https://example.invalid');
create function pg_temp.src() returns uuid language sql stable as $$ select id from public.event_sources where slug = 'test_trips' $$;
insert into private.train_routes (from_city, to_city, loaded_at, runs)
select a.city, b.city, pg_temp.thu() - interval '1 day', 1 from private.trip_cities a join private.trip_cities b on a.city <> b.city
on conflict (from_city, to_city) do update set loaded_at = excluded.loaded_at, skipped = 0;

create function pg_temp.run(p_from text, p_to text, p_departs text, p_arrives text, p_number text default '1', p_fast boolean default false)
returns void language sql as $$
 insert into private.train_runs (from_city, to_city, departs_at, arrives_at, number, fast)
 values (p_from, p_to, pg_temp.at(p_departs), pg_temp.at(p_arrives), p_number, p_fast) $$;
create function pg_temp.ev(p_title text, p_city text, p_at timestamptz, p_trip integer default 2, p_category text default 'music')
returns uuid language sql as $$
 insert into public.events (id, title, description, category, city, address, latitude, longitude, starts_at, ends_at, time_zone,
  origin, source_id, source_uid, import_status, quality, trip)
 values (gen_random_uuid(), p_title, '', p_category, p_city, 'Buoy, 1', -41.1, -31.1, p_at, p_at + interval '2 hours', 'Europe/Kyiv',
  'import', pg_temp.src(), gen_random_uuid()::text, 'live', 0.9, p_trip) returning id $$;
create function pg_temp.id(p_title text) returns uuid language sql stable as $$
 select id from public.events where source_id = pg_temp.src() and title = p_title $$;
create function pg_temp.fresh() returns void language sql as $$
 delete from private.train_runs where departs_at > '2037-01-01';
 delete from public.events where source_id = pg_temp.src(); $$;
-- Зручні потяги Київ – Львів: туди вранці, назад уночі й у неділю.
create function pg_temp.lviv() returns void language sql as $$
 select pg_temp.run('Київ', 'Львів', '09 08:37', '09 15:35'), pg_temp.run('Львів', 'Київ', '09 23:30', '10 06:08'),
  pg_temp.run('Львів', 'Київ', '10 16:25', '10 22:22') $$;
create function pg_temp.hm(p timestamptz) returns text language sql as $$
 select to_char(l.at, case when extract(month from l.at) = 1 then 'DD HH24:MI' else 'MM-DD HH24:MI' end) from (select p at time zone 'Europe/Kyiv' as at) l $$;
-- Усі поїздки одним рядком у тому порядку, як їх віддала функція; * — «без ночівлі».
create function pg_temp.show(p_home text default 'Київ', p_interests text[] default '{}', p_events uuid[] default null,
 p_now timestamptz default pg_temp.thu(), p_saturday date default '2038-01-09') returns text language sql as $$
 select string_agg(format('%s «%s» %s', m.city, e.title, pg_temp.hm(m.out_departs))
   || coalesce(' night ' || pg_temp.hm(m.night_departs) || case when m.night_same_day then '*' else '' end, '')
   || coalesce(' sunday ' || pg_temp.hm(m.sunday_departs) || case when m.sunday_same_day then '*' else '' end, ''),
   '; ' order by m.ordinality)
 from private.trip_matches(p_home, p_saturday, p_interests, p_events, p_now) with ordinality m join public.events e on e.id = m.lead $$;

-- ---- Потяг туди
do $$ begin
 perform pg_temp.ev('Опера', 'Львів', pg_temp.at('09 19:30')), pg_temp.run('Львів', 'Київ', '09 23:30', '10 06:08');
 assert pg_temp.show() is null, 'туди нема чим';
 perform pg_temp.run('Київ', 'Львів', '08 16:50', '08 23:00');
 assert pg_temp.show() is null, 'не раніше пʼятниці 17:00';
 perform pg_temp.run('Київ', 'Львів', '09 04:30', '09 11:10');
 assert pg_temp.show() is null, format('виїзд з дому в комендантську: %s', pg_temp.show());
 perform pg_temp.run('Київ', 'Львів', '09 05:29', '09 10:59');
 assert pg_temp.show() is null, format('о 05:29 на вокзал ще не дістатись: %s', pg_temp.show());
 perform pg_temp.run('Київ', 'Львів', '08 21:10', '09 03:52');
 assert pg_temp.show() is null, format('прибуття в місто в комендантську: %s', pg_temp.show());
 perform pg_temp.run('Київ', 'Львів', '08 17:05', '09 18:05');
 assert pg_temp.show() is null, format('25 годин у дорозі: приїзд за 1:25 до початку, хоч і «вчорашнім» потягом: %s', pg_temp.show());
 perform pg_temp.run('Київ', 'Львів', '08 17:00', '08 23:20');
 assert pg_temp.show() = 'Львів «Опера» 08 17:00 night 09 23:30', format('рівно пʼятниця 17:00, але з ночівлею: %s', pg_temp.show());
 perform pg_temp.run('Київ', 'Львів', '09 05:30', '09 11:00'), pg_temp.run('Київ', 'Львів', '09 08:37', '09 15:35');
 assert pg_temp.show() = 'Львів «Опера» 09 08:37 night 09 23:30*', format('найпізніший туди: %s', pg_temp.show());
 perform pg_temp.run('Київ', 'Львів', '09 10:31', '09 17:31');
 assert pg_temp.show() = 'Львів «Опера» 09 08:37 night 09 23:30*', format('1:59 до початку — мало: %s', pg_temp.show());
 perform pg_temp.run('Київ', 'Львів', '09 10:30', '09 17:30');
 assert pg_temp.show() = 'Львів «Опера» 09 10:30 night 09 23:30*', format('рівно дві години: %s', pg_temp.show());
 delete from private.train_runs where departs_at in (pg_temp.at('09 10:30'), pg_temp.at('09 10:31'));

 update private.train_routes set loaded_at = pg_temp.at('08 12:00') where true;
 assert pg_temp.show(p_now => pg_temp.at('09 08:36')) = 'Львів «Опера» 09 08:37 night 09 23:30*', 'ще не поїхав';
 assert pg_temp.show(p_now => pg_temp.at('09 09:00')) is null, format('потяг уже поїхав: %s', pg_temp.show(p_now => pg_temp.at('09 09:00')));
 update private.train_routes set loaded_at = pg_temp.thu() - interval '1 day' where true;

 perform pg_temp.ev('Рання опера', 'Львів', pg_temp.at('09 17:30'));
 assert pg_temp.show(p_events => array[pg_temp.id('Рання опера')]) = 'Львів «Рання опера» 09 05:30 night 09 23:30*',
  format('дві години запасу: %s', pg_temp.show(p_events => array[pg_temp.id('Рання опера')]));
 perform pg_temp.fresh();
end $$;

-- ---- Потяг назад
do $$ begin
 perform pg_temp.ev('Опера', 'Львів', pg_temp.at('09 19:30')), pg_temp.run('Київ', 'Львів', '09 08:37', '09 15:35');
 assert pg_temp.show() is null, 'назад нема чим';
 perform pg_temp.run('Львів', 'Київ', '10 01:31', '10 08:00'), pg_temp.run('Львів', 'Київ', '10 01:40', '10 08:10'),
  pg_temp.run('Львів', 'Київ', '10 04:59', '10 11:00');
 assert pg_temp.show() is null, format('після 01:30 і до кінця комендантської не виїжджаємо: %s', pg_temp.show());
 perform pg_temp.run('Львів', 'Київ', '10 05:29', '10 11:30');
 assert pg_temp.show() is null, format('о 05:29 на вокзал ще не дістатись і назад: %s', pg_temp.show());
 perform pg_temp.run('Львів', 'Київ', '10 05:30', '10 11:31');
 assert pg_temp.show() = 'Львів «Опера» 09 08:37 sunday 10 05:30', format('о 05:30 — вже так: %s', pg_temp.show());
 delete from private.train_runs where departs_at = pg_temp.at('10 05:30');
 perform pg_temp.run('Львів', 'Київ', '10 01:30', '10 08:00');
 assert pg_temp.show() = 'Львів «Опера» 09 08:37 night 10 01:30*', format('рівно 01:30: %s', pg_temp.show());
 perform pg_temp.run('Львів', 'Київ', '09 23:20', '10 06:00'), pg_temp.run('Львів', 'Київ', '09 23:30', '10 06:08');
 assert pg_temp.show() = 'Львів «Опера» 09 08:37 night 09 23:30*', format('нічний: перший за годину після кінця: %s', pg_temp.show());
 -- Вдома в комендантську (Київ 01:00–05:00) не приїжджаємо, навіть якщо цей потяг перший.
 update private.train_runs set arrives_at = pg_temp.at('10 04:59') where departs_at = pg_temp.at('09 23:30');
 assert pg_temp.show() = 'Львів «Опера» 09 08:37 night 10 01:30*', format('додому в комендантську: %s', pg_temp.show());
 update private.train_runs set arrives_at = pg_temp.at('10 05:00') where departs_at = pg_temp.at('09 23:30');
 assert pg_temp.show() = 'Львів «Опера» 09 08:37 night 09 23:30*', format('о 05:00 комендантської вже нема: %s', pg_temp.show());
 -- Довший за добу: година ранкова, а доба вже понеділкова.
 update private.train_runs set arrives_at = pg_temp.at('11 08:30') where departs_at = pg_temp.at('09 23:30');
 assert pg_temp.show() = 'Львів «Опера» 09 08:37 night 10 01:30*', format('33 години в дорозі: %s', pg_temp.show());

 delete from private.train_runs where from_city = 'Львів' and departs_at > '2037-01-01';
 perform pg_temp.run('Львів', 'Київ', '10 22:00', '11 08:01');
 assert pg_temp.show() is null, format('удома після 08:00 понеділка: %s', pg_temp.show());
 perform pg_temp.run('Львів', 'Київ', '10 20:00', '11 05:30');
 assert pg_temp.show() = 'Львів «Опера» 09 08:37 sunday 10 20:00', format('у неділю, запасний: %s', pg_temp.show());
 perform pg_temp.run('Львів', 'Київ', '11 02:00', '11 07:30'), pg_temp.run('Львів', 'Київ', '11 05:10', '11 07:50');
 assert pg_temp.show() = 'Львів «Опера» 09 08:37 sunday 10 20:00', format('уранці в понеділок — це вже друга ніч: %s', pg_temp.show());
 perform pg_temp.run('Львів', 'Київ', '10 10:00', '10 16:00'), pg_temp.run('Львів', 'Київ', '10 16:25', '10 22:22');
 assert pg_temp.show() = 'Львів «Опера» 09 08:37 sunday 10 16:25', format('у неділю — найпізніший, що вдома в неділю: %s', pg_temp.show());
 perform pg_temp.run('Львів', 'Київ', '09 23:30', '10 06:08');
 assert pg_temp.show() = 'Львів «Опера» 09 08:37 night 09 23:30* sunday 10 16:25', format('обидва, і лише нічний без ночівлі: %s', pg_temp.show());
 assert (select night_arrives = pg_temp.at('10 06:08') and sunday_arrives = pg_temp.at('10 22:22') and out_arrives = pg_temp.at('09 15:35')
  from private.trip_matches('Київ', '2038-01-09', p_now => pg_temp.thu())), 'години прибуття';
 -- Комендантська, що починається до півночі.
 update public.city_curfews set starts = '23:00' where city = 'Київ';
 update private.train_runs set arrives_at = pg_temp.at('10 23:10') where departs_at = pg_temp.at('10 16:25');
 assert pg_temp.show() = 'Львів «Опера» 09 08:37 night 09 23:30* sunday 10 10:00', format('комендантська з 23:00: %s', pg_temp.show());
 update private.train_runs set arrives_at = pg_temp.at('10 22:46') where departs_at = pg_temp.at('10 16:25');
 assert pg_temp.show() = 'Львів «Опера» 09 08:37 night 09 23:30* sunday 10 10:00', format('вдома за 14 хв до комендантської з 23:00: %s', pg_temp.show());
 update private.train_runs set arrives_at = pg_temp.at('10 22:45') where departs_at = pg_temp.at('10 16:25');
 assert pg_temp.show() = 'Львів «Опера» 09 08:37 night 09 23:30* sunday 10 16:25', format('за 15 хв — встигає: %s', pg_temp.show());
 update public.city_curfews set starts = '01:00' where city = 'Київ';
 perform pg_temp.fresh();
end $$;

-- ---- Запас біля комендантської: прибуття за 15 хв до початку, вокзал — через 30 хв після кінця; нема рядка — нема запасу
do $$ begin
 perform pg_temp.ev('Опера', 'Львів', pg_temp.at('09 19:30')), pg_temp.run('Львів', 'Київ', '09 23:30', '10 06:08'), pg_temp.run('Київ', 'Львів', '08 17:20', '08 23:46');
 assert pg_temp.show() is null, format('прибуття о 23:46, комендантська з 00:00: %s', pg_temp.show());
 update private.train_runs set arrives_at = pg_temp.at('08 23:45') where departs_at = pg_temp.at('08 17:20');
 assert pg_temp.show() = 'Львів «Опера» 08 17:20 night 09 23:30', format('о 23:45 — встигає: %s', pg_temp.show());
 update public.city_curfews set starts = '23:00' where city = 'Львів';
 assert pg_temp.show() is null, format('прибуття о 23:45, комендантська з 23:00: %s', pg_temp.show());
 update private.train_runs set arrives_at = pg_temp.at('08 22:46') where departs_at = pg_temp.at('08 17:20');
 assert pg_temp.show() is null, format('22:46, комендантська з 23:00: %s', pg_temp.show());
 update private.train_runs set arrives_at = pg_temp.at('08 22:45') where departs_at = pg_temp.at('08 17:20');
 assert pg_temp.show() is not null, '22:45, комендантська з 23:00';
 -- Комендантська з вечора: виїзд з дому о 23:10 — уже в ній, а ранковий запас той самий.
 update public.city_curfews set starts = '00:00' where city = 'Львів';
 update public.city_curfews set starts = '23:00' where city = 'Київ';
 update private.train_runs set departs_at = pg_temp.at('08 23:10'), arrives_at = pg_temp.at('09 06:00') where departs_at = pg_temp.at('08 17:20');
 assert pg_temp.show() is null, format('виїзд з дому о 23:10, комендантська з 23:00: %s', pg_temp.show());
 update private.train_runs set departs_at = pg_temp.at('09 05:29') where departs_at = pg_temp.at('08 23:10');
 assert pg_temp.show() is null, format('виїзд з дому о 05:29, комендантська з 23:00: %s', pg_temp.show());
 update private.train_runs set departs_at = pg_temp.at('09 05:30'), arrives_at = pg_temp.at('09 11:00') where departs_at = pg_temp.at('09 05:29');
 assert pg_temp.show() is not null, 'о 05:30 — вже так';
 update public.city_curfews set starts = '01:00' where city = 'Київ';

 delete from public.city_curfews where city in ('Київ', 'Львів');
 update private.train_runs set departs_at = pg_temp.at('09 04:30'), arrives_at = pg_temp.at('09 10:30') where departs_at = pg_temp.at('09 05:30');
 assert pg_temp.show() is not null, 'без комендантської вдома: виїзд о 04:30';
 update private.train_runs set departs_at = pg_temp.at('08 18:00'), arrives_at = pg_temp.at('08 23:59') where departs_at = pg_temp.at('09 04:30');
 assert pg_temp.show() is not null, 'без комендантської в місті: прибуття о 23:59';
 delete from private.train_runs where departs_at = pg_temp.at('09 23:30');
 perform pg_temp.run('Львів', 'Київ', '10 05:00', '10 11:00');
 assert pg_temp.show() = 'Львів «Опера» 08 18:00 sunday 10 05:00', format('без комендантської в місті: назад о 05:00: %s', pg_temp.show());
 insert into public.city_curfews (city, starts, ends) values ('Київ', '01:00', '05:00'), ('Львів', '00:00', '05:00');
 assert pg_temp.show() is null, 'з комендантською — ні';
 perform pg_temp.fresh();
end $$;

-- ---- Нічний: не перший, а той, що раніше вдома
do $$ begin
 perform pg_temp.ev('Опера', 'Київ', pg_temp.at('09 14:00')), pg_temp.run('Ужгород', 'Київ', '08 17:40', '09 06:20'),
  pg_temp.run('Київ', 'Ужгород', '09 18:50', '10 16:40', '113'), pg_temp.run('Київ', 'Ужгород', '09 19:29', '10 07:38', '29');
 assert pg_temp.show('Ужгород') = 'Київ «Опера» 08 17:40 night 09 19:29*', format('№113 виїжджає раніше, а вдома на 9 годин пізніше: %s', pg_temp.show('Ужгород'));
 update private.train_runs set arrives_at = pg_temp.at('10 07:38') where departs_at = pg_temp.at('09 18:50');
 assert pg_temp.show('Ужгород') = 'Київ «Опера» 08 17:40 night 09 19:29*', format('вдома водночас — той, що виїжджає пізніше: %s', pg_temp.show('Ужгород'));
 perform pg_temp.fresh();
 perform pg_temp.ev('Недільна', 'Київ', pg_temp.at('10 14:00')), pg_temp.run('Ужгород', 'Київ', '09 17:40', '10 06:20'),
  pg_temp.run('Київ', 'Ужгород', '10 18:50', '11 07:50', '113'), pg_temp.run('Київ', 'Ужгород', '10 19:29', '11 07:38', '29');
 assert pg_temp.show('Ужгород') = 'Київ «Недільна» 09 17:40 night 10 19:29*', format('після недільної події так само: %s', pg_temp.show('Ужгород'));
 update private.train_runs set arrives_at = pg_temp.at('10 23:30') where departs_at = pg_temp.at('10 18:50');
 update private.train_runs set arrives_at = pg_temp.at('10 23:20') where departs_at = pg_temp.at('10 19:29');
 assert pg_temp.show('Ужгород') = 'Київ «Недільна» 09 17:40 sunday 10 19:29*', format('і коли обидва вдома ще в неділю: %s', pg_temp.show('Ужгород'));
 perform pg_temp.fresh();
end $$;

-- ---- Ніч переведення годинника: 28.03.2038 о 03:00 стає 04:00, 31.10.2038 о 04:00 — 03:00
do $$ begin
 assert pg_temp.at('03-28 12:00') - pg_temp.at('03-27 12:00') = interval '23 hours' and pg_temp.at('10-31 12:00') - pg_temp.at('10-30 12:00') = interval '25 hours',
  'база знає про переведення годинника у 2038-му';
 update private.train_routes set loaded_at = pg_temp.at('03-20 12:00') where true;
 perform pg_temp.ev('Опера', 'Львів', pg_temp.at('03-27 21:30')), pg_temp.run('Київ', 'Львів', '03-27 08:37', '03-27 15:35'),
  pg_temp.run('Львів', 'Київ', '03-28 01:29', '03-28 07:50'), pg_temp.run('Львів', 'Київ', '03-28 01:30', '03-28 08:30'), pg_temp.run('Львів', 'Київ', '03-28 05:29', '03-28 11:30'),
  pg_temp.run('Львів', 'Київ', '03-28 21:00', '03-29 08:01');
 assert pg_temp.show(p_now => pg_temp.at('03-20 12:00'), p_saturday => '2038-03-27') = 'Львів «Опера» 03-27 08:37 night 03-28 01:30*',
  format('весна: нічний; о 05:29 ще рано, о 08:01 понеділка вже пізно: %s', pg_temp.show(p_now => pg_temp.at('03-20 12:00'), p_saturday => '2038-03-27'));
 perform pg_temp.run('Львів', 'Київ', '03-28 05:30', '03-28 11:31');
 assert pg_temp.show(p_now => pg_temp.at('03-20 12:00'), p_saturday => '2038-03-27') = 'Львів «Опера» 03-27 08:37 night 03-28 01:30* sunday 03-28 05:30',
  format('весна: ранковий о 05:30: %s', pg_temp.show(p_now => pg_temp.at('03-20 12:00'), p_saturday => '2038-03-27'));
 perform pg_temp.run('Львів', 'Київ', '03-28 16:25', '03-28 22:22'), pg_temp.run('Львів', 'Київ', '03-28 20:00', '03-29 07:59');
 assert pg_temp.show(p_now => pg_temp.at('03-20 12:00'), p_saturday => '2038-03-27') = 'Львів «Опера» 03-27 08:37 night 03-28 01:30* sunday 03-28 16:25',
  format('весна: нічний і недільний: %s', pg_temp.show(p_now => pg_temp.at('03-20 12:00'), p_saturday => '2038-03-27'));
 perform pg_temp.fresh();

 update private.train_routes set loaded_at = pg_temp.at('10-23 12:00') where true;
 perform pg_temp.ev('Опера', 'Львів', pg_temp.at('10-30 21:30')), pg_temp.run('Київ', 'Львів', '10-30 08:37', '10-30 15:35'),
  pg_temp.run('Львів', 'Київ', '10-31 01:29', '10-31 07:00'), pg_temp.run('Львів', 'Київ', '10-31 01:30', '10-31 07:30'), pg_temp.run('Львів', 'Київ', '10-31 05:29', '10-31 11:30');
 assert pg_temp.show(p_now => pg_temp.at('10-23 12:00'), p_saturday => '2038-10-30') = 'Львів «Опера» 10-30 08:37 night 10-31 01:30*',
  format('осінь: нічний, о 05:29 ще рано: %s', pg_temp.show(p_now => pg_temp.at('10-23 12:00'), p_saturday => '2038-10-30'));
 perform pg_temp.run('Львів', 'Київ', '10-31 16:25', '10-31 22:22');
 assert pg_temp.show(p_now => pg_temp.at('10-23 12:00'), p_saturday => '2038-10-30') = 'Львів «Опера» 10-30 08:37 night 10-31 01:30* sunday 10-31 16:25',
  format('осінь: нічний і недільний: %s', pg_temp.show(p_now => pg_temp.at('10-23 12:00'), p_saturday => '2038-10-30'));
 update private.train_routes set loaded_at = pg_temp.thu() - interval '1 day' where true;
 perform pg_temp.fresh();
end $$;

-- ---- Подія в неділю, «без ночівлі»
do $$ begin
 perform pg_temp.ev('Недільний орган', 'Львів', pg_temp.at('10 14:00')), pg_temp.run('Київ', 'Львів', '09 22:34', '10 05:10'),
  pg_temp.run('Львів', 'Київ', '10 17:50', '10 23:20'), pg_temp.run('Львів', 'Київ', '10 18:10', '10 23:40'),
  pg_temp.run('Львів', 'Київ', '10 18:40', '10 23:55'), pg_temp.run('Львів', 'Київ', '10 22:00', '11 05:30');
 assert pg_temp.show() = 'Львів «Недільний орган» 09 22:34 sunday 10 18:10*', format('один варіант: %s', pg_temp.show());
 delete from private.train_runs where departs_at in (pg_temp.at('10 18:10'), pg_temp.at('10 18:40'));
 assert pg_temp.show() = 'Львів «Недільний орган» 09 22:34 night 10 22:00*', format('удома в понеділок — нічний: %s', pg_temp.show());
 update private.train_runs set departs_at = pg_temp.at('10 23:30') where departs_at = pg_temp.at('10 22:00');
 assert pg_temp.show() = 'Львів «Недільний орган» 09 22:34 night 10 23:30*', format('нічний туди, недільна вистава, нічний назад: %s', pg_temp.show());
 update private.train_runs set departs_at = pg_temp.at('11 01:31'), arrives_at = pg_temp.at('11 07:30') where departs_at = pg_temp.at('10 23:30');
 assert pg_temp.show() is null, format('чекати після 01:30 не кличемо й у неділю: %s', pg_temp.show());
 perform pg_temp.fresh();

 perform pg_temp.ev('Опера', 'Львів', pg_temp.at('09 19:30')), pg_temp.lviv();
 assert pg_temp.show() like '% night 09 23:30* sunday 10 16:25', format('туди сб: назад сб — так, у неділю — ні: %s', pg_temp.show());
 update private.train_runs set departs_at = pg_temp.at('08 22:34'), arrives_at = pg_temp.at('09 05:10') where departs_at = pg_temp.at('09 08:37');
 assert pg_temp.show() like 'Львів «Опера» 08 22:34 night 09 23:30* %', format('туди вночі, приїзд сб: %s', pg_temp.show());
 perform pg_temp.fresh();
end $$;

-- ---- Які події беремо
do $$
declare v_all uuid[]; v_id uuid; v_user uuid := gen_random_uuid();
begin
 perform pg_temp.run('Київ', 'Львів', '08 22:34', '09 05:10'), pg_temp.run('Львів', 'Київ', '09 15:00', '09 21:00'),
  pg_temp.run('Львів', 'Київ', '10 18:10', '10 23:40');
 v_all := array[pg_temp.ev('сб 10:59', 'Львів', pg_temp.at('09 10:59')), pg_temp.ev('сб 11:00', 'Львів', pg_temp.at('09 11:00')),
  pg_temp.ev('нд 14:00', 'Львів', pg_temp.at('10 14:00')), pg_temp.ev('нд 14:01', 'Львів', pg_temp.at('10 14:01'))];
 assert pg_temp.show(p_events => v_all) = 'Львів «сб 11:00» 08 22:34 night 09 15:00* sunday 10 18:10; Львів «нд 14:00» 08 22:34 sunday 10 18:10',
  format('вікно подій: %s', pg_temp.show(p_events => v_all));
 perform pg_temp.fresh();

 perform pg_temp.lviv();
 v_id := pg_temp.ev('Опера', 'Львів', pg_temp.at('09 19:30'));
 assert pg_temp.show() is not null, 'двійка';
 for i in 0..2 loop
  update public.events set trip = nullif(i, 2) where id = v_id;
  assert pg_temp.show() is null, format('відбір %s', nullif(i, 2));
  assert pg_temp.show(p_events => array[v_id]) is not null, format('відбір %s, але людина вже вибрала', nullif(i, 2));
 end loop;
 assert pg_temp.show(p_events => '{}') is null, 'порожній перелік — не «всі»';
 update public.events set trip = 2 where id = v_id;
 assert pg_temp.show() is not null, 'знову двійка';

 -- Старий відбір 2 міг лишитись після зміни події, тож кожну причину перевіряє сама функція, і з `p_events` теж.
 update public.events set category = 'kids' where id = v_id;
 assert pg_temp.show() is null and pg_temp.show(p_events => array[v_id]) is null, 'дитяче';
 update public.events set category = 'cinema' where id = v_id;
 assert pg_temp.show() is null and pg_temp.show(p_events => array[v_id]) is null, 'кіно';
 update public.events set category = 'comedy', title = 'Стендап (18+)' where id = v_id;
 assert pg_temp.show() is null and pg_temp.show(p_events => array[v_id]) is null, '18+';
 update public.events set title = 'Опера', status = 'cancelled' where id = v_id;
 assert pg_temp.show() is null and pg_temp.show(p_events => array[v_id]) is null, 'скасована';
 update public.events set status = 'published', import_status = 'withdrawn' where id = v_id;
 assert pg_temp.show() is null and pg_temp.show(p_events => array[v_id]) is null, 'знята';
 update public.events set import_status = 'live', quality = 0.4 where id = v_id;
 assert pg_temp.show() is null and pg_temp.show(p_events => array[v_id]) is null, 'не опублікована: якість';
 update public.events set quality = 0.9 where id = v_id;
 assert pg_temp.show() = 'Львів «Опера» 09 08:37 night 09 23:30* sunday 10 16:25', 'усе повернулось';
 delete from public.events where id = v_id;
 insert into auth.users(id, email, raw_user_meta_data) values (v_user, 'poruch-trips-' || v_user || '@example.invalid',
  jsonb_build_object('display_name', 'T', 'birth_date', '1990-01-01'));
 insert into public.events(id, organizer_id, title, description, category, city, address, latitude, longitude, starts_at, ends_at, time_zone, capacity, trip)
 values (gen_random_uuid(), v_user, 'Зустріч', 'Test description', 'social', 'Львів', 'Buoy', -40.5, -30.5, pg_temp.at('09 19:30'), pg_temp.at('09 21:30'),
  'Europe/Kyiv', 10, 2) returning id into v_id;
 assert pg_temp.show() is null and pg_temp.show(p_events => array[v_id]) is null, 'подія від людини';
 perform pg_temp.fresh();
end $$;

-- ---- «Вдома таке є»
do $$
declare v_home uuid; v_id uuid; v_artist uuid;
begin
 perform pg_temp.lviv();
 v_id := pg_temp.ev('Rock Legends: Strings & Piano', 'Львів', pg_temp.at('09 19:30'));
 v_home := pg_temp.ev('ROCK LEGENDS — Strings & Piano (Палац «Україна»)', 'Київ', pg_temp.at('09 19:30') - interval '59 days', null);
 assert pg_temp.show() is null and pg_temp.show(p_events => array[v_id]) is null, format('та сама назва 59 днів тому: %s', pg_temp.show());
 -- Минулі події обхід позначає `stale`: вдома вона однаково була.
 update public.events set import_status = 'stale' where id = v_home;
 assert pg_temp.show() is null, 'минула вдома';
 update public.events set starts_at = pg_temp.at('09 19:30') + interval '59 days', ends_at = pg_temp.at('09 21:30') + interval '59 days', import_status = 'live' where id = v_home;
 assert pg_temp.show() is null, 'та сама назва за 59 днів';
 update public.events set import_status = 'withdrawn' where id = v_home;
 assert pg_temp.show() is not null, 'знята вдома не рахується';
 update public.events set import_status = 'live', starts_at = pg_temp.at('09 19:30') + interval '61 days', ends_at = pg_temp.at('09 21:30') + interval '61 days' where id = v_home;
 assert pg_temp.show() is not null, 'за 61 день';
 update public.events set starts_at = pg_temp.at('09 19:30') - interval '61 days', ends_at = pg_temp.at('09 21:30') - interval '61 days' where id = v_home;
 assert pg_temp.show() is not null, '61 день тому';
 update public.events set starts_at = pg_temp.at('09 19:30'), ends_at = pg_temp.at('09 21:30'), city = 'Одеса' where id = v_home;
 assert pg_temp.show() is not null, 'в Одесі, а не вдома';

 insert into public.artists(name, key, kind, source) values ('Тестовий скрипаль', 'тестовий скрипаль', 'person', 'manual') returning id into v_artist;
 update public.events set title = 'Зовсім інша назва', city = 'Київ', starts_at = pg_temp.at('09 19:30') + interval '30 days', ends_at = pg_temp.at('09 21:30') + interval '30 days' where id = v_home;
 assert pg_temp.show() is not null, 'інша назва, артиста ще не знаємо';
 insert into public.event_artists(event_id, artist_id, role, position, how, confidence) values
  (v_id, v_artist, 'headliner', 0, 'rules', 0.9), (v_home, v_artist, 'support', 1, 'rules', 0.9);
 assert pg_temp.show() is null and pg_temp.show(p_events => array[v_id]) is null, 'спільний артист удома через 30 днів';
 update public.events set starts_at = pg_temp.at('09 19:30') + interval '61 days', ends_at = pg_temp.at('09 21:30') + interval '61 days' where id = v_home;
 assert pg_temp.show() is not null, 'артист удома аж за 61 день';
 perform pg_temp.fresh();
end $$;

-- ---- Запасні, інтереси, порядок міст
do $$
declare v uuid[]; v_a uuid; v_b uuid;
begin
 perform pg_temp.lviv();
 perform pg_temp.ev('Опера', 'Львів', pg_temp.at('09 19:30')), pg_temp.ev('Органний вечір', 'Львів', pg_temp.at('09 19:00'), 1, 'art'),
  pg_temp.ev('Виставка', 'Львів', pg_temp.at('09 18:00'), 1, 'art'), pg_temp.ev('Джаз', 'Львів', pg_temp.at('09 19:10'), 1);
 select spares into v from private.trip_matches('Київ', '2038-01-09', p_now => pg_temp.thu());
 assert v = array[pg_temp.id('Виставка'), pg_temp.id('Органний вечір')], format('дві запасні, раніші першими: %s', v);
 perform pg_temp.ev('Замало часу', 'Львів', pg_temp.at('09 17:34'), 1), pg_temp.ev('Нічний не встигає', 'Львів', pg_temp.at('09 19:31'), 1),
  pg_temp.ev('У неділю', 'Львів', pg_temp.at('10 12:00'), 1), pg_temp.ev('Нецікаво', 'Львів', pg_temp.at('09 18:00'), 0),
  pg_temp.ev('Опера (Мала сцена)', 'Львів', pg_temp.at('09 17:40'), 1), pg_temp.ev('Виставка (другий сеанс)', 'Львів', pg_temp.at('09 18:10'), 1, 'art'), pg_temp.ev('Казка', 'Львів', pg_temp.at('09 18:00'), 1, 'kids'),
  pg_temp.ev('Органний вечір у Києві', 'Київ', pg_temp.at('12 19:00'), null);
 select spares into v from private.trip_matches('Київ', '2038-01-09', p_now => pg_temp.thu());
 assert v = array[pg_temp.id('Виставка'), pg_temp.id('Органний вечір')], format('лише ті, до яких підходять ці самі потяги: %s', v);
 update public.events set title = 'Виставка' where title = 'Органний вечір у Києві' and source_id = pg_temp.src();
 select spares into v from private.trip_matches('Київ', '2038-01-09', p_now => pg_temp.thu());
 assert v = (select array_agg(id order by starts_at) from public.events where source_id = pg_temp.src() and title in ('Органний вечір', 'Джаз')),
  format('запасна теж не та, що є вдома: %s', v);
 update public.events set trip = 0 where source_id = pg_temp.src() and trip = 1 and starts_at between pg_temp.at('09 17:35') and pg_temp.at('09 19:30');
 select spares into v from private.trip_matches('Київ', '2038-01-09', p_now => pg_temp.thu());
 assert v = '{}', format('ані запізня для туди, ані та, після якої не встигнути на нічний, ані недільна: %s', v);
 perform pg_temp.fresh();

 perform pg_temp.lviv();
 v_a := pg_temp.ev('Концерт', 'Львів', pg_temp.at('09 18:00')); v_b := pg_temp.ev('Вистава', 'Львів', pg_temp.at('09 19:30'), 2, 'art');
 assert pg_temp.show() like 'Львів «Концерт» %' and pg_temp.show() not like '%;%', format('одна поїздка на місто: %s', pg_temp.show());
 assert pg_temp.show(p_interests => '{art}') like 'Львів «Вистава» %', format('інтерес art: %s', pg_temp.show(p_interests => '{art}'));
 assert pg_temp.show(p_interests => '{sport}') = pg_temp.show(), 'нічого з інтересів — як без них';
 assert pg_temp.show(p_interests => null) = pg_temp.show(), 'інтереси null';
 assert (select spares from private.trip_matches('Київ', '2038-01-09', p_now => pg_temp.thu())) = array[v_b], 'друга двійка — у запасних';
 perform pg_temp.fresh();

 -- Рівне: інтерес, але з ночівлею. Вінниця 4 год і Полтава 3 год — без ночівлі. Луцьк — найшвидший, та з ночівлею.
 perform pg_temp.ev('Виставка', 'Рівне', pg_temp.at('09 18:00'), 2, 'art'), pg_temp.run('Київ', 'Рівне', '09 08:00', '09 14:00'), pg_temp.run('Рівне', 'Київ', '10 10:00', '10 15:00'),
  pg_temp.ev('Концерт 1', 'Полтава', pg_temp.at('09 18:00')), pg_temp.run('Київ', 'Полтава', '09 08:00', '09 11:00'), pg_temp.run('Полтава', 'Київ', '09 23:00', '10 05:10'),
  pg_temp.ev('Концерт 2', 'Вінниця', pg_temp.at('09 18:00')), pg_temp.run('Київ', 'Вінниця', '09 08:00', '09 12:00'), pg_temp.run('Вінниця', 'Київ', '09 23:00', '10 05:10'),
  pg_temp.ev('Концерт 3', 'Луцьк', pg_temp.at('09 18:00')), pg_temp.run('Київ', 'Луцьк', '09 08:00', '09 10:00'), pg_temp.run('Луцьк', 'Київ', '10 10:00', '10 15:00');
 assert (select string_agg(m.city, ' ' order by m.ordinality) from private.trip_matches('Київ', '2038-01-09', '{art}', p_now => pg_temp.thu()) with ordinality m)
  = 'Рівне Полтава Вінниця Луцьк', format('порядок: %s', pg_temp.show(p_interests => '{art}'));
 assert (select string_agg(m.city, ' ' order by m.ordinality) from private.trip_matches('Київ', '2038-01-09', p_now => pg_temp.thu()) with ordinality m)
  = 'Полтава Вінниця Луцьк Рівне', format('порядок без інтересів: %s', pg_temp.show());
 perform pg_temp.fresh();
end $$;

-- ---- Усередині міста: жанр, без ночівлі, вечір (від 17:00), і лише тоді дорога; міста між собою — за дорогою обраної події
do $$ begin
 -- На ранкову до Львова 4 години, на вечірню 7. Рівне — 5 годин.
 perform pg_temp.ev('Казка на льоду', 'Львів', pg_temp.at('09 12:00'), 2, 'art'), pg_temp.ev('Опера', 'Львів', pg_temp.at('09 17:36')),
  pg_temp.run('Київ', 'Львів', '09 05:30', '09 09:30'), pg_temp.run('Київ', 'Львів', '09 08:36', '09 15:36'), pg_temp.run('Львів', 'Київ', '09 23:30', '10 06:08'),
  pg_temp.ev('Концерт', 'Рівне', pg_temp.at('09 18:00')), pg_temp.run('Київ', 'Рівне', '09 09:00', '09 14:00'), pg_temp.run('Рівне', 'Київ', '09 23:00', '10 05:10');
 assert pg_temp.show() = 'Рівне «Концерт» 09 09:00 night 09 23:00*; Львів «Опера» 09 08:36 night 09 23:30*', format('вечірня перед ранковою, хоч до ранкової швидше: %s', pg_temp.show());
 assert pg_temp.show(p_interests => '{art}') like 'Львів «Казка на льоду» 09 05:30 %', format('жанр людини важливіший за вечір: %s', pg_temp.show(p_interests => '{art}'));
 -- Усі поїздки поіменно (пуш): ранкова не губиться, а місце в місті каже окремий стовпець.
 assert (select string_agg(e.title || ' ' || m.in_city, ', ' order by m.ordinality) from private.trip_matches('Київ', '2038-01-09', p_events => array(
   select id from public.events where source_id = pg_temp.src()), p_now => pg_temp.thu()) with ordinality m join public.events e on e.id = m.lead)
  = 'Казка на льоду 2, Концерт 1, Опера 1', format('поіменно: %s', pg_temp.show(p_events => array(select id from public.events where source_id = pg_temp.src())));
 update public.events set starts_at = pg_temp.at('09 16:59'), ends_at = pg_temp.at('09 19:00') where id = pg_temp.id('Опера');
 update private.train_runs set arrives_at = pg_temp.at('09 14:50') where departs_at = pg_temp.at('09 08:36');
 assert pg_temp.show() like 'Львів «Казка на льоду» %', format('о 16:59 — ще не вечір: %s', pg_temp.show());
 update public.events set starts_at = pg_temp.at('09 17:00') where id = pg_temp.id('Опера');
 assert pg_temp.show() like '% Львів «Опера» %', format('о 17:00 — уже вечір: %s', pg_temp.show());
 -- Після вечірньої нічним уже не встигнути: без ночівлі лише ранкова.
 update public.events set starts_at = pg_temp.at('09 19:31'), ends_at = pg_temp.at('09 21:00') where id = pg_temp.id('Опера');
 perform pg_temp.run('Львів', 'Київ', '10 16:25', '10 22:22');
 assert pg_temp.show() like 'Львів «Казка на льоду» %', format('без ночівлі важливіше за вечір: %s', pg_temp.show());
 perform pg_temp.fresh();
end $$;

-- ---- Свіжість розкладу, дім у новому місті
do $$
declare v timestamptz;
begin
 perform pg_temp.lviv(); perform pg_temp.ev('Опера', 'Львів', pg_temp.at('09 19:30'));
 update private.train_routes set loaded_at = pg_temp.thu() - interval '6 days' where from_city = 'Львів' and to_city = 'Київ';
 select loaded_at into v from private.trip_matches('Київ', '2038-01-09', p_now => pg_temp.thu());
 assert v = pg_temp.thu() - interval '6 days', format('дата старішого напрямку: %s', v);
 update private.train_routes set loaded_at = pg_temp.thu() - interval '8 days' where from_city = 'Львів' and to_city = 'Київ';
 assert pg_temp.show() is null, 'назад 8 діб';
 update private.train_routes set loaded_at = pg_temp.thu() - interval '1 day' where from_city = 'Львів' and to_city = 'Київ';
 assert pg_temp.show() is not null, 'обидва свіжі';
 update private.train_routes set loaded_at = pg_temp.thu() - interval '8 days' where from_city = 'Київ' and to_city = 'Львів';
 assert pg_temp.show() is null, 'туди 8 діб';
 update private.train_routes set loaded_at = pg_temp.thu() - interval '1 day' where from_city = 'Київ' and to_city = 'Львів';
 perform pg_temp.fresh();

 perform pg_temp.ev('Опера', 'Київ', pg_temp.at('09 19:30')), pg_temp.run('Вінниця', 'Київ', '09 08:37', '09 11:35'), pg_temp.run('Київ', 'Вінниця', '09 23:50', '10 05:30');
 assert pg_temp.show('Вінниця') = 'Київ «Опера» 09 08:37 night 09 23:50*', format('дім — нове місто: %s', pg_temp.show('Вінниця'));
 assert pg_temp.show('Київ') is null, 'у своє місто не їдемо';
 perform pg_temp.fresh();
end $$;

-- ---- Відповідь: потяг, ціна, продаж, посилання, дошка
delete from private.train_fares;
insert into private.train_fares (city_a, city_b, fast, price, checked_on)
select least('Київ', x.b), greatest('Київ', x.b), false, x.price, x.checked from (values
 ('Львів', 265, date '2037-09-25'), ('Одеса', 300, date '2037-09-24')) x(b, price, checked);   -- 90 і 91 день до 24.12
do $$
declare v jsonb; t jsonb;
begin
 assert private.uz_url('Київ', 'Львів', '2027-01-09') = 'https://booking.uz.gov.ua/search-trips/2200001/2218000/list?startDate=2027-01-09', 'посилання з даними';
 assert private.uz_url('Київ', 'Луцьк', '2027-01-09') = 'https://booking.uz.gov.ua/' and private.uz_url('Луцьк', 'Київ', '2027-01-09') = 'https://booking.uz.gov.ua/', 'коду нема';

 v := private.train_json('Львів', 'Київ', pg_temp.at('10 00:20'), pg_temp.at('10 06:08'), '43', false, pg_temp.thu());
 assert v = jsonb_build_object('number', '43', 'departs_at', pg_temp.at('10 00:20'), 'arrives_at', pg_temp.at('10 06:08'), 'fast', false, 'sale_from', null, 'fare', 265,
  'url', 'https://booking.uz.gov.ua/search-trips/2218000/2200001/list?startDate=2038-01-10'), format('потяг, дата київська, свіжа ціна в будь-який бік: %s', v);
 assert private.train_json('Київ', 'Одеса', pg_temp.at('09 08:00'), pg_temp.at('09 15:00'), '1', false, pg_temp.thu())->'fare' = 'null', 'ціна, перевірена 91 день тому';
 assert private.train_json('Київ', 'Львів', pg_temp.at('09 08:00'), pg_temp.at('09 15:00'), '1', true, pg_temp.thu())->'fare' = 'null', 'Інтерсіті за ціною звичайного';
 assert private.train_json('Київ', 'Львів', pg_temp.at('10 08:00'), pg_temp.at('10 15:00'), '1', false, pg_temp.thu())->'sale_from' = 'null', 'продаж на неділю вже йде';
 assert private.train_json('Київ', 'Львів', pg_temp.at('13 08:00'), pg_temp.at('13 15:00'), '1', false, pg_temp.thu())->'sale_from' = 'null', 'двадцятий день — уже продають';
 assert private.train_json('Київ', 'Львів', pg_temp.at('15 08:00'), pg_temp.at('15 15:00'), '1', false, pg_temp.thu())->>'sale_from' = '2037-12-26', 'продаж на пʼятницю 15.01 — з 26.12';

 perform pg_temp.lviv();
 insert into public.places(name, city, address, latitude, longitude, source) values ('Дзеркальна зала', 'Львів', 'Buoy, 1', -41.1, -31.1, 'osm');
 perform pg_temp.ev('Опера', 'Львів', pg_temp.at('09 19:30')), pg_temp.ev('Джаз', 'Львів', pg_temp.at('09 18:00'), 1);
 update public.events set place_id = (select id from public.places where name = 'Дзеркальна зала' and latitude = -41.1), price_min = 590.00, trip_why = 'Чути орган 1909 року.',
  image_url = 'https://example.invalid/a.jpg', is_free = false where id = pg_temp.id('Опера');
 update public.events set price_min = 0, is_free = true where id = pg_temp.id('Джаз');
 v := private.trip_board('Київ', '{}', pg_temp.thu());
 assert (select array_agg(k order by k) from jsonb_object_keys(v) k) = '{cities,home,weekends}', 'поля дошки';
 assert v->'home' = '{"city": "Київ", "to": "до Києва", "in": "у Києві", "from": "з Києва", "latitude": 50.4501, "longitude": 30.5234}', format('дім: %s', v->'home');
 assert jsonb_array_length(v->'cities') = 16 and v->'cities' @> jsonb_build_array(v->'home'), '16 міст для вибору дому';
 assert jsonb_path_query_array(v, '$.weekends[*].saturday') = '["2037-12-26", "2038-01-02", "2038-01-09", "2038-01-16"]', format('чотири суботи: %s', jsonb_path_query_array(v, '$.weekends[*].saturday'));
 assert v->'weekends'->0->'trips' = '[]' and jsonb_array_length(v->'weekends'->2->'trips') = 1, 'порожні вихідні — порожній список';
 t := v->'weekends'->2->'trips'->0;
 assert (select array_agg(k order by k) from jsonb_object_keys(t) k) = '{backs,city,event,home,out,spares,timetable}', 'поля поїздки';
 assert t->'home' = v->'home' and t->'city'->>'to' = 'до Львова', 'міста поїздки';
 assert t->'event' = jsonb_build_object('id', pg_temp.id('Опера'), 'title', 'Опера', 'category', 'music', 'starts_at', pg_temp.at('09 19:30'), 'place', 'Дзеркальна зала',
  'image_url', 'https://example.invalid/a.jpg', 'price_from', 590, 'free', false, 'why', 'Чути орган 1909 року.'), format('подія: %s', t->'event');
 assert t->'event'->>'price_from' = '590', 'ціна — ціле: інакше Int у застосунку її не прочитає';
 assert t->'spares' = jsonb_build_array(jsonb_build_object('id', pg_temp.id('Джаз'), 'title', 'Джаз', 'category', 'music', 'starts_at', pg_temp.at('09 18:00'), 'place', 'Buoy, 1',
  'image_url', null, 'price_from', null, 'free', true, 'why', null)), format('запасна: %s', t->'spares');
 assert t->'out' = private.train_json('Київ', 'Львів', pg_temp.at('09 08:37'), pg_temp.at('09 15:35'), '1', false, pg_temp.thu()), 'туди';
 assert t->'backs' = jsonb_build_array(
  jsonb_build_object('kind', 'night', 'same_day', true, 'run', private.train_json('Львів', 'Київ', pg_temp.at('09 23:30'), pg_temp.at('10 06:08'), '1', false, pg_temp.thu())),
  jsonb_build_object('kind', 'sunday', 'same_day', false, 'run', private.train_json('Львів', 'Київ', pg_temp.at('10 16:25'), pg_temp.at('10 22:22'), '1', false, pg_temp.thu()))),
  format('назад, нічний перший: %s', t->'backs');
 assert t->>'timetable' = '2037-12-23', format('дата розкладу: %s', t->>'timetable');

 assert private.trip_board('Київ', '{}', timestamptz '2038-01-09 12:00+02')->'weekends'->0->>'saturday' = '2038-01-09', 'у суботу — ці самі вихідні';
 assert private.trip_board('Київ', '{}', timestamptz '2038-01-09 22:30+00')->'weekends'->0->>'saturday' = '2038-01-16', 'за Києвом уже неділя — наступні';
 perform pg_temp.fresh();
end $$;

-- ---- Обгортки: справжній now(). Рейси Київ – Львів лише свої, на вихідні наступного тижня.
create function pg_temp.near(p_day integer, p_time interval) returns timestamptz language sql stable as $$
 select ((date_trunc('week', now() at time zone 'Europe/Kyiv') + interval '12 days') + make_interval(days => p_day) + p_time) at time zone 'Europe/Kyiv' $$;
update private.train_routes set loaded_at = now() - interval '1 day' where true;
delete from private.train_runs where from_city in ('Київ', 'Львів') and to_city in ('Київ', 'Львів');
insert into private.train_runs (from_city, to_city, departs_at, arrives_at, number, fast) values
 ('Київ', 'Львів', pg_temp.near(0, '08:37'), pg_temp.near(0, '15:35'), '9', false),
 ('Львів', 'Київ', pg_temp.near(0, '23:30'), pg_temp.near(1, '06:08'), '43', false),
 ('Львів', 'Київ', pg_temp.near(1, '16:25'), pg_temp.near(1, '22:22'), '1', false),
 ('Київ', 'Львів', pg_temp.near(6, '08:37'), pg_temp.near(6, '15:35'), '9', false),
 ('Львів', 'Київ', pg_temp.near(6, '23:30'), pg_temp.near(7, '06:08'), '43', false);
select pg_temp.ev('Опера', 'Львів', pg_temp.near(0, '19:30'), 0), pg_temp.ev('Недільна', 'Львів', pg_temp.near(1, '12:00'), null),
 pg_temp.ev('У пʼятницю', 'Львів', pg_temp.near(6, '19:30')), pg_temp.ev('Опера, копія', 'Львів', pg_temp.near(0, '19:30'));
update public.events set merged_into = pg_temp.id('Опера'), import_status = 'withdrawn' where id = pg_temp.id('Опера, копія');

-- Одна збережена поїздка з поправками; відповідь — її стан.
create function pg_temp.saved(p_patch jsonb default '{}') returns jsonb language sql stable as $$
 select jsonb_build_object('id', pg_temp.id('Опера'), 'starts_at', pg_temp.near(0, '19:30'), 'home', 'Київ', 'city', 'Львів',
  'out_departs', pg_temp.near(0, '08:37'), 'out_arrives', pg_temp.near(0, '15:35'),
  'back_departs', pg_temp.near(0, '23:30'), 'back_arrives', pg_temp.near(1, '06:08')) || p_patch $$;
create function pg_temp.state(p_patch jsonb default '{}') returns text language sql as $$
 select public.check_trips(jsonb_build_array(pg_temp.saved(p_patch)))->0->>'state' $$;
-- Потяг, якого в базі нема, у p_day-й день від обходу Києва – Львова.
create function pg_temp.crawled(p_way text, p_day integer) returns jsonb language sql stable as $$
 select jsonb_build_object(p_way || '_departs', d.day, p_way || '_arrives', d.day + interval '5 hours')
 from (select ((loaded_at at time zone 'Europe/Kyiv')::date + p_day + time '12:34') at time zone 'Europe/Kyiv' as day
  from private.train_routes where from_city = 'Київ' and to_city = 'Львів') d $$;
create function pg_temp.fails(p_sql text) returns text language plpgsql as $$
begin execute p_sql; return null; exception when others then return sqlstate || ' ' || sqlerrm; end $$;

do $$
declare v jsonb; v_id uuid := pg_temp.id('Опера');
begin
 v := public.trip('Київ', v_id);
 assert v->'event'->>'id' = v_id::text and v->'out'->>'number' = '9' and v->'backs'->0->'run'->>'number' = '43' and v->'backs'->1->>'kind' = 'sunday',
  format('поїздка на обрану подію, хоч відбір 0: %s', v);
 assert public.trip('Київ', pg_temp.id('Недільна'))->'backs' = jsonb_build_array(jsonb_build_object('kind', 'sunday', 'same_day', false,
  'run', private.train_json('Львів', 'Київ', pg_temp.near(1, '16:25'), pg_temp.near(1, '22:22'), '1', false, now()))), 'неділя належить до вчорашньої суботи';
 assert public.trip('Київ', pg_temp.id('Опера, копія'))->'event'->>'id' = v_id::text, 'зведена копія веде на живу подію';
 assert public.trip('Київ', pg_temp.id('У пʼятницю')) is null and public.trip('Київ', gen_random_uuid()) is null and public.trip('Київ', null) is null
  and public.trip('Львів', v_id) is null, 'не складається — null';

 assert public.check_trips(jsonb_build_array(pg_temp.saved())) = jsonb_build_array(jsonb_build_object('id', v_id, 'state', 'ok')), 'форма відповіді';
 assert public.check_trips('[]') = '[]', 'порожньо';
 assert pg_temp.state(jsonb_build_object('id', gen_random_uuid())) = 'off_sale', 'зникла подія: чи скасували, не знаємо';
 assert pg_temp.state(jsonb_build_object('id', pg_temp.id('Опера, копія'))) = 'ok', 'зведена копія — не скасування';
 assert public.check_trips(jsonb_build_array(pg_temp.saved(jsonb_build_object('id', pg_temp.id('Опера, копія')))))->0->>'id' = pg_temp.id('Опера, копія')::text, 'id — той, що спитали';
 assert pg_temp.state(jsonb_build_object('starts_at', pg_temp.near(0, '19:00'))) = 'moved', 'інший час';
 assert pg_temp.state(jsonb_build_object('out_departs', pg_temp.near(0, '08:36'))) = 'out_gone', 'нема туди';
 assert pg_temp.state(jsonb_build_object('back_departs', pg_temp.near(0, '23:31'))) = 'back_gone', 'нема назад';
 assert pg_temp.state(jsonb_build_object('out_departs', pg_temp.near(0, '08:36'), 'back_departs', pg_temp.near(0, '23:31'))) = 'out_gone', 'нема обох';
 -- Прибуття посунулось на кілька хвилин — потяг той самий; виїзд посунувся — уже інший.
 assert pg_temp.state(jsonb_build_object('out_arrives', pg_temp.near(0, '15:15'), 'back_arrives', pg_temp.near(1, '06:28'))) = 'ok', 'прибуття на 20 хв інше';
 assert pg_temp.state(jsonb_build_object('out_arrives', pg_temp.near(0, '15:05'), 'back_arrives', pg_temp.near(1, '06:38'))) = 'ok', 'рівно 30 хв';
 assert pg_temp.state(jsonb_build_object('out_arrives', pg_temp.near(0, '15:04'))) = 'out_gone' and pg_temp.state(jsonb_build_object('out_arrives', pg_temp.near(0, '16:06'))) = 'out_gone', 'туди: прибуття на 31 хв інше';
 assert pg_temp.state(jsonb_build_object('back_arrives', pg_temp.near(1, '05:37'))) = 'back_gone' and pg_temp.state(jsonb_build_object('back_arrives', pg_temp.near(1, '06:39'))) = 'back_gone', 'назад: прибуття на 31 хв інше';
 assert pg_temp.state(jsonb_build_object('out_departs', pg_temp.near(0, '08:32'))) = 'out_gone' and pg_temp.state(jsonb_build_object('back_departs', pg_temp.near(0, '23:35'))) = 'back_gone', 'виїзд на 5 хв інший';
 -- Обхід бачить від свого дня по 36-й після нього (DAYS у tools/timetable/crawl.py). Поза цим рейсу в базі нема, але він не «зник».
 assert pg_temp.state(pg_temp.crawled('back', 36)) = 'back_gone' and pg_temp.state(pg_temp.crawled('out', 36)) = 'out_gone', 'останній день обходу';
 assert pg_temp.state(pg_temp.crawled('back', 37)) = 'unknown' and pg_temp.state(pg_temp.crawled('out', 37)) = 'unknown', 'наступний день після обходу';
 assert pg_temp.state(pg_temp.crawled('back', 0)) = 'back_gone' and pg_temp.state(pg_temp.crawled('out', 0)) = 'out_gone', 'день обходу';
 assert pg_temp.state(pg_temp.crawled('back', -1)) = 'unknown' and pg_temp.state(pg_temp.crawled('out', -1)) = 'unknown', 'день до обходу';
 -- Рядок, якого обхід не розібрав, міг бути саме цим потягом. Знайденому потягу й іншому напрямку він не заважає.
 update private.train_routes set skipped = 1 where from_city = 'Київ' and to_city = 'Львів';
 assert pg_temp.state() = 'ok', 'обидва потяги знайдено';
 assert pg_temp.state(jsonb_build_object('out_departs', pg_temp.near(0, '08:36'))) = 'unknown', 'туди: нерозібраний рядок';
 assert pg_temp.state(jsonb_build_object('back_departs', pg_temp.near(0, '23:31'))) = 'back_gone', 'назад усе розібрано';
 assert pg_temp.state(jsonb_build_object('out_departs', pg_temp.near(0, '08:36'), 'back_departs', pg_temp.near(0, '23:31'))) = 'back_gone', 'про туди не знаємо, а назад точно нема';
 update private.train_routes set skipped = 1 where from_city = 'Львів' and to_city = 'Київ';
 assert pg_temp.state(jsonb_build_object('back_departs', pg_temp.near(0, '23:31'))) = 'unknown', 'назад: нерозібраний рядок';
 update private.train_routes set skipped = 0 where from_city in ('Київ', 'Львів') and to_city in ('Київ', 'Львів');
 assert pg_temp.state(jsonb_build_object('home', 'Париж')) = 'unknown', 'напрямку не знаємо';
 assert pg_temp.state(jsonb_build_object('city', 'Одеса')) = 'moved', 'джерело виправило місто події';
 update private.train_routes set loaded_at = now() - interval '8 days' where from_city = 'Львів' and to_city = 'Київ';
 assert pg_temp.state() = 'unknown', 'напрямок назад старший за 7 діб';
 assert pg_temp.state(jsonb_build_object('out_departs', pg_temp.near(0, '08:36'))) = 'unknown', 'за старим розкладом не кажемо «нема»';
 assert public.trip('Київ', v_id) is null, 'і поїздки нема';
 update private.train_routes set loaded_at = now() - interval '1 day' where from_city = 'Львів' and to_city = 'Київ';
 update private.train_routes set loaded_at = now() - interval '8 days' where from_city = 'Київ' and to_city = 'Львів';
 assert pg_temp.state() = 'unknown', 'напрямок туди старший за 7 діб';
 update public.events set status = 'cancelled' where id = v_id;
 assert pg_temp.state() = 'cancelled', 'скасування видно й за старим розкладом';
 update public.events set status = 'hidden' where id = v_id;
 assert pg_temp.state() = 'cancelled', 'сховала людина';
 -- Знята з афіші — ще не скасована: це каже лише стан події, і той самий, що на її картці.
 update public.events set import_status = 'withdrawn', status = 'published' where id = v_id;
 assert pg_temp.state() = 'off_sale', 'зникла з продажу, і старий розклад цього не ховає';
 insert into private.event_state(event_id, state, starts_at) values (v_id, 'cancelled', pg_temp.near(0, '19:30'));
 update private.flags set enabled = false where name = 'event_changes';
 assert pg_temp.state() = 'off_sale', 'перемикач вимкнено: картка стану не показує, і поїздка теж';
 update private.flags set enabled = true where name = 'event_changes';
 assert pg_temp.state() = 'cancelled', 'скасовано за станом';
 update private.event_state set state = 'postponed' where event_id = v_id;
 assert pg_temp.state() = 'postponed' and pg_temp.state(jsonb_build_object('starts_at', pg_temp.near(0, '19:00'))) = 'postponed', 'відкладено, хоч який був час';
 update private.event_state set state = 'unknown' where event_id = v_id;
 assert pg_temp.state() = 'off_sale', 'не знайшли в продажу';
 update private.event_state set state = 'scheduled' where event_id = v_id;
 assert pg_temp.state() = 'off_sale', 'продавці ще мовчать, а подію вже знято';
 update private.event_state set state = 'cancelled', starts_at = pg_temp.near(1, '19:30') where event_id = v_id;
 assert pg_temp.state() = 'off_sale', 'стан про інший час нічого не каже';
 delete from private.event_state where event_id = v_id;
 update private.train_routes set loaded_at = now() - interval '1 day' where from_city = 'Київ' and to_city = 'Львів';
 -- «Не знайшли в продажу» нагадувань не знімає, тож не сміє сховати ні зниклого потяга, ні іншого часу.
 assert pg_temp.state() = 'off_sale', 'і за свіжим розкладом';
 assert pg_temp.state(jsonb_build_object('out_departs', pg_temp.near(0, '08:36'))) = 'out_gone' and pg_temp.state(jsonb_build_object('back_departs', pg_temp.near(0, '23:31'))) = 'back_gone', 'потяга нема';
 assert pg_temp.state(jsonb_build_object('id', gen_random_uuid(), 'out_departs', pg_temp.near(0, '08:36'))) = 'out_gone', 'ні події, ні потяга';
 assert pg_temp.state(jsonb_build_object('starts_at', pg_temp.near(0, '19:00'))) = 'moved', 'інший час';
 update public.events set import_status = 'live' where id = v_id;
 assert pg_temp.state() = 'ok', 'усе повернулось';

 assert pg_temp.fails($q$select public.trips('Париж')$q$) = '22023 INVALID_CITY' and pg_temp.fails('select public.trips(null)') = '22023 INVALID_CITY'
  and pg_temp.fails($q$select public.trip('Париж', gen_random_uuid())$q$) = '22023 INVALID_CITY', 'дім «Париж»';
 assert pg_temp.fails($q$select public.trips('Київ', array_fill('art'::text, array[13]))$q$) = '22023 INVALID_INTERESTS'
  and pg_temp.fails($q$select public.trips('Київ', array['art', null])$q$) = '22023 INVALID_INTERESTS'
  and pg_temp.fails($q$select public.trips('Київ', '{{art},{music}}')$q$) = '22023 INVALID_INTERESTS', 'чужі інтереси';
 assert pg_temp.fails($q$select public.trips('Київ', '{}'), public.trips('Київ', null)$q$) is null, 'без інтересів — можна';
 assert jsonb_array_length(public.check_trips((select jsonb_agg(pg_temp.saved()) from generate_series(1, 20)))) = 20, '20 поїздок — можна';
 assert pg_temp.fails('select public.check_trips((select jsonb_agg(pg_temp.saved()) from generate_series(1, 21)))') = '22023 INVALID_TRIPS', '21 поїздка';
 assert (select bool_and(coalesce(pg_temp.fails(format('select public.check_trips(%L::jsonb)', x)), '') = '22023 INVALID_TRIPS')
  from unnest(array[null, '{}', '"x"', '[1]', '[{}]', '[[]]', '[[{"id": "7"}]]', (jsonb_build_array(pg_temp.saved('{"id": [["x"]]}')))::text,
   (jsonb_build_array(pg_temp.saved('{"out_departs": "infinity"}')))::text, (jsonb_build_array(pg_temp.saved('{"back_arrives": "2027-01-09 08:00 Mars/Base"}')))::text, (jsonb_build_array(pg_temp.saved('{"starts_at": "завтра"}')))::text,
   (jsonb_build_array(pg_temp.saved('{"id": "7"}')))::text, (jsonb_build_array(pg_temp.saved() - 'home'))::text]) x), 'зіпсоване тіло';
end $$;

-- ---- Права
do $$ begin
 assert (select bool_and(has_function_privilege(r, f, 'execute')) from unnest(array['anon', 'authenticated']) r,
  unnest(array['public.trips(text,text[])', 'public.trip(text,uuid)', 'public.check_trips(jsonb)']) f), 'три public — усім';
 assert not exists (select 1 from unnest(array['anon', 'authenticated']) r, pg_proc p where p.pronamespace = 'private'::regnamespace
  and p.proname in ('trip_matches', 'uz_url', 'trip_city_json', 'trip_event_json', 'train_json', 'trips_json', 'trip_board')
  and has_function_privilege(r, p.oid, 'execute')), 'private.* закриті';
 assert not has_column_privilege('anon', 'public.events', 'trip', 'select') and not has_column_privilege('authenticated', 'public.events', 'trip', 'select')
  and not has_column_privilege('anon', 'public.events', 'trip_why', 'select'), 'events.trip закрито';
end $$;
select set_config('test.id', pg_temp.id('Опера')::text, true), set_config('test.saved', jsonb_build_array(pg_temp.saved())::text, true);
set local role anon;
do $$
declare v jsonb := public.trips('Київ', '{music}');
begin
 assert jsonb_array_length(v->'weekends') = 4 and v->'home'->>'city' = 'Київ', 'trips гостю';
 assert public.trip('Київ', current_setting('test.id')::uuid)->'city'->>'city' = 'Львів', 'trip гостю';
 assert public.check_trips(current_setting('test.saved')::jsonb)->0->>'state' = 'ok', 'check_trips гостю';
end $$;
reset role;

select 'PASS: trips' as result;
rollback;
