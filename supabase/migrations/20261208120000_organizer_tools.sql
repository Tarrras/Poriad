-- Інструменти організатора 1.5.2 (docs/organizer-tools.md): перегляди сторінки події за джерелом, події з кабінету
-- для пошуковиків, клуб як сторінка `/a/`, статистика в кабінеті й щотижневий звіт на пошту.

-- ---- Перегляди. Лише лічильник на день і джерело: ні людини, ні пристрою. Пише сторінка події (воркер, /api/t) і
-- застосунок; читає лише статистика організатора.
create table public.event_views (
 event_id uuid not null references public.events(id) on delete cascade,
 day date not null,
 source text not null check (source in ('app','instagram','threads','telegram','facebook','google','poriad','direct','other')),
 n integer not null default 0,
 primary key (event_id, day, source)
);
alter table public.event_views enable row level security;
revoke all on public.event_views from anon, authenticated;

-- ponytail: виклик відкритий гостю, тож лічильник можна накрутити; стеля 100 000 на день і джерело — накрутка
-- псує лише статистику самого організатора. Ліміт за адресою — у воркері.
create function public.note_event_view(p_event_id uuid, p_source text) returns void
language sql security definer set search_path='' as $$
 insert into public.event_views as v (event_id, day, source, n)
 select e.id, (now() at time zone 'Europe/Kyiv')::date, p_source, 1 from public.events e
 where e.id = p_event_id and e.origin in ('community','partner') and e.companion_of is null
  and e.organizer_id is distinct from auth.uid()
  and p_source in ('app','instagram','threads','telegram','facebook','google','poriad','direct','other')
 on conflict (event_id, day, source) do update set n = v.n + 1 where v.n < 100000;
$$;
revoke all on function public.note_event_view(uuid, text) from public;
grant execute on function public.note_event_view(uuid, text) to anon, authenticated;

-- ---- Пошуковики. Сторінку бачать Google й інші лише в подій, створених у кабінеті (організатор, заклад, клуб), не
-- «Лише за посиланням» і живих. Швидкі зустрічі з застосунку й «Йдемо разом» лишаються лише за посиланням.
create function private.indexable(e public.events) returns boolean language sql stable security definer set search_path='' as $$
 select e.origin in ('community','partner') and e.created_via = 'web' and not e.link_only and e.companion_of is null
  and e.status = 'published' and private.is_listed(e.starts_at, e.ends_at, e.title) and private.account_active(e.organizer_id);
$$;
revoke all on function private.indexable(public.events) from public, anon, authenticated;

create function public.event_indexed(p_event_id uuid) returns boolean language sql stable security definer set search_path='' as $$
 select coalesce((select private.indexable(e) from public.events e where e.id = p_event_id), false);
$$;
revoke all on function public.event_indexed(uuid) from public;
grant execute on function public.event_indexed(uuid) to anon, authenticated;

-- Сторінки міст (`/afisha/{місто}`): події з кабінету поруч з афішею.
create function public.indexed_event_ids(p_city text, p_to timestamptz) returns setof uuid language sql stable security definer set search_path='' as $$
 select e.id from public.events e
 where e.city = p_city and e.starts_at >= now() and e.starts_at < p_to and e.origin in ('community','partner') and private.indexable(e)
 order by e.starts_at limit 100;
$$;
revoke all on function public.indexed_event_ids(text, timestamptz) from public;
grant execute on function public.indexed_event_ids(text, timestamptz) to anon, authenticated;

-- ---- Клуб: мафія, квіз, біговий клуб без свого закладу веде сторінку `/a/` так само, як гурт.
alter table public.artists drop constraint artists_kind_check;
alter table public.artists add constraint artists_kind_check check (kind in ('person','group','company','show','club'));

do $$
declare v_def text := pg_get_functiondef('private.add_my_artist(text,text)'::regprocedure);
 v_new text := replace(v_def, $q$p_kind not in ('person','group')$q$, $q$p_kind not in ('person','group','club')$q$);
begin
 if v_new = v_def then raise exception 'organizer_tools: add_my_artist has no kind check to extend'; end if;
 execute v_new;
end $$;

