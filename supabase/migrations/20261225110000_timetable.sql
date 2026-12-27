-- «Куди завгодно»: прямі потяги між містами поїздок і ціни «від». Пише лише `tools/timetable`
-- (tools/timetable/README.md), клієнти таблиць не бачать. Повторний запуск безпечний.

create table if not exists private.train_routes (
 from_city text not null,
 to_city text not null,
 loaded_at timestamptz not null,
 runs integer not null,
 primary key (from_city, to_city)
);
-- Рядки, яких останній обхід не розібрав. Поки вони є, «потяга нема в базі» не означає «потяга нема» (public.check_trips).
alter table private.train_routes add column if not exists skipped integer not null default 0;

create table if not exists private.train_runs (
 from_city text not null,
 to_city text not null,
 departs_at timestamptz not null,
 arrives_at timestamptz not null,
 number text not null,
 fast boolean not null,
 primary key (from_city, to_city, departs_at, arrives_at),
 check (arrives_at > departs_at),
 -- Лише виїзди пʼятниця–понеділок за Києвом: поїздки на вихідні.
 check (extract(isodow from departs_at at time zone 'Europe/Kyiv') in (5, 6, 7, 1))
);

create table if not exists private.train_fares (
 city_a text not null,
 city_b text not null,
 fast boolean not null,
 price integer not null check (price > 0),
 checked_on date not null,
 primary key (city_a, city_b, fast),
 check (city_a < city_b)
);
revoke all on private.train_routes, private.train_runs, private.train_fares from public, anon, authenticated;

-- Замінює рейси пари. 'kept': майбутніх рейсів було хоча б 8, а нових менш як половина — схоже на поламану сторінку,
-- тож старий розклад і його `loaded_at` лишаються, доки не протухнуть.
drop function if exists private.load_route(text, text, jsonb, timestamptz, boolean);
create or replace function private.load_route(p_from text, p_to text, p_runs jsonb, p_at timestamptz,
 p_force boolean default false, p_skipped integer default 0) returns text language plpgsql set search_path='' as $$
declare
 v_old integer;
 v_new integer;
begin
 select count(*) into v_old from private.train_runs where from_city = p_from and to_city = p_to and departs_at > p_at;
 select count(*) into v_new from jsonb_to_recordset(p_runs) x(departs_at timestamptz) where x.departs_at > p_at;
 if not p_force and v_old >= 8 and v_new * 2 < v_old then
  return 'kept';
 end if;
 delete from private.train_runs where from_city = p_from and to_city = p_to;
 insert into private.train_runs (from_city, to_city, departs_at, arrives_at, number, fast)
 select p_from, p_to, x.departs_at, x.arrives_at, x.number, x.fast
 from jsonb_to_recordset(p_runs) x(departs_at timestamptz, arrives_at timestamptz, number text, fast boolean);
 insert into private.train_routes (from_city, to_city, loaded_at, runs, skipped)
 values (p_from, p_to, p_at, jsonb_array_length(p_runs), p_skipped)
 on conflict (from_city, to_city) do update set loaded_at = excluded.loaded_at, runs = excluded.runs, skipped = excluded.skipped;
 return 'loaded';
end $$;

-- Замінює весь список цін. Пару впорядковує база, тож порядок міст у файлі не важить.
create or replace function private.load_fares(p_fares jsonb) returns integer language plpgsql set search_path='' as $$
declare
 v_count integer;
begin
 delete from private.train_fares where true;
 insert into private.train_fares (city_a, city_b, fast, price, checked_on)
 select least(x.a, x.b), greatest(x.a, x.b), x.fast, x.price, x.checked
 from jsonb_to_recordset(p_fares) x(a text, b text, fast boolean, price integer, checked date);
 get diagnostics v_count = row_count;
 return v_count;
end $$;
revoke all on function private.load_route(text, text, jsonb, timestamptz, boolean, integer), private.load_fares(jsonb)
 from public, anon, authenticated;
