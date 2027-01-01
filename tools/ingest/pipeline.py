"""Оркестрація: сторінка-список -> нормалізовані події -> SQL.

Стадії з docs/event-ingestion.md, стиснуті до тих, що справді потрібні для джерел рівня B:
    S1 fetch -> S2 extract -> S3 normalize -> S4 venue -> S6 score -> S7 emit
S0 discover читає listing_urls і, за потреби, картки подій. S5 dedupe групує копії одного сеансу:
у базі група — одна подія з пропозицією кожного продавця (docs/event-offers.md).
"""
from __future__ import annotations

import collections
import dataclasses
import datetime as dt
import json
import math
import os
import random
import re
import threading
import uuid

from . import artists, cinema, community, culture, extract, normalize, radar, sites
from .fetch import get
from .sources import Source
from .geocode import Geocoder, looks_like_street
from .geocode import CITY_BBOX
from .venues import CACHE_DIR, VenueIndex

# Простір імен детермінованих UUID: повторний обхід оновлює, а не дублює.
NAMESPACE = uuid.UUID("8b1f0a2e-6d3c-4a5b-9e7f-2c4d6a8b0e13")

QUALITY_FLOOR = 0.55            # той самий поріг, що в private.is_discoverable

# Найдовший прокат, який ще вважаємо подією. Довше — постійна пропозиція (океанаріум, музей),
# де `endDate` — термін дії квитка. Межа евристична: реальні прокати у вибірці до 86 днів,
# постійні від 111. Відсікаємо при імпорті, а не при показі, щоб рядок не спливав у нових запитах.
PERMANENT_RUN = dt.timedelta(days=90)

# Скільки карток із кешу, чий lastmod не змінився, перечитувати для звірки. Різниця означає, що
# lastmod джерела не ловить якусь зміну. Аудит 2026-10-04 (30 карток на місто) показав 10% — ціна
# і наявність квитків; висновок зроблено (див. detail_ttl_days), тож за замовчуванням вимкнено:
# кожен такий запит коштує crawl_delay на найдовшому потоці. Вмикати вручну, коли джерело змінилось.
DETAIL_AUDIT = 0

_CHALLENGE = re.compile(r"Just a moment|cf-chl|cf_chl|captcha|Attention Required", re.I)

# Скільки сторінок каталогу гортати: найбільший каталог закінчується на шостій, вісім дає запас.
CATALOG_PAGES = 8


@dataclasses.dataclass
class Item:
    source_slug: str
    source_uid: str
    event_id: uuid.UUID
    title: str
    description: str
    category: str
    category_how: str
    source_type: str
    city: str
    address: str
    venue_name: str
    venue_display: str | None
    latitude: float | None
    longitude: float | None
    venue_ref: str | None
    venue_how: str | None
    geo_confidence: float
    starts_at: dt.datetime
    ends_at: dt.datetime
    end_declared: bool
    time_zone: str
    image_url: str | None
    canonical_url: str
    price_min: float | None
    is_free: bool | None
    description_len: int
    quality: float = 0.0
    stage: str = "normalized"
    reject_reason: str | None = None
    duplicate_of: tuple[str, str] | None = None
    previous_start: dt.datetime | None = None
    artists: list = dataclasses.field(default_factory=list)
    text: str = ""                # опис без обрізання до 200: джерело для щабля 4 артистів, у базу не йде
    llm_pending: bool = False     # модель мала відповісти про артистів, але не відповіла (збій транспорту)
    blurb: str | None = None      # речення «що це» від агента (events.blurb); None — не питали, базу не чіпаємо
    pitch: str | None = None      # опис, що чіпляє (events.pitch, docs/return-hooks.md); None — не питали
    members: list = dataclasses.field(default_factory=list)   # (джерело, uid) копій, якщо це переможець групи
    linked: str = "rule"          # як копію зведено з переможцем: rule чи agent (event_offers.linked)
    single_session: bool = False  # на сторінці продавця в цьому обході один сеанс: перенос часу — той самий сеанс

    @property
    def dedupe_key(self) -> str | None:
        if self.latitude is None or self.longitude is None:
            return None
        local = self.starts_at.astimezone(normalize.zone(self.time_zone)).date()
        return f"{local.isoformat()}:{round(self.latitude, 2)},{round(self.longitude, 2)}"


def _quality(item: Item, weight: float, series_size: int) -> float:
    score = 0.0
    if item.latitude is not None:
        score += 0.30 * item.geo_confidence      # найдорожчий складник — і єдиний обов'язковий
    if item.end_declared:
        score += 0.15
    if item.description_len >= 120:
        score += 0.15
    if item.image_url:
        score += 0.10
    score += 0.20 * weight
    if series_size <= 20:
        score += 0.10
    return round(min(score, 1.0), 3)


def harvest(source: Source, city: str, index: VenueIndex,
            *, now: dt.datetime | None = None,
            geocoder: Geocoder | None = None,
            status_notices: list[dict] | None = None) -> tuple[list[Item], dict]:
    """Обхід однієї сторінки-списку. Повертає (елементи, лічильники запуску).

    Стадії: список за адаптером (`_LISTING`) -> каталоги й групові плитки -> картки перенесених сеансів
    -> виконавці з карток -> розбір -> рятунок адрес і явні статуси -> злиття сеансів -> якість.
    `status_notices` — явні скасування й переноси саме цього джерела (у Karabas — його таблиця статусів).
    """
    now = now or dt.datetime.now(dt.timezone.utc)
    counters = {"fetched": 0, "parsed": 0, "geocoded": 0,
                "published": 0, "rejected": 0, "review": 0,
                "withdrawals": [], "reasons": {}, "coverage": "listing"}
    # Групові плитки (`source.group_path`) зі списку й каталогів: посилання -> жанр каталогу, де трапилась.
    groups: dict[str, str | None] = {}
    raw_events = _LISTING[source.adapter.split(":", 1)[0]](source, city, now, counters, groups)
    if raw_events is None:                    # джерело не прочиталось зовсім, причина — у counters["error"]
        return [], counters
    _crawl_catalogs(source, city, raw_events, counters, groups)
    if groups:
        _expand_groups(groups, source, raw_events, counters)
    if status_notices:
        _rescheduled_details(status_notices, source, city, raw_events, counters)
    counters["parsed"] = len(raw_events)
    if not raw_events:
        if not counters.get("valid_empty"):
            counters["error"] = "NO_EVENTS: порожня афіша або зміна розмітки"
        return [], counters

    if source.performer_details:
        _enrich_performers(raw_events, source, now, counters)
    items = _build_items(raw_events, source, city, index, now, geocoder, counters)
    # Тихий нуль: розмітка є, а придатних подій немає — майже завжди зміна верстки, не порожня афіша.
    # Крім списку з самих минулих (yoy, коли в місті нема майбутніх): розмітка ціла, афіша просто тиха.
    if not items and not counters["withdrawals"]:
        if counters["reasons"].get("PAST") != counters["parsed"]:
            counters["error"] = f"NO_USABLE_EVENTS: розібрано {counters['parsed']}, придатних 0"
        return [], counters

    _rescue_addresses(items, source, city, index, geocoder, counters)
    if status_notices:
        items, withdrawals = apply_status_notices(items, status_notices, city=city)
        counters["withdrawals"].extend(withdrawals)
    items = _merge_occurrences(items, source, counters)
    # Тихий перенос (R1): сторінка з одним сеансом показує інший час — це та сама пропозиція (emit._adopt_silent_moves).
    pages = collections.Counter(i.canonical_url for i in items)
    for item in items:
        item.single_session = pages[item.canonical_url] == 1
    _score(items, source, counters)
    _fold_same_source_copies(items, counters)
    return items, counters


def _jsonld_listing(source: Source, city: str, now: dt.datetime, counters: dict,
                    groups: dict) -> list[dict] | None:
    """Загальний шлях: JSON-LD сторінки-списку, далі картки за `detail_path` або sitemap."""
    url = source.listing_urls[city]
    body, status_links, status_ok = "", [], True
    if source.sitemap_url:
        # Список віддає 20 посилань, повний перелік — sitemap. Його збій (badseller віддавав 500
        # 2026-10-02) не має валити джерело, якому список нічого не додає.
        raw_events = []
        status_links, status_ok = _status_links(source, url, counters)
    else:
        try:
            response = get(url, delay=source.crawl_delay)
        except (PermissionError, OSError) as exc:
            counters["error"] = str(exc)
            return None
        if response.status != 200 or not response.body:
            counters["error"] = f"HTTP {response.status}"
            return None
        counters["fetched"] = 1
        body = response.body
        raw_events = extract.events_from_html(body)
        _note_groups(groups, source, body, url)
        if source.paged:
            _read_pages(source, url, body, raw_events, counters)
            _note_shows(groups, url, raw_events)
    if source.detail_path or source.sitemap_url:
        details = _read_details(source, city, body, status_links, status_ok, now, counters)
        if details is None:
            return None
        raw_events.extend(details)
    return raw_events


