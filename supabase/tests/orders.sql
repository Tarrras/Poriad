-- Запускати адміністратором бази. Усе відкочується. «Замовити» (docs/orders.md): пропозиції (межі, стоп-слова, не
-- більше 6, лише свої, порядок), кабінет зі сторінками (/p/ і /a/ організатора), блок на сторінці (порожньо без
-- сторінки, для заблокованого й обмеженого акаунта), запит (межі, сам собі, непідтверджена пошта, нема пропозиції чи
-- сторінки, блокування, ліміти 1 на організатора й 3 на добу), лист через notify_push, архів лише своїх, видалення
-- пропозиції зі знімком назви, закриті таблиці, гість лише читає.
begin;

create temp table sent(payload jsonb) on commit drop;
create or replace function private.notify_push(p_payload jsonb) returns void language sql security definer set search_path='' as $$
 insert into pg_temp.sent values (p_payload);
$$;
grant select on pg_temp.sent to authenticated;

select set_config('test.s', substr(md5(random()::text), 1, 8), true);
select set_config('test.'||k, gen_random_uuid()::text, true) from unnest(array['o1','o2','o3','o4','g','x','u','r','n']) k;
-- u — пошта не підтверджена; n — без сторінки.
insert into auth.users(id, email, email_confirmed_at, raw_user_meta_data)
select current_setting('test.'||k)::uuid, 'poruch-orders-'||k||'-'||current_setting('test.'||k)||'@example.invalid',
 case when k <> 'u' then now() end, jsonb_build_object('display_name', 'Orders '||k, 'birth_date', '1990-01-01')
from unnest(array['o1','o2','o3','o4','g','x','u','r','n']) k;
-- Сторінки: заклади в o1, o3, x, r; клуб в o2, артист в o4.
insert into public.places(name, city, address, latitude, longitude, source, owner_id, slug)
select 'Orders place '||k, 'Ocean', 'Buoy, 1', -41 - random(), -31 - i * 0.01, 'osm', current_setting('test.'||k)::uuid,
 'ot-'||current_setting('test.s')||'-'||k
from unnest(array['o1','o3','x','r']) with ordinality t(k, i);
insert into public.artists(name, key, kind, owner_id)
select 'Orders artist '||k, 'orders-'||current_setting('test.s')||'-'||k, case k when 'o2' then 'club' else 'person' end,
 current_setting('test.'||k)::uuid
from unnest(array['o2','o4']) k;
-- o1 заблокував x.
insert into public.user_blocks(user_id, blocked_id) values (current_setting('test.o1')::uuid, current_setting('test.x')::uuid);

create function pg_temp.uid(p_key text) returns uuid language sql as $$ select current_setting('test.'||p_key)::uuid; $$;
create function pg_temp.as_user(p_key text) returns void language sql as $$
 select set_config('request.jwt.claim.sub', coalesce(current_setting('test.'||p_key, true), ''), true);
$$;
-- Виклик має впасти саме з цим кодом.
create function pg_temp.fails(p_sql text, p_err text) returns void language plpgsql as $$
begin
 execute p_sql;
 raise exception 'no error from: %', p_sql;
exception when others then
 if sqlerrm <> p_err then raise exception 'expected %, got «%» from: %', p_err, sqlerrm, p_sql; end if;
end $$;
create function pg_temp.svc(p_title text, p_min integer default null, p_max integer default null, p_price integer default null,
 p_position integer default null, p_description text default null, p_id uuid default null) returns jsonb language sql as $$
 select public.save_service(p_id, p_title, p_description, p_min, p_max, p_price, p_position);
$$;
-- Нова пропозиція людини p_key, id — у test.svc_<p_key>.
create function pg_temp.offer(p_key text) returns uuid language plpgsql as $$
declare v uuid;
begin
 perform pg_temp.as_user(p_key);
 v := (pg_temp.svc('Пропозиція '||p_key)->>'id')::uuid;
 perform set_config('test.svc_'||p_key, v::text, true);
 return v;
end $$;
create function pg_temp.svc_id(p_key text) returns uuid language sql as $$ select current_setting('test.svc_'||p_key)::uuid; $$;
create function pg_temp.ask(p_service uuid, p_date date default null, p_people integer default 10,
 p_message text default 'Хочемо квіз на корпоратив', p_phone text default null) returns jsonb language sql as $$
 select public.request_service(p_service, p_date, p_people, p_message, p_phone);
$$;
-- Рядки напряму: клієнт таблиць не читає.
create function pg_temp.req(p_id uuid) returns public.service_requests language sql security definer as $$
 select * from public.service_requests where id = p_id;
$$;
create function pg_temp.email(p_key text) returns text language sql security definer as $$
 select email from auth.users where id = current_setting('test.'||p_key)::uuid;