-- ---- Статистика організатора: події з кабінету й застосунку за 30 днів і наперед, перегляди за джерелом, записи
-- (з вебу окремо), черга й ті, хто стежить за організатором, його закладом чи клубом.
create function private.organizer_stats_for(p_user uuid) returns jsonb language sql stable security definer set search_path='' as $$
 with mine as (
  select e.id, e.title, e.starts_at, e.time_zone, e.status, e.capacity from public.events e
  where e.organizer_id = p_user and e.origin in ('community','partner') and e.companion_of is null
   and coalesce(e.ends_at, e.starts_at) > now() - interval '30 days'
  -- Найближчі до сьогодні: довга серія наперед не витісняє минулий тиждень.
  order by abs(extract(epoch from e.starts_at - now())) limit 60
 ), by_source as (
  select v.event_id, v.source, sum(v.n)::int as n,
   coalesce(sum(v.n) filter (where v.day > (now() at time zone 'Europe/Kyiv')::date - 7), 0)::int as w
  from public.event_views v join mine m on m.id = v.event_id group by 1, 2
 ), seen as (
  select event_id, sum(n)::int as total, sum(w)::int as week, jsonb_object_agg(source, n) as sources from by_source group by 1
 ), people as (
  select em.event_id,
   count(*) filter (where em.status = 'approved')::int as joined,
   count(*) filter (where em.status = 'requested')::int as requested,
   count(*) filter (where em.status in ('approved','requested') and em.via = 'web')::int as web,
   count(*) filter (where em.status in ('approved','requested') and em.joined_at > now() - interval '7 days')::int as week
  from public.event_members em join mine m on m.id = em.event_id where em.user_id <> p_user group by 1
 ), queue as (
  select w.event_id, count(*)::int as n from public.event_waitlist w join mine m on m.id = w.event_id group by 1
 ), fans as (
  select f.user_id, min(f.created_at) as since from public.follows f
  where f.user_id <> p_user and (f.target_kind = 'organizer' and f.target_id = p_user
   or f.target_kind = 'artist' and f.target_id in (select a.id from public.artists a where a.owner_id = p_user)
   or f.target_kind = 'place' and f.target_id in (select p.id from public.places p where p.owner_id = p_user))
  group by 1
 )
 select jsonb_build_object(
  'followers', (select count(*) from fans),
  'followers_week', (select count(*) from fans where since > now() - interval '7 days'),
  'events', coalesce((select jsonb_agg(jsonb_build_object('id', m.id, 'title', m.title, 'starts_at', m.starts_at,
    'time_zone', m.time_zone, 'status', m.status, 'capacity', m.capacity,
    'views', coalesce(s.total, 0), 'views_week', coalesce(s.week, 0), 'sources', coalesce(s.sources, '{}'::jsonb),
    'joined', coalesce(p.joined, 0), 'requested', coalesce(p.requested, 0), 'web', coalesce(p.web, 0),
    'joined_week', coalesce(p.week, 0), 'waitlist', coalesce(q.n, 0)) order by m.starts_at)
   from mine m left join seen s on s.event_id = m.id left join people p on p.event_id = m.id left join queue q on q.event_id = m.id),
   '[]'::jsonb));
$$;
revoke all on function private.organizer_stats_for(uuid) from public, anon, authenticated;

create function public.organizer_stats() returns jsonb language sql stable security definer set search_path='' as $$
 select case when auth.uid() is null then null else private.organizer_stats_for(auth.uid()) end;
$$;
revoke all on function public.organizer_stats() from public;
grant execute on function public.organizer_stats() to authenticated;

-- ---- Щотижневий звіт на пошту: функція `push` (type = report) бере статистику кожного адресата цим викликом.
alter table public.user_preferences add column organizer_report boolean not null default true;

create function public.organizer_report(p_user uuid) returns jsonb language sql stable security definer set search_path='' as $$
 select private.organizer_stats_for(p_user)
  || jsonb_build_object('name', (select coalesce(nullif(btrim(p.display_name), ''), '') from public.profiles p where p.id = p_user));
$$;
revoke all on function public.organizer_report(uuid) from public, anon, authenticated;
grant execute on function public.organizer_report(uuid) to service_role;

-- Кому: є подія за минулий тиждень чи на місяць наперед, акаунт живий, звіт не вимкнено. Один виклик на всіх: лист
-- кожному свій, а Resend приймає до сотні в одному запиті.
create function private.send_organizer_reports() returns integer language plpgsql security definer set search_path='' as $$
declare v_users uuid[];
begin
 select array_agg(distinct e.organizer_id) into v_users from public.events e
 where e.origin in ('community','partner') and e.companion_of is null and e.status = 'published'
  and e.starts_at between now() - interval '7 days' and now() + interval '30 days'
  and private.account_active(e.organizer_id)
  and not exists (select 1 from public.user_preferences p where p.user_id = e.organizer_id and not p.organizer_report);
 if v_users is null then return 0; end if;
 -- ponytail: до 1000 організаторів за раз — більше одним листом функції не віддаємо; ділити, коли наблизимось.
 perform private.notify_push(jsonb_build_object('type', 'report', 'user_ids', to_jsonb(v_users[1:1000])));
 return cardinality(v_users);
end $$;
revoke all on function private.send_organizer_reports() from public, anon, authenticated;

-- Понеділок, 07:00 UTC — 9–10 ранку за Києвом.
do $$ begin
 if exists (select 1 from pg_extension where extname = 'pg_cron') then
  execute $cron$select cron.schedule('organizer-reports', '0 7 * * 1', 'select private.send_organizer_reports()')$cron$;
 end if;
end $$;
