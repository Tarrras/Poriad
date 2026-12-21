-- «Мої події» шукають свої id за індексами (events_organizer_idx, event_members_user_idx, event_waitlist_user_idx,
-- saved_events_pkey), а не перебирають усі події з OR. Раніше кожен виклик проходив усю таблицю й рахував RLS
-- (private.has_event_access) для кожного рядка: на prod 21.12 — 14,8 тис. рядків, у середньому 1,3–2,3 с.
-- Набір подій той самий: організовані, будь-який рядок участі, черга, збережені; events лишається під RLS.

create or replace function public.my_events() returns setof public.event_result language plpgsql stable security invoker set search_path = '' as $$
declare
 -- Змінна, не auth.uid() в умовах: вираз із current_setting не можна ставити перед RLS, і Postgres знову перебирає
 -- усю таблицю; параметр іде в індекс.
 v_uid uuid := auth.uid();
begin
 if v_uid is null then raise exception 'AUTH_REQUIRED' using errcode='28000'; end if;
 return query select r.* from private.event_rows(array(select e.id from public.events e where e.id in (
  select o.id from public.events o where o.organizer_id=v_uid
  union all select m.event_id from public.event_members m where m.user_id=v_uid
  union all select w.event_id from public.event_waitlist w where w.user_id=v_uid
  union all select s.event_id from public.saved_events s where s.user_id=v_uid))) r order by r.starts_at,r.id;
end $$;
