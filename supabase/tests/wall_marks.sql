-- Запускати адміністратором бази. Усе відкочується. «Живі стіни» (docs/walls.md): файли (лише своя тека, лише дві назви,
-- до 30), створення (повтор з тим самим id, поганий текст, стоп-слова, вік, без файлів, завелике фото, не більше 5),
-- видимість (гість, 3 км, блокування, обмежений автор, доба), drop (лише власник закладу, до 300 м, stock, повторне
-- взяття, свої заклади поруч), видалення лише автором, скарги (3 різні ховають, свіжі акаунти не рахуються, решта скарг як була),
-- прибирання файлів і видалення акаунта, закриті таблиці, напис лише за посиланням (20261223140000).
begin;

select set_config('test.'||k, gen_random_uuid()::text, true)
from unnest(array['a','b','c','d','x','v','n','r1','r2','r3','r4','m1','m2','l1','d1','ev','msg','big']) k;
-- a, v — автори; x заблокував a; n не вказав вік; r1…r3 — акаунти, старші за три дні, r4 — свіжий.
insert into auth.users(id, email, created_at, raw_user_meta_data)
select current_setting('test.'||k)::uuid, 'poruch-walls-'||k||'-'||current_setting('test.'||k)||'@example.invalid',
 case when k in ('r1','r2','r3') then now() - interval '10 days' else now() end,
 jsonb_strip_nulls(jsonb_build_object('display_name', 'Walls '||k, 'birth_date', case when k <> 'n' then '1990-01-01' end))
from unnest(array['a','b','c','d','x','v','n','r1','r2','r3','r4']) k;
insert into public.user_blocks(user_id, blocked_id) values (current_setting('test.x')::uuid, current_setting('test.a')::uuid);
insert into public.places(name, city, address, latitude, longitude, source, owner_id)
values ('Walls cafe', 'Київ', 'Buoy, 1', -41, -31, 'osm', current_setting('test.v')::uuid);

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
create function pg_temp.cafe() returns uuid language sql security definer as $$
 select id from public.places where owner_id = current_setting('test.v')::uuid;
$$;
-- Файли, як після завантаження: під роллю людини, тобто крізь політики Storage.
create function pg_temp.files(p_id uuid, p_size integer default 200000) returns void language sql as $$
 insert into storage.objects(bucket_id, name, metadata) values
  ('wall-files', auth.uid()||'/'||p_id||'/photo.jpg', jsonb_build_object('size', p_size, 'mimetype', 'image/jpeg')),
  ('wall-files', auth.uid()||'/'||p_id||'/wall.map', '{"size": 9000000, "mimetype": "application/octet-stream"}');
$$;
create function pg_temp.note(p_id uuid, p_text text, p_detail text default null, p_lat float8 default -41, p_lon float8 default -31) returns jsonb
language sql as $$ select public.create_wall_mark(p_id, 'note', p_text, p_detail, p_lat, p_lon); $$;
create function pg_temp.near() returns jsonb language sql as $$ select public.walls_near(-41, -31); $$;
create function pg_temp.sees(p_key text) returns boolean language sql as $$
 select exists(select 1 from jsonb_array_elements(pg_temp.near()) w where w->>'id' = current_setting('test.'||p_key));
$$;

