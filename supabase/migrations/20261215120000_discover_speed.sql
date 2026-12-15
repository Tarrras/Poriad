-- Швидша мапа (docs/code/how-it-works.md, розділ 2, «Discovery»). Відповідь `discover_events` та сама, менше роботи:
-- допоміжні SQL-функції на кожен рядок не вбудовуються (SET search_path, підзапити) і коштують ~10 мкс кожна.

create function pg_temp.rewrite(p_fn regprocedure, p_from text, p_to text) returns void language plpgsql as $$
declare v_def text := pg_get_functiondef(p_fn); v_new text := replace(v_def, p_from, p_to);
begin
 if v_new = v_def then raise exception 'discover_speed: % has no «%»', p_fn, p_from; end if;
 execute v_new;
end $$;

-- Минулі події (більшість рамки міста) відсіює дешева умова до виклику is_listed: це її ж перша умова.
select pg_temp.rewrite('private.discover_index(double precision,double precision,double precision,double precision,text,timestamptz,timestamptz,text,boolean,integer,integer,boolean)'::regprocedure,
 'where e.status=''published'' and private.is_listed(',
 'where e.status=''published'' and e.ends_at > now() and private.is_listed(');

-- sees_address — раз на рядок і лише для прихованої адреси; is_pinned — лише для подій із event_pins.
select pg_temp.rewrite('private.discover_index(double precision,double precision,double precision,double precision,text,timestamptz,timestamptz,text,boolean,integer,integer,boolean)'::regprocedure,
 'case when private.sees_address(e.id, e.organizer_id, e.address_hidden) then e.latitude end as latitude, case when private.sees_address(e.id, e.organizer_id, e.address_hidden) then e.longitude end as longitude,',
 E'\n         -- Швидкі шляхи: без прихованої адреси її бачать усі, без рядка в event_pins пін неможливий.\n'
 '         case when e.address_hidden then private.sees_address(e.id, e.organizer_id, e.address_hidden) else true end as seen, e.latitude, e.longitude,');
select pg_temp.rewrite('private.discover_index(double precision,double precision,double precision,double precision,text,timestamptz,timestamptz,text,boolean,integer,integer,boolean)'::regprocedure,
 'case when private.is_pinned(e.id) then 0',
 'case when e.id in (select pin.event_id from private.event_pins pin) and private.is_pinned(e.id) then 0');
select pg_temp.rewrite('private.discover_index(double precision,double precision,double precision,double precision,text,timestamptz,timestamptz,text,boolean,integer,integer,boolean)'::regprocedure,
 'p.id, p.latitude, p.longitude, p.category',
 'p.id, case when p.seen then p.latitude end, case when p.seen then p.longitude end, p.category');
