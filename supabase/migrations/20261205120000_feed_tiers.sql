-- Порядок видачі задає сервер: щабель 0 — закріплена (private.event_pins), 1 — подія, яку організатор створив у «Поряд»
-- (origin = 'community', зокрема без запису, що віддається як 'partner'), 2 — афіша з імпорту. Усередині щабля клієнти
-- ранжують як раніше (смак, час). Щабель — 16-та позиція індексу: щоб змінити порядок, досить SQL, без збірок.
-- 15-та позиція (1 у закріпленої) лишається для збірок до цієї зміни.

-- Заміни — одним execute: проміжне визначення без `pinned` Postgres не прийме.
create function pg_temp.rewrite(p_fn regprocedure, p_from text[], p_to text[]) returns void language plpgsql as $$
declare v_def text := pg_get_functiondef(p_fn); v_new text;
begin
 for i in 1 .. array_length(p_from, 1) loop
  v_new := replace(v_def, p_from[i], p_to[i]);
  if v_new = v_def then raise exception 'feed_tiers: % has no «%»', p_fn, p_from[i]; end if;
  v_def := v_new;
 end loop;
 execute v_def;
end $$;

select pg_temp.rewrite('private.discover_index(double precision,double precision,double precision,double precision,text,timestamptz,timestamptz,text,boolean,integer,integer,boolean)'::regprocedure,
 array[E'private.is_pinned(e.id) as pinned\n  from public.events e',
       'row_number() over (order by not r.pinned, r.category = ''cinema'',',
       E'     case when p.pinned then 1 end\n   ) order by p.rank)'],
 array[E'case when private.is_pinned(e.id) then 0 when e.origin = ''community'' then 1 else 2 end as tier\n  from public.events e',
       'row_number() over (order by r.tier, r.category = ''cinema'',',
       E'     case when p.tier = 0 then 1 end,\n     p.tier\n   ) order by p.rank)']);