LIST_PAGES = 40
LIST_PAGE_SIZE = 36
# Суцільні — до 45% відповідей (виміряно 2026-12-28): з трьома спробами в 3 містах із 4 якась сторінка лишалась
# суцільною. Зайвих запитів мало: у середньому менш ніж дві спроби на сторінку.
LIST_PAGE_TRIES = 6


def _list_page(source: Source, url: str, counters: dict, tries: int = LIST_PAGE_TRIES) -> tuple[list[dict], str]:
    """Сторінка списку; суцільну афішу замість неї перечитуємо. Ознака — розмір, а не брак посилань `?page=`:
    суцільна відповідь на `?page=3` має посилання на саму себе (Харків 2026-12-28: так зняло 43 живі сеанси)."""
    found, body = [], ""
    for _ in range(tries):
        page = get(url, delay=source.crawl_delay)
        events = extract.events_from_html(page.body) if page.status == 200 and page.body else []
        if not events:
            if found:
                break                            # збій повтору не відбирає вже прочитане
            raise ValueError(f"HTTP {page.status}, подій 0")
        counters["fetched"] += 1
        found, body = events, page.body
        if len(found) <= LIST_PAGE_SIZE:
            break
    return found, body


def _read_pages(source: Source, url: str, body: str, raw_events: list[dict], counters: dict) -> None:
    """Решта сторінок списку за посиланнями `?page=N`. Internet-Bilet (з 2026-12-22) на той самий запит віддає то всю
    афішу, то 36 карток із пагінацією, а сторінка поза межею — знову першу. Тому номери беремо з посилань, а не до
    першої сторінки без нового: вона нічого не доводить. Непрочитана сторінка — часткове покриття, без зняття зниклих."""
    seen = {(str(r.get("url") or ""), str(r.get("startDate") or "")) for r in raw_events if isinstance(r, dict)}

    def add(found: list[dict]) -> None:
        for raw in found:
            key = (str(raw.get("url") or ""), str(raw.get("startDate") or "")) if isinstance(raw, dict) else None
            if key and key not in seen:
                seen.add(key)
                raw_events.append(raw)

    counters["pages"] = 1
    whole = len(raw_events) > LIST_PAGE_SIZE
    if whole:
        try:
            found, body = _list_page(source, url, counters, LIST_PAGE_TRIES - 1)
            whole = len(found) > LIST_PAGE_SIZE
            add(found)
        except (PermissionError, OSError, ValueError):
            pass                                 # перша відповідь уже є, лише суцільна
    last, number = extract.last_page(body), 1
    # Суцільна відповідь ховає сеанси, які є в посторінковій (Харків 2026-12-22: 13, без ціни чи із закритим
    # продажем, не скасовані). Відсутність у ній не доводить скасування: `__main__._may_retire`.
    counters["list_partial"] = whole
    while number < min(last, LIST_PAGES):
        number += 1
        try:
            found, body = _list_page(source, f"{url}?page={number}", counters)
        except (PermissionError, OSError, ValueError) as exc:
            counters.setdefault("detail_errors", []).append(f"сторінка {number}: {exc}")
            counters["error"] = "PARTIAL_DETAILS"
            continue
        counters["pages"] += 1
        counters["list_partial"] |= len(found) > LIST_PAGE_SIZE
        last = max(last, extract.last_page(body))
        add(found)
    if last > LIST_PAGES:
        counters.setdefault("detail_errors", []).append(f"PAGE_LIMIT: {last} сторінок")
        counters["error"] = "PARTIAL_DETAILS"


def _read_details(source: Source, city: str, body: str, status_links: list[str], status_ok: bool,
                  now: dt.datetime, counters: dict) -> list[dict] | None:
    """Події з карток: посилання зі списку (`detail_path`) або sitemap, незмінені картки — з кешу на диску.
    None — sitemap не прочитався й посилань нема: джерело впало цілком."""
    url = source.listing_urls[city]
    links = (_sitemap_links(source, city, now, counters) if source.sitemap_url
             else extract.detail_links(body, url, source.detail_path))
    # Скасовані й перенесені — першими, щоб межа max_details їх не відрізала, і завжди наживо.
    links = list(dict.fromkeys(status_links + links))
    counters["detail_links"] = len(links)
    sitemap_errors = counters.get("detail_errors", [])        # `_sitemap_links` пише сюди збій sitemap
    counters["detail_errors"] = list(sitemap_errors)
    if sitemap_errors and not links:
        counters["error"] = sitemap_errors[0]
        return None
    if len(links) > source.max_details:
        counters["detail_errors"].append("DETAIL_LIMIT")
    # Розділ статусів не прочитався — свіжість кешу нічим підтвердити: цього разу читаємо все наживо.
    # Але кеш не скидаємо: він спільний для всіх міст джерела, і порожній словник, збережений нижче,
    # стер би картки інших міст — наступні обходи читали б усі ~2400 карток badseller (~1 год).
    details = _load_details(source, now)
    live = set(status_links)
    # lastmod зі sitemap — дата зміни картки. Вона раніша за день, коли ми картку зберегли, — картка
    # з того часу не мінялась (дата, а не час: змінена в день збереження читається ще раз, це
    # безпечний бік). Без lastmod у записі лишається лише вік (`detail_ttl_days`).
    mods = extract.sitemap_lastmods(_sitemaps.get(source.sitemap_url, "")) if source.sitemap_url else {}

    today = now.astimezone(normalize.zone(source.time_zone)).date()
    near_until = (today + dt.timedelta(days=source.detail_near_days)).isoformat()
    near_after = (now - dt.timedelta(days=source.detail_near_ttl_days)).isoformat()

    def cached(link):
        if not status_ok:
            return None
        entry = details.get(link)
        changed = mods.get(link)
        if entry and link not in live and (changed is None or changed[:10] < entry["at"][:10]):
            slug_date = extract._SLUG_DATE.search(link)
            if slug_date and slug_date.group(1) <= near_until and entry["at"] < near_after:
                return None                        # близька подія: кеш старший за near_ttl
            return entry
    usable = [link for link in links[:source.max_details] if cached(link)]
    audit = set(random.sample(usable, min(DETAIL_AUDIT, len(usable)))) if mods else set()
    counters.update({"cached": 0, "audited": len(audit), "audit_stale": []})
    raw_events: list[dict] = []
    for link in links[:source.max_details]:
        entry = cached(link)
        if entry and link not in audit:
            raw_events.extend(entry["events"])
            counters["cached"] += 1
            continue
        try:
            detail = get(link, delay=source.crawl_delay)
            if detail.status != 200 or not detail.body:
                raise ValueError(f"HTTP {detail.status}")
            counters["fetched"] += 1
            events = extract.events_from_html(detail.body)
            if not events:
                raise ValueError("NO_EVENTS")
            if len(events) == 1 and not (events[0].get("url") or events[0].get("@id")):
                events[0]["url"] = link             # картка й є подією (PubQuiz, America House не дають url)
            raw_events.extend(events)
            if entry and events != entry["events"]:
                counters["audit_stale"].append(link)          # lastmod каже «не мінялась», а вона так
            if source.detail_ttl_days:
                details[link] = {"at": now.isoformat(), "events": events}
                if counters["fetched"] % 100 == 0:      # обрив посеред 40 хвилин не губить зроблене
                    _save_details(source, details)
        except (PermissionError, OSError, ValueError) as exc:
            counters["detail_errors"].append(f"{link}: {exc}")
    _save_details(source, details)
    if counters["detail_errors"]:
        counters["error"] = "PARTIAL_DETAILS"
    return raw_events


def _community_listing(source: Source, city: str, now: dt.datetime, counters: dict,
                       groups: dict) -> list[dict] | None:
    """DOU і йой!: свій збирач карток (community.py). `review` його звіту — діагностика, а не лічильник."""
    try:
        raw_events, report = community.collect(
            source.adapter, source.listing_urls[city], city, get=get, delay=source.crawl_delay,
            max_details=source.max_details)
    except (PermissionError, OSError, ValueError) as exc:
        counters["error"] = str(exc)
        return None
    counters.update({key: value for key, value in report.items() if key != "review"})
    counters["adapter_review"] = report.get("review", [])
    return raw_events


def _culture_listing(source: Source, city: str, now: dt.datetime, counters: dict,
                     groups: dict) -> list[dict] | None:
    """Культурні портали (`culture:<slug>`, culture.py): збої карток — `detail_errors` і часткове покриття."""
    try:
        raw_events, report = culture.collect(
            source.adapter.split(":", 1)[1], source.listing_urls[city], city, get=get,
            delay=source.crawl_delay, max_details=source.max_details)
    except (PermissionError, OSError, ValueError) as exc:
        counters["error"] = str(exc)
        return None
    counters.update({key: value for key, value in report.items()
                     if key not in {"review", "errors"}})
    counters["adapter_review"] = report.get("review", [])
    counters["detail_errors"] = report.get("errors", [])
    if report.get("errors"):
        counters["error"] = "PARTIAL_DETAILS"
    return raw_events


