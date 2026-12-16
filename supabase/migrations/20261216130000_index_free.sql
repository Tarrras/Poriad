-- «Безкоштовно» — 18-та позиція індексу (1 або null). Панель дня на головній чесно рахує «17 безкоштовних
-- сьогодні» з усього індексу, а не з кількох завантажених карток. Те саме правило, що в застосунку
-- (`Event.isFreeToAttend`): афіша з is_free або кімната без ціни, що не «Йдемо разом» на чужу подію.
-- Після `20261216120000_index_minutes`. Збірки до цієї зміни зайвої позиції не читають.

create function pg_temp.rewrite(p_fn regprocedure, p_from text[], p_to text[]) returns void language plpgsql as $$
declare v_def text := pg_get_functiondef(p_fn); v_new text;
begin
 for i in 1 .. array_length(p_from, 1) loop
  v_new := replace(v_def, p_from[i], p_to[i]);
  if v_new = v_def then raise exception 'index_free: % has no «%»', p_fn, p_from[i]; end if;
  v_def := v_new;
 end loop;
 execute v_def;
end $$;

select pg_temp.rewrite('private.discover_index(double precision,double precision,double precision,double precision,text,timestamptz,timestamptz,text,boolean,integer,integer,boolean)'::regprocedure,
 array['e.capacity, e.source_id, e.place_id, e.ends_at,',
       E'     (extract(epoch from p.ends_at - p.starts_at) / 60)::integer\n   ) order by p.rank)'],
 array[E'e.capacity, e.source_id, e.place_id, e.ends_at,\n         coalesce(e.is_free, false) or (e.origin = ''community'' and e.companion_of is null and coalesce(e.price_min, 0) <= 0) as free,',
       E'     (extract(epoch from p.ends_at - p.starts_at) / 60)::integer,\n     case when p.free then 1 end\n   ) order by p.rank)']);
