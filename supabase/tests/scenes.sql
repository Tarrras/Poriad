-- Запускати адміністратором бази. Усе відкочується. «Сцени» (docs/scenes.md): вечори (межі, лише свій заклад, повтори
-- пропускаються, не більше 40), видимість (гість, блокування, обмежений власник), заявка (межі, сам собі, непідтверджена
-- пошта, одна на вечір, 5 на добу, минулий і зайнятий вечір), рішення (лише власник, прийняти — решті відмова), листи
-- через notify_push, кабінет з історією організатора й поштою закладу лише прийнятим, видалення лише вільних, закриті
-- таблиці.
begin;

create temp table sent(payload jsonb) on commit drop;
create or replace function private.notify_push(p_payload jsonb) returns void language sql security definer set search_path='' as $$
 insert into pg_temp.sent values (p_payload);
$$;
grant select on pg_temp.sent to authenticated;

select set_config('test.'||k, gen_random_uuid()::text, true) from unnest(array['v','w','o1','o2','o3','x','u','m1','m2']) k;
-- u — пошта не підтверджена.
insert into auth.users(id, email, email_confirmed_at, raw_user_meta_data)
select current_setting('test.'||k)::uuid, 'poruch-scenes-'||k||'-'||current_setting('test.'||k)||'@example.invalid',
 case when k <> 'u' then now() end, jsonb_build_object('display_name', 'Scenes '||k, 'birth_date', '1990-01-01')
from unnest(array['v','w','o1','o2','o3','x','u','m1','m2']) k;
-- Заклади у v (Київ) і w (Львів); v заблокував x.
insert into public.places(name, city, address, latitude, longitude, source, owner_id)
select 'Scenes place '||k, c, 'Buoy, 1', -41 - random(), -31 - random(), 'osm', current_setting('test.'||k)::uuid
from (values ('v','Київ'),('w','Львів')) t(k, c);
insert into public.user_blocks(user_id, blocked_id) values (current_setting('test.v')::uuid, current_setting('test.x')::uuid);
-- Історія o1: минула подія з двома учасниками (й ним самим), скасована минула й одна майбутня.
insert into public.events(id,organizer_id,title,description,category,city,address,latitude,longitude,starts_at,ends_at,time_zone,capacity,status)
select gen_random_uuid(), current_setting('test.o1')::uuid, 'Scenes '||t, 'Organizer history check', 'social', 'Kyiv', 'Podil', 50.46, 30.52,
 now() + d, now() + d + interval '2 hours', 'Europe/Kyiv', 10, s
from (values ('past', interval '-10 days', 'published'), ('gone', interval '-5 days', 'cancelled'), ('next', interval '3 days', 'published')) v(t, d, s);
insert into public.event_members(event_id, user_id, status)
select e.id, current_setting('test.'||k)::uuid, 'approved' from public.events e, unnest(array['m1','m2','o1']) k
where e.organizer_id = current_setting('test.o1')::uuid and e.title = 'Scenes past'
on conflict do nothing;

create function pg_temp.uid(p_key text) returns uuid language sql as $$ select current_setting('test.'||p_key)::uuid; $$;
create function pg_temp.as_user(p_key text) returns void language sql as $$
 select set_config('request.jwt.claim.sub', coalesce(current_setting('test.'||p_key, true), ''), true);
$$;
create function pg_temp.fails(p_sql text, p_err text) returns void language plpgsql as $$
begin
 execute p_sql;
 raise exception 'no error from: %', p_sql;
exception when others then
 if sqlerrm <> p_err then raise exception 'expected %, got «%» from: %', p_err, sqlerrm, p_sql; end if;
end $$;
create function pg_temp.place_of(p_key text) returns uuid language sql security definer as $$
 select id from public.places where owner_id = current_setting('test.'||p_key)::uuid;
$$;
create function pg_temp.today() returns date language sql as $$ select (now() at time zone 'Europe/Kyiv')::date; $$;
create function pg_temp.nights(p_key text, p_days date[], p_terms text default 'free', p_price integer default null,
 p_note text default null, p_from time default '19:00', p_to time default '23:00', p_capacity integer default 40) returns jsonb language sql as $$
 select public.save_nights(pg_temp.place_of(p_key), p_days, p_from, p_to, p_capacity, p_terms, p_price, p_note);
$$;
create function pg_temp.req(p_id uuid) returns public.night_requests language sql security definer as $$
 select * from public.night_requests where id = p_id;