def _cinema_listing(source: Source, city: str, now: dt.datetime, counters: dict,
                    groups: dict) -> list[dict] | None:
    """Розклад кінотеатрів (`cinema:<мережа>`, cinema.py): збій сторінки — `detail_errors` і часткове покриття."""
    raw_events, report = cinema.collect(source.adapter.split(":", 1)[1], source, city, get=get, now=now)
    counters.update({key: value for key, value in report.items() if key != "errors"})
    counters["detail_errors"] = report["errors"]
    if report["errors"]:
        counters["error"] = "PARTIAL_DETAILS" if raw_events else report["errors"][0]
    return raw_events


def _site_listing(source: Source, city: str, now: dt.datetime, counters: dict,
                  groups: dict) -> list[dict] | None:
    """Сайти організаторів (`site:<slug>`, sites.py): збій картки чи тегу — `detail_errors` і часткове покриття."""
    try:
        raw_events, report = sites.collect(source.adapter.split(":", 1)[1], source, city, get=get, now=now)
    except (PermissionError, OSError, ValueError) as exc:
        counters["error"] = str(exc)
        return None
    counters.update(report)
    if report["detail_errors"]:
        counters["error"] = "PARTIAL_DETAILS"
    return raw_events


def _radar_listing(source: Source, city: str, now: dt.datetime, counters: dict,
                   groups: dict) -> list[dict] | None:
    """Анонси з Instagram закладів і клубів (radar.py): файл радара замість сторінки-списку."""
    # Під час `apply_sql.py run` звіряємо з базою цілі; без неї (тести, ручний дамп) — лише позначки `on_prod`.
    live = radar._prod_rows if os.environ.get(radar.TARGET_DB) else None
    try:
        raw_events, report = radar.collect(source.listing_urls[city], city, now, live_rows=live)
    except Exception as exc:                  # база недоступна — джерело не прочитане, пропозицій не знімаємо
        counters["error"] = str(exc)
        return None
    counters.update(report)
    return raw_events


# Збирач списку за адаптером джерела (`Source.adapter` до двокрапки): новий адаптер — рядок тут, а не гілка
# в harvest. Кожен дописує свої лічильники й повертає сирі події або None, коли джерело не прочиталось зовсім.
_LISTING = {"jsonld": _jsonld_listing, "dou": _community_listing, "yoy": _community_listing,
            "culture": _culture_listing, "cinema": _cinema_listing, "radar": _radar_listing,
            "site": _site_listing}


def _note_groups(groups: dict, source: Source, body: str, page_url: str, category: str | None = None) -> None:
    if source.group_path:
        for link in extract.detail_links(body, page_url, source.group_path):
            groups[link] = groups.get(link) or category


def _note_shows(groups: dict, base: str, raw_events: list[dict]) -> None:
    """Сторінки шоу `/uk/<шоу>` для карток `/uk/events/<id>/<шоу>`. Посторінковий список Internet-Bilet показує не всі
    сеанси навіть без суцільних відповідей (Харків 2026-12-28: 8 із 38 «Новорічних пригод дельфінів», решту знято
    живими), а картка сеансу на інші не посилається. Ховаються й у шоу з однією карткою, тож читаємо всі."""
    for raw in raw_events:
        link = normalize.clean_url(raw.get("url") or "") if isinstance(raw, dict) else ""
        if link.startswith(base + "/"):
            groups.setdefault(re.sub(r"/events/\d+/", "/", link), None)


def _crawl_catalogs(source: Source, city: str, raw_events: list[dict], counters: dict, groups: dict) -> None:
    """Каталоги після головного списку: каталожна копія несе відповідь продавця про жанр."""
    city_slug = (source.city_slugs or {}).get(city)
    if not (source.catalogs and source.catalog_url and city_slug):
        return
    counters["catalogs"] = 0
    counters["catalog_errors"] = []
    for slug, category in source.catalogs.items():
        base = source.catalog_url.format(city=city_slug, slug=slug)
        seen: set = set()
        for page_number in range(1, CATALOG_PAGES + 1):
            link = base if page_number == 1 else f"{base}?page={page_number}"
            try:
                page = get(link, delay=source.crawl_delay)
                if page.status != 200 or not page.body:
                    raise ValueError(f"HTTP {page.status}")
                counters["fetched"] += 1
                found = extract.events_from_html(page.body)
                # Порожній каталог — звичайна сторінка без подій (так буває: спорт в Одесі); сторінка
                # перевірки на бота з кодом 200 — ні: її «порожнеча» інакше обрізала б каталог мовчки,
                # і зняття за відсутністю прибрало б його події.
                if not found and _CHALLENGE.search(page.body[:20000]):
                    raise ValueError("сторінка перевірки на бота")
            except (PermissionError, OSError, ValueError) as exc:
                counters["catalog_errors"].append(f"{slug} с.{page_number}: {exc}")
                break
            _note_groups(groups, source, page.body, link, category)
            # Зупинка за відсутністю нового: після останньої сторінки джерело віддає першу заново.
            fresh = [r for r in found
                     if isinstance(r, dict) and str(r.get("url") or "") not in seen]
            if not fresh:
                break
            seen.update(str(r.get("url") or "") for r in fresh)
            for raw in fresh:
                if category:                     # каталог-привід (None) жанру не каже
                    raw["_poruch_category"] = category
            counters["catalogs"] += len(fresh)
            raw_events.extend(fresh)
        else:
            # Межа сторінок, а нове ще йшло: список обрізаний, зняття за відсутністю вимикаємо.
            counters["catalog_capped"] = counters.get("catalog_capped", 0) + 1


def _rescheduled_details(notices: list[dict], source: Source, city: str, raw_events: list[dict],
                         counters: dict) -> None:
    """Картки перенесених сеансів міста наживо: нового сеансу може ще не бути в списку. До 20 за обхід."""
    counters["status_detail_errors"] = []
    candidates = [notice for notice in notices
                  if notice.get("city") == city
                  and notice.get("status") == "EventRescheduled"
                  and str(notice.get("canonical_url") or "").startswith("https://")]
    for notice in candidates[:20]:
        detail_url = notice["canonical_url"]
        try:
            detail = get(detail_url, delay=source.crawl_delay)
            if detail.status != 200 or not detail.body:
                raise ValueError(f"HTTP {detail.status}")
            events = extract.events_from_html(detail.body)
            if not events:
                raise ValueError("NO_EVENTS")
            raw_events.extend(events)
            counters["fetched"] += 1
        except (PermissionError, OSError, ValueError) as exc:
            counters["status_detail_errors"].append(f"{detail_url}: {exc}")


# «CANCELLED Yoga…» (America House, кирилична «С» трапляється), «СКАСОВАНО: …». Лише великими: шоу «Cancelled» — не скасування.
_CANCELLED_TITLE = re.compile(r"\s*([CС]ANCELL?ED|СКАСОВАНО)\b")


def _build_items(raw_events: list[dict], source: Source, city: str, index: VenueIndex, now: dt.datetime,
                 geocoder: Geocoder | None, counters: dict) -> list[Item]:
    """Сирі події -> Item. Скасовані й відкладені йдуть у зняття, решта відсіву — у лічильники."""
    items: list[Item] = []
    for raw in raw_events:
        status = str(raw.get("eventStatus") or "EventScheduled").rsplit("/", 1)[-1]
        if _CANCELLED_TITLE.match(str(raw.get("name") or "")):
            status = "EventCancelled"                  # America House пише скасування лише в назві
        if status in {"EventCancelled", "EventPostponed"}:
            canonical = normalize.clean_url(raw.get("url") or raw.get("@id"))
            if canonical.startswith("https://"):
                start = normalize.parse_datetime(raw.get("startDate"), source.tz_policy, source.time_zone)
                counters["withdrawals"].append({"url": canonical,
                    "starts_at": start.isoformat() if start else None, "reason": status})
            counters["rejected"] += 1
            counters["reasons"][status] = counters["reasons"].get(status, 0) + 1
            continue
        try:
            item = _build(raw, source, city, index, now, geocoder)
        except Exception as exc:
            # Одна дивна подія не зупиняє джерело: пропуск і рядок у звіті.
            counters.setdefault("bad_events", []).append(
                f"{str(raw.get('url') or raw.get('@id') or '?')[:200]}: {type(exc).__name__}: {exc}")
            item = None
        else:
            if item is None:
                # Грубо, без повтору перевірок _build: дата без години, уже почалась чи минула, решта (назва, посилання).
                start = normalize.parse_datetime(raw.get("startDate"), source.tz_policy, source.time_zone)
                why = "NO_START" if start is None else "PAST" if start <= now else "INCOMPLETE"
                counters["reasons"][why] = counters["reasons"].get(why, 0) + 1
        if item is None:
            counters["rejected"] += 1
            # З адресою: агент-аналітик звірить зі сторінкою.
            counters.setdefault("dropped", []).append(str(raw.get("url") or raw.get("@id") or "?")[:200])
            continue
        # Кінець виставки назвав сам заклад, це не термін дії квитка; постійну експозицію відсікає place_cards.
        if item.ends_at - item.starts_at > PERMANENT_RUN and source.slug != "places":
            counters["rejected"] += 1
            counters["reasons"]["PERMANENT_OFFER"] = counters["reasons"].get("PERMANENT_OFFER", 0) + 1
            continue
        items.append(item)
    return items


