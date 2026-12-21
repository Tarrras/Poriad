"""Сайти організаторів для жанрів, яких бракує в афіші: екскурсії, квізи, розмовні клуби (docs/catalog-taste.md).

Кожен адаптер віддає вузли schema.org Event, далі — звичайний `pipeline._build`. Чому не загальний шлях `jsonld` —
у README імпорту, розділ «Сайти організаторів».
"""
from __future__ import annotations

import datetime as dt
import json
import re
from html import unescape

from . import extract, normalize


def collect(slug: str, source, city: str, *, get, now: dt.datetime) -> tuple[list[dict], dict]:
    """(події, звіт). Збій сторінки-списку — виняток; збій окремої картки — рядок у `detail_errors`."""
    report = {"fetched": 0, "detail_errors": []}
    return _ADAPTERS[slug](source, city, get, now, report), report


def _body(get, url: str, source, report: dict) -> str:
    response = get(url, delay=source.crawl_delay)
    if response.status != 200 or not response.body:
        raise ValueError(f"HTTP {response.status}")
    report["fetched"] += 1
    return response.body


# ---- Цікавий Київ: календар екскурсій -> сторінка екскурсії

_ARTICLE = re.compile(r'<article class="event-item\b.*?</article>', re.S)
_EXCURSION = re.compile(r'href="(https://www\.interesniy\.kiev\.ua/excursion/[^"/]+/)"')
_SESSIONS = re.compile(r"data-event-calendar='([^']*)'")
# Вулиця з номером будинку всередині вільного тексту місця збору: тип перед назвою, тип після назви
# («Контрактова площа, 12») або «Назва, 17» на самому початку.
_STREET = re.compile(
    r"(?<!\w)(?:вул(?:\.|иця)?|просп(?:\.|ект)?|пров(?:\.|улок)?|бул(?:\.|ьвар)?|пл(?:\.|оща)?|узвіз)\s+[^,()]+?,?\s*\d+[\w/-]*"
    r"|[^,()]+?\s(?:вулиця|площа|провулок|проспект|бульвар|узвіз),?\s*\d+[\w/-]*"
    r"|^[^,()\d]+,\s*\d+[\w/-]*", re.I)


def meeting_point(text: str) -> dict:
    """Місце збору екскурсії як Place: вулицю з номером — у streetAddress (її геокодуємо), решту — у назву."""
    text = normalize.clean_text(text)
    m = _STREET.search(text)
    if not m:
        return {"@type": "Place", "name": text}
    street = m.group(0).strip(" ,")
    name = re.sub(r"\s*,\s*(?=,|$)|^\s*,\s*", "", text.replace(m.group(0), "", 1)).strip(" ,.;")
    if name.startswith("(") and name.endswith(")"):
        name = name[1:-1]
    return {"@type": "Place", "name": name,
            "address": {"@type": "PostalAddress", "streetAddress": street}}


def excursion_sessions(page: str, url: str, tz: str) -> list[dict]:
    """Усі сеанси сторінки екскурсії. JSON-LD описує лише найближчий, тож він — шаблон (назва, опис, місце,
    тривалість), а дати й ціни — з `data-event-calendar`."""
    template = next(iter(extract.events_from_html(page)), None)
    found = _SESSIONS.search(page)
    if template is None or found is None:
        raise ValueError("NO_EVENTS")
    first = normalize.parse_datetime(template.get("startDate"), "source", tz)
    last = normalize.parse_datetime(template.get("endDate"), "source", tz)
    length = last - first if first and last and last > first else None
    place = extract.place_of(template)
    where = place.get("address") if isinstance(place.get("address"), str) else place.get("name")
    base = {key: template[key] for key in ("name", "description", "image") if template.get(key)}
    events = []
    for session in json.loads(unescape(found.group(1))):
        day, month, year = (int(x) for x in session["date"].split("-"))
        hour, minute = (int(x) for x in session["time"].split(":"))
        start = dt.datetime(year, month, day, hour, minute, tzinfo=normalize.zone(tz))
        price = (session.get("prices") or {}).get("uah")
        events.append({
            "@type": "Event", **base, "url": url, "startDate": start.isoformat(),
            "endDate": (start + length).isoformat() if length else None,
            "location": meeting_point(where),
            "offers": {"@type": "Offer", "price": price, "priceCurrency": "UAH", "url": url,
                       "availability": "https://schema.org/" + ("SoldOut" if session.get("placeLeft") == 0
                                                                else "InStock")},
        })
    return events


def _interesniy(source, city, get, now, report) -> list[dict]:
    calendar = _body(get, source.listing_urls[city], source, report)
    links = list(dict.fromkeys(m.group(1) for block in _ARTICLE.findall(calendar)
                               for m in [_EXCURSION.search(block)] if m))
    report["detail_links"] = len(links)
    if len(links) > source.max_details:
        report["detail_errors"].append("DETAIL_LIMIT")
    events = []
    for link in links[:source.max_details]:
        try:
            events.extend(excursion_sessions(_body(get, link, source, report), link, source.time_zone))
        except (PermissionError, OSError, ValueError, KeyError, TypeError) as exc:
            report["detail_errors"].append(f"{link}: {exc}")
    return events


