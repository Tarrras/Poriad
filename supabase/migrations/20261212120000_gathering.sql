-- «Зберемо — проведемо» (docs/gathering.md, docs/code/how-it-works.md, розділ 2). Організатор ставить умову: подія
-- відбудеться, якщо до дедлайну запишеться мінімум людей. Рахуємо те саме `private.seats_taken`, що й лічильник місць.
-- Подія збирається в тій самій транзакції, що й запис, підтвердження заявки, черга, «Записались не через «Поряд»» чи
-- зміна мінімуму: це роблять тригери, а не кожна RPC окремо. Не зібралась до дедлайну — крон скасовує сам (прапорець
-- `gathering`). Рішення не відкочується, коли хтось відписався.

alter table public.events
 add column gather_min integer,
 add column gather_by timestamptz,
 add column gather_state text,
 add column gathered_at timestamptz,
 add constraint events_gather_check check (
  (gather_min is null) = (gather_by is null) and (gather_min is null) = (gather_state is null)
  and (gather_min is null or gather_min >= 2)
  and gather_state in ('gathering', 'gathered', 'unmet')
  and (gather_state is distinct from 'unmet' or status = 'cancelled')
  and (gathered_at is null) = (gather_state is distinct from 'gathered'));
create index events_gathering_idx on public.events (gather_by) where gather_state = 'gathering';

insert into private.flags (name) values ('gathering') on conflict (name) do nothing;

-- Де можна: запис через «Поряд», не «Шукаю компанію», мінімум 2…місткість, рішення не пізніше ніж за годину до початку.
-- «Не раніше ніж за 30 хвилин» — лише для нового дедлайну: правка інших полів біля дедлайну не має падати.
create function private.assert_gathering(p_min integer, p_by timestamptz, p_entry text, p_capacity integer,
 p_starts_at timestamptz, p_companion uuid, p_new_deadline boolean) returns void
language plpgsql stable set search_path = '' as $$
begin
 if p_min is null and p_by is null then return; end if;
 if p_min is null or p_by is null or p_entry is distinct from 'signup' or p_companion is not null or p_capacity is null
    or p_min < 2 or p_min > p_capacity or p_by > p_starts_at - interval '1 hour'
    or (p_new_deadline and p_by < now() + interval '30 minutes') then
  raise exception 'GATHER_INVALID' using errcode='22023';
 end if;
end $$;
revoke all on function private.assert_gathering(integer, timestamptz, text, integer, timestamptz, uuid, boolean) from public, anon, authenticated;

-- ---- Рішення

-- Зміна мінімуму чи місць поза «Поряд»: без списку колонок, бо `set_offline_taken` міняє лише offline_taken.
create function private.gather_check() returns trigger language plpgsql security definer set search_path = '' as $$
begin
 if (select count(*) from public.event_members m where m.event_id = new.id and m.status = 'approved') + new.offline_taken >= new.gather_min then
  new.gather_state := 'gathered'; new.gathered_at := now();
 end if;
 return new;
end $$;
create trigger events_gather before update on public.events
 for each row when (new.gather_state = 'gathering') execute function private.gather_check();

-- Запис, підтверджена заявка, місце з черги. Подію RPC вже тримають `for update`.
create function private.gather_on_member() returns trigger language plpgsql security definer set search_path = '' as $$
begin
 update public.events e set gather_state = 'gathered', gathered_at = now()
 where e.id = new.event_id and e.gather_state = 'gathering' and private.seats_taken(e.id) >= e.gather_min;
 return null;
end $$;
create trigger event_members_gather after insert or update of status on public.event_members
 for each row when (new.status = 'approved') execute function private.gather_on_member();

-- Пуш «зібралась» / «не набралось». forced — «Проводимо попри все»: організатор натиснув сам, йому не дзвонимо.
create function private.on_gather_decided() returns trigger language plpgsql security definer set search_path = '' as $$
begin
 perform private.notify_push(jsonb_build_object('type', 'gather', 'change', new.gather_state, 'event_id', new.id,
  'forced', new.gather_state = 'gathered' and private.seats_taken(new.id) < new.gather_min));
 return null;
end $$;
create trigger events_gather_push after update on public.events
 for each row when (new.gather_state in ('gathered', 'unmet') and old.gather_state is distinct from new.gather_state)
 execute function private.on_gather_decided();

