-- Запускати адміністратором бази. Усе відкочується. Дайджест із сервера (docs/digest-angles.md): кожен привід, пороги,
-- чергування, жодної головної події двічі, слоти, дитяче лише на вибір, сплячі й контрольна група, година й день за
-- Києвом, облік відкриттів, старі застосунки без дайджесту, нові — без `winback`, поїздка (`trip`) замість решти приводів.
begin;

delete from private.devices;
create temp table sent(payload jsonb) on commit drop;
create or replace function private.notify_push(p_payload jsonb) returns void language sql security definer set search_path='' as $$
 insert into pg_temp.sent values (p_payload);
$$;
insert into public.event_sources(slug,name,kind,base_url) values ('test_digest','Test','manual','https://example.invalid');

-- Наступний четвер, 18:10 за Києвом: завжди попереду, тож події живі для `is_listed`.
create temp table clock on commit drop as
 select (date_trunc('week', now() at time zone 'Europe/Kyiv') + interval '10 days 18 hours 10 minutes') at time zone 'Europe/Kyiv' as thu;
create function pg_temp.thu() returns timestamptz language sql as $$ select thu from pg_temp.clock $$;
create function pg_temp.at(p interval) returns timestamptz language sql as $$
 select ((pg_temp.thu() at time zone 'Europe/Kyiv')::date + p) at time zone 'Europe/Kyiv'
$$;
-- p_at — від четверга за Києвом ('2 days 12:00' — субота, полудень), p_born — скільки до четверга подія вже в афіші.
create function pg_temp.ev(p_city text, p_title text, p_category text, p_at interval, p_born interval default '40 days', p_lon double precision default -31.1)
returns void language sql as $$
 insert into public.events(id,title,description,category,city,address,latitude,longitude,starts_at,ends_at,time_zone,
  origin,source_id,source_uid,import_status,quality,created_at)
 values (gen_random_uuid(),p_title,'',p_category,p_city,'Buoy',-41.1,p_lon,pg_temp.at(p_at),pg_temp.at(p_at)+interval '2 hours',
  'Europe/Kyiv','import',(select id from public.event_sources where slug='test_digest'),gen_random_uuid()::text,'live',0.9,pg_temp.thu()-p_born)
$$;

create function pg_temp.tok(p_seed text, p_holdout boolean) returns text language plpgsql as $$
declare i integer := 0; v text;
begin
 loop
  v := md5(p_seed || i) || md5(p_seed);
  exit when (abs(hashtext(v)::bigint) % 5 = 0) = p_holdout;
  i := i + 1;
 end loop;
 return v;
end $$;
create temp table names(name text primary key, token text) on commit drop;
create function pg_temp.dev(p_name text, p_city text, p_interests text[], p_age interval default '3 days', p_slots text[] default '{}', p_holdout boolean default false, p_bells integer[] default '{8}')
returns void language plpgsql as $$
declare v text := pg_temp.tok(p_name, p_holdout);
begin
 insert into pg_temp.names values (p_name, v);
 insert into private.devices(token,platform,city,interests,slots,bells,last_seen) values (v,'ios',p_city,p_interests,p_slots,p_bells,pg_temp.thu()-p_age);
end $$;
create function pg_temp.t(p_name text) returns text language sql as $$ select token from pg_temp.names where name = p_name $$;
create function pg_temp.pick(p_name text, p_bell integer default 8) returns text language sql as $$
 select concat_ws(' ', d.angle, d.genre, d.total, '«' || e.title || '»') from private.digest_due(p_bell, pg_temp.thu()) d
 join public.events e on e.id = d.lead where d.token = pg_temp.t(p_name)
$$;