def _merge_occurrences(items: list[Item], source: Source, counters: dict) -> list[Item]:
    """Сеанс може бути і в списку, і в кількох сторінках: зливаємо до INSERT, бо PostgreSQL
    не оновить той самий ключ конфлікту двічі в одній команді."""
    unique: dict[str, Item] = {}
    previous_dates: dict[str, set] = {}
    for item in items:
        if item.previous_start:
            previous_dates.setdefault(item.source_uid, set()).add(item.previous_start)
        previous = unique.get(item.source_uid)
        # Каталожна копія перемагає явно, а не порядком обходу.
        if previous is not None and previous.category_how == "catalog" != item.category_how:
            continue
        if (previous is None or item.category_how == "catalog"
                or _quality(item, source.weight, 1) >= _quality(previous, source.weight, 1)):
            unique[item.source_uid] = item
    counters["repeated_occurrences"] = len(items) - len(unique)
    for item in unique.values():
        dates = previous_dates.get(item.source_uid, set())
        if len(dates) == 1:
            item.previous_start = next(iter(dates))
        elif len(dates) > 1:
            item.previous_start = None
            item.reject_reason = "CONFLICTING_PREVIOUS_START"
    return list(unique.values())


def _score(items: list[Item], source: Source, counters: dict) -> None:
    """Якість і стадія кожного сеансу. Серія — та сама назва на тому ж майданчику багато разів:
    знижує якість, бо заповнює мапу однаковим."""
    series: dict[tuple[str, str], int] = {}
    for it in items:
        key = (normalize.normalize_name(it.title), normalize.normalize_name(it.venue_name))
        series[key] = series.get(key, 0) + 1

    for it in items:
        key = (normalize.normalize_name(it.title), normalize.normalize_name(it.venue_name))
        it.quality = _quality(it, source.weight, series[key])
        if it.reject_reason or it.latitude is None:
            it.stage, it.reject_reason = "review", it.reject_reason or "NO_GEO"
            counters["review"] += 1
        elif it.quality < QUALITY_FLOOR:
            it.stage, it.reject_reason = "review", f"LOW_QUALITY {it.quality}"
            counters["review"] += 1
        else:
            it.stage = "published"
            counters["published"] += 1
            counters["geocoded"] += 1


def _status_links(source: Source, url: str, counters: dict) -> tuple[list[str], bool]:
    """Картки з розділу «скасовано й перенесено» сторінки-списку. (посилання, чи розділ прочитано).
    Збій списку джерело не валить (badseller віддавав 500), але кеш тоді не вірить собі."""
    if not source.status_heading:
        return [], True
    try:
        page = get(url, delay=source.crawl_delay)
    except (PermissionError, OSError) as exc:
        counters["status_section"] = str(exc)
        return [], False
    if page.status != 200 or not page.body or source.status_heading not in page.body:
        # Заголовка нема: розділ порожній сьогодні або верстка змінилась — відрізнити не можемо.
        counters["status_section"] = f"HTTP {page.status}" if page.status != 200 else "немає розділу"
        return [], False
    links = extract.section_links(page.body, source.status_heading, url)
    counters["status_links"] = len(links)
    return links, True


def _details_path(source: Source):
    return CACHE_DIR / f"details_{source.slug}.json"


def _load_details(source: Source, now: dt.datetime) -> dict:
    """Картки джерела з диска, не старші за `detail_ttl_days`. Прострочені відкидаються тут же,
    тож файл не росте: наступний `_save_details` їх не поверне."""
    if not source.detail_ttl_days:
        return {}
    try:
        data = json.loads(_details_path(source).read_text("utf-8"))
    except (OSError, ValueError):
        return {}
    fresh_after = (now - dt.timedelta(days=source.detail_ttl_days)).isoformat()
    return {url: e for url, e in data.items()
            if isinstance(e, dict) and str(e.get("at", "")) >= fresh_after and isinstance(e.get("events"), list)}


def _save_details(source: Source, details: dict) -> None:
    if not source.detail_ttl_days:
        return
    try:
        CACHE_DIR.mkdir(exist_ok=True)
        path = _details_path(source)
        tmp = path.with_suffix(".tmp")
        tmp.write_text(json.dumps(details, ensure_ascii=False), "utf-8")
        tmp.replace(path)
    except OSError:
        pass


PERFORMER_CACHE = CACHE_DIR / "performers.json"
PERFORMER_TTL = dt.timedelta(days=7)
# Картку без тексту перечитує вже наступний обхід: порожньо буває й через нашу розмітку, і тиждень чекати нема чого.
PERFORMER_EMPTY_TTL = dt.timedelta(hours=12)
# Karabas ставить замість опису «Назва 2027-01-02 19:00 (InStock, Зал) купити квитки онлайн на KARABAS».
_SELLER_STUB = re.compile(r"купити квитки онлайн на KARABAS\s*$", re.I)
# Скільки карток за прогін. Решту добере наступний: кеш на диску не втрачається.
PERFORMER_PAGES = 400


def _enrich_performers(raw_events: list[dict], source: Source, now: dt.datetime, counters: dict) -> None:
    """Дописує `performer` і повний текст картки (для артистів і агента) з картки події, а опис — лише коли його
    дає JSON-LD картки, а список ні. Прокату, що вже триває, повертає справжній початок (`_real_start`).

    Кеш за посиланням: картка не міняється щодня, а сотня запитів із затримкою — це хвилини.
    Збій однієї картки подію не губить, лише лишає її без виконавців.
    """
    cache = _read_performers()
    fresh: dict = {}                       # записане цим викликом — лише воно йде на диск поверх свіжого файлу
    fresh_after = (now - PERFORMER_TTL).isoformat()
    empty_after = (now - PERFORMER_EMPTY_TTL).isoformat()
    fetched = reused = failed = 0
    known = {normalize.clean_url(r.get("url") or "") for r in raw_events}
    extra: list[dict] = []
    for raw in raw_events:
        url = normalize.clean_url(raw.get("url") or "")
        if not url.startswith("https://") or (raw.get("performer") and raw.get("description")):
            continue
        entry = cache.get(url)
        if (not isinstance(entry, dict)
                or str(entry.get("at", "")) < (fresh_after if entry.get("description") else empty_after)
                or _run_changed(raw, entry, source)):
            if fetched >= PERFORMER_PAGES:
                continue
            try:
                page = get(url, delay=source.crawl_delay)
                if page.status != 200 or not page.body:
                    raise ValueError(f"HTTP {page.status}")
                on_card = extract.events_from_html(page.body)
                same = [e for e in on_card if normalize.clean_url(e.get("url") or "") == url]
                detail = same[0] if same else {}
                sessions = [e for e in on_card if _sibling_session(e, raw, url)]
            except (PermissionError, OSError, ValueError):
                failed += 1
                continue
            fetched += 1
            own = str(detail.get("description") or "")
            own = "" if _SELLER_STUB.search(own) else own
            text = max(own, extract.card_text(page.body), key=len)
            entry = cache[url] = fresh[url] = {"at": now.isoformat(), "performer": detail.get("performer"),
                                               "description": text, "own": own, "sessions": sessions,
                                               "start": detail.get("startDate") if len(same) == 1 else None,
                                               "end": detail.get("endDate")}
        else:
            reused += 1
        raw["startDate"] = _real_start(raw, entry, source)
        if entry.get("performer"):
            raw["performer"] = entry["performer"]
        # Текст із тіла картки — окреме поле, не `description`: опис у базі й quality від нього не мають мінятись.
        if entry.get("description"):
            raw["_poruch_text"] = entry["description"]
        if entry.get("own") and not raw.get("description"):
            raw["description"] = entry["own"]
        # Інші сеанси вистави з картки. Список і каталог показують плитку з найближчим сеансом, а решта
        # сеансів (планетарій Дніпра: «Галактика» 12, 18, 29.10) для обходу «зникала» — і знімалась за
        # відсутністю, або, як у Дніпрі (45 з 114), тримала запобіжник заблокованим.
        for session in entry.get("sessions") or []:
            session_url = normalize.clean_url(session.get("url") or "")
            if session_url and session_url not in known:
                known.add(session_url)
                extra.append({**session, **{k: raw[k] for k in ("performer", "_poruch_text", "_poruch_category")
                                            if k in raw}})
    raw_events.extend(extra)
    counters["performer_pages"] = {"fetched": fetched, "cached": reused, "failed": failed, "sessions": len(extra)}
    if fresh:
        _write_performers(fresh)


