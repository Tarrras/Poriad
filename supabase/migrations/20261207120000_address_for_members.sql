-- «Адреса — лише учасникам» (docs/code/how-it-works.md, розділ 2). Організатор події з записом може приховати адресу:
-- її, точку на мапі й укриття поруч бачать він сам і підтверджені учасники. Решта бачать подію в стрічці й за
-- посиланням, але без мітки на мапі: індекс віддає їм порожні координати, деталі — порожню адресу.
-- Застосунки 1.5 і старші вимагають адресу й координати в картці, тож картка шле '' і центр грубої клітинки, а не null.

alter table public.events add column address_hidden boolean not null default false;
grant select (address_hidden) on public.events to anon, authenticated;

-- Пошук за прямокутником мапи — теж по грубій клітинці (0.1° ≈ 11 × 7 км): інакше точку видали б звужені прямокутники.
-- ponytail: клітинка сітки, а не місто; межа клітинки може відрізати подію з краю міста від запиту «місто».
alter table public.events alter column location set expression as (
 (case when address_hidden
   then gis.st_setsrid(gis.st_makepoint(floor(longitude * 10) / 10 + 0.05, floor(latitude * 10) / 10 + 0.05), 4326)
   else gis.st_setsrid(gis.st_makepoint(longitude, latitude), 4326) end)::gis.geography);

-- Сирі рядки таблиці — лише через RPC: інакше адресу прочитав би будь-хто з публічним ключем.
revoke select (address, latitude, longitude, location) on public.events from anon, authenticated;

-- Бачить адресу: подія не приховує її, або це організатор, або підтверджений учасник. Черга й заявка — ще ні.
create function private.sees_address(p_event_id uuid, p_organizer uuid, p_hidden boolean)
returns boolean language sql stable set search_path = '' as $$
 select not coalesce(p_hidden, false) or (auth.uid() is not null and (p_organizer = auth.uid()
  or exists(select 1 from public.event_members m where m.event_id = p_event_id and m.user_id = auth.uid() and m.status = 'approved')));
$$;
revoke all on function private.sees_address(uuid, uuid, boolean) from public, anon, authenticated;
grant execute on function private.sees_address(uuid, uuid, boolean) to anon, authenticated;

-- ---- Точкові правки в нинішніх визначеннях: кожна заміна має знайти свій рядок.

create function pg_temp.rewrite(p_fn regprocedure, p_from text, p_to text) returns void language plpgsql as $$
declare v_def text := pg_get_functiondef(p_fn); v_new text := replace(v_def, p_from, p_to);
begin
 if v_new = v_def then raise exception 'address_hidden: % has no «%»', p_fn, p_from; end if;
 execute v_new;
end $$;

-- Деталі й «Мої події». Тіло SQL-функції перевіряється при кожній заміні, тож спершу колонка типу й бічний `v`.
alter type public.event_result add attribute address_hidden boolean;
select pg_temp.rewrite('private.event_rows(uuid[])'::regprocedure,
 E' case when e.promo_until > now() then e.promo_until end\n from public.events e',
 E' case when e.promo_until > now() then e.promo_until end,\n e.address_hidden\n from public.events e');
select pg_temp.rewrite('private.event_rows(uuid[])'::regprocedure,
 E' cross join lateral private.event_client_state(e.id, e.origin, e.starts_at, e.import_status) cs\n where',
 E' cross join lateral private.event_client_state(e.id, e.origin, e.starts_at, e.import_status) cs\n'
 || E' cross join lateral (select private.sees_address(e.id, e.organizer_id, e.address_hidden) as seen) v\n where');
select pg_temp.rewrite('private.event_rows(uuid[])'::regprocedure,
 'select e.id,e.title,e.description,e.category,e.city,e.address,e.organizer_id,',
 'select e.id,e.title,e.description,e.category,e.city,case when v.seen then e.address else '''' end,e.organizer_id,');
select pg_temp.rewrite('private.event_rows(uuid[])'::regprocedure,
 'e.status,e.latitude,e.longitude,e.capacity,',
 'e.status,case when v.seen then e.latitude else gis.st_y(e.location::gis.geometry) end,'
 || 'case when v.seen then e.longitude else gis.st_x(e.location::gis.geometry) end,e.capacity,');

-- Картки головної, закладу, артиста й сайту.
select pg_temp.rewrite('private.event_cards(uuid[])'::regprocedure,
 E'  cross join lateral private.event_client_state(e.id, e.origin, e.starts_at, e.import_status) cs\n  where',
 E'  cross join lateral private.event_client_state(e.id, e.origin, e.starts_at, e.import_status) cs\n'
 || E'  cross join lateral (select private.sees_address(e.id, e.organizer_id, e.address_hidden) as seen) v\n  where');
select pg_temp.rewrite('private.event_cards(uuid[])'::regprocedure,
 '''city'', e.city, ''address'', e.address,',
 '''city'', e.city, ''address'', case when v.seen then e.address else '''' end,'
 || ' ''address_hidden'', case when e.address_hidden then true end,');