$$;
create function pg_temp.svc_exists(p_id uuid) returns boolean language sql security definer as $$
 select exists(select 1 from public.services where id = p_id);
$$;
create function pg_temp.place_of(p_key text) returns uuid language sql security definer as $$
 select id from public.places where owner_id = current_setting('test.'||p_key)::uuid;
$$;
-- Лише наші: інші тригери теж шлють пуші.
create function pg_temp.mails() returns setof jsonb language sql as $$
 select payload from pg_temp.sent where payload->>'type' = 'service_request';
$$;
create function pg_temp.today() returns date language sql as $$ select (now() at time zone 'Europe/Kyiv')::date; $$;

set local role authenticated;
do $$
declare v jsonb; s1 uuid; s2 uuid; i integer; k text;
begin
 -- Пропозиції: межі, стоп-слова, автопорядок, не більше 6.
 perform pg_temp.as_user('o1');
 perform pg_temp.fails($q$select pg_temp.svc('ab')$q$, 'SERVICE_INVALID');
 perform pg_temp.fails(format('select pg_temp.svc(%L)', repeat('я', 81)), 'SERVICE_INVALID');
 perform pg_temp.fails($q$select pg_temp.svc('Квіз', 10, 5)$q$, 'SERVICE_INVALID');
 perform pg_temp.fails($q$select pg_temp.svc('Квіз', 0)$q$, 'SERVICE_INVALID');
 perform pg_temp.fails($q$select pg_temp.svc('Квіз', null, 1001)$q$, 'SERVICE_INVALID');
 perform pg_temp.fails($q$select pg_temp.svc('Квіз', null, null, -1)$q$, 'SERVICE_INVALID');
 perform pg_temp.fails($q$select pg_temp.svc('Квіз', null, null, 1000001)$q$, 'SERVICE_INVALID');
 perform pg_temp.fails($q$select pg_temp.svc('Квіз', null, null, null, -1)$q$, 'SERVICE_INVALID');
 perform pg_temp.fails(format('select pg_temp.svc(%L, null, null, null, null, %L)', 'Квіз', repeat('я', 601)), 'SERVICE_INVALID');
 perform pg_temp.fails($q$select pg_temp.svc('Казино онлайн для своїх')$q$, 'OBJECTIONABLE_CONTENT');
 v := pg_temp.svc(E'  Квіз \n  для команди ', 20, 60, 8000, null, '   ');
 assert v->>'title' = 'Квіз для команди' and v->'description' = 'null'::jsonb and (v->>'position')::int = 0
  and (v->>'people_min')::int = 20 and (v->>'people_max')::int = 60 and (v->>'price_from')::int = 8000, 'saved and normalised: '||v;
 s1 := (v->>'id')::uuid;
 for i in 2..6 loop v := pg_temp.svc('Пропозиція '||i); assert (v->>'position')::int = i - 1, 'next position'; end loop;
 s2 := (v->>'id')::uuid;
 perform pg_temp.fails($q$select pg_temp.svc('Сьома')$q$, 'SERVICES_LIMIT');
 v := pg_temp.svc('Квіз для команди', 20, null, null, 9, 'Ведучий і питання під вас', s1);
 assert (v->>'position')::int = 9 and v->>'description' = 'Ведучий і питання під вас' and v->'people_max' = 'null'::jsonb, 'edited';
 assert (pg_temp.svc('Пропозиція 6', null, null, 0, null, null, s2)->>'position')::int = 5, 'null position keeps it';
 perform set_config('test.s1', s1::text, true);
 perform set_config('test.s2', s2::text, true);

 -- Кабінет: свої пропозиції й сторінки, де їх видно.
 v := public.my_services();
 assert jsonb_array_length(v->'services') = 6 and v->'requests' = '[]'::jsonb, 'cabinet: '||v;
 assert v->'pages' = jsonb_build_array(jsonb_build_object('kind','p','id',pg_temp.place_of('o1'),
  'slug','ot-'||current_setting('test.s')||'-o1','name','Orders place o1')), 'place page: '||(v->'pages');

 -- Чужу пропозицію не змінити й не видалити.
 perform pg_temp.as_user('o2');
 perform pg_temp.fails(format('select pg_temp.svc(%L, null, null, null, null, null, %L)', 'Чуже', s1), 'NOT_FOUND');
 perform pg_temp.fails(format('select pg_temp.svc(%L, null, null, null, null, null, %L)', 'Нема', gen_random_uuid()), 'NOT_FOUND');
 perform public.delete_service(s1);
 assert pg_temp.svc_exists(s1), 'foreign delete is a no-op';
 v := public.my_services();
 assert v->'services' = '[]'::jsonb and v->'pages'->0->>'kind' = 'a' and v->'pages'->0->'slug' = 'null'::jsonb, 'club page: '||v;
 perform pg_temp.as_user('n');
 assert public.my_services()->'pages' = '[]'::jsonb, 'no page';

 -- Блок на сторінці: за position, s1 (9) — остання.
 v := public.page_services(pg_temp.uid('o1'));
 assert jsonb_array_length(v) = 6 and v->5->>'id' = s1::text and v->0->>'title' = 'Пропозиція 2', 'ordered: '||v;

 -- По пропозиції в кожного; у n без сторінки блоку нема.
 foreach k in array array['o2','o3','o4','x','r','n'] loop perform pg_temp.offer(k); end loop;
 assert public.page_services(pg_temp.uid('n')) = '[]'::jsonb and public.page_services(null) = '[]'::jsonb, 'no page, no block';
 assert jsonb_array_length(public.page_services(pg_temp.uid('o2'))) = 1, 'club page shows offers';
