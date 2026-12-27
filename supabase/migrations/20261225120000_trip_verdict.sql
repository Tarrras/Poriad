-- «Куди завгодно»: чи варта подія дороги з іншого міста (2 — так, 1 — якщо вже там, 0 — ні) і речення «Чому варто» для
-- двійок. Пише конвеєр окремим оновленням (emit.trips_sql); порожньо — ще не питали. Клієнтам колонки не видаємо:
-- табличного select у anon і authenticated нема (20260917100300), колонкового гранту тут не додаємо.
alter table public.events
 add column if not exists trip smallint constraint events_trip_level check (trip is null or trip between 0 and 2),
 add column if not exists trip_why text constraint events_trip_why_length check (trip_why is null or char_length(trip_why) between 1 and 160);
