-- «Замовити» (docs/orders.md): сторінка організатора poriad.app/o/{slug}, пропозиції для приватних подій і запити гостей
-- листом організатору. Грошей через «Поряд» нема. Таблиці закриті, клієнти ходять лише через RPC нижче.
-- Сторінку видно, лише поки організатор сам її ввімкнув (slug), акаунт активний і ви не заблоковані одне одним — як у
-- private.profile_card.

alter table public.profiles add column slug text unique check (slug ~ '^[a-z0-9][a-z0-9-]{1,30}[a-z0-9]$');

create table public.services (
 id uuid primary key default gen_random_uuid(),
 organizer_id uuid not null references public.profiles(id) on delete cascade,
 title text not null check (char_length(title) between 3 and 80),
 description text check (char_length(description) between 1 and 600),
 people_min integer check (people_min between 1 and 1000),
 people_max integer check (people_max between 1 and 1000),
 price_from integer check (price_from between 0 and 1000000),
 position smallint not null default 0 check (position >= 0),
 created_at timestamptz not null default now(),
 updated_at timestamptz not null default now(),
 check (people_min <= people_max)
);
create index services_organizer on public.services(organizer_id);
alter table public.services enable row level security;
revoke all on public.services from anon, authenticated;

create table public.service_requests (
 id uuid primary key default gen_random_uuid(),
 organizer_id uuid not null references public.profiles(id) on delete cascade,
 requester_id uuid not null references public.profiles(id) on delete cascade,
 service_id uuid references public.services(id) on delete set null,
 service_title text,
 wish_date date,
 people integer check (people between 1 and 1000),
 message text not null check (char_length(message) between 1 and 1000),
 phone text check (char_length(phone) <= 32 and phone ~ '^[-+0-9 ()]*[0-9][-+0-9 ()]*$'),
 status text not null default 'new' check (status in ('new','archived')),
 created_at timestamptz not null default now(),
 check (organizer_id <> requester_id)
);
create index service_requests_organizer on public.service_requests(organizer_id, created_at desc);
create index service_requests_requester on public.service_requests(requester_id, created_at desc);
create index service_requests_service on public.service_requests(service_id);
alter table public.service_requests enable row level security;
revoke all on public.service_requests from anon, authenticated;

-- ---- Читання

create function private.service_json(s public.services) returns jsonb language sql immutable set search_path='' as $$
 select jsonb_build_object('id',s.id,'title',s.title,'description',s.description,'people_min',s.people_min,
  'people_max',s.people_max,'price_from',s.price_from,'position',s.position);
$$;

create function private.services_of(p_user uuid) returns jsonb language sql stable security definer set search_path='' as $$
 select coalesce(jsonb_agg(private.service_json(s) order by s.position, s.created_at), '[]'::jsonb)
 from public.services s where s.organizer_id = p_user;
$$;

create function private.organizer_page(p_slug text) returns jsonb language sql stable security definer set search_path='' as $$
 select jsonb_build_object('id',p.id,'slug',p.slug,'name',p.display_name,'avatar_url',p.avatar_url,'bio',p.bio,
  'services',private.services_of(p.id))
 from public.profiles p
 where p.slug = lower(btrim(p_slug)) and private.account_active(p.id) and not private.blocked_between(auth.uid(), p.id);
$$;

-- Адреса для посилання з /e/; null — сторінки нема (або її не видно цьому глядачеві).
create function private.organizer_slug(p_organizer uuid) returns text language sql stable security definer set search_path='' as $$
 select p.slug from public.profiles p
 where p.id = p_organizer and private.account_active(p.id) and not private.blocked_between(auth.uid(), p.id);
$$;

create function private.organizer_events(p_organizer uuid) returns setof public.event_result
language sql stable security definer set search_path='' as $$
 select r.* from private.event_rows(array(
   select e.id from public.events e
   where e.organizer_id = p_organizer and private.organizer_slug(p_organizer) is not null and private.indexable(e)
   order by e.starts_at, e.id limit 30)) r
 order by r.starts_at, r.id;
$$;

-- Кабінет: адреса, пропозиції й запити за 180 днів (нові вгорі). Пошта гостя — з auth.users, у таблиці її нема.
create function private.my_page() returns jsonb language plpgsql stable security definer set search_path='' as $$
declare v_user uuid := auth.uid();
begin
 if v_user is null then raise exception 'AUTH_REQUIRED' using errcode='28000'; end if;
 return jsonb_build_object(
  'slug', (select p.slug from public.profiles p where p.id = v_user),
  'services', private.services_of(v_user),
  'requests', coalesce((select jsonb_agg(jsonb_build_object('id',r.id,'requester_name',p.display_name,'requester_email',u.email,
     'phone',r.phone,'wish_date',r.wish_date,'people',r.people,'message',r.message,'service_title',r.service_title,
     'status',r.status,'created_at',r.created_at) order by r.status = 'new' desc, r.created_at desc)
   from public.service_requests r
   join public.profiles p on p.id = r.requester_id
   join auth.users u on u.id = r.requester_id
   where r.organizer_id = v_user and r.created_at > now() - interval '180 days'), '[]'::jsonb));