def _moments(source: Source, *values) -> list[dt.datetime | None]:
    return [normalize.parse_datetime(v, source.tz_policy, source.time_zone) for v in values]


def _run_changed(raw: dict, entry: dict, source: Source) -> bool:
    """Багатоденна подія, чий кінець у кеші картки інший (продовжили) чи невідомий: справжнього початку кеш не доведе."""
    start, end, known_end = _moments(source, raw.get("startDate"), raw.get("endDate"), entry.get("end"))
    return bool(start and end) and end - start > dt.timedelta(days=1) and end != known_end


def _real_start(raw: dict, entry: dict, source: Source):
    """Початок прокату з картки. Список Karabas багатоденній події щодня ставить «сьогодні», а час — у ключі сеансу, тож
    кожен обхід заводив нову подію, і жодна не сягала `PERMANENT_RUN` («Океанаріум Львів», 2026-12: 66 копій).

    Кінець має збігатися: картка вистави з кількома датами описує весь прокат, а список — один її сеанс. З тієї ж
    причини картка з кількома сеансами (`start` порожній) нічого не доводить. Менше доби — перенос часу, його список
    знає свіжіше за кеш."""
    start, end, real, real_end = _moments(source, raw.get("startDate"), raw.get("endDate"),
                                          entry.get("start"), entry.get("end"))
    moved = start and real and end and end == real_end and start - real >= dt.timedelta(days=1)
    return entry["start"] if moved else raw.get("startDate")


# Скільки групових сторінок читати за місто: 2026-10-09 найбільше мала Одеса — 81 плитка на головній.
GROUP_PAGES = 300


def _expand_groups(groups: dict[str, str | None], source: Source, raw_events: list[dict], counters: dict) -> None:
    """Сеанси з групових сторінок. Concert.ua з ~2026-09-21 показує виставу з кількома сеансами однією
    плиткою без JSON-LD, тож обхід їх не бачив: планетарій Дніпра (23 групи) застиг і тримав запобіжник
    зняття заблокованим (45 з 115 «зникли»). Сторінка групи несе JSON-LD лише своїх сеансів.

    Збій групи — як збій каталогу: її сеанси інакше виглядали б скасованими, тож зняття вимикається."""
    known = {normalize.clean_url(r.get("url") or "") for r in raw_events if isinstance(r, dict)}
    counters["groups"] = {"links": len(groups), "sessions": 0}
    counters.setdefault("catalog_errors", [])
    if len(groups) > GROUP_PAGES:
        counters["catalog_capped"] = counters.get("catalog_capped", 0) + 1
    for link, category in list(groups.items())[:GROUP_PAGES]:
        try:
            page = get(link, delay=source.crawl_delay)
            # Адресу шоу виводимо самі (`_note_shows`), і сторінки може не бути: це не збій, інакше одне таке шоу
            # назавжди вимкнуло б зняття в місті.
            if page.status == 404 and source.paged:
                continue
            if page.status != 200 or not page.body:
                raise ValueError(f"HTTP {page.status}")
            counters["fetched"] += 1
            found = extract.events_from_html(page.body)
            # Порожня група — вистава, що вже відіграла (плитка ще висить); перевірка на бота — збій.
            if not found and _CHALLENGE.search(page.body[:20000]):
                raise ValueError("сторінка перевірки на бота")
        except (PermissionError, OSError, ValueError) as exc:
            counters["catalog_errors"].append(f"група {link}: {exc}")
            continue
        for raw in found:
            session_url = normalize.clean_url(raw.get("url") or "") if isinstance(raw, dict) else ""
            if session_url and session_url not in known:
                known.add(session_url)
                if category:
                    raw["_poruch_category"] = category
                raw_events.append(raw)
                counters["groups"]["sessions"] += 1


def _sibling_session(event, raw: dict, url: str) -> bool:
    """Інший сеанс тієї ж вистави на її картці: своє посилання, та сама назва й той самий зал. Інші події на
    картці (добірка «вам також сподобається») назвою чи залом не збігаються."""
    if not isinstance(event, dict):
        return False
    own = normalize.clean_url(event.get("url") or "")
    if not own.startswith("https://") or own == url:
        return False
    place = lambda e: normalize.normalize_name(str((extract.place_of(e) or {}).get("name") or ""))
    return (normalize.normalize_name(str(event.get("name") or "")) == normalize.normalize_name(str(raw.get("name") or ""))
            and place(event) == place(raw))


# Кеш виконавців спільний для Concert.ua й Internet-Bilet, а їхні обходи йдуть у різних потоках: кожен читав
# файл на початку й писав увесь словник у кінці — переможець затирав нове від іншого, а читання посеред
# чужого запису давало `{}` і сотні зайвих запитів. Тепер під замком, з дозаписом і атомарною заміною.
_PERFORMER_LOCK = threading.Lock()


def _read_performers() -> dict:
    with _PERFORMER_LOCK:
        try:
            data = json.loads(PERFORMER_CACHE.read_text("utf-8"))
        except (OSError, ValueError):
            return {}
    return data if isinstance(data, dict) else {}


def _write_performers(fresh: dict) -> None:
    with _PERFORMER_LOCK:
        try:
            on_disk = json.loads(PERFORMER_CACHE.read_text("utf-8"))
        except (OSError, ValueError):
            on_disk = {}
        if not isinstance(on_disk, dict):
            on_disk = {}
        on_disk.update(fresh)
        try:
            PERFORMER_CACHE.parent.mkdir(exist_ok=True)
            tmp = PERFORMER_CACHE.with_suffix(f".{threading.get_ident()}.tmp")
            tmp.write_text(json.dumps(on_disk, ensure_ascii=False), "utf-8")
            tmp.replace(PERFORMER_CACHE)
        except OSError:
            pass


_sitemaps: dict[str, str] = {}


def _sitemap_links(source: Source, city: str, now: dt.datetime, counters: dict) -> list[str]:
    """Картки міста з sitemap джерела; sitemap один на всі міста, тож читається раз за запуск."""
    if source.sitemap_url not in _sitemaps:
        try:
            page = get(source.sitemap_url, delay=source.crawl_delay)
        except (PermissionError, OSError) as exc:
            counters["detail_errors"] = [f"sitemap: {exc}"]
            return []
        if page.status != 200 or not page.body:
            counters["detail_errors"] = [f"sitemap: HTTP {page.status}"]
            return []
        _sitemaps[source.sitemap_url] = page.body
    today = now.astimezone(normalize.zone(source.time_zone)).date()
    return extract.sitemap_links(
        _sitemaps[source.sitemap_url], source.sitemap_prefix.format(city=source.city_slugs[city]),
        today, today + dt.timedelta(days=source.horizon_days))


def _fold_same_source_copies(items: list[Item], counters: dict) -> None:
    """Зводить копії одного сеансу, які одне джерело віддало під різними посиланнями: злиття за
    `source_uid` їх не бачить (ключ включає посилання), злиття між джерелами теж (один продавець).

    Та сама хвилина, до `SAME_PLACE_METRES`, назва однієї вкладена в іншу (`_nested_titles`):
    «Bridal Forum» і «Bridal Forum. Offline», «ХХ Сімейна хроніка» кирилицею й латиницею. Різні
    вистави сусідніх залів у ту саму хвилину спільних слів не мають і не зливаються. Зайва копія
    стає `duplicate` з посиланням на переможця, і `emit.duplicates_sql` запише її пропозицією його події.
    """
    by_start: dict = {}
    for item in items:
        if item.stage == "published" and item.latitude is not None:
            by_start.setdefault(item.starts_at, []).append(item)
    for group in by_start.values():
        # Той самий порядок, що при злитті за ключем: каталог, якість, посилання для стабільності.
        group.sort(key=lambda i: (i.category_how != "catalog", -i.quality, i.source_uid))
        winners: list[Item] = []
        for item in group:
            winner = next((w for w in winners if _metres(w, item) <= SAME_PLACE_METRES
                           and _nested_titles(w.title, item.title)), None)
            if winner is None:
                winners.append(item)
                continue
            item.stage = "duplicate"
            item.duplicate_of = (winner.source_slug, winner.source_uid)
            item.reject_reason = f"DUPLICATE_OF {winner.source_slug} (same source)"
            _absorb(winner, item)
            counters["published"] -= 1
            counters["geocoded"] -= 1
            counters["same_source_copies"] = counters.get("same_source_copies", 0) + 1


