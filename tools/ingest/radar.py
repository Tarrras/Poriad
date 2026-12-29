"""Події з Instagram закладів, клубів і спільнот міста (marketing/radar/<місто>.json).

Чернетки подій пише скіл organizer-radar. З 21.12 (рішення Тараса) беремо все, що знайшов радар: назва, час, місце,
ціна, посилання на пост, а з 23.12 — і опис: у чернетці він наш, а не текст поста. Акаунт з `optout` не беремо
зовсім. Решту пайплайну (геокодер, дублікати з афішами, якість, SQL) вони проходять, як будь-яка афіша.
"""
from __future__ import annotations

import argparse
import datetime as dt
import json
import os
import pathlib
import re

from . import place_cards
from .geocode import _HOUSE_NUMBER, _STREET_KINDS, CITY_BBOX, canonical_street, looks_like_street
from .normalize import normalize_name

ROOT = pathlib.Path(__file__).resolve().parents[2]
RADAR_DIR = ROOT / "marketing" / "radar"
_PAREN = re.compile(r"\s*\([^)]*\)")
_FREE = re.compile(r"безкоштовн|вхід вільний|вільний вхід", re.I)
TARGET_DB = "PORIAD_TARGET_DB_URL"
# Чернетка, старша за тиждень, могла вже змінитись у пості. Перевірену людиною (`review: ok`) беремо й старшою.
FRESH_DAYS = 7
# Джерело зветься «Instagram»: подія з іншого сайту отримала б чужу мітку «Афіша · Instagram» (docs/event-ingestion.md §2).
INSTAGRAM_POST = re.compile(r"^https://(www\.)?instagram\.com/")


def files() -> dict[str, str]:
    """Місто -> шлях від кореня репозиторію (він іде в event_sources, тож без локальної теки).
    Місто без прямокутника пропускаємо: інакше впаде весь прогін."""
    out: dict[str, str] = {}
    for path in sorted(RADAR_DIR.glob("*.json")):
        try:
            city = json.loads(path.read_text(encoding="utf-8")).get("city")
        except (OSError, ValueError):
            continue
        if city in CITY_BBOX:
            out[city] = str(path.relative_to(ROOT))
    return out


def _offers(price) -> dict | None:
    text = str(price or "")
    if _FREE.search(text):
        return {"price": "0", "priceCurrency": "UAH"}
    m = re.search(r"\d[\d\s]*", text)
    return {"price": m.group(0).replace(" ", ""), "priceCurrency": "UAH"} if m else None


def _place(raw, city: str) -> tuple[str, str]:
    """«Назва, вул. Грецька, 7, Одеса (з біо)» -> («Назва», «вул. Грецька, 7»): назва йде в пошук закладу,
    вулиця — геокодеру. Примітки в дужках і саме місто відкидаємо; без назви вся адреса — вулиця."""
    parts = [p.strip() for p in _PAREN.sub("", str(raw or "")).split(",")]
    parts = [p for p in parts if p and p.lower() != city.lower()]
    if not parts:
        return "", ""
    name, rest = ("", parts) if looks_like_street(", ".join(parts[:2])) else (parts[0], parts[1:])
    # Вулиця — до першого номера: «ТРЦ …, 4 поверх» після нього геокодер не знаходить.
    street = []
    for part in rest:
        street.append(part)
        if re.search(r"\d", part):
            break
    return name, ", ".join(street)


def _place_tokens(raw, city: str) -> set[str]:
    from .pipeline import _tokens      # тут, а не вгорі: pipeline імпортує radar
    name, street = _place(raw, city)
    return _tokens(name or street)


def _street_key(raw, city: str) -> tuple[frozenset, str] | None:
    """«просп. Українських Героїв, 4» -> ({українських, героїв}, «4»): вулиця без родового слова й номер будинку."""
    _, street = _place(raw, city)
    number = _HOUSE_NUMBER.search(street)
    words = frozenset(w for w in normalize_name(canonical_street(street)).split()
                      if len(w) >= 4 and w not in _STREET_KINDS and not w[0].isdigit())
    return (words, re.sub(r"\W", "", number.group(0).lower())) if number and words else None


def _runs_for_days(event: dict) -> bool:
    try:
        return dt.datetime.fromisoformat(event["ends_at"]) - dt.datetime.fromisoformat(event["starts_at"]) > dt.timedelta(days=1)
    except (KeyError, TypeError, ValueError):
        return False


