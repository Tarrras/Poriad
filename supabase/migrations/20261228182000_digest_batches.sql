-- Дайджест порціями. Один виклик рахував усіх на дзвонику разом (~4,6 мс на пристрій) і слав щонайбільше 5000: понад це решта
-- лишалась без пуша, а приблизно з 26 000 запит не вкладався у 120 с, і не отримував ніхто.
-- Тепер крон щохвилини бере наступні порції за абеткою токенів, доки не пройде всіх або не скінчиться година дзвоника.
-- `send_digests` лишається як є: він шле те, що віддав `digest_due`, а той бачить лише поточну порцію.

-- Латка, а не повне тіло: на dev обидві функції вже з гілки з поїздками, і її версію тут не затираємо.
do $$
declare v_old text := pg_get_functiondef((select p.oid from pg_proc p where p.pronamespace = 'private'::regnamespace and p.proname = 'digest_due'));
 v_new text := replace(v_old, 'and p_bell = any(d.bells)', $new$and p_bell = any(d.bells)
   -- Порція з `run_digests`; поза ним (перегляд, тести) межі порожні — рахуємо всіх.
   and d.token > coalesce(current_setting('digest.after', true), '')
   and (coalesce(current_setting('digest.upto', true), '') = '' or d.token <= current_setting('digest.upto', true))$new$);
begin
 if v_new = v_old then raise exception 'digest_due: умову дзвоника не знайдено'; end if;
 execute v_new;
end $$;

-- Докуди дійшов дзвоник дня; `finished` — пристрої скінчились.
create table private.digest_runs (
 day date not null, bell integer not null, upto text not null default '', finished boolean not null default false,
 primary key (day, bell)
);
revoke all on table private.digest_runs from public, anon, authenticated;

create function private.run_digests(p_now timestamptz default now(), p_batch integer default 1000, p_budget interval default '40 seconds')
returns integer language plpgsql security definer set search_path='' as $$
declare v_local timestamp := p_now at time zone 'Europe/Kyiv'; v_day integer := extract(isodow from v_local); v_bell integer;
 v_run private.digest_runs; v_upto text; v_sent integer := 0; v_started timestamptz := clock_timestamp();
begin
 v_bell := case extract(hour from v_local)::integer when 18 then v_day * 2 % 14 when 10 then v_day * 2 - 1 end; -- як у `send_digests`
 if v_bell is null then return 0; end if;
 delete from private.digest_runs where day < v_local::date - 30;
 insert into private.digest_runs(day, bell) values (v_local::date, v_bell) on conflict do nothing;
 select * into v_run from private.digest_runs where day = v_local::date and bell = v_bell for update;
 while not v_run.finished loop
  select max(b.token) into v_upto from (select d.token from private.devices d where v_bell = any(d.bells) and d.token > v_run.upto
   order by d.token limit least(greatest(p_batch, 1), 5000)) b; -- 5000 — `limit` у `send_digests`
  if v_upto is null then v_run.finished := true; exit; end if;
  perform set_config('digest.after', v_run.upto, true), set_config('digest.upto', v_upto, true);
  v_sent := v_sent + private.send_digests(p_now);
  v_run.upto := v_upto;
  exit when clock_timestamp() - v_started >= p_budget;
 end loop;
 perform set_config('digest.after', '', true), set_config('digest.upto', '', true);
 update private.digest_runs set upto = v_run.upto, finished = v_run.finished where day = v_run.day and bell = v_run.bell;
 return v_sent;
end $$;
revoke all on function private.run_digests(timestamptz,integer,interval) from public, anon, authenticated;

-- UTC: 10:14–10:59 і 18:14–18:59 за Києвом улітку й узимку. `send_winbacks` теж шле по 5000 і повторно нікому не пише, тож
-- у свою годину (п'ятниця, 17:12–17:57) проходить десять разів.
do $$ begin
 if exists (select 1 from pg_extension where extname = 'pg_cron') then
  execute $cron$select cron.schedule('send-digests', '14-59 7,8,15,16 * * *', 'select private.run_digests()')$cron$;
  execute $cron$select cron.schedule(jobname, '12-57/5 * * * 5', command) from cron.job where jobname = 'send-winbacks'$cron$;
 end if;
end $$;
