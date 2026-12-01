"""Події з Instagram організаторів, які дозволили «Поряд» ставити їхні анонси (marketing/radar/<місто>.json).

Чернетки подій пише скіл organizer-radar; тут лише ті, чий акаунт має `consent`, і без `review: «помилка…»`.
Решту пайплайну (геокодер, дублікати з афішами, якість, SQL) вони проходять, як будь-яка афіша.
"""
from __future__ import annotations

import datetime as dt
import json
import pathlib
import re

from .geocode import CITY_BBOX, looks_like_street

ROOT = pathlib.Path(__file__).resolve().parents[2]
RADAR_DIR = ROOT / "marketing" / "radar"
_PAREN = re.compile(r"\s*\([^)]*\)")
_FREE = re.compile(r"безкоштовн|вхід вільний|вільний вхід", re.I)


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


def collect(path: str, city: str, now: dt.datetime | None = None) -> tuple[list[dict], dict]:
    """Сирі події у вигляді JSON-LD і звіт: скільки й чому пропущено."""
    data = json.loads((ROOT / path).read_text(encoding="utf-8"))
    accounts = data.get("accounts", {})
    today = (now or dt.datetime.now(dt.timezone.utc)).date().isoformat()
    raw, skipped = [], {}
    for event in data.get("events", {}).values():
        account = accounts.get(event.get("account")) or {}
        name, street = _place(event.get("place"), city)
        reason = ("NO_CONSENT" if not account.get("consent")
                  else "REVIEW_ERROR" if str(event.get("review") or "").startswith("помилка")
                  else "PAST" if str(event.get("day") or "") < today
                  else "INCOMPLETE" if not (event.get("title") and event.get("starts_at") and (name or street)
                                            and str(event.get("post") or "").startswith("https://"))
                  else None)
        if reason:
            skipped[reason] = skipped.get(reason, 0) + 1
            continue
        item = {"@type": "Event", "name": event["title"], "startDate": event["starts_at"],
                "endDate": event.get("ends_at"), "url": event["post"],
                "description": event.get("description") or "",
                "location": {"@type": "Place", "name": name,
                             "address": {"streetAddress": street, "addressLocality": city}},
                "_poruch_category": event.get("category")}
        offers = _offers(event.get("price"))
        if offers:
            item["offers"] = offers
        if event.get("image"):
            item["image"] = event["image"]
        raw.append(item)
    # Порожньо, бо ніхто ще не погодився чи все минуло, — нормальний стан, а не зламана афіша.
    return raw, {"skipped": skipped, "valid_empty": True}

