-- Запускати адміністратором бази. Усе відкочується. «Зберемо — проведемо» (docs/gathering.md): межі GATHER_INVALID, збір
-- на порозі записом, підтвердженою заявкою, місцями поза «Поряд» і меншим мінімумом; «Проводимо попри все»;
-- GATHER_CLOSED; рішення не відкочується; null у update_event — не чіпати, 0 — прибрати; крон за p_now; звичайні події
-- без змін.
begin;

create temp table sent(payload jsonb) on commit drop;
create or replace function private.notify_push(p_payload jsonb) returns void language sql security definer set search_path='' as $$
 insert into pg_temp.sent values (p_payload);
$$;
grant select on pg_temp.sent to authenticated;
update private.flags set enabled=false where name='gathering';

-- Початок — о 20:00 за Києвом через чотири дні, дедлайн — о 18:00: нагадування о 12:00 (не тихі години), о 07:00 — тихі.
select set_config('test.start',((date_trunc('day',now() at time zone 'Europe/Kyiv')+interval '4 days 20 hours') at time zone 'Europe/Kyiv')::text,true);
select set_config('test.by',(current_setting('test.start')::timestamptz-interval '2 hours')::text,true);
select set_config('test.'||k,gen_random_uuid()::text,true) from unnest(array['host','host2','a','b','c','d']) k;
insert into auth.users(id,email,raw_user_meta_data)
select current_setting('test.'||k)::uuid,'poruch-gather-'||k||'-'||current_setting('test.'||k)||'@example.invalid',
 jsonb_build_object('display_name','G','birth_date','1990-01-01')
from unnest(array['host','host2','a','b','c','d']) k;

create function pg_temp.mk(p_capacity integer, p_min integer, p_by timestamptz, p_approval boolean default false, p_entry text default null)
returns uuid language sql as $$
 select public.create_event(p_id=>gen_random_uuid(),p_title=>'Gather test',p_description=>'Перевірка порога «Зберемо»',
  p_category=>'social',p_city=>'Kyiv',p_address=>'Podil',p_latitude=>50.46,p_longitude=>30.52,
  p_starts_at=>current_setting('test.start')::timestamptz,p_ends_at=>current_setting('test.start')::timestamptz+interval '3 hours',
  p_time_zone=>'Europe/Kyiv',p_capacity=>p_capacity,p_approval_required=>p_approval,p_entry=>p_entry,
  p_gather_min=>p_min,p_gather_by=>p_by);
$$;
create function pg_temp.edit(p_id uuid, p_capacity integer, p_min integer, p_by timestamptz) returns uuid language sql as $$
 select public.update_event(p_id=>p_id,p_title=>'Gather test',p_description=>'Перевірка порога «Зберемо»',
  p_category=>'social',p_city=>'Kyiv',p_address=>'Podil',p_latitude=>50.46,p_longitude=>30.52,
  p_starts_at=>current_setting('test.start')::timestamptz,p_ends_at=>current_setting('test.start')::timestamptz+interval '3 hours',
  p_time_zone=>'Europe/Kyiv',p_capacity=>p_capacity,p_gather_min=>p_min,p_gather_by=>p_by);
$$;
-- Як застосунки 1.5.x: без gather-параметрів.
create function pg_temp.edit_old(p_id uuid, p_capacity integer) returns uuid language sql as $$
 select public.update_event(p_id,'Gather test','Перевірка порога «Зберемо»','social','Kyiv','Podil',50.46,30.52,
  current_setting('test.start')::timestamptz,current_setting('test.start')::timestamptz+interval '3 hours','Europe/Kyiv',p_capacity,null);
$$;
create function pg_temp.as_user(p_key text) returns void language sql as $$
 select set_config('request.jwt.claim.sub',current_setting('test.'||p_key),true);
$$;
-- Рядок події напряму: клієнт таблицю не читає.
create function pg_temp.ev(p_id uuid) returns public.events language sql security definer as $$
 select * from public.events where id=p_id;
$$;
create function pg_temp.state(p_id uuid) returns text language sql as $$
 select coalesce((pg_temp.ev(p_id)).gather_state,'none');