set local role authenticated;
do $$
declare v jsonb; t text; i integer; id uuid; m1 uuid := pg_temp.uid('m1'); rls text := 'new row violates row-level security policy for table "objects"';
begin
 -- Файли: чужа тека, інша назва, глибша тека, без теки напису — ні.
 perform pg_temp.as_user('a');
 foreach t in array array[pg_temp.uid('b')||'/'||m1||'/photo.jpg', pg_temp.uid('a')||'/'||m1||'/other.jpg',
  pg_temp.uid('a')||'/'||m1||'/a/photo.jpg', pg_temp.uid('a')||'/photo.jpg'] loop
  perform pg_temp.fails(format('insert into storage.objects(bucket_id, name) values (%L, %L)', 'wall-files', t), rls);
 end loop;

 -- Без файлів і з завеликим фото — ні.
 perform pg_temp.fails(format('select pg_temp.note(%L, %L)', m1, 'Я ТУТ'), 'INVALID_IMAGE');
 perform pg_temp.files(pg_temp.uid('big'), 1048577);
 perform pg_temp.fails(format('select pg_temp.note(%L, %L)', pg_temp.uid('big'), 'Я ТУТ'), 'INVALID_IMAGE');

 -- Текст: рядки, довжина, алфавіт, стоп-слова (зокрема розірвані на два рядки), дрібниці.
 perform pg_temp.files(m1);
 foreach t in array array['', '   ', 'СІМЛІТЕ', E'РАЗ\nДВА\nТРИ', 'привіт', 'ЁЖ', 'А/Б', '🙂'] loop
  perform pg_temp.fails(format('select pg_temp.note(%L, %L)', m1, t), 'WALL_INVALID');
 end loop;
 perform pg_temp.fails(format('select pg_temp.note(%L, null)', m1), 'WALL_INVALID');
 perform pg_temp.fails(format('select pg_temp.note(%L, %L)', m1, 'FUCK'), 'OBJECTIONABLE_CONTENT');
 perform pg_temp.fails(format('select pg_temp.note(%L, %L)', m1, E'FU\nCK'), 'OBJECTIONABLE_CONTENT');
 perform pg_temp.fails(format('select pg_temp.note(%L, %L, %L)', m1, 'ТУТ', 'Казино онлайн для своїх'), 'OBJECTIONABLE_CONTENT');
 perform pg_temp.fails(format('select pg_temp.note(%L, %L, %L)', m1, 'ТУТ', repeat('я', 41)), 'WALL_INVALID');
 perform pg_temp.fails(format('select pg_temp.note(%L, %L, null, 91)', m1, 'ТУТ'), 'WALL_INVALID');
 perform pg_temp.fails(format('select pg_temp.note(%L, %L, null, %L)', m1, 'ТУТ', 'NaN'), 'WALL_INVALID');
 perform pg_temp.fails(format('select public.create_wall_mark(%L, %L, %L, null, -41, -31, 5)', m1, 'note', 'ТУТ'), 'WALL_INVALID');
 perform pg_temp.fails(format('select public.create_wall_mark(%L, %L, %L, null, -41, -31)', m1, 'poster', 'ТУТ'), 'WALL_INVALID');

 -- Створено: краї й порожній рядок прибрано, автор — лише id та ім'я, повтор з тим самим id нічого не міняє.
 v := pg_temp.note(m1, E' Я \nТУТ! ', '  о  сьомій ');
 assert v->>'text' = E'Я\nТУТ!' and v->>'detail' = 'о сьомій' and (v->>'mine')::boolean and v->>'author_name' = 'Walls a'
  and v->>'photo_path' = pg_temp.uid('a')||'/'||m1||'/photo.jpg' and v->>'map_path' = pg_temp.uid('a')||'/'||m1||'/wall.map'
  and v->'left' = 'null'::jsonb and v->'taken' = 'false'::jsonb
  and (v->>'expires_at')::timestamptz = (v->>'created_at')::timestamptz + interval '24 hours', 'created: '||v::text;
 assert (select array_agg(k order by k) from jsonb_object_keys(v) k) = array['author_id','author_name','created_at','detail',
  'expires_at','id','kind','latitude','left','link_only','longitude','map_path','mine','photo_path','room_path','taken','text'], 'nothing else about the author';
 assert pg_temp.note(m1, 'ІНШЕ')->>'text' = E'Я\nТУТ!', 'idempotent';

 -- Не більше 5 живих.
 for i in 1..4 loop
  id := gen_random_uuid(); perform pg_temp.files(id); perform pg_temp.note(id, 'НОМЕР'||i, null, -40);
 end loop;
 id := gen_random_uuid(); perform pg_temp.files(id);
 perform pg_temp.fails(format('select pg_temp.note(%L, %L)', id, 'ШІСТЬ'), 'TOO_MANY_WALLS');
 -- Тека — до 30 файлів: 14 уже є (big, m1, чотири номери й шоста).
 for i in 1..8 loop perform pg_temp.files(gen_random_uuid()); end loop;
 perform pg_temp.fails(format('select pg_temp.files(%L)', gen_random_uuid()), rls);

 -- Сусід бачить не своє; за 3 км — ні; чужий id не перехопити; таблиці закриті.
 perform pg_temp.as_user('b');
 v := pg_temp.near();
 assert jsonb_array_length(v) = 1 and v->0->>'id' = m1::text and not (v->0->>'mine')::boolean, 'near: '||v::text;
 assert jsonb_array_length(public.walls_near(-41.026, -31)) = 1 and public.walls_near(-41.028, -31) = '[]'::jsonb, '3 km';
 assert public.walls_near(null, null) = '[]'::jsonb, 'no point';
 assert public.wall_mark(m1)->>'text' = E'Я\nТУТ!', 'one';
 perform pg_temp.fails(format('select public.wall_mark(%L)', gen_random_uuid()), 'WALL_GONE');
 perform pg_temp.fails(format('select pg_temp.note(%L, %L)', m1, 'МОЄ'), 'WALL_INVALID');
 perform pg_temp.fails(format('select public.delete_wall_mark(%L)', m1), 'WALL_GONE');
 perform pg_temp.fails(format('select public.take_wall_drop(%L)', m1), 'WALL_GONE');
 perform pg_temp.fails('select count(*) from public.wall_marks', 'permission denied for table wall_marks');
 perform pg_temp.fails('select count(*) from public.wall_takes', 'permission denied for table wall_takes');

 -- Блокування ховає в обидва боки; автор стирає своє.
 perform pg_temp.as_user('x');
 assert not pg_temp.sees('m1'), 'blocked: hidden';
 perform pg_temp.fails(format('select public.wall_mark(%L)', m1), 'WALL_GONE');
 perform pg_temp.fails(format('select public.report_wall_mark(%L, %L)', m1, 'spam'), 'WALL_GONE');
 perform pg_temp.files(pg_temp.uid('m2')); perform pg_temp.files(pg_temp.uid('l1'));
 perform pg_temp.note(pg_temp.uid('m2'), 'ВІД X');
 assert pg_temp.sees('m2'), 'own is visible';
 perform pg_temp.as_user('a');
 assert not pg_temp.sees('m2') and pg_temp.sees('m1'), 'blocked: the other way';
 perform pg_temp.as_user('x');
 perform public.delete_wall_mark(pg_temp.uid('m2'));
 assert not pg_temp.sees('m2'), 'author deleted';

 -- Лише за посиланням: на мапі — тільки в автора, за id — у кожного; скарга діє так само.
 perform public.create_wall_mark(pg_temp.uid('l1'), 'note', 'ДЛЯ B', null, -41, -31, p_link_only => true);
 assert pg_temp.sees('l1') and (public.wall_mark(pg_temp.uid('l1'))->>'link_only')::boolean, 'own link-only note is on my map';
 perform pg_temp.as_user('b');
 assert not pg_temp.sees('l1') and pg_temp.sees('m1'), 'link-only: not on the map';
 assert public.wall_mark(pg_temp.uid('l1'))->>'text' = 'ДЛЯ B', 'link-only: open by id';
 perform public.report_wall_mark(pg_temp.uid('l1'), 'spam');

 -- Без віку — як у create_event.
 perform pg_temp.as_user('n');
 perform pg_temp.fails(format('select pg_temp.note(%L, %L)', gen_random_uuid(), 'ТУТ'), 'AGE_REQUIRED');
