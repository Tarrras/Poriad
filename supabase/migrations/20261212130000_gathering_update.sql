-- «Зберемо — проведемо», уточнення контракту update_event (docs/gathering.md, «RPC»): p_gather_min null — поріг не
-- міняється (і p_gather_by ігнорується), 0 — прибрати, число від 2 — лише разом з p_gather_by (інакше GATHER_INVALID).

create function pg_temp.rewrite(p_fn regprocedure, p_from text, p_to text) returns void language plpgsql as $$
declare v_def text := pg_get_functiondef(p_fn); v_new text := replace(v_def, p_from, p_to);
begin
 if v_new = v_def then raise exception 'gathering_update: % has no «%»', p_fn, p_from; end if;
 execute v_new;
end $$;

select pg_temp.rewrite('private.update_event(uuid,text,text,text,text,text,double precision,double precision,timestamptz,timestamptz,text,integer,text,integer,integer,boolean,text,jsonb,integer,boolean,text,boolean,text,text,boolean,boolean,integer,timestamptz)'::regprocedure,
 E' v_gmin := case when p_gather_min = 0 then null else coalesce(p_gather_min, v_existing.gather_min) end;\n'
 || E' v_gby := case when p_gather_min = 0 then null else coalesce(p_gather_by, v_existing.gather_by) end;\n',
 E' if p_gather_min <> 0 and p_gather_by is null then raise exception ''GATHER_INVALID'' using errcode=''22023''; end if;\n'
 || E' v_gmin := case when p_gather_min is null then v_existing.gather_min when p_gather_min = 0 then null else p_gather_min end;\n'
 || E' v_gby := case when p_gather_min is null then v_existing.gather_by when p_gather_min = 0 then null else p_gather_by end;\n');
