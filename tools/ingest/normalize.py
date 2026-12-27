"""Нормалізація. Три пастки з docs/event-discovery.md §1.3, кожна з поправкою:

A. Час: moemisto.ua позначає локальний час зсувом +0000; karabas.com віддає коректний зсув, але
   момент зсунуто вперед на нього (UTC-момент дорівнює правильному локальному часу).
   Поправка — tz_policy джерела, а не if у парсері.
B. Місто в URL не означає місто події: береться з addressLocality.
C. Опис захищений авторським правом: обрізається до DESCRIPTION_LIMIT, повний за canonical_url.
"""
from __future__ import annotations

import datetime as dt
import hashlib
import html
import math
import re
import unicodedata

from .extract import offers_of, place_of

TITLE_MIN, TITLE_MAX = 3, 120          # CHECK на public.events.title

# Дзеркало CHECK на events.category і Rules.categories: конвеєр не має тихо писати вигадану категорію.
CATEGORIES = ("music", "sport", "art", "food", "games", "outdoors", "social", "comedy", "kids",
              "tours", "conference", "cinema")
DESCRIPTION_LIMIT = 200                # межа з docs/event-ingestion.md, розділ 8, пункт 2

try:
    from zoneinfo import ZoneInfo

    def _tz(name: str):
        return ZoneInfo(name)
except Exception:                      # pragma: no cover
    _tz = None


class _KyivFallback(dt.tzinfo):
    """EET/EEST без бази tzdata: остання неділя березня — остання неділя жовтня.

    Потрібен лише там, де в системі немає tzdata. Для інших поясів не годиться, тому
    використовується виключно як запасний варіант для Europe/Kyiv.
    """

    @staticmethod
    def _last_sunday(year: int, month: int) -> dt.datetime:
        d = dt.date(year, month, 31) if month != 4 else dt.date(year, month, 30)
        while d.month != month:
            d -= dt.timedelta(days=1)
        d -= dt.timedelta(days=(d.weekday() + 1) % 7)
        return dt.datetime(d.year, d.month, d.day, 3)

    def _dst_on(self, d: dt.datetime) -> bool:
        naive = d.replace(tzinfo=None)
        return self._last_sunday(d.year, 3) <= naive < self._last_sunday(d.year, 10)

    def utcoffset(self, d):
        return dt.timedelta(hours=3 if d and self._dst_on(d) else 2)

    def dst(self, d):
        return dt.timedelta(hours=1) if d and self._dst_on(d) else dt.timedelta(0)

    def tzname(self, d):
        return "EEST" if d and self._dst_on(d) else "EET"


def zone(name: str):
    if _tz is not None:
        try:
            return _tz(name)
        except Exception:
            pass
    return _KyivFallback()


# ---- Текст

# Невидимі керівні символи: TicketsBox дописує U+200E до назви міста, і «Одеса» стає іншим рядком.
# Одинокий сурогат (Cs) з JSON `\ud800` не кодується в UTF-8 і валив запис усього дампу.
def _visible(s: str) -> str:
    return "".join(c for c in s if c in "\n\t" or unicodedata.category(c) not in ("Cf", "Cc", "Cs"))


# Межа URL у CHECK таблиці events (canonical_url, image_url).
URL_LIMIT = 2048


def clean_url(value) -> str:
    """Посилання без невидимих символів; задовге — порожнє. Без html.unescape: `&reg…` у запиті
    він перетворив би на «®», і ключ події змінився б."""
    s = _visible(str(value or "")).strip()
    return s if len(s) <= URL_LIMIT else ""


def clean_text(value) -> str:
    if not value:
        return ""
    if isinstance(value, (list, tuple)):
        value = next((v for v in value if v), "")
    s = str(value)
    for _ in range(3):                             # dou віддає `&amp;amp;`: одного розкодування мало
        decoded = html.unescape(s)
        if decoded == s:
            break
        s = decoded
    s = re.sub(r"<[^>]+>", " ", s)                 # у описах трапляється розмітка
    s = s.replace("\r\n", "\n").replace("\r", "\n")
    s = unicodedata.normalize("NFC", s)
    s = _visible(s)
    s = re.sub(r"[ \t ]+", " ", s)
    s = re.sub(r" ?\n ?", "\n", s)                 # «абзац \n \n \n Наступний»: рядки з пробілів не тримали \n{3,}
    return re.sub(r"\n{3,}", "\n\n", s).strip()