-- Ocean: музики 7 (не рідкісна), стендапу 4, дитячого 3 — усе на вихідних; одна «Їжа» у вівторок після них.
select pg_temp.ev('Ocean','Концерт ' || i,'music',interval '2 days 12:00' + i * interval '1 hour') from generate_series(1,7) i;
select pg_temp.ev('Ocean','Стендап ' || i,'comedy',interval '3 days 12:00' + i * interval '1 hour') from generate_series(1,4) i;
select pg_temp.ev('Ocean','Казка ' || i,'kids',interval '2 days 10:00') from generate_series(1,3) i;
select pg_temp.ev('Ocean','Дегустація','food',interval '5 days 19:00');
select pg_temp.ev('Ocean','Нічна дегустація (18+)','food',interval '4 days 19:00');
select pg_temp.ev('Ocean','Пізня дегустація','food',interval '20 hours');
-- Bay: самих стендапів 7, і чотири з них додали вчора.
select pg_temp.ev('Bay','Жарт ' || i,'comedy',interval '2 days 12:00' + i * interval '1 hour', case when i > 3 then interval '1 day' else interval '40 days' end) from generate_series(1,7) i;
-- Cape: 10 нових концертів і 8 нових стендапів, усі концерти раніше.
select pg_temp.ev('Cape','Гурт ' || i,'music',interval '2 days 10:00' + i * interval '1 minute',interval '1 day') from generate_series(1,10) i;
select pg_temp.ev('Cape','Сміх ' || i,'comedy',interval '3 days 10:00' + i * interval '1 minute',interval '1 day') from generate_series(1,8) i;
-- Pond: дві події — мало для вікна.
select pg_temp.ev('Pond','Раз','music',interval '2 days 12:00');
select pg_temp.ev('Pond','Два','music',interval '3 days 12:00');
-- Reef: рідкісний жанр, але в прокаті з трьох сеансів, — не рідкість.
select pg_temp.ev('Reef','Щоденний тур','tours',interval '2 days 12:00' + i * interval '1 day') from generate_series(0,2) i;

-- Isle: одна рідкісна подія аж за три тижні — про неї кажемо раз і мовчимо.
select pg_temp.ev('Isle','Єдиний вечір','games',interval '22 days 19:00');

select pg_temp.dev('isle','Isle','{games}');
select pg_temp.dev('food','Ocean','{food,music}');
select pg_temp.dev('comedy','Bay','{comedy}', interval '2 days');
select pg_temp.dev('fresh_many','Cape','{music,comedy}', interval '2 days');
select pg_temp.dev('comedy_today','Bay','{comedy}', interval '1 hour');
select pg_temp.dev('blank','Ocean','{}');
select pg_temp.dev('kids','Ocean','{kids}');
select pg_temp.dev('day','Bay','{comedy}', interval '1 hour', '{weekend_day}');
select pg_temp.dev('pond','Pond','{comedy}');
select pg_temp.dev('reef','Reef','{tours}');
select pg_temp.dev('weekdays','Ocean','{food}', interval '3 days', '{weekday_evening}', false, '{0}');
-- Dune: наступний вівторок — три вечірні й одна денна. Дзвоники є, а коли вільно — не сказано, чи не про будні.
select pg_temp.ev('Dune','Пізній джаз ' || i,'music',interval '5 days 20:00' + i * interval '10 minutes') from generate_series(1,3) i;
select pg_temp.ev('Dune','Ранковий джаз','music',interval '5 days 12:00');
select pg_temp.dev('both','Dune','{}', interval '1 hour', '{}', false, '{8,0}');
select pg_temp.dev('monday','Dune','{}', interval '1 hour', '{weekend_day}', false, '{0}');
select pg_temp.dev('thursday','Ocean','{}', interval '3 days', '{weekday_evening}');
select pg_temp.dev('near','Bay','{comedy}', interval '1 hour');
insert into private.radar_devices(token,platform,city) values (pg_temp.t('near'),'ios','Bay');
insert into private.zone_areas(token,key,area) values (pg_temp.t('near'),'c:-41.100,-31.100,1000',
 gis.st_buffer(gis.st_setsrid(gis.st_makepoint(-31.1,-41.1),4326)::gis.geography, 1000));
select pg_temp.dev('asleep','Ocean','{food,music}', interval '30 days');
select pg_temp.dev('asleep_blank','Ocean','{}', interval '30 days');
select pg_temp.dev('asleep_hold','Ocean','{food}', interval '30 days', '{}', true);
select pg_temp.dev('gone','Ocean','{food}', interval '85 days');
select pg_temp.dev('old','Ocean','{food}', interval '30 days');
update private.devices set slots = null where token = pg_temp.t('old');

