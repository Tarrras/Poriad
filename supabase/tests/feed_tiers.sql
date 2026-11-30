-- Запускати адміністратором бази. Фікстури не зберігаються.
-- Щаблі видачі — 20261205120000_feed_tiers: закріплена, подія організатора, афіша; час — лише всередині щабля.
begin;
select set_config('test.host',gen_random_uuid()::text,true),set_config('test.room',gen_random_uuid()::text,true),
 set_config('test.word','tierword'||replace(gen_random_uuid()::text,'-',''),true);
insert into auth.users(id,email,raw_user_meta_data) values
 (current_setting('test.host')::uuid,'poruch-tiers-host-'||current_setting('test.host')||'@example.invalid',jsonb_build_object('display_name','Host','birth_date','1990-01-01'));
insert into public.event_sources(slug,name,kind,base_url,enabled) values ('test_tiers','Test','manual','https://example.invalid',true);

-- Афіша: найраніша — без піна, найпізніша — закріплена.
insert into public.events(id,title,description,category,city,address,latitude,longitude,starts_at,ends_at,time_zone,
 origin,source_id,source_uid,import_status,quality)
select gen_random_uuid(),t||' '||current_setting('test.word'),'','music','Kyiv','Podil',50.46,30.52,now()+s,now()+s+interval '2 hours',
 'Europe/Kyiv','import',(select id from public.event_sources where slug='test_tiers'),t,'live',0.9
from (values ('Soon',interval '1 day'),('Pinned',interval '9 days')) v(t,s);
insert into private.event_pins(event_id) select id from public.events where title='Pinned '||current_setting('test.word');

set local role authenticated;
do $$ begin
 perform set_config('request.jwt.claim.sub',current_setting('test.host'),true);
 perform public.create_event(current_setting('test.room')::uuid,'Room '||current_setting('test.word'),'Board games night','games','Kyiv','Podil',50.46,30.52,
  now()+interval '5 days',now()+interval '5 days 3 hours','Europe/Kyiv',10);
end $$;
reset role;

set local role anon;
do $$
declare d jsonb; v_order text[];
begin
 d := public.discover_events(50.0,30.0,51.0,31.0,null,null,null,current_setting('test.word'),false,5000,24,false);
 select array_agg(split_part(r->>6,' ',1)||':'||(r->>15) order by n) into v_order
  from jsonb_array_elements(d->'index') with ordinality x(r,n);
 assert v_order = array['Pinned:0','Room:1','Soon:2'], format('pin, organizer, listing: %s', v_order);
 assert d->'index'->0->>14 = '1' and d->'index'->1->14 = 'null'::jsonb, 'position 15 still flags the pin for older builds';
end $$;
reset role;
select 'PASS: feed_tiers' as result;
rollback;
