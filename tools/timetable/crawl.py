"""Обхід розкладу УЗ: напрямки між містами поїздок → готові рейси пт–пн на 36 днів. Базу пише переданий `load`."""
from __future__ import annotations

import datetime as dt
import json
import pathlib
import re
import urllib.parse

from tools.ingest import fetch
from tools.timetable import parse

BASE = "https://www.uz.gov.ua/passengers/timetable/"
# Шапка таблиці напрямку є й тоді, коли потягів нема: без неї це не розклад, а щось інше.
MARKER = "Періодичність з початкової станції"
CACHE = pathlib.Path(__file__).parent / "cache"
FARES = pathlib.Path(__file__).parent / "fares.json"
# Звідси назви 16 міст для перевірки цін.
CITIES_SQL = pathlib.Path(__file__).parents[2] / "supabase/migrations/20261225100000_trip_cities.sql"
DAYS = 36                                    # те саме число стоїть у public.check_trips: міняти разом
WEEKEND = {4, 5, 6, 0}                       # пт–пн
EMPTY_FOR = dt.timedelta(days=6)


def page(url: str) -> str:
    response = fetch.get(url, delay=1.5)
    if response.status != 200:
        raise RuntimeError(f"HTTP {response.status}: {response.error or url}")
    return response.body


def stops(train_id: int, cache: pathlib.Path, fetched: set[int], refresh: bool = False) -> list[parse.Stop]:
    """Сторінка потяга, з кешу або з мережі. У кеш лягає лише та, де є зупинки."""
    path = cache / f"train_{train_id}.html"
    if path.exists() and not refresh:
        return parse.parse_stops(path.read_text(encoding="utf-8"))
    html = page(f"{BASE}?ntrain={train_id}&by_id=1")
    found = parse.parse_stops(html)
    if not found:
        raise RuntimeError(f"на сторінці потяга {train_id} нема зупинок")
    cache.mkdir(parents=True, exist_ok=True)
    part = path.with_suffix(".part")
    part.write_text(html, encoding="utf-8")
    part.replace(path)
    fetched.add(train_id)
    return found


def times(train: list[parse.Stop], row: parse.Row) -> tuple[dt.time | None, dt.time | None]:
    """Виїзд і прибуття за сторінкою потяга — на тих самих зупинках, що й у day_offset."""
    return (next((s.departs for s in train if s.station == row.station and s.departs is not None), None),
            next((s.arrives for s in train if s.station == row.to_station and s.arrives is not None), None))


def direction(a: int, b: int, first: dt.date, cache: pathlib.Path, fetched: set[int], name: str,
              report: dict) -> list[parse.Run]:
    query = {"from_station": a, "to_station": b, "select_time": 2, "time_from": "00", "time_to": 24, "by_route": "Пошук"}
    html = page(f"{BASE}?{urllib.parse.urlencode(query)}")
    if MARKER not in html:
        raise RuntimeError("це не сторінка розкладу")
    found = []
    for row in parse.parse_rows(html):
        # Поза try: непрочитана сторінка потяга — провал напрямку, а не пропуск рядка.
        train = stops(row.train_id, cache, fetched)
        # Зсув доби беремо з кешу, а години — зі свіжого напрямку: розійшлись — кеш застарів.
        if times(train, row) != (row.departs, row.arrives) and row.train_id not in fetched:
            train = stops(row.train_id, cache, fetched, refresh=True)
        try:
            if times(train, row) != (row.departs, row.arrives):
                departs, arrives = (f"{t:%H:%M}" if t else "—" for t in times(train, row))
                raise ValueError(f"«{row.station}» → «{row.to_station}»: напрямок {row.departs:%H:%M} → "
                                 f"{row.arrives:%H:%M}, сторінка потяга {departs} → {arrives}")
            runs = parse.runs(row, parse.day_offset(train, row.station),
                              parse.day_offset(train, row.to_station, arriving=True),
                              first, first + dt.timedelta(DAYS))
            if any(run.arrives_at <= run.departs_at for run in runs):
                raise ValueError("прибуття не пізніше виїзду")
        except ValueError as error:          # і UnknownPeriodicity
            unknown = isinstance(error, parse.UnknownPeriodicity)
            report["skipped_rows"].append({"direction": name, "train": row.number, "train_id": row.train_id,
                                           "why": f"незрозумілі дні: {error}" if unknown else str(error)})
            if unknown and row.periodicity not in report["unknown"]:
                report["unknown"].append(row.periodicity)
            continue
        found += [run for run in runs if run.departs_at.weekday() in WEEKEND]
    return found