$$;
create function pg_temp.gather_pushes(p_id uuid) returns setof jsonb language sql as $$
 select payload from pg_temp.sent where payload->>'type'='gather' and payload->>'event_id'=p_id::text;
$$;

set local role authenticated;
do $$
declare by_ timestamptz := current_setting('test.by')::timestamptz; start_ timestamptz := current_setting('test.start')::timestamptz;
 e1 uuid; e2 uuid; e3 uuid; e4 uuid; e5 uuid; e6 uuid; e0 uuid; r record;
begin
 -- Організатор створює до шести подій на добу: межі й звичайна подія — від другого.
 perform pg_temp.as_user('host2');

 -- Межі: мінімум 2…місткість, обидва поля, дедлайн від +30 хв до −1 год від початку, лише запис через «Поряд».
 begin perform pg_temp.mk(4,1,by_); raise exception 'min 1 accepted'; exception when sqlstate '22023' then assert sqlerrm='GATHER_INVALID','min below 2'; end;
 begin perform pg_temp.mk(4,5,by_); raise exception 'min over capacity accepted'; exception when sqlstate '22023' then assert sqlerrm='GATHER_INVALID','min over capacity'; end;
 begin perform pg_temp.mk(4,3,null); raise exception 'min without deadline accepted'; exception when sqlstate '22023' then assert sqlerrm='GATHER_INVALID','pair'; end;
 begin perform pg_temp.mk(4,3,now()+interval '10 minutes'); raise exception 'deadline too soon accepted'; exception when sqlstate '22023' then assert sqlerrm='GATHER_INVALID','30 minutes'; end;
 begin perform pg_temp.mk(4,3,start_-interval '30 minutes'); raise exception 'deadline too late accepted'; exception when sqlstate '22023' then assert sqlerrm='GATHER_INVALID','hour before start'; end;
 begin perform pg_temp.mk(null,3,by_,false,'open'); raise exception 'open entry accepted'; exception when sqlstate '22023' then assert sqlerrm='GATHER_INVALID','signup only'; end;
 perform pg_temp.mk(4,4,start_-interval '1 hour');

 -- Звичайна подія — як раніше: без порога, звичайне скасування й звичайний пуш.
 e0 := pg_temp.mk(4,null,null);
 assert (select gather_min is null and gather_by is null and gather_state is null from public.event_details(e0)),'plain event has no threshold';
 begin perform public.confirm_gathering(e0); raise exception 'plain event confirmed'; exception when sqlstate '22023' then assert sqlerrm='GATHER_INVALID','no threshold to confirm'; end;
 perform pg_temp.as_user('host');

 -- e1: на порозі через запис. Видно всім: деталі й картки.
 e1 := pg_temp.mk(4,3,by_);
 assert (select gather_min=3 and gather_by=by_ and gather_state='gathering' and attendee_count=0 from public.event_details(e1)),'gathering in details';
 assert (select c->>'gather_state'='gathering' and (c->>'gather_min')::int=3 from jsonb_array_elements(public.event_cards_by_ids(array[e1])) c),'gathering in cards';
 perform public.set_offline_taken(e1,1);
 perform pg_temp.as_user('a'); perform public.join_event(e1);
 assert pg_temp.state(e1)='gathering','2 of 3 still gathering';
 assert (select gather_state='gathering' and attendee_count=2 from public.event_details(e1)),'guest sees 2 and gathering';
 perform pg_temp.as_user('b'); perform public.join_event_web(e1);
 assert pg_temp.state(e1)='gathered','third seat gathers the event';
 assert (select array_agg(p) from pg_temp.gather_pushes(e1) p)=array[jsonb_build_object('type','gather','change','gathered','event_id',e1,'forced',false)],'one gathered push';
 -- Рішення не відкочується, коли хтось відписався.
 perform public.leave_event(e1);
 assert pg_temp.state(e1)='gathered' and (select attendee_count=2 from public.event_details(e1)),'leaving does not undo the decision';
 -- Після рішення поріг не міняється; той самий (і null — «не чіпати») проходить.
 perform pg_temp.as_user('host');
 begin perform pg_temp.edit(e1,4,2,by_); raise exception 'changed after decision'; exception when sqlstate 'P0001' then assert sqlerrm='GATHER_CLOSED','closed for edit'; end;
 begin perform pg_temp.edit(e1,4,0,null); raise exception 'removed after decision'; exception when sqlstate 'P0001' then assert sqlerrm='GATHER_CLOSED','closed for removal'; end;
 perform pg_temp.edit(e1,4,3,by_);
 perform pg_temp.edit(e1,4,null,null);
 assert pg_temp.state(e1)='gathered' and (pg_temp.ev(e1)).gather_min=3,'same or omitted threshold keeps the decision';
 begin perform public.confirm_gathering(e1); raise exception 'confirmed twice'; exception when sqlstate 'P0001' then assert sqlerrm='GATHER_CLOSED','confirm after decision'; end;

 -- e2: заявки не рахуються, поки організатор не прийняв.
 e2 := pg_temp.mk(4,2,by_,true);
 perform pg_temp.as_user('c'); perform public.join_event(e2);
 perform pg_temp.as_user('d'); perform public.join_event(e2);
 assert pg_temp.state(e2)='gathering' and (select attendee_count=0 from public.event_details(e2)),'requests do not count';
 perform pg_temp.as_user('host');
 perform public.approve_member(e2,current_setting('test.c')::uuid);
 assert pg_temp.state(e2)='gathering','one approved of two';
 perform public.approve_member(e2,current_setting('test.d')::uuid);
 assert pg_temp.state(e2)='gathered','approval gathers the event';

 -- e3: місця поза «Поряд».
 e3 := pg_temp.mk(5,3,by_);
 perform pg_temp.as_user('a'); perform public.join_event(e3);
 perform pg_temp.as_user('host'); perform public.set_offline_taken(e3,2);
 assert pg_temp.state(e3)='gathered' and (pg_temp.ev(e3)).gathered_at is not null,'offline seats gather the event';

 -- e4: менший мінімум, уже досягнутий, — одразу; update_event без порога (1.5.x) чи з null його не прибирає;
 -- мінімум без дедлайну й місткість нижче мінімуму — ні.
 e4 := pg_temp.mk(5,4,by_);
 perform pg_temp.as_user('a'); perform public.join_event(e4);
 perform pg_temp.as_user('b'); perform public.join_event(e4);
 perform pg_temp.as_user('host');
 perform pg_temp.edit_old(e4,5);
 assert pg_temp.state(e4)='gathering' and (pg_temp.ev(e4)).gather_min=4 and (pg_temp.ev(e4)).gather_by=by_,'1.5.x edit keeps the threshold';
 perform pg_temp.edit(e4,5,null,now()+interval '2 hours');
 assert pg_temp.state(e4)='gathering' and (pg_temp.ev(e4)).gather_min=4 and (pg_temp.ev(e4)).gather_by=by_,'null min keeps the threshold';
 begin perform pg_temp.edit(e4,3,null,null); raise exception 'capacity below min'; exception when sqlstate '22023' then assert sqlerrm='GATHER_INVALID','capacity below min'; end;
 begin perform pg_temp.edit(e4,5,2,null); raise exception 'min without deadline'; exception when sqlstate '22023' then assert sqlerrm='GATHER_INVALID','deadline required with min'; end;
 perform pg_temp.edit(e4,5,2,by_);
 assert pg_temp.state(e4)='gathered','lower min already reached gathers at once';

 -- e5: «Проводимо попри все» — лише організатор; організатору не дзвонимо (forced).
 e5 := pg_temp.mk(5,4,by_);
 perform pg_temp.as_user('a'); perform public.join_event(e5);
 begin perform public.confirm_gathering(e5); raise exception 'stranger confirmed'; exception when sqlstate '42501' then assert sqlerrm='NOT_ORGANIZER','organizer only'; end;
 perform pg_temp.as_user('host');
 perform public.confirm_gathering(e5);
 assert pg_temp.state(e5)='gathered','confirmed';
 assert (select p->>'forced' from pg_temp.gather_pushes(e5) p)='true','forced push';
 begin perform public.confirm_gathering(e5); raise exception 'confirmed twice'; exception when sqlstate 'P0001' then assert sqlerrm='GATHER_CLOSED','confirm twice'; end;

 -- e6: прибрати поріг, поки збирається.
 e6 := pg_temp.mk(5,3,by_);
 perform pg_temp.edit(e6,5,0,null);
 assert (select gather_min is null and gather_by is null and gather_state is null from public.event_details(e6)),'threshold removed';
 -- Новий поріг: дедлайн знову перевіряється.
 begin perform pg_temp.edit(e6,5,3,now()+interval '5 minutes'); raise exception 'new deadline too soon'; exception when sqlstate '22023' then assert sqlerrm='GATHER_INVALID','new deadline checked'; end;
 perform pg_temp.edit(e6,5,3,by_);
 assert pg_temp.state(e6)='gathering','threshold set by edit';
 perform set_config('test.e6',e6::text,true);
 perform set_config('test.e0',e0::text,true);
 perform set_config('test.e1',e1::text,true);
