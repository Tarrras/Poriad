-- Запускати адміністратором бази. Усе відкочується. Міста лише для поїздок (20261225100000, docs/code/how-it-works.md):
-- таблиця міст, позначка `link_only` на імпорті (і після повторного імпорту), подію не видно в жодній видачі й пушах,
-- а за id і тим, хто її зберіг, вона доступна. Поруч — така сама подія у Львові: без неї перевірка нічого не доводить.
begin;

delete from private.radar_devices;
delete from public.follows;
delete from private.follow_pushes;
delete from private.follow_announced;
-- Щоб у «Кого слухаєте?» лишились тільки тестові артисти.
delete from public.event_artists;
create temp table sent(payload jsonb) on commit drop;
create or replace function private.notify_push(p_payload jsonb) returns void language sql security definer set search_path='' as $$
 insert into pg_temp.sent values (p_payload);
$$;
create or replace function private.push_endpoint(out url text, out secret text) language sql as $$ select 'https://example.invalid'::text, 'x'::text $$;

select set_config('test.run',gen_random_uuid()::text,true), set_config('test.user',gen_random_uuid()::text,true),
 set_config('test.host',gen_random_uuid()::text,true);
insert into auth.users(id,email,raw_user_meta_data)
select id::uuid,'poruch-trip-'||id||'@example.invalid',jsonb_build_object('display_name','T','birth_date','1990-01-01')
from unnest(array[current_setting('test.user'),current_setting('test.host')]) id;
insert into public.event_sources(slug,name,kind,base_url,weight,enabled)
values ('test_trip','Trip.test','manual','https://example.invalid',0.8,true);
insert into public.places(name,city,address,latitude,longitude,source) values
 ('Тестовий костел','Луцьк','Buoy, 1',-40.5,-30.5,'osm'),
 ('Тестовий костел у Львові','Львів','Buoy, 2',-40.6,-30.6,'osm');
insert into public.artists(name,key,kind,source) values
 ('Тестовий органіст','тестовий органіст','person','manual'),
 ('Тестовий органіст зі Львова','тестовий органіст зі львова','person','manual');

-- Справжній шлях щоденного імпорту: той самий виклик удруге — upsert наявної події.
create function pg_temp.ingest(p_uid text, p_city text, p_lat double precision, p_lon double precision, p_title text default 'Орган у костелі')
returns integer language sql as $$
 select private.ingest_offers(current_setting('test.run')::uuid, jsonb_build_array(jsonb_build_object(
  'id',gen_random_uuid(),'slug','test_trip','uid',p_uid,'url','https://example.invalid/'||p_uid,'title',p_title,
  'description','','category','music','city',p_city,'address','Buoy, 1','lat',p_lat,'lon',p_lon,
  'starts',date_trunc('hour',now())+interval '10 days','ends',date_trunc('hour',now())+interval '10 days 2 hours',
  'tz','Europe/Kyiv','dedupe',p_uid,'quality',0.9,'price',300)))
$$;
create function pg_temp.ev(p_uid text) returns uuid language sql as $$
 select o.event_id from public.event_offers o join public.event_sources s on s.id=o.source_id
 where s.slug='test_trip' and o.source_uid=p_uid $$;
create function pg_temp.hidden(p_uid text) returns boolean language sql as $$
 select link_only from public.events where id=pg_temp.ev(p_uid) $$;

select pg_temp.ingest('lutsk','Луцьк',-40.5,-30.5), pg_temp.ingest('lviv','Львів',-40.6,-30.6);
insert into public.event_artists(event_id,artist_id,role,position,how,confidence)
select pg_temp.ev(x.uid), a.id, 'headliner', 0, 'rules', 0.9
from (values ('lutsk','тестовий органіст'),('lviv','тестовий органіст зі львова')) x(uid,key)
join public.artists a on a.key=x.key;
insert into public.events(id,organizer_id,title,description,category,city,address,latitude,longitude,starts_at,ends_at,time_zone,capacity)
values (gen_random_uuid(),current_setting('test.host')::uuid,'Орган удома','Test description','social','Луцьк','Buoy',-40.5,-30.5,
 now()+interval '1 day',now()+interval '1 day 2 hours','Europe/Kyiv',10);

