-- «Сцени» (docs/scenes.md): заклад публікує вільні вечори, організатор подає заявку, заклад приймає. Гроші — поза «Поряд»:
-- умови лише для інформації. Таблиці закриті, усе через RPC.

create table public.venue_nights (
 id uuid primary key default gen_random_uuid(),
 place_id uuid not null references public.places(id) on delete cascade,
 day date not null,
 time_from time not null,
 time_to time check (time_to is distinct from time_from),
 capacity integer check (capacity between 1 and 2000),
 terms text not null check (terms in ('free','min_check','rent')),
 price integer check (price between 1 and 1000000),
 note text check (char_length(note) between 1 and 400),
 status text not null default 'open' check (status in ('open','taken')),
 created_at timestamptz not null default now(),
 check ((terms = 'free') = (price is null)),
 unique (place_id, day, time_from)
);
create index venue_nights_open on public.venue_nights(day) where status = 'open';
alter table public.venue_nights enable row level security;
revoke all on public.venue_nights from anon, authenticated;

create table public.night_requests (
 id uuid primary key default gen_random_uuid(),
 night_id uuid not null references public.venue_nights(id) on delete cascade,
 organizer_id uuid not null references public.profiles(id) on delete cascade,
 people integer check (people between 1 and 2000),
 message text not null check (char_length(message) between 1 and 1000),
 status text not null default 'new' check (status in ('new','accepted','declined')),
 created_at timestamptz not null default now(),
 decided_at timestamptz,
 unique (night_id, organizer_id)
);
create index night_requests_organizer on public.night_requests(organizer_id, created_at desc);
alter table public.night_requests enable row level security;
revoke all on public.night_requests from anon, authenticated;

-- ---- Читання

-- Вечір видно, поки акаунт власника активний і глядач з ним не заблокований.
create function private.night_shown(p_owner uuid) returns boolean language sql stable security definer set search_path='' as $$
 select p_owner is not null and private.account_active(p_owner) and not private.blocked_between(auth.uid(), p_owner);
$$;

create function private.night_json(n public.venue_nights) returns jsonb language sql immutable set search_path='' as $$
 select jsonb_build_object('id',n.id,'day',n.day,'time_from',to_char(n.time_from,'HH24:MI'),'time_to',to_char(n.time_to,'HH24:MI'),
  'capacity',n.capacity,'terms',n.terms,'price',n.price,'note',n.note,'status',n.status);
$$;

create function private.place_json(p public.places) returns jsonb language sql stable set search_path='' as $$
 select jsonb_build_object('id',p.id,'name',p.name,'slug',p.slug,'city',p.city,'address',p.address,'lat',p.latitude,'lon',p.longitude);
$$;

-- Що організатор уже провів у «Поряд»: минулі опубліковані події, записи на них (крім нього самого) і майбутні.
create function private.organizer_history(p_user uuid) returns jsonb language sql stable security definer set search_path='' as $$
 select jsonb_build_object(
  'events', count(*) filter (where e.starts_at < now()),
  'people', coalesce(sum((select count(*) from public.event_members m
    where m.event_id = e.id and m.status = 'approved' and m.user_id <> p_user)) filter (where e.starts_at < now()), 0),
  'upcoming', count(*) filter (where e.starts_at >= now()))
 from public.events e where e.organizer_id = p_user and e.source_id is null and e.status = 'published';
$$;

create function private.open_nights(p_city text, p_place uuid) returns jsonb language sql stable security definer set search_path='' as $$
 select coalesce(jsonb_agg(x.j order by x.day, x.time_from), '[]'::jsonb)
 from (select private.night_json(n) || jsonb_build_object('place', private.place_json(p)) as j, n.day, n.time_from
       from public.venue_nights n join public.places p on p.id = n.place_id
       where n.status = 'open' and n.day >= (now() at time zone 'Europe/Kyiv')::date
        and (p_city is null or p.city = p_city) and (p_place is null or p.id = p_place) and private.night_shown(p.owner_id)
       order by n.day, n.time_from limit 200) x;