end $$;

-- Гість без акаунта: блок видно; кабінет і запит закриті грантом.
reset role;
set local role anon;
select pg_temp.as_user('nobody');
do $$ begin
 assert jsonb_array_length(public.page_services(pg_temp.uid('o1'))) = 6, 'anon sees offers';
 assert public.page_services(pg_temp.uid('n')) = '[]'::jsonb, 'anon: no page, no block';
 perform pg_temp.fails('select public.my_services()', 'permission denied for function my_services');
 perform pg_temp.fails(format('select pg_temp.ask(%L)', current_setting('test.s1')), 'permission denied for function request_service');
end $$;
reset role;

set local role authenticated;
do $$
declare v jsonb; s1 uuid := current_setting('test.s1')::uuid; s2 uuid := current_setting('test.s2')::uuid; r1 uuid;
begin
 -- Запит: нема пропозиції чи сторінки, межі.
 perform pg_temp.as_user('g');
 perform pg_temp.fails(format('select pg_temp.ask(%L)', gen_random_uuid()), 'NOT_FOUND');
 perform pg_temp.fails('select pg_temp.ask(null)', 'NOT_FOUND');
 perform pg_temp.fails(format('select pg_temp.ask(%L)', pg_temp.svc_id('n')), 'NOT_FOUND');
 perform pg_temp.fails(format('select pg_temp.ask(%L, p_message => %L)', s1, '   '), 'REQUEST_INVALID');
 perform pg_temp.fails(format('select pg_temp.ask(%L, p_message => %L)', s1, repeat('я', 1001)), 'REQUEST_INVALID');
 perform pg_temp.fails(format('select pg_temp.ask(%L, p_people => 0)', s1), 'REQUEST_INVALID');
 perform pg_temp.fails(format('select pg_temp.ask(%L, p_people => 1001)', s1), 'REQUEST_INVALID');
 perform pg_temp.fails(format('select pg_temp.ask(%L, p_date => pg_temp.today() - 1)', s1), 'REQUEST_INVALID');
 perform pg_temp.fails(format('select pg_temp.ask(%L, p_phone => %L)', s1, 'call me'), 'REQUEST_INVALID');
 perform pg_temp.fails(format('select pg_temp.ask(%L, p_phone => %L)', s1, '+ ()'), 'REQUEST_INVALID');
 perform pg_temp.fails(format('select pg_temp.ask(%L, p_phone => %L)', s1, repeat('1', 33)), 'REQUEST_INVALID');
 perform pg_temp.fails(format('select pg_temp.ask(%L, p_message => %L)', s1, 'Купіть закладки'), 'OBJECTIONABLE_CONTENT');
 -- Сам собі й без підтвердженої пошти.
 perform pg_temp.as_user('o1');
 perform pg_temp.fails(format('select pg_temp.ask(%L)', s1), 'REQUEST_INVALID');
 perform pg_temp.as_user('u');
 perform pg_temp.fails(format('select pg_temp.ask(%L)', s1), 'REQUEST_INVALID');
 -- Заблоковані одне одним: ні блоку, ні запиту, в обидва боки.
 perform pg_temp.as_user('x');
 assert public.page_services(pg_temp.uid('o1')) = '[]'::jsonb, 'blocked: no block';
 perform pg_temp.fails(format('select pg_temp.ask(%L)', s1), 'NOT_FOUND');
 perform pg_temp.as_user('o1');
 assert public.page_services(pg_temp.uid('x')) = '[]'::jsonb, 'blocked the other way too';
 perform pg_temp.fails(format('select pg_temp.ask(%L)', pg_temp.svc_id('x')), 'NOT_FOUND');
 assert not exists(select from pg_temp.mails()), 'nothing sent yet';

 -- Перший запит: id, підтверджена пошта, знімок назви, лист.
 perform pg_temp.as_user('g');
 v := pg_temp.ask(s1, pg_temp.today(), 25, E'  Корпоратив на 25.\nМожна на Подолі?  ', ' +380 (67) 123-45-67 ');
 r1 := (v->>'id')::uuid;
 assert v->>'email' = pg_temp.email('g'), 'confirmed email back';
 assert (pg_temp.req(r1)).organizer_id = pg_temp.uid('o1') and (pg_temp.req(r1)).message = E'Корпоратив на 25.\nМожна на Подолі?'
  and (pg_temp.req(r1)).phone = '+380 (67) 123-45-67' and (pg_temp.req(r1)).service_title = 'Квіз для команди'
  and (pg_temp.req(r1)).status = 'new', 'stored trimmed with title snapshot';
 assert (select array_agg(m) from pg_temp.mails() m) = array[jsonb_build_object('type','service_request','request_id',r1)], 'one notify';

 -- Ліміти: 1 цьому організатору за добу (і на іншу його пропозицію), 3 за добу всім.
 perform pg_temp.fails(format('select pg_temp.ask(%L)', s1), 'REQUEST_LIMIT');
 perform pg_temp.fails(format('select pg_temp.ask(%L)', s2), 'REQUEST_LIMIT');
 perform pg_temp.ask(pg_temp.svc_id('o2'));
 perform pg_temp.ask(pg_temp.svc_id('o3'));
 perform pg_temp.fails(format('select pg_temp.ask(%L)', pg_temp.svc_id('o4')), 'REQUEST_LIMIT');
 assert (select count(*) from pg_temp.mails()) = 3, 'a mail per request';

 -- Кабінет: запит з ім'ям і поштою гостя; чужий не бачить і не архівує.
 perform pg_temp.as_user('o1');
 v := public.my_services()->'requests';
 assert jsonb_array_length(v) = 1 and v->0->>'id' = r1::text and v->0->>'requester_name' = 'Orders g'
  and v->0->>'requester_email' = pg_temp.email('g') and (v->0->>'people')::int = 25
  and v->0->>'wish_date' = pg_temp.today()::text and v->0->>'service_title' = 'Квіз для команди' and v->0->>'status' = 'new', 'cabinet: '||v;
 perform pg_temp.as_user('o2');
 assert jsonb_array_length(public.my_services()->'requests') = 1, 'own inbox only';
 perform pg_temp.fails(format('select public.archive_service_request(%L, true)', r1), 'NOT_FOUND');
 perform pg_temp.as_user('g');
 perform pg_temp.fails(format('select public.archive_service_request(%L, true)', r1), 'NOT_FOUND');
 perform pg_temp.as_user('o1');
 perform public.archive_service_request(r1, true);
 assert public.my_services()->'requests'->0->>'status' = 'archived', 'archived';
 perform public.archive_service_request(r1, false);
 assert (pg_temp.req(r1)).status = 'new', 'restored';

 -- Пропозицію видалено — запит лишається зі знімком назви.
 perform public.delete_service(s1);
 assert not pg_temp.svc_exists(s1) and (pg_temp.req(r1)).service_id is null and (pg_temp.req(r1)).service_title = 'Квіз для команди', 'snapshot kept';
 assert jsonb_array_length(public.my_services()->'services') = 5, 'five left';

 -- Таблиці закриті.
 perform pg_temp.fails('select count(*) from public.services', 'permission denied for table services');
 perform pg_temp.fails('select count(*) from public.service_requests', 'permission denied for table service_requests');
