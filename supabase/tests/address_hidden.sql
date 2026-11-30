-- Запускати адміністратором бази. Фікстури не зберігаються.
-- «Адреса — лише учасникам» — 20261207120000_address_for_members.
begin;
select set_config('test.host',gen_random_uuid()::text,true),set_config('test.guest',gen_random_uuid()::text,true),
 set_config('test.room',gen_random_uuid()::text,true),set_config('test.door',gen_random_uuid()::text,true),
 set_config('test.word','hidden'||replace(gen_random_uuid()::text,'-',''),true);
insert into auth.users(id,email,raw_user_meta_data) values
 (current_setting('test.host')::uuid,'poruch-addr-host-'||current_setting('test.host')||'@example.invalid',jsonb_build_object('display_name','Host','birth_date','1990-01-01')),
 (current_setting('test.guest')::uuid,'poruch-addr-guest-'||current_setting('test.guest')||'@example.invalid',jsonb_build_object('display_name','Guest','birth_date','1990-01-01'));

-- Скільки разів подія є в індексі рамки й чи є в неї координати.
create function pg_temp.indexed(p_south float8, p_west float8, p_north float8, p_east float8, p_text text default null)
returns jsonb language sql as $$
 select x from jsonb_array_elements(public.discover_events(p_south,p_west,p_north,p_east,null,null,null,p_text,false,2000,0,false)->'index') x
 where x->>0 = current_setting('test.room');
$$;
grant execute on function pg_temp.indexed(float8,float8,float8,float8,text) to anon, authenticated;

set local role authenticated;
do $$
declare v record; x jsonb;
begin
 perform set_config('request.jwt.claim.sub',current_setting('test.host'),true);
 perform public.create_event(p_id => current_setting('test.room')::uuid, p_title => 'Room '||current_setting('test.word'),
  p_description => 'Board games night at home', p_category => 'games', p_city => 'Kyiv', p_address => 'Секретна, 7', p_latitude => 50.4321, p_longitude => 30.5432,
  p_starts_at => now()+interval '2 days', p_ends_at => now()+interval '2 days 3 hours', p_time_zone => 'Europe/Kyiv', p_capacity => 10,
  p_approval_required => true, p_address_hidden => true);
 -- Без запису адресу не побачив би ніхто: прапорець не ставиться.
 perform public.create_event(p_id => current_setting('test.door')::uuid, p_title => 'Door '||current_setting('test.word'),
  p_description => 'Board games night in the park', p_category => 'games', p_city => 'Kyiv', p_address => 'Парк', p_latitude => 50.4321, p_longitude => 30.5432,
  p_starts_at => now()+interval '2 days', p_ends_at => now()+interval '2 days 3 hours', p_time_zone => 'Europe/Kyiv', p_capacity => null,
  p_entry => 'open', p_address_hidden => true);
 assert not (select address_hidden from public.events where id = current_setting('test.door')::uuid), 'no hiding without signup';

 -- Організатор бачить усе.
 select * into v from public.event_details(current_setting('test.room')::uuid);
 assert v.address = 'Секретна, 7' and v.latitude = 50.4321 and v.address_hidden, 'organizer sees the address';
 assert (pg_temp.indexed(50.0,30.0,51.0,31.0))->>1 = '50.4321', 'organizer sees the pin';

 -- Чужий: порожня адреса, центр клітинки, без мітки, без укриттів, без пошуку за адресою.
 perform set_config('request.jwt.claim.sub',current_setting('test.guest'),true);
 select * into v from public.event_details(current_setting('test.room')::uuid);
 assert v.address = '' and v.address_hidden, 'stranger: no address';
 assert round(v.latitude::numeric,6) = 50.45 and round(v.longitude::numeric,6) = 30.55, 'stranger: centre of the 0.1° cell, not the point';
 x := (select c from jsonb_array_elements(private.event_cards(array[current_setting('test.room')::uuid])) c);
 assert x->>'address' = '' and (x->>'address_hidden')::boolean and round((x->>'latitude')::numeric,6) = 50.45, 'card hides it too';
 x := pg_temp.indexed(50.0,30.0,51.0,31.0);
 assert x is not null and x->1 = 'null'::jsonb and x->2 = 'null'::jsonb, 'stranger: in the feed, but no pin';
 assert pg_temp.indexed(50.43,30.54,50.44,30.55) is null, 'a narrow box around the point finds nothing';
 assert pg_temp.indexed(50.0,30.0,51.0,31.0,'Секретна') is null, 'text search skips the hidden address';
 assert public.event_safety(current_setting('test.room')::uuid)->'shelters' = '[]'::jsonb, 'no shelters nearby';

 -- Заявка ще не дає адреси; підтвердження дає.
 perform public.join_event(current_setting('test.room')::uuid);
 select * into v from public.event_details(current_setting('test.room')::uuid);
 assert v.membership = 'requested' and v.address = '', 'request: still hidden';
 perform set_config('request.jwt.claim.sub',current_setting('test.host'),true);
 perform public.approve_member(current_setting('test.room')::uuid,current_setting('test.guest')::uuid);
 perform set_config('request.jwt.claim.sub',current_setting('test.guest'),true);
 select * into v from public.event_details(current_setting('test.room')::uuid);
 assert v.address = 'Секретна, 7' and v.latitude = 50.4321, 'approved: sees the address';
 assert (pg_temp.indexed(50.0,30.0,51.0,31.0))->>1 = '50.4321', 'approved: sees the pin';

 -- Правка без нового поля (застосунок 1.5) не відкриває адресу; явне false — відкриває.
 perform set_config('request.jwt.claim.sub',current_setting('test.host'),true);
 perform public.update_event(current_setting('test.room')::uuid,'Room '||current_setting('test.word'),'Board games night at home','games','Kyiv','Секретна, 7',50.4321,30.5432,
  now()+interval '2 days',now()+interval '2 days 3 hours','Europe/Kyiv',10,null,18,null,true);
 assert (select address_hidden from public.events where id = current_setting('test.room')::uuid), 'old client keeps it hidden';
 perform public.update_event(p_id => current_setting('test.room')::uuid, p_title => 'Room '||current_setting('test.word'), p_description => 'Board games night at home',
  p_category => 'games', p_city => 'Kyiv', p_address => 'Секретна, 7', p_latitude => 50.4321, p_longitude => 30.5432,
  p_starts_at => now()+interval '2 days', p_ends_at => now()+interval '2 days 3 hours', p_time_zone => 'Europe/Kyiv', p_capacity => 10,
  p_approval_required => true, p_address_hidden => false);
 assert not (select address_hidden from public.events where id = current_setting('test.room')::uuid), 'explicit false opens it';
end $$;
reset role;

-- Таблицю напряму не прочитати: адреса й координати — лише через RPC.
set local role anon;
do $$
begin
 begin perform address from public.events limit 1; raise exception 'anon read events.address';
 exception when insufficient_privilege then null; end;
 begin perform location from public.events limit 1; raise exception 'anon read events.location';
 exception when insufficient_privilege then null; end;
 perform title from public.events limit 1;
end $$;
reset role;

rollback;
