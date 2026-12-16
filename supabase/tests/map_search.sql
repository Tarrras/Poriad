-- Запускати адміністратором бази. Фікстури відкочуються. Фікстури — посеред Атлантики
-- (-40.5,-30.5), де справжніх подій немає: ліміт 300 і пошук за текстом не бачать чужого.
begin;
select set_config('test.host',gen_random_uuid()::text,true);
select set_config('test.member',gen_random_uuid()::text,true);
insert into auth.users(id,email,raw_user_meta_data) select current_setting('test.'||x)::uuid,'poruch-search-'||current_setting('test.'||x)||'@example.invalid',jsonb_build_object('birth_date','1990-01-01') from unnest(array['host','member']) x;
insert into public.events(id,organizer_id,title,description,category,city,address,latitude,longitude,starts_at,ends_at,time_zone,capacity)
select gen_random_uuid(),current_setting('test.host')::uuid,'SearchFixture Full '||i,'Test description','social','Test','Park',-40.5,-30.5,now()+interval '1 day',now()+interval '2 days','UTC',1 from generate_series(1,301) i;
-- Виставка, що вже йде: до 20260911120000 відсікалась за часом початку. Місткість 1, як у сусідів.
insert into public.events(id,organizer_id,title,description,category,city,address,latitude,longitude,starts_at,ends_at,time_zone,capacity)
values(gen_random_uuid(),current_setting('test.host')::uuid,'SearchFixture Прокат','Test description','art','Test','Park',-40.5,-30.5,now()-interval '38 days',now()+interval '3 days','UTC',1);
-- І те, що вже скінчилось: умова на `ends_at` не має впускати минуле.
insert into public.events(id,organizer_id,title,description,category,city,address,latitude,longitude,starts_at,ends_at,time_zone,capacity)
values(gen_random_uuid(),current_setting('test.host')::uuid,'SearchFixture Минуле','Test description','art','Test','Park',-40.5,-30.5,now()-interval '9 days',now()-interval '8 days','UTC',1);
-- Стендап, що почався годину тому: сеанс, на який уже не встигнуть (20261006120000).
insert into public.events(id,organizer_id,title,description,category,city,address,latitude,longitude,starts_at,ends_at,time_zone,capacity)
values(gen_random_uuid(),current_setting('test.host')::uuid,'SearchFixture Стендап','Test description','comedy','Test','Park',-40.5,-30.5,now()-interval '1 hour',now()+interval '1 hour','UTC',1);
-- А ярмарок на день — як прокат: приходять і посеред (20261006130000).
insert into public.events(id,organizer_id,title,description,category,city,address,latitude,longitude,starts_at,ends_at,time_zone,capacity)
values(gen_random_uuid(),current_setting('test.host')::uuid,'SearchFixture Ярмарок','Test description','food','Test','Park',-40.5,-30.5,now()-interval '2 hours',now()+interval '6 hours','UTC',1);
insert into public.event_members(event_id,user_id) select id,current_setting('test.member')::uuid from public.events where organizer_id=current_setting('test.host')::uuid;
insert into public.events(id,organizer_id,title,description,category,city,address,latitude,longitude,starts_at,ends_at,time_zone,capacity)
values(gen_random_uuid(),current_setting('test.host')::uuid,'SearchFixture Музика 100%_','needle-description','music','needle-city','needle-address',-40.5,-30.5,now()+interval '3 days',now()+interval '4 days','UTC',10);
set local role anon;
select set_config('request.jwt.claim.sub','',true);
do $$ begin
 assert (select count(*)=300 from public.search_events_in_view(-41,-31,-40,-30,p_text=>'SearchFixture')),'unfiltered limit';
 assert (select count(*)=1 from public.search_events_in_view(-41,-31,-40,-30,p_text=>'SearchFixture',p_available=>true)),'capacity filters before 300 limit despite guest RLS';
 assert (select count(*)=1 from public.search_events_in_view(-41,-31,-40,-30,p_text=>'  мУзИкА  ')),'Unicode case-insensitive trimmed query';
 assert (select count(*)=1 from public.search_events_in_view(-41,-31,-40,-30,p_text=>'100%_')),'literal percent and underscore';
 assert (select count(*)=0 from public.search_events_in_view(-41,-31,-40,-30,p_text=>'100%%')),'no SQL wildcard expansion';
 assert (select count(*)=1 from public.search_events_in_view(-41,-31,-40,-30,p_text=>'needle-description')),'description';
 assert (select count(*)=1 from public.search_events_in_view(-41,-31,-40,-30,p_text=>'needle-city')),'city';
 assert (select count(*)=1 from public.search_events_in_view(-41,-31,-40,-30,p_text=>'needle-address')),'address';
 assert (select count(*)=0 from public.search_events_in_view(-41,-31,-40,-30,p_category=>'social',p_text=>'needle-description')),'combined category';
 assert (select count(*)=1 from public.search_events_in_view(-41,-31,-40,-30,p_text=>'SearchFixture Прокат')),'an event already under way is still discoverable';
 assert (select count(*)=0 from public.search_events_in_view(-41,-31,-40,-30,p_text=>'SearchFixture Минуле')),'an event that has ended is not';
 assert (select count(*)=0 from public.search_events_in_view(-41,-31,-40,-30,p_text=>'SearchFixture Стендап')),'a session already under way is not';
 assert (public.discover_events(-41,-31,-40,-30,p_text=>'SearchFixture Стендап')->>'total')::int=0,'nor in the index';
 assert (public.discover_events(-41,-31,-40,-30,p_text=>'SearchFixture Ярмарок')->>'total')::int=1,'a one-day fair stays until it closes';
 -- Стара `search_events_in_view` питає вікно дат лише про початок.
 assert (select count(*)=0 from public.search_events_in_view(-41,-31,-40,-30,p_from=>now(),p_text=>'SearchFixture Прокат')),'date window still asks about the start';
 -- А мапа — про перетин, як чипи дня на головній (20261216140000): прокат іде й «завтра».
 assert (public.discover_events(-41,-31,-40,-30,p_from=>now()+interval '1 day',p_to=>now()+interval '2 days',p_text=>'SearchFixture Прокат')->>'total')::int=1,'map date window takes what is under way';
 assert (public.discover_events(-41,-31,-40,-30,p_from=>now()+interval '4 days',p_to=>now()+interval '5 days',p_text=>'SearchFixture')->>'total')::int=0,'not what ends by the window start';
 assert (public.discover_events(-41,-31,-40,-30,p_from=>now(),p_to=>now()+interval '3 days 1 second',p_text=>'SearchFixture Музика')->>'total')::int=1,'what starts inside the window';
 assert (public.discover_events(-41,-31,-40,-30,p_from=>now(),p_to=>now()+interval '3 days',p_text=>'SearchFixture Музика')->>'total')::int=0,'not what starts at the window end';
 -- Прокат змагається як «зараз»: попереду того, що почнеться завтра. Ярмарок теж «зараз»,
 -- тож між ними вирішує id — перевіряємо двійку лідерів, а не першого.
 assert (select count(*)=2 from (select title from public.search_events_in_view(-41,-31,-40,-30,p_text=>'SearchFixture') limit 2) t where title in ('SearchFixture Прокат','SearchFixture Ярмарок')),'what is already under way competes as now';
 -- Те саме в клієнтській функції. Позиція 6 у кортежі — назва, як `Column.TITLE` у `DiscoveryDto.kt`.
 assert (public.discover_events(-41,-31,-40,-30,p_text=>'SearchFixture Прокат')->>'total')::int=1,'ongoing event reaches the index';
 assert (select count(*)=2 from jsonb_array_elements(public.discover_events(-41,-31,-40,-30,p_text=>'SearchFixture')->'index') with ordinality e(r,n) where n<=2 and r->>6 in ('SearchFixture Прокат','SearchFixture Ярмарок')),'index leads with what is under way';
 begin perform public.search_events_in_view(91,0,92,1); raise exception 'invalid bounds accepted'; exception when sqlstate '22023' then assert sqlerrm='INVALID_BOUNDS'; end;
 begin perform public.search_events_in_view(-41,-31,-40,-30,p_text=>repeat('x',121)); raise exception 'long search accepted'; exception when sqlstate '22023' then assert sqlerrm='INVALID_SEARCH_TEXT'; end;
 begin perform 1 from public.event_members; raise exception 'guest roster access permitted'; exception when insufficient_privilege then null; end;
end $$;
reset role;
select 'PASS: search, ongoing runs, started sessions hidden, day fairs kept, date window, map date overlap, order, literal symbols, pre-limit availability, RLS, validation' as result;
rollback;