def _nested_titles(a: str, b: str) -> bool:
    """Назви одного продавця про той самий сеанс: однакові значущі слова або одна множина в іншій.
    Вкладення одного слова в довшу назву замало («Квіз» проти «Квіз Гаррі Поттер»)."""
    ta, tb = _tokens(a), _tokens(b)
    if not ta or not tb:
        return normalize.normalize_name(a) == normalize.normalize_name(b)
    return ta == tb or (min(len(ta), len(tb)) >= 2 and (ta <= tb or tb <= ta))


def apply_status_notices(items: list[Item], notices: list[dict],
                         city: str | None = None) -> tuple[list[Item], list[dict]]:
    """Застосовує явне свідчення до одного URL/сеансу, зберігаючи id перенесених."""
    kept: list[Item] = []
    withdrawals: list[dict] = []
    used: set[tuple[str, str, str]] = set()
    parsed = []
    for notice in notices:
        try:
            old = dt.datetime.fromisoformat(notice["starts_at"])
            new = dt.datetime.fromisoformat(notice["new_start"]) if notice.get("new_start") else None
        except (KeyError, TypeError, ValueError):
            continue
        parsed.append((notice, old, new))
        if city is not None and normalize.normalize_name(str(notice.get("city") or "")) == normalize.normalize_name(city):
            key = (str(notice.get("canonical_url") or ""), old.isoformat(), str(notice.get("status")))
            if key[0].startswith("https://") and key not in used:
                withdrawals.append({"url": key[0], "starts_at": old.isoformat(),
                                    "reason": notice.get("status")})
                used.add(key)
    for item in items:
        matching = [(notice, old, new) for notice, old, new in parsed
                    if notice.get("canonical_url") == item.canonical_url
                    and normalize.normalize_name(str(notice.get("city") or "")) ==
                        normalize.normalize_name(item.city)]
        drop = False
        for notice, old, new in matching:
            status = notice.get("status")
            key = (item.canonical_url, old.isoformat(), str(status))
            if item.starts_at == old and status in {"EventCancelled", "EventPostponed", "EventRescheduled"}:
                drop = True
                if key not in used:
                    withdrawals.append({"url": item.canonical_url,
                        "starts_at": old.isoformat(), "reason": status})
                    used.add(key)
            elif status == "EventRescheduled" and new is not None and item.starts_at == new:
                item.previous_start = old
                if key not in used:
                    withdrawals.append({"url": item.canonical_url,
                        "starts_at": old.isoformat(), "reason": status})
                    used.add(key)
        if not drop:
            kept.append(item)
    return kept, withdrawals


def _build(raw: dict, source: Source, city: str, index: VenueIndex,
           now: dt.datetime, geocoder: Geocoder | None = None) -> Item | None:
    title = normalize.normalize_title(raw.get("name"))
    if not title:
        return None

    start = normalize.parse_datetime(raw.get("startDate"), source.tz_policy, source.time_zone)
    if not start:
        return None                                    # минулі події на мапу не потрапляють
    status = str(raw.get("eventStatus") or "EventScheduled").rsplit("/", 1)[-1]
    if status not in {"EventScheduled", "EventRescheduled", "EventMovedOnline"}:
        return None

    canonical = normalize.clean_url(raw.get("url") or raw.get("@id"))
    if not canonical.startswith("https://"):
        return None                                    # без посилання на джерело атрибуція неможлива

    place = extract.place_of(raw)
    venue_name = normalize.clean_text(place.get("name"))
    # Squarespace дописує до назви сайт: «Wednesday English — America House Kyiv».
    if venue_name and title.endswith(f" — {venue_name}"):
        title = title[:-len(venue_name) - 3].rstrip()
    address, addr_city, street = normalize.address_of(raw)
    if not street and looks_like_street(venue_name):
        street = venue_name                            # vsiprobihy кладе адресу в назву місця
    # Місто з розмітки, а не зі сторінки, де знайшли подію.
    event_city = (normalize.canonical_city(addr_city) if source.trust_locality else "") or city

    # Верхній щабель — жанр з каталогу продавця: сильніший за тип schema.org і словник.
    stamped = raw.get("_poruch_category") or getattr(source, "category", None)
    if stamped in normalize.CATEGORIES:
        category, category_how = stamped, "catalog"
    else:
        category, category_how = normalize.classify_with_reason(
            raw, title, venue_name, getattr(source, "type_policy", "trust"))
    named = normalize.named_format(title)
    if named and category not in (named, "kids"):      # «Дитячий квіз» лишається дитячою програмою
        category, category_how = named, "title"
    show = normalize.planetarium_show(title, venue_name) if category == "cinema" else None
    if show:
        category, category_how = show, "venue"
    end, end_declared = normalize.resolve_end(
        start, raw.get("endDate"), category, source.tz_policy, source.time_zone)
    if end <= now or (start <= now and not end_declared):
        return None

    full_description = normalize.unglue(normalize.clean_text(raw.get("description")))
    price_min, is_free = normalize.parse_price(raw)

    # Порядок за надійністю: звірене людиною -> дамп OSM -> Photon; confidence це відображає.
    city_matches = normalize.normalize_name(event_city) == normalize.normalize_name(city)
    online = (status == "EventMovedOnline" or
              str(raw.get("eventAttendanceMode") or "").endswith("OnlineEventAttendanceMode") or
              place.get("@type") == "VirtualLocation")
    # Перший сегмент адреси — запасний ключ, але не назва міста: «Київ» зіставився б з будь-чим.
    first_segment = address.split(",")[0].strip()
    if normalize.normalize_name(first_segment) == normalize.normalize_name(event_city):
        first_segment = ""
    # Точка картки «Місць» — раніше за пошук за назвою: інакше подія стане на інший майданчик і картка її не покаже.
    point = place.get("_poruch_point")
    hit = {"lat": point["lat"], "lon": point["lon"], "ref": None, "how": "source", "confidence": 0.98} if point \
        else (index.match(venue_name) or (index.match(first_segment) if first_segment else None)) \
        if city_matches and not online else None
    # Мережа кінотеатрів (`Source.venues`): її назва в OSM збігається за входженням не з тим залом — лише псевдонім.
    if hit and getattr(source, "venues", None) and hit["how"] != "alias":
        hit = None
    if hit is None and city_matches and not online:
        geo = place.get("geo")
        if isinstance(geo, dict):
            try:
                lat, lon = float(geo["latitude"]), float(geo["longitude"])
                south, west, north, east = CITY_BBOX[city]
                if south <= lat <= north and west <= lon <= east:
                    hit = {"lat": lat, "lon": lon, "ref": None, "how": "source", "confidence": 0.85}
            except (KeyError, TypeError, ValueError):
                pass
    if hit is None and geocoder is not None and city_matches and not online:
        hit = geocoder.lookup_street(street)
    if hit:
        south, west, north, east = CITY_BBOX[city]
        if not (south <= hit["lat"] <= north and west <= hit["lon"] <= east):
            hit = None
    image = raw.get("image")
    if isinstance(image, dict):
        image = image.get("url")
    if isinstance(image, list):
        image = next((i for i in image if isinstance(i, str)), None)
    image = normalize.clean_url(image) if isinstance(image, str) else ""
    image = image if image.startswith("https://") else None

    source_uid = occurrence_uid(canonical, start)
    return Item(
        source_slug=source.slug,
        source_uid=source_uid,
        event_id=uuid.uuid5(NAMESPACE, f"{source.slug}|{source_uid}"),
        title=title,
        # Зберігаємо факти й короткий уривок; повний текст лишається за canonical_url.
        description=normalize.clip(full_description, normalize.DESCRIPTION_LIMIT),
        category=category,
        category_how=category_how,
        source_type=normalize.schema_type(raw),
        city=event_city[:160] or city,
        address=(address or venue_name or event_city)[:300],   # CHECK у events
        venue_name=venue_name,
        venue_display=(hit.get("display") or None) if hit else None,
        latitude=hit["lat"] if hit else None,
        longitude=hit["lon"] if hit else None,
        venue_ref=hit["ref"] if hit else None,
        venue_how=hit["how"] if hit else None,
        geo_confidence=hit["confidence"] if hit else 0.0,
        starts_at=start,
        ends_at=end,
        end_declared=end_declared,
        time_zone=source.time_zone,
        image_url=image,
        canonical_url=canonical,
        price_min=price_min,
        is_free=is_free,
        description_len=len(full_description),
        text=(raw.get("_poruch_text") or full_description)[:3000],
        reject_reason="ONLINE" if online else ("CITY_MISMATCH" if not city_matches else None),
        previous_start=normalize.parse_datetime(raw.get("previousStartDate"), source.tz_policy, source.time_zone),
        artists=artists.merge(artists.from_source(raw, title, [venue_name], source.slug),
                              artists.from_description(raw.get("_poruch_text") or full_description)),
    )


