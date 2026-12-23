-- Лапки в описі «Йдемо разом»: назва афіші часто вже має свої «…», і виходило «на ««Культ знайомств» — …»».
-- Внутрішні стають „…“ — за правописом і як у кабінеті (site/js/kabinet.js, quoted).
-- Міняємо один вираз у чинному тілі, а не копіюємо його: 20261203120000 уже дописала туди link_only.
do $$
declare v_def text := pg_get_functiondef('private.insert_companion(uuid,public.events,timestamptz,text,integer)'::regprocedure);
 v_new text := replace(v_def, '«''||p_parent.title||''»', '«''||translate(p_parent.title,''«»'',''„“'')||''»');
begin
 if v_new = v_def then raise exception 'companion_quotes: insert_companion has another body'; end if;
 execute v_new;
end $$;

-- Уже створені групи: лише назва афіші в описі, примітка людини лишається як є.
update public.events c
set description = replace(c.description, '«'||p.title||'»', '«'||translate(p.title,'«»','„“')||'»')
from public.events p
where p.id = c.companion_of and p.title ~ '[«»]' and strpos(c.description, 'Йдемо разом на «'||p.title||'».') = 1;