end $$;

-- Крон: без прапорця нічого; поза вікном і в тихі години — без нагадування; одне нагадування; за дедлайном — скасування.
reset role;
select set_config('request.jwt.claim.sub','',true);
do $$
declare by_ timestamptz := current_setting('test.by')::timestamptz; e6 uuid := current_setting('test.e6')::uuid;
 e0 uuid := current_setting('test.e0')::uuid; e1 uuid := current_setting('test.e1')::uuid;
begin
 insert into public.event_members(event_id,user_id,status) values (e6,current_setting('test.a')::uuid,'approved');
 assert private.resolve_gatherings(by_+interval '1 minute')=0 and pg_temp.state(e6)='gathering','flag off: nothing';
 update private.flags set enabled=true where name='gathering';
 perform private.resolve_gatherings(by_-interval '13 hours');
 perform private.resolve_gatherings(by_-interval '11 hours');
 assert not exists(select 1 from pg_temp.gather_pushes(e6)),'no reminder outside the window or at night';
 perform private.resolve_gatherings(by_-interval '6 hours');
 perform private.resolve_gatherings(by_-interval '5 hours');
 assert (select array_agg(p) from pg_temp.gather_pushes(e6) p)=array[jsonb_build_object('type','gather','change','gather_short','event_id',e6)],'one reminder';
 delete from pg_temp.sent;
 perform private.resolve_gatherings(by_+interval '1 minute');
 assert (select status='cancelled' and gather_state='unmet' from public.events where id=e6),'deadline cancels';
 assert (select array_agg(p) from pg_temp.gather_pushes(e6) p)=array[jsonb_build_object('type','gather','change','unmet','event_id',e6,'forced',false)],'unmet push';
 assert not exists(select 1 from pg_temp.sent where payload->>'type'='event' and payload->>'event_id'=e6::text),'no plain cancel push';
 assert (select status='published' and gather_state='gathered' from public.events where id=e1),'gathered event stays';
 assert (select status='published' and gather_state is null from public.events where id=e0),'plain event untouched';
end $$;

-- Звичайне ручне скасування — як було.
set local role authenticated;
select set_config('request.jwt.claim.sub',current_setting('test.host'),true);
do $$ begin
 perform pg_temp.as_user('a'); perform public.join_event(current_setting('test.e0')::uuid);
 perform pg_temp.as_user('host2'); perform public.cancel_event(current_setting('test.e0')::uuid);
 assert (select count(*)=1 from pg_temp.sent where payload=jsonb_build_object('type','event','kind','cancelled','event_id',current_setting('test.e0')::uuid)),'manual cancel push as before';
end $$;

set local role anon;
select set_config('request.jwt.claim.sub','',true);
do $$ begin
 begin perform public.confirm_gathering(current_setting('test.e1')::uuid); raise exception 'guest confirmed';
 exception when insufficient_privilege then null; end;
end $$;
reset role;
select 'PASS: gathering thresholds, decisions, cron and pushes' as result;
rollback;