select pg_temp.rewrite('private.event_cards(uuid[])'::regprocedure,
 '''latitude'', e.latitude, ''longitude'', e.longitude,',
 '''latitude'', case when v.seen then e.latitude else gis.st_y(e.location::gis.geometry) end,'
 || ' ''longitude'', case when v.seen then e.longitude else gis.st_x(e.location::gis.geometry) end,');

-- Індекс мапи й головної: без координат застосунок не ставить мітку (1.5 і старші пропускають рядок цілком).
-- Пошук текстом не шукає по прихованій адресі.
select pg_temp.rewrite('private.discover_index(double precision,double precision,double precision,double precision,text,timestamptz,timestamptz,text,boolean,integer,integer,boolean)'::regprocedure,
 'select e.id, e.starts_at, e.latitude, e.longitude,',
 'select e.id, e.starts_at,'
 || ' case when private.sees_address(e.id, e.organizer_id, e.address_hidden) then e.latitude end as latitude,'
 || ' case when private.sees_address(e.id, e.organizer_id, e.address_hidden) then e.longitude end as longitude,');
select pg_temp.rewrite('private.discover_index(double precision,double precision,double precision,double precision,text,timestamptz,timestamptz,text,boolean,integer,integer,boolean)'::regprocedure,
 'e.city, e.address)', 'e.city, case when not e.address_hidden then e.address end)');

-- Старі RPC мапи читали таблицю правами гостя; без колонок адреси вони тепер definer, а видає їх event_rows.
select pg_temp.rewrite('public.search_events_in_view(double precision,double precision,double precision,double precision,text,timestamptz,timestamptz,text,boolean)'::regprocedure,
 'e.city,e.address)', 'e.city,case when not e.address_hidden then e.address end)');
alter function public.search_events_in_view(double precision,double precision,double precision,double precision,text,timestamptz,timestamptz,text,boolean) security definer;
alter function public.events_in_view(double precision,double precision,double precision,double precision,text,timestamptz,timestamptz) security definer;

-- Пуш «Мої місця» видав би, що подія в зоні людини.
select pg_temp.rewrite('private.notify_zone_devices()'::regprocedure,
 'and not e.link_only and e.starts_at > now()',
 'and not e.link_only and not e.address_hidden and e.starts_at > now()');

-- Укриття поруч — від справжньої точки (location прихованої події — центр клітинки) і лише тим, хто бачить адресу.
create or replace function public.event_safety(p_event_id uuid) returns jsonb language sql stable security definer set search_path = '' as $$
 select jsonb_build_object(
  'shelters', case when private.sees_address(e.id, e.organizer_id, e.address_hidden) then coalesce((
   select jsonb_agg(to_jsonb(s) order by s.distance_m) from (
    select * from (
     select distinct on (case when sh.kind = 'metro' then 'metro' else lower(sh.address) end) sh.kind, sh.address, sh.accessible, sh.hours, sh.latitude, sh.longitude,
            round(gis.st_distance(sh.location, pt.point))::integer as distance_m
     from public.shelters sh
     where gis.st_dwithin(sh.location, pt.point, 1000)
     order by case when sh.kind = 'metro' then 'metro' else lower(sh.address) end, gis.st_distance(sh.location, pt.point)) nearest
    order by distance_m, address
    limit 3) s), '[]'::jsonb) else '[]'::jsonb end,
  'curfew', (select jsonb_build_object('starts', to_char(c.starts, 'HH24:MI'), 'ends', to_char(c.ends, 'HH24:MI'))
             from public.city_curfews c where c.city = e.city))
 from public.events e
 cross join lateral (select gis.st_setsrid(gis.st_makepoint(e.longitude, e.latitude), 4326)::gis.geography as point) pt
 where e.id = p_event_id and private.has_event_access(e.id);
