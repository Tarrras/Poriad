-- «Записались не через «Поряд»» (docs/code/how-it-works.md, розділ 2). Організатор веде запис і в директі, коментарях
-- чи телефоном. Ці місця він ставить числом у кабінеті, і число займає місця так само, як підтверджені учасники:
-- лічильник «N з M», «місць нема», черга й просування з неї рахують одне й те саме `private.seats_taken`.

alter table public.events add column offline_taken integer not null default 0
 constraint events_offline_taken_check check (offline_taken >= 0);

-- Зайнято: підтверджені учасники + записані поза «Поряд».
create function private.seats_taken(p_event_id uuid) returns integer language sql stable set search_path = '' as $$
 select (select count(*)::integer from public.event_members m where m.event_id = p_event_id and m.status = 'approved')
  + coalesce((select e.offline_taken from public.events e where e.id = p_event_id), 0);
$$;
revoke all on function private.seats_taken(uuid) from public, anon, authenticated;
grant execute on function private.seats_taken(uuid) to anon, authenticated;

-- ---- Точкові правки в нинішніх визначеннях: кожна заміна має знайти свій рядок.

create function pg_temp.rewrite(p_fn regprocedure, p_from text, p_to text) returns void language plpgsql as $$
declare v_def text := pg_get_functiondef(p_fn); v_new text := replace(v_def, p_from, p_to);
begin
 if v_new = v_def then raise exception 'offline_taken: % has no «%»', p_fn, p_from; end if;
 execute v_new;
end $$;

-- Запис, черга, рішення про заявку й просування черги.
select pg_temp.rewrite(f::regprocedure,
 '(select count(*) from public.event_members where event_id=p_event_id and status=''approved'')',
 'private.seats_taken(p_event_id)')
from unnest(array['private.join_event(uuid)', 'private.join_waitlist(uuid)', 'private.promote_waitlist(uuid)',
 'private.decide_member(uuid,uuid,boolean)']) f;
select pg_temp.rewrite('private.event_has_space(uuid)'::regprocedure,
 '(select count(*) from public.event_members m where m.event_id=e.id and m.status=''approved'')',
 'private.seats_taken(e.id)');

-- Місць не менше, ніж зайнято. Без запису (квитки, вільний вхід) рахувати нема чого.
select pg_temp.rewrite('private.update_event(uuid,text,text,text,text,text,double precision,double precision,timestamptz,timestamptz,text,integer,text,integer,integer,boolean,text,jsonb,integer,boolean,text,boolean,text,text,boolean,boolean)'::regprocedure,
 '(select count(*) from public.event_members where event_id=p_id and status=''approved'')',
 'private.seats_taken(p_id)');
select pg_temp.rewrite('private.update_event(uuid,text,text,text,text,text,double precision,double precision,timestamptz,timestamptz,text,integer,text,integer,integer,boolean,text,jsonb,integer,boolean,text,boolean,text,text,boolean,boolean)'::regprocedure,
 'capacity=case when v_room then p_capacity end,',
 'capacity=case when v_room then p_capacity end, offline_taken=case when v_room then offline_taken else 0 end,');

-- Лічильник: деталі (застосунки, сторінка /e/, кабінет), картки, індекс мапи, групи «Йдемо разом».
-- Саме число поза «Поряд» бачить лише організатор: кабінет показує його окремим рядком.
alter type public.event_result add attribute offline_taken integer;
select pg_temp.rewrite('private.event_rows(uuid[])'::regprocedure,
 E' e.address_hidden\n from public.events e',
 E' e.address_hidden,\n case when e.organizer_id=auth.uid() then e.offline_taken end\n from public.events e');
select pg_temp.rewrite(f::regprocedure,
 '(select count(*)::integer from public.event_members m where m.event_id=e.id and m.status=''approved'')',
 'private.seats_taken(e.id)')
from unnest(array['private.event_rows(uuid[])', 'private.event_cards(uuid[])', 'public.companions(uuid)']) f;
select pg_temp.rewrite('private.discover_index(double precision,double precision,double precision,double precision,text,timestamptz,timestamptz,text,boolean,integer,integer,boolean)'::regprocedure,
 '(select count(*)::integer from public.event_members mm where mm.event_id=p.id and mm.status=''approved'')',
 'private.seats_taken(p.id)');

-- Організатор ставить число. Менше — звільнене місце одразу йде першому в черзі.
create function private.set_offline_taken(p_event_id uuid, p_count integer) returns integer
language plpgsql security definer set search_path = '' as $$
declare v_event public.events;
begin
 if auth.uid() is null then raise exception 'AUTH_REQUIRED' using errcode='28000'; end if;
 select * into v_event from public.events where id=p_event_id for update;
 perform private.assert_organizer(v_event, auth.uid());
 if v_event.capacity is null or p_count is null or p_count < 0 then raise exception 'INVALID_COUNT' using errcode='22023'; end if;
 if p_count + (select count(*) from public.event_members where event_id=p_event_id and status='approved') > v_event.capacity then
  raise exception 'CAPACITY_BELOW_ATTENDANCE' using errcode='P0001'; end if;
 update public.events set offline_taken=p_count where id=p_event_id;
 perform private.promote_waitlist(p_event_id);
 return p_count;
end $$;
create function public.set_offline_taken(p_event_id uuid, p_count integer) returns integer
language sql set search_path = '' as $$ select private.set_offline_taken(p_event_id, p_count); $$;
revoke all on function private.set_offline_taken(uuid, integer) from public, anon, authenticated;
revoke all on function public.set_offline_taken(uuid, integer) from public, anon, authenticated;
grant execute on function private.set_offline_taken(uuid, integer) to authenticated;
grant execute on function public.set_offline_taken(uuid, integer) to authenticated;
