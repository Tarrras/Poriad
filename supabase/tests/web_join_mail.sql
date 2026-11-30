-- Запускати адміністратором бази. Усе відкочується. Лист після запису з сайту (`web_join`): лише власний запис чи
-- заявка через `join_event_web`; запис у застосунку й підтягування з черги (навіть веб-черги) його не дають.
begin;

create temp table sent(payload jsonb) on commit drop;
create or replace function private.notify_push(p_payload jsonb) returns void language sql security definer set search_path='' as $$
 insert into pg_temp.sent values (p_payload);
$$;
grant select on pg_temp.sent to authenticated;

select set_config('test.host',gen_random_uuid()::text,true),set_config('test.a',gen_random_uuid()::text,true),
 set_config('test.b',gen_random_uuid()::text,true),set_config('test.c',gen_random_uuid()::text,true),
 set_config('test.w',gen_random_uuid()::text,true),
 set_config('test.open',gen_random_uuid()::text,true),set_config('test.gated',gen_random_uuid()::text,true);
insert into auth.users(id,email,raw_user_meta_data)
select current_setting('test.'||k)::uuid,'poruch-webmail-'||k||'-'||current_setting('test.'||k)||'@example.invalid',
 jsonb_build_object('display_name','W','birth_date','1990-01-01')
from unnest(array['host','a','b','c','w']) k;
insert into public.events(id,organizer_id,title,description,category,city,address,latitude,longitude,starts_at,ends_at,time_zone,capacity,approval_required)
values (current_setting('test.open')::uuid,current_setting('test.host')::uuid,'Одне місце','Опис для перевірки листа','social','Kyiv','Podil',50.46,30.52,
  now()+interval '2 days',now()+interval '2 days 3 hours','Europe/Kyiv',1,false),
 (current_setting('test.gated')::uuid,current_setting('test.host')::uuid,'За підтвердженням','Опис для перевірки листа','social','Kyiv','Podil',50.46,30.52,
  now()+interval '2 days',now()+interval '2 days 3 hours','Europe/Kyiv',5,true);

create function pg_temp.mails() returns setof text language sql as $$
 select (payload->>'user_id') || ':' || (payload->>'event_id') from pg_temp.sent where payload->>'type'='web_join' order by 1;
$$;
create function pg_temp.mail(p_user text,p_event text) returns text language sql as $$
 select current_setting('test.'||p_user) || ':' || current_setting('test.'||p_event);
$$;

set local role authenticated;
do $$ begin
 -- a — з сайту на відкриту, c — заявкою з сайту, b — заявкою із застосунку.
 perform set_config('request.jwt.claim.sub',current_setting('test.a'),true); perform public.join_event_web(current_setting('test.open')::uuid);
 perform set_config('request.jwt.claim.sub',current_setting('test.c'),true); perform public.join_event_web(current_setting('test.gated')::uuid);
 perform set_config('request.jwt.claim.sub',current_setting('test.b'),true); perform public.join_event(current_setting('test.gated')::uuid);
 assert array(select pg_temp.mails()) = (select array_agg(x order by x) from unnest(array[pg_temp.mail('a','open'),pg_temp.mail('c','gated')]) x),
  'web join and web request mail; app request does not';
 -- Повторний запис рядка не вставляє — і другого листа нема.
 perform set_config('request.jwt.claim.sub',current_setting('test.a'),true); perform public.join_event_web(current_setting('test.open')::uuid);
 assert (select count(*)=2 from pg_temp.mails()),'a repeated join is silent';
 -- w стає в чергу з сайту; a виходить — w підтягується з `via` = web, але це `promoted`, а не `web_join`.
 perform set_config('request.jwt.claim.sub',current_setting('test.w'),true); perform public.join_waitlist_web(current_setting('test.open')::uuid);
 perform set_config('request.jwt.claim.sub',current_setting('test.a'),true); perform public.leave_event(current_setting('test.open')::uuid);
 assert (select count(*)=2 from pg_temp.mails()),'promotion from the queue sends no web_join';
end $$;

-- Чужий рядок учасника клієнт не бачить (RLS), тож `via` дивимось адміністратором.
reset role;
do $$ begin
 assert (select via='web' from public.event_members where event_id=current_setting('test.open')::uuid and user_id=current_setting('test.w')::uuid),
  'w came from the web queue';
end $$;

rollback;