end $$;

-- Drop: лише власник, лише біля закладу, з описом і stock.
do $$
declare v jsonb; d1 uuid := pg_temp.uid('d1'); c uuid := pg_temp.cafe(); q text := 'select public.create_wall_mark(%L, %L, %L, %L, %s, -31, %s, %L)';
begin
 perform pg_temp.as_user('b');
 assert public.my_wall_places(-41, -31) = '[]'::jsonb, 'someone else has no places here';
 perform pg_temp.fails(format(q, d1, 'drop', 'КАВА', 'Кава за стіною', -41, 2, c), 'NOT_PLACE_OWNER');
 perform pg_temp.as_user('v');
 assert public.my_wall_places(-41.002, -31) = jsonb_build_array(jsonb_build_object('id', c, 'name', 'Walls cafe')), 'own place nearby';
 assert public.my_wall_places(-41.003, -31) = '[]'::jsonb, 'own place too far';
 perform pg_temp.files(d1);
 perform pg_temp.fails(format(q, d1, 'drop', 'КАВА', 'Кава за стіною', -41.003, 2, c), 'WALL_TOO_FAR');
 perform pg_temp.fails(format(q, d1, 'drop', 'КАВА', null, -41, 2, c), 'WALL_INVALID');
 perform pg_temp.fails(format(q, d1, 'drop', 'КАВА', 'Кава за стіною', -41, 0, c), 'WALL_INVALID');
 perform pg_temp.fails(format(q, d1, 'drop', 'КАВА', 'Кава за стіною', -41, 51, c), 'WALL_INVALID');
 perform pg_temp.fails(format(q, d1, 'drop', 'КАВА', 'Кава за стіною', -41, 'null', c), 'WALL_INVALID');
 perform pg_temp.fails(format(q, d1, 'drop', 'КАВА', 'Кава за стіною', -41, 2, null), 'WALL_INVALID');
 perform pg_temp.fails(format(q, d1, 'drop', 'КАВА', 'Кава за стіною', -41, 2, c), 'INVALID_IMAGE');
 insert into storage.objects(bucket_id, name, metadata) values ('wall-files', pg_temp.uid('v')||'/'||d1||'/room.jpg', '{"size": 900000, "mimetype": "image/jpeg"}');
 perform pg_temp.fails(format('select public.create_wall_mark(%L, %L, %L, %L, -41.002, -31, 2, %L, true)', d1, 'drop', 'КАВА', 'Кава за стіною', c), 'WALL_INVALID');
 v := public.create_wall_mark(d1, 'drop', 'КАВА', 'Кава за стіною', -41.002, -31, 2, c);
 assert v->>'author_name' = 'Walls cafe', 'a gift is signed by the place';
 assert v->>'room_path' = pg_temp.uid('v')||'/'||d1||'/room.jpg', 'the room behind the wall';
 assert (v->>'left')::int = 2 and v->>'kind' = 'drop', 'drop: '||v::text;

 -- Двоє забирають, повтор не рахується двічі, третьому — нема.
 perform pg_temp.as_user('b');
 v := public.take_wall_drop(d1);
 assert (v->>'left')::int = 1 and (v->>'taken')::boolean, 'first: '||v::text;
 assert (public.take_wall_drop(d1)->>'left')::int = 1, 'again is the same take';
 perform pg_temp.as_user('c');
 assert not (public.wall_mark(d1)->>'taken')::boolean, 'taken is personal';
 perform public.take_wall_drop(d1);
 perform pg_temp.as_user('d');
 perform pg_temp.fails(format('select public.take_wall_drop(%L)', d1), 'DROP_GONE');
 assert (public.wall_mark(d1)->>'left')::int = 0, 'empty stays visible';
