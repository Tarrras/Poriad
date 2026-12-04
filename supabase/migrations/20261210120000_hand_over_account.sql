-- Акаунт-заготовка стає акаунтом організатора (docs/organizer-handover.md). Ми заводимо подію за організатора
-- звичайним кабінетом з окремого акаунта, а коли він хоче її собі, акаунт переходить на його пошту. Людина в базі та
-- сама, тож події, серії, учасники, розмови, фото й підписники лишаються як є. Кличе лише адміністратор бази.
create function private.hand_over_account(p_user uuid, p_email text) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare v_email text := lower(btrim(coalesce(p_email, '')));
begin
  if v_email !~ '^[^[:space:]@]+@[^[:space:]@]+\.[^[:space:]@]+$' then raise exception 'INVALID_EMAIL' using errcode = '22023'; end if;
  if not exists (select 1 from auth.users u where u.id = p_user) then raise exception 'USER_NOT_FOUND' using errcode = 'P0001'; end if;
  -- У організатора вже є акаунт: зливати два акаунти тут не беремось.
  if exists (select 1 from auth.users u where lower(u.email) = v_email and u.id <> p_user) then
    raise exception 'EMAIL_TAKEN' using errcode = 'P0001';
  end if;

  -- Пароль, Google і сесії заготовки більше не відкривають акаунт: організатор входить кодом зі своєї пошти.
  update auth.users set email = v_email, email_confirmed_at = coalesce(email_confirmed_at, now()), encrypted_password = '',
    email_change = '', email_change_token_new = '', email_change_token_current = '', recovery_token = '', confirmation_token = '',
    raw_app_meta_data = coalesce(raw_app_meta_data, '{}'::jsonb) || '{"provider": "email", "providers": ["email"]}'::jsonb,
    updated_at = now()
  where id = p_user;
  delete from auth.identities i where i.user_id = p_user and i.provider <> 'email';
  update auth.identities i set identity_data = i.identity_data || jsonb_build_object('email', v_email, 'email_verified', true), updated_at = now()
  where i.user_id = p_user and i.provider = 'email';
  if not found then
    insert into auth.identities (provider_id, user_id, identity_data, provider, created_at, updated_at)
    values (p_user::text, p_user, jsonb_build_object('sub', p_user::text, 'email', v_email, 'email_verified', true, 'phone_verified', false),
      'email', now(), now());
  end if;
  delete from auth.refresh_tokens r where r.user_id = p_user::text;
  delete from auth.sessions s where s.user_id = p_user;
  delete from auth.one_time_tokens t where t.user_id = p_user;
  -- Пуші заготовки йшли на наш телефон.
  delete from public.push_tokens t where t.user_id = p_user;
  -- Дату народження заготовки ставили ми; свою організатор назве, коли її спитають.
  update public.account_facts set birth_date = null, updated_at = now() where user_id = p_user;

  return jsonb_build_object(
    'events', (select count(*) from public.events e where e.organizer_id = p_user),
    'upcoming', (select count(*) from public.events e where e.organizer_id = p_user and e.starts_at > now() and e.status = 'published'),
    'members', (select count(*) from public.event_members m join public.events e on e.id = m.event_id
                where e.organizer_id = p_user and m.user_id <> p_user));
end $$;
revoke all on function private.hand_over_account(uuid, text) from public, anon, authenticated;
