-- Запускати адміністратором бази. Усе відкочується. Дайджест порціями (private.run_digests): кожен пристрій — рівно раз,
-- перерваний прогін продовжується з того самого місця, порожня порція не спиняє решту, прев'ю digest_due рахує всіх.
begin;
delete from private.devices;
create temp table sent(token text) on commit drop;
create or replace function private.notify_push(p_payload jsonb) returns void language sql security definer set search_path='' as $$
 insert into pg_temp.sent values (p_payload->>'token');
$$;
insert into public.event_sources(slug,name,kind,base_url) values ('test_digest','Test','manual','https://example.invalid');
-- Наступний четвер, 18:14 за Києвом.
create temp table clock on commit drop as
 select (date_trunc('week', now() at time zone 'Europe/Kyiv') + interval '10 days 18 hours 14 minutes') at time zone 'Europe/Kyiv' as thu;
create function pg_temp.thu() returns timestamptz language sql as $$ select thu from pg_temp.clock $$;
insert into public.events(id,title,description,category,city,address,latitude,longitude,starts_at,ends_at,time_zone,origin,source_id,source_uid,import_status,quality,created_at)
select gen_random_uuid(),'Концерт '||i,'','music','Ocean','Buoy',-41.1,-31.1,pg_temp.thu()+x.at,pg_temp.thu()+x.at+interval '2 hours',
 'Europe/Kyiv','import',(select id from public.event_sources where slug='test_digest'),gen_random_uuid()::text,'live',0.9,pg_temp.thu()-interval '40 days'
from generate_series(1,14) i cross join lateral (select case when i<=7 then interval '2 days' else interval '9 days' end+i%7*interval '1 hour' as at) x;
-- 25 пристроїв з афішею; перші десять за абеткою — у місті без подій: їм нічого сказати, і вони не мають зупинити решту.
insert into private.devices(token,platform,city,interests,slots,bells,last_seen)
select case when i<=10 then '0' else 'f' end||lpad(i::text,3,'0')||repeat('a',60),'ios',case when i<=10 then 'Desert' else 'Ocean' end,'{music}','{}',
 case when i=35 then '{0}'::integer[] else '{8}'::integer[] end,pg_temp.thu()-interval '3 days' from generate_series(1,35) i;

-- Зони сорока чужих людей над тими самими подіями: «поруч» не читає всі зони на кожну подію (`enable_nestloop = off`).
insert into private.radar_devices(token,platform,city) select 'e'||lpad(i::text,3,'0')||repeat('a',60),'ios','Ocean' from generate_series(1,40) i;
insert into private.zone_areas(token,key,area) select token,'c:-41.100,-31.100,1000',
 gis.st_buffer(gis.st_setsrid(gis.st_makepoint(-31.1,-41.1),4326)::gis.geography,1000) from private.radar_devices where token like 'e___aaaa%';
do $$
declare v_before bigint; v_read bigint;
begin
 select coalesce(seq_tup_read,0)+coalesce(idx_tup_fetch,0) into v_before from pg_stat_xact_user_tables where relid='private.zone_areas'::regclass;
 perform count(*) from private.digest_due(8,pg_temp.thu());
 select coalesce(seq_tup_read,0)+coalesce(idx_tup_fetch,0)-v_before into v_read from pg_stat_xact_user_tables where relid='private.zone_areas'::regclass;
 assert v_read<=(select count(*) from private.devices)*(select count(*) from private.zone_areas),format('зон прочитано: %s',v_read);
end $$;

do $$
declare v_all integer := (select count(*) from private.digest_due(8,pg_temp.thu()));
begin
 assert v_all=24,format('прев''ю рахує всіх: %s',v_all);
 assert private.run_digests(pg_temp.thu()-interval '1 hour')=0 and not exists(select 1 from sent),'17:14 — рано';
 -- Бюджет часу нульовий: одна порція за виклик.
 assert private.run_digests(pg_temp.thu(),4,interval '0')=0,'перша порція — самі порожні';
 assert private.run_digests(pg_temp.thu()+interval '1 minute',4,interval '0')=0,'друга теж';
 assert private.run_digests(pg_temp.thu()+interval '2 minutes',4,interval '0')=2,'третя дійшла до афіші';
 assert private.run_digests(pg_temp.thu()+interval '3 minutes',4)=22,'решта — за один виклик';
 assert private.run_digests(pg_temp.thu()+interval '4 minutes',4)=0,'готово: далі нічого';
 assert (select count(*)=24 and count(distinct token)=24 from sent),'кожному рівно раз';
 assert (select count(*)=24 from private.digest_due(8,pg_temp.thu()+interval '7 days')),'після прогону прев''ю знову рахує всіх';
 assert private.run_digests(pg_temp.thu()+interval '7 days',4)=24,'наступного тижня — новий прогін';
 assert not has_function_privilege('anon','private.run_digests(timestamptz,integer,interval)','execute'),'закрито для клієнтів';
end $$;

select 'PASS: digest batches' as result;
rollback;