do $$ begin
 assert (select count(*) from private.trip_cities)=16, '16 міст';
 assert (select count(*) from private.trip_cities where trips_only)=11, '11 лише для поїздок';
 assert (select stations from private.trip_cities where city='Полтава')='{22590,22580}', 'у Полтави дві станції';
 assert (select count(*) from private.trip_cities t join public.city_curfews c using (city)
   where t.trips_only and c.starts='00:00' and c.ends='05:00')=11, 'комендантська 11 міст';
 assert not has_table_privilege('anon','private.trip_cities','select'), 'таблиця міст закрита';

 assert pg_temp.hidden('lutsk'), 'імпорт у Луцьку — лише за посиланням';
 assert not pg_temp.hidden('lviv'), 'імпорт у Львові — видимий';
 assert (select not link_only from public.events where title='Орган удома' and organizer_id=current_setting('test.host')::uuid),
  'подія людини в Луцьку — видима';

 -- Повторний імпорт (upsert) позначку не знімає; переїзд в інше місто в джерелі — знімає, назад — ставить.
 perform pg_temp.ingest('lutsk','Луцьк',-40.5,-30.5,'Орган у костелі, вечір');
 assert pg_temp.hidden('lutsk'), 'повторний імпорт';
 assert (select title from public.events where id=pg_temp.ev('lutsk'))='Орган у костелі, вечір', 'upsert справді переписав';
 perform pg_temp.ingest('lutsk','Львів',-40.5,-30.5);
 assert not pg_temp.hidden('lutsk'), 'тепер це Львів';
 perform pg_temp.ingest('lutsk','Луцьк',-40.5,-30.5);
 assert pg_temp.hidden('lutsk'), 'знову Луцьк';
end $$;

-- ---- Видачі: у кожній Львів є, Луцька нема.
create function pg_temp.seen(p_name text, p_result text, p_lutsk uuid, p_lviv uuid) returns void language plpgsql as $$
begin
 assert position(p_lviv::text in coalesce(p_result,'')) > 0, p_name||': контрольної події нема, перевірка порожня: '||left(coalesce(p_result,'null'),300);
 assert position(p_lutsk::text in coalesce(p_result,'')) = 0, p_name||': видно подію міста лише для поїздок';
end $$;

do $$
declare
 l uuid := pg_temp.ev('lutsk'); v uuid := pg_temp.ev('lviv');
 al uuid := (select id from public.artists where key='тестовий органіст');
 av uuid := (select id from public.artists where key='тестовий органіст зі львова');
 pl uuid := (select id from public.places where name='Тестовий костел');
 pv uuid := (select id from public.places where name='Тестовий костел у Львові');
begin
 assert (select place_id from public.events where id=l)=pl, 'подія в закладі';
 perform pg_temp.seen('discover_index',(select jsonb_agg(to_jsonb(x))::text from private.discover_index((-41)::float8,(-31)::float8,(-40)::float8,(-30)::float8,null,null,null,null,false,300,0,false) x),l,v);
 perform pg_temp.seen('discover_events',(select jsonb_agg(to_jsonb(x))::text from public.discover_events(-41.0,-31.0,-40.0,-30.0) x),l,v);
 perform pg_temp.seen('events_in_view',(select jsonb_agg(to_jsonb(x))::text from public.events_in_view(-41.0,-31.0,-40.0,-30.0) x),l,v);
 perform pg_temp.seen('search_events_in_view',(select jsonb_agg(to_jsonb(x))::text from public.search_events_in_view(-41.0,-31.0,-40.0,-30.0,p_text=>'Орган') x),l,v);
 perform pg_temp.seen('place_events',(select jsonb_agg(to_jsonb(x))::text from (select public.place_events(pl) union all select public.place_events(pv)) x),l,v);
 perform pg_temp.seen('artist_events',(select jsonb_agg(to_jsonb(x))::text from (select public.artist_events(al) union all select public.artist_events(av)) x),l,v);
 perform pg_temp.seen('search_places',public.search_places('Тестовий костел')::text,pl,pv);
 -- Пошук «Ваш заклад» у кабінеті: без міста — лише міста афіші, з названим містом — як завжди.
 perform pg_temp.seen('find_places',private.find_places('Тестовий костел',null)::text,pl,pv);
 assert private.find_places('Тестовий костел','Луцьк')->0->>'id'=pl::text and jsonb_array_length(private.find_places('Тестовий костел','Луцьк'))=1, 'find_places: місто названо';
 perform pg_temp.seen('search_artists',public.search_artists('Тестовий органіст')::text,al,av);
 perform pg_temp.seen('popular_artists',public.popular_artists(null)::text,al,av);
 perform pg_temp.seen('radar_events',(select jsonb_agg(to_jsonb(x))::text from private.radar_events(array[al,av]) x),l,v);
 insert into public.follows(user_id,target_kind,target_id)
 select current_setting('test.user')::uuid,x.kind,x.id from (values ('artist',al),('artist',av),('place',pl),('place',pv)) x(kind,id);
 perform pg_temp.seen('followed_events',(select jsonb_agg(to_jsonb(f))::text from private.followed_events f
   where f.user_id=current_setting('test.user')::uuid),l,v);
 -- Імпорту тут не буває й без позначки (лише кабінет), тож контролю нема.
 assert not exists (select 1 from public.indexed_event_ids('Луцьк',now()+interval '30 days') x where x=l), 'indexed_event_ids';

 -- Пуш гостю без міста: тільки про Львів.
 perform public.set_radar(md5('trip')||md5('trip2'),'ios',null,array[al,av]);
 update private.radar_artists set created_at=now()-interval '1 hour' where token=md5('trip')||md5('trip2');
 delete from pg_temp.sent;
 assert private.notify_radar_devices()=1, 'пуш радару';
 assert (select payload->'event_ids' from pg_temp.sent)=jsonb_build_array(v), 'пуш радару без Луцька: '||(select payload::text from pg_temp.sent);