def same_event(a: dict, b: dict, city: str) -> bool:
    """Та сама подія у двох чернетках (її постять заклад, клуб і куратор) або в чернетці й на prod.

    День спільний, час — теж, якщо названо в обох. Заклади, коли відомі обидва, мають збігатися (слова однієї назви —
    серед слів іншої): «Настолки» щосереди о 19:00 є в кількох барах. Тоді вирішує назва (множини значущих слів, як `pipeline.same_event`) або та сама
    хвилина: «Квіз» у пості бару і «City Quiz #12» у пості клубу — одна гра.
    """
    from .pipeline import _titles_agree, _tokens
    ta, tb = a.get("starts_at"), b.get("starts_at")
    if str(a.get("day")) != str(b.get("day")) or (ta and tb and ta != tb):
        return False
    pa, pb = _place_tokens(a.get("place"), city), _place_tokens(b.get("place"), city)
    # Місце — лише вкладеністю: «Одеський обласний театр ляльок» і «…обласний центр культури» мають два спільні слова.
    # Не вклались — та сама вулиця з номером: у кабінеті пишуть лише адресу, без назви закладу («Лямпа» 25.12).
    if pa and pb and not (pa <= pb or pb <= pa):
        sa, sb = _street_key(a.get("place"), city), _street_key(b.get("place"), city)
        if not (sa and sb and sa[1] == sb[1] and (sa[0] <= sb[0] or sb[0] <= sa[0])):
            return False
    # Дві виставки музей часто відкриває в одну хвилину: для них вирішує лише назва.
    return _titles_agree(_tokens(a.get("title") or ""), _tokens(b.get("title") or "")) \
        or bool(ta and ta == tb and pa and pb and not (_runs_for_days(a) or _runs_for_days(b)))


# Хто лишається з дублів: зі згодою, далі сам організатор (клуб, спільнота), далі заклад, що приймає, далі простір.
_HOST_RANK = {"venue": 1, "space": 2}


def duplicates(events: dict, accounts: dict, city: str) -> dict[str, str]:
    """Ключ дубля -> ключ чернетки, що лишається."""
    def rank(key):
        account = accounts.get(events[key].get("account")) or {}
        return (not account.get("consent"), _HOST_RANK.get(account.get("kind"), 0), key)
    out: dict[str, str] = {}
    keys = sorted(events, key=rank)
    for i, key in enumerate(keys):
        if key in out:
            continue
        for other in keys[i + 1:]:
            if other not in out and same_event(events[key], events[other], city):
                out[other] = key
    return out


def key_clashes(events: dict, today: str) -> dict[str, str]:
    """Ключ чернетки -> ключ ранішої з тим самим постом і часом: в імпорті в них один `source_uid`, і одна
    перезаписала б іншу. Самі ключі не розводимо: залежали б від сусідніх чернеток, а зміна ключа вже поставленої
    події дає дубль на prod і губить учасників."""
    seen, out = {}, {}
    for key, event in events.items():
        if (not event.get("starts_at") or str(event.get("review") or "").startswith("помилка")
                or max(str(event.get("day") or ""), str(event.get("ends_at") or "")[:10]) < today):
            continue
        first = seen.setdefault((event.get("post"), event["starts_at"]), key)
        if first != key:
            out[key] = first
    return out


def prod_matches(events: dict, rows: list[dict], city: str) -> dict[str, str]:
    """Ключ чернетки -> назва тієї самої події на prod. `rows`: title, starts_at (місцевий YYYY-MM-DDTHH:MM),
    address, urls. Подію, яку імпорт уже поставив із цього самого поста, дублем не вважаємо."""
    out = {}
    for key, event in events.items():
        for row in rows:
            other = {"day": row["starts_at"][:10], "starts_at": row["starts_at"], "title": row["title"],
                     "place": row["address"]}
            if event.get("post") not in row["urls"] and same_event(event, other, city):
                out[key] = row["title"]
                break
    return out