$$;

-- Кабінет: свої заклади; свої вечори від 30 днів тому з заявками й історією організатора; свої заявки за 180 днів
-- (пошта власника закладу — лише прийнятим).
create function private.my_scenes() returns jsonb language plpgsql stable security definer set search_path='' as $$
declare v_user uuid := auth.uid();
begin
 if v_user is null then raise exception 'AUTH_REQUIRED' using errcode='28000'; end if;
 return jsonb_build_object(
  'places', coalesce((select jsonb_agg(private.place_json(p) order by p.name) from public.places p where p.owner_id = v_user), '[]'::jsonb),
  'nights', coalesce((select jsonb_agg(private.night_json(n) || jsonb_build_object('place_id', n.place_id,
     'requests', coalesce((select jsonb_agg(jsonb_build_object('id',r.id,'organizer_name',pr.display_name,'organizer_email',u.email,
        'people',r.people,'message',r.message,'status',r.status,'created_at',r.created_at,'history',private.organizer_history(r.organizer_id))
       order by r.status = 'accepted' desc, r.status = 'new' desc, r.created_at)
      from public.night_requests r join public.profiles pr on pr.id = r.organizer_id join auth.users u on u.id = r.organizer_id
      where r.night_id = n.id), '[]'::jsonb)) order by n.day, n.time_from)
   from public.venue_nights n join public.places p on p.id = n.place_id
   where p.owner_id = v_user and n.day >= (now() at time zone 'Europe/Kyiv')::date - 30), '[]'::jsonb),
  'sent', coalesce((select jsonb_agg(jsonb_build_object('id',r.id,'people',r.people,'message',r.message,'status',r.status,
     'created_at',r.created_at,'night',private.night_json(n),'place',private.place_json(p),
     'place_email',case when r.status = 'accepted' then u.email end) order by n.day desc, r.created_at desc)
   from public.night_requests r join public.venue_nights n on n.id = r.night_id join public.places p on p.id = n.place_id
   left join auth.users u on u.id = p.owner_id
   where r.organizer_id = v_user and r.created_at > now() - interval '180 days'), '[]'::jsonb));
end $$;

-- ---- Запис. private.claimer(): вхід, активний акаунт і замок на людину — ліміти нижче рахуються без гонок.

create function private.save_nights(p_place uuid, p_days date[], p_time_from time, p_time_to time, p_capacity integer,
 p_terms text, p_price integer, p_note text) returns jsonb language plpgsql security definer set search_path='' as $$
declare v_user uuid := private.claimer(); v_today date := (now() at time zone 'Europe/Kyiv')::date;
 v_note text := nullif(btrim(coalesce(p_note,'')), ''); v_days date[]; v_out jsonb;
begin
 if not exists(select 1 from public.places p where p.id = p_place and p.owner_id = v_user) then
  raise exception 'NOT_FOUND' using errcode='P0001'; end if;
 select array_agg(distinct d) into v_days from unnest(p_days) d where d is not null;
 if coalesce(cardinality(v_days), 0) not between 1 and 12 or exists(select 1 from unnest(v_days) d where d < v_today or d > v_today + 180)
  or p_time_from is null or p_time_to = p_time_from or p_capacity not between 1 and 2000
  or p_terms is null or p_terms not in ('free','min_check','rent')
  or (p_terms = 'free') <> (p_price is null) or p_price not between 1 and 1000000 or char_length(v_note) > 400 then
  raise exception 'NIGHT_INVALID' using errcode='22023'; end if;
 perform private.assert_clean_text(v_note);
 if (select count(*) from public.venue_nights n where n.place_id = p_place and n.status = 'open' and n.day >= v_today)
    + cardinality(v_days) > 40 then
  raise exception 'NIGHTS_LIMIT' using errcode='P0001'; end if;
 with added as (
  insert into public.venue_nights as v (place_id, day, time_from, time_to, capacity, terms, price, note)
  select p_place, d, p_time_from, p_time_to, p_capacity, p_terms, p_price, v_note from unnest(v_days) d
  on conflict (place_id, day, time_from) do nothing
  returning private.night_json(v) || jsonb_build_object('place_id', v.place_id, 'requests', '[]'::jsonb) as j, v.day)
 select coalesce(jsonb_agg(a.j order by a.day), '[]'::jsonb) into v_out from added a;
 return v_out;