do $$ begin
 assert pg_temp.pick('food') = 'rare food 1 «Дегустація»', format('рідкісне: %s', pg_temp.pick('food'));
 -- Єдина «Їжа»: «18+» і та, що почнеться за дві години, не рахуються.
 assert pg_temp.pick('comedy') = 'fresh 4 «Жарт 4»', format('нове, відколи заходила: %s', pg_temp.pick('comedy'));
 assert pg_temp.pick('fresh_many') = 'fresh 12 «Сміх 1»', format('нового — дюжина, першим рідший жанр: %s', pg_temp.pick('fresh_many'));
 assert (select count(*) from public.events e, private.digest_due(8, pg_temp.thu()) d where d.token = pg_temp.t('fresh_many')
  and e.id = any(d.event_ids) and e.category = 'comedy') = 6, 'жанри по черзі, порівну';
 assert pg_temp.pick('comedy_today') = 'genre comedy 7 «Жарт 1»', format('щойно заходила — нового нема, лишається жанр: %s', pg_temp.pick('comedy_today'));
 assert pg_temp.pick('near') = 'near 7 «Жарт 1»', format('у моїх місцях: %s', pg_temp.pick('near'));
 assert pg_temp.pick('blank') = 'genre comedy 4 «Стендап 1»', format('без інтересів — жанр міста, від меншого: %s', pg_temp.pick('blank'));
 assert pg_temp.pick('kids') like 'rare kids 3 %', format('дитяче тому, хто обрав: %s', pg_temp.pick('kids'));
 assert pg_temp.pick('day') = 'genre comedy 4 «Жарт 1»', format('лише денні сеанси вихідних: %s', pg_temp.pick('day'));
 assert pg_temp.pick('pond') is null, 'менше трьох подій — тиша';
 assert pg_temp.pick('reef') is null, 'щоденний прокат — не рідкість';
 assert pg_temp.pick('weekdays') is null, 'дзвоник у неділю — у четвер мовчимо';
 assert pg_temp.pick('blank', 0) is null, 'дзвоник у четвер — у неділю мовчимо';
 assert pg_temp.pick('both', 0) = 'genre music 3 «Пізній джаз 1»', format('вільного часу не сказано — вечори: %s', pg_temp.pick('both', 0));
 assert pg_temp.pick('monday', 0) = 'genre music 3 «Пізній джаз 1»', format('вільні вихідні будням не заважають: %s', pg_temp.pick('monday', 0));
 assert pg_temp.pick('thursday') = pg_temp.pick('blank'), format('вільні будні вихідним не заважають: %s', pg_temp.pick('thursday'));
 assert (select not exists (select 1 from public.events e where e.id = any(d.event_ids) and e.category = 'kids')
  from private.digest_due(8, pg_temp.thu()) d where d.token = pg_temp.t('blank')), 'дитячого без вибору нема';
 assert pg_temp.pick('asleep') = 'rare food 1 «Дегустація»', 'сплячому — сильний привід';
 assert pg_temp.pick('asleep_blank') is null, 'сплячому слабкого не шлемо';
 assert pg_temp.pick('gone') is null, 'після 84 днів — тиша';
 assert pg_temp.pick('old') is null, 'старий застосунок планує сам';
 assert exists (select 1 from private.winback_due(pg_temp.thu()) where token = pg_temp.t('old')), 'і лишається на winback';
 assert not exists (select 1 from private.winback_due(pg_temp.thu()) where token = pg_temp.t('asleep')), 'новому winback не йде';
 assert (select holdout from private.digest_due(8, pg_temp.thu()) where token = pg_temp.t('asleep_hold')), 'контрольна група';
 assert not (select holdout from private.digest_due(8, pg_temp.thu()) where token = pg_temp.t('food')), 'активних не тримаємо без дайджесту';
end $$;

-- Година й день за Києвом; журнал і пейлоад.
do $$
declare p jsonb; v_id uuid; v_all integer := (select count(*) from private.digest_due(8, pg_temp.thu()));
begin
 assert private.send_digests(pg_temp.thu() - interval '1 hour') = 0, '17:10 — рано';
 assert private.send_digests(pg_temp.thu() + interval '1 hour') = 0, '19:10 — пізно';
 assert private.send_digests(pg_temp.thu() + interval '1 day') = 0, 'пʼятниця ввечері — ніхто дзвоника не ставив';
 assert not exists (select 1 from private.digest_sends), 'поза годиною нічого не записано';
 assert private.send_digests(pg_temp.thu()) = v_all - 1, 'усім, крім контрольної групи';
 assert (select count(*) from private.digest_sends) = v_all, 'записано й контрольну';
 assert (select array_agg(name order by name) from pg_temp.names n join private.digest_sends s using (token) where s.asleep) = '{asleep,asleep_hold}', 'хто спав — записано';
 assert not exists (select 1 from pg_temp.sent where payload->>'token' = pg_temp.t('asleep_hold')), 'контрольній — без пушу';
 assert private.send_digests(pg_temp.thu() + interval '20 minutes') = 0, 'другий прогін тієї ж години нічого не повторює';
 select payload into p from pg_temp.sent where payload->>'token' = pg_temp.t('food');
 assert p @> '{"type":"digest","kind":"weekend","angle":"rare","genre":"food","city":"Ocean","total":1,"title":"Дегустація","time_zone":"Europe/Kyiv"}', format('пейлоад: %s', p);
 v_id := (p->>'digest_id')::uuid;
 assert jsonb_array_length(public.digest_set(v_id)->'event_ids') = 1, 'набір за id';
 assert (select opened_at is not null from private.digest_sends where id = v_id), 'відкриття записано';
 assert public.digest_set((select id from private.digest_sends where token = pg_temp.t('asleep_hold'))) is null, 'контрольна група набору не має';
 assert public.digest_set(gen_random_uuid()) is null, 'чужий id — порожньо';
