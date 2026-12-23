-- «Живі стіни» (docs/walls.md): людина лишає слово на справжній стіні, інші поруч бачать його через камеру. Живе добу:
-- рядок, точка й файли зникають разом. note — від людини, drop — заклад віддає щось своє, поки є stock. Таблиці закриті,
-- усе через RPC.

create function private.wall_text_ok(p_text text) returns boolean language sql immutable set search_path='' as $$
 select p_text ~ '^[АБВГҐДЕЄЖЗИІЇЙКЛМНОПРСТУФХЦЧШЩЬЮЯABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789 .,!?+:-]{1,6}(\n[АБВГҐДЕЄЖЗИІЇЙКЛМНОПРСТУФХЦЧШЩЬЮЯABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789 .,!?+:-]{1,6})?$';
$$;

-- Шляхи файлів складає база: клієнт не вкаже чужий файл.
create table public.wall_marks (
 id uuid primary key,
 author_id uuid not null references public.profiles(id) on delete cascade,
 kind text not null check (kind in ('note','drop')),
 text text not null check (private.wall_text_ok(text)),
 detail text check (char_length(detail) between 1 and 40),
 place_id uuid references public.places(id) on delete cascade,
 latitude double precision not null check (latitude between -90 and 90),
 longitude double precision not null check (longitude between -180 and 180),
 location gis.geography(Point,4326) generated always as
  (gis.st_setsrid(gis.st_makepoint(longitude,latitude),4326)::gis.geography) stored,
 photo_path text not null generated always as (author_id::text || '/' || id::text || '/photo.jpg') stored,
 map_path text not null generated always as (author_id::text || '/' || id::text || '/wall.map') stored,
 stock integer check (stock between 1 and 50),
 hidden_at timestamptz,
 created_at timestamptz not null default now(),
 expires_at timestamptz not null default now() + interval '24 hours',
 check ((kind = 'drop') = (place_id is not null) and (kind = 'drop') = (stock is not null)),
 check (kind <> 'drop' or detail is not null)
);
create index wall_marks_location on public.wall_marks using gist(location);
create index wall_marks_author on public.wall_marks(author_id);
alter table public.wall_marks enable row level security;
revoke all on public.wall_marks from anon, authenticated;

create table public.wall_takes (
 mark_id uuid not null references public.wall_marks(id) on delete cascade,
 user_id uuid not null references public.profiles(id) on delete cascade,
 taken_at timestamptz not null default now(),
 primary key (mark_id, user_id)
);
alter table public.wall_takes enable row level security;
revoke all on public.wall_takes from anon, authenticated;

-- ---- Файли: `<uid>/<напис>/photo.jpg` і `wall.map` (ARWorldMap). Бакет публічний: напис бачить і гість.

insert into storage.buckets(id,name,public,file_size_limit,allowed_mime_types)
values('wall-files','wall-files',true,26214400,array['image/jpeg','application/octet-stream']);

-- 20 файлів на людину: п'ять живих написів і запас на щойно стерті. Діапазон імені — під індекс Storage, як can_upload_proof.
create function private.can_upload_wall(p_name text) returns boolean language sql stable security definer set search_path='' as $$
 select auth.uid() is not null and split_part(p_name,'/',1) = auth.uid()::text
  and p_name ~ '^[0-9a-f-]{36}/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/(photo\.jpg|wall\.map)$'
  and private.account_active(auth.uid())
  and (select count(*) from storage.objects o where o.bucket_id='wall-files'
   and o.name collate "C" >= auth.uid()::text || '/' and o.name collate "C" < auth.uid()::text || '0') < 20;
$$;
create policy poruch_wall_insert on storage.objects for insert to authenticated
 with check (bucket_id='wall-files' and private.can_upload_wall(name));
-- Storage читає щойно вставлений рядок, тож власнику — SELECT (як 20260923100300).
create policy poruch_wall_owner_read on storage.objects for select to authenticated
 using (bucket_id='wall-files' and split_part(name,'/',1)=(select auth.uid())::text);
create policy poruch_wall_delete on storage.objects for delete to authenticated
 using (bucket_id='wall-files' and split_part(name,'/',1)=(select auth.uid())::text);

-- ---- Читання