end $$;

-- Лише вільні: прийнятий організатор на зайнятий вечір уже розраховує.
create function private.delete_night(p_id uuid) returns void language plpgsql security definer set search_path='' as $$
declare v_user uuid := private.claimer();
begin
 delete from public.venue_nights n using public.places p
 where n.id = p_id and p.id = n.place_id and p.owner_id = v_user and n.status = 'open';
 if not found then raise exception 'NOT_FOUND' using errcode='P0001'; end if;
end $$;

-- Пошта організатора — лише підтверджена: на неї відповідатиме заклад (Reply-To).
create function private.request_night(p_night uuid, p_people integer, p_message text) returns jsonb
language plpgsql security definer set search_path='' as $$
declare v_user uuid := private.claimer(); v_owner uuid; v_id uuid; v_msg text := btrim(coalesce(p_message,''));
begin
 select p.owner_id into v_owner from public.venue_nights n join public.places p on p.id = n.place_id
 where n.id = p_night and n.status = 'open' and n.day >= (now() at time zone 'Europe/Kyiv')::date;
 if v_owner is null or (v_owner <> v_user and not private.night_shown(v_owner)) then
  raise exception 'NOT_FOUND' using errcode='P0001'; end if;
 if v_owner = v_user or char_length(v_msg) not between 1 and 1000 or p_people not between 1 and 2000
  or not exists(select 1 from auth.users u where u.id = v_user and u.email_confirmed_at is not null) then
  raise exception 'REQUEST_INVALID' using errcode='22023'; end if;
 perform private.assert_clean_text(v_msg);
 if exists(select 1 from public.night_requests r where r.night_id = p_night and r.organizer_id = v_user)
  or (select count(*) from public.night_requests r where r.organizer_id = v_user and r.created_at > now() - interval '24 hours') >= 5 then
  raise exception 'REQUEST_LIMIT' using errcode='P0001'; end if;
 insert into public.night_requests(night_id, organizer_id, people, message) values (p_night, v_user, p_people, v_msg)
 returning id into v_id;
 return jsonb_build_object('id', v_id);
end $$;

-- Прийняти: вечір зайнято, решта нових заявок на нього — відмова (лист кожному шле тригер).
create function private.decide_night_request(p_id uuid, p_accept boolean) returns void
language plpgsql security definer set search_path='' as $$
declare v_user uuid := private.claimer(); v_night uuid;
begin
 select r.night_id into v_night from public.night_requests r join public.venue_nights n on n.id = r.night_id
  join public.places p on p.id = n.place_id
 where r.id = p_id and p.owner_id = v_user and r.status = 'new' and (p_accept is not true or n.status = 'open')
 for update of r, n;
 if v_night is null or p_accept is null then raise exception 'NOT_FOUND' using errcode='P0001'; end if;
 update public.night_requests r set status = case when p_accept then 'accepted' else 'declined' end, decided_at = now()
 where r.id = p_id;
 if p_accept then
  update public.venue_nights n set status = 'taken' where n.id = v_night;
  update public.night_requests r set status = 'declined', decided_at = now()
  where r.night_id = v_night and r.status = 'new' and r.id <> p_id;
 end if;
end $$;

