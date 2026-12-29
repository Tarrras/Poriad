"""Перевіряє стан радара перед збереженням.

python3 validate.py marketing/radar/<місто>.json  — код 1, якщо є помилки.
python3 validate.py                                — самоперевірка самого скрипта.
"""
import datetime as dt
import json
import pathlib
import re
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[4]))
from tools.ingest import radar  # noqa: E402  правило «та сама подія» — одне з імпортом

KINDS = {"venue", "club", "community", "person", "space", "culture"}
FORMATS = {"music", "dj_party", "quiz", "mafia", "boardgames", "standup", "talk_club", "book_club", "workshop",
           "lecture", "screening", "market", "sport", "wellbeing", "networking", "food_wine", "kids", "festival"}
CADENCE = {"weekly", "monthly", "irregular", "one-off", "unknown"}
SIGNUP = {"direct", "telegram", "form", "site", "walk-in", "unknown"}
REJECT = {"dead", "not_city", "no_open_events", "shop_service", "private_agency", "artist_only", "on_afisha",
          "duplicate", "not_events"}
# Записи, перевірені з цього дня, мають усі поля скілу; старіші доповнюються при повторній перевірці.
FULL_SINCE = "2026-11-28"
HANDLE = re.compile(r"^[a-z0-9._]{2,30}$")
DATE = re.compile(r"^\d{4}-\d{2}-\d{2}$")
LOCAL = re.compile(r"^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$")
# Постер, який організатор сам надіслав, — лише з нашого сховища: картинки з Instagram не зберігаємо.
OWN_IMAGE = re.compile(r"^https://[a-z]{20}\.supabase\.co/storage/v1/object/public/event-images/radar/[\w.-]+$")
EVENT_KEY = re.compile(r"^[a-z0-9._]{2,30}/([A-Za-z0-9_-]+|bio)(#\d+)?$")
# Ключі EventCategory, як у parse-announcement/announce.ts (без cinema).
CATEGORIES = {"music", "sport", "art", "food", "games", "outdoors", "social", "comedy", "kids", "tours", "conference"}
EVENT_FIELDS = {"account", "post", "title", "day", "starts_at", "ends_at", "place", "price", "category", "description",
                "recurring", "contact_url", "on_prod", "extracted", "review", "image"}


def check_events(d, errors, warnings, others):
    for k, e in d.get("events", {}).items():
        p = f"подія {k}:"
        if not EVENT_KEY.match(k):
            errors.append(f"{p} ключ — <нік>/<id поста>[#n] або <нік>/bio")
        extra = set(e) - EVENT_FIELDS
        if extra:
            errors.append(f"{p} зайві поля {sorted(extra)} (картинок і повних підписів не зберігаємо)")
        if e.get("account") != k.split("/")[0]:
            errors.append(f"{p} account не збігається з ключем")
        elif e["account"] not in d["accounts"]:
            warnings.append(f"{p} @{e['account']} уже не в accounts")
        if not (str(e.get("post", "")).startswith("https://www.instagram.com/") or re.search(r"/bio(#\d+)?$", k)):
            errors.append(f"{p} post — посилання на пост Instagram")
        if not 3 <= len(e.get("title") or "") <= 120:
            errors.append(f"{p} title — 3–120 символів")
        if not DATE.match(str(e.get("day"))):
            errors.append(f"{p} day — YYYY-MM-DD")
        st, en = e.get("starts_at"), e.get("ends_at")
        if st is not None and not (LOCAL.match(str(st)) and str(st).startswith(str(e.get("day")))):
            errors.append(f"{p} starts_at — YYYY-MM-DDTHH:MM того ж дня, що day, або null")
        if en is not None and (st is None or not LOCAL.match(str(en)) or en <= st):
            errors.append(f"{p} ends_at — пізніше за starts_at або null")
        if e.get("category") not in CATEGORIES:
            errors.append(f"{p} category — одне з {sorted(CATEGORIES)}")
        if not 1 <= len(e.get("description") or "") <= 200:
            errors.append(f"{p} description — 1–200 символів своїми словами")
        if e.get("image") is not None and not OWN_IMAGE.match(str(e["image"])):
            errors.append(f"{p} image — лише постер від організатора в нашому сховищі event-images/radar/")
        if not isinstance(e.get("on_prod"), bool):
            errors.append(f"{p} on_prod — true або false")
        if not DATE.match(str(e.get("extracted"))):
            errors.append(f"{p} extracted — YYYY-MM-DD")
        r = e.get("review")
        if r is not None and r != "ok" and not str(r).startswith("помилка:"):
            errors.append(f"{p} review — null, «ok» або «помилка: …»")
    dupes = radar.duplicates(d.get("events", {}), d["accounts"], d["city"])
    for dup, keep in dupes.items():
        errors.append(f"подія {dup}: та сама, що {keep}. Одна подія — одна чернетка: лиши пост організатора")
    # Свої чернетки першими: збіг двох чужих файлів тут не показуємо.
    for clash, first in radar.key_clashes({**d.get("events", {}), **others}, d["updated"]).items():
        if first in d.get("events", {}) and not {clash, first} & set(dupes):
            errors.append(f"подія {clash}: той самий post і starts_at, що в {first}, — імпорт залишить одну з двох. "
                          "Додай ?img_index=N до post тієї, якої ще нема на prod; post поставленої не чіпай")