revoke all on function private.gather_check(), private.gather_on_member(), private.on_gather_decided() from public, anon, authenticated;

-- «Проводимо попри все».
create function private.confirm_gathering(p_event_id uuid) returns void
language plpgsql security definer set search_path = '' as $$
declare v_event public.events;
begin
 if auth.uid() is null then raise exception 'AUTH_REQUIRED' using errcode='28000'; end if;
 select * into v_event from public.events where id=p_event_id for update;
 perform private.assert_organizer(v_event, auth.uid());
 if v_event.gather_state is null then raise exception 'GATHER_INVALID' using errcode='22023'; end if;
 if v_event.gather_state <> 'gathering' or v_event.status <> 'published' then raise exception 'GATHER_CLOSED' using errcode='P0001'; end if;
 update public.events set gather_state='gathered', gathered_at=now(), updated_at=now() where id=p_event_id;
end $$;
create function public.confirm_gathering(p_event_id uuid) returns void
language sql set search_path = '' as $$ select private.confirm_gathering(p_event_id); $$;
revoke all on function private.confirm_gathering(uuid) from public, anon, authenticated;
revoke all on function public.confirm_gathering(uuid) from public, anon, authenticated;
grant execute on function private.confirm_gathering(uuid) to authenticated;
grant execute on function public.confirm_gathering(uuid) to authenticated;

-- ---- Крон: дедлайн минув — скасувати; за 12 годин до нього — одне нагадування.

create table private.gather_reminders (
 event_id uuid primary key references public.events(id) on delete cascade,
 sent_at timestamptz not null default now()
);
revoke all on private.gather_reminders from public, anon, authenticated;

create function private.resolve_gatherings(p_now timestamptz default now()) returns integer
language plpgsql security definer set search_path = '' as $$
declare v_id uuid; n integer;
begin
 if not private.flag('gathering') then return 0; end if;
 -- Пуш «не набралось» шле events_gather_push; звичайний «Подію скасовано» on_event_changed пропускає.
 with c as (update public.events set status='cancelled', gather_state='unmet', updated_at=now()
  where gather_state='gathering' and status='published' and gather_by <= p_now returning 1)
 select count(*) into n from c;
 -- Не вночі за часом події. Подію, створену вже в цьому вікні, не смикаємо.
 for v_id in insert into private.gather_reminders (event_id)
  select e.id from public.events e
  where e.gather_state='gathering' and e.status='published' and e.gather_by > p_now and e.gather_by <= p_now + interval '12 hours'
   and e.created_at <= e.gather_by - interval '12 hours' and not private.quiet_hours(p_now, e.time_zone)
  on conflict do nothing returning event_id
 loop
  perform private.notify_push(jsonb_build_object('type', 'gather', 'change', 'gather_short', 'event_id', v_id));
  n := n + 1;
 end loop;
 return n;
end $$;
revoke all on function private.resolve_gatherings(timestamptz) from public, anon, authenticated;

do $$ begin
 if exists (select 1 from pg_extension where extname = 'pg_cron') then
  execute $cron$select cron.schedule('resolve-gatherings', '*/10 * * * *', 'select private.resolve_gatherings()')$cron$;
 end if;
end $$;

-- ---- Точкові правки в нинішніх визначеннях: кожна заміна має знайти свій рядок.

create function pg_temp.rewrite(p_fn regprocedure, p_pairs text[]) returns void language plpgsql as $$
declare v_def text := pg_get_functiondef(p_fn); v_new text; i integer;
begin
 for i in 1 .. array_length(p_pairs, 1) by 2 loop
  v_new := replace(v_def, p_pairs[i], p_pairs[i + 1]);
  if v_new = v_def then raise exception 'gathering: % has no «%»', p_fn, p_pairs[i]; end if;
  v_def := v_new;
 end loop;
 execute v_def;
end $$;

-- Скасування за дедлайном має свій пуш.
select pg_temp.rewrite('private.on_event_changed()'::regprocedure, array[
 'new.status = ''cancelled'' and new.ends_at > now() then',
 'new.status = ''cancelled'' and new.ends_at > now() and new.gather_state is distinct from ''unmet'' then']);

-- Деталі, «Мої події», мапа й пошук (event_result) і картки. «Скільки вже» — наявний attendee_count.
alter type public.event_result add attribute gather_min integer, add attribute gather_by timestamptz, add attribute gather_state text;
select pg_temp.rewrite('private.event_rows(uuid[])'::regprocedure, array[
 E'then e.offline_taken end\n from public.events e',
 E'then e.offline_taken end,\n e.gather_min, e.gather_by, e.gather_state\n from public.events e']);