-- Листи шле функція push: нова заявка — закладу, рішення — організатору.
create function private.on_night_request() returns trigger language plpgsql security definer set search_path='' as $$
begin
 if tg_op = 'INSERT' then
  perform private.notify_push(jsonb_build_object('type','night_request','request_id',new.id));
 elsif new.status is distinct from old.status and new.status in ('accepted','declined') then
  perform private.notify_push(jsonb_build_object('type','night_decision','request_id',new.id));
 end if;
 return new;
end $$;
create trigger night_requests_notify after insert or update of status on public.night_requests
 for each row execute function private.on_night_request();

-- ---- Обгортки для PostgREST

create function public.open_nights(p_city text default null, p_place uuid default null) returns jsonb language sql stable set search_path='' as $$
 select private.open_nights(p_city, p_place);
$$;
create function public.my_scenes() returns jsonb language sql stable set search_path='' as $$ select private.my_scenes(); $$;
create function public.save_nights(p_place uuid, p_days date[], p_time_from time, p_time_to time, p_capacity integer,
 p_terms text, p_price integer, p_note text) returns jsonb language sql set search_path='' as $$
 select private.save_nights(p_place, p_days, p_time_from, p_time_to, p_capacity, p_terms, p_price, p_note);
$$;
create function public.delete_night(p_id uuid) returns void language sql set search_path='' as $$ select private.delete_night(p_id); $$;
create function public.request_night(p_night uuid, p_people integer, p_message text) returns jsonb language sql set search_path='' as $$
 select private.request_night(p_night, p_people, p_message);
$$;
create function public.decide_night_request(p_id uuid, p_accept boolean) returns void language sql set search_path='' as $$
 select private.decide_night_request(p_id, p_accept);
$$;

revoke all on function private.night_shown(uuid), private.night_json(public.venue_nights), private.place_json(public.places),
 private.organizer_history(uuid), private.open_nights(text,uuid), private.my_scenes(),
 private.save_nights(uuid,date[],time,time,integer,text,integer,text), private.delete_night(uuid),
 private.request_night(uuid,integer,text), private.decide_night_request(uuid,boolean), private.on_night_request(),
 public.open_nights(text,uuid), public.my_scenes(), public.save_nights(uuid,date[],time,time,integer,text,integer,text),
 public.delete_night(uuid), public.request_night(uuid,integer,text), public.decide_night_request(uuid,boolean)
 from public, anon, authenticated;
grant execute on function private.open_nights(text,uuid), public.open_nights(text,uuid) to anon, authenticated;
grant execute on function private.my_scenes(), private.save_nights(uuid,date[],time,time,integer,text,integer,text),
 private.delete_night(uuid), private.request_night(uuid,integer,text), private.decide_night_request(uuid,boolean),
 public.my_scenes(), public.save_nights(uuid,date[],time,time,integer,text,integer,text), public.delete_night(uuid),
 public.request_night(uuid,integer,text), public.decide_night_request(uuid,boolean) to authenticated;

-- Для листів push (service_role): усе про заявку одним рядком. Пошта — лише підтверджена: на неї підуть відповіді.
create function public.night_request_mail(p_id uuid) returns jsonb language sql stable security definer set search_path='' as $$
 select jsonb_build_object('status',r.status,'people',r.people,'message',r.message,
  'organizer',o.display_name,'organizer_email',ou.email,'history',private.organizer_history(r.organizer_id),
  'place',p.name,'address',p.address,'owner_email',pu.email,
  'day',n.day,'time_from',to_char(n.time_from,'HH24:MI'),'time_to',to_char(n.time_to,'HH24:MI'))
 from public.night_requests r join public.venue_nights n on n.id = r.night_id join public.places p on p.id = n.place_id
 join public.profiles o on o.id = r.organizer_id
 left join auth.users ou on ou.id = r.organizer_id and ou.email_confirmed_at is not null
 left join auth.users pu on pu.id = p.owner_id and pu.email_confirmed_at is not null
 where r.id = p_id;
$$;
revoke all on function public.night_request_mail(uuid) from public, anon, authenticated;
grant execute on function public.night_request_mail(uuid) to service_role;
