-- Непрочитане в чатах питає кожен старт застосунку з акаунтом, і кожен виклик перебирав усі події.
-- Причина та сама, що в `my_events` (20261221120000): вираз auth.uid() Postgres не ставить перед RLS. Набір рядків той самий.
create or replace function public.my_chat_unread() returns setof public.chat_unread_result language plpgsql stable security invoker set search_path='' as $$
declare v_uid uuid := auth.uid(); -- змінна, не вираз в умовах: інакше індекс не береться
begin
 if v_uid is null then return; end if;
 return query
 with mine as (
  select e.id, e.title from public.events e
  where e.organizer_id=v_uid and e.status='published' and e.ends_at > now()-interval '7 days'
  union
  select e.id, e.title from public.event_members mm join public.events e on e.id=mm.event_id
  where mm.user_id=v_uid and mm.status='approved' and e.status='published' and e.ends_at > now()-interval '7 days'
 )
 select e.id,e.title,u.unread,l.id,l.author_name,l.body,l.created_at
 from mine e
 left join public.chat_reads r on r.event_id=e.id and r.user_id=v_uid
 cross join lateral (
  select count(*)::integer as unread from public.event_messages m
  where m.event_id=e.id and m.thread_user_id is null and m.author_id<>v_uid and m.created_at > coalesce(r.read_at,'-infinity'::timestamptz)
 ) u
 cross join lateral (
  select m.id,p.display_name as author_name,m.body,m.created_at
  from public.event_messages m join public.profiles p on p.id=m.author_id
  where m.event_id=e.id and m.thread_user_id is null and m.author_id<>v_uid
  order by m.created_at desc,m.id desc limit 1
 ) l
 where u.unread>0
 order by l.created_at desc;
end $$;