select pg_temp.rewrite('private.event_cards(uuid[])'::regprocedure, array[
 '''capacity'', e.capacity,',
 '''capacity'', e.capacity, ''gather_min'', e.gather_min, ''gather_by'', e.gather_by, ''gather_state'', e.gather_state,']);

-- create_event: нові параметри останні, з default null — застосунки 1.5.x працюють як раніше. Обидва null — без порога.
select pg_temp.rewrite('private.create_event(uuid,text,text,text,text,text,double precision,double precision,timestamptz,timestamptz,text,integer,text,integer,integer,boolean,text,jsonb,text,integer,boolean,text,boolean,text,text,uuid,boolean,boolean)'::regprocedure, array[
 E'p_address_hidden boolean DEFAULT false)\n RETURNS uuid',
 E'p_address_hidden boolean DEFAULT false, p_gather_min integer DEFAULT NULL::integer, p_gather_by timestamp with time zone DEFAULT NULL::timestamp with time zone)\n RETURNS uuid',
 E' v_room := v_entry = ''signup'';\n',
 E' v_room := v_entry = ''signup'';\n perform private.assert_gathering(p_gather_min, p_gather_by, v_entry, case when v_room then p_capacity end, p_starts_at, null, true);\n',
 E'series_id,link_only,address_hidden)\n values(',
 E'series_id,link_only,address_hidden,gather_min,gather_by,gather_state)\n values(',
 'coalesce(p_link_only,false), v_room and coalesce(p_address_hidden,false));',
 'coalesce(p_link_only,false), v_room and coalesce(p_address_hidden,false), p_gather_min, p_gather_by, case when p_gather_min is not null then ''gathering'' end);']);
select pg_temp.rewrite('public.create_event(uuid,text,text,text,text,text,double precision,double precision,timestamptz,timestamptz,text,integer,text,integer,integer,boolean,text,jsonb,text,integer,boolean,text,boolean,text,text,uuid,boolean,boolean)'::regprocedure, array[
 E'p_address_hidden boolean DEFAULT false)\n RETURNS uuid',
 E'p_address_hidden boolean DEFAULT false, p_gather_min integer DEFAULT NULL::integer, p_gather_by timestamp with time zone DEFAULT NULL::timestamp with time zone)\n RETURNS uuid',
 'p_link_only,p_address_hidden);',
 'p_link_only,p_address_hidden,p_gather_min,p_gather_by);']);
drop function public.create_event(uuid,text,text,text,text,text,double precision,double precision,timestamptz,timestamptz,text,integer,text,integer,integer,boolean,text,jsonb,text,integer,boolean,text,boolean,text,text,uuid,boolean,boolean);
drop function private.create_event(uuid,text,text,text,text,text,double precision,double precision,timestamptz,timestamptz,text,integer,text,integer,integer,boolean,text,jsonb,text,integer,boolean,text,boolean,text,text,uuid,boolean,boolean);

-- update_event: null — поріг не чіпати (застосунки 1.5.x його не шлють), p_gather_min = 0 — прибрати, поки збирається.
-- Після рішення інше значення — GATHER_CLOSED, те саме проходить: сайт шле весь редактор.
select pg_temp.rewrite('private.update_event(uuid,text,text,text,text,text,double precision,double precision,timestamptz,timestamptz,text,integer,text,integer,integer,boolean,text,jsonb,integer,boolean,text,boolean,text,text,boolean,boolean)'::regprocedure, array[
 E'p_address_hidden boolean DEFAULT NULL::boolean)\n RETURNS uuid',
 E'p_address_hidden boolean DEFAULT NULL::boolean, p_gather_min integer DEFAULT NULL::integer, p_gather_by timestamp with time zone DEFAULT NULL::timestamp with time zone)\n RETURNS uuid',
 E' v_link boolean;\nbegin',
 E' v_link boolean; v_gmin integer; v_gby timestamptz;\nbegin',
 E'raise exception ''START_MUST_BE_FUTURE'' using errcode=''22023''; end if;\n',
 E'raise exception ''START_MUST_BE_FUTURE'' using errcode=''22023''; end if;\n'
 || E' v_gmin := case when p_gather_min = 0 then null else coalesce(p_gather_min, v_existing.gather_min) end;\n'
 || E' v_gby := case when p_gather_min = 0 then null else coalesce(p_gather_by, v_existing.gather_by) end;\n'
 || E' if v_existing.gather_state in (''gathered'',''unmet'') then\n'
 || E'  if (v_gmin, v_gby) is distinct from (v_existing.gather_min, v_existing.gather_by) then raise exception ''GATHER_CLOSED'' using errcode=''P0001''; end if;\n'
 || E' else\n'
 || E'  perform private.assert_gathering(v_gmin, v_gby, v_entry, case when v_room then p_capacity end, p_starts_at, v_existing.companion_of, v_gby is distinct from v_existing.gather_by);\n'
 || E' end if;\n',
 E' link_only=v_link,\n',
 E' link_only=v_link,\n gather_min=v_gmin, gather_by=v_gby, gather_state=case when gather_state in (''gathered'',''unmet'') then gather_state when v_gmin is not null then ''gathering'' end,\n']);
select pg_temp.rewrite('public.update_event(uuid,text,text,text,text,text,double precision,double precision,timestamptz,timestamptz,text,integer,text,integer,integer,boolean,text,jsonb,integer,boolean,text,boolean,text,text,boolean,boolean)'::regprocedure, array[
 E'p_address_hidden boolean DEFAULT NULL::boolean)\n RETURNS uuid',
 E'p_address_hidden boolean DEFAULT NULL::boolean, p_gather_min integer DEFAULT NULL::integer, p_gather_by timestamp with time zone DEFAULT NULL::timestamp with time zone)\n RETURNS uuid',
 'p_link_only,p_address_hidden);',
 'p_link_only,p_address_hidden,p_gather_min,p_gather_by);']);
drop function public.update_event(uuid,text,text,text,text,text,double precision,double precision,timestamptz,timestamptz,text,integer,text,integer,integer,boolean,text,jsonb,integer,boolean,text,boolean,text,text,boolean,boolean);
drop function private.update_event(uuid,text,text,text,text,text,double precision,double precision,timestamptz,timestamptz,text,integer,text,integer,integer,boolean,text,jsonb,integer,boolean,text,boolean,text,text,boolean,boolean);

revoke all on function
 private.create_event(uuid,text,text,text,text,text,double precision,double precision,timestamptz,timestamptz,text,integer,text,integer,integer,boolean,text,jsonb,text,integer,boolean,text,boolean,text,text,uuid,boolean,boolean,integer,timestamptz),
 public.create_event(uuid,text,text,text,text,text,double precision,double precision,timestamptz,timestamptz,text,integer,text,integer,integer,boolean,text,jsonb,text,integer,boolean,text,boolean,text,text,uuid,boolean,boolean,integer,timestamptz),
 private.update_event(uuid,text,text,text,text,text,double precision,double precision,timestamptz,timestamptz,text,integer,text,integer,integer,boolean,text,jsonb,integer,boolean,text,boolean,text,text,boolean,boolean,integer,timestamptz),
 public.update_event(uuid,text,text,text,text,text,double precision,double precision,timestamptz,timestamptz,text,integer,text,integer,integer,boolean,text,jsonb,integer,boolean,text,boolean,text,text,boolean,boolean,integer,timestamptz)
 from public, anon, authenticated;
grant execute on function
 private.create_event(uuid,text,text,text,text,text,double precision,double precision,timestamptz,timestamptz,text,integer,text,integer,integer,boolean,text,jsonb,text,integer,boolean,text,boolean,text,text,uuid,boolean,boolean,integer,timestamptz),
 public.create_event(uuid,text,text,text,text,text,double precision,double precision,timestamptz,timestamptz,text,integer,text,integer,integer,boolean,text,jsonb,text,integer,boolean,text,boolean,text,text,uuid,boolean,boolean,integer,timestamptz),
 private.update_event(uuid,text,text,text,text,text,double precision,double precision,timestamptz,timestamptz,text,integer,text,integer,integer,boolean,text,jsonb,integer,boolean,text,boolean,text,text,boolean,boolean,integer,timestamptz),
 public.update_event(uuid,text,text,text,text,text,double precision,double precision,timestamptz,timestamptz,text,integer,text,integer,integer,boolean,text,jsonb,integer,boolean,text,boolean,text,text,boolean,boolean,integer,timestamptz)
 to authenticated;
