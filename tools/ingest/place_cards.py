"""Картки «Місць» (`places/*.json`) → SQL для `public.places`.

    python3 -m tools.ingest.place_cards > cards.sql
    python3 tools/apply_sql.py dump cards.sql --env dev --apply     # prod — після «так» власника
    python3 -m tools.ingest.place_cards --check [ref …]             # чи досі ці цитати на сторінках закладів

Файл — джерело правди: міняємо рядок і записуємо файл знову. Заклад просить прибрати — `"off": true`: картка
зникає, а майданчик, його події й підписники лишаються. `ref`, `proof` і `todo` у базу не йдуть, але без доказу
(`proof`) до кожного заповненого поля запису не буде: вигаданий опис однієї картки вже довелось виправляти.
Опис (`about`) — речення нашими словами, під кожним дослівна цитата зі сторінки закладу; з `until` — до цього дня, з `now` — у блоці «Зараз тут».
Події закладу (`events`) шукає й записує завдання за скілом places-events, а не щоденний імпорт:
    python3 tools/apply_sql.py run --env dev --apply -- --source places
"""
from __future__ import annotations

import datetime as dt
import json
import re
import sys
from collections import Counter
from html import unescape
from pathlib import Path

from .normalize import DESCRIPTION_LIMIT

ROOT = Path(__file__).with_name("places")
CITIES = {"odesa": "Одеса"}
GENRES = {"music", "sport", "art", "food", "games", "outdoors", "social", "comedy", "kids", "tours", "conference"}
PLACE = ("name", "city", "address", "latitude", "longitude", "source")
CARD = ("genre", "kind", "about", "price", "hours", "link", "phone", "checked_at", "until")
STALE_DAYS = {"price": 183, "hours": 365}
ABOUT_LIMIT = 1500
LONGEST_RUN = dt.timedelta(days=730)      # довше — постійна експозиція, вона описана текстом
QUOTE_WORDS = 15          # цитата — доказ, а не копія тексту (docs/event-ingestion.md §8)


def load() -> list[dict]:
    return [{**row, "city": CITIES[path.stem]} for path in sorted(ROOT.glob("*.json"))
            for row in json.loads(path.read_text(encoding="utf-8"))]


def files() -> dict[str, str]:
    """Місто -> шлях від кореня репозиторію для джерела `places`."""
    return {CITIES[path.stem]: f"tools/ingest/places/{path.name}" for path in sorted(ROOT.glob("*.json"))}


def drafts(cards: list[dict]) -> dict:
    """Події закладів у вигляді файла радара (radar.collect): точка картки, бо картку й подію звʼязує той самий майданчик.
    Подія в іншому будинку закладу має свою `point`: вона стоїть на мапі там, а не на картці."""
    return {"accounts": {}, "events": {
        f"{card['ref']}-{event['starts_at']}-{event['title']}": {
            **{k: event.get(k) for k in ("title", "starts_at", "ends_at", "price", "category", "description")},
            "image": event.get("image"), "day": event["starts_at"][:10], "place": f"{card['name']}, {card['address']}", "post": event["url"], "review": "ok",
            "point": event.get("point") or {"lat": card["latitude"], "lon": card["longitude"], "name": card["name"], "street": card["address"]}}
        for card in cards if not card.get("off") for event in card.get("events") or []}}


def _https(value) -> bool:
    return isinstance(value, str) and value.startswith("https://")


def _seen(card: dict, field: str) -> str | None:
    """`date` — дата самого доказу, `seen` — день, коли ми читали сторінку без дати."""
    proof = (card.get("proof") or {}).get(field) or {}
    return proof.get("date") or proof.get("seen")


def _quoted(proof) -> bool:
    return bool(proof) and all(_https(p.get("url")) and p.get("quote") and len(p["quote"].split()) <= QUOTE_WORDS for p in proof)


def _day(value) -> bool:
    try:
        return bool(dt.date.fromisoformat(value))
    except (TypeError, ValueError):
        return False


