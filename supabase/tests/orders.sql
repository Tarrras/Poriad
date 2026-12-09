-- Запускати адміністратором бази. Усе відкочується. «Замовити» (docs/orders.md): адреса сторінки (межі, SLUG_TAKEN,
-- вимкнення), пропозиції (межі, стоп-слова, не більше 6, лише свої, порядок), сторінка й події для гостя (лише
-- indexable, порожньо без сторінки), запит (межі, сам собі, непідтверджена пошта, чужа пропозиція, блокування,
-- обмежений акаунт, ліміти 1 на організатора й 3 на добу), лист через notify_push, кабінет, архів лише своїх, видалення
-- пропозиції зі знімком назви, закриті таблиці.
begin;

create temp table sent(payload jsonb) on commit drop;
create or replace function private.notify_push(p_payload jsonb) returns void language sql security definer set search_path='' as $$
 insert into pg_temp.sent values (p_payload);
$$;
grant select on pg_temp.sent to authenticated;

select set_config('test.s', substr(md5(random()::text), 1, 8), true);
select set_config('test.'||k, gen_random_uuid()::text, true) from unnest(array['o1','o2','o3','o4','g','x','u','r']) k;
-- u — пошта не підтверджена.
insert into auth.users(id, email, email_confirmed_at, raw_user_meta_data)
select current_setting('test.'||k)::uuid, 'poruch-orders-'||k||'-'||current_setting('test.'||k)||'@example.invalid',
 case when k <> 'u' then now() end, jsonb_build_object('display_name', 'Orders '||k, 'birth_date', '1990-01-01')
from unnest(array['o1','o2','o3','o4','g','x','u','r']) k;
-- o1 заблокував x; r обмежено модерацією.
insert into public.user_blocks(user_id, blocked_id) values (current_setting('test.o1')::uuid, current_setting('test.x')::uuid);

create function pg_temp.uid(p_key text) returns uuid language sql as $$ select current_setting('test.'||p_key)::uuid; $$;
create function pg_temp.slug(p_key text) returns text language sql as $$ select 'ot-'||current_setting('test.s')||'-'||p_key; $$;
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
create function pg_temp.ask(p_key text, p_service uuid default null, p_date date default null, p_people integer default 10,
 p_message text default 'Хочемо квіз на корпоратив', p_phone text default null) returns jsonb language sql as $$
 select public.request_service(pg_temp.slug(p_key), p_service, p_date, p_people, p_message, p_phone);
$$;
create function pg_temp.mk(p_via text, p_link boolean) returns uuid language sql as $$
 select public.create_event(p_id=>gen_random_uuid(), p_title=>'Orders test', p_description=>'Перевірка сторінки організатора',
  p_category=>'social', p_city=>'Kyiv', p_address=>'Podil', p_latitude=>50.46, p_longitude=>30.52,
  p_starts_at=>now()+interval '3 days', p_ends_at=>now()+interval '3 days 3 hours', p_time_zone=>'Europe/Kyiv', p_capacity=>10,
  p_via=>p_via, p_link_only=>p_link);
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
-- Лише наші: створення подій шле й інші пуші.
create function pg_temp.mails() returns setof jsonb language sql as $$
 select payload from pg_temp.sent where payload->>'type' = 'service_request';
$$;
create function pg_temp.today() returns date language sql as $$ select (now() at time zone 'Europe/Kyiv')::date; $$;