# Скільки майданчиків геокодити за місто. Один запит на майданчик, не на подію.
RESCUE_VENUES = 25


def _rescue_addresses(items, source, city, index, geocoder, counters) -> None:
    """Добирає адресу зі сторінки самої події для майданчиків, яких немає в індексі. Адресу
    вже опублікувало те саме джерело, просто в картці, а не в списку. Координату однаково рахує
    Photon з перевіркою за прямокутником міста: координати не вигадуються. Один запит на майданчик.
    """
    if geocoder is None:
        return
    # Без reject_reason: чуже місто чи онлайн рятунок адресою не лікує, а далі стирав би причину.
    blind = [i for i in items
             if i.latitude is None and not i.reject_reason and i.canonical_url.startswith("https://")]
    if not blind:
        return
    by_venue: dict[str, list] = {}
    for item in blind:
        name = normalize.normalize_name(item.venue_name)
        # «Одеса» замість залу — не майданчик: вулиця однієї картки лягла на 35 різних подій (2026-12-24).
        if name == normalize.normalize_name(item.city):
            name = ""
        by_venue.setdefault(name or item.canonical_url, []).append(item)
    counters["rescued_venues"] = 0
    counters["rescued_events"] = 0
    for venue_items in sorted(by_venue.values(), key=lambda v: (-len(v), v[0].starts_at))[:RESCUE_VENUES]:
        first = venue_items[0]
        card = _place_from_detail(first.canonical_url, source, counters)
        if not card:
            continue
        address, venue, street = card
        # Картка назвала інший зал («Одеса, TBA» → «Філармонія») — це адреса лише її події, не всієї групи.
        if normalize.normalize_name(venue) != normalize.normalize_name(first.venue_name):
            venue_items = [i for i in venue_items if i.canonical_url == first.canonical_url]
        # Спершу індекс, як у `_build`: інакше точка розійдеться з іншими афішами того ж залу й дубль не зіллється.
        # Мережам кінотеатрів (`Source.venues`) назва з індексу не доказ.
        hit = (None if getattr(source, "venues", None) else index.match(venue)) or geocoder.lookup_street(street)
        if not hit:
            continue
        south, west, north, east = CITY_BBOX[city]
        if not (south <= hit["lat"] <= north and west <= hit["lon"] <= east):
            continue
        counters["rescued_venues"] += 1
        for item in venue_items:
            item.latitude, item.longitude = hit["lat"], hit["lon"]
            item.venue_ref = hit.get("ref")
            # Щабель чесний: адреса зі сторінки події, а не збіг з OSM.
            item.venue_how, item.geo_confidence = (
                ("detail", 0.8) if hit["how"] == "photon" else (hit["how"], hit["confidence"]))
            item.venue_name = venue or item.venue_name
            item.venue_display = hit.get("display") or None
            item.address = address
            item.quality = _quality(item, source.weight, 1)
            if item.quality >= QUALITY_FLOOR:
                item.stage, item.reject_reason = "published", None
            counters["rescued_events"] += 1


def _place_from_detail(url: str, source, counters) -> tuple[str, str, str] | None:
    """(повна адреса, зал, вулиця з номером) з картки події."""
    try:
        page = get(url, delay=source.crawl_delay)
        if page.status != 200 or not page.body:
            return None
        counters["fetched"] = counters.get("fetched", 0) + 1
        for raw in extract.events_from_html(page.body):
            if not isinstance(raw, dict):
                continue
            address, _, street = normalize.address_of(raw)
            if street and any(ch.isdigit() for ch in street):
                return address, normalize.clean_text(extract.place_of(raw).get("name")), street
    except (PermissionError, OSError, ValueError):
        return None
    return None


def occurrence_uid(canonical: str, start: dt.datetime) -> str:
    """Розділяє сеанси, навіть коли джерело повторює той самий URL продажу."""
    return canonical + "#poruch-start=" + start.astimezone(dt.timezone.utc).isoformat()

# ---- Дедуплікація між джерелами

# Слова, що нічого не розрізняють.
_NOISE = {"концерт", "вистава", "шоу", "квитки", "київ", "гурт", "театр", "премʼєра",
          "прем'єра", "нового", "альбому", "тур", "презентація", "the", "band",
          "мюзикл", "музична", "комедія", "комедійне", "гумористичне",
          "amazing", "circus", "show", "неймовірне", "циркове"}


# Слова, спільні для десятків різних подій сезону: «Новорічні пригоди Сніговика» і «Новорічні пригоди Маленького
# Принца», «Казка про сніг» і «Казка про музичну ялинку». Два таких збіги зливали різні вистави (обхід 2026-12-22). Лише для
# далеких пар: в одній будівлі тієї самої хвилини їх досить («Як Грінч вкрав Різдво» / «…викрав Різдво»).
_GENERIC = re.compile(r"(новорічн|різдв|святков|микола)\w*|святого|стендап|казк[аи]|пригоди|бал|вечір|свічках|christmas|party|"
                      r"про|при|від|для|або|new|year")


def _specific(tokens: set[str]) -> set[str]:
    return {t for t in tokens if not _GENERIC.fullmatch(t)}


def _tokens(title: str) -> set[str]:
    words = normalize.normalize_name(title).split()
    return {w for w in words if len(w) >= 3 and w not in _NOISE}


# Допуск координат того самого майданчика. Один заклад з двох джерел бере точку з OSM і з
# Photon, і вони розходяться на 2–7 м; різні відповіді Photon на одну адресу — на 43–211 м.
# 25 м накриває перше; друге зливається лише в межах міста й потрапляє в `near_miss_pairs`. Від хибного злиття
# боронить перевірка слів у назві, а два різні заклади в межах однієї будівлі з однаковою
# афішею на ту саму хвилину неправдоподібні.
SAME_PLACE_METRES = 25.0
# Далі за це різні назви майданчиків — різні події, хоч назва та сама: PubQuiz і «Новорічний бал» ідуть тієї самої
# хвилини в кількох закладах. Ближче — перенос у сусідній зал чи інша назва того самого місця.
OTHER_VENUE_METRES = 1000.0
_VENUE_NOISE = {"театр", "театру", "центр", "центру", "будинок", "палац", "клуб", "club", "pub", "bar", "бар", "зал", "зала",
                "сцена", "київ", "київський", "львів", "львівський", "одеса", "одеський", "харків", "харківський",
                "дніпро", "дніпровський", "академічний", "національний", "муніципальний", "державний", "обласний",
                "україни", "імені", "музей"}


def _same_venue_name(a: Item, b: Item) -> bool:
    names = [normalize.normalize_name(i.venue_name or "") for i in (a, b)]
    words = [{w for w in name.split() if len(w) >= 3 and w not in _VENUE_NOISE} for name in names]
    return bool(names[0]) and names[0] == names[1] or bool(words[0] & words[1])


def _same_show_apart(a: Item, b: Item) -> bool:
    """Та сама подія, хоч точки розійшлись далі за будівлю: одна назва вкладена в другу (двох спільних слів замало),
    і майданчик названо так само або він поруч."""
    ta, tb = _tokens(a.title), _tokens(b.title)
    sa, sb = _specific(ta), _specific(tb)
    same_venue = _same_venue_name(a, b)
    if not sa or not sb:                               # «Новорічний бал»: сама назва нічого не доводить
        return same_venue and bool(ta and tb) and (ta <= tb or tb <= ta)
    return (sa <= sb or sb <= sa) and (same_venue or _metres(a, b) <= OTHER_VENUE_METRES)


def same_event(a: Item, b: Item) -> bool:
    """Чи це та сама подія у двох джерелах.

    Момент має збігатися точно — після поправки часових поясів він і збігається. Місце має
    збігатися з точністю до будівлі, див. `SAME_PLACE_METRES`. Назви ж порівнюються множинами
    значущих слів, див. `_titles_agree`.

    Обережність тут дорожча за повноту: у MODI о 19:00 того самого дня йдуть «Відео-галерея» і
    «Відкритий клуб» — різні події на одній точці, і злити їх було б гірше, ніж лишити дубль.
    """
    if a.source_slug == b.source_slug:
        return False
    if None in (a.latitude, a.longitude, b.latitude, b.longitude):
        return False
    if a.starts_at != b.starts_at:
        return False
    # Далі за `SAME_PLACE_METRES` зливаємо лише в межах міста й за суворішим правилом (`_same_show_apart`): той самий
    # концерт із двох афіш роз'їжджається на кілометри через геокодинг (Feels Garden — 1,5 км, ATLAS — 3,5 км).
    if _metres(a, b) > SAME_PLACE_METRES and \
            normalize.normalize_name(a.city) != normalize.normalize_name(b.city):
        return False
    # Кіно — лише в одній будівлі: мережі показують той самий фільм у ту саму хвилину в різних залах міста
    # (Multiplex Lavina і Планета Кіно Блокбастер, 20 км; сухий обхід 2026-10-28 зливав 27 таких пар).
    if "cinema" in (a.category, b.category) and _metres(a, b) > SAME_PLACE_METRES:
        return False
    if _metres(a, b) > SAME_PLACE_METRES:
        return _same_show_apart(a, b)
    return _titles_agree(_tokens(a.title), _tokens(b.title))