$$;
create function pg_temp.night(p_id uuid) returns public.venue_nights language sql security definer as $$
 select * from public.venue_nights where id = p_id;
$$;
create function pg_temp.mails(p_type text) returns setof jsonb language sql as $$
 select payload from pg_temp.sent where payload->>'type' = p_type;
$$;

set local role authenticated;
do $$
declare v jsonb; d date := pg_temp.today(); n1 uuid; n2 uuid; i integer;
begin
 -- Вечори: межі.
 perform pg_temp.as_user('v');
 perform pg_temp.fails(format('select pg_temp.nights(%L, %L)', 'v', array[]::date[]), 'NIGHT_INVALID');
 perform pg_temp.fails(format('select pg_temp.nights(%L, %L)', 'v', array[d - 1]), 'NIGHT_INVALID');
 perform pg_temp.fails(format('select pg_temp.nights(%L, %L)', 'v', array[d + 181]), 'NIGHT_INVALID');
 perform pg_temp.fails(format('select pg_temp.nights(%L, %L)', 'v', (select array_agg(d + g) from generate_series(1, 13) g)), 'NIGHT_INVALID');
 perform pg_temp.fails(format('select pg_temp.nights(%L, %L, %L)', 'v', array[d], 'rent'), 'NIGHT_INVALID');
 perform pg_temp.fails(format('select pg_temp.nights(%L, %L, %L, 500)', 'v', array[d], 'free'), 'NIGHT_INVALID');
 perform pg_temp.fails(format('select pg_temp.nights(%L, %L, %L, 0)', 'v', array[d], 'min_check'), 'NIGHT_INVALID');
 perform pg_temp.fails(format('select pg_temp.nights(%L, %L, %L)', 'v', array[d], 'cash'), 'NIGHT_INVALID');
 perform pg_temp.fails(format('select pg_temp.nights(%L, %L, %L, null, %L)', 'v', array[d], 'free', repeat('я', 401)), 'NIGHT_INVALID');
 perform pg_temp.fails(format('select pg_temp.nights(%L, %L, %L, null, null, %L, %L)', 'v', array[d], 'free', '19:00', '19:00'), 'NIGHT_INVALID');
 perform pg_temp.fails(format('select pg_temp.nights(%L, %L, %L, null, null, %L, %L, 0)', 'v', array[d], 'free', '19:00', '23:00'), 'NIGHT_INVALID');
 perform pg_temp.fails(format('select pg_temp.nights(%L, %L, %L, null, %L)', 'v', array[d], 'free', 'Казино онлайн для своїх'), 'OBJECTIONABLE_CONTENT');
 -- Чужий заклад.
 perform pg_temp.fails(format('select public.save_nights(%L, %L, %L, null, null, %L, null, null)', pg_temp.place_of('w'), array[d], '19:00', 'free'), 'NOT_FOUND');

 -- Збережено: повтори в масиві й наявні (день, час) пропускаються; після опівночі — можна.
 v := pg_temp.nights('v', array[d + 7, d + 7, d + 14], 'min_check', 300, '  Квізи й лекції, є проєктор  ', '19:00', '01:00');
 assert jsonb_array_length(v) = 2 and v->0->>'day' = (d + 7)::text and v->0->>'time_from' = '19:00' and v->0->>'time_to' = '01:00'
  and v->0->>'terms' = 'min_check' and (v->0->>'price')::int = 300 and v->0->>'note' = 'Квізи й лекції, є проєктор'
  and v->0->>'status' = 'open' and v->0->'requests' = '[]'::jsonb, 'saved: '||v;
 n1 := (v->0->>'id')::uuid; n2 := (v->1->>'id')::uuid;
 assert pg_temp.nights('v', array[d + 7]) = '[]'::jsonb, 'same day and time skipped';
 assert jsonb_array_length(pg_temp.nights('v', array[d + 7], 'rent', 3000, null, '12:00', null, null)) = 1, 'same day, other time';
 perform set_config('test.n1', n1::text, true);
 perform set_config('test.n2', n2::text, true);

 -- Не більше 40 вільних наперед.
 for i in 1..3 loop perform pg_temp.nights('v', (select array_agg(d + 20 + i * 12 + k) from generate_series(0, 11) k)); end loop;
 perform pg_temp.fails(format('select pg_temp.nights(%L, %L)', 'v', array[d + 100, d + 101]), 'NIGHTS_LIMIT');
 assert jsonb_array_length(pg_temp.nights('v', array[d + 100])) = 1, '40th fits';

 -- Список: за днем, з закладом; фільтри за містом і закладом.
 v := public.open_nights('Київ');
 assert jsonb_array_length(v) = 40 and v->0->>'time_from' = '12:00' and v->1->>'id' = n1::text and v->0->'place'->>'name' = 'Scenes place v'
  and v->0->'place'->>'city' = 'Київ' and (v->0->'place'->>'lat') is not null, 'city list: '||(v->0);
 assert public.open_nights('Львів') = '[]'::jsonb, 'other city';
 assert jsonb_array_length(public.open_nights(null, pg_temp.place_of('v'))) = 40, 'place filter';

 -- Сам собі не подає; блокований не бачить.
 perform pg_temp.fails(format('select public.request_night(%L, 10, %L)', n1, 'Квіз'), 'REQUEST_INVALID');
 perform pg_temp.as_user('x');
 assert public.open_nights('Київ') = '[]'::jsonb, 'blocked: hidden';
 perform pg_temp.fails(format('select public.request_night(%L, 10, %L)', n1, 'Квіз'), 'NOT_FOUND');
 perform pg_temp.as_user('u');
 perform pg_temp.fails(format('select public.request_night(%L, 10, %L)', n1, 'Квіз'), 'REQUEST_INVALID');

 -- Заявки: межі, стоп-слова, одна на вечір.
 perform pg_temp.as_user('o1');
 perform pg_temp.fails(format('select public.request_night(%L, 10, %L)', n1, '   '), 'REQUEST_INVALID');
 perform pg_temp.fails(format('select public.request_night(%L, 0, %L)', n1, 'Квіз'), 'REQUEST_INVALID');
 perform pg_temp.fails(format('select public.request_night(%L, 10, %L)', n1, repeat('я', 1001)), 'REQUEST_INVALID');
 perform pg_temp.fails(format('select public.request_night(%L, 10, %L)', n1, 'Казино онлайн для своїх'), 'OBJECTIONABLE_CONTENT');
 perform pg_temp.fails(format('select public.request_night(%L, 10, %L)', gen_random_uuid(), 'Квіз'), 'NOT_FOUND');
 v := public.request_night(n1, 30, '  Квіз на 30 людей, щотижня  ');
 assert (pg_temp.req((v->>'id')::uuid)).message = 'Квіз на 30 людей, щотижня', 'trimmed';
 perform set_config('test.r1', v->>'id', true);
 perform pg_temp.fails(format('select public.request_night(%L, 10, %L)', n1, 'Ще раз'), 'REQUEST_LIMIT');
 perform public.request_night(n2, null, 'Лекція');
 perform pg_temp.as_user('o2');
 perform set_config('test.r2', public.request_night(n1, 20, 'Настолки')->>'id', true);
 perform set_config('test.r3', public.request_night(n2, 20, 'Настолки')->>'id', true);
 -- 5 на добу.
 perform pg_temp.as_user('o3');
 for i in 0..4 loop perform public.request_night((public.open_nights('Київ')->(i + 2)->>'id')::uuid, null, 'Йога'); end loop;
 perform pg_temp.fails(format('select public.request_night(%L, null, %L)', public.open_nights('Київ')->8->>'id', 'Йога'), 'REQUEST_LIMIT');
