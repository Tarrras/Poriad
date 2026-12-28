-- Запускати адміністратором бази. Усе відкочується. Готова афіша міста (private.ready_answers): та сама відповідь, що й
-- порахована наживо; фільтр, інша область, застаріла відповідь і людина зі своїм слідом у місті йдуть повз неї.
begin;
select set_config('test.host',gen_random_uuid()::text,true),set_config('test.member',gen_random_uuid()::text,true),
 set_config('test.stranger',gen_random_uuid()::text,true),set_config('test.event',gen_random_uuid()::text,true);
insert into auth.users(id,email,raw_user_meta_data)
select current_setting('test.'||n)::uuid,'poruch-test-'||n||'-'||current_setting('test.'||n)||'@example.invalid',
 jsonb_build_object('display_name',n,'birth_date',to_char(current_date - interval '30 years','YYYY-MM-DD')) from unnest(array['host','member','stranger']) n;

create function pg_temp.kyiv(p_text text default null, p_shift double precision default 0, p_cards integer default 24) returns jsonb language sql as $$
 select public.discover_events(50.4501-0.15+p_shift,30.5234-0.25,50.4501+0.15,30.5234+0.25,p_text=>p_text,p_cards=>p_cards,p_cinema=>true)
$$;
create function pg_temp.has(p jsonb) returns boolean language sql as $$
 select exists(select 1 from jsonb_array_elements(p->'index') r where r->>0=current_setting('test.event')) $$;
create function pg_temp.as_(p_name text) returns void language sql as $$
 select set_config('request.jwt.claim.sub',case when p_name is null then '' else current_setting('test.'||p_name) end,true) $$;
create temp table kept(k text primary key, v jsonb) on commit drop;
grant all on pg_temp.kept to anon,authenticated;

-- Готова відповідь — та сама, що жива.
delete from private.ready_answers;
insert into kept values ('live',pg_temp.kyiv());
do $$ begin
 assert private.refresh_ready_answers() >= 5,'усі п''ять міст';
 assert (select count(*)=5 from private.ready_answers where name='discover_events'),'рядок на місто';
 assert (select v from kept where k='live')=(select payload from private.ready_answers where name='discover_events' and city='Київ'),'готова й жива однакові';
end $$;

-- Подія з'явилась після підрахунку: гість бачить готову афішу, доки її не оновлять.
set local role authenticated;
select pg_temp.as_('host');
select public.create_event(current_setting('test.event')::uuid,'Ready night','Description here','games','Kyiv','Park',50.45,30.52,now()+interval '1 day',now()+interval '2 days','Europe/Kyiv',5,null);
do $$ begin assert pg_temp.has(pg_temp.kyiv()),'організатор бачить свою подію одразу'; end $$;
select pg_temp.as_('stranger');
do $$ begin assert not pg_temp.has(pg_temp.kyiv()),'людина без сліду в місті отримує готову'; end $$;
reset role;
set local role anon;
select pg_temp.as_(null);
do $$ begin
 assert not pg_temp.has(pg_temp.kyiv()),'гість отримує готову';
 assert pg_temp.has(pg_temp.kyiv('Ready night')),'пошук — наживо';
 assert pg_temp.has(pg_temp.kyiv(null,0.01)),'інша область — наживо';
 assert pg_temp.has(pg_temp.kyiv(null,0,10)),'інша кількість карток — наживо';
 assert pg_temp.has(public.discover_events(50.3001,30.2734,50.6001,30.7734)),'застосунок без кіно (до 1.4) — наживо';
end $$;
reset role;

-- Учасник бачить своє «іду», а той, кого заблокували чи хто заблокував, — не чужу готову.
set local role authenticated;
select pg_temp.as_('member');
select public.join_event(current_setting('test.event')::uuid);
do $$ begin assert pg_temp.has(pg_temp.kyiv()),'учасник — наживо'; end $$;
reset role;
select pg_temp.as_(null);
select private.refresh_ready_answers();
insert into public.user_blocks(user_id,blocked_id) values (current_setting('test.stranger')::uuid,current_setting('test.host')::uuid);
set local role authenticated;
select pg_temp.as_('stranger');
do $$ begin assert not pg_temp.has(pg_temp.kyiv()),'заблокованого організатора не видно'; end $$;
reset role;
set local role anon;
select pg_temp.as_(null);
do $$ begin assert pg_temp.has(pg_temp.kyiv()),'після оновлення гість бачить нову подію'; end $$;
reset role;

-- Крон запізнюється, поки база перевантажена: готова йде й далі. Мовчить понад годину — рахуємо наживо.
update public.events set title='Ready night 2' where id=current_setting('test.event')::uuid;
update private.ready_answers set built_at=now()-interval '50 minutes';
set local role anon;
do $$ begin assert pg_temp.kyiv()::text not like '%Ready night 2%','запізнення — не причина рахувати наживо'; end $$;
reset role;
update private.ready_answers set built_at=now()-interval '61 minutes';
set local role anon;
do $$ begin assert pg_temp.kyiv()::text like '%Ready night 2%','застаріла готова не йде'; end $$;
reset role;

-- Популярні артисти: та сама відповідь, перелік коротший за запитом, без міста — наживо.
do $$
declare a jsonb := private.build_popular_artists('Київ',60);
begin
 perform private.refresh_ready_answers();
 assert (select payload=a from private.ready_answers where name='popular_artists' and city='Київ'),'готова й жива однакові';
 assert public.popular_artists('Київ',60)=a and public.popular_artists('Київ',5)=private.build_popular_artists('Київ',5),'перші — ті самі';
 assert public.popular_artists(null,5)=private.build_popular_artists(null,5),'без міста';
end $$;

-- Райони: та сама відповідь; місто не з п'яти — наживо.
do $$ begin
 assert public.city_districts('Київ')=private.build_city_districts('Київ') and jsonb_array_length(public.city_districts('Київ'))>0,'райони ті самі';
 update private.ready_answers set payload='["ready"]' where name='city_districts' and city='Київ';
 assert public.city_districts('Київ')='["ready"]','беремо готові';
 assert public.city_districts('Нема такого')='[]','невідоме місто — порожньо';
end $$;

-- Готове рахується лише без акаунта, і напряму його не читає й не оновлює ніхто з клієнтів.
do $$ begin
 perform pg_temp.as_('host');
 begin perform private.refresh_ready_answers(); assert false,'з акаунтом не рахуємо';
 exception when insufficient_privilege then null; end;
 perform pg_temp.as_(null);
 assert not has_table_privilege('anon','private.ready_answers','select') and not has_table_privilege('authenticated','private.ready_answers','select'),'таблиця закрита';
 assert not has_function_privilege('anon','private.refresh_ready_answers()','execute') and not has_function_privilege('authenticated','private.refresh_ready_answers()','execute'),'оновлення закрите';
end $$;

select 'PASS: ready answers' as result;
rollback;