def _about_problems(card: dict) -> list[str]:
    about = card.get("about") or []
    out = [f"речення без доказу: {s.get('text')}" for s in about if not (s.get("text") and _quoted(s.get("proof")))]
    out += [f"until не день: {s['until']}" for s in about if "until" in s and not _day(s["until"])]
    # Без дня «Зараз тут» обіцяло б стару виставку, доки живе картка. Кінця не оголосили — ставимо місяць.
    if any("now" in s and "until" not in s for s in about):
        out.append("`now` без `until`")
    # Коли мине останній `until`, картка лишилась би без опису; `now` іде окремим блоком.
    if not any("until" not in s and "now" not in s for s in about):
        out.append("нема сталого речення")
    if sum(len(s.get("text") or "") + 1 for s in about) > ABOUT_LIMIT:
        out.append(f"опис довший за {ABOUT_LIMIT}")
    for event in card.get("events") or []:
        if not (event.get("title") and _day(str(event.get("starts_at"))[:10]) and len(event["starts_at"]) == 16
                and event.get("category") in GENRES and _https(event.get("url")) and _quoted(event.get("proof"))):
            out.append(f"подія без назви, часу, жанру, посилання чи доказу: {event.get('title')}")
        elif (event.get("ends_at") or "9") <= event["starts_at"] or event.get("image") and not _https(event["image"]):
            out.append(f"подія закінчується до початку або картинка не https: {event['title']}")
        elif event.get("ends_at") and dt.date.fromisoformat(event["ends_at"][:10]) - dt.date.fromisoformat(event["starts_at"][:10]) > LONGEST_RUN:
            out.append(f"постійна експозиція, а не подія: {event['title']}")
        elif "point" in event and not all(event["point"].get(k) for k in ("lat", "lon", "name", "street")):
            out.append(f"точка події без координат, назви чи вулиці: {event['title']}")
        elif len(event.get("description") or "") > DESCRIPTION_LIMIT:
            out.append(f"опис події довший за {DESCRIPTION_LIMIT}, імпорт його обріже: {event['title']}")
    return out


def stale(card: dict, today: dt.date) -> list[str]:
    """Застаріле не показуємо, але й запис не спиняємо: інакше стара ціна одного закладу не дала б прибрати інший."""
    # «2026-03» — місяць без дня: рахуємо від першого числа.
    return [field for field, days in STALE_DAYS.items() if not card.get("off") and card.get(field) and (seen := _seen(card, field))
            and (today - dt.date.fromisoformat(f"{seen}-01"[:10])).days > days]


def problems(cards: list[dict], today: dt.date) -> list[str]:
    out = []
    for key, of in (("id", lambda c: c["id"]), ("точка", lambda c: (c["latitude"], c["longitude"]))):
        out += [f"{value}: {key} двічі" for value, n in Counter(map(of, cards)).items() if n > 1]
    for card in cards:
        if card.get("off"):
            continue
        bad, proof = [], card.get("proof") or {}
        bad += [f"нема {field}" for field in ("name", "address", "genre", "kind", "about", "checked_at") if not card.get(field)]
        if card.get("genre") not in GENRES:
            bad.append(f"жанр {card.get('genre')}")
        bad += _about_problems(card)
        bad += [f"{field} без доказу" for field in ("price", "hours", "address", "phone", "checked_at")
                if card.get(field) and not (proof.get(field) or {}).get("url")]
        if card.get("link") and not _https(card["link"]):
            bad.append("link не https")
        if (card.get("checked_at") or "") > today.isoformat():
            bad.append("checked_at у майбутньому")
        bad += [f"{field}: доказ без дати" for field in STALE_DAYS if card.get(field) and not _seen(card, field)]
        out += [f"{card.get('name')}: {line}" for line in bad]
    return out