def check(d, others=None):
    """`others` — чернетки інших міст, ключ «<файл>: <ключ>»: пост мережі закладів буває у двох містах."""
    errors, warnings = [], []
    missing_top = [k for k in ("city", "updated", "accounts", "curators", "queue", "rejected", "threads_seen") if k not in d]
    if missing_top:
        return [f"нема полів: {', '.join(missing_top)}"], warnings
    today = d["updated"]
    stale = (dt.date.fromisoformat(today) - dt.timedelta(days=90)).isoformat()

    where = {}
    for part in ("accounts", "curators", "rejected", "queue"):
        for h in d[part]:
            if h in where:
                errors.append(f"@{h} одночасно в {where[h]} і {part}")
            where.setdefault(h, part)
            if not HANDLE.match(h):
                errors.append(f"@{h} ({part}): нікнейм лише малими латинськими, цифри, . і _")

    incomplete = 0
    for h, a in d["accounts"].items():
        p = f"@{h}:"
        if a.get("net") not in ("ig", "threads"):
            errors.append(f"{p} net — ig або threads")
        if a.get("kind") not in KINDS:
            errors.append(f"{p} kind — одне з {sorted(KINDS)}")
        if a.get("priority") not in ("A", "B", "C"):
            errors.append(f"{p} priority — A, B або C")
        what = a.get("what") or ""
        if not 20 <= len(what) <= 170:
            errors.append(f"{p} what — 20–170 символів, зараз {len(what)}")
        for f in ("first_seen", "checked"):
            if not DATE.match(str(a.get(f))):
                errors.append(f"{p} {f} — YYYY-MM-DD")
        if not a.get("source"):
            errors.append(f"{p} source порожній")
        lp = a.get("last_post")
        if lp is not None:
            if not DATE.match(str(lp)):
                errors.append(f"{p} last_post — YYYY-MM-DD або null")
            elif lp > today:
                errors.append(f"{p} last_post пізніше за updated")
            elif lp < stale:
                errors.append(f"{p} останній пост {lp}, понад 90 днів — перенеси в rejected з dead")
        if a.get("followers") is not None and not isinstance(a["followers"], int):
            errors.append(f"{p} followers — ціле число або null")
        if a.get("note") is not None and not str(a["note"]).startswith("сумнів:"):
            errors.append(f"{p} note — лише «сумнів: …»")
        if a.get("consent") is not None and not DATE.match(str(a["consent"])[:10]):
            errors.append(f"{p} consent — «YYYY-MM-DD: як погодились»")
        if a.get("note") and a.get("priority") != "C":
            errors.append(f"{p} зі сумнівом пріоритет C")
        if a.get("priority") == "A" and (lp is None or a.get("kind") == "culture"):
            warnings.append(f"{p} A без дати останнього поста чи для культури — рубрика каже не вище B")
        if str(a.get("checked")) >= FULL_SINCE:
            if not a.get("formats") or not set(a["formats"]) <= FORMATS:
                errors.append(f"{p} formats — непорожній список з {sorted(FORMATS)}")
            if a.get("cadence") not in CADENCE:
                errors.append(f"{p} cadence — одне з {sorted(CADENCE)}")
            if a.get("signup") not in SIGNUP:
                errors.append(f"{p} signup — одне з {sorted(SIGNUP)}")
            if not str(a.get("evidence", "")).startswith(("https://", "біо:")):
                errors.append(f"{p} evidence — посилання на пост або «біо: …» з подією")
        elif not all(a.get(f) for f in ("formats", "cadence", "signup", "evidence")):
            incomplete += 1
    if incomplete:
        warnings.append(f"{incomplete} акаунтів без formats/cadence/signup/evidence — доповнюй при повторній перевірці")

    uncoded = [h for h, why in d["rejected"].items() if str(why).split(":")[0] not in REJECT]
    for h in uncoded:
        errors.append(f"rejected @{h}: причина без коду, зараз «{d['rejected'][h]}»")
    if uncoded:
        errors.append(f"коди причин: {', '.join(sorted(REJECT))}")

    if not isinstance(d["queue"], dict):
        errors.append("queue — словник «нік: звідки й що відомо»")
    else:
        errors += [f"queue @{h}: порожнє «звідки»" for h, why in d["queue"].items() if not str(why).strip()]

    for q, day in d.get("google_queries", {}).items():
        if day is not None and not DATE.match(str(day)):
            errors.append(f"google_queries «{q}»: дата YYYY-MM-DD або null")

    for h, c in d["curators"].items():
        if not c.get("note"):
            errors.append(f"curators @{h}: порожній note")

    seen = {}
    for h in where:
        key = re.sub(r"[._]", "", h)
        if key in seen:
            warnings.append(f"схожі ніки @{seen[key]} і @{h} — можливо, дубль")
        seen.setdefault(key, h)
    if len(set(d["threads_seen"])) != len(d["threads_seen"]):
        warnings.append("threads_seen має повтори")
    check_events(d, errors, warnings, others or {})
    return errors, warnings


