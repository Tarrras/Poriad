-- Запускати адміністратором бази. Усе відкочується. Картка місця (20261227120000): коли її видно, що не можна
-- записати, що бачить гість, що лишає щоденний імпорт і скільки подій вона обіцяє.
begin;

insert into public.places(id,name,city,address,latitude,longitude,source,genre,kind,about,price,hours,link,phone,checked_at,until)
select ('00000000-0000-4000-8000-0000000ca0'||n)::uuid, name, city, 'Buoy, '||n, -44.1-n::int*0.01, -34.1, 'manual', genre, kind,
 case when about is not null then jsonb_build_array(jsonb_build_object('text',about),
  jsonb_build_object('text','Сьогодні ще турнір.','until',(now() at time zone 'Europe/Kyiv')::date),
  jsonb_build_object('text','Зараз набір.','now',true),
  jsonb_build_object('text','Вчора був турнір.','now',true,'until',(now() at time zone 'Europe/Kyiv')::date-1)) end, price, hours, link, phone,
 (now() at time zone 'Europe/Kyiv')::date - age, (now() at time zone 'Europe/Kyiv')::date + until
from (values
 ('01','Зал','Тестоград','sport','скеледром','Полазити.','від 100 грн','щодня','https://example.invalid/a','+380000000000',0,null::int),
 ('02','Рівно 120','Тестоград','games','клуб','Пограти.',null,null,null,null,120,0),
 ('03','Прострочена','Тестоград','sport','зал','Х.',null,null,null,null,121,null),
 ('04','Сезон минув','Тестоград','sport','ковзанка','Х.',null,null,null,null,1,-1),
 ('05','Інше місто','Іншоград','sport','зал','Х.',null,null,null,null,1,null),
 ('06','Без картки','Тестоград',null,null,null,null,null,null,null,null,null)
) t(n,name,city,genre,kind,about,price,hours,link,phone,age,until);

-- Дві події закладу 01 і дві, яких «Що тут» не показує: скасована й лише за посиланням.
select set_config('test.u',gen_random_uuid()::text,true);
insert into auth.users(id,email,raw_user_meta_data)
values (current_setting('test.u')::uuid,'poruch-card-'||current_setting('test.u')||'@example.invalid',jsonb_build_object('display_name','C','birth_date','1990-01-01'));
insert into public.events(id,organizer_id,title,description,category,city,address,latitude,longitude,starts_at,ends_at,time_zone,capacity,status,link_only)
select gen_random_uuid(),current_setting('test.u')::uuid,title,'Test description','sport','Тестоград','Buoy, 01',-44.11,-34.1,now()+shift,now()+shift+interval '2 hours','UTC',10,status,link_only
from (values ('Турнір','published',interval '1 day',false),('Ще турнір','published',interval '9 days',false),('Скасований','cancelled',interval '1 day',false),
 ('Для своїх','published',interval '1 day',true)) t(title,status,shift,link_only);
update public.events set place_id='00000000-0000-4000-8000-0000000ca001' where organizer_id=current_setting('test.u')::uuid;

set local role anon;
select set_config('request.jwt.claim.sub','',true);
do $$
declare v jsonb := public.place_cards('Тестоград'); c jsonb; v_hall uuid := '00000000-0000-4000-8000-0000000ca001';
begin
 assert (select array_agg(x->>'name' order by x->>'name') from jsonb_array_elements(v) x) = array['Зал','Рівно 120'],'only fresh cards of the city: '||v::text;
 select x into c from jsonb_array_elements(v) x where x->>'id' = v_hall::text;
 assert c->>'genre'='sport' and c->>'kind'='скеледром' and c->>'about'=E'Полазити.\n\nСьогодні ще турнір.' and c->>'now'='Зараз набір.' and c->>'price'='від 100 грн'
  and c->>'hours'='щодня' and c->>'link'='https://example.invalid/a' and c->>'phone'='+380000000000' and c->>'address'='Buoy, 01','every field';
 assert (c->>'checked_at')::date = (now() at time zone 'Europe/Kyiv')::date,'the date of the proof';
 assert (c->>'upcoming')::int = 2 and (c->>'upcoming')::int = jsonb_array_length(public.place_events(v_hall, p_cinema => true)),'as many events as the place shows: '||(c->>'upcoming');
 assert public.place_cards('Ніде') = '[]'::jsonb and public.place_cards(null) = '[]'::jsonb,'no cards is an empty list';
 assert (select public.place_card(p) is null from public.places p where p.id='00000000-0000-4000-8000-0000000ca003'),'the site sees the same rule';
 assert (select public.place_card(p)->>'kind' = 'скеледром' from public.places p where p.id=v_hall),'and the same card';
 begin update public.places set kind='зламано' where id=v_hall; raise exception 'anon wrote a card'; exception when insufficient_privilege then null; end;
end $$;
reset role;

do $$
declare v_hall uuid := '00000000-0000-4000-8000-0000000ca001'; v_bare uuid := '00000000-0000-4000-8000-0000000ca006'; v_sql text;
begin
 foreach v_sql in array array[
  format('update public.places set kind=%L where id=%L','зал',v_bare),
  format('update public.places set about=null where id=%L',v_hall),
  format('update public.places set about=%L where id=%L','[]',v_hall),
  format('update public.places set about=%L where id=%L','"текст"',v_hall),
  format('update public.places set price=%L where id=%L','100 грн',v_bare),
  format('update public.places set link=%L where id=%L','http://example.invalid',v_hall),
  format('update public.places set phone=%L where id=%L','0671234567',v_hall),
  format('update public.places set genre=%L where id=%L','padel',v_hall)
 ] loop
  begin execute v_sql; raise exception 'accepted: %',v_sql; exception when check_violation then null; end;
 end loop;
 -- Щоденний імпорт (`tools/ingest/emit.py`, places_sql) пише в ту саму точку: картка лишається.
 insert into public.places(name,city,address,latitude,longitude,source) values ('Зал','Тестоград','Buoy, 01',-44.11,-34.1,'manual')
 on conflict (latitude,longitude) do update set name=excluded.name, city=excluded.city, address=excluded.address, source=excluded.source, updated_at=now();
 assert (select kind='скеледром' and checked_at is not null from public.places where id=v_hall),'the import keeps the card';
end $$;
rollback;
