-- Лист «Ви в списку» після запису з сайту (docs/organizer-events.md, «Сповіщення»): людина без застосунку закрила
-- вкладку й загубила посилання — у пошті лишається «Відкрити подію». Лише власний запис через веб-обгортку
-- (`poruch.via` = web і рядок самої людини, як у `mark_via`): підтягування з черги теж несе `via` = web, але про нього
-- вже є лист `promoted`. Чи слати лист (застосунку нема), вирішує функція `push`.

-- Тіло — з 20261110120000, додано: тип `web_join`.
create or replace function private.on_member_requested() returns trigger language plpgsql security definer set search_path='' as $$
begin
 if current_setting('poruch.company_match', true) = 'on' then return new; end if;
 perform private.notify_push(jsonb_build_object(
  'type', case when new.status='requested' then 'request' else 'joined' end,
  'event_id', new.event_id, 'user_id', new.user_id));
 if new.user_id = auth.uid() and current_setting('poruch.via', true) = 'web' then
  perform private.notify_push(jsonb_build_object('type', 'web_join', 'event_id', new.event_id, 'user_id', new.user_id));
 end if;
 return new;
end $$;