end $$;

-- Поїздка (docs/digest-angles.md): дім — Ocean, місто лише для поїздок Tides, тож справжні потяги й події сюди не входять.
-- Вихідні — найдальші, чий понеділок уже в продажу: від четверга це за 16 днів.
insert into private.trip_cities(city,to_form,in_form,from_form,latitude,longitude,stations,trips_only) values ('Tides','','','',-41,-31,'{}',true);
insert into private.train_routes(from_city,to_city,loaded_at,runs) values ('Ocean','Tides',pg_temp.thu(),1),('Tides','Ocean',pg_temp.thu(),1);
create function pg_temp.run(p_from text, p_to text, p_departs interval, p_arrives interval) returns void language sql as $$
 insert into private.train_runs(from_city,to_city,departs_at,arrives_at,number,fast) values (p_from,p_to,pg_temp.at(p_departs),pg_temp.at(p_arrives),'1',false)
$$;
select pg_temp.run('Ocean','Tides','16 days 08:37','16 days 13:00'), pg_temp.run('Tides','Ocean','16 days 23:30','17 days 06:08');
create function pg_temp.far(p_title text, p_category text, p_at interval, p_trip integer default 2) returns void language sql as $$
 select pg_temp.ev('Tides',p_title,p_category,p_at);
 update public.events set trip = p_trip where title = p_title and city = 'Tides'
$$;
-- Порядок `trip_matches` — вечір перед днем, потім за часом: перший — стендап, хоч що в людини в інтересах.
select pg_temp.far('Орган','art','16 days 15:00'), pg_temp.far('Стендап у Tides','comedy','16 days 19:00'), pg_temp.far('Rock Legends','music','16 days 19:30');
select pg_temp.far('Ляльки','games','16 days 16:00',1), pg_temp.far('Наступної суботи','art','23 days 15:00');
create function pg_temp.rider(p_name text, p_interests text[], p_slots text[] default '{}', p_age interval default '3 days', p_holdout boolean default false,
 p_bells integer[] default '{8}', p_city text default 'Ocean') returns void language sql as $$
 select pg_temp.dev(p_name,p_city,p_interests,p_age,p_slots,p_holdout,p_bells);
 update private.devices set trips = true where token = (select token from pg_temp.names where name = p_name)
$$;
select pg_temp.rider('ride','{food,music}'), pg_temp.rider('ride_blank','{}'), pg_temp.rider('ride_games','{games}'), pg_temp.rider('ride_food','{food}'),
 pg_temp.rider('ride_day','{}','{weekend_day}'), pg_temp.rider('ride_evening','{}','{weekend_evening}'), pg_temp.rider('ride_day_music','{music}','{weekend_day}'),
 pg_temp.rider('ride_weekdays','{}','{weekday_evening}'), pg_temp.rider('ride_nowhere','{music}',p_city => null), pg_temp.rider('ride_elsewhere','{comedy}',p_city => 'Bay'),
 pg_temp.rider('ride_asleep','{}',p_age => '30 days'), pg_temp.rider('ride_hold','{}',p_age => '30 days',p_holdout => true),
 pg_temp.rider('ride_sunday','{}',p_bells => '{0}'), pg_temp.dev('walk','Ocean','{food,music}'), pg_temp.dev('walk_blank','Ocean','{}');