end $$;

-- ---- «Підбірка»: подія міста лише для поїздок не рахується в жодному приводі. 2037 рік — справжніх подій там нема.
insert into public.events(id,title,description,category,city,address,latitude,longitude,starts_at,ends_at,time_zone,origin,source_id,source_uid,import_status,quality)
select gen_random_uuid(),'Орган у дайджесті','','music',c,'Buoy',-40.5,-30.5,'2037-12-26 19:00+02','2037-12-26 21:00+02','Europe/Kyiv','import',
 (select id from public.event_sources where slug='test_trip'),'digest '||c,'live',0.9 from unnest(array['Луцьк','Львів']) c;
insert into private.devices(token,platform,city,interests,slots,bells,last_seen)
select md5('digest'||c)||md5(c),'ios',c,'{music}','{}','{8}','2037-12-21 12:00+02' from unnest(array['Луцьк','Львів']) c;
do $$ begin
 assert (select link_only from public.events where source_uid='digest Луцьк'), 'і тут лише за посиланням';
 assert (select array_agg(d.city || ' ' || d.angle || ' ' || d.total) from private.digest_due(8,'2037-12-24 18:10+02') d
  where exists (select 1 from public.events e where e.id=any(d.event_ids) and e.title='Орган у дайджесті')) = '{Львів rare 1}', 'дайджест: лише Львів';
 assert not exists (select 1 from private.digest_due(8,'2037-12-24 18:10+02') where city='Луцьк'), 'у Луцьку слати нема про що';
end $$;

-- ---- За посиланням і за id подія є (сторінка /e/ і застосунок).
select set_config('test.lutsk',pg_temp.ev('lutsk')::text,true);
set local role anon;
select set_config('request.jwt.claim.sub','',true);
do $$ begin
 assert public.event_cards_by_ids(array[current_setting('test.lutsk')::uuid])->0->>'id'=current_setting('test.lutsk'), 'картка за id';
 assert (select count(*) from public.event_details(current_setting('test.lutsk')::uuid))=1, 'сторінка події';
end $$;
reset role;

-- ---- Хто зберіг, про скасування дізнається.
select private.set_event_changes(true);
insert into public.saved_events(user_id,event_id) values (current_setting('test.user')::uuid,pg_temp.ev('lutsk'));
delete from pg_temp.sent;
select private.record_offer_checks(jsonb_build_array(jsonb_build_object('offer_id',o.id,'why','vanished',
 'expected',o.starts_at,'url',o.canonical_url,'http',200,'verdict','cancelled','detail','{"raw":"EventCancelled"}'::jsonb)))
from public.event_offers o where o.event_id=pg_temp.ev('lutsk');
update private.event_change_pushes set send_after=now() where event_id=pg_temp.ev('lutsk') and sent_at is null and skipped is null;
select private.flush_event_change_pushes();
do $$ begin
 assert exists (select 1 from pg_temp.sent where payload->>'type'='change' and payload->>'event_id'=pg_temp.ev('lutsk')::text
   and payload->'user_ids' ? current_setting('test.user')), 'пуш про скасування тому, хто зберіг';
end $$;

select 'PASS: trip_cities' as result;
rollback;