create function private.wall_shown(w public.wall_marks) returns boolean language sql stable security definer set search_path='' as $$
 select w.hidden_at is null and w.expires_at > now() and private.night_shown(w.author_id);
$$;

create function private.wall_json(w public.wall_marks) returns jsonb language sql stable security definer set search_path='' as $$
 select jsonb_build_object('id',w.id,'kind',w.kind,'text',w.text,'detail',w.detail,'author_id',w.author_id,
  'author_name',(select p.display_name from public.profiles p where p.id = w.author_id),
  'mine',coalesce(w.author_id = auth.uid(), false),'latitude',w.latitude,'longitude',w.longitude,
  'photo_path',w.photo_path,'map_path',w.map_path,'created_at',w.created_at,'expires_at',w.expires_at,
  'left',w.stock - (select count(*)::integer from public.wall_takes t where t.mark_id = w.id),
  'taken',exists(select 1 from public.wall_takes t where t.mark_id = w.id and t.user_id = auth.uid()));
$$;

create function private.walls_near(p_lat double precision, p_lon double precision) returns jsonb
language sql stable security definer set search_path='' as $$
 select coalesce(jsonb_agg(x.j order by x.created_at desc), '[]'::jsonb)
 from (select private.wall_json(w) as j, w.created_at from public.wall_marks w
       where gis.st_dwithin(w.location, gis.st_setsrid(gis.st_makepoint(p_lon, p_lat), 4326)::gis.geography, 3000)
        and private.wall_shown(w)
       order by w.created_at desc limit 60) x;
$$;

create function private.wall_mark(p_id uuid) returns jsonb language plpgsql stable security definer set search_path='' as $$
declare v_mark public.wall_marks;
begin
 select * into v_mark from public.wall_marks w where w.id = p_id;
 if not found or not private.wall_shown(v_mark) then raise exception 'WALL_GONE' using errcode='P0001'; end if;
 return private.wall_json(v_mark);
end $$;

-- ---- Запис. private.claimer(): вхід, активний акаунт і замок на людину — ліміт нижче рахується без гонок.

create function private.create_wall_mark(p_id uuid, p_kind text, p_text text, p_detail text, p_latitude double precision,
 p_longitude double precision, p_stock integer, p_place_id uuid) returns jsonb
language plpgsql security definer set search_path='' as $$
declare v_user uuid := private.claimer(); v_mark public.wall_marks; v_place public.places;
 v_detail text := nullif(btrim(regexp_replace(coalesce(p_detail,''), '\s+', ' ', 'g')), '');
 v_text text; v_folder text := v_user::text || '/' || p_id::text;
begin
 -- Та сама межа, що в create_event.
 if private.age_of(v_user) is null then raise exception 'AGE_REQUIRED' using errcode='P0001'; end if;
 select * into v_mark from public.wall_marks w where w.id = p_id;
 if found then
  if v_mark.author_id <> v_user then raise exception 'WALL_INVALID' using errcode='22023'; end if;
  return private.wall_json(v_mark);
 end if;
 -- Поле вводу лишає пробіли по краях і порожній рядок: прибираємо тут.
 select string_agg(btrim(l), E'\n' order by i) into v_text
 from unnest(string_to_array(p_text, E'\n')) with ordinality t(l, i) where btrim(l) <> '';
 if p_id is null or p_kind is null or p_kind not in ('note','drop') or private.wall_text_ok(v_text) is not true
  or char_length(v_detail) > 40 or coalesce(p_latitude not between -90 and 90 or p_longitude not between -180 and 180, true)
  or (p_kind = 'drop') <> (p_place_id is not null) or (p_kind = 'drop') <> (p_stock is not null)
  or p_stock not between 1 and 50 or (p_kind = 'drop' and v_detail is null) then
  raise exception 'WALL_INVALID' using errcode='22023'; end if;
 perform private.assert_clean_text(v_text);
 -- Слово, розірване на два рядки цегли, читається як одне.
 perform private.assert_clean_text(replace(v_text, E'\n', ''));
 perform private.assert_clean_text(v_detail);
 if p_kind = 'drop' then
  select * into v_place from public.places p where p.id = p_place_id and p.owner_id = v_user;
  if not found then raise exception 'NOT_PLACE_OWNER' using errcode='42501'; end if;
  if not gis.st_dwithin(v_place.location, gis.st_setsrid(gis.st_makepoint(p_longitude, p_latitude), 4326)::gis.geography, 300) then
   raise exception 'WALL_TOO_FAR' using errcode='P0001'; end if;
 end if;
 if (select count(*) from public.wall_marks w where w.author_id = v_user and w.expires_at > now()) >= 5 then
  raise exception 'TOO_MANY_WALLS' using errcode='P0001'; end if;
 -- Ліміт бакета один на обидва файли (25 МБ), тож 1 МБ для фото — тут.
 if not exists(select 1 from storage.objects o where o.bucket_id = 'wall-files' and o.name = v_folder || '/photo.jpg'
   and o.metadata->>'mimetype' = 'image/jpeg' and (o.metadata->>'size')::bigint <= 1048576)
  or not exists(select 1 from storage.objects o where o.bucket_id = 'wall-files' and o.name = v_folder || '/wall.map') then
  raise exception 'INVALID_IMAGE' using errcode='22023'; end if;
 insert into public.wall_marks(id, author_id, kind, text, detail, place_id, latitude, longitude, stock)
 values (p_id, v_user, p_kind, v_text, v_detail, p_place_id, p_latitude, p_longitude, p_stock) returning * into v_mark;
 return private.wall_json(v_mark);