do $$ declare r record; begin
 assert pg_temp.pick('ride') = 'trip music 1 «Rock Legends»', format('поїздка замість рідкісного, у своєму жанрі, хоч у місті є краща: %s', pg_temp.pick('ride'));
 assert pg_temp.pick('walk') = 'rare food 1 «Дегустація»', format('без `trips` — як завжди: %s', pg_temp.pick('walk'));
 assert pg_temp.pick('ride_blank') = 'trip comedy 1 «Стендап у Tides»', format('без інтересів — найкраща, і вечірня: %s', pg_temp.pick('ride_blank'));
 assert coalesce(pg_temp.pick('ride_games'), '') not like 'trip%', format('у жанрі лише «якщо вже там»: %s', pg_temp.pick('ride_games'));
 assert pg_temp.pick('ride_food') = 'rare food 1 «Дегустація»', format('у жанрі поїздки нема — наявні приводи: %s', pg_temp.pick('ride_food'));
 assert pg_temp.pick('ride_day') = 'trip art 1 «Орган»', format('вільно вдень: %s', pg_temp.pick('ride_day'));
 assert pg_temp.pick('ride_evening') = 'trip comedy 1 «Стендап у Tides»', format('вільно ввечері: %s', pg_temp.pick('ride_evening'));
 assert pg_temp.pick('ride_day_music') like 'genre music %', format('концерт увечері, а вільно вдень: %s', pg_temp.pick('ride_day_music'));
 assert pg_temp.pick('ride_weekdays') = 'trip comedy 1 «Стендап у Tides»', format('про вихідні не казала — годиться все: %s', pg_temp.pick('ride_weekdays'));
 assert pg_temp.pick('ride_nowhere') is null, 'без міста — тиша, як тепер';
 assert pg_temp.pick('ride_elsewhere') not like 'trip%', format('потягів звідси нема: %s', pg_temp.pick('ride_elsewhere'));
 assert pg_temp.pick('ride_asleep') = 'trip comedy 1 «Стендап у Tides»', format('сплячому — теж: %s', pg_temp.pick('ride_asleep'));
 assert (select holdout from private.digest_due(8, pg_temp.thu()) where token = pg_temp.t('ride_hold')), 'кожен пʼятий сплячий — контрольна група';
 select * into r from private.digest_due(8, pg_temp.thu()) where token = pg_temp.t('ride');
 assert r.saturday = (pg_temp.thu() at time zone 'Europe/Kyiv')::date + 16, format('вихідні за 16 днів: %s', r.saturday);
 assert r.out_departs = pg_temp.at('16 days 08:37') and r.back = 'night' and r.event_ids = array[r.lead] and r.kind = 'weekend', format('поїздка: %s', r);
 assert (select saturday is null and out_departs is null and back is null from private.digest_due(8, pg_temp.thu()) where token = pg_temp.t('walk')), 'в інших приводів поїздки нема';
 -- Про ту саму суботу кажуть від вівторка (за 18 днів) до неділі (за 13). У понеділок її понеділок ще не продають.
 assert (select saturday from private.digest_due(0, pg_temp.at('3 days 18:10')) where token = pg_temp.t('ride_sunday')) = (pg_temp.thu() at time zone 'Europe/Kyiv')::date + 16, 'від неділі — за 13 днів';
 update private.devices set bells = '{2,3}' where token = pg_temp.t('ride_sunday');
 assert (select saturday from private.digest_due(3, pg_temp.at('-2 days 10:10')) where token = pg_temp.t('ride_sunday')) = (pg_temp.thu() at time zone 'Europe/Kyiv')::date + 16, 'від вівторка — за 18 днів';
 assert coalesce((select angle from private.digest_due(2, pg_temp.at('-3 days 18:10')) where token = pg_temp.t('ride_sunday')), '') <> 'trip', 'у понеділок — ще ні';
end $$;

-- Порядок — як на дошці: у місті вечірня перед ранковою, хоч до ранкової потяг швидший; між містами — за дорогою тієї події,
-- яку людина справді отримає. На орган їхати 4:23, на вечірнє в Tides — 6:30, у Reef — 5 годин.
insert into private.trip_cities(city,to_form,in_form,from_form,latitude,longitude,stations,trips_only) values ('Reef','','','',-42,-32,'{}',true);
insert into private.train_routes(from_city,to_city,loaded_at,runs) values ('Ocean','Reef',pg_temp.thu(),1),('Reef','Ocean',pg_temp.thu(),1);
select pg_temp.run('Ocean','Tides','16 days 10:00','16 days 16:30');
do $$ begin
 assert pg_temp.pick('ride_blank') = 'trip comedy 1 «Стендап у Tides»', format('до ранкової швидше, а кличемо на вечірню: %s', pg_temp.pick('ride_blank'));
 assert pg_temp.pick('ride_day') = 'trip art 1 «Орган»', format('вільно лише вдень: %s', pg_temp.pick('ride_day'));
 perform pg_temp.run('Ocean','Reef','16 days 08:00','16 days 13:00'), pg_temp.run('Reef','Ocean','16 days 23:30','17 days 06:08'),
  pg_temp.ev('Reef','Прибій','comedy','16 days 18:00'), pg_temp.ev('Reef','Прибій удень','art','16 days 15:00');
 update public.events set trip = 2 where city = 'Reef';
 assert pg_temp.pick('ride_blank') = 'trip comedy 1 «Прибій»', format('5 годин до вечірньої — менше за 6:30: %s', pg_temp.pick('ride_blank'));
 assert pg_temp.pick('ride_day') = 'trip art 1 «Орган»', format('удень 4:23 — менше за 5 годин: %s', pg_temp.pick('ride_day'));
 delete from public.events where city = 'Reef';
 delete from private.train_runs where from_city = 'Ocean' and departs_at = pg_temp.at('16 days 10:00') or 'Reef' in (from_city, to_city);
