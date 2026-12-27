"""Розбір публічного розкладу УЗ (www.uz.gov.ua/passengers/timetable). Без мережі: на вході готовий HTML."""
from __future__ import annotations

import calendar
import datetime as dt
import html as htmllib
import re
from dataclasses import dataclass, replace
from zoneinfo import ZoneInfo

KYIV = ZoneInfo("Europe/Kyiv")
_WEEKDAYS = "пн вт ср чт пт сб нд".split()
_WD = "(?:" + "|".join(_WEEKDAYS) + ")"
# Один відрізок запису (між «;»): дати або «з дати», режим, «крім», «додатково».
_SEGMENT = re.compile(
    r"(?P<base>з [\d/]+|[\d/–, ]*?) *"
    rf"(?P<mode>щоденно|по парних|по непарних|по {_WD}(?:, ?{_WD})*)?"
    r"(?:, крім (?P<exc>.+?))?(?:, додатково (?P<add>.+))?")
_NOTE = re.compile(r"(?:курсує зі змінами|відмінено) (.+)")
_DATE = re.compile(r"(\d{1,2})(?:/(\d{1,2})(?:/(\d{4}))?)?")


@dataclass(frozen=True)
class Row:
    train_id: int
    number: str
    fast: bool
    periodicity: str
    station: str
    to_station: str
    departs: dt.time
    arrives: dt.time


@dataclass(frozen=True)
class Stop:
    station: str
    arrives: dt.time | None
    departs: dt.time | None


@dataclass(frozen=True)
class Run:
    departs_at: dt.datetime
    arrives_at: dt.datetime
    number: str
    fast: bool


class UnknownPeriodicity(ValueError):
    pass


def _table_rows(html: str):
    """Рядки таблиць: (сирий HTML рядка, тексти клітинок). Закоментовані клітинки відкидаються."""
    for raw in re.findall(r"<tr[^>]*>(.*?)</tr>", re.sub(r"<!--.*?-->", "", html, flags=re.S), re.S):
        yield raw, [" ".join(htmllib.unescape(re.sub(r"<[^>]+>", " ", cell)).split())
                    for cell in re.findall(r"<td[^>]*>(.*?)</td>", raw, re.S)]


def _time(text: str) -> dt.time | None:
    return dt.time.fromisoformat(text) if text else None


def parse_rows(html: str) -> list[Row]:
    """Рядки сторінки напрямку: посилання на потяг і дев'ять клітинок."""
    rows = []
    for raw, cells in _table_rows(html):
        train = re.search(r"\?ntrain=(\d+)", raw)
        if train:
            if len(cells) != 9:
                raise ValueError(f"у рядку потяга {len(cells)} клітинок замість 9: розмітка змінилась")
            rows.append(Row(int(train[1]), cells[0].split()[0], "ІНТЕРСІТІ" in cells[0], cells[2], cells[3], cells[6],
                            dt.time.fromisoformat(cells[5]), dt.time.fromisoformat(cells[7])))
    return rows


def parse_stops(html: str) -> list[Stop]:
    """Зупинки зі сторінки потяга, від першої станції."""
    return [Stop(cells[0], _time(cells[1]), _time(cells[2]))
            for raw, cells in _table_rows(html) if "by_station=1" in raw and len(cells) == 3]


def day_offset(stops: list[Stop], station: str, arriving: bool = False) -> int:
    """Скільки разів минає північ, доки потяг не відправиться зі станції (arriving — доки не прибуде на неї)."""
    days, last = 0, dt.time.min
    for stop in stops:
        for moment, is_arrival in ((stop.arrives, True), (stop.departs, False)):
            if moment is not None:
                days += moment < last
                last = moment
            if stop.station == station and is_arrival == arriving:
                return days
    raise ValueError(f"станції «{station}» нема серед зупинок потяга")


def _date(token: str, first: dt.date, right: dt.date | None) -> dt.date:
    """Дата без року (чи місяця) бере його в сусіда праворуч, а без сусіда — найближчий до first.
    Список іде за часом: дата, що виходить пізнішою за сусіда, належить до попереднього місяця (сам день) чи року."""
    match = _DATE.fullmatch(token.strip())
    if not match:
        raise ValueError(token)
    day, month, year = (int(x) if x else None for x in match.groups())
    if year:
        return dt.date(year, month, day)
    if right:
        if month:
            return dt.date(right.year - ((month, day) > (right.month, right.day)), month, day)
        if day > right.day:
            right = right.replace(day=1) - dt.timedelta(1)
        return dt.date(right.year, right.month, day)
    if not month:
        raise ValueError(token)
    # ±4 роки, а не ±1: 29/02 буває лише у високосному.
    years = range(first.year - 4, first.year + 5)
    return min((dt.date(y, month, day) for y in years if day <= calendar.monthrange(y, month)[1]),
               key=lambda date: abs(date - first))