end $$;

-- Замок на рядок: рахунок нижче бачить усі забрані, тож stock не перевищать і паралельні запити.
create function private.take_wall_drop(p_id uuid) returns jsonb language plpgsql security definer set search_path='' as $$
declare v_user uuid := private.claimer(); v_mark public.wall_marks;
begin
 select * into v_mark from public.wall_marks w where w.id = p_id and w.kind = 'drop' for update;
 if not found or not private.wall_shown(v_mark) then raise exception 'WALL_GONE' using errcode='P0001'; end if;
 if not exists(select 1 from public.wall_takes t where t.mark_id = p_id and t.user_id = v_user) then
  if (select count(*) from public.wall_takes t where t.mark_id = p_id) >= v_mark.stock then
   raise exception 'DROP_GONE' using errcode='P0001'; end if;
  insert into public.wall_takes(mark_id, user_id) values (p_id, v_user);
 end if;
 return private.wall_json(v_mark);
end $$;

-- Без claimer: стерти своє може й обмежений акаунт. Файли прибирає клієнт через Storage, а не встиг — purge_walls.
create function private.delete_wall_mark(p_id uuid) returns void language plpgsql security definer set search_path='' as $$
begin
 if auth.uid() is null then raise exception 'AUTH_REQUIRED' using errcode='28000'; end if;
 delete from public.wall_marks w where w.id = p_id and w.author_id = auth.uid();
 if not found then raise exception 'WALL_GONE' using errcode='P0001'; end if;
end $$;

-- ---- Скарги: окремий предмет 'wall' — 'user' з порожнім event_id злипався б зі скаргою на саму людину (file_report).
-- Напис зникне за добу, тож його слова — в details, як текст повідомлення.

alter table public.reports add column wall_mark_id uuid references public.wall_marks(id) on delete set null;
create index reports_wall_mark_idx on public.reports(wall_mark_id);
alter table public.reports drop constraint reports_subject_type_check;
alter table public.reports add constraint reports_subject_type_check check (subject_type in ('event','user','rating','wall'));