end $$;

-- Листи: по одному на кожну заявку.
do $$ begin
 assert (select count(*) from pg_temp.mails('night_request')) = 9, 'request mails';
 assert exists(select 1 from pg_temp.mails('night_request') m where m->>'request_id' = current_setting('test.r1')), 'r1 mailed';
end $$;

-- Гість без акаунта бачить список; кабінет і заявки закриті грантом; таблиці закриті.
reset role;
set local role anon;
select pg_temp.as_user('nobody');
do $$ begin
 assert jsonb_array_length(public.open_nights('Київ')) = 40, 'anon sees nights';
 perform pg_temp.fails('select public.my_scenes()', 'permission denied for function my_scenes');
 perform pg_temp.fails(format('select public.request_night(%L, 1, %L)', current_setting('test.n1'), 'x'), 'permission denied for function request_night');
 perform pg_temp.fails('select count(*) from public.venue_nights', 'permission denied for table venue_nights');
end $$;
reset role;

set local role authenticated;
do $$
declare v jsonb; n1 uuid := current_setting('test.n1')::uuid; r1 uuid := current_setting('test.r1')::uuid;
 r2 uuid := current_setting('test.r2')::uuid; r3 uuid := current_setting('test.r3')::uuid;
begin
 -- Кабінет закладу: заявки з історією організатора.
 perform pg_temp.as_user('v');
 v := public.my_scenes();
 assert jsonb_array_length(v->'places') = 1 and v->'sent' = '[]'::jsonb, 'venue cabinet: '||(v->'places');
 v := (select n from jsonb_array_elements(v->'nights') n where n->>'id' = n1::text);
 assert jsonb_array_length(v->'requests') = 2 and v->'requests'->0->>'organizer_name' = 'Scenes o1'
  and v->'requests'->0->>'organizer_email' like 'poruch-scenes-o1-%' and (v->'requests'->0->>'people')::int = 30
  and v->'requests'->0->'history' = '{"events": 1, "people": 2, "upcoming": 1}'::jsonb
  and v->'requests'->1->'history' = '{"events": 0, "people": 0, "upcoming": 0}'::jsonb, 'requests with history: '||v;

 -- Рішення: лише власник, лише нові.
 perform pg_temp.as_user('o1');
 perform pg_temp.fails(format('select public.decide_night_request(%L, true)', r2), 'NOT_FOUND');
 perform pg_temp.as_user('v');
 perform pg_temp.fails(format('select public.decide_night_request(%L, null)', r1), 'NOT_FOUND');
 perform public.decide_night_request(r1, true);
 assert (pg_temp.req(r1)).status = 'accepted' and (pg_temp.req(r1)).decided_at is not null
  and (pg_temp.req(r2)).status = 'declined' and (pg_temp.night(n1)).status = 'taken', 'accepted, rest declined';
 assert (select count(*) from pg_temp.mails('night_decision')) = 2, 'decision mails';
 perform pg_temp.fails(format('select public.decide_night_request(%L, true)', r2), 'NOT_FOUND');
 perform public.decide_night_request(r3, false);
 assert (pg_temp.req(r3)).status = 'declined' and (pg_temp.night(current_setting('test.n2')::uuid)).status = 'open', 'declined one';
 assert not exists(select 1 from jsonb_array_elements(public.open_nights('Київ')) n where n->>'id' = n1::text), 'taken left the list';

 -- Зайнятий вечір не видалити й не подати; вільний — видаляється з заявками.
 perform pg_temp.fails(format('select public.delete_night(%L)', n1), 'NOT_FOUND');
 perform pg_temp.as_user('o3');
 perform pg_temp.fails(format('select public.request_night(%L, 1, %L)', n1, 'x'), 'NOT_FOUND');
 perform pg_temp.as_user('w');
 perform pg_temp.fails(format('select public.delete_night(%L)', current_setting('test.n2')), 'NOT_FOUND');

 -- Кабінет організатора: пошта закладу — лише прийнятим.
 perform pg_temp.as_user('o1');
 v := public.my_scenes();
 assert v->'places' = '[]'::jsonb and v->'nights' = '[]'::jsonb and jsonb_array_length(v->'sent') = 2, 'organizer cabinet';
 assert (select bool_and(case s->>'status' when 'accepted' then s->>'place_email' like 'poruch-scenes-v-%' else s->'place_email' = 'null'::jsonb end)
   and bool_or(s->>'status' = 'accepted') from jsonb_array_elements(v->'sent') s), 'email only when accepted: '||(v->'sent');
 assert (select s->'place'->>'address' = 'Buoy, 1' and s->'night'->>'time_to' = '01:00'
   from jsonb_array_elements(v->'sent') s where s->>'id' = r1::text), 'sent has night and place';

 perform pg_temp.as_user('v');
 perform public.delete_night(current_setting('test.n2')::uuid);
 assert (pg_temp.req(r3)) is null, 'requests go with the night';
end $$;
reset role;

-- Обмежений власник: його вечорів не видно.
update public.account_facts set status = 'limited' where user_id = pg_temp.uid('v');
set local role authenticated;
do $$ begin
 perform pg_temp.as_user('o2');
 assert public.open_nights('Київ') = '[]'::jsonb, 'restricted owner: hidden';
 perform pg_temp.as_user('v');
 perform pg_temp.fails(format('select pg_temp.nights(%L, %L)', 'v', array[pg_temp.today() + 3]), 'ACCOUNT_RESTRICTED');
end $$;
reset role;

select 'scenes: PASS';
rollback;