# Badseller віддає опис, з якого абзаци вирізано без пробілу: «Комедія на одну діюЗустрічайте…»,
# «дію.Тривалість», «АКАДЕМІЯ СМІХУКомедія». Справжній розрив не відновити — ставимо крапку з пробілом.
# Після великої — справжня мала, без апострофа: «ПРЕМ'ЄРА» — одне слово.
_UPPER, _LOWER = "А-ЯІЇЄҐ", "а-яіїєґ'’"
_GLUED_WORD = re.compile(rf"\b([{_UPPER}]?[{_LOWER}]+)(?=[{_UPPER}][а-яіїєґ]|[{_UPPER}]{{3}})")
_GLUED_CAPS = re.compile(rf"\b([{_UPPER}]{{3,}})(?=[{_UPPER}][а-яіїєґ])")
_GLUED_DOT = re.compile(rf"(?<=[{_LOWER}])\.(?=[{_UPPER}])")


def unglue(text: str) -> str:
    """Розклеює речення опису на межі абзацу. Слово з великої літери коротше за 5 літер не чіпаємо:
    так пишуть назви («МакДонах», «ВиноГрай», «ТікТок»), а склеєні імена й слова довші («РезніковичОрганізація»)."""
    def word(m):
        w = m.group(1)
        return w + ". " if w[0].islower() or len(w) >= 5 else w
    text = _GLUED_WORD.sub(word, text)
    text = _GLUED_CAPS.sub(r"\1. ", text)
    return _GLUED_DOT.sub(". ", text)


def clip(text: str, limit: int) -> str:
    """Обрізання по межі слова: обрив посеред слова читається як помилка застосунку."""
    text = text.strip()
    if len(text) <= limit:
        return text
    cut = text[:max(0, limit - 1)].rstrip()
    space = cut.rfind(" ")
    if space > limit * 0.6:
        cut = cut[:space]
    return cut.rstrip(" ,.;:—-") + "…"


def normalize_title(raw) -> str | None:
    t = clean_text(raw)
    t = re.sub(r"\s*\|\s*$", "", t)
    if len(t) < TITLE_MIN:
        return None
    return clip(t, TITLE_MAX) if len(t) > TITLE_MAX else t


# Наша назва міста -> як його пишуть джерела (укр., рос., лат.).
CITY_ALIASES = {
    "Київ": {"київ", "киев", "kyiv", "kiev"},
    "Львів": {"львів", "львов", "lviv"},
    "Харків": {"харків", "харьков", "kharkiv", "kharkov"},
    "Одеса": {"одеса", "одесса", "odesa", "odessa"},
    "Дніпро": {"дніпро", "днепр", "dnipro", "dnepr"},
    "Вінниця": {"вінниця", "винница", "vinnytsia", "vinnytsya", "vinnitsa"},
    "Івано-Франківськ": {"івано-франківськ", "ивано-франковск", "ivano-frankivsk", "ivano-frankovsk"},
    "Чернівці": {"чернівці", "черновцы", "chernivtsi"},
    "Тернопіль": {"тернопіль", "тернополь", "ternopil", "ternopol"},
    "Луцьк": {"луцьк", "луцк", "lutsk"},
    "Рівне": {"рівне", "ровно", "rivne", "rovno"},
    "Ужгород": {"ужгород", "uzhhorod", "uzhgorod"},
    "Хмельницький": {"хмельницький", "хмельницкий", "khmelnytskyi", "khmelnytsky", "khmelnitsky", "khmelnitskiy"},
    "Житомир": {"житомир", "zhytomyr", "zhitomir"},
    "Полтава": {"полтава", "poltava"},
    "Черкаси": {"черкаси", "черкассы", "cherkasy"},
}

# Міста лише для поїздок (`private.trip_cities.trips_only`), назви — літера в літеру як там.
TRIP_CITIES = ("Вінниця", "Івано-Франківськ", "Чернівці", "Тернопіль", "Луцьк", "Рівне", "Ужгород",
               "Хмельницький", "Житомир", "Полтава", "Черкаси")