create function private.report_wall_mark(p_id uuid, p_reason text, p_details text) returns uuid
language plpgsql security definer set search_path='' as $$
declare v_user uuid := auth.uid(); v_mark public.wall_marks; v_id uuid;
begin
 if v_user is null then raise exception 'AUTH_REQUIRED' using errcode='28000'; end if;
 -- Той самий замок і ліміт, що в file_report: 10 скарг на годину разом.
 perform pg_catalog.pg_advisory_xact_lock(pg_catalog.hashtextextended('rl:'||v_user::text,0));
 if not private.account_active(v_user) then raise exception 'ACCOUNT_RESTRICTED' using errcode='42501'; end if;
 if p_reason is null or p_reason not in ('minors','safety','harassment','scam','spam','other') then
  raise exception 'INVALID_REASON' using errcode='22023'; end if;
 select * into v_mark from public.wall_marks w where w.id = p_id;
 if not found or not private.wall_shown(v_mark) then raise exception 'WALL_GONE' using errcode='P0001'; end if;
 if v_mark.author_id = v_user then raise exception 'CANNOT_REPORT_SELF' using errcode='P0001'; end if;
 select r.id into v_id from public.reports r
 where r.reporter_id = v_user and r.wall_mark_id = p_id and r.status in ('new','reviewing');
 if v_id is not null then return v_id; end if;
 if (select count(*) from public.reports r where r.reporter_id = v_user and r.created_at > now() - interval '1 hour') >= 10 then
  raise exception 'TOO_MANY_REPORTS' using errcode='P0001'; end if;
 insert into public.reports(reporter_id, subject_type, subject_user_id, wall_mark_id, reason, details)
 values (v_user, 'wall', v_mark.author_id, p_id, p_reason,
  concat_ws(E'\n', left(nullif(btrim(p_details),''), 1800), 'Стіна: ' || replace(v_mark.text, E'\n', ' / '), v_mark.detail))
 returning id into v_id;
 return v_id;
end $$;

-- Тіло — з 20260923100100, додано гілку wall_mark_id.
create or replace function private.on_report_filed() returns trigger
language plpgsql security definer set search_path='' as $$
declare v_count integer;
begin
 if new.subject_type='event' and new.event_id is not null then
  select count(distinct r.reporter_id) into v_count from public.reports r join auth.users u on u.id=r.reporter_id
   where r.subject_type='event' and r.event_id=new.event_id and r.status in ('new','reviewing')
   and u.created_at <= now()-interval '3 days' and private.account_active(r.reporter_id);
  if v_count >= 3 then
   update public.events set status='hidden', updated_at=now() where id=new.event_id and status='published';
  end if;
 elsif new.message_id is not null then
  select count(distinct r.reporter_id) into v_count from public.reports r join auth.users u on u.id=r.reporter_id
   where r.message_id=new.message_id and r.status in ('new','reviewing')
   and u.created_at <= now()-interval '3 days' and private.account_active(r.reporter_id);
  if v_count >= 3 then
   update public.event_messages set hidden_at=now() where id=new.message_id and hidden_at is null;
  end if;
 elsif new.wall_mark_id is not null then
  select count(distinct r.reporter_id) into v_count from public.reports r join auth.users u on u.id=r.reporter_id
   where r.wall_mark_id=new.wall_mark_id and r.status in ('new','reviewing')
   and u.created_at <= now()-interval '3 days' and private.account_active(r.reporter_id);
  if v_count >= 3 then
   update public.wall_marks set hidden_at=now() where id=new.wall_mark_id and hidden_at is null;
  end if;
 end if;
 return new;
end $$;

-- ---- Доба минула

-- Файл без напису: прострочений, стертий автором або завантажений, та так і не опублікований (на публікацію — година).
-- ponytail: як delete_my_account — зникає рядок Storage, і файл більше не віддається, але байти в S3 лишаються сиротами;
-- прибрати й їх може лише Storage API (Edge Function з ключем service role).
create function private.purge_walls() returns integer language plpgsql security definer set search_path='' as $$
declare v_files integer;
begin
 delete from public.wall_marks w where w.expires_at <= now();
 perform pg_catalog.set_config('storage.allow_delete_query','true',true);
 delete from storage.objects o where o.bucket_id = 'wall-files' and o.created_at < now() - interval '1 hour'
  and not exists(select 1 from public.wall_marks w where o.name in (w.photo_path, w.map_path));
 get diagnostics v_files = row_count;
 return v_files;
end $$;
do $$ begin
 if exists (select 1 from pg_extension where extname = 'pg_cron') then
  execute $cron$select cron.schedule('purge-walls', '*/10 * * * *', 'select private.purge_walls()')$cron$;
 end if;
end $$;

-- Тіло — з 20261125170000, додано wall-files. Рядки wall_marks і wall_takes прибирає каскад.
create or replace function private.delete_my_account() returns void
language plpgsql security definer set search_path='' as $$
declare v_user uuid := auth.uid();
begin
 if v_user is null then raise exception 'AUTH_REQUIRED' using errcode='28000'; end if;
 perform private.prepare_account_deletion(v_user);
 perform pg_catalog.set_config('storage.allow_delete_query','true',true);
 delete from storage.objects where bucket_id in ('event-images','event-videos','wall-files') and name like v_user::text || '/%';
 delete from auth.users where id=v_user;
