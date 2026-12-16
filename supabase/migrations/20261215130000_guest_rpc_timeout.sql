-- Гостьові RPC переживають холодний старт (docs/code/how-it-works.md, розділ 2, «Discovery»): на малому інстансі
-- перший запит нового з'єднання буває довшим за 3 с — стелю ролі anon. Решта anon-запитів лишається під 3 с.

alter function public.discover_events(double precision,double precision,double precision,double precision,text,timestamptz,timestamptz,text,boolean,integer,integer,boolean) set statement_timeout = '8s';
alter function public.event_details(uuid) set statement_timeout = '8s';
alter function public.event_cards_by_ids(uuid[]) set statement_timeout = '8s';
alter function public.event_safety(uuid) set statement_timeout = '8s';
alter function public.indexed_event_ids(text,timestamptz) set statement_timeout = '8s';
