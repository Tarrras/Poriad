-- Межі гостьових пристроїв. 60 нових за годину з однієї адреси (захист M1, docs/security-audit-2026-10-22.md) — це один NAT
-- мобільного оператора в день запуску: решта лишалась без дайджесту із сервера. Стеля в 100 000 рядків спиняла б запис на
-- самому порозі, а повний підрахунок таблиці йшов на кожен новий пристрій. Тепер 300 за годину з адреси й мільйон усього за
-- оцінкою планувальника: забити реєстр з однієї адреси — понад чотири місяці, довше за чистку в 120 днів.
create function private.device_ceiling() returns integer language sql immutable set search_path='' as $$ select 1000000 $$;
-- ponytail: `reltuples` оновлює autovacuum (кожні ~10 % росту), точний підрахунок коштував би процесора на кожному новому.
create function private.rows_about(p_table regclass) returns bigint language sql stable set search_path='' as $$
 select greatest(c.reltuples, 0)::bigint from pg_catalog.pg_class c where c.oid = p_table;
$$;
revoke all on function private.device_ceiling(), private.rows_about(regclass) from public, anon, authenticated;

-- Латка, а не повне тіло: на dev `touch_device` уже з гілки з поїздками, і її версію тут не затираємо.
do $$
declare v record; v_old text; v_new text;
begin
 for v in select * from (values
   ('touch_device', '(select count(*) from private.device_ips where ip = v_ip) >= 60', '(select count(*) from private.device_ips where ip = v_ip) >= 300'),
   ('touch_device', '(select count(*) from private.devices) >= 100000', $n$private.rows_about('private.devices') >= private.device_ceiling()$n$),
   ('radar_device', '(select count(*) from private.radar_devices) >= 100000', $n$private.rows_about('private.radar_devices') >= private.device_ceiling()$n$)) x(name, was, now_)
 loop
  v_old := pg_get_functiondef((select p.oid from pg_proc p where p.pronamespace = 'private'::regnamespace and p.proname = v.name));
  v_new := replace(v_old, v.was, v.now_);
  if v_new = v_old then raise exception '%: не знайдено «%»', v.name, v.was; end if;
  execute v_new;
 end loop;
end $$;