end $$;

-- Скарги: своя — ні; повтор — та сама; скарга на людину лишається окремою; свіжий акаунт не рахується, третій давній ховає.
do $$
declare v_id uuid; k text; m1 uuid := pg_temp.uid('m1');
begin
 perform pg_temp.as_user('a');
 perform pg_temp.fails(format('select public.report_wall_mark(%L, %L)', m1, 'spam'), 'CANNOT_REPORT_SELF');
 perform pg_temp.as_user('r1');
 perform pg_temp.fails(format('select public.report_wall_mark(%L, %L)', m1, 'bored'), 'INVALID_REASON');
 v_id := public.report_wall_mark(m1, 'harassment', 'Це про мене');
 assert public.report_wall_mark(m1, 'spam') = v_id, 'one report per person';
 assert (select subject_type = 'wall' and wall_mark_id = m1 and event_id is null and message_id is null
   and details = E'Це про мене\nСтіна: Я / ТУТ!\nо сьомій' from public.reports where id = v_id), 'report keeps the words';
 assert public.report_user(pg_temp.uid('a'), 'spam', null) <> v_id, 'a report on the person is separate';
 foreach k in array array['r4','r2'] loop
  perform pg_temp.as_user(k); perform public.report_wall_mark(m1, 'spam');
 end loop;
 assert pg_temp.sees('m1'), 'two qualified reporters are not enough';
 perform pg_temp.as_user('r3'); perform public.report_wall_mark(m1, 'spam');
 assert not pg_temp.sees('m1'), 'three hide it';
 perform pg_temp.fails(format('select public.wall_mark(%L)', m1), 'WALL_GONE');
end $$;
reset role;

-- Подія й повідомлення ховаються, як і раніше.
insert into public.events(id,organizer_id,title,description,category,city,address,latitude,longitude,starts_at,ends_at,time_zone,capacity,status)
values (pg_temp.uid('ev'), pg_temp.uid('a'), 'Walls event', 'Reports check', 'social', 'Kyiv', 'Podil', 50.46, 30.52,
 now() + interval '1 day', now() + interval '2 days', 'Europe/Kyiv', 10, 'published');
insert into public.event_messages(id, event_id, author_id, body) values (pg_temp.uid('msg'), pg_temp.uid('ev'), pg_temp.uid('a'), 'Повідомлення');
insert into public.reports(reporter_id, subject_type, event_id, subject_user_id, message_id, reason)
select pg_temp.uid(k), 'user', pg_temp.uid('ev'), pg_temp.uid('a'), pg_temp.uid('msg'), 'spam' from unnest(array['r1','r2','r3']) k;
insert into public.reports(reporter_id, subject_type, event_id, reason)
select pg_temp.uid(k), 'event', pg_temp.uid('ev'), 'spam' from unnest(array['r1','r2','r3']) k;
do $$ begin
 assert (select status from public.events where id = pg_temp.uid('ev')) = 'hidden', 'event hidden as before';
 assert (select hidden_at from public.event_messages where id = pg_temp.uid('msg')) is not null, 'message hidden as before';