def canonical_city(raw: str) -> str:
    """Місто з розмітки джерела в нашому написанні, якщо воно відоме («Lviv» → «Львів»);
    інакше текст як є. Окреме слово, а не входження: «Lviv, Ukraine» — так, «Київська область» — ні."""
    text = clean_text(raw).casefold()
    words = set(re.findall(r"[^\W\d_]+", text))                        # «Київ-Центр» — Київ
    # Для міст поїздок дефіс — частина слова: «Переяслав-Хмельницький» — не Хмельницький.
    whole = set(re.findall(r"[^\W\d_]+(?:-[^\W\d_]+)*", text))
    for ours, names in CITY_ALIASES.items():
        if names & (whole if ours in TRIP_CITIES else words):
            return ours
    return clean_text(raw)


def normalize_name(raw: str) -> str:
    """Ключ зіставлення майданчиків: регістр, пунктуація й службові слова прибрані."""
    s = clean_text(raw).lower().replace("ʼ", "'").replace("’", "'")
    s = re.sub(r"^\s*місце проведення\s*:?\s*", "", s)
    s = re.sub(r"[«»\"'`()\[\]{}.,:;!?/\\_—–-]", " ", s)
    s = re.sub(r"\s+", " ", s).strip()
    # «ім.» і «імені» — те саме слово в обох джерелах і в OSM. Розгортаємо в повну форму:
    # «імені» однозначне, «ім» збігається з початком інших слів.
    return re.sub(r"\bім\b", "імені", s)


# ---- Час

_ISO = re.compile(
    r"(?P<date>\d{4}-\d{2}-\d{2})[T ](?P<time>\d{2}:\d{2}(:\d{2})?)(?:\.\d+)?"
    r"(?P<off>Z|[+-]\d{2}:?\d{2})?")


def parse_datetime(raw, tz_policy: str, tz_name: str) -> dt.datetime | None:
    """Повертає aware-datetime згідно з політикою джерела.

    `source`       — вірити зсуву як є (concert.ua);
    `force_local`  — зсув ігнорувати, цифри читати як локальний час (moemisto);
    `utc_is_local` — привести до UTC, а тоді ці цифри прочитати як локальний час (karabas).
    """
    if not raw:
        return None
    m = _ISO.search(str(raw))
    if not m:
        return None
    time_part = m.group("time")
    if len(time_part) == 5:
        time_part += ":00"
    try:
        naive = dt.datetime.fromisoformat(f"{m.group('date')}T{time_part}")
    except ValueError:
        return None

    off = m.group("off")
    if tz_policy == "force_local" or not off:
        return naive.replace(tzinfo=zone(tz_name))
    if off == "Z":
        delta = dt.timedelta(0)
    else:
        sign = 1 if off[0] == "+" else -1
        digits = off[1:].replace(":", "")
        delta = sign * dt.timedelta(hours=int(digits[:2]), minutes=int(digits[2:4]))
    if off != "Z" and (int(digits[:2]) > 23 or int(digits[2:4]) > 59):
        return None
    aware = naive.replace(tzinfo=dt.timezone(delta))
    if tz_policy == "utc_is_local":
        # UTC-момент несе правильний стінний час: читаємо його як локальний час міста.
        return aware.astimezone(dt.timezone.utc).replace(tzinfo=None).replace(tzinfo=zone(tz_name))
    return aware


# Джерела часто не віддають endDate, а ends_at NOT NULL: тривалість за замовчуванням з категорії.
DEFAULT_HOURS = {"music": 3.0, "art": 2.0, "sport": 1.5, "games": 3.0,
                 "food": 2.0, "outdoors": 2.0, "social": 2.0,
                 "comedy": 2.0,          # сет зазвичай година-півтори плюс антракт
                 "cinema": 2.0,          # без тривалості з картки фільму
                 "kids": 1.5}            # дитяча вистава коротша за дорослу


def resolve_end(start: dt.datetime, raw_end, category: str,
                tz_policy: str, tz_name: str) -> tuple[dt.datetime, bool]:
    end = parse_datetime(raw_end, tz_policy, tz_name)
    if end and end > start:
        return end, True
    return start + dt.timedelta(hours=DEFAULT_HOURS.get(category, 2.0)), False


# ---- Категорія

_BY_TYPE = {
    "MusicEvent": "music", "Festival": "music",
    # Стендап — окрема категорія: у скриньці з театром він губиться.
    "ComedyEvent": "comedy",
    "TheaterEvent": "art", "ExhibitionEvent": "art",
    # Кіно — своя категорія (docs/cinema-import.md): розклад кінотеатрів удесятеро більший за театр.
    "ScreeningEvent": "cinema",
    "LiteraryEvent": "art", "DanceEvent": "art",
    "VisualArtsEvent": "art",
    "SportsEvent": "sport", "FoodEvent": "food",
    # Дитяча програма — своя аудиторія; знайдено report.category_gaps.
    "ChildrensEvent": "kids",
    # Ділова подія — не «зустріч»: у `social` конференції губились разом із побаченнями.
    "BusinessEvent": "conference", "EducationEvent": "conference",
    "SocialEvent": "social",
}

