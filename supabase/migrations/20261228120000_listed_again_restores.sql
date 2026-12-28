-- Подія зі станом `unknown` («не знайшли в продажу») повертається, щойно обхід знову бачить її пропозицію.
--
-- Правило R4 це вміє (unknown + listed → scheduled, 'restored'), але стан перераховували лише адресна перевірка й
-- перенос пропозиції, а живу пропозицію адресно не перевіряють. 28.12 на prod так були приховані шість майбутніх подій,
-- що продавались: «Квартал червоних ліхтарів» (Харків) — місяць, від переносу з 18:00 на 19:00 28.11.
--
-- Тіло — з 20261021120000_event_offers; додано лише перерахунок. Збій у ньому не ламає дамп, як і в on_offer_moved.
create or replace function private.on_offer_changed() returns trigger
language plpgsql security definer set search_path='' as $$
begin
 if tg_op = 'DELETE' then perform private.sync_event(old.event_id); return old; end if;
 if tg_op = 'UPDATE' and new.status = 'live' and new.seen_at is distinct from old.seen_at
    and exists (select 1 from private.event_state s where s.event_id = new.event_id and s.state = 'unknown') then
  begin
   perform private.refresh_event_state(new.event_id);
  exception when others then
   raise warning 'event_state: повернення події % не записано: %', new.event_id, sqlerrm;
  end;
 end if;
 perform private.sync_event(new.event_id);
 if tg_op = 'UPDATE' and old.event_id <> new.event_id then perform private.sync_event(old.event_id); end if;
 return new;
end $$;
