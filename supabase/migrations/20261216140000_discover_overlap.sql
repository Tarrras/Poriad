-- Фільтр дат мапи («Сьогодні», «Завтра», «Вихідні») — перетин із вікном, як чипи дня на головній (`HomeRules.dayKey`):
-- подія потрапляє у вікно, якщо почалась до його кінця й закінчується після його початку. Досі вікно питало лише про
-- початок, і виставка, що йде з листопада, зникала з мапи «Сьогодні», поки головна рахувала її в «1 подія сьогодні».
-- Кіносеанс — окремий рядок зі своїм часом, а що вже почалось, і так ховає `is_listed`. Сайт шле лише `p_to`, тож для
-- нього нічого не змінилось. Застосункам нова збірка не потрібна.

create function pg_temp.rewrite(p_fn regprocedure, p_from text, p_to text) returns void language plpgsql as $$
declare v_def text := pg_get_functiondef(p_fn); v_new text := replace(v_def, p_from, p_to);
begin
 if v_new = v_def then raise exception 'discover_overlap: % has no «%»', p_fn, p_from; end if;
 execute v_new;
end $$;

select pg_temp.rewrite('private.discover_index(double precision,double precision,double precision,double precision,text,timestamptz,timestamptz,text,boolean,integer,integer,boolean)'::regprocedure,
 'and (p_from is null or e.starts_at >= p_from) and (p_to is null or e.starts_at < p_to)',
 'and (p_from is null or e.ends_at > p_from) and (p_to is null or e.starts_at < p_to)');
