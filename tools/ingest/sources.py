"""Реєстр джерел — дзеркало рядків public.event_sources.

Тут описані лише перевірені джерела. Числа в коментарях виміряні
tools/probe_event_sources.py 2026-09-07; вони змінюються, тож перед підключенням
нового міста запускайте пробу, а не довіряйте цим цифрам.
"""
from __future__ import annotations

from dataclasses import dataclass, field

from . import radar


@dataclass(frozen=True)
class Source:
    slug: str
    name: str                      # показуємо як «Афіша · <name>»
    base_url: str
    listing_urls: dict             # місто -> URL сторінки-списку
    weight: float                  # вага в ранжуванні, за виміряною якістю даних
    crawl_delay: float
    licence: str = "jsonld_public"
    # 'source'       — вірити зсуву в даних (concert.ua);
    # 'force_local'  — зсув ігнорувати, цифри читати як локальний час (moemisto);
    # 'utc_is_local' — привести до UTC, а тоді ці цифри читати як локальний час (karabas).
    tz_policy: str = "source"
    # Чи вірити типу schema.org: "trust" або "weak" (concert.ua ставить `MusicEvent` усьому).
    type_policy: str = "trust"
    # Каталоги джерела: сегмент URL -> наша категорія. Відповідь продавця про жанр, точніша за
    # здогад по назві. Обходяться на додачу до головного списку: вони не збігаються.
    catalogs: dict | None = None
    catalog_url: str | None = None          # шаблон із {city} і {slug}
    city_slugs: dict | None = None          # наша назва міста -> сегмент у URL джерела
    time_zone: str = "Europe/Kyiv"
    enabled: bool = True
    note: str = ""
    detail_path: str | None = None
    # true — список буває розбитий на `?page=N` (pipeline._read_pages).
    paged: bool = False
    max_details: int = 100
    # Каталог карток за sitemap: сторінка-список віддає лише 20 посилань, повний перелік — у sitemap.
    # Беруться URL міста `<city_slugs[місто]>/…-РРРР-ММ-ДД` з датою від сьогодні до horizon_days.
    sitemap_url: str | None = None
    sitemap_prefix: str | None = None       # шаблон початку URL карток із {city}
    horizon_days: int = 30
    # >0 — картки (JSON-LD) читаються з диска, поки їм менше стільки діб. Для джерел із сотнями карток
    # на місто: час сеансу й ціна в картці змінюються рідко, а кожен запит коштує crawl_delay.
    # Якщо sitemap віддає lastmod, картка з кешу вірна, доки він не змінився (тоді це лише стеля віку);
    # без lastmod ціна — застарілі дані до ttl. 0 — завжди читати наживо.
    detail_ttl_days: float = 0
    # Події, до яких лишилось не більше `detail_near_days` (за датою в slug), читаються не рідше ніж
    # раз на `detail_near_ttl_days`: біля дати ціна й наявність квитків важать найбільше.
    detail_near_days: int = 7
    detail_near_ttl_days: float = 1
    # Заголовок розділу на сторінці-списку з подіями, що скасували чи перенесли: його картки читаються
    # наживо (поза sitemap-вікном і кешем), бо кеш інакше ховав би свіже скасування до ttl.
    status_heading: str | None = None
    # false — addressLocality джерела ламаний (хвіст вулиці: «З», «Ніжинська»), місто беремо зі списку.
    trust_locality: bool = True
    # true — список не віддає виконавців чи опису, їх читаємо з картки події (кеш на диску, щоб повторний
    # прогін не ходив по сотні сторінок): Concert.ua дає `performer[]` і повний опис із лайнапом.
    performer_details: bool = False
    # Початок шляху групової плитки: вистава з кількома сеансами у списку й каталогах — одна плитка без
    # JSON-LD, сеанси лише на її сторінці (Concert.ua `/uk/events/…`, з ~2026-09-21).
    group_path: str | None = None
    # jsonld — загальний шлях список/сторінка; іменовані адаптери можуть доповнити метадані до нормалізації.
    adapter: str = "jsonld"
    # Кінотеатри (`cinema:*`): місто -> {сегмент URL кінотеатру: назва майданчика}. Назва — ключ у aliases.json
    # (`_кіно`): без псевдоніма кінотеатр іде в чергу перегляду, а не на збіг назви мережі в OSM.
    venues: dict | None = None
    # Жанр усього джерела, коли воно вузьке (винна крамниця, квіз): сильніший за словник, як каталог продавця.
    category: str | None = None