end $$;

-- Слово про потяг назад — за справжнім виїздом (`TripRules.backWhen`): колонка «night» — лише місце в перемикачі.
create function pg_temp.back(p_event interval, p_departs interval, p_arrives interval) returns text language plpgsql as $$
begin
 delete from private.train_runs where from_city = 'Tides';
 perform pg_temp.run('Tides','Ocean',p_departs,p_arrives);
 update public.events set starts_at = pg_temp.at(p_event), ends_at = pg_temp.at(p_event) + interval '2 hours' where title = 'Rock Legends' and city = 'Tides';
 return (select back from private.digest_due(8, pg_temp.thu()) where token = pg_temp.t('ride') and angle = 'trip');
end $$;
do $$ begin
 assert pg_temp.back('16 days 19:30','17 days 00:40','17 days 07:00') = 'night', 'після півночі — теж «уночі»';
 assert pg_temp.back('16 days 15:00','16 days 19:29','17 days 01:00') = 'saturday', 'після ранкової події — у суботу';
 assert pg_temp.back('16 days 19:30','17 days 16:25','17 days 22:22') = 'sunday', 'нічного нема — у неділю';
 assert pg_temp.back('17 days 13:00','17 days 20:00','18 days 05:30') = 'sunday', 'недільний потяг, удома вранці в понеділок';
 assert pg_temp.back('17 days 13:00','17 days 21:05','18 days 05:30') = 'night', 'недільний нічний';
 assert pg_temp.back('16 days 19:30','18 days 00:30','18 days 06:30') = 'monday_night', format('виїзд уже в понеділок: %s', pg_temp.back('16 days 19:30','18 days 00:30','18 days 06:30'));
 assert pg_temp.back('16 days 19:30','16 days 23:30','17 days 06:08') = 'night', 'і назад до звичайного';
end $$;

-- Застарілий розклад — без поїздок.
update private.train_routes set loaded_at = pg_temp.thu() - interval '7 days 1 minute' where from_city = 'Ocean';
do $$ begin assert pg_temp.pick('ride') = 'rare food 1 «Дегустація»', format('розклад старший за 7 діб: %s', pg_temp.pick('ride')); end $$;
update private.train_routes set loaded_at = pg_temp.thu() where from_city = 'Ocean';

-- Раз на 14 днів і ніколи двічі про ту саму подію, хоч коли вона була й чи не була головною в іншому приводі.
create function pg_temp.sent_trip(p_title text, p_ago interval, p_angle text default 'trip') returns text language plpgsql as $$
begin
 delete from private.digest_sends where token = pg_temp.t('ride_blank');
 insert into private.digest_sends(token,kind,angle,lead,event_ids,asleep,holdout,sent_at)
 select pg_temp.t('ride_blank'),'weekend',p_angle,e.id,array[e.id],false,false,pg_temp.thu()-p_ago from public.events e where e.title = p_title and e.city = 'Tides';
 return pg_temp.pick('ride_blank');