set local role authenticated;
do $$
declare v jsonb; s1 uuid; s2 uuid; i integer; k text;
begin
 -- Адреса: межі, нижній регістр і пробіли, зайнята, вимкнення.
 perform pg_temp.as_user('o1');
 perform pg_temp.fails($q$select public.set_my_page('ab')$q$, 'SLUG_INVALID');
 perform pg_temp.fails($q$select public.set_my_page('-abc')$q$, 'SLUG_INVALID');
 perform pg_temp.fails($q$select public.set_my_page('abc-')$q$, 'SLUG_INVALID');
 perform pg_temp.fails($q$select public.set_my_page('a_b_c')$q$, 'SLUG_INVALID');
 perform pg_temp.fails($q$select public.set_my_page('квіз')$q$, 'SLUG_INVALID');
 perform pg_temp.fails(format('select public.set_my_page(%L)', repeat('a', 33)), 'SLUG_INVALID');
 assert public.set_my_page('  '||upper(pg_temp.slug('o1'))||' ') = jsonb_build_object('slug', pg_temp.slug('o1')), 'lowercased and trimmed';
 perform pg_temp.as_user('o2');
 perform pg_temp.fails(format('select public.set_my_page(%L)', pg_temp.slug('o1')), 'SLUG_TAKEN');
 foreach k in array array['o2','o3','o4','x','r'] loop perform pg_temp.as_user(k); perform public.set_my_page(pg_temp.slug(k)); end loop;
 perform pg_temp.as_user('o1');
 assert public.set_my_page(null) = jsonb_build_object('slug', null), 'null turns the page off';
 assert public.organizer_page(pg_temp.slug('o1')) is null and public.organizer_slug(pg_temp.uid('o1')) is null, 'off: no page';
 assert public.set_my_page('') = jsonb_build_object('slug', null), 'empty string turns it off too';
 perform public.set_my_page(pg_temp.slug('o1'));
 assert (public.my_page()->>'slug') = pg_temp.slug('o1'), 'cabinet shows the address';

 -- Пропозиції: межі, стоп-слова, автопорядок, не більше 6.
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

 -- Чужу пропозицію не змінити й не видалити.
 perform pg_temp.as_user('o2');
 perform pg_temp.fails(format('select pg_temp.svc(%L, null, null, null, null, null, %L)', 'Чуже', s1), 'NOT_FOUND');
 perform pg_temp.fails(format('select pg_temp.svc(%L, null, null, null, null, null, %L)', 'Нема', gen_random_uuid()), 'NOT_FOUND');
 perform public.delete_service(s1);
 assert pg_temp.svc_exists(s1), 'foreign delete is a no-op';
 assert jsonb_array_length(public.my_page()->'services') = 0, 'own list only';

 -- Сторінка: пропозиції за position; s1 (9) — остання.
 v := public.organizer_page(pg_temp.slug('o1'));
 assert v->>'id' = pg_temp.uid('o1')::text and v->>'name' = 'Orders o1' and v->>'slug' = pg_temp.slug('o1'), 'page head: '||v;
 assert jsonb_array_length(v->'services') = 6 and v->'services'->5->>'id' = s1::text and v->'services'->0->>'title' = 'Пропозиція 2', 'ordered';
 assert public.organizer_page(upper(pg_temp.slug('o1'))) is not null, 'address is case-insensitive';
 assert public.organizer_page(pg_temp.uid('o1')::text) is null, 'no page by uuid';

 -- Події: лише ті, що бачать пошуковики.
 perform pg_temp.as_user('o1');
 perform set_config('test.web', pg_temp.mk('web', false)::text, true);
 perform pg_temp.mk('web', true);
 perform pg_temp.mk('app', false);
 perform set_config('test.s1', s1::text, true);
end $$;

-- Гість без акаунта: сторінка, події, адреса; кабінет і запит закриті грантом.
reset role;
set local role anon;
select pg_temp.as_user('nobody');
do $$ begin
 assert public.organizer_page(pg_temp.slug('o1')) is not null, 'anon sees the page';
 assert public.organizer_slug(pg_temp.uid('o1')) = pg_temp.slug('o1'), 'anon gets the slug';
 assert (select array_agg(id) from public.organizer_events(pg_temp.uid('o1'))) = array[current_setting('test.web')::uuid],
  'only the indexable event';
 perform pg_temp.fails('select public.my_page()', 'permission denied for function my_page');
 perform pg_temp.fails($q$select pg_temp.ask('o1')$q$, 'permission denied for function request_service');