# ---- ДеБуде? (Одеса): сторінки тегів

# Тег -> категорія; None — жанр каже словник. Тег сортує події за початком від найдальшої.
DEBUDE_TAGS = {"kviz": "games", "sho-de-koli": "games", "knigarnya-kavyarnya": None}
DEBUDE_PAGES = 4
# `location.name` у розмітці зламаний («Одесі», «Гоґвортсі»); заклад і адреса — з першого речення опису:
# «… відбудеться 22 грудня о 19:00 у TREF Beer Hub (Люстдорфська дорога, 55-3).»
_ANNOUNCED = re.compile(r"відбуд(?:еться|уться)[^.]*?\s(?:у|в)\s+(?:закладі\s+)?([^()]{2,80}?)\s*\(([^()]*\d[^()]*)\)")


def _same_place(organizer: str, phrase: str) -> bool:
    """Організатор і є закладом з опису: «Книгарня-Кав’ярня» ~ «Книгарні-Кав'ярні», «UNIT» ~ «UNIT CAFE»."""
    stems = lambda s: {w[:3] for w in normalize.normalize_name(s).split()}
    return bool(stems(organizer)) and stems(organizer) <= stems(phrase)


def announced_place(raw: dict) -> dict:
    organizer = raw.get("organizer")
    organizer = normalize.clean_text(organizer.get("name")) if isinstance(organizer, dict) else ""
    m = _ANNOUNCED.search(normalize.clean_text(raw.get("description")))
    if not m:
        return {"@type": "Place", "name": organizer}
    venue = organizer if organizer and _same_place(organizer, m.group(1)) else m.group(1).strip()
    return {"@type": "Place", "name": venue,
            "address": {"@type": "PostalAddress", "streetAddress": m.group(2).strip()}}


def _debude(source, city, get, now, report) -> list[dict]:
    today = now.astimezone(normalize.zone(source.time_zone)).date().isoformat()
    events = []
    for tag, category in DEBUDE_TAGS.items():
        url = f"{source.base_url}/tags/{tag}/"
        for page in range(2, DEBUDE_PAGES + 2):
            try:
                body = _body(get, url, source, report)
            except (PermissionError, OSError, ValueError) as exc:
                report["detail_errors"].append(f"{url}: {exc}")
                break
            found = extract.events_from_html(body)
            upcoming = [raw for raw in found if str(raw.get("startDate") or "")[:10] >= today]
            for raw in upcoming:
                raw["location"] = announced_place(raw)
                if category:
                    raw["_poruch_category"] = category
            events.extend(upcoming)
            url = f"{source.base_url}/tags/{tag}/?page={page}"
            if not found or len(upcoming) < len(found) or f"?page={page}" not in body:
                break
    report["valid_empty"] = True                 # у святковий тиждень квізів буває нуль
    return events


# ---- Бібліотека Лесі Українки (Київ): REST The Events Calendar

def _lukl(source, city, get, now, report) -> list[dict]:
    """REST віддає всі майбутні події; сторінка /events/ — лише поточний місяць."""
    url, events = source.listing_urls[city], []
    for _ in range(5):
        data = json.loads(_body(get, url, source, report))
        for e in data.get("events") or []:
            if e.get("all_day") or e.get("hide_from_listings") or not e.get("utc_start_date"):
                continue
            venue = e.get("venue") if isinstance(e.get("venue"), dict) else {}
            # «Київ, бульвар І. Шамо, 2/7», «вул. Олександра Кониського, 83-85,Київ»
            street = ", ".join(part.strip() for part in str(venue.get("address") or "").split(",")
                               if part.strip() and part.strip() != city)
            prices = (e.get("cost_details") or {}).get("values") or []
            events.append({
                "@type": "Event", "name": e.get("title"), "url": e.get("url"),
                "startDate": f"{e['utc_start_date'].replace(' ', 'T')}Z",
                "endDate": f"{e['utc_end_date'].replace(' ', 'T')}Z" if e.get("utc_end_date") else None,
                "description": e.get("description"),
                "image": (e.get("image") or {}).get("url") if isinstance(e.get("image"), dict) else None,
                "location": {"@type": "Place", "name": venue.get("venue") or "",
                             "address": {"@type": "PostalAddress", "streetAddress": street}},
                # Валюта в їхніх налаштуваннях — USD, знак — ₴: ціни на сайті в гривнях.
                "offers": [{"@type": "Offer", "price": price, "priceCurrency": "UAH"} for price in prices],
            })
        url = data.get("next_rest_url")
        if not url:
            break
    report["valid_empty"] = True
    return events


_ADAPTERS = {"interesniy": _interesniy, "debude": _debude, "lukl": _lukl}