end $$;
do $$ declare p jsonb; v_id uuid; begin
 assert pg_temp.sent_trip('Наступної суботи','13 days') = pg_temp.pick('walk_blank'), format('13 днів тому вже була: %s', pg_temp.pick('ride_blank'));
 assert pg_temp.sent_trip('Наступної суботи','14 days') = 'trip comedy 1 «Стендап у Tides»', format('14 днів — знову: %s', pg_temp.pick('ride_blank'));
 -- Крон приходить із похибкою в секунди: рівно два тижні тому мало не стати «13 днів і 23 години».
 assert pg_temp.sent_trip('Наступної суботи',interval '14 days' - interval '3 seconds') = 'trip comedy 1 «Стендап у Tides»', 'той самий день тижня';
 assert pg_temp.sent_trip('Стендап у Tides','14 days') = 'trip music 1 «Rock Legends»', format('та сама подія — ні: %s', pg_temp.pick('ride_blank'));
 assert pg_temp.sent_trip('Стендап у Tides','200 days') = 'trip music 1 «Rock Legends»', 'і через пів року';
 assert pg_temp.sent_trip('Стендап у Tides','14 days','city') = 'trip music 1 «Rock Legends»', 'і коли була головною в іншому приводі';
 -- Та сама вистава з іншого джерела: лапки й хвіст у дужках (`private.title_key`, як у `trip_matches`).
 update public.events set title = '«Стендап у Tides» (НАДТ)' where title = 'Наступної суботи' and city = 'Tides';
 assert pg_temp.sent_trip('«Стендап у Tides» (НАДТ)','14 days') = 'trip music 1 «Rock Legends»', format('те саме під іншим написанням — ні: %s', pg_temp.pick('ride_blank'));

 perform private.send_digests(pg_temp.thu());
 select payload into p from pg_temp.sent where payload->>'token' = pg_temp.t('ride');
 assert p @> jsonb_build_object('type','digest','kind','weekend','angle','trip','genre','music','city','Ocean','to_city','Tides','total',1,'title','Rock Legends','back','night',
  'saturday',(pg_temp.thu() at time zone 'Europe/Kyiv')::date + 16,'lead',(select id from public.events where title='Rock Legends' and city='Tides')), format('пейлоад: %s', p);
 assert (p->>'out_departs')::timestamptz = pg_temp.at('16 days 08:37'), 'виїзд';
 assert (select payload ?| array['saturday','out_departs','back','lead','to_city'] from pg_temp.sent where payload->>'token' = pg_temp.t('walk')) = false, 'інші приводи — той самий пейлоад';
 assert not exists (select 1 from pg_temp.sent where payload->>'token' = pg_temp.t('ride_hold')), 'контрольній — без пушу';
 assert (select angle = 'trip' and holdout from private.digest_sends where token = pg_temp.t('ride_hold')), 'але записано';
 assert (select saturday = (pg_temp.thu() at time zone 'Europe/Kyiv')::date + 16 from private.digest_sends where token = pg_temp.t('ride')), 'вихідні записано';
 v_id := (p->>'digest_id')::uuid;
 assert public.digest_set(v_id) @> '{"angle":"trip","genre":"music"}' and jsonb_array_length(public.digest_set(v_id)->'event_ids') = 1, 'набір — одна подія';
 assert (select opened_at is not null from private.digest_sends where id = v_id), 'відкриття поїздки записано';
end $$;
-- Далі — лише про решту приводів.
delete from private.devices where token in (select token from pg_temp.names where name like 'ride%' or name like 'walk%');

-- Чотири тижні поспіль: привід не повторюється двічі поспіль, та сама подія не буває головною двічі.
select pg_temp.ev('Ocean',c || ' тижня ' || w || '.' || i, c, w * interval '7 days' + interval '2 days 12:00' + i * interval '1 hour', (6 - 7 * w) * interval '1 day')
 from generate_series(1,3) w, generate_series(1,5) i, unnest(array['music','comedy','food']) c;
do $$
declare w integer;
begin
 for w in 1..3 loop perform private.send_digests(pg_temp.thu() + w * interval '7 days'); end loop;
 assert (select count(*) from private.digest_sends where token = pg_temp.t('food')) = 4, 'чотири тижні — чотири дайджести';
 assert (select count(distinct lead) from private.digest_sends where token = pg_temp.t('food')) = 4, 'головна подія щоразу інша';
 assert not exists (select 1 from (select angle, lag(angle) over (order by sent_at) was from private.digest_sends where token = pg_temp.t('food')) x where angle = was),
  format('привід чергується: %s', (select string_agg(angle || coalesce(':' || genre, ''), ' → ' order by sent_at) from private.digest_sends where token = pg_temp.t('food')));
 assert (select count(*) from private.digest_sends where token = pg_temp.t('isle')) = 1, 'про ту саму подію вдруге не пишемо';
 assert (select string_agg(sent_at::date - pg_temp.thu()::date || '', ',' order by sent_at) from private.digest_sends where token = pg_temp.t('asleep')) = '0,14', 'сплячому — раз на два тижні';
end $$;

-- Дзвоники: Cove — по чотири події вранці (11:00) і ввечері (19:00) щодня наступного тижня. Числа — ті самі, що в
-- `DigestRulesTest.everyBellTellsAboutWhatIsToItsRight`.
select pg_temp.ev('Cove','Половина ' || day || '.' || hour || '.' || i,'music',day * interval '1 day' + hour * interval '1 hour')
 from generate_series(4,10) day, unnest(array[11,19]) hour, generate_series(1,4) i;
create function pg_temp.told(p_bells integer[], p_bell integer) returns table(kind text, total integer) language plpgsql as $$
begin
 update private.devices set bells = p_bells where token = pg_temp.t('bell');
 -- Мить дзвінка: неділя ввечері — за три дні після четверга, далі по пів доби.
 return query select d.kind, d.total from private.digest_due(p_bell, pg_temp.at(interval '3 days' + (p_bell + 1) / 2 * interval '1 day'
  + case p_bell % 2 when 0 then interval '18 hours 10 minutes' else interval '10 hours 10 minutes' end)) d where d.token = pg_temp.t('bell');
