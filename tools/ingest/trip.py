"""«Куди завгодно»: які події взагалі питати «чи варте це дороги» і в якому порядку (саме питання — `agent.trip`)."""
from __future__ import annotations

import datetime as dt
import itertools

from . import normalize

WEEKENDS = 4


def _weekend(moment: dt.datetime) -> tuple[dt.date, dt.datetime]:
    """(субота вихідних, київський час події). Неділя належить до вчорашньої суботи."""
    local = moment.astimezone(normalize.zone("Europe/Kyiv"))
    return local.date() - dt.timedelta(days=(local.weekday() - 5) % 7), local


def fits(item, now: dt.datetime) -> bool:
    """Подія чотирьох найближчих вихідних, на яку встигає приїжджий: сб 11:00 – нд 14:00, не дитяча, не кіно, не 18+."""
    saturday, local = _weekend(item.starts_at)
    today = now.astimezone(normalize.zone("Europe/Kyiv")).date()
    first = today + dt.timedelta(days=(5 - today.weekday()) % 7)        # з неділі — вже наступна субота
    from_saturday = local.replace(tzinfo=None) - dt.datetime.combine(saturday, dt.time())
    return (first <= saturday < first + dt.timedelta(weeks=WEEKENDS)
            and dt.timedelta(hours=11) <= from_saturday <= dt.timedelta(hours=38)      # нд 14:00
            and item.category not in ("kids", "cinema") and "(18+)" not in item.title)


def spread(items) -> list:
    """По черзі з кожних вихідних: ліміт нових за прогін не має зʼїдатись самими ближніми."""
    ordered = sorted(items, key=lambda i: i.starts_at)
    weekends = [list(group) for _, group in itertools.groupby(ordered, key=lambda i: _weekend(i.starts_at)[0])]
    return [item for turn in itertools.zip_longest(*weekends) for item in turn if item is not None]