# Лексикон — другий щабель після @type, до моделі. Українською й російською, бо джерела двомовні.
_LEXICON = [
    # Екскурсії перед outdoors: інакше міська прогулянка з гідом лишалась би «природою».
    # «Піша прогулянка» — екскурсія, «велопрогулянка» — природа.
    ("tours", r"екскурс|оглядов[аі]|квест|спадщин|кам.?яниц|вежа|катедр|гімназі|дендрарій|"
              r"піш[аоі][^|]{0,3}прогулянк|прогулянка містом|"
              r"каплиц|садиб|вілла|палац[уі]\b|старе місто|підземелл"),
    ("sport", r"забіг|марафон|пробіжк|бігов|велопрогулянк|воркаут|йог[аи]|тренуванн|фітнес|заплив|турнір"),
    ("outdoors", r"похід|прогулянк|треккінг|сплав|пікнік|на природі|парк[уі]\b"),
    ("games", r"настолк|настільн|квіз|мафі[яї]|покер|турнір з|кіберспорт|гейм"),
    ("food", r"дегустац|кулінарн|винн|гастро|вечер[яі]|сніданок|пікнік|фудкорт"),
    ("comedy", r"стендап|стенд-ап|stand.?up|імпровіз|импровиз|комік|гуморист|відкритий мікрофон|open ?mic"),
    # Лише явний показ: «кіно» й «фільм» є і в «Будинку кіно», і в «музиці з фільмів», тож вони лишаються в art.
    ("cinema", r"кінопоказ|кіноперегляд|показ фільм|прем.?єр[аи] фільм"),
    ("art", r"вистав|театр|галере|вернісаж|виставк|кіно|фільм|поез|лекц|музе"),
    # «рок» і «реп» з межами слова, інакше «1939 року» стає музикою. Дефіс лишаємо: «рок-опера».
    ("music", r"концерт|музичн|джаз|\bрок\b|рок-|\bреп\b|реп-|діджей|dj\b|акустичн|сольник|"
              r"гурт|оркестр|orchestra|симфон|філармон|вокальн"),
    ("conference", r"конференц|конфереnc|форум|\bforum\b|\bexpo\b|\bsummit\b|саміт|конфа|нетворк|мітап|meetup|\\bday 20\\d\\d|marketing|startup|стартап|e.?commerce"),
    ("social", r"розмовн клуб|воркшоп|майстер.?клас|знайомств|спілкуванн"),
]

# Формат, який назва називає прямо, сильніший за каталог продавця й тип: Concert.ua кладе PubQuiz і «Швидкі
# побачення» в concerts, badseller — «Мафія. Настільна гра» в театр. Вистава про мафію лишається виставою.
_NAMED_FORMAT = [
    ("games", r"квіз|quiz|настільн\w* гр|ігротек"),
    ("social", r"швидк\w* побачен|speed.?dating|speed.?friending|побачення наосліп"),
]
_STAGED = r"вистав|театр|імпровіз"


def named_format(title: str) -> str | None:
    """Категорія, яку заголовок називає прямо, або None. `pipeline` ставить її понад каталог і тип."""
    t = title.lower()
    if re.search(_STAGED, t):
        return None
    return next((category for category, pattern in _NAMED_FORMAT if re.search(pattern, t)), None)


def schema_type(event: dict) -> str:
    """Тип schema.org як рядок. Саме він, а не слова в заголовку, розрізняє РІД події."""
    t = event.get("@type")
    if isinstance(t, list):
        t = next((x for x in t if isinstance(x, str)), None)
    return t if isinstance(t, str) else "—"


