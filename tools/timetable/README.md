# Розклад потягів і ціни «від»

```sh
caffeinate -i python3 -m tools.timetable --env dev --report /tmp/timetable.json   # усі напрямки
python3 -m tools.timetable --env dev --from Київ        # лише з Києва
python3 -m tools.timetable --env dev --from Київ --to Львів --force   # замінити одну пару, навіть якщо рейсів різко менше
```

`prod` asks for the project ref (`--yes` when there is no terminal) and only with the owner's permission.

## What it does

For every ordered pair of `private.trip_cities` it reads the public timetable
(`www.uz.gov.ua/passengers/timetable`, one request per station pair, 1.5 s apart, `tools.ingest.fetch` for
User-Agent and robots.txt), expands the running days into departures from today to today + 36, keeps Friday–Monday
and calls `private.load_route`. Train pages (`?ntrain=`) give the day offset and are cached in `cache/` forever;
a page is fetched again when its times at the row's stations no longer match the direction table.

- A pair is written only when all its station pages were read; otherwise it is listed in `failed`, keeps its old runs,
  and the exit code is 1.
- A row with unknown running days, or whose stations or times still differ from a fresh train page, is skipped,
  printed and listed in `skipped_rows`. Their number per pair goes to `train_routes.skipped`: while it is above zero,
  `public.check_trips` answers `unknown` instead of calling a missing train gone.
- 36 days (`DAYS` in `crawl.py`) cover the fourth weekend ahead even when the crawl is a week old. `public.check_trips` has
  the same number; change both together.
- `kept` (exit code 1): the pair had 8 or more future runs and the new page has less than half. Check the site, then
  run that pair with `--from`, `--to` and `--force`, before it expires.
- A pair with no runs is not asked again for 6 days (`--force` asks anyway).
- Trips are shown only while `train_routes.loaded_at` is younger than 7 days, so crawl twice a week.

## Fares (`fares.json`)

The sales site has a human check, so a person fills the file; never script `booking.uz.gov.ua`.

1. Open `booking.uz.gov.ua`, search the pair for a date about two weeks ahead.
2. Take the cheapest one-way ticket: separately for Інтерсіті (`"fast": true`) and for other trains (`false`).
3. Add `{"a": "Київ", "b": "Львів", "fast": false, "price": 265, "checked": "РРРР-ММ-ДД"}`. City names are those of
   `private.trip_cities`, in either order; the same two cities and `fast` twice is refused. A bad file stops the crawl
   with the reason.
4. Run the crawl (it reloads the whole file into `private.train_fares`). A price older than 90 days is not shown.

Start with the 15 pairs from Київ: Львів, Одеса, Харків, Дніпро, Вінниця, Івано-Франківськ, Тернопіль, Луцьк, Рівне,
Ужгород, Чернівці, Хмельницький, Житомир, Полтава, Черкаси.