$$;

-- Сторінка закладу й підписка на нього показали б, де подія: прихована на заклад не стає.
create or replace function private.attach_owned_place() returns trigger language plpgsql security definer set search_path = '' as $$
declare v_place uuid := case when new.address_hidden then null else private.owned_place(new.organizer_id, new.latitude, new.longitude) end;
begin
 if v_place is not null then
  new.place_id := v_place;
 elsif new.place_id is not null
   and exists (select 1 from public.places p where p.id = new.place_id and p.owner_id = new.organizer_id) then
  new.place_id := null;
 end if;
 return new;
end $$;
drop trigger events_owned_place on public.events;
create trigger events_owned_place before insert or update of latitude, longitude, address_hidden on public.events
 for each row when (new.origin = 'community' and new.companion_of is null and new.organizer_id is not null)
 execute function private.attach_owned_place();

-- ---- Створення й правка: новий параметр. Лише для події з записом: без учасників адресу не побачив би ніхто.

drop function public.create_event(uuid,text,text,text,text,text,double precision,double precision,timestamptz,timestamptz,text,integer,text,integer,integer,boolean,text,jsonb,text,integer,boolean,text,boolean,text,text,uuid,boolean);
drop function private.create_event(uuid,text,text,text,text,text,double precision,double precision,timestamptz,timestamptz,text,integer,text,integer,integer,boolean,text,jsonb,text,integer,boolean,text,boolean,text,text,uuid,boolean);
drop function public.update_event(uuid,text,text,text,text,text,double precision,double precision,timestamptz,timestamptz,text,integer,text,integer,integer,boolean,text,jsonb,integer,boolean,text,boolean,text,text,boolean);
drop function private.update_event(uuid,text,text,text,text,text,double precision,double precision,timestamptz,timestamptz,text,integer,text,integer,integer,boolean,text,jsonb,integer,boolean,text,boolean,text,text,boolean);

create function private.create_event(p_id uuid, p_title text, p_description text, p_category text, p_city text, p_address text,
 p_latitude double precision, p_longitude double precision, p_starts_at timestamptz, p_ends_at timestamptz, p_time_zone text,
 p_capacity integer, p_image_url text default null, p_min_age integer default 18, p_max_age integer default null,
 p_approval_required boolean default false, p_contact_url text default null, p_media jsonb default null, p_via text default 'app',
 p_price integer default null, p_pay_online boolean default null, p_refund_policy text default null, p_prepay boolean default null,
 p_entry text default null, p_ticket_url text default null, p_series uuid default null, p_link_only boolean default false,
 p_address_hidden boolean default false)
returns uuid language plpgsql security definer set search_path = '' as $$
declare v_user uuid := auth.uid(); v_existing public.events; v_media jsonb := coalesce(p_media,'[]'::jsonb);
 v_price integer := nullif(p_price,0); v_online boolean; v_entry text := coalesce(p_entry,'signup'); v_room boolean; v_head public.events;
