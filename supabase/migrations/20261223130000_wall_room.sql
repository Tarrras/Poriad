-- «Живі стіни»: за стіною подарунка видно справжнє приміщення закладу, тож разом із ним заклад дає фото зсередини
-- (`<uid>/<напис>/room.jpg`, до 2 МБ). Тіла функцій — з 20261223120000, додано лише room.

alter table public.wall_marks add column room_path text
 generated always as (case when kind = 'drop' then author_id::text || '/' || id::text || '/room.jpg' end) stored;

-- 30 файлів: п'ять живих подарунків по три й запас на щойно стерті.
create or replace function private.can_upload_wall(p_name text) returns boolean language sql stable security definer set search_path='' as $$
 select auth.uid() is not null and split_part(p_name,'/',1) = auth.uid()::text
  and p_name ~ '^[0-9a-f-]{36}/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/(photo\.jpg|room\.jpg|wall\.map)$'
  and private.account_active(auth.uid())
  and (select count(*) from storage.objects o where o.bucket_id='wall-files'
   and o.name collate "C" >= auth.uid()::text || '/' and o.name collate "C" < auth.uid()::text || '0') < 30;
$$;

create or replace function private.wall_json(w public.wall_marks) returns jsonb language sql stable security definer set search_path='' as $$
 select jsonb_build_object('id',w.id,'kind',w.kind,'text',w.text,'detail',w.detail,'author_id',w.author_id,
  'author_name',(select p.display_name from public.profiles p where p.id = w.author_id),
  'mine',coalesce(w.author_id = auth.uid(), false),'latitude',w.latitude,'longitude',w.longitude,
  'photo_path',w.photo_path,'map_path',w.map_path,'room_path',w.room_path,'created_at',w.created_at,'expires_at',w.expires_at,
  'left',w.stock - (select count(*)::integer from public.wall_takes t where t.mark_id = w.id),
  'taken',exists(select 1 from public.wall_takes t where t.mark_id = w.id and t.user_id = auth.uid()));
$$;

create or replace function private.create_wall_mark(p_id uuid, p_kind text, p_text text, p_detail text, p_latitude double precision,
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
 -- За стіною має бути справжнє приміщення закладу, а не вигадане.
 if p_kind = 'drop' and not exists(select 1 from storage.objects o where o.bucket_id = 'wall-files' and o.name = v_folder || '/room.jpg'
   and o.metadata->>'mimetype' = 'image/jpeg' and (o.metadata->>'size')::bigint <= 2097152) then
  raise exception 'INVALID_IMAGE' using errcode='22023'; end if;
 insert into public.wall_marks(id, author_id, kind, text, detail, place_id, latitude, longitude, stock)
 values (p_id, v_user, p_kind, v_text, v_detail, p_place_id, p_latitude, p_longitude, p_stock) returning * into v_mark;
 return private.wall_json(v_mark);
end $$;

create or replace function private.purge_walls() returns integer language plpgsql security definer set search_path='' as $$
declare v_files integer;
begin
 delete from public.wall_marks w where w.expires_at <= now();
 perform pg_catalog.set_config('storage.allow_delete_query','true',true);
 delete from storage.objects o where o.bucket_id = 'wall-files' and o.created_at < now() - interval '1 hour'
  and not exists(select 1 from public.wall_marks w where o.name in (w.photo_path, w.map_path, w.room_path));
 get diagnostics v_files = row_count;
 return v_files;
end $$;