end $$;

-- ---- Запис. private.claimer(): вхід, активний акаунт і замок на людину — ліміти нижче рахуються без гонок.

-- Порожній рядок чи null вимикає сторінку.
create function private.set_my_page(p_slug text) returns jsonb language plpgsql security definer set search_path='' as $$
declare v_user uuid := private.claimer(); v_slug text := nullif(lower(btrim(coalesce(p_slug,''))), '');
begin
 if v_slug !~ '^[a-z0-9][a-z0-9-]{1,30}[a-z0-9]$' then raise exception 'SLUG_INVALID' using errcode='22023'; end if;
 begin
  update public.profiles set slug = v_slug where id = v_user;
 exception when unique_violation then raise exception 'SLUG_TAKEN' using errcode='P0001';
 end;
 return jsonb_build_object('slug', v_slug);
end $$;

create function private.save_service(p_id uuid, p_title text, p_description text, p_people_min integer, p_people_max integer,
 p_price_from integer, p_position integer) returns jsonb language plpgsql security definer set search_path='' as $$
declare v_user uuid := private.claimer();
 v_title text := regexp_replace(btrim(coalesce(p_title,'')), '\s+', ' ', 'g');
 v_desc text := nullif(btrim(coalesce(p_description,'')), '');
 v_row public.services;
begin
 if char_length(v_title) not between 3 and 80 or char_length(v_desc) > 600
  or p_people_min not between 1 and 1000 or p_people_max not between 1 and 1000 or p_people_min > p_people_max
  or p_price_from not between 0 and 1000000 or p_position not between 0 and 32767 then
  raise exception 'SERVICE_INVALID' using errcode='22023'; end if;
 perform private.assert_clean_text(v_title);
 perform private.assert_clean_text(v_desc);
 if p_id is null then
  if (select count(*) from public.services s where s.organizer_id = v_user) >= 6 then
   raise exception 'SERVICES_LIMIT' using errcode='P0001'; end if;
  insert into public.services(organizer_id, title, description, people_min, people_max, price_from, position)
  values (v_user, v_title, v_desc, p_people_min, p_people_max, p_price_from,
   coalesce(p_position, (select least(coalesce(max(s.position) + 1, 0), 32767) from public.services s where s.organizer_id = v_user)))
  returning * into v_row;
 else
  update public.services s set title = v_title, description = v_desc, people_min = p_people_min, people_max = p_people_max,
   price_from = p_price_from, position = coalesce(p_position, s.position), updated_at = now()
  where s.id = p_id and s.organizer_id = v_user
  returning s.* into v_row;
  if v_row.id is null then raise exception 'NOT_FOUND' using errcode='P0001'; end if;
 end if;
 return private.service_json(v_row);
end $$;

-- Запити лишаються зі знімком назви (service_id → null).
create function private.delete_service(p_id uuid) returns void language plpgsql security definer set search_path='' as $$
declare v_user uuid := private.claimer();
begin
 delete from public.services s where s.id = p_id and s.organizer_id = v_user;
end $$;

-- Ліміти — на гостя: 3 запити за добу всім і 1 за добу одному організатору (замок claimer — на гостя).
-- Пошта — лише підтверджена: на неї організатор відповідатиме (Reply-To), чужа адреса тут — лист не тій людині.
create function private.request_service(p_slug text, p_service_id uuid, p_wish_date date, p_people integer, p_message text,
 p_phone text) returns jsonb language plpgsql security definer set search_path='' as $$
declare v_user uuid := private.claimer(); v_org uuid; v_title text; v_email text; v_id uuid;
 v_msg text := btrim(coalesce(p_message,'')); v_phone text := nullif(btrim(coalesce(p_phone,'')), '');