begin
 if v_user is null then raise exception 'AUTH_REQUIRED' using errcode='28000'; end if;
 perform pg_catalog.pg_advisory_xact_lock(pg_catalog.hashtextextended('rl:'||v_user::text,0));
 if not private.account_active(v_user) then raise exception 'ACCOUNT_RESTRICTED' using errcode='42501'; end if;
 if private.age_of(v_user) is null then raise exception 'AGE_REQUIRED' using errcode='P0001'; end if;
 perform pg_catalog.pg_advisory_xact_lock(pg_catalog.hashtextextended(p_id::text,0));
 select * into v_existing from public.events where id=p_id for update;
 if found then
  if v_existing.organizer_id is distinct from v_user then raise exception 'NOT_ORGANIZER' using errcode='42501'; end if;
  return p_id;
 end if;
 if p_via not in ('app','web') then raise exception 'INVALID_VIA' using errcode='22023'; end if;
 if p_starts_at <= now() then raise exception 'START_MUST_BE_FUTURE' using errcode='22023'; end if;
 if not exists(select 1 from pg_catalog.pg_timezone_names where name=p_time_zone) then raise exception 'INVALID_TIME_ZONE' using errcode='22023'; end if;
 perform private.assert_age_limits(p_min_age,p_max_age);
 perform private.assert_contact_url(p_contact_url);
 perform private.assert_image_url(p_image_url, v_user, p_id);
 perform private.assert_media(v_media, v_user, p_id);
 perform private.assert_price(p_price);
 perform private.assert_entry(v_entry, p_ticket_url, p_capacity);
 v_room := v_entry = 'signup';
 -- Місто й адреса теж показуються всім на мапі й картці — той самий стоп-словник.
 perform private.assert_clean_text(p_title); perform private.assert_clean_text(p_description);
 perform private.assert_clean_text(p_city); perform private.assert_clean_text(p_address);
 if private.has_payment_details(concat_ws(' ', p_title, p_description, p_address, p_contact_url)) then
  raise exception 'PAYMENT_DETAILS' using errcode='22023'; end if;
 if p_series is null then
  -- Денна стеля рахує окремі події й перші події серій: решта серії йде за своєю стелею нижче.
  if (select count(*) from public.events where organizer_id=v_user and created_at > now()-interval '24 hours'
      and (series_id is null or series_id = id)) >= 6 then
   raise exception 'TOO_MANY_EVENTS' using errcode='P0001'; end if;
 else
  -- Наступна подія серії: перша — своя звичайна подія; у серії до 12 подій, за добу — до 40 подій на акаунт.
  select * into v_head from public.events where id=p_series for update;
  if not found or v_head.organizer_id is distinct from v_user or v_head.origin <> 'community' or v_head.companion_of is not null
     or v_head.status <> 'published' or (v_head.series_id is not null and v_head.series_id <> v_head.id) then
   raise exception 'INVALID_SERIES' using errcode='22023'; end if;
  if (select count(*) from public.events where series_id=p_series or id=p_series) >= 12
     or (select count(*) from public.events where organizer_id=v_user and created_at > now()-interval '24 hours') >= 40 then
   raise exception 'TOO_MANY_EVENTS' using errcode='P0001'; end if;
  update public.events set series_id=id where id=p_series and series_id is null;
 end if;
 v_online := v_room and coalesce(p_pay_online,false) and v_price is not null;
 -- link_only і address_hidden — одним INSERT: тригери пушу й закладу бачать їх уже в умові.
 insert into public.events(id,organizer_id,title,description,category,city,address,latitude,longitude,starts_at,ends_at,time_zone,capacity,image_url,min_age,max_age,approval_required,contact_url,media,created_via,price_min,pay_online,refund_policy,prepay,entry,canonical_url,is_free,series_id,link_only,address_hidden)
 values(p_id,v_user,p_title,p_description,p_category,p_city,p_address,p_latitude,p_longitude,p_starts_at,p_ends_at,p_time_zone,case when v_room then p_capacity end,
  case when p_media is null then p_image_url else private.media_cover(p_media,null) end,p_min_age,p_max_age,v_room and (p_approval_required or v_online),
  case when v_room then nullif(btrim(p_contact_url),'') end,v_media,p_via,v_price,v_online,case when v_online then p_refund_policy end,
  v_room and coalesce(p_prepay,false) and v_price is not null,
  v_entry, case when v_entry = 'tickets' then btrim(p_ticket_url) end, case when v_entry = 'open' then v_price is null end, p_series,
  coalesce(p_link_only,false), v_room and coalesce(p_address_hidden,false));
 return p_id;
end $$;

create function public.create_event(p_id uuid, p_title text, p_description text, p_category text, p_city text, p_address text,
 p_latitude double precision, p_longitude double precision, p_starts_at timestamptz, p_ends_at timestamptz, p_time_zone text,
 p_capacity integer, p_image_url text default null, p_min_age integer default 18, p_max_age integer default null,
 p_approval_required boolean default false, p_contact_url text default null, p_media jsonb default null, p_via text default 'app',
 p_price integer default null, p_pay_online boolean default null, p_refund_policy text default null, p_prepay boolean default null,
 p_entry text default null, p_ticket_url text default null, p_series uuid default null, p_link_only boolean default false,
 p_address_hidden boolean default false)