def classify_with_reason(event: dict, title: str, venue: str,
                         type_policy: str = "trust") -> tuple[str, str]:
    """Категорія і **щабель**, який її обрав: `type`, `lexicon` або `fallback`.

    Щабель потрібен не для налагодження, а щоб прогалина в категоріях була видимою. Останній
    рядок цієї функції — `social` за замовчуванням — тихо ковтає все, чого ми не розпізнали:
    подія отримує категорію, виглядає обробленою, і ніхто ніколи не дізнається, що для неї
    просто не було скриньки. Саме так довго ховався стендап.

    Хто рахує ці щаблі — `report.category_gaps`.
    """
    # `type_policy="weak"` пропускає щабель типу: concert.ua ставить `MusicEvent` усьому, і такий
    # сигнал лише перебиває словник. Політика на джерело, як `tz_policy` для karabas.
    if type_policy != "weak":
        types = event.get("@type") if isinstance(event.get("@type"), list) else [event.get("@type")]
        for t in types:
            if t in _BY_TYPE:
                return _BY_TYPE[t], "type"
    haystack = f"{title} {venue}".lower()
    for category, pattern in _LEXICON:
        if re.search(pattern, haystack):
            return category, "lexicon"
    return "social", "fallback"


def classify(event: dict, title: str, venue: str, type_policy: str = "trust") -> str:
    return classify_with_reason(event, title, venue, type_policy)[0]


# ---- Ціна

def parse_price(event: dict) -> tuple[float | None, bool | None]:
    prices: list[float] = []
    hidden = False
    for offer in offers_of(event):
        if str(offer.get("priceCurrency") or "UAH").upper() != "UAH":
            continue
        # Нуль — заглушка, а не «безкоштовно», коли валюта порожня (Concert.ua: сеанси й «схожі події» на
        # картці, 2026-10-23 — 21 платна вистава стала безкоштовною) або квитків нема (Karabas: OutOfStock).
        # Concert.ua безкоштовно не продає: з 2026-10-26 і власна подія картки з «Продаж призупинено» віддає
        # 0 UAH InStock (ГАРТ 13.11, ДК Енергетик у Харкові), а всі 19 його нулів на prod були платними.
        stub_zero = (offer.get("priceCurrency") == ""
                     or str(offer.get("availability") or "").endswith(("OutOfStock", "SoldOut"))
                     or "concert.ua" in str(offer.get("seller") or "").lower()
                     # Internet-Bilet: 0/0/0 InStock — квитків у продажу нема (2026-12-22: 12 сеансів на prod
                     # стали безкоштовними, а в інших продавців ті самі коштують 150–600 грн).
                     or ".internet-bilet.ua/" in str(offer.get("url") or ""))
        for key in ("price", "lowPrice", "minPrice"):
            raw = offer.get(key)
            if raw in (None, ""):
                continue
            try:
                value = float(str(raw).replace(",", ".").replace(" ", ""))
                # 1 грн — теж заглушка чи пільговий тариф, у всіх продавців (2026-12-24: «від 1 ₴» на 17 сеансах
                # «Маєтку різдвяних історій», де груповий квиток коштує 530 грн).
                stub = value == 1 or value == 0 and stub_zero
                if math.isfinite(value) and value >= 0 and not stub:
                    prices.append(value)
                hidden = hidden or stub
            except ValueError:
                continue
    if prices:
        low = min(prices)
        return low, low == 0
    # Ціну сховано заглушкою — опис її не підміняє: «для УБД безкоштовний вхід» (ДК Енергетик) — пільга.
    if hidden:
        return None, None
    text = clean_text(event.get("description")).lower()
    if re.search(r"безкоштовн|вхід вільний|free entry|бесплатн", text):
        return 0.0, True
    return None, None


# ---- Адреса й місто

def address_of(event: dict) -> tuple[str, str, str]:
    """Повертає (повна адреса, місто, вулична адреса).

    Вулична адреса віддається окремо, бо геокодувати можна тільки її: назва закладу, віддана
    геокодеру, повертає впевнено неправильну точку (див. шапку geocode.py).
    Місто — з addressLocality, ніколи з URL (пастка B).
    """
    place = place_of(event)
    addr = place.get("address")
    if isinstance(addr, str):
        return clean_text(addr), "", ""
    if not isinstance(addr, dict):
        return clean_text(place.get("name")), "", ""
    street = clean_text(addr.get("streetAddress"))
    city = clean_text(addr.get("addressLocality"))
    venue = clean_text(place.get("name"))
    parts = [p for p in (venue, street, city) if p]
    seen, ordered = set(), []
    for p in parts:
        if p.lower() not in seen:
            seen.add(p.lower())
            ordered.append(p)
    return ", ".join(ordered)[:300], city, street


def content_hash(*parts) -> str:
    return hashlib.sha256("|".join(str(p) for p in parts).encode()).hexdigest()