def to_sql(cards: list[dict], today: dt.date) -> str:
    """Чужий рядок на тій самій точці ламає унікальність координат і відкочує весь запис: перейменувати чужий
    майданчик не можна. `owner_id` і `slug` не чіпаємо: сторінку вже міг забрати власник."""
    from .emit import _lit      # тут, а не вгорі: emit → pipeline → radar імпортує цей модуль
    fields = PLACE + CARD
    rows = []
    for card in cards:
        row = {**card, "source": "manual", **dict.fromkeys(CARD if card.get("off") else stale(card, today))}
        if row["about"]:
            row["about"] = json.dumps([{k: s[k] for k in ("text", "until", "now") if k in s} for s in row["about"]], ensure_ascii=False)
        values = [_lit(card["id"]) + "::uuid"]
        values += [_lit(row.get(f)) + ("::date" if f in ("checked_at", "until") else "::jsonb" if f == "about" else "") for f in fields]
        rows.append("  (" + ",".join(values) + ")")
    return (f"insert into public.places as p (id,{','.join(fields)})\nvalues\n" + ",\n".join(rows)
            + "\non conflict (id) do update set\n  " + ", ".join(f"{f}=excluded.{f}" for f in fields) + ", updated_at=now()\n"
            + f"where ({','.join('p.' + f for f in fields)}) is distinct from ({','.join('excluded.' + f for f in fields)});\n")


_SAME = str.maketrans({"’": "'", "ʼ": "'", "`": "'", "‘": "'", "–": "-", "—": "-", "‒": "-", "‑": "-", "«": '"', "»": '"',
                       "“": '"', "”": '"', "„": '"', "₴": "грн", "\u00ad": None, "\u200b": None, "\ufeff": None})


def _plain(text: str) -> str:
    """Лапки, тире й пробіли сайти ставлять по-різному: цитату порівнюємо без них."""
    return " ".join(text.replace("…", "...").translate(_SAME).lower().split())


def page_text(body: str) -> str:
    body = re.sub(r"(?is)<(script|style|noscript)\b.*?</\1>", " ", body)
    return _plain(unescape(re.sub(r"(?s)<[^>]+>", " ", body)))


def check(cards: list[dict], get) -> tuple[int, int, list[str]]:
    """(знайдено, прочитано, розбіжності): чи досі кожна цитата стоїть на сторінці. Instagram не відкриваємо."""
    pages, found, read, out = {}, 0, 0, []
    for card in cards:
        proofs = [p for s in (card.get("about") or []) + (card.get("events") or []) for p in s["proof"]]
        proofs += [p for f in STALE_DAYS for p in ((card.get("proof") or {}).get(f) or {}).get("quotes", [])]
        for p in proofs:
            if "instagram.com/" in p["url"]:
                continue
            if p["url"] not in pages:
                try:
                    answer = get(p["url"], delay=1.0)
                    pages[p["url"]] = page_text(answer.body) if answer.status == 200 else ""
                except (OSError, ValueError) as exc:
                    pages[p["url"]] = ""
                    out.append(f"{card['name']}: не прочитано {p['url']}: {exc}")
            if not pages[p["url"]]:
                continue
            read += 1
            if _plain(p["quote"]).replace(" ", "") in pages[p["url"]].replace(" ", ""):
                found += 1
            else:
                out.append(f"{card['name']}: нема «{p['quote']}» на {p['url']}")
    return found, read, out


if __name__ == "__main__":
    every = load()
    if sys.argv[1:2] == ["--check"]:
        from .fetch import get
        hits, seen, lines = check([c for c in every if not c.get("off") and (not sys.argv[2:] or c["ref"] in sys.argv[2:])], get)
        print("\n".join(lines))
        sys.exit(print(f"На сторінках закладів {hits} з {seen} цитат"))
    now = dt.date.today()
    if found := problems(every, now):
        sys.exit("Записувати не можна:\n" + "\n".join(found))
    for card in every:
        for field in stale(card, now):
            print(f"{card['name']}: {field} застаріло ({_seen(card, field)}), пишемо порожнім", file=sys.stderr)
    print(to_sql(every, now), end="")