returns uuid language sql set search_path = '' as $$
 select private.create_event(p_id,p_title,p_description,p_category,p_city,p_address,p_latitude,p_longitude,p_starts_at,p_ends_at,p_time_zone,p_capacity,p_image_url,p_min_age,p_max_age,p_approval_required,p_contact_url,p_media,p_via,p_price,p_pay_online,p_refund_policy,p_prepay,p_entry,p_ticket_url,p_series,p_link_only,p_address_hidden);
$$;

-- p_address_hidden null — «не міняти»: застосунки 1.5 і старий кабінет без нового поля не відкривають адресу мовчки.
create function private.update_event(p_id uuid, p_title text, p_description text, p_category text, p_city text, p_address text,
 p_latitude double precision, p_longitude double precision, p_starts_at timestamptz, p_ends_at timestamptz, p_time_zone text,
 p_capacity integer, p_image_url text default null, p_min_age integer default 18, p_max_age integer default null,
 p_approval_required boolean default false, p_contact_url text default null, p_media jsonb default null,
 p_price integer default null, p_pay_online boolean default null, p_refund_policy text default null, p_prepay boolean default null,
 p_entry text default null, p_ticket_url text default null, p_link_only boolean default null, p_address_hidden boolean default null)
returns uuid language plpgsql security definer set search_path = '' as $$
declare v_user uuid := auth.uid(); v_existing public.events; v_price numeric; v_online boolean; v_entry text; v_room boolean; v_ticket text;
 v_link boolean;
begin
 if v_user is null then raise exception 'AUTH_REQUIRED' using errcode='28000'; end if;
 select * into v_existing from public.events where id=p_id for update;
 perform private.assert_organizer(v_existing, v_user);
 if v_existing.status <> 'published' then raise exception 'EVENT_CANCELLED' using errcode='P0001'; end if;
 v_entry := coalesce(p_entry, v_existing.entry);
 v_room := v_entry = 'signup';
 v_ticket := coalesce(nullif(btrim(p_ticket_url),''), v_existing.canonical_url);
 perform private.assert_entry(v_entry, v_ticket, p_capacity);
 -- Спосіб входу міняється, поки ніхто не записався: список людей не зникає мовчки й не з'являється нізвідки.
 if v_entry <> v_existing.entry and (exists(select 1 from public.event_members where event_id=p_id)
   or exists(select 1 from public.event_waitlist where event_id=p_id) or exists(select 1 from public.events c where c.companion_of=p_id and c.status='published')
   or exists(select 1 from private.company_intents ci where ci.event_id=p_id)) then
  raise exception 'ENTRY_LOCKED' using errcode='P0001'; end if;
 if p_capacity < (select count(*) from public.event_members where event_id=p_id and status='approved') then raise exception 'CAPACITY_BELOW_ATTENDANCE' using errcode='P0001'; end if;
 if p_starts_at <= now() then raise exception 'START_MUST_BE_FUTURE' using errcode='22023'; end if;
 if not exists(select 1 from pg_catalog.pg_timezone_names where name=p_time_zone) then raise exception 'INVALID_TIME_ZONE' using errcode='22023'; end if;
 perform private.assert_age_limits(p_min_age,p_max_age);
 perform private.assert_contact_url(p_contact_url);
 perform private.assert_image_url(p_image_url, v_user, p_id);
 perform private.assert_media(p_media, v_user, p_id);
 perform private.assert_price(p_price);
 perform private.assert_clean_text(p_title); perform private.assert_clean_text(p_description);
 perform private.assert_clean_text(p_city); perform private.assert_clean_text(p_address);
 if private.has_payment_details(concat_ws(' ', p_title, p_description, p_address, p_contact_url)) then
  raise exception 'PAYMENT_DETAILS' using errcode='22023'; end if;
 v_price := case when p_price is null then v_existing.price_min else nullif(p_price,0) end;
 v_online := v_room and coalesce(p_pay_online, v_existing.pay_online) and v_price is not null;
 -- «Йдемо разом» не відкривається сама: її видимість — від батьківської події.
 v_link := case when v_existing.companion_of is not null then v_existing.link_only else coalesce(p_link_only, v_existing.link_only) end;
 update public.events set title=p_title,description=p_description,category=p_category,city=p_city,address=p_address,
 latitude=p_latitude,longitude=p_longitude,starts_at=p_starts_at,ends_at=p_ends_at,time_zone=p_time_zone,capacity=case when v_room then p_capacity end,
 entry=v_entry, canonical_url=case when v_entry = 'tickets' then v_ticket end, is_free=case when v_entry = 'open' then v_price is null end,
 image_url=case when p_media is null then p_image_url else private.media_cover(p_media,null) end,
 media=coalesce(p_media,media),
 price_min=v_price, pay_online=v_online, refund_policy=case when v_online then coalesce(p_refund_policy, v_existing.refund_policy) end,
 prepay=v_room and coalesce(p_prepay, v_existing.prepay) and v_price is not null,
 min_age=p_min_age,max_age=p_max_age,approval_required=v_room and (p_approval_required or v_online),contact_url=case when v_room then nullif(btrim(p_contact_url),'') end,
 link_only=v_link,
 address_hidden=v_room and v_existing.companion_of is null and coalesce(p_address_hidden, v_existing.address_hidden),
 updated_at=now() where id=p_id;
 update public.events set link_only=v_link where companion_of=p_id and link_only <> v_link;
 perform private.promote_waitlist(p_id);
 return p_id;
