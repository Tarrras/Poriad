-- Готова афіша міста: `discover_events` для п'яти міст рахує крон раз на хвилину, а не кожен старт застосунку. Один підрахунок
-- Києва — ~80 мс процесора, готовий рядок — ~3 мс.
-- Так виграють і вже встановлені версії: запит той самий. Крон мовчить понад годину — рахуємо наживо, як і раніше; коротший строк
-- повертав би всіх до живого підрахунку саме тоді, коли база перевантажена й крон запізнюється.

create table private.ready_answers (
 name text not null, city text not null,
 payload jsonb not null,
 built_at timestamptz not null, -- коли востаннє звірено з базою, навіть якщо відповідь не змінилась
 primary key (name, city)
);
revoke all on table private.ready_answers from public, anon, authenticated;

-- Перше вікно міста — `HomeLocation` у core/domain (центр і ±0,15°/±0,25°): нове місто — в обидва.
create function private.city_boxes() returns table(city text, south double precision, west double precision, north double precision, east double precision)
language sql immutable set search_path='' as $$
 select c.city, c.lat - 0.15, c.lon - 0.25, c.lat + 0.15, c.lon + 0.25
 from (values ('Київ', 50.4501::float8, 30.5234::float8), ('Харків', 49.9935, 36.2304), ('Одеса', 46.4825, 30.7233),
  ('Дніпро', 48.4647, 35.0462), ('Львів', 49.8397, 24.0297)) c(city, lat, lon);
$$;

-- Готова відповідь — гостьова. Хто організовує, іде на подію, просився чи має блокування, бачить у ній інше: своє «іду»,
-- приховану адресу, без заблокованих. Таким рахуємо наживо.
create function private.has_event_trace(p_user uuid) returns boolean language sql stable security definer set search_path='' as $$
 select exists(select 1 from public.events e where e.organizer_id = p_user and e.ends_at > now())
  or exists(select 1 from public.event_members m join public.events e on e.id = m.event_id where m.user_id = p_user and e.ends_at > now())
  or exists(select 1 from public.user_blocks b where b.user_id = p_user or b.blocked_id = p_user);
$$;

create function private.ready_feed(p_south double precision, p_west double precision, p_north double precision, p_east double precision)
returns jsonb language plpgsql stable security definer set search_path='' as $$
declare v_uid uuid := auth.uid();
begin
 if v_uid is not null and private.has_event_trace(v_uid) then return null; end if;
 return (select a.payload from private.city_boxes() b join private.ready_answers a on a.name = 'discover_events' and a.city = b.city
  where abs(b.south - p_south) < 1e-6 and abs(b.west - p_west) < 1e-6 and abs(b.north - p_north) < 1e-6 and abs(b.east - p_east) < 1e-6
   and a.built_at > now() - interval '1 hour');
end $$;

-- Тіло колишнього `discover_events` після перевірок.
create function private.build_feed(
 p_south double precision, p_west double precision, p_north double precision, p_east double precision,
 p_category text, p_from timestamptz, p_to timestamptz, p_text text, p_available boolean, p_limit integer, p_cards integer, p_cinema boolean)
returns jsonb language plpgsql stable security definer set search_path='' as $$
declare v record;
begin
 select * into v from private.discover_index(
   p_south, p_west, p_north, p_east, p_category, p_from, p_to, p_text, p_available, p_limit, p_cards, p_cinema);
 return jsonb_build_object(
   'total', coalesce(v.total, 0),
   'truncated', coalesce(v.truncated, false),
   'index', coalesce(v.index, '[]'::jsonb),
   'cards', private.event_cards(coalesce(v.card_ids, '{}'::uuid[])));
end $$;

create or replace function public.discover_events(
 p_south double precision, p_west double precision, p_north double precision, p_east double precision,
 p_category text default null, p_from timestamptz default null, p_to timestamptz default null,
 p_text text default null, p_available boolean default false,
 p_limit integer default 5000, p_cards integer default 24, p_cinema boolean default false)
returns jsonb language plpgsql stable security invoker set search_path='' set statement_timeout='8s' as $$
declare v_limit integer; v_cards integer; v_ready jsonb;
begin
 if p_south is null or p_north is null or p_west is null or p_east is null
 or not (p_south between -90 and 90 and p_north between p_south and 90
         and p_west between -180 and 180 and p_east between -180 and 180) then
  raise exception 'INVALID_BOUNDS' using errcode='22023'; end if;
 if length(p_text) > 120 then raise exception 'INVALID_SEARCH_TEXT' using errcode='22023'; end if;
 -- Запобіжник, а не стеля: на місті не спрацьовує, але не дає одним запитом вивезти країну.
 v_limit := least(greatest(coalesce(p_limit,5000), 1), 5000);
 v_cards := least(greatest(coalesce(p_cards,24), 0), 100);
 if v_limit = 5000 and v_cards = 24 and p_cinema and not coalesce(p_available,false)
  and p_category is null and p_from is null and p_to is null and nullif(btrim(p_text),'') is null then
  v_ready := private.ready_feed(p_south, p_west, p_north, p_east);
  if v_ready is not null then return v_ready; end if;
 end if;
 return private.build_feed(p_south, p_west, p_north, p_east, p_category, p_from, p_to, p_text, p_available, v_limit, v_cards, p_cinema);
end $$;