def collect(path: str, city: str, now: dt.datetime | None = None,
            live_rows=None) -> tuple[list[dict], dict]:
    """Сирі події у вигляді JSON-LD і звіт: скільки й чому пропущено. `live_rows(city, days)` — опубліковані події
    цілі; чернетку, що збігається з такою (організатор завів її в кабінеті, прийшла з афіші), не беремо."""
    data = json.loads((ROOT / path).read_text(encoding="utf-8"))
    if isinstance(data, list):         # картки «Місць» (places/<місто>.json), джерело `places`
        data = place_cards.drafts(data)
    accounts = data.get("accounts", {})
    day = (now or dt.datetime.now(dt.timezone.utc)).date()
    today, fresh_since = day.isoformat(), (day - dt.timedelta(days=FRESH_DAYS)).isoformat()
    skipped, ready = {}, {}
    for key, event in data.get("events", {}).items():
        account = accounts.get(event.get("account")) or {}
        name, street = _place(event.get("place"), city)
        reason = ("OPT_OUT" if account.get("optout")
                  else "REVIEW_ERROR" if str(event.get("review") or "").startswith("помилка")
                  else "PAST" if max(str(event.get("day") or ""), str(event.get("ends_at") or "")[:10]) < today
                  else "STALE" if event.get("review") != "ok" and str(event.get("extracted") or "") < fresh_since
                  else "INCOMPLETE" if not (event.get("title") and event.get("starts_at") and (name or street)
                                            and str(event.get("post") or "").startswith("https://"))
                  else "NOT_INSTAGRAM" if not (event.get("point") or INSTAGRAM_POST.match(event["post"]))
                  # Уже є з афіші чи іншого джерела (`python3 -m tools.ingest.radar … --prod`): другий пін не ставимо.
                  else "ON_PROD" if event.get("on_prod") is True
                  else None)
        if reason:
            skipped[reason] = skipped.get(reason, 0) + 1
        else:
            ready[key] = event
    # Звірка під час кожного імпорту, а не лише в день чернетки: організатор міг завести подію в кабінеті пізніше.
    # Пропущена чернетка — пропозиція, якої обхід не бачив, тож уже поставлену копію імпорт сам зніме.
    if live_rows is not None and ready:
        found = prod_matches(ready, live_rows(city, sorted({str(e["day"]) for e in ready.values()})), city)
        for key in found:
            del ready[key]
        if found:
            skipped["ON_PROD"] = skipped.get("ON_PROD", 0) + len(found)
    dupes = duplicates(ready, accounts, city)
    if dupes:
        skipped["DUPLICATE"] = len(dupes)
    raw = []
    for key, event in ready.items():
        if key in dupes:
            continue
        name, street = _place(event["place"], city)
        item = {"@type": "Event", "name": event["title"], "startDate": event["starts_at"],
                "endDate": event.get("ends_at"), "url": event["post"],
                # Лише наші слова, не підпис поста: він під авторським правом (docs/event-ingestion.md §8, п. 9).
                "description": event.get("description") or "",
                "location": {"@type": "Place", "name": name,
                             "address": {"streetAddress": street, "addressLocality": city}},
                "_poruch_category": event.get("category")}
        if event.get("point"):
            item["location"] |= {"name": event["point"]["name"], "_poruch_point": event["point"]}
            item["location"]["address"]["streetAddress"] = event["point"]["street"]
        offers = _offers(event.get("price"))
        if offers:
            item["offers"] = offers
        if event.get("image"):
            item["image"] = event["image"]
        raw.append(item)
    # Порожньо, бо все минуло чи радар давно не оновлювали, — нормальний стан, а не зламана афіша.
    return raw, {"skipped": skipped, "valid_empty": True}


# Події міста на дні чернеток з усіма посиланнями на них: пост, з якого імпорт уже поставив подію, — не дубль.
_PROD_ROWS = """
select e.title, to_char(e.starts_at at time zone 'Europe/Kyiv', 'YYYY-MM-DD"T"HH24:MI') starts_at,
       concat_ws(', ', p.name, e.address) address,
       array_remove(array(select o.canonical_url from public.event_offers o where o.event_id = e.id)
                    || e.canonical_url, null) urls
from public.events e left join public.places p on p.id = e.place_id
where e.status = 'published' and e.merged_into is null and e.companion_of is null and e.city = %s
  and (e.starts_at at time zone 'Europe/Kyiv')::date = any(%s::date[])
"""


def _prod_rows(city: str, days: list[str]) -> list[dict]:
    import types
    from .. import apply_sql
    # TARGET_DB ставить `apply_sql.py run`: звіряємо з тією базою, куди пишемо (dev чи prod).
    url = os.environ.get(TARGET_DB) or apply_sql.database_url(types.SimpleNamespace(env=None, db_url=None), writing=False)
    with apply_sql.connect(url, "60s") as conn:
        conn.execute("set default_transaction_read_only = on")
        cur = conn.execute(_PROD_ROWS, (city, days))
        names = [c.name for c in cur.description]
        return [dict(zip(names, row)) for row in cur.fetchall()]


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(prog="python3 -m tools.ingest.radar",
                                 description="Дублі серед чернеток радара і звірка з prod.")
    ap.add_argument("path", help="marketing/radar/<місто>.json")
    ap.add_argument("--prod", action="store_true",
                    help="звірити майбутні чернетки з prod: лише читання, рядок SUPABASE_DB_URL з .env")
    ap.add_argument("--write", action="store_true", help="з --prod: записати on_prod у файл")
    args = ap.parse_args(argv)
    path = pathlib.Path(args.path)
    data = json.loads(path.read_text(encoding="utf-8"))
    city, events = data["city"], data.get("events", {})
    dupes = duplicates(events, data.get("accounts", {}), city)
    for dup, keep in dupes.items():
        print(f"дубль: {dup} — та сама подія, що {keep}; лиши одну чернетку, пост організатора")
    if args.prod:
        today = dt.date.today().isoformat()
        future = {k: e for k, e in events.items() if str(e.get("day")) >= today}
        found = prod_matches(future, _prod_rows(city, sorted({e["day"] for e in future.values()})), city)
        for key, title in found.items():
            print(f"на prod: {key} — «{title}»")
        print(f"майбутніх чернеток {len(future)}, уже на prod {len(found)}, дублів у файлі {len(dupes)}")
        if args.write:
            for key, event in future.items():
                event["on_prod"] = key in found
            path.write_text(json.dumps(data, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    return 1 if dupes else 0


if __name__ == "__main__":
    raise SystemExit(main())