end $$;

create function public.update_event(p_id uuid, p_title text, p_description text, p_category text, p_city text, p_address text,
 p_latitude double precision, p_longitude double precision, p_starts_at timestamptz, p_ends_at timestamptz, p_time_zone text,
 p_capacity integer, p_image_url text default null, p_min_age integer default 18, p_max_age integer default null,
 p_approval_required boolean default false, p_contact_url text default null, p_media jsonb default null,
 p_price integer default null, p_pay_online boolean default null, p_refund_policy text default null, p_prepay boolean default null,
 p_entry text default null, p_ticket_url text default null, p_link_only boolean default null, p_address_hidden boolean default null)
returns uuid language sql set search_path = '' as $$
 select private.update_event(p_id,p_title,p_description,p_category,p_city,p_address,p_latitude,p_longitude,p_starts_at,p_ends_at,p_time_zone,p_capacity,p_image_url,p_min_age,p_max_age,p_approval_required,p_contact_url,p_media,p_price,p_pay_online,p_refund_policy,p_prepay,p_entry,p_ticket_url,p_link_only,p_address_hidden);
$$;

revoke all on function private.create_event(uuid,text,text,text,text,text,double precision,double precision,timestamptz,timestamptz,text,integer,text,integer,integer,boolean,text,jsonb,text,integer,boolean,text,boolean,text,text,uuid,boolean,boolean) from public, anon, authenticated;
revoke all on function public.create_event(uuid,text,text,text,text,text,double precision,double precision,timestamptz,timestamptz,text,integer,text,integer,integer,boolean,text,jsonb,text,integer,boolean,text,boolean,text,text,uuid,boolean,boolean) from public, anon, authenticated;
revoke all on function private.update_event(uuid,text,text,text,text,text,double precision,double precision,timestamptz,timestamptz,text,integer,text,integer,integer,boolean,text,jsonb,integer,boolean,text,boolean,text,text,boolean,boolean) from public, anon, authenticated;
revoke all on function public.update_event(uuid,text,text,text,text,text,double precision,double precision,timestamptz,timestamptz,text,integer,text,integer,integer,boolean,text,jsonb,integer,boolean,text,boolean,text,text,boolean,boolean) from public, anon, authenticated;
grant execute on function private.create_event(uuid,text,text,text,text,text,double precision,double precision,timestamptz,timestamptz,text,integer,text,integer,integer,boolean,text,jsonb,text,integer,boolean,text,boolean,text,text,uuid,boolean,boolean) to authenticated;
grant execute on function public.create_event(uuid,text,text,text,text,text,double precision,double precision,timestamptz,timestamptz,text,integer,text,integer,integer,boolean,text,jsonb,text,integer,boolean,text,boolean,text,text,uuid,boolean,boolean) to authenticated, service_role;
grant execute on function private.update_event(uuid,text,text,text,text,text,double precision,double precision,timestamptz,timestamptz,text,integer,text,integer,integer,boolean,text,jsonb,integer,boolean,text,boolean,text,text,boolean,boolean) to authenticated;
grant execute on function public.update_event(uuid,text,text,text,text,text,double precision,double precision,timestamptz,timestamptz,text,integer,text,integer,integer,boolean,text,jsonb,integer,boolean,text,boolean,text,text,boolean,boolean) to authenticated, service_role;

notify pgrst, 'reload schema';