end $$;
select pg_temp.dev('bell','Cove','{}', interval '1 hour', '{weekday_day,weekday_evening,weekend_day,weekend_evening}');
do $$ declare v integer[]; v_pair integer[]; begin
 select array_agg((select total from pg_temp.told(array[b], b)) order by b) into v from generate_series(0,13) b;
 assert v = '{56,52,48,44,40,36,32,28,24,20,16,12,8,4}', format('кожен дзвоник — про все праворуч: %s', v);
 foreach v_pair slice 1 in array array[[0,8],[4,11],[2,3],[1,13]] loop
  assert (select total from pg_temp.told(v_pair, v_pair[1])) + (select total from pg_temp.told(v_pair, v_pair[2])) = v[v_pair[1] + 1],
   format('два дзвоники ділять тиждень без повторів і втрат: %s', v_pair);
 end loop;
 assert (select kind from pg_temp.told('{0,8}', 0)) = 'weekdays' and (select kind from pg_temp.told('{11,4}', 4)) = '4-11'
  and (select kind from pg_temp.told('{8}', 8)) = 'weekend' and (select kind from pg_temp.told('{12}', 12)) = '12', 'період у пуші';
end $$;

-- `touch_device`: старий виклик, новий із вільним часом, помилка, повернення.
create function pg_temp.rejected(p_slots text[]) returns text language plpgsql as $$
begin
 perform public.touch_device(repeat('ab', 32), 'ios', 'Київ', '{music}', p_slots, true);
 return null;
exception when sqlstate '22023' then return sqlerrm;
end $$;
create function pg_temp.rejected_bells(p_bells integer[]) returns text language plpgsql as $$
begin
 perform public.touch_device(repeat('ab', 32), 'ios', 'Київ', '{music}', '{}', true, p_bells);
 return null;
exception when sqlstate '22023' then return sqlerrm;
end $$;
grant execute on function pg_temp.rejected(text[]), pg_temp.rejected_bells(integer[]) to anon;
set local role anon;
do $$ begin
 perform public.touch_device(p_token => repeat('cd', 32), p_platform => 'ios', p_city => 'Київ', p_interests => '{music}');
 assert pg_temp.rejected('{morning}') = 'INVALID_SLOTS', 'невідомий слот';
 assert pg_temp.rejected(array['weekend_day', null]) = 'INVALID_SLOTS', 'null серед слотів';
 assert pg_temp.rejected('{weekend_day}') is null, 'вільний час приймається';
 assert pg_temp.rejected_bells('{14}') = 'INVALID_BELLS', 'такої зупинки нема';
 assert pg_temp.rejected_bells('{0,4,8}') = 'INVALID_BELLS', 'більше двох дзвоників';
 assert public.touch_device(repeat('ab', 32), 'ios', 'Київ', '{music}', '{weekend_day}', true, '{0,11}'), 'записано — так і каже';
 assert public.touch_device(repeat('ef', 32), 'ios', 'Київ', '{music}', '{}', true, '{8}', true), 'збірка, що вміє поїздки';
 perform public.touch_device(p_token => repeat('ee', 32), p_platform => 'ios', p_city => 'Київ', p_interests => '{music}', p_trips => null);
end $$;
reset role;
do $$ begin
 assert (select slots is null and quiet is null from private.devices where token = repeat('cd', 32)), 'старий застосунок — без дайджесту';
 assert (select slots = '{weekend_day}' and bells = '{0,11}' and quiet and not trips from private.devices where token = repeat('ab', 32)), 'новий записано, поїздок не вміє';
 assert (select trips from private.devices where token = repeat('ef', 32)), 'поїздки вміє';
 perform public.touch_device(repeat('ef', 32), 'ios', 'Київ', '{music}', '{}', true, '{8}');
 assert (select not trips from private.devices where token = repeat('ef', 32)), 'поставили старішу збірку — більше не вміє';
 assert (select not trips from private.devices where token = repeat('ee', 32)), 'null — не вміє';
 assert not has_table_privilege('anon', 'private.digest_sends', 'select'), 'журнал публічний ключ не бачить';
 assert not has_function_privilege('anon', 'private.digest_due(integer,timestamptz)', 'execute'), 'вибір публічний ключ не кличе';
 insert into private.digest_sends(token,kind,angle,event_ids,asleep,holdout,sent_at) values (repeat('ab', 32),'weekend','city','{}',false,false,now() - interval '2 days');
 perform public.touch_device(repeat('ab', 32), 'ios', 'Київ', '{music}', '{}', false);
 assert (select back_at is not null from private.digest_sends where token = repeat('ab', 32)), 'повернення записано';
end $$;

select 'PASS: digest' as result;
rollback;
