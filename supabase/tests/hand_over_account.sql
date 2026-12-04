-- Запускати адміністратором бази. Усе відкочується. Заготовка переходить на пошту організатора (hand_over_account).
begin;

select set_config('test.alias', gen_random_uuid()::text, true), set_config('test.other', gen_random_uuid()::text, true),
  set_config('test.session', gen_random_uuid()::text, true);
insert into auth.users(id, email, encrypted_password, raw_user_meta_data, raw_app_meta_data) values
  (current_setting('test.alias')::uuid, 'poruch-alias-' || current_setting('test.alias') || '@example.invalid', 'hash',
   jsonb_build_object('display_name', 'Квіз Тест', 'birth_date', '1990-01-01'), '{"provider": "email", "providers": ["email", "google"]}'),
  (current_setting('test.other')::uuid, 'poruch-taken-' || current_setting('test.other') || '@example.invalid', 'hash',
   jsonb_build_object('display_name', 'Інша', 'birth_date', '1990-01-01'), '{}');
insert into auth.identities(provider_id, user_id, identity_data, provider) values
  (current_setting('test.alias'), current_setting('test.alias')::uuid,
   jsonb_build_object('sub', current_setting('test.alias'), 'email', 'poruch-alias-' || current_setting('test.alias') || '@example.invalid'), 'email'),
  ('google-' || current_setting('test.alias'), current_setting('test.alias')::uuid, '{"email": "owner@example.invalid"}', 'google');
insert into auth.sessions(id, user_id) values (current_setting('test.session')::uuid, current_setting('test.alias')::uuid);
insert into auth.refresh_tokens(token, user_id, session_id, revoked)
values ('poruch-test-' || current_setting('test.alias'), current_setting('test.alias'), current_setting('test.session')::uuid, false);
insert into public.push_tokens(token, user_id, platform) values ('poruch-test-' || current_setting('test.alias'), current_setting('test.alias')::uuid, 'ios');
insert into public.events(id, organizer_id, title, description, category, city, address, latitude, longitude, starts_at, ends_at,
  time_zone, capacity)
values (gen_random_uuid(), current_setting('test.alias')::uuid, 'Квіз у четвер', 'Опис квізу для перевірки', 'games', 'Одеса', 'Вулиця, 1',
  46.48, 30.73, now() + interval '2 days', now() + interval '2 days 3 hours', 'Europe/Kyiv', 30);

do $$
declare
  alias uuid := current_setting('test.alias')::uuid;
  mail text := 'Org-' || current_setting('test.alias') || '@Example.invalid ';
  result jsonb;
begin
  begin
    perform private.hand_over_account(alias, 'not an email');
    assert false, 'INVALID_EMAIL';
  exception when sqlstate '22023' then null;
  end;
  begin
    perform private.hand_over_account(alias, 'poruch-taken-' || current_setting('test.other') || '@example.invalid');
    assert false, 'EMAIL_TAKEN';
  exception when sqlstate 'P0001' then assert sqlerrm = 'EMAIL_TAKEN', sqlerrm;
  end;

  result := private.hand_over_account(alias, mail);
  assert result = '{"events": 1, "upcoming": 1, "members": 0}'::jsonb, result::text;
  assert (select email from auth.users where id = alias) = lower(btrim(mail)), 'нова пошта, малими';
  assert (select encrypted_password from auth.users where id = alias) = '', 'пароль заготовки не діє';
  assert (select raw_app_meta_data->'providers' from auth.users where id = alias) = '["email"]'::jsonb, 'лише пошта';
  assert not exists (select 1 from auth.identities where user_id = alias and provider = 'google'), 'Google заготовки не діє';
  assert (select identity_data->>'email' from auth.identities where user_id = alias and provider = 'email') = lower(btrim(mail)), 'вхід кодом на нову пошту';
  assert not exists (select 1 from auth.sessions where user_id = alias), 'сесій нема';
  assert not exists (select 1 from auth.refresh_tokens where user_id = alias::text), 'токенів оновлення нема';
  assert not exists (select 1 from public.push_tokens where user_id = alias), 'пуші не на наш телефон';
  assert (select birth_date from public.account_facts where user_id = alias) is null, 'свою дату організатор назве сам';
  assert (select display_name from public.profiles where id = alias) = 'Квіз Тест', 'профіль лишився';
  assert (select organizer_id from public.events where title = 'Квіз у четвер' and organizer_id = alias) = alias, 'подія лишилась його';
end $$;

-- Заготовка без пошти як способу входу (лише Google): пошту додаємо.
select set_config('test.google', gen_random_uuid()::text, true);
insert into auth.users(id, email, raw_user_meta_data) values (current_setting('test.google')::uuid,
  'poruch-g-' || current_setting('test.google') || '@example.invalid', jsonb_build_object('display_name', 'Г', 'birth_date', '1990-01-01'));
insert into auth.identities(provider_id, user_id, identity_data, provider)
values ('google-' || current_setting('test.google'), current_setting('test.google')::uuid, '{}', 'google');
select private.hand_over_account(current_setting('test.google')::uuid, 'poruch-g2-' || current_setting('test.google') || '@example.invalid');
do $$ begin
  assert (select count(*) from auth.identities where user_id = current_setting('test.google')::uuid and provider = 'email') = 1, 'email identity додано';
  assert (select count(*) from auth.identities where user_id = current_setting('test.google')::uuid) = 1, 'лише email';
end $$;

rollback;
