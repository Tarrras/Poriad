-- Запускати адміністратором бази. Фікстури не зберігаються.
begin;
select set_config('test.host',gen_random_uuid()::text,true),set_config('test.b',gen_random_uuid()::text,true),
 set_config('test.c',gen_random_uuid()::text,true),set_config('test.d',gen_random_uuid()::text,true),
 set_config('test.event',gen_random_uuid()::text,true);
insert into auth.users(id,email,raw_user_meta_data)
select u.id::uuid,'poruch-offline-'||u.id||'@example.invalid',jsonb_build_object('display_name','User','birth_date','1990-01-01')
from unnest(array[current_setting('test.host'),current_setting('test.b'),current_setting('test.c'),current_setting('test.d')]) u(id);
insert into public.events(id,organizer_id,title,description,category,city,address,latitude,longitude,starts_at,ends_at,time_zone,capacity)
values(current_setting('test.event')::uuid,current_setting('test.host')::uuid,'Offline test','Seats taken elsewhere','social','Odesa','Center',46.48,30.73,
 now()+interval '2 days',now()+interval '2 days 3 hours','Europe/Kyiv',4);

set local role authenticated;
do $$ begin
 -- Двоє записались у директі: лічильник одразу «2 з 4», саме число бачить лише організатор.
 perform set_config('request.jwt.claim.sub',current_setting('test.host'),true);
 assert public.set_offline_taken(current_setting('test.event')::uuid, 2) = 2, 'organizer sets the count';
 assert (select attendee_count=2 and offline_taken=2 from public.event_details(current_setting('test.event')::uuid)),'organizer sees 2 of 4 and the count';
 begin perform public.set_offline_taken(current_setting('test.event')::uuid, -1); raise exception 'negative count accepted';
 exception when sqlstate '22023' then assert sqlerrm='INVALID_COUNT','refusal is INVALID_COUNT'; end;

 perform set_config('request.jwt.claim.sub',current_setting('test.b'),true);
 assert (select attendee_count=2 and offline_taken is null from public.event_details(current_setting('test.event')::uuid)),'guest sees 2 of 4 without the count';
 begin perform public.set_offline_taken(current_setting('test.event')::uuid, 0); raise exception 'stranger changed the count';
 exception when sqlstate '42501' then assert sqlerrm='NOT_ORGANIZER','refusal is NOT_ORGANIZER'; end;

 -- Двоє через «Поряд» займають решту; третій — у чергу.
 perform public.join_event(current_setting('test.event')::uuid);
 perform set_config('request.jwt.claim.sub',current_setting('test.c'),true);
 perform public.join_event(current_setting('test.event')::uuid);
 perform set_config('request.jwt.claim.sub',current_setting('test.d'),true);
 begin perform public.join_event(current_setting('test.event')::uuid); raise exception 'full event accepted a join';
 exception when sqlstate 'P0001' then assert sqlerrm='EVENT_FULL','join refusal is EVENT_FULL'; end;
 perform public.join_waitlist(current_setting('test.event')::uuid);
 assert (select attendee_count=4 from public.event_details(current_setting('test.event')::uuid)),'4 of 4';

 -- Більше, ніж місць, поставити не можна; місткість не опускається нижче зайнятого.
 perform set_config('request.jwt.claim.sub',current_setting('test.host'),true);
 begin perform public.set_offline_taken(current_setting('test.event')::uuid, 3); raise exception 'overbooked';
 exception when sqlstate 'P0001' then assert sqlerrm='CAPACITY_BELOW_ATTENDANCE','refusal is CAPACITY_BELOW_ATTENDANCE'; end;
 begin perform public.update_event(current_setting('test.event')::uuid,'Offline test','Seats taken elsewhere','social','Odesa','Center',46.48,30.73,
  now()+interval '2 days',now()+interval '2 days 3 hours','Europe/Kyiv',3,null); raise exception 'capacity below seats taken';
 exception when sqlstate 'P0001' then assert sqlerrm='CAPACITY_BELOW_ATTENDANCE','capacity refusal counts offline seats'; end;

 -- Один із директу передумав: місце йде першому в черзі.
 perform public.set_offline_taken(current_setting('test.event')::uuid, 1);
 perform set_config('request.jwt.claim.sub',current_setting('test.d'),true);
 assert (select joined and attendee_count=4 from public.event_details(current_setting('test.event')::uuid)),'freed offline seat promotes the queue';
 assert (select count(*)=0 from public.my_waitlist()),'promotion clears the position';
end $$;

set local role anon;
select set_config('request.jwt.claim.sub','',true);
do $$ begin
 begin perform public.set_offline_taken(current_setting('test.event')::uuid, 0); raise exception 'guest changed the count';
 exception when insufficient_privilege then null; end;
end $$;
reset role;
select 'PASS: offline seats count everywhere, organizer only, queue promoted when they free up' as result;
rollback;