def crawl(cities: dict[str, list[int]], routes: dict[tuple[str, str], tuple[dt.datetime, int]], now: dt.datetime,
          load, *, origin: str | None = None, destination: str | None = None, force: bool = False,
          cache: pathlib.Path = CACHE, log=print) -> dict:
    """`cities` — місто → станції; `routes` — пара → (loaded_at, runs) з бази; `load(a, b, runs, skipped)` → 'loaded' | 'kept'."""
    first = now.astimezone(parse.KYIV).date()
    fetched: set[int] = set()                # сторінки потягів, узяті з мережі в цьому обході
    report = {"directions": 0, "pairs": 0, "runs": 0, "zero_run": [], "skipped_empty": [], "kept": [], "failed": [],
              "errors": {}, "skipped_rows": [], "unknown": []}
    for a, from_stations in cities.items():
        if origin and a != origin:
            continue
        for b, to_stations in cities.items():
            if a == b or (destination and b != destination):
                continue
            name = f"{a} → {b}"
            loaded_at, count = routes.get((a, b), (None, None))
            if not force and count == 0 and now - loaded_at < EMPTY_FOR:
                report["skipped_empty"].append(name)
                continue
            try:
                found, before = [], len(report["skipped_rows"])
                for x in from_stations:
                    for y in to_stations:
                        report["directions"] += 1
                        found += direction(x, y, first, cache, fetched, name, report)
                merged = parse.merge(found)
                result = load(a, b, [{"departs_at": r.departs_at.isoformat(), "arrives_at": r.arrives_at.isoformat(),
                                      "number": r.number, "fast": r.fast} for r in merged],
                              len(report["skipped_rows"]) - before)
            except Exception as error:       # один напрямок не зупиняє решту
                report["failed"].append(name)
                report["errors"][name] = f"{type(error).__name__}: {error}"
                log(f"✗ {name}: {report['errors'][name]}")
                continue
            report["pairs"] += 1
            if result == "kept":
                report["kept"].append(name)
            else:
                report["runs"] += len(merged)
                if not merged:
                    report["zero_run"].append(name)
            log(f"{name}: {len(merged)} {result}")
    for row in report["skipped_rows"]:
        log(f"пропущено потяг {row['train']}, {row['direction']}: {row['why']}")
    return report


def exit_code(report: dict) -> int:
    # 'kept' теж: людина має глянути, доки пара не протухла за 7 діб.
    return 1 if report["failed"] or report["kept"] else 0


def fares(path: pathlib.Path = FARES) -> str:
    """Вміст fares.json для load_fares; зламаний файл падає тут, а не посеред запису."""
    cities = set(re.findall(r"^ \('([^']+)'", CITIES_SQL.read_text(encoding="utf-8"), re.M))
    today = dt.datetime.now(parse.KYIV).date()
    seen = set()
    try:
        found = json.loads(path.read_text(encoding="utf-8"))
        for fare in found:
            if set(fare) != {"a", "b", "fast", "price", "checked"}:
                raise ValueError(f"мають бути лише a, b, fast, price, checked: {fare}")
            a, b, fast, price = fare["a"], fare["b"], fare["fast"], fare["price"]
            if a not in cities or b not in cities:
                raise ValueError(f"нема такого міста: {a} – {b}")
            if a == b:
                raise ValueError(f"те саме місто двічі: {a}")
            if type(fast) is not bool or type(price) is not int or price <= 0:
                raise ValueError(f"fast — true/false, price — ціле понад 0: {fare}")
            if dt.date.fromisoformat(fare["checked"]) > today:
                raise ValueError(f"дата перевірки в майбутньому: {fare['checked']}")
            pair = (frozenset((a, b)), fast)     # порядок міст не важить: load_fares упорядковує сам
            if pair in seen:
                raise ValueError(f"пара повторюється: {a} – {b}, fast={fast}")
            seen.add(pair)
    except (ValueError, TypeError) as error:
        raise SystemExit(f"{path.name}: {error}")
    return json.dumps(found, ensure_ascii=False)