end $$;

-- ---- Обгортки для PostgREST

create function public.walls_near(p_lat double precision, p_lon double precision) returns jsonb language sql stable set search_path='' as $$
 select private.walls_near(p_lat, p_lon);
$$;
create function public.wall_mark(p_id uuid) returns jsonb language sql stable set search_path='' as $$ select private.wall_mark(p_id); $$;
create function public.create_wall_mark(p_id uuid, p_kind text, p_text text, p_detail text, p_latitude double precision,
 p_longitude double precision, p_stock integer default null, p_place_id uuid default null) returns jsonb
language sql set search_path='' as $$
 select private.create_wall_mark(p_id, p_kind, p_text, p_detail, p_latitude, p_longitude, p_stock, p_place_id);
$$;
create function public.take_wall_drop(p_id uuid) returns jsonb language sql set search_path='' as $$ select private.take_wall_drop(p_id); $$;
create function public.delete_wall_mark(p_id uuid) returns void language sql set search_path='' as $$ select private.delete_wall_mark(p_id); $$;
create function public.report_wall_mark(p_id uuid, p_reason text, p_details text default null) returns uuid language sql set search_path='' as $$
 select private.report_wall_mark(p_id, p_reason, p_details);
$$;

revoke all on function private.wall_text_ok(text), private.can_upload_wall(text), private.wall_shown(public.wall_marks),
 private.wall_json(public.wall_marks), private.walls_near(double precision,double precision), private.wall_mark(uuid),
 private.create_wall_mark(uuid,text,text,text,double precision,double precision,integer,uuid), private.take_wall_drop(uuid),
 private.delete_wall_mark(uuid), private.report_wall_mark(uuid,text,text), private.purge_walls(),
 public.walls_near(double precision,double precision), public.wall_mark(uuid),
 public.create_wall_mark(uuid,text,text,text,double precision,double precision,integer,uuid), public.take_wall_drop(uuid),
 public.delete_wall_mark(uuid), public.report_wall_mark(uuid,text,text)
 from public, anon, authenticated;
grant execute on function private.walls_near(double precision,double precision), private.wall_mark(uuid),
 public.walls_near(double precision,double precision), public.wall_mark(uuid) to anon, authenticated;
grant execute on function private.can_upload_wall(text),
 private.create_wall_mark(uuid,text,text,text,double precision,double precision,integer,uuid), private.take_wall_drop(uuid),
 private.delete_wall_mark(uuid), private.report_wall_mark(uuid,text,text),
 public.create_wall_mark(uuid,text,text,text,double precision,double precision,integer,uuid), public.take_wall_drop(uuid),
 public.delete_wall_mark(uuid), public.report_wall_mark(uuid,text,text) to authenticated;

-- ---- Свої заклади біля стіни: де людина може сховати подарунок. 300 м — та сама межа, що в create_wall_mark.

create function private.my_wall_places(p_lat double precision, p_lon double precision) returns jsonb
language sql stable security definer set search_path='' as $$
 select coalesce(jsonb_agg(jsonb_build_object('id',x.id,'name',x.name) order by x.far), '[]'::jsonb)
 from (select p.id, p.name, gis.st_distance(p.location, c.point) as far from public.places p,
        (select gis.st_setsrid(gis.st_makepoint(p_lon, p_lat), 4326)::gis.geography as point) c
       where p.owner_id = auth.uid() and gis.st_dwithin(p.location, c.point, 300)
       order by far limit 10) x;
$$;
create function public.my_wall_places(p_lat double precision, p_lon double precision) returns jsonb language sql stable set search_path='' as $$
 select private.my_wall_places(p_lat, p_lon);
$$;
revoke all on function private.my_wall_places(double precision,double precision), public.my_wall_places(double precision,double precision)
 from public, anon, authenticated;
grant execute on function private.my_wall_places(double precision,double precision), public.my_wall_places(double precision,double precision)
 to authenticated;