end $$;

-- Гість: дивиться, але не пише.
set local role anon;
select pg_temp.as_user('nobody');
do $$ begin
 assert pg_temp.sees('d1') and public.wall_mark(pg_temp.uid('d1'))->>'mine' = 'false', 'anon sees walls';
 assert not pg_temp.sees('l1') and public.wall_mark(pg_temp.uid('l1'))->>'text' = 'ДЛЯ B', 'anon opens a link-only note by id';
 perform pg_temp.fails(format('select public.take_wall_drop(%L)', pg_temp.uid('d1')), 'permission denied for function take_wall_drop');
 perform pg_temp.fails(format('select public.create_wall_mark(%L, %L, %L, null, 0, 0)', pg_temp.uid('d1'), 'note', 'ТУТ'), 'permission denied for function create_wall_mark');
 perform pg_temp.fails('select public.my_wall_places(-41, -31)', 'permission denied for function my_wall_places');
 perform pg_temp.fails('select private.purge_walls()', 'permission denied for function purge_walls');
end $$;
reset role;

-- Обмежений автор: його стін не видно й нових не лишити; повернули — усе як було.
update public.account_facts set status = 'limited' where user_id = pg_temp.uid('v');
do $$ begin
 perform pg_temp.as_user('d');
 assert not pg_temp.sees('d1'), 'limited author: hidden';
 perform pg_temp.as_user('v');
 perform pg_temp.fails(format('select public.create_wall_mark(%L, %L, %L, null, 0, 0)', gen_random_uuid(), 'note', 'ТУТ'), 'ACCOUNT_RESTRICTED');
end $$;
update public.account_facts set status = 'active' where user_id = pg_temp.uid('v');

-- Доба: прострочений зникає зі списку одразу, а рядок і файли — на найближчому прибиранні. Файли живих (і прихованого
-- скаргами) лишаються, неопублікованих — ні, щойно завантажені чекають на свій напис.
update storage.objects set created_at = now() - interval '25 hours' where bucket_id = 'wall-files' and name like pg_temp.uid('v')||'/%';
update public.wall_marks set expires_at = now() where id = pg_temp.uid('d1');
update storage.objects set created_at = now() - interval '2 hours' where bucket_id = 'wall-files' and name like pg_temp.uid('a')||'/%';
insert into storage.objects(bucket_id, name) values ('wall-files', pg_temp.uid('c')||'/'||pg_temp.uid('m2')||'/photo.jpg');
do $$ begin
 perform pg_temp.as_user('d');
 assert not pg_temp.sees('d1'), 'expired: hidden at once';
 perform pg_temp.fails(format('select public.take_wall_drop(%L)', pg_temp.uid('d1')), 'WALL_GONE');
 perform private.purge_walls();
 assert not exists(select 1 from public.wall_marks where id = pg_temp.uid('d1')), 'expired row gone';
 assert not exists(select 1 from public.wall_takes where mark_id = pg_temp.uid('d1')), 'takes gone';
 assert not exists(select 1 from storage.objects where bucket_id = 'wall-files' and name like pg_temp.uid('v')||'/%'), 'expired files gone';
 assert (select count(*) from storage.objects where bucket_id = 'wall-files' and name like pg_temp.uid('a')||'/%') = 10, 'live walls keep files, unpublished ones go';
 assert exists(select 1 from storage.objects where bucket_id = 'wall-files' and name like pg_temp.uid('c')||'/%'), 'a fresh upload waits for its wall';
end $$;

-- Стертий напис — скарга на нього лишається. Окремо від видалення акаунта: рядок скарги, вставлений у цій самій
-- транзакції, Postgres перевіряє за FK ще раз посеред каскаду; у житті скарга завжди з іншої транзакції.
-- Видалення акаунта: решта написів і файлів.
do $$ begin
 perform pg_temp.as_user('a');
 perform public.delete_wall_mark(pg_temp.uid('m1'));
 perform private.delete_my_account();
 assert not exists(select 1 from public.wall_marks where author_id = pg_temp.uid('a')), 'walls gone';
 assert not exists(select 1 from storage.objects where bucket_id = 'wall-files' and name like pg_temp.uid('a')||'/%'), 'files gone';
 assert (select count(*) from public.reports where subject_type = 'wall' and wall_mark_id is null and reporter_id = pg_temp.uid('r1')) = 1, 'report stays';
end $$;

select 'wall_marks: PASS';
rollback;