def selftest():
    good = {"net": "ig", "kind": "club", "what": "Квіз у барі на Грецькій, щосереди о 19:00, 200 грн",
            "formats": ["quiz"], "cadence": "weekly", "signup": "direct", "evidence": "https://instagram.com/p/x/ — 03.12 квіз",
            "followers": 900, "last_post": "2026-12-01", "priority": "A", "source": "odesa.for.you",
            "first_seen": "2026-12-03", "checked": "2026-12-03"}
    d = {"city": "Одеса", "updated": "2026-12-03", "accounts": {"quiz_bar": good}, "curators": {},
         "queue": {"new_club": "odesa.for.you 02.12: настолки"}, "rejected": {"old_bar": "dead: затих з 2024"},
         "threads_seen": [],
         "events": {"quiz_bar/DgABC": {"account": "quiz_bar", "post": "https://www.instagram.com/p/DgABC/",
                                       "title": "Квіз за «Друзями»", "day": "2026-12-09", "starts_at": "2026-12-09T19:00",
                                       "ends_at": None, "place": "Бар (заклад акаунта)", "price": "200 грн",
                                       "category": "games", "description": "Командний квіз на 6 раундів.",
                                       "recurring": "щосереди 19:00", "contact_url": None, "on_prod": False,
                                       "extracted": "2026-12-03", "review": None}}}
    assert check(d) == ([], []), check(d)
    twin = dict(d["events"]["quiz_bar/DgABC"], title="Лекція про каву", place="Кавʼярня")
    errors, _ = check(d, {"lviv.json: quiz_bar/DgABC": twin})
    assert len(errors) == 1 and "img_index" in errors[0], errors
    errors, _ = check(dict(d, events={**d["events"], "quiz_bar/DgABC#2": twin}))
    assert len(errors) == 1 and "img_index" in errors[0], errors
    ev = dict(d["events"]["quiz_bar/DgABC"], starts_at="2026-12-10T19:00", category="cinema", image="x.jpg", caption="x")
    errors, _ = check(dict(d, events={"quiz_bar/DgABC": ev}))
    for part in ("starts_at", "category", "зайві поля", "image"):
        assert any(part in e for e in errors), (part, errors)
    bad = dict(good, evidence="", last_post="2026-01-01", what="Бар", note="треба глянути")
    d2 = dict(d, accounts={"quiz_bar": bad, "quiz.bar": good}, queue={"quiz_bar": ""}, rejected={"x": "мертвий"})
    errors, warnings = check(d2)
    for part in ("evidence", "понад 90 днів", "what", "одночасно", "rejected @x", "note", "пріоритет C", "порожнє"):
        assert any(part in e for e in errors), (part, errors)
    assert any("схожі ніки" in w for w in warnings), warnings
    print("selftest ok")


if __name__ == "__main__":
    if len(sys.argv) == 1:
        selftest()
        sys.exit(0)
    path = pathlib.Path(sys.argv[1]).resolve()
    others = {f"{f.name}: {k}": e for f in sorted(path.parent.glob("*.json")) if f != path
              for k, e in json.loads(f.read_text(encoding="utf-8")).get("events", {}).items()}
    errors, warnings = check(json.loads(path.read_text(encoding="utf-8")), others)
    for w in warnings:
        print("увага:", w)
    for e in errors:
        print("помилка:", e)
    print(f"{len(errors)} помилок, {len(warnings)} попереджень")
    sys.exit(1 if errors else 0)