begin
 select p.id into v_org from public.profiles p
 where p.slug = lower(btrim(p_slug)) and private.account_active(p.id) and not private.blocked_between(v_user, p.id);
 if v_org is null then raise exception 'NOT_FOUND' using errcode='P0001'; end if;
 if p_service_id is not null then
  select s.title into v_title from public.services s where s.id = p_service_id and s.organizer_id = v_org;
  if v_title is null then raise exception 'NOT_FOUND' using errcode='P0001'; end if;
 end if;
 select u.email into v_email from auth.users u where u.id = v_user and u.email_confirmed_at is not null;
 if v_org = v_user or v_email is null or char_length(v_msg) not between 1 and 1000 or p_people not between 1 and 1000
  or p_wish_date < (now() at time zone 'Europe/Kyiv')::date
  or char_length(v_phone) > 32 or v_phone !~ '^[-+0-9 ()]*[0-9][-+0-9 ()]*$' then
  raise exception 'REQUEST_INVALID' using errcode='22023'; end if;
 perform private.assert_clean_text(v_msg);
 if exists(select 1 from public.service_requests r
           where r.requester_id = v_user and r.organizer_id = v_org and r.created_at > now() - interval '24 hours')
  or (select count(*) from public.service_requests r
      where r.requester_id = v_user and r.created_at > now() - interval '24 hours') >= 3 then
  raise exception 'REQUEST_LIMIT' using errcode='P0001'; end if;
 insert into public.service_requests(organizer_id, requester_id, service_id, service_title, wish_date, people, message, phone)
 values (v_org, v_user, p_service_id, v_title, p_wish_date, p_people, v_msg, v_phone)
 returning id into v_id;
 return jsonb_build_object('id', v_id, 'email', v_email);
end $$;

create function private.archive_service_request(p_id uuid, p_archived boolean) returns void
language plpgsql security definer set search_path='' as $$
declare v_user uuid := private.claimer();
begin
 update public.service_requests r set status = case when p_archived is false then 'new' else 'archived' end
 where r.id = p_id and r.organizer_id = v_user;
 if not found then raise exception 'NOT_FOUND' using errcode='P0001'; end if;
end $$;

-- Два листи (організатору й гостю) шле функція push.
create function private.on_service_request() returns trigger language plpgsql security definer set search_path='' as $$
begin
 perform private.notify_push(jsonb_build_object('type','service_request','request_id',new.id));
 return new;
end $$;
create trigger service_requests_notify after insert on public.service_requests
 for each row execute function private.on_service_request();

-- ---- Обгортки для PostgREST

create function public.set_my_page(p_slug text) returns jsonb language sql set search_path='' as $$ select private.set_my_page(p_slug); $$;
create function public.my_page() returns jsonb language sql stable set search_path='' as $$ select private.my_page(); $$;
create function public.save_service(p_id uuid, p_title text, p_description text, p_people_min integer, p_people_max integer,
 p_price_from integer, p_position integer) returns jsonb language sql set search_path='' as $$
 select private.save_service(p_id, p_title, p_description, p_people_min, p_people_max, p_price_from, p_position);
$$;
create function public.delete_service(p_id uuid) returns void language sql set search_path='' as $$ select private.delete_service(p_id); $$;
create function public.organizer_page(p_slug text) returns jsonb language sql stable set search_path='' as $$ select private.organizer_page(p_slug); $$;
create function public.organizer_events(p_organizer uuid) returns setof public.event_result language sql stable set search_path='' as $$
 select * from private.organizer_events(p_organizer);
$$;
create function public.organizer_slug(p_organizer uuid) returns text language sql stable set search_path='' as $$ select private.organizer_slug(p_organizer); $$;
create function public.request_service(p_slug text, p_service_id uuid, p_wish_date date, p_people integer, p_message text,
 p_phone text) returns jsonb language sql set search_path='' as $$
 select private.request_service(p_slug, p_service_id, p_wish_date, p_people, p_message, p_phone);
$$;
create function public.archive_service_request(p_id uuid, p_archived boolean) returns void language sql set search_path='' as $$
 select private.archive_service_request(p_id, p_archived);
$$;

revoke all on function private.service_json(public.services), private.services_of(uuid), private.organizer_page(text), private.organizer_slug(uuid),
 private.organizer_events(uuid), private.my_page(), private.set_my_page(text),
 private.save_service(uuid,text,text,integer,integer,integer,integer), private.delete_service(uuid),
 private.request_service(text,uuid,date,integer,text,text), private.archive_service_request(uuid,boolean),
 private.on_service_request(),
 public.set_my_page(text), public.my_page(), public.save_service(uuid,text,text,integer,integer,integer,integer),
 public.delete_service(uuid), public.organizer_page(text), public.organizer_events(uuid), public.organizer_slug(uuid),
 public.request_service(text,uuid,date,integer,text,text), public.archive_service_request(uuid,boolean)
 from public, anon, authenticated;
grant execute on function private.organizer_page(text), private.organizer_slug(uuid), private.organizer_events(uuid),
 public.organizer_page(text), public.organizer_slug(uuid), public.organizer_events(uuid) to anon, authenticated;
grant execute on function private.my_page(), private.set_my_page(text),
 private.save_service(uuid,text,text,integer,integer,integer,integer), private.delete_service(uuid),
 private.request_service(text,uuid,date,integer,text,text), private.archive_service_request(uuid,boolean),
 public.set_my_page(text), public.my_page(), public.save_service(uuid,text,text,integer,integer,integer,integer),
 public.delete_service(uuid), public.request_service(text,uuid,date,integer,text,text),
 public.archive_service_request(uuid,boolean) to authenticated;
