-- «Місця» (docs/code/data.md, «Place cards»): картка закладу, куди можна прийти без події. Джерело правди — tools/ingest/places/*.json,
-- пише її tools/ingest/place_cards.py. Рядок без `kind` лишається звичайним майданчиком.

alter table public.places
 add column genre text check (genre in ('music','sport','art','food','games','outdoors','social','comedy','kids','tours','conference','cinema')),
 add column kind text check (length(kind) between 1 and 60),
 -- Речення опису: [{"text", "until"?, "now"?}]. Після дня `until` картка речення не показує; `now` — те, що там зараз, окремим блоком.
 add column about jsonb check (jsonb_typeof(about) = 'array' and jsonb_array_length(about) between 1 and 40 and length(about::text) <= 8000),
 add column price text check (length(price) between 1 and 120),
 add column hours text check (length(hours) between 1 and 120),
 add column link text check (link ~ '^https://[^\s"<>]+$' and length(link) <= 300),
 add column phone text check (phone ~ '^\+380[0-9]{9}$'),
 -- День останнього доказу, що місце працює, а не день, коли ми дивились.
 add column checked_at date,
 add column until date,
 add constraint places_card_whole check (
  num_nonnulls(genre, kind, about, checked_at) = 4
  or num_nonnulls(genre, kind, about, price, hours, link, phone, checked_at, until) = 0);

-- Єдине місце, де вирішується, чи видно картку: список міста й сайт (обчислюване поле PostgREST) питають цю функцію.
create function public.place_card(p public.places) returns jsonb language sql stable set search_path='' as $$
 select jsonb_build_object('genre', p.genre, 'kind', p.kind, 'about', a.about, 'now', a.now, 'price', p.price, 'hours', p.hours,
   'link', p.link, 'phone', p.phone, 'checked_at', p.checked_at)
 from (select (now() at time zone 'Europe/Kyiv')::date as today) d, lateral (
   select string_agg(s->>'text', E'\n\n' order by n) filter (where s->'now' is null) as about,
     string_agg(s->>'text', E'\n\n' order by n) filter (where s->'now' is not null) as now
   from jsonb_array_elements(p.about) with ordinality t(s, n)
   where s->>'until' is null or (s->>'until')::date >= d.today) a
 where p.kind is not null and d.today - p.checked_at <= 120 and (p.until is null or p.until >= d.today);
$$;
revoke all on function public.place_card(public.places) from public, anon, authenticated;
grant execute on function public.place_card(public.places) to anon, authenticated;

-- `upcoming` — той самий відбір, що в `place_events` з `p_cinema`: картка не обіцяє більше подій, ніж покаже.
create function public.place_cards(p_city text) returns jsonb language sql stable security definer set search_path='' as $$
 select coalesce(jsonb_agg(c.card order by c.name collate "uk-x-icu", c.id), '[]'::jsonb)
 from (
  select p.id, p.name, v.card || jsonb_build_object('id', p.id, 'name', p.name, 'address', p.address,
    'latitude', p.latitude, 'longitude', p.longitude, 'upcoming',
    (select count(*) from public.events e where e.place_id = p.id and e.status = 'published'
      and private.is_listed(e.starts_at, e.ends_at, e.title) and private.is_discoverable(e.origin, e.import_status, e.quality, e.link_only)
      and (e.category <> 'cinema' or private.cinema_shown(e.source_id)))) as card
  from public.places p cross join lateral (select public.place_card(p) as card) v
  where p.city = p_city and v.card is not null
  order by p.name collate "uk-x-icu", p.id
  limit 200) c;
$$;
revoke all on function public.place_cards(text) from public, anon, authenticated;
grant execute on function public.place_cards(text) to anon, authenticated;
alter function public.place_cards(text) set statement_timeout = '8s';