def _titles_agree(ta: set[str], tb: set[str]) -> bool:
    """Вкладеність або два спільні значущі слова. Одного спільного слова у двох коротких назвах
    замало («вечір джазу» проти «вечір поезії»). Жанрові слова знімає _tokens.
    """
    if not ta or not tb:
        return False
    shared = len(ta & tb)
    shorter = min(len(ta), len(tb))
    return shared == shorter or shared >= 2


def _metres(a: Item, b: Item) -> float:
    """Приблизна відстань. Рівнокутне наближення: на масштабі міста похибка мізерна."""
    lat = math.radians((a.latitude + b.latitude) / 2)
    dx = math.radians(a.longitude - b.longitude) * math.cos(lat)
    dy = math.radians(a.latitude - b.latitude)
    return 6371000 * math.hypot(dx, dy)


def near_miss_pairs(items: list[Item]) -> list[tuple[Item, Item, float]]:
    """Пари, злиті попри розбіжність координат: (переможець, дубль, метри), найдальші перші.

    `same_event` зводить їх за містом, хвилиною й назвою, але принаймні одна з двох точок хибна.
    Дубль зник, хибна точка — ні. Функція нічого не змінює: це список майданчиків для
    aliases.json, щоб обидва джерела приходили до однієї точки.
    """
    by_key = {(i.source_slug, i.source_uid): i for i in items}
    out: list[tuple[Item, Item, float]] = []
    for item in items:
        winner = by_key.get(item.duplicate_of) if item.stage == "duplicate" else None
        if winner is None or None in (item.latitude, winner.latitude):
            continue
        d = _metres(winner, item)
        if d > SAME_PLACE_METRES:
            out.append((winner, item, d))
    return sorted(out, key=lambda p: -p[2])


def undecided_pairs(items: list[Item]) -> list[tuple[Item, Item]]:
    """Пари, які збіглися хвилиною й місцем, але не назвою — тобто де правило за словами пасує.

    Саме тут живуть переклади: «Львів Стартап Сніданок» від DOU і «Lviv Startup Breakfast» від
    йой! — нуль метрів, та сама хвилина, жодного спільного слова. Те саме з «ATTACK ON TITAN»
    проти «Атака титанів». Жодне правило на словах їх не зведе, бо слова різні за визначенням.

    Функція нічого не вирішує: вона лише називає питання, на яке відповідає агент.
    """
    live = [i for i in items if i.stage == "published" and i.latitude is not None]
    out: list[tuple[Item, Item]] = []
    for index, a in enumerate(live):
        for b in live[index + 1:]:
            if a.source_slug == b.source_slug or a.starts_at != b.starts_at:
                continue
            if _metres(a, b) > SAME_PLACE_METRES:
                continue
            if not _titles_agree(_tokens(a.title), _tokens(b.title)):
                out.append((a, b))
    return out


def drop_cross_source_duplicates(items: list[Item], weights: dict[str, float],
                                 agent=None, linked: dict | None = None) -> list[Item]:
    """Лишає канонічну копію — з джерела з вищою вагою — і прибирає решту.

    Канонічність за вагою джерела, а не за порядком обходу: інакше результат залежав би від того,
    яке джерело сьогодні відповіло першим.

    `agent` необовʼязковий. Якщо він є, після звичайного проходу в нього питають про пари, яких
    правило за словами не бере, — і тільки про них. Питати про решту немає сенсу: там відповідь
    уже відома й дешева.

    `linked` — «джерело|uid» → подія з бази (`apply_sql.py run --links`): пару, чиї пропозиції вже в одній
    події, зводимо без агента (R1: рішення агента зберігаються, вдруге не питаємо).
    """
    published = sorted((i for i in items if i.stage == "published"),
                       key=lambda i: (-weights.get(i.source_slug, 0), -i.quality,
                                      i.source_slug, i.source_uid))
    winners: list[Item] = []
    for candidate in published:
        # Найближчий, а не перший: «Новорічний бал» у двох театрах — кожна копія до свого.
        winner = min((w for w in winners if same_event(w, candidate)),
                     key=lambda w: _metres(w, candidate), default=None)
        if winner is None:
            winners.append(candidate)
            continue
        candidate.stage = "duplicate"
        candidate.duplicate_of = (winner.source_slug, winner.source_uid)
        candidate.reject_reason = f"DUPLICATE_OF {winner.source_slug}"
        _absorb(winner, candidate)
        # Переможець за вагою джерела, але точка — за довірою до геокодингу: інакше на мапі
        # лишилась би гірша з двох.
        if _metres(winner, candidate) > SAME_PLACE_METRES and candidate.geo_confidence > winner.geo_confidence:
            for field in ("latitude", "longitude", "venue_ref", "venue_how", "venue_display", "geo_confidence"):
                setattr(winner, field, getattr(candidate, field))

    if agent is not None or linked:
        pairs = undecided_pairs(items)
        event = lambda i: (linked or {}).get(f"{i.source_slug}|{i.source_uid}")
        known = [event(a) is not None and event(a) == event(b) for a, b in pairs]
        asked = [p for p, k in zip(pairs, known) if not k]
        answers = iter(agent.judge_pairs(asked) if agent is not None else [False] * len(asked))
        for (a, b), same in zip(pairs, (True if k else next(answers) for k in known)):
            if not same or a.stage != "published" or b.stage != "published":
                continue
            # Переможець за правилом (вага джерела, якість), а не за моделлю: та лише каже, чи це одна подія.
            keep, drop = ((a, b) if (weights.get(a.source_slug, 0), a.quality)
                          >= (weights.get(b.source_slug, 0), b.quality) else (b, a))
            drop.stage = "duplicate"
            drop.duplicate_of = (keep.source_slug, keep.source_uid)
            drop.reject_reason = f"DUPLICATE_OF {keep.source_slug} (agent)"
            drop.linked = "agent"
            _absorb(keep, drop)
    _resolve_duplicate_roots(items)
    return items


def _absorb(winner: Item, loser: Item) -> None:
    """Переможець злиття бере в копії те, чого в нього нема: інакше воно губилось разом із копією.
    Concert.ua й Internet-Bilet виграють за вагою, але опису не віддають (усі 1162 живі події без
    опису на 2026-10-08), а Badseller — найкраще джерело виконавців — має найнижчу вагу. Артисти
    об'єднуються (свої першими), решта — лише якщо своїх нема."""
    # Зал копії перевіряємо за її власною назвою залу: у переможця вона інша, і «ОАТМК ім. М. Водяного»
    # з «Театр музкомедії (ОАТМК ім. М. Водяного)» інакше пройшов би артистом.
    loser_venues = [loser.venue_name, loser.venue_display]
    winner.artists = artists.merge(winner.artists,
                                   [a for a in loser.artists if not artists.names_venue(a.name, loser_venues)])
    if not winner.description and loser.description:
        winner.description, winner.description_len = loser.description, loser.description_len
    if not winner.text and loser.text:
        winner.text = loser.text
    if not winner.image_url and loser.image_url:
        winner.image_url = loser.image_url
    if winner.price_min is None and loser.price_min is not None:
        winner.price_min = loser.price_min
    if winner.is_free is None and loser.is_free is not None:
        winner.is_free = loser.is_free


def _resolve_duplicate_roots(items: list[Item]) -> None:
    """Дубль дубля посилається на кінцевого переможця: пропозиція копії йде в подію переможця, а проміжний
    переможець — сам дубль і своєї події не має (агент зливає вже зведену пару; переможець згортання одного
    продавця програє іншому джерелу). Переможець знає свої копії (`members`): якщо його пропозиції в базі ще
    нема, група йде в подію, де вже є пропозиція копії (липка ідентичність, R1)."""
    by_key = {(i.source_slug, i.source_uid): i for i in items}
    for item in items:
        item.members = []
    for item in items:
        if item.stage != "duplicate" or not item.duplicate_of:
            continue
        root, seen = by_key.get(tuple(item.duplicate_of)), set()
        while root is not None and root.stage == "duplicate" and root.duplicate_of and id(root) not in seen:
            seen.add(id(root))
            root = by_key.get(tuple(root.duplicate_of))
        if root is not None and root.stage == "published":
            item.duplicate_of = (root.source_slug, root.source_uid)
            root.members.append((item.source_slug, item.source_uid))
