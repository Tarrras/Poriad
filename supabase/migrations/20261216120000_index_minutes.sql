-- Тривалість у хвилинах — 17-та позиція індексу. Мапа гасить те, що закінчиться раніше, ніж людина встигне
-- («Встигнути з»), а кінця індекс досі не знав. Хвилини, а не ISO-час: на кожен рядок кілька байтів замість тридцяти.
-- Збірки до цієї зміни зайвої позиції не читають.

create function pg_temp.rewrite(p_fn regprocedure, p_from text[], p_to text[]) returns void language plpgsql as $$
declare v_def text := pg_get_functiondef(p_fn); v_new text;
begin
 for i in 1 .. array_length(p_from, 1) loop
  v_new := replace(v_def, p_from[i], p_to[i]);
  if v_new = v_def then raise exception 'index_minutes: % has no «%»', p_fn, p_from[i]; end if;
  v_def := v_new;
 end loop;
 execute v_def;
end $$;

select pg_temp.rewrite('private.discover_index(double precision,double precision,double precision,double precision,text,timestamptz,timestamptz,text,boolean,integer,integer,boolean)'::regprocedure,
 array['e.capacity, e.source_id, e.place_id,',
       E'     p.tier\n   ) order by p.rank)'],
 array['e.capacity, e.source_id, e.place_id, e.ends_at,',
       E'     p.tier,\n     (extract(epoch from p.ends_at - p.starts_at) / 60)::integer\n   ) order by p.rank)']);
