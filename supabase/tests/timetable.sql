-- Запускати адміністратором бази. Усе відкочується. Рейси поїздок (20261225110000, tools/timetable/README.md):
-- load_route замінює пару лише коли рейсів не стало різко менше, load_fares замінює весь список, anon таблиць не бачить.
begin;

-- n рейсів пʼятниці 8 січня 2027, щогодини з 06:00.
create function pg_temp.runs(n integer) returns jsonb language sql as $$
 select coalesce(jsonb_agg(jsonb_build_object('departs_at', timestamptz '2027-01-08 06:00+02' + make_interval(hours => i),
  'arrives_at', timestamptz '2027-01-08 11:00+02' + make_interval(hours => i), 'number', i::text, 'fast', i = 0)), '[]')
 from generate_series(0, n - 1) i $$;
create function pg_temp.load(n integer, p_force boolean default false, p_at timestamptz default '2027-01-01 00:00+02',
 p_to text default 'Тест Б', p_skipped integer default 0) returns text language sql as $$
 select private.load_route('Тест А', p_to, pg_temp.runs(n), p_at, p_force, p_skipped) $$;
create function pg_temp.stored(p_to text default 'Тест Б') returns integer language sql as $$
 select count(*)::integer from private.train_runs where from_city = 'Тест А' and to_city = p_to $$;
create function pg_temp.route(p_to text default 'Тест Б') returns private.train_routes language sql as $$
 select * from private.train_routes where from_city = 'Тест А' and to_city = p_to $$;

do $$ begin
 assert pg_temp.load(10) = 'loaded' and pg_temp.stored() = 10 and (pg_temp.route()).runs = 10, '10 рейсів';
 assert pg_temp.load(4, p_at => '2027-01-02 00:00+02') = 'kept', 'з 10 до 4 — не замінюємо';
 assert pg_temp.stored() = 10 and (pg_temp.route()).runs = 10
  and (pg_temp.route()).loaded_at = '2027-01-01 00:00+02', 'старі рейси й стара дата';
 assert pg_temp.load(5) = 'loaded' and pg_temp.stored() = 5, 'рівно половина — не «понад половину»';
 assert pg_temp.load(10) = 'loaded';
 assert pg_temp.load(4, true, '2027-01-02 00:00+02') = 'loaded' and pg_temp.stored() = 4
  and (pg_temp.route()).runs = 4 and (pg_temp.route()).loaded_at = '2027-01-02 00:00+02', 'p_force';

 assert pg_temp.load(6, p_to => 'Тест В') = 'loaded';
 assert pg_temp.load(2, p_to => 'Тест В') = 'loaded' and pg_temp.stored('Тест В') = 2, 'поріг лише від 8';
 -- Рейси, що вже поїхали, у порівняння не йдуть: з 10 на 11:30 лишилось 4 майбутні (12:00–15:00).
 assert pg_temp.load(10, p_to => 'Тест Г') = 'loaded';
 assert pg_temp.load(1, p_at => '2027-01-08 11:30+02', p_to => 'Тест Г') = 'loaded', 'лише майбутні';
 assert pg_temp.load(0, p_to => 'Тест Д') = 'loaded' and (pg_temp.route('Тест Д')).runs = 0, 'порожній напрямок';

 -- Нерозібрані рядки пишуться разом із рейсами й так само замінюються; 'kept' їх не чіпає.
 assert pg_temp.load(10, p_to => 'Тест Є', p_skipped => 2) = 'loaded' and (pg_temp.route('Тест Є')).skipped = 2, 'пропущені рядки';
 assert pg_temp.load(4, p_to => 'Тест Є', p_skipped => 5) = 'kept' and (pg_temp.route('Тест Є')).skipped = 2, 'старі рейси — стара кількість';
 assert pg_temp.load(9, p_to => 'Тест Є') = 'loaded' and (pg_temp.route('Тест Є')).skipped = 0, 'усе розібрано';

 begin
  perform private.load_route('Тест А', 'Тест Е', jsonb_build_array(jsonb_build_object('departs_at', '2027-01-05 10:00+02',
   'arrives_at', '2027-01-05 15:00+02', 'number', '1', 'fast', false)), '2027-01-01 00:00+02');
  assert false, 'вівторок не має записатися';
 exception when check_violation then null; end;

 assert private.load_fares('[{"a":"Тест Б","b":"Тест А","fast":false,"price":265,"checked":"2026-12-24"},
   {"a":"Тест А","b":"Тест Б","fast":true,"price":500,"checked":"2026-12-24"}]') = 2;
 assert (select city_a || city_b || price::text || checked_on::text from private.train_fares where not fast)
  = 'Тест АТест Б2652026-12-24', 'пара впорядкована';
 assert private.load_fares('[{"a":"Тест А","b":"Тест В","fast":false,"price":100,"checked":"2026-12-24"}]') = 1;
 assert (select count(*) from private.train_fares) = 1, 'весь список замінено';

 assert not exists (select 1 from unnest(array['anon', 'authenticated']) r,
   unnest(array['private.train_routes', 'private.train_runs', 'private.train_fares']) t
   where has_table_privilege(r, t, 'select,insert,update,delete')), 'таблиці закриті';
 assert not exists (select 1 from unnest(array['anon', 'authenticated']) r,
   unnest(array['private.load_route(text,text,jsonb,timestamptz,boolean,integer)', 'private.load_fares(jsonb)']) f
   where has_function_privilege(r, f, 'execute')), 'функції закриті';
end $$;

select 'PASS: timetable' as result;
rollback;