def _ranges(text: str, first: dt.date, right: dt.date | None = None):
    """«26, 30/12/2026», «13–31/12» → [(початок, кінець)] і найлівіша дата для сусіда ліворуч."""
    found = []
    for item in reversed(text.split(",")):
        ends = item.split("–")
        if len(ends) > 2:
            raise ValueError(item)
        end = right = _date(ends[-1], first, right)
        if len(ends) == 2:
            right = _date(ends[0], first, right)
            if right > end:
                raise ValueError(item)
        found.append((right, end))
    return found, right


def _within(day: dt.date, ranges) -> bool:
    return any(start <= day <= end for start, end in ranges)


def run_days(periodicity: str, first: dt.date, last: dt.date) -> set[dt.date]:
    """Дні відправлення з ПЕРШОЇ станції потяга в межах [first, last]."""
    window = [first + dt.timedelta(n) for n in range((last - first).days + 1)]
    main, *notes = " ".join(periodicity.split()).replace("-", "–").split("*")
    days: set[dt.date] = set()
    right = None
    try:
        segments = [s.strip() for s in main.split(";") if s.strip()]
        if not segments:
            raise ValueError("порожній запис")
        # Справа наліво: рік часто стоїть лише в останній даті всього списку.
        for segment in reversed(segments):
            match = _SEGMENT.fullmatch(segment)
            if not match or not (match["base"] or match["mode"]):
                raise ValueError(segment)
            base, mode = match["base"], match["mode"] or ""
            since = base.startswith("з ")
            ranges = []
            if base:
                ranges, right = _ranges(base[2:] if since else base, first, right)
            exc_days, exc_weekdays = [], set()
            if match["exc"]:
                words = [w.strip() for w in match["exc"].split(",")]
                exc_weekdays = {_WEEKDAYS.index(w) for w in words if w in _WEEKDAYS}
                dates = ",".join(w for w in words if w not in _WEEKDAYS)
                exc_days = _ranges(dates, first)[0] if dates else []
            added = _ranges(match["add"], first)[0] if match["add"] else []
            weekdays = {_WEEKDAYS.index(w) for w in re.findall(_WD, mode)}
            parity = {"по парних": 0, "по непарних": 1}.get(mode)
            for day in window:
                usual = ((day >= ranges[0][0] if since else not ranges or _within(day, ranges))
                         and (parity is None or day.day % 2 == parity)
                         and (not weekdays or day.weekday() in weekdays)
                         and day.weekday() not in exc_weekdays and not _within(day, exc_days))
                if usual or _within(day, added):
                    days.add(day)
        # «Курсує зі змінами» теж викидає дні: на них у таблиці є окремий рядок зі зміненим розкладом.
        for note in notes:
            match = _NOTE.fullmatch(note.strip())
            if not match:
                raise ValueError(note)
            text = match[1].replace(";", ",").strip(" ,")
            if text.startswith("з "):
                since_day = _date(text[2:], first, None)
                days = {day for day in days if day < since_day}
            else:
                excluded = _ranges(text, first)[0]
                days = {day for day in days if not _within(day, excluded)}
    except ValueError as error:
        raise UnknownPeriodicity(periodicity) from error
    return days


def _at(day: dt.date, time: dt.time) -> dt.datetime:
    """Київський час зі сталим зсувом: різниця двох таких — справжня тривалість і в ніч переведення годинника."""
    local = dt.datetime.combine(day, time, KYIV)
    return local.replace(tzinfo=dt.timezone(local.utcoffset()))


def runs(row: Row, offset: int, arrive_offset: int, first: dt.date, last: dt.date) -> list[Run]:
    """Рейси з виїздом зі станції в межах [first, last]; обидва зсуви — з day_offset."""
    shift = dt.timedelta(offset)
    found = []
    for start in sorted(run_days(row.periodicity, first - shift, last - shift)):
        found.append(Run(_at(start + shift, row.departs), _at(start + dt.timedelta(arrive_offset), row.arrives),
                         row.number, row.fast))
    return found


def merge(runs: list[Run]) -> list[Run]:
    """Один потяг під кількома номерами чи рядками (однакові виїзд і приїзд) — один рейс."""
    merged: dict[tuple, Run] = {}
    for run in runs:
        key = (run.departs_at, run.arrives_at)
        kept = merged.setdefault(key, run)
        if run.fast and not kept.fast:
            merged[key] = replace(kept, fast=True)
    return [merged[key] for key in sorted(merged)]