end $$;
reset role;

set local role authenticated;
do $$
declare v jsonb; s1 uuid := current_setting('test.s1')::uuid; s_o2 uuid; r1 uuid;
begin
 -- Вимкнена сторінка — подій нема.
 perform pg_temp.as_user('o1');
 perform public.set_my_page(null);
 assert not exists(select 1 from public.organizer_events(pg_temp.uid('o1'))), 'off: no events';
 perform public.set_my_page(pg_temp.slug('o1'));
 perform pg_temp.as_user('o2');
 s_o2 := (pg_temp.svc('Майстер-клас')->>'id')::uuid;

 -- Запит: межі.
 perform pg_temp.as_user('g');
 perform pg_temp.fails($q$select public.request_service('ot-nope-nope', null, null, 10, 'Привіт', null)$q$, 'NOT_FOUND');
 perform pg_temp.fails(format('select pg_temp.ask(%L, %L)', 'o1', s_o2), 'NOT_FOUND');
 perform pg_temp.fails(format('select pg_temp.ask(%L, %L)', 'o1', gen_random_uuid()), 'NOT_FOUND');
 perform pg_temp.fails($q$select pg_temp.ask('o1', p_message => '   ')$q$, 'REQUEST_INVALID');
 perform pg_temp.fails(format('select pg_temp.ask(%L, p_message => %L)', 'o1', repeat('я', 1001)), 'REQUEST_INVALID');
 perform pg_temp.fails($q$select pg_temp.ask('o1', p_people => 0)$q$, 'REQUEST_INVALID');
 perform pg_temp.fails($q$select pg_temp.ask('o1', p_people => 1001)$q$, 'REQUEST_INVALID');
 perform pg_temp.fails($q$select pg_temp.ask('o1', p_date => pg_temp.today() - 1)$q$, 'REQUEST_INVALID');
 perform pg_temp.fails($q$select pg_temp.ask('o1', p_phone => 'call me')$q$, 'REQUEST_INVALID');
 perform pg_temp.fails($q$select pg_temp.ask('o1', p_phone => '+ ()')$q$, 'REQUEST_INVALID');
 perform pg_temp.fails(format('select pg_temp.ask(%L, p_phone => %L)', 'o1', repeat('1', 33)), 'REQUEST_INVALID');
 perform pg_temp.fails($q$select pg_temp.ask('o1', p_message => 'Купіть закладки')$q$, 'OBJECTIONABLE_CONTENT');
 -- Сам собі й без підтвердженої пошти.
 perform pg_temp.as_user('o1');
 perform pg_temp.fails($q$select pg_temp.ask('o1')$q$, 'REQUEST_INVALID');
 perform pg_temp.as_user('u');
 perform pg_temp.fails($q$select pg_temp.ask('o1')$q$, 'REQUEST_INVALID');
 -- Заблоковані одне одним: сторінки нема в обидва боки.
 perform pg_temp.as_user('x');
 assert public.organizer_page(pg_temp.slug('o1')) is null and public.organizer_slug(pg_temp.uid('o1')) is null, 'blocked: no page';
 assert not exists(select 1 from public.organizer_events(pg_temp.uid('o1'))), 'blocked: no events';
 perform pg_temp.fails($q$select pg_temp.ask('o1')$q$, 'NOT_FOUND');
 perform pg_temp.as_user('o1');
 assert public.organizer_page(pg_temp.slug('x')) is null, 'blocked the other way too';
 assert not exists(select from pg_temp.mails()), 'nothing sent yet';

 -- Перший запит: id, підтверджена пошта, лист.
 perform pg_temp.as_user('g');
 v := pg_temp.ask('o1', s1, pg_temp.today(), 25, E'  Корпоратив на 25.\nМожна на Подолі?  ', ' +380 (67) 123-45-67 ');
 r1 := (v->>'id')::uuid;
 assert v->>'email' = pg_temp.email('g'), 'confirmed email back';
 assert (pg_temp.req(r1)).message = E'Корпоратив на 25.\nМожна на Подолі?' and (pg_temp.req(r1)).phone = '+380 (67) 123-45-67'
  and (pg_temp.req(r1)).service_title = 'Квіз для команди' and (pg_temp.req(r1)).status = 'new', 'stored trimmed with title snapshot';
 assert (select array_agg(m) from pg_temp.mails() m) = array[jsonb_build_object('type','service_request','request_id',r1)], 'one notify';

 -- Ліміти: 1 цьому організатору за добу, 3 за добу всім.
 perform pg_temp.fails($q$select pg_temp.ask('o1')$q$, 'REQUEST_LIMIT');
 perform pg_temp.ask('o2', s_o2);
 perform pg_temp.ask('o3');
 perform pg_temp.fails($q$select pg_temp.ask('o4')$q$, 'REQUEST_LIMIT');
 assert (select count(*) from pg_temp.mails()) = 3, 'a mail per request';

 -- Кабінет: запит з ім'ям і поштою гостя; чужий не бачить і не архівує.
 perform pg_temp.as_user('o1');
 v := public.my_page()->'requests';
 assert jsonb_array_length(v) = 1 and v->0->>'id' = r1::text and v->0->>'requester_name' = 'Orders g'
  and v->0->>'requester_email' = pg_temp.email('g') and (v->0->>'people')::int = 25
  and v->0->>'wish_date' = pg_temp.today()::text and v->0->>'service_title' = 'Квіз для команди' and v->0->>'status' = 'new', 'cabinet: '||v;
 perform pg_temp.as_user('o2');
 assert jsonb_array_length(public.my_page()->'requests') = 1, 'own inbox only';
 perform pg_temp.fails(format('select public.archive_service_request(%L, true)', r1), 'NOT_FOUND');
 perform pg_temp.as_user('g');
 perform pg_temp.fails(format('select public.archive_service_request(%L, true)', r1), 'NOT_FOUND');
 perform pg_temp.as_user('o1');
 perform public.archive_service_request(r1, true);
 assert public.my_page()->'requests'->0->>'status' = 'archived', 'archived';
 perform public.archive_service_request(r1, false);
 assert (pg_temp.req(r1)).status = 'new', 'restored';

 -- Пропозицію видалено — запит лишається зі знімком назви.
 perform public.delete_service(s1);
 assert not pg_temp.svc_exists(s1) and (pg_temp.req(r1)).service_id is null and (pg_temp.req(r1)).service_title = 'Квіз для команди', 'snapshot kept';
 assert jsonb_array_length(public.my_page()->'services') = 5, 'five left';

 -- Обмежений акаунт: сторінки нема, запит не пройде, правити не може.
 perform pg_temp.as_user('o4');
 assert public.organizer_page(pg_temp.slug('r')) is not null, 'r visible while active';

 -- Таблиці закриті.
 perform pg_temp.fails('select count(*) from public.services', 'permission denied for table services');
 perform pg_temp.fails('select count(*) from public.service_requests', 'permission denied for table service_requests');
end $$;
reset role;

update public.account_facts set status = 'limited' where user_id = pg_temp.uid('r');
set local role authenticated;
do $$ begin
 perform pg_temp.as_user('o4');
 assert public.organizer_page(pg_temp.slug('r')) is null and public.organizer_slug(pg_temp.uid('r')) is null, 'restricted: no page';
 perform pg_temp.as_user('g');
 perform pg_temp.fails($q$select pg_temp.ask('r')$q$, 'NOT_FOUND');
 perform pg_temp.as_user('r');
 perform pg_temp.fails($q$select pg_temp.svc('Квіз')$q$, 'ACCOUNT_RESTRICTED');
 perform pg_temp.fails($q$select public.set_my_page('ot-other')$q$, 'ACCOUNT_RESTRICTED');
end $$;
reset role;

select 'orders: PASS';
rollback;