end $$;
reset role;

-- r обмежено модерацією; o3 відмовився від закладу (owner_id знято).
update public.account_facts set status = 'limited' where user_id = pg_temp.uid('r');
update public.places set owner_id = null where owner_id = pg_temp.uid('o3');
set local role authenticated;
do $$ begin
 perform pg_temp.as_user('o4');
 assert public.page_services(pg_temp.uid('r')) = '[]'::jsonb, 'restricted: no block';
 assert public.page_services(pg_temp.uid('o3')) = '[]'::jsonb, 'page given up: no block';
 assert public.my_services()->'pages'->0->>'kind' = 'a', 'artist page';
 perform pg_temp.fails(format('select pg_temp.ask(%L)', pg_temp.svc_id('r')), 'NOT_FOUND');
 perform pg_temp.fails(format('select pg_temp.ask(%L)', pg_temp.svc_id('o3')), 'NOT_FOUND');
 perform pg_temp.as_user('r');
 perform pg_temp.fails($q$select pg_temp.svc('Квіз')$q$, 'ACCOUNT_RESTRICTED');
 perform pg_temp.fails(format('select public.delete_service(%L)', pg_temp.svc_id('r')), 'ACCOUNT_RESTRICTED');
end $$;
reset role;

select 'orders: PASS';
rollback;