SOURCES: list[Source] = [
    Source(
        slug="dou", name="DOU", base_url="https://dou.ua",
        listing_urls={"Київ": "https://dou.ua/calendar/city/Kyiv/",
                      "Львів": "https://dou.ua/calendar/city/Lviv/",
                      "Харків": "https://dou.ua/calendar/city/Kharkiv/",
                      "Одеса": "https://dou.ua/calendar/city/Odesa/",
                      "Дніпро": "https://dou.ua/calendar/city/Dnipro/"},
        weight=0.72, crawl_delay=2.0, adapter="dou", max_details=60,
        # Правила DOU (dou.ua/legal, п. 2.5) забороняють автоматизований збір без згоди адміністрації
        # (docs/legal-audit-afisha-2026-10-28.md). Вмикати лише з письмовою згодою.
        enabled=False,
        note="2026-09-11: картки мають JSON-LD; date-only початок доповнюється iCal. "
             "Онлайн та події іншого міста не імпортуються.",
    ),
    Source(
        slug="yoy", name="йой!", base_url="https://yoy.events",
        listing_urls={"Львів": "https://yoy.events/events"},
        weight=0.72, crawl_delay=2.0, adapter="yoy", max_details=60,
        note="2026-09-11: точні UTC start/end, статус і offers у JSON-LD. "
             "Інші міста додавати після окремої живої проби.",
    ),
    Source(
        slug="lviv_travel", name="lviv.travel", base_url="https://lviv.travel",
        listing_urls={"Львів": "https://lviv.travel/ua/events"},
        weight=0.78, crawl_delay=2.0, adapter="culture:lviv-travel", max_details=40,
        note="Офіційний туристичний портал; приймаються лише картки з точним часом або "
             "явні сеанси програм із адресою.",
    ),
    Source(
        slug="artsvit", name="Артсвіт", base_url="https://artsvit.dp.ua",
        listing_urls={"Дніпро": "https://artsvit.dp.ua/"},
        weight=0.75, crawl_delay=2.0, adapter="culture:artsvit", max_details=30,
        enabled=False,
        note="Адаптер готовий до точного Event JSON-LD; поточні відносні дати й періоди "
             "програм лишаються review, тому джерело поки вимкнено.",
    ),
    Source(
        slug="yermilovcentre", name="YermilovCentre", base_url="https://yermilovcentre.org",
        listing_urls={"Харків": "https://yermilovcentre.org/"},
        weight=0.75, crawl_delay=2.0, adapter="culture:yermilovcentre", max_details=30,
        enabled=False,
        note="Адаптер не вгадує години виставок; штатна robots-перевірка наразі блокує обхід.",
    ),
    Source(
        slug="run_ukraine", name="Run Ukraine", base_url="https://runukraine.org",
        listing_urls={"Київ": "https://recruitrun.runukraine.org/kalendar-podij/"},
        weight=0.8, crawl_delay=2.0, adapter="culture:run-ukraine", max_details=30,
        enabled=False,
        note="Адаптер приймає лише точні SportsEvent; календар без підтверджених стартів "
             "залишається review.",
    ),
    Source(
        slug="ticketsbox", name="TicketsBox", base_url="https://ticketsbox.com",
        listing_urls={"Київ": "https://kyiv.ticketsbox.com/",
                      "Львів": "https://lviv.ticketsbox.com/",
                      "Одеса": "https://odesa.ticketsbox.com/"},
        weight=0.7, crawl_delay=2.0, detail_path="/event/",
        note="2026-09-11: Event JSON-LD у картках, адреси й іноді geo; список дає посилання. "
             "Обхід обмежено 100 картками/місто.",
    ),
    Source(
        slug="badseller",
        name="Badseller",
        base_url="https://badseller.net",
        # Список віддає 20 посилань і пагінації не має; повний перелік — sitemap (див. sitemap_url).
        listing_urls={"Київ": "https://badseller.net/afisha/kyiv",
                      "Львів": "https://badseller.net/afisha/lviv",
                      "Харків": "https://badseller.net/afisha/kharkiv",
                      "Одеса": "https://badseller.net/afisha/odesa",
                      "Дніпро": "https://badseller.net/afisha/dnipro"},
        city_slugs={"Київ": "kyiv", "Львів": "lviv", "Харків": "kharkiv",
                    "Одеса": "odesa", "Дніпро": "dnipro"},
        sitemap_url="https://badseller.net/sitemaps/afisha.xml",
        sitemap_prefix="https://badseller.net/afisha/{city}/",
        # Агрегатор квитків: дані з Kontramarka, Karabas, Concert.ua. Вага трохи нижча за оригінали
        # (0.7+), щоб канонічною лишалась їхня копія. Нижче 0.69 події з Photon-адресою падають
        # під QUALITY_FLOOR: опис шаблонний, endDate лише датою.
        # Горизонт — рік: тури продають за 2–3 місяці й розкуповують до 30-денного вікна (МУР в Одесі
        # 2026-10-08: показ 9 грудня майже без квитків, а в нас його ще не було). Рік проти 30 днів —
        # 2436 карток проти 1728 на 5 міст, Київ 1244: звідси й max_details.
        horizon_days=365,
        weight=0.69, crawl_delay=1.5, max_details=1600, trust_locality=False,
        status_heading="Скасовано й перенесено",   # на /afisha/{місто}: «щоночі звіряємо всіх операторів»
        # 1720 карток × 1,5 с = 43 хв — основна частина всього обходу. lastmod зі sitemap ловить зміну
        # статусу й часу, але не ціни (аудит 2026-10-04: 15 зі 150 карток, серед них 1290 → 1690 грн),
        # тож вік карток обмежено: ціна застаріває щонайбільше на стільки діб.
        detail_ttl_days=3,
        note="2026-10-01: Event JSON-LD у кожній картці (час зі зсувом, місце з адресою, ціна, фото); "
             "endDate лише датою → тривалість за категорією. Дата в URL старіша за сеанс на застарілих "
             "посиланнях — їх не беремо. Опис шаблонний («… — вистава, 2 жовтня о 18:00 …»).",
    ),
    Source(
        slug="karabas",
        name="Karabas",
        base_url="https://karabas.com",
        listing_urls={"Київ": "https://kyiv.karabas.com/",
                      "Львів": "https://lviv.karabas.com/",
                      "Харків": "https://kharkiv.karabas.com/",
                      "Одеса": "https://odesa.karabas.com/",
                      "Дніпро": "https://dnipro.karabas.com/",
                      "Вінниця": "https://vinnytsia.karabas.com/",
                      "Івано-Франківськ": "https://ivano-frankivsk.karabas.com/",
                      "Чернівці": "https://chernivtsi.karabas.com/",
                      "Тернопіль": "https://ternopil.karabas.com/",
                      "Луцьк": "https://lutsk.karabas.com/",
                      "Рівне": "https://rivne.karabas.com/",
                      "Ужгород": "https://uzhhorod.karabas.com/",
                      "Хмельницький": "https://khmelnytskyi.karabas.com/",
                      "Житомир": "https://zhytomyr.karabas.com/",
                      "Полтава": "https://poltava.karabas.com/",
                      "Черкаси": "https://cherkasy.karabas.com/"},
        weight=0.7,
        crawl_delay=1.0,                     # robots.txt: Crawl-delay: 1
        performer_details=True,              # опис лише на картці: список віддає його порожнім з ~23.11.2026
        # Зсув коректний, але момент зсунуто вперед на нього: сторінка 18:00, JSON-LD 21:00+03:00.
        tz_policy="utc_is_local",
        note="147 подій за один запит, 8 типів schema.org, streetAddress у 147 зі 147.",
    ),
    Source(
        slug="concert_ua",
        name="Concert.ua",
        base_url="https://concert.ua",
        listing_urls={"Київ": "https://concert.ua/uk/kyiv",
                      "Львів": "https://concert.ua/uk/lviv",
                      "Харків": "https://concert.ua/uk/kharkiv",
                      "Одеса": "https://concert.ua/uk/odesa",
                      "Дніпро": "https://concert.ua/uk/dnipro",
                      "Вінниця": "https://concert.ua/uk/vinnytsia",
                      "Івано-Франківськ": "https://concert.ua/uk/ivano-frankivsk",
                      "Тернопіль": "https://concert.ua/uk/ternopil",
                      "Луцьк": "https://concert.ua/uk/lutsk",
                      "Рівне": "https://concert.ua/uk/rivne",
                      "Ужгород": "https://concert.ua/uk/uzhhorod",
                      "Хмельницький": "https://concert.ua/uk/khmelnitsky",
                      "Житомир": "https://concert.ua/uk/zhitomir",
                      "Полтава": "https://concert.ua/uk/poltava",
                      "Черкаси": "https://concert.ua/uk/cherkasy"},
        weight=0.8, type_policy="weak", performer_details=True, group_path="/uk/events/",
        crawl_delay=2.0,                     # robots.txt без Crawl-delay; беремо стриманий власний
        note="Найчистіші дані: endDate 100%, offers 100%, коректний перехід на зимовий час.",
        catalog_url="https://concert.ua/uk/catalog/{city}/{slug}",
        city_slugs={"Київ": "kyiv", "Львів": "lviv", "Харків": "kharkiv",
                    "Одеса": "odesa", "Дніпро": "dnipro",
                    "Вінниця": "vinnytsia",
                    "Івано-Франківськ": "ivano-frankivsk",
                    "Тернопіль": "ternopil",
                    "Луцьк": "lutsk",
                    "Рівне": "rivne",
                    "Ужгород": "uzhhorod",
                    "Хмельницький": "khmelnitsky",
                    "Житомир": "zhitomir",
                    "Полтава": "poltava",
                    "Черкаси": "cherkasy"},
        # Жанр продавця — лише з однозначних каталогів. `festivals`, `other`, `new-year` — привід, а не рід:
        # їх обходимо без жанру (None), бо там є події, яких немає ні в списку, ні в інших каталогах (аудит
        # 2026-10-08: 5 з 14 на першій сторінці Києва). `gifts` — сертифікати, не події.
        catalogs={"concerts": "music", "electronic": "music",
                  "humor": "comedy", "kids": "kids", "sport": "sport",
                  "theater": "art", "cinema": "cinema", "dance": "art", "circus": "art",
                  "show": "art", "tvorchii-vechir": "art",
                  "business": "conference", "excursions": "tours",
                  "festivals": None, "other": None, "new-year": None},
    ),
    Source(
        slug="internet_bilet",
        name="Internet-Bilet",
        base_url="https://internet-bilet.ua",
        # Як karabas: субдомен на місто, JSON-LD на сторінці-списку.
        listing_urls={"Київ": "https://kyiv.internet-bilet.ua/uk",
                      "Львів": "https://lviv.internet-bilet.ua/uk",
                      "Харків": "https://kharkiv.internet-bilet.ua/uk",
                      "Одеса": "https://odesa.internet-bilet.ua/uk",
                      "Дніпро": "https://dnipro.internet-bilet.ua/uk",
                      "Івано-Франківськ": "https://ivano-frankivsk.internet-bilet.ua/uk",
                      "Тернопіль": "https://ternopil.internet-bilet.ua/uk",
                      "Луцьк": "https://lutsk.internet-bilet.ua/uk",
                      "Рівне": "https://rivne.internet-bilet.ua/uk",
                      "Ужгород": "https://uzhgorod.internet-bilet.ua/uk",
                      "Хмельницький": "https://khmelnitskiy.internet-bilet.ua/uk",
                      "Житомир": "https://zhitomir.internet-bilet.ua/uk",
                      "Полтава": "https://poltava.internet-bilet.ua/uk",
                      "Черкаси": "https://cherkasy.internet-bilet.ua/uk"},
        # Вище за karabas, нижче за concert.ua: вага вирішує канонічну копію при дедуплікації,
        # і прихована вада має проявитись дублем, а не тихою заміною.
        weight=0.75, paged=True, performer_details=True,    # виконавці лише в тексті картки (`descr-unified`)
        crawl_delay=2.0,                     # robots.txt без Crawl-delay; беремо стриманий власний
        # Явно, а не дефолтом: час звірено зі сторінкою, це виміряно.
        tz_policy="source",
        note="270 подій за один запит у Києві; endDate/offers/image/streetAddress по 100%. "
             "244 із 270 відсутні в karabas і concert.ua. Головне джерело стендапу.",
    ),
    # Нішеві джерела (docs/catalog-taste.md, «Нішеві джерела»): жанри, яких квиткові агрегатори не продають.
    # Перевірено 09.11.2026: robots.txt дозволяє картки, в умовах немає заборони автоматичного збору.
    Source(
        slug="goodwine", name="Goodwine", base_url="https://goodwine.ua",
        listing_urls={"Київ": "https://goodwine.ua/events/"},
        # Шлях — шаблон: у списку є сам список і /events/feed/ («Feeds disabled»).
        weight=0.75, crawl_delay=2.0, detail_path=r"^/events/(?!feed/)[^/]+/$", max_details=40,
        category="food",
        note="2026-11-09: дегустації, винна школа, вечері; Event JSON-LD з часом, вулицею й ціною, без міста.",
    ),
    Source(
        slug="pubquiz", name="PubQuiz", base_url="https://kyiv.pubquiz.me",
        listing_urls={"Київ": "https://kyiv.pubquiz.me/"},
        weight=0.75, crawl_delay=2.0, detail_path=r"^/game/\d+$", max_details=30,
        category="games",
        note="2026-11-09: Event JSON-LD з часом, адресою, geo й ціною, без url (беремо адресу картки). Онлайн-гра "
             "позначена Offline з адресою «Київ» — без точки йде в review. Гра в кількох барах — перший бар. "
             "2026-11-16: Київ переїхав на піддомен (pubquiz.me/kyiv → 308 на kyiv.pubquiz.me).",
    ),
    Source(
        slug="vsiprobihy", name="Всі пробіги", base_url="https://vsiprobihy.org",
        listing_urls={"Київ": "https://vsiprobihy.org/calendar/kyiv",
                      "Львів": "https://vsiprobihy.org/calendar/lvivska",
                      "Одеса": "https://vsiprobihy.org/calendar/odeska",
                      "Дніпро": "https://vsiprobihy.org/calendar/dnipropetrovska"},
        weight=0.75, crawl_delay=2.0, detail_path="/races/", max_details=40,
        note="2026-11-09: календар забігів за областями; SportsEvent JSON-LD, час старту не завжди — забіги з самою "
             "датою відкидаються. Інші міста області — CITY_MISMATCH. Харкова нема: там лише забіги без часу, і порожній "
             "результат щодня йшов би помилкою NO_USABLE_EVENTS.",
    ),
    Source(
        slug="america_house", name="America House", base_url="https://www.americahousekyiv.org",
        # Львів і Одеса (americahouselviv.org, americahouseodesa.org) мають порожній location у JSON-LD і частину
        # подій онлайн: без адреси все пішло б у review. Додавати, коли з'явиться адреса.
        listing_urls={"Київ": "https://www.americahousekyiv.org/events"},
        # У списку й минулі події (~30) та їхні `?format=ical`; картки йдуть без кешу, бо їх небагато.
        weight=0.75, crawl_delay=2.0, detail_path=r"^/events/\d{4}/\d{1,2}/\d{1,2}/[^/?]+$", max_details=40,
        note="2026-11-09: розмовні, книжкові й кіноклуби, лекції; Event JSON-LD без url, у назві хвіст "
             "«— America House Kyiv» і «CANCELLED» для скасованих. Умов на сайті немає.",
    ),
    # Дефіцитні жанри 20.12.2026 (docs/catalog-taste.md): екскурсії, квізи, розмовні клуби. Адаптери — sites.py.
    Source(
        slug="interesniy", name="Цікавий Київ", base_url="https://www.interesniy.kiev.ua",
        listing_urls={"Київ": "https://www.interesniy.kiev.ua/kyiv-excursions/calendar"},
        weight=0.75, crawl_delay=2.0, adapter="site:interesniy", max_details=40, category="tours",
        note="2026-12-20: календар ~30 сеансів на 6 тижнів, ~20 екскурсій. JSON-LD сторінки екскурсії — лише "
             "найближчий сеанс; решта в `data-event-calendar`. Місце збору — вільний текст, часто без будинку "
             "(«Фонтан «Самсон»…») — без псевдоніма йде в review.",
    ),
    Source(
        slug="debude", name="ДеБуде?", base_url="https://debude.in.ua",
        listing_urls={"Одеса": "https://debude.in.ua/tags/kviz/"},
        # Афіша з других рук (переказує анонси закладів): нижче за сайти організаторів, вище за badseller.
        weight=0.7, crawl_delay=2.0, adapter="site:debude",
        note="2026-12-20: теги kviz, sho-de-koli, knigarnya-kavyarnya (sites.DEBUDE_TAGS); Event JSON-LD у списку, "
             "`location.name` зламаний — заклад і адреса з опису. Час без зсуву, endDate лише датою.",
    ),
    Source(
        slug="lukl", name="Бібліотека Лесі Українки", base_url="https://lukl.kyiv.ua",
        listing_urls={"Київ": "https://lukl.kyiv.ua/wp-json/tribe/events/v1/events?per_page=50"},
        weight=0.75, crawl_delay=2.0, adapter="site:lukl",
        note="2026-12-20: English Speaking Club щосуботи (бул. Шамо, 2/7), лекції, клуби; REST The Events Calendar — "
             "усі майбутні події. Вартість порожня: «безкоштовно» лише з опису, інакше ціна невідома.",
    ),
    # Кіно (docs/cinema-import.md). Вимкнено, доки на prod немає категорії `cinema` (CHECK на events.category) і
    # клієнта, що її знає: розклад обходу пише в prod, а сеанс з невідомою категорією зламав би весь дамп міста.
    # Горизонт — тиждень (рішення власника 28.10): Київ ≈ 2 200 сеансів проти ~1 300 інших подій у видачі міста, стеля
    # індексу 5 000 — кіно на ній відрізається першим (discover_index, 20261112120000).
    # Multiplex 30.10.2026 відповів на лист, що не погоджує показ свого розкладу в «Поряд», і просив не додавати
    # сеансів і не використовувати назву й матеріали мережі (docs/cinema-import.md, «Листи мережам»). Джерело
    # прибрано разом з адаптером і точками; повертати — лише з письмовою згодою мережі.
    Source(
        slug="planeta_kino", name="Планета Кіно", base_url="https://planetakino.ua",
        listing_urls={"Київ": "https://planetakino.ua/schedule/",
                      "Львів": "https://planetakino.ua/schedule/",
                      "Харків": "https://planetakino.ua/schedule/",
                      "Одеса": "https://planetakino.ua/schedule/",
                      "Дніпро": "https://planetakino.ua/schedule/"},
        # Назви — як у `MovieTheater.department` сторінки /cinemas/ (звідти адреса), зокрема їхнє «Leolend».
        venues={"Київ": {"blokbaster": "Планета Кіно Блокбастер", "river-mall": "Планета Кіно River Mall",
                         "dream-yellow": "Планета Кіно Dream Yellow"},
                "Львів": {"forum-lviv": "Планета Кіно Forum Lviv",
                          "king-cross-leopolis": "Планета Кіно King Cross Leopolis",
                          "leoland": "Планета Кіно Leolend"},
                "Харків": {"frantsuzkyi-bulvar": "Планета Кіно Французький Бульвар"},
                "Одеса": {"city-center-tairova": "Планета Кіно City Center Таїрова",
                          "city-center-kotovskyi": "Планета Кіно City Center Котовського"},
                "Дніпро": {"appolo": "Планета Кіно Appolo"}},
        weight=0.8, crawl_delay=2.0, adapter="cinema:planeta", horizon_days=6, enabled=False,
        note="2026-10-28: сторінка кінотеатру на день (SSR), час звіряється зі станом сторінки; назва фільму на ній "
             "капсом — беремо з <title> сторінки фільму. Ціни в HTML порожні. Приватний GraphQL не використовуємо.",
    ),
    Source(
        slug="moemisto",
        name="Моє місто",
        base_url="https://moemisto.ua",
        listing_urls={"Київ": "https://moemisto.ua/kiev",
                      "Львів": "https://moemisto.ua/lviv"},
        weight=0.5,
        crawl_delay=3.0,
        tz_policy="force_local",             # віддає локальний київський час зі зсувом +0000
        enabled=False,                       # вмикати після кроку 5 плану: потребує найбільше поправок
        note="endDate 0%, offers 33%, зсув часу зламано. Підключати третім, не першим.",
    ),
    Source(
        slug="instagram",
        name="Instagram",
        base_url="https://www.instagram.com",
        listing_urls=radar.files(),          # місто -> marketing/radar/<місто>.json, лише закомічені
        weight=1.0,                          # анонс від самого організатора
        crawl_delay=0.0,                     # Instagram не обходимо: чернетки пише скіл organizer-radar
        licence="agreed",
        tz_policy="force_local",
        adapter="radar",
        note="Усі акаунти радара без optout: факти й опис нашими словами. Скіл organizers, docs/event-ingestion.md.",
    ),
]


def enabled_sources() -> list[Source]:
    return [s for s in SOURCES if s.enabled]


def by_slug(slug: str) -> Source:
    for s in SOURCES:
        if s.slug == slug:
            return s
    raise KeyError(f"невідоме джерело: {slug}")