-- Вибір артистів на першому запуску. Тіло колишнього `popular_artists`.
create function private.build_popular_artists(p_city text, p_limit integer) returns jsonb language plpgsql stable security definer set search_path='' as $$
declare v_limit integer := least(greatest(coalesce(p_limit, 24), 1), 60);
begin
 return coalesce((
  select jsonb_agg(jsonb_strip_nulls(jsonb_build_object(
   'id', t.id, 'name', t.name, 'kind', t.kind, 'upcoming', t.upcoming, 'first_at', t.first_at, 'category', t.category))
   order by t.cities desc, t.upcoming desc, t.first_at, t.name)
  from (
   select a.id, a.name, a.kind,
    case when p_city is null then count(distinct e.city)::integer else 1 end as cities,
    count(distinct lower(btrim(e.title)) || '|' || coalesce(e.place_id::text, ''))::integer as upcoming,
    min(greatest(e.starts_at, now())) as first_at,
    (array_agg(e.category order by e.starts_at))[1] as category
   from public.artists a
   join public.event_artists ea on ea.artist_id = a.id
   join public.events e on e.id = ea.event_id
   where (p_city is null or e.city = p_city) and e.status = 'published' and e.companion_of is null
    and private.is_listed(e.starts_at, e.ends_at, e.title)
    and private.is_discoverable(e.origin, e.import_status, e.quality, e.link_only)
   group by a.id, a.name, a.kind
   order by cities desc, upcoming desc, first_at, a.name
   limit v_limit) t), '[]'::jsonb);
end $$;
create or replace function public.popular_artists(p_city text, p_limit integer default 24) returns jsonb
language plpgsql stable security definer set search_path='' as $$
declare v_ready jsonb;
begin
 select a.payload into v_ready from private.ready_answers a
 where a.name = 'popular_artists' and a.city = p_city and a.built_at > now() - interval '1 hour';
 if v_ready is null then return private.build_popular_artists(p_city, p_limit); end if;
 return (select coalesce(jsonb_agg(t.artist order by t.n), '[]'::jsonb) from jsonb_array_elements(v_ready) with ordinality t(artist, n)
  where t.n <= least(greatest(coalesce(p_limit, 24), 1), 60));
end $$;

-- Межі районів: st_asgeojson на кожен старт — половина того, що лишалось від гостьового запуску. Тіло колишнього `city_districts`.
create function private.build_city_districts(p_city text) returns jsonb language sql stable security definer set search_path='' as $$
 select coalesce(jsonb_agg(jsonb_build_object(
   'id', d.id, 'name', d.name, 'former', d.former_name, 'aliases', to_jsonb(d.aliases), 'radius', d.radius_m,
   'rings', (select jsonb_agg(ring)
             from jsonb_array_elements(gis.st_asgeojson(d.boundary, 5)::jsonb -> 'coordinates') polygon,
                  jsonb_array_elements(polygon) ring)
  ) order by d.name), '[]'::jsonb)
 from public.districts d
 where d.city = p_city;
$$;
create or replace function public.city_districts(p_city text) returns jsonb language plpgsql stable security definer set search_path='' as $$
begin
 return coalesce((select a.payload from private.ready_answers a
  where a.name = 'city_districts' and a.city = p_city and a.built_at > now() - interval '1 hour'), private.build_city_districts(p_city));
end $$;

create function private.refresh_ready_answers() returns integer language plpgsql volatile security definer set search_path='' as $$
declare v_box record; v_payload jsonb; v_name text; v_built integer := 0;
begin
 -- Відповідь з чиїмось «іду» чи прихованою адресою пішла б усім.
 if auth.uid() is not null then raise exception 'GUEST_ONLY' using errcode='42501'; end if;
 for v_box in select * from private.city_boxes() loop
  foreach v_name in array array['discover_events', 'popular_artists', 'city_districts'] loop
   -- Артисти й райони міняються з імпортом, а не щохвилини.
   continue when v_name <> 'discover_events' and exists (select 1 from private.ready_answers a
    where a.name = v_name and a.city = v_box.city and a.built_at > now() - interval '10 minutes');
   v_payload := case v_name
    when 'discover_events' then private.build_feed(v_box.south, v_box.west, v_box.north, v_box.east, null, null, null, null, false, 5000, 24, true)
    when 'popular_artists' then private.build_popular_artists(v_box.city, 60)
    else private.build_city_districts(v_box.city) end;
   -- Без змін — лише позначка часу: сотні кілобайтів TOAST щохвилини не переписуємо.
   update private.ready_answers a set built_at = now() where a.name = v_name and a.city = v_box.city and a.payload = v_payload;
   if not found then
    insert into private.ready_answers(name, city, payload, built_at) values (v_name, v_box.city, v_payload, now())
    on conflict (name, city) do update set payload = excluded.payload, built_at = excluded.built_at;
   end if;
   v_built := v_built + 1;
  end loop;
 end loop;
 return v_built;
end $$;

revoke all on function private.city_boxes(), private.has_event_trace(uuid), private.refresh_ready_answers(), private.build_popular_artists(text,integer), private.build_city_districts(text),
 private.ready_feed(double precision,double precision,double precision,double precision),
 private.build_feed(double precision,double precision,double precision,double precision,text,timestamptz,timestamptz,text,boolean,integer,integer,boolean)
 from public, anon, authenticated;
grant execute on function private.ready_feed(double precision,double precision,double precision,double precision),
 private.build_feed(double precision,double precision,double precision,double precision,text,timestamptz,timestamptz,text,boolean,integer,integer,boolean)
 to anon, authenticated;

select private.refresh_ready_answers();
do $$ begin
 if exists (select 1 from pg_extension where extname = 'pg_cron') then
  execute $cron$select cron.schedule('ready-answers', '* * * * *', 'select private.refresh_ready_answers()')$cron$;
 end if;
end $$;
