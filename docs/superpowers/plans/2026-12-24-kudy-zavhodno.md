# «Куди завгодно» Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** показати людині, куди поїхати на вихідні заради події: яким прямим потягом, коли вона буде вдома і скільки це «від».

**Architecture:** імпорт приносить події ще 11 міст (лише для поїздок), окремий обхід читає розклад УЗ і кладе в базу готові
рейси. Поїздки складає одна функція бази; нею користуються екран, рядок артиста і пуш. Застосунки малюють готове, а
збережена поїздка й нагадування живуть на телефоні.

**Tech Stack:** Postgres (Supabase, RLS, pg_cron), Deno (`push`), Python 3 (stdlib, psycopg), Kotlin Multiplatform, Compose,
SwiftUI. Нових залежностей нема.

**Spec:** [2026-12-24-kudy-zavhodno-design.md](../specs/2026-12-24-kudy-zavhodno-design.md), макет
[2026-12-24-kudy-zavhodno-ekrany.html](../specs/2026-12-24-kudy-zavhodno-ekrany.html). План спирається на обидва.

## Global Constraints

- Усе робимо на **dev**. Prod (міграції, функція `push`, нові міста, розклад за графіком) — лише з дозволу власника, задача 14.
- `release.sh` не запускаємо ніколи. Коміти й push — лише коли власник про це сказав; кроки «Коміт» нижче діють після цього.
- Клієнти ходять лише через RPC для `anon, authenticated`. Таблиці й функції `private.*` закриті: `revoke all … from public, anon, authenticated`.
- Зміна схеми — новий файл у `supabase/migrations`, спершу `python3 tools/apply_sql.py migrations --env dev --apply`. Якщо в
  `main` зʼявилась новіша міграція, дату у своїх назвах зсунути за неї.
- SQL-тести (`supabase/tests/*.sql`) запускає адміністратор бази на dev; кожен — `begin … rollback`. У CI їх нема.
- Тексти — українською, лише в `strings.xml`, далі `python3 tools/generate_copy.py`. Коментарі в коді — українські й рідкі. Описи — англійською в `docs/code/*.md`, у тій самій зміні.
- Після нових Swift-файлів — `python3 tools/sync_xcode_sources.py`. Android від API 26, iOS від 17.
- `CancellationException` не ковтати. У логах і аналітиці нема ідентифікаторів подій.
- Час потягів і подій завжди `Europe/Kyiv`, хоч у якому поясі телефон.
- Числа з дизайну: 4 вихідні; рейси на 36 днів; подія сб 11:00 – нд 14:00; виїзд від пт 17:00; приїзд за ≥ 2 год; кінець = початок + 3 год; назад через ≥ 1 год; удома до пн 08:00; нічний назад до 01:30; 60 днів «вдома її нема»; розклад живе 7 діб; ціна — 90 днів; продаж за 20 днів; пуш раз на 14 днів.
- Посилання УЗ: лише `https`, лише `booking.uz.gov.ua`. Сам сайт продажу не читаємо й не автоматизуємо.

## Review Focus

1. **Нічний у пʼятницю, подія в суботу.** Нагадування в четвер не може казати «Подія о 19:30» без дня: треба «Подія в суботу о 19:30». → задача 7.
2. **Телефон у поясі Варшави.** Час потяга, події й нагадування — київські. → задача 7.
3. **Сторінка міста в джерелі зникла й веде на загальну афішу** (internet-bilet так робить уже зараз для Вінниці). Чужі події не повинні стати «луцькими». → задача 2.
4. **Один напрямок не прочитався або віддав майже порожню таблицю.** Решта розкладу живе, цей напрямок лишається зі старими рейсами й через 7 діб зникає сам. → задача 4.
5. **Потяг перетинає ніч переведення годинника** (28.03.2027). Час виїзду й приїзду — як у розкладі, тривалість — справжня. → задача 3.

## Що уточнило читання коду

Дизайн лишив ці рішення тому, хто збирає.

- **Нові міста ховає наявна позначка `events.link_only`.** Її вже поважають усі 12 функцій видачі, «Підбірка», підписки й сайт. Нової системи видимості не робимо.
- **Полтава має дві станції:** Південну (22590) і Київську (22580), на другій стоїть №1 Харків – Рахів. Тому станцій у міста — список, а запитів до розкладу до 270 замість 240.
- **День курсування — з першої станції потяга.** Зсув на наступну добу беремо зі сторінки потяга (`?ntrain=<id>&by_id=1`), її кешуємо. Проба зібрала 406 різних потягів на 130 сторінок, тож перший обхід довший за наступні.
- **badseller для нових міст не беремо:** він перепродає ті самі Karabas і Concert.ua, і саме він займає 43 хвилини обходу.
- **Координат на контурі в таблиці нема:** застосунок рахує точку з широти й довготи тією самою проєкцією, що й контур.
- **Ціну «від» заносить людина:** сайт продажу має перевірку на бота, скрипта до нього не буде.

## Файли

| Файл | За що відповідає |
|---|---|
| `supabase/migrations/20261225100000_trip_cities.sql` | 16 міст, позначка нових міст |
| `supabase/migrations/20261225110000_timetable.sql` | рейси, напрямки, ціни, запис обходу |
| `supabase/migrations/20261225120000_trip_verdict.sql` | `events.trip`, `events.trip_why` |
| `supabase/migrations/20261225130000_trips.sql` | підбір і три RPC |
| `supabase/migrations/20261225140000_trip_radar.sql` | «Поїхати» в `artist_radar` |
| `supabase/migrations/20261225150000_trip_digest.sql` | привід `trip` |
| `tools/timetable/{parse,crawl,__main__}.py`, `fares.json` | розбір, обхід, запис, ціни |
| `tools/ingest/trip.py` | які події питати й у якому порядку |
| `core/domain/…/Trip.kt`, `core/data/…/events/{TripDto,SupabaseTrips}.kt`, `core/data/…/local/LocalTrips.kt` | моделі, правила показу, мережа, телефон |
| `shared/…/{TripUseCases,TripsPresenter,TripPresenter}.kt` | стан і дії |
| `androidApp/…/feature/trip/*` | екрани Android |
| `iosApp/Poruch/Features/Trips/*` | екрани iOS |

---

# Частина 1. Одинадцять міст

### Task 1: Таблиця міст і позначка «лише для поїздок»

**Files:**
- Create: `supabase/migrations/20261225100000_trip_cities.sql`
- Test: `supabase/tests/trip_cities.sql`
- Modify: `docs/code/how-it-works.md`

**Interfaces:**
- Produces: `private.trip_cities(city text primary key, to_form text, in_form text, from_form text, latitude double precision, longitude double precision, stations integer[], booking_code integer, trips_only boolean)`; тригер `events_trip_city` (`before insert or update of city, origin`), що ставить `link_only = true` події з `origin = 'import'` у місті з `trips_only`; рядки `public.city_curfews` для 11 міст, `00:00–05:00`.

Дані:

| Місто | до / у / з | Широта, довгота | Станції | Код продажу | Лише поїздки |
|---|---|---|---|---|---|
| Київ | до Києва / у Києві / з Києва | 50.4501, 30.5234 | 22000 | 2200001 | ні |
| Львів | до Львова / у Львові / зі Львова | 49.8397, 24.0297 | 23200 | 2218000 | ні |
| Одеса | до Одеси / в Одесі / з Одеси | 46.4825, 30.7233 | 23600 | 2208001 | ні |
| Харків | до Харкова / у Харкові / з Харкова | 49.9935, 36.2304 | 22100 | 2204001 | ні |
| Дніпро | до Дніпра / у Дніпрі / з Дніпра | 48.4647, 35.0462 | 22700 | 2210700 | ні |
| Вінниця | до Вінниці / у Вінниці / з Вінниці | 49.2328, 28.4810 | 22200 | — | так |
| Івано-Франківськ | до Івано-Франківська / в Івано-Франківську / з Івано-Франківська | 48.9226, 24.7111 | 23000 | 2218200 | так |
| Чернівці | до Чернівців / у Чернівцях / з Чернівців | 48.2921, 25.9358 | 23500 | — | так |
| Тернопіль | до Тернополя / у Тернополі / з Тернополя | 49.5535, 25.5948 | 23300 | — | так |
| Луцьк | до Луцька / у Луцьку / з Луцька | 50.7472, 25.3254 | 23060 | — | так |
| Рівне | до Рівного / у Рівному / з Рівного | 50.6199, 26.2516 | 23400 | — | так |
| Ужгород | до Ужгорода / в Ужгороді / з Ужгорода | 48.6208, 22.2879 | 20095 | — | так |
| Хмельницький | до Хмельницького / у Хмельницькому / з Хмельницького | 49.4230, 26.9871 | 22300 | — | так |
| Житомир | до Житомира / у Житомирі / з Житомира | 50.2547, 28.6587 | 22400 | — | так |
| Полтава | до Полтави / у Полтаві / з Полтави | 49.5883, 34.5514 | 22590, 22580 | — | так |
| Черкаси | до Черкас / у Черкасах / з Черкас | 49.4444, 32.0598 | 23340 | — | так |

- [ ] **Step 1: Тест, що падає** — `supabase/tests/trip_cities.sql`. Подія «Орган у костелі», Луцьк, `origin='import'`, `live`, `quality 0.9`, з артистом «Тестовий органіст» і закладом «Тестовий костел». Кожна перевірка — `assert` з назвою місця:
  - `link_only` дорівнює `true`; така сама подія у Львові — `false`; подія людини (`origin='community'`) у Луцьку — `false`;
  - її нема в `private.discover_index`, `discover_events`, `events_in_view`, `search_events_in_view`, `place_events`, `artist_events`, `search_places`, `search_artists`, `popular_artists(null)`, `private.radar_events`, `private.followed_events`, `indexed_event_ids`;
  - пристрій радару без міста, що стежить за артистом, пуша не отримує: `private.notify_push` у тесті підмінено, як у `digest.sql`;
  - `event_cards_by_ids(array[id])` від `anon` її віддає;
  - `event_change_pushes` для людини із закладкою на неї працює.
- [ ] **Step 2:** запустити на dev. Expected: FAIL «relation private.trip_cities does not exist».
- [ ] **Step 3:** міграція за блоком Interfaces і таблицею. Наявні імпортні події цих міст позначити тим самим файлом.
- [ ] **Step 4:** застосувати на dev, запустити тест і `supabase/tests/discovery.sql`, `artist_radar.sql`, `digest.sql`. Expected: усі PASS.
- [ ] **Step 5: Коміт** `feat(база): міста лише для поїздок`

### Task 2: Одинадцять міст в імпорті

**Files:**
- Modify: `tools/ingest/normalize.py`, `geocode.py`, `sources.py`, `pipeline.py` (рядок 143), `karabas_status.py`, `tools/ingest/README.md`
- Test: `tools/ingest/test_ingest.py`

**Interfaces:**
- Produces: `normalize.TRIP_CITIES: tuple[str, ...]` (11 назв з Task 1). `CITY_ALIASES` стає словником «готова назва → слова», `canonical_city(raw) -> str` повертає ключ без `capitalize()`.

Адреси (перевірено 24.12.2026):

| Місто | karabas | internet_bilet | concert_ua |
|---|---|---|---|
| Вінниця | vinnytsia | — | vinnytsia |
| Івано-Франківськ | ivano-frankivsk | ivano-frankivsk | ivano-frankivsk |
| Чернівці | chernivtsi | — | — |
| Тернопіль | ternopil | ternopil | ternopil |
| Луцьк | lutsk | lutsk | lutsk |
| Рівне | rivne | rivne | rivne |
| Ужгород | uzhhorod | uzhgorod | uzhhorod |
| Хмельницький | khmelnytskyi | khmelnitskiy | khmelnitsky |
| Житомир | zhytomyr | zhitomir | zhitomir |
| Полтава | poltava | poltava | poltava |
| Черкаси | cherkasy | cherkasy | cherkasy |

- [ ] **Step 1: Тести, що падають**
  - `test_canonical_trip_city`: `"Ivano-Frankivsk, Ukraine"` і `"м. Івано-Франківськ"` → `"Івано-Франківськ"`; `"Vinnytsia"` → `"Вінниця"`; `"Вінницька область"` → без змін; `"Lviv"` → `"Львів"`.
  - `test_trip_cities_are_wired`: кожне місто з `TRIP_CITIES` має `CITY_BBOX` і адресу в `karabas`; `badseller` не має жодного.
  - `test_redirected_city_page_is_not_this_city`: відповідь з `final_url="https://internet-bilet.ua/uk"` на запит `https://lutsk.internet-bilet.ua/uk` → 0 подій, `counters["error"]` починається з `REDIRECTED`.
  - `test_empty_trip_city_is_valid`: порожня сторінка Луцька → `valid_empty`, без `error`; порожня сторінка Києва → `NO_EVENTS`, як тепер.
- [ ] **Step 2:** `python3 -m unittest discover -s tools/ingest -p 'test_*.py' -t .` Expected: 4 FAIL.
- [ ] **Step 3:** внести міста. `CITY_BBOX` — центр із Task 1 ± 0.10° широти і ± 0.16° довготи. Переадресацію перевіряти за хостом `final_url` один раз, там, де читається сторінка-список.
- [ ] **Step 4:** ті самі тести. Expected: PASS.
- [ ] **Step 5:** справжній обхід на dev: `python3 tools/apply_sql.py run --env dev --apply --yes -- --city Луцьк --city Тернопіль --city Чернівці`. Перевірити у звіті, що події є в кожному місті, а в базі вони з `link_only = true`. Потім повний обхід; записати в README, скільки він триває. Понад 100 хвилин (межа 120) — нові міста йдуть окремим запуском у дні обходу розкладу.
- [ ] **Step 6: Коміт** `feat(імпорт): одинадцять міст лише для поїздок`

---

# Частина 2. Розклад

### Task 3: Розбір розкладу

**Files:**
- Create: `tools/timetable/__init__.py`, `tools/timetable/parse.py`, `tools/timetable/testdata/{kyiv_lviv,train_130005}.html` (дві збережені сторінки УЗ)
- Test: `tools/timetable/test_parse.py`

**Interfaces:**
- Produces:

```python
@dataclass(frozen=True)
class Row: train_id: int; number: str; fast: bool; periodicity: str; station: str; departs: dt.time; arrives: dt.time
@dataclass(frozen=True)
class Stop: station: str; arrives: dt.time | None; departs: dt.time | None
@dataclass(frozen=True)
class Run: departs_at: dt.datetime; arrives_at: dt.datetime; number: str; fast: bool
class UnknownPeriodicity(ValueError): ...

def parse_rows(html: str) -> list[Row]
def parse_stops(html: str) -> list[Stop]
def day_offset(stops: list[Stop], station: str) -> int
def run_days(periodicity: str, first: dt.date, last: dt.date) -> set[dt.date]
def runs(row: Row, offset: int, first: dt.date, last: dt.date) -> list[Run]
def merge(runs: list[Run]) -> list[Run]
```

- [ ] **Step 1: Тести, що падають.** `run_days`, межі 24.12.2026 – 23.01.2027:

| Запис | Є | Нема |
|---|---|---|
| `з 13/12/2026 щоденно * курсує зі змінами з 26/12/2026` | 25.12 | 26.12, 02.01 |
| `26, 30/12/2026; 1, 3, 5, 7, 9/01/2027` | 26.12, 09.01 | 27.12, 10.01 |
| `13–31/12/2026 по непарних; 1–31/01 по парних` | 25.12, 02.01 | 26.12, 03.01 |
| `з 13/12/2026 по пт, сб, нд, додатково 28, 29/12/2026` | 25.12, 28.12 | 30.12 |
| `з 13/12/2026 щоденно, крім ср, додатково 30/12/2026 * відмінено 31/12/2026` | 30.12, 01.01 | 31.12, 06.01 |
| `13–31/12/2026, 5–23/01/2027 щоденно` | 31.12, 05.01 | 02.01 |

  Далі:
  - `test_unknown_periodicity`: `"за окремим графіком"` → `UnknownPeriodicity`, а не порожня множина.
  - `test_day_offset`: потяг 130005 (Харків 14:55 → Рахів): `"Київ-Пас."` → 0, `"Львів"` → 1.
  - `test_kyiv_lviv_25_december`: зі збереженої сторінки на 25.12.2026 є №103 22:50→08:34, №741 15:55→22:01, №43 22:34→05:10.
  - `test_merge`: два номери з однаковими годинами → один рейс.
  - `test_clock_change`: виїзд 27.03.2027 22:00, прибуття 06:00 → `+02:00` і `+03:00`, тривалість 7 годин.
- [ ] **Step 2:** `python3 -m unittest discover -s tools/timetable -p 'test_*.py' -t .` Expected: FAIL «No module named».
- [ ] **Step 3:** реалізувати. Рік, якого в записі нема, береться від сусідньої дати праворуч, інакше — найближчий до `first`. `fast` — у номері є «ІНТЕРСІТІ». `day_offset` рахує переходи через північ до відправлення зі станції. День рейсу = день із запису + `offset`; прибуття не пізніше за виїзд означає наступну добу.
- [ ] **Step 4:** тести. Expected: PASS.
- [ ] **Step 5: Коміт** `feat(розклад): розбір розкладу УЗ`

### Task 4: Обхід, рейси в базі, ціни

**Files:**
- Create: `supabase/migrations/20261225110000_timetable.sql`, `tools/timetable/crawl.py`, `tools/timetable/__main__.py`, `tools/timetable/fares.json`, `tools/timetable/README.md`
- Modify: `.gitignore` (`tools/timetable/cache/`), `.github/workflows/ci.yml` (тести `tools/timetable`)
- Test: `supabase/tests/timetable.sql`, `tools/timetable/test_crawl.py`

**Interfaces:**
- Consumes: `private.trip_cities.stations`; `parse.*` з Task 3; `tools.ingest.fetch.get`; `apply_sql.connect`.
- Produces:
  - `private.train_routes(from_city, to_city, loaded_at timestamptz, runs integer)`, ключ — пара міст;
  - `private.train_runs(from_city, to_city, departs_at, arrives_at, number text, fast boolean)`, ключ — перші чотири; лише рейси з виїздом пт–пн;
  - `private.train_fares(city_a, city_b, fast boolean, price integer, checked_on date)`, `city_a < city_b`;
  - `private.load_route(p_from text, p_to text, p_runs jsonb, p_at timestamptz, p_force boolean default false) returns text`: `'loaded'` або `'kept'`;
  - `private.load_fares(p_fares jsonb) returns integer`;
  - `python3 -m tools.timetable --env dev|prod [--from МІСТО] [--force] [--report FILE]`.

- [ ] **Step 1: SQL-тест, що падає** (`timetable.sql`):
  - 10 рейсів → `'loaded'`; далі 4 рейси → `'kept'`, у таблиці ті самі 10, `loaded_at` старий; те саме з `p_force` → `'loaded'`, 4;
  - 6 рейсів, далі 2 → `'loaded'`: поріг діє від 8 майбутніх рейсів і спаду понад половину;
  - `load_fares` замінює весь список; `anon` не читає жодної з трьох таблиць.
- [ ] **Step 2: Python-тести, що падають** (мережу підмінено):
  - `test_failed_direction_keeps_others`: один напрямок віддає 500 → `load_route` для нього не кличеться, решта записана, код виходу 1, у звіті `failed: ["Київ → Львів"]`;
  - `test_unknown_periodicity_goes_to_report`: рядок пропущено, текст запису є у звіті;
  - `test_empty_direction_is_skipped_for_six_days`: `runs = 0`, `loaded_at` 3 доби тому → запиту нема; 7 діб → є;
  - `test_two_stations`: Полтава – Київ читається з обох станцій, рейси злиті;
  - `test_fares_file`: міста з 16, ціна > 0, дата не в майбутньому, пари без повторів.
- [ ] **Step 3:** запустити обидва набори. Expected: FAIL.
- [ ] **Step 4:** реалізувати. Один потік, пауза 1,5 с, `USER_AGENT` і robots — з `tools.ingest.fetch`. Сторінки потягів — у `cache/` за id, назавжди. `fares.json`: `[{"a": "Київ", "b": "Львів", "fast": false, "price": 265, "checked": "2026-12-24"}]`; далі доповнює людина. README: як зняти ціни руками з сайту УЗ, з яких 15 пар почати.
- [ ] **Step 5:** тести. Expected: PASS.
- [ ] **Step 6:** справжній обхід на dev. Expected: `failed` порожній; у звіті скільки напрямків, рейсів, нерозібраних записів і хвилин. На найближчу суботу звірити три рейси Київ – Львів із сайтом очима.
- [ ] **Step 7: Коміт** `feat(розклад): обхід УЗ і рейси в базі`

---

# Частина 3. Відбір

### Task 5: «Чи варте це дороги»

**Files:**
- Create: `supabase/migrations/20261225120000_trip_verdict.sql`, `tools/ingest/trip.py`
- Modify: `tools/ingest/agent.py` (`_fill`, новий прохід), `emit.py`, `pipeline.py` (`Item`), `__main__.py` (`settle_blurbs`)
- Test: `tools/ingest/test_agent.py`, `tools/ingest/test_ingest.py`

**Interfaces:**
- Produces: колонки `events.trip smallint` (0, 1, 2) і `events.trip_why text` (1–160 знаків), без прав для `anon`; `trip.fits(item, now) -> bool`; `trip.spread(items) -> list` (по черзі з кожних вихідних); `Agent.trip(items, now, cache_path=None) -> dict` з `asked`, `cached`, `left`, `twos`; `Item.trip: tuple[int, str] | None`; `emit.trips_sql(items) -> str`; `Agent._fill(..., order=None)`.

- [ ] **Step 1: Тести, що падають**
  - `test_trip_fits`: сб 11:00 і нд 14:00 — так; сб 10:59, нд 14:01, пʼяті вихідні, `kids`, `cinema`, «Стендап (18+)» — ні.
  - `test_trip_answers`: `"2|Орган у костелі XV століття"` → `(2, "Орган у костелі XV століття")`; `"1|щось"` → `(1, "")`; `"0"` → `(0, "")`; речення понад 160 знаків → `(2, "")`; `"так"` чи нема відповіді → `None`.
  - `test_trip_far_weekend_not_starved`: 10 подій на ближні вихідні, 10 на дальні, ліміт 4 → питаємо 2 і 2, `left == 16`.
  - `test_trips_sql_skips_unanswered`: `None` у SQL нема; `(0, "")` пише `0` і `null`.
  - Наявні тести `describe` і `pitch` лишаються зелені: `_fill` без `order` не змінився.
- [ ] **Step 2:** `python3 -m unittest tools.ingest.test_agent tools.ingest.test_ingest`. Expected: FAIL.
- [ ] **Step 3:** реалізувати за зразком `pitch`: кеш `tools/ingest/cache/trip.json`, до 400 нових за прогін, після `pitch`. У підказці — три рівні слово в слово з розділу «Відбір» дизайну, місто події й правило «порожньо краще за вигадку». Рядок звіту: «Варте дороги: двійок …, без відповіді …».
- [ ] **Step 4:** тести. Expected: PASS.
- [ ] **Step 5:** прогін на dev з `--agent`, виписати всі події 9–10 січня з оцінкою. Expected: лялькові вистави й майстер-класи — 0, опера й орган — 2. Не так — правимо підказку, не дані.
- [ ] **Step 6: Коміт** `feat(імпорт): відбір «варте дороги»`

---

# Частина 4. Підбір

### Task 6: Функція поїздок

**Files:**
- Create: `supabase/migrations/20261225130000_trips.sql`
- Test: `supabase/tests/trips.sql`
- Modify: `docs/code/how-it-works.md`

**Interfaces:**
- Consumes: Task 1, 4, 5; `public.city_curfews`.
- Produces:

```sql
private.trip_matches(p_home text, p_saturday date, p_interests text[] default '{}', p_events uuid[] default null,
  p_now timestamptz default now())
returns table(city text, lead uuid, spares uuid[], loaded_at timestamptz,
  out_departs timestamptz, out_arrives timestamptz, out_number text, out_fast boolean,
  night_departs timestamptz, night_arrives timestamptz, night_number text, night_fast boolean, night_same_day boolean,
  sunday_departs timestamptz, sunday_arrives timestamptz, sunday_number text, sunday_fast boolean, sunday_same_day boolean)
private.uz_url(p_from text, p_to text, p_day date) returns text
public.trips(p_home text, p_interests text[] default '{}') returns jsonb      -- чотири вихідні разом
public.trip(p_home text, p_event_id uuid) returns jsonb                       -- одна поїздка або null
public.check_trips(p_trips jsonb) returns jsonb                               -- до 20 збережених
```

  Без `p_events` — одна поїздка на місто і лише двійки. З `p_events` — рядок на кожну з цих подій, відбір «варте дороги» не діє, решта правил діє.

  Відповідь `trips`: `{home, cities[], weekends: [{saturday, trips[]}]}`. Поїздка: `{home, city, event, out, backs[], spares[], timetable}`; місто: `{city, to, in, from, latitude, longitude}`; подія: `{id, title, category, starts_at, place, image_url, price_from, free, why}`; потяг: `{number, departs_at, arrives_at, fast, url, sale_from, fare}`; `backs[]`: `{kind: "night"|"sunday", same_day, run}`, нічний перший. `sale_from` є, лише поки продаж закрито. `timetable` — дата старішого з двох напрямків. `check_trips` нічого не зберігає. `check_trips` бере `[{id, starts_at, home, city, out_departs, out_arrives, back_departs, back_arrives}]` і віддає `[{id, state}]`, `state` — `ok`, `cancelled`, `moved`, `out_gone`, `back_gone`, `unknown`.

- [ ] **Step 1: Тест, що падає.** На початку: `update public.events set trip = null`, `delete from private.train_runs`, свої рейси й події. Дім — Київ, якщо не сказано інше. Час рахувати від наступного четверга, як `pg_temp.thu()` у `digest.sql`, щоб тест не застарів; дати нижче — для четверга 24.12.2026, 12:00, і суботи 09.01.2027. Сама функція бере час лише з `p_now`: ні `now()`, ні `private.is_listed`.

| Перевірка | Дано | Очікуємо |
|---|---|---|
| найпізніший туди | сб 05:30→11:00 і сб 08:37→15:35, подія 19:30 | 08:37 |
| дві години запасу | подія 17:30 | 05:30 |
| не раніше пʼятниці 17:00 | лише пт 16:50→23:00 | поїздки нема |
| комендантська | туди сб 04:30 з Києва або прибуття у Львів 03:52 | цей потяг не беремо |
| нічний назад | подія сб 19:30, потяги 23:20, 23:30, нд 01:40 | 23:30 |
| нічний до 01:30 | лише нд 01:30 / лише нд 01:31 | є `night` / нема |
| у неділю | нд 10:00→16:00, 16:25→22:22, 20:00→пн 05:30 | 16:25 |
| у неділю, запасний | лише 20:00→пн 05:30 | 20:00 |
| удома до пн 08:00 | лише нд 22:00→пн 08:01 | поїздки нема |
| подія в неділю 14:00 | назад 17:50, 18:10→23:40, 22:00→пн 05:30 | один варіант, 18:10, `sunday` |
| вікно подій | сб 10:59, сб 11:00, нд 14:00, нд 14:01 | ні, так, так, ні |
| без ночівлі | туди сб, назад сб 23:30 / туди пт 22:34, назад сб 23:30 (приїзд сб) / туди сб, назад нд 16:25 | так / так / ні |
| нічний туди, недільна вистава | туди сб 22:34→нд 05:10, назад нд 23:30 | `same_day` |
| відбір | `trip` 1, 0, null | поїздки нема; з `p_events` — є |
| запасні | одна двійка і три одиниці, що сходяться з тими самими потягами | два id у `spares` |
| вдома таке є | та сама назва в Києві за 59 днів / за 61 день | нема / є |
| артист є вдома | спільний артист у Києві через 30 днів | нема |
| що не беремо | `kids`, `cinema`, «(18+)», `community`, скасована | нема |
| інтереси | у місті дві двійки, `music` і `art`, інтерес `art` | `art` |
| порядок міст | інтерес → без ночівлі → менше годин | саме так |
| розклад 8 діб | `loaded_at` будь-якого з двох напрямків | поїздки нема |
| потяг уже поїхав | `p_now` сб 09:00 | 08:37 не беремо |
| дім — нове місто | Вінниця → Київ | працює |
| ціна потяга | свіжа / перевірена 91 день тому / Інтерсіті, а ціна лише на звичайний | є / null / null |
| продаж | виїзд нд 10.01 / пт 15.01 | `sale_from` null / `2026-12-26` |
| посилання | Київ → Львів 09.01 / Київ → Луцьк | `https://booking.uz.gov.ua/search-trips/2200001/2218000/list?startDate=2027-01-09` / `https://booking.uz.gov.ua/` |
| перевірка збережених | зникла подія, інший час, нема туди, нема назад, напрямок старший за 7 діб | `cancelled`, `moved`, `out_gone`, `back_gone`, `unknown` |
| чужий ввід | дім «Париж», 21 поїздка в `check_trips` | `INVALID_CITY`, `INVALID_TRIPS` |
| права | `anon` | три `public` — так; `private.*`, `events.trip` — ні |

- [ ] **Step 2:** запустити на dev. Expected: FAIL «function private.trip_matches does not exist».
- [ ] **Step 3:** реалізувати. Порядок роботи: події-кандидати → туди (`lateral`, найпізніший) → два варіанти назад (`lateral`) → рейтинг у місті → запасні. Виїзд назад поза комендантською міста, крім часу до 01:30; потяг «у неділю» виїжджає після неї. Подія в неділю: `kind = 'night'`, якщо вдома вже в понеділок, інакше `'sunday'`. Вихідні — чотири суботи від сьогоднішньої дати за Києвом; у неділю — від наступної. Рахуємо на льоту; кешу не робимо, поки вкладаємось у секунду.
- [ ] **Step 4:** тест. Expected: PASS.
- [ ] **Step 5:** на dev зі справжніми даними, від `anon`, для Києва: `explain analyze select public.trips('Київ')`. Expected: < 1000 мс. Більше — індекс, потім таблиця, яку перераховує обхід.
- [ ] **Step 6: Коміт** `feat(база): підбір поїздок на вихідні`

---

# Частина 5. Екрани й збереження

### Task 7: Моделі, правила показу, мережа, телефон

**Files:**
- Create: `core/domain/src/commonMain/kotlin/app/poruch/domain/Trip.kt`; `core/data/src/commonMain/kotlin/app/poruch/data/events/{TripDto,SupabaseTrips}.kt`; `core/data/src/commonMain/kotlin/app/poruch/data/local/LocalTrips.kt`
- Modify: `core/domain/…/Reminders.kt`; `docs/code/{domain,data}.md`
- Test: `core/domain/src/commonTest/kotlin/app/poruch/domain/TripRulesTest.kt`, `ReminderRulesTest.kt`; `core/data/src/commonTest/kotlin/app/poruch/data/events/SupabaseTripsTest.kt`, `…/local/LocalTripsTest.kt`

**Interfaces:**
- Consumes: JSON з Task 6.
- Produces:

```kotlin
@Serializable data class TripCity(val city: String, val to: String, val at: String, val from: String, val latitude: Double, val longitude: Double)
@Serializable data class TripRun(val number: String, val departsAt: String, val arrivesAt: String, val fast: Boolean, val url: String, val saleFrom: String? = null, val fare: Int? = null)
@Serializable enum class TripBackKind { NIGHT, SUNDAY }
@Serializable data class TripBack(val kind: TripBackKind, val sameDay: Boolean, val run: TripRun)
@Serializable data class TripEvent(val id: String, val title: String, val category: String, val startsAt: String, val place: String?, val imageUrl: String?, val priceFrom: Int?, val free: Boolean, val why: String?)
@Serializable data class Trip(val home: TripCity, val city: TripCity, val event: TripEvent, val out: TripRun, val backs: List<TripBack>, val spares: List<TripEvent>, val timetable: String)
data class TripWeekend(val saturday: String, val trips: List<Trip>)
data class TripBoard(val home: TripCity, val cities: List<TripCity>, val weekends: List<TripWeekend>)
@Serializable enum class TripState { OK, CANCELLED, MOVED, OUT_GONE, BACK_GONE, UNKNOWN }
@Serializable data class SavedTrip(val trip: Trip, val back: TripBackKind, val savedAt: String, val state: TripState = TripState.OK)

interface TripRepository {
    suspend fun trips(home: String, interests: List<String>): TripBoard?   // null — сервер ще не вміє
    suspend fun trip(home: String, eventId: String): Trip?
    suspend fun check(trips: List<SavedTrip>): Map<String, TripState>      // ключ — id події
}
interface TripStore { fun savedTrips(): List<SavedTrip>; fun saveTrips(trips: List<SavedTrip>); fun tripHome(): String?; fun saveTripHome(city: String) }

object TripRules {
    fun defaultWeekend(weekends: List<TripWeekend>, now: Instant): Int
    fun nextWithTrips(weekends: List<TripWeekend>, after: Int): Int?
    fun total(trip: Trip, back: TripBack): Int?
    fun link(url: String): String?
    fun live(saved: List<SavedTrip>, now: Instant): List<SavedTrip>
}
data class TripPoint(val x: Double, val y: Double)
data class TripBox(val left: Double, val top: Double, val right: Double, val bottom: Double)
object TripMap {
    const val WIDTH = 600.0; const val HEIGHT = 408.0
    val outline: List<TripPoint>
    fun place(city: TripCity): TripPoint
    fun labels(boxes: List<TripBox>, dots: List<TripPoint>): List<Int>      // індекси підписів, що не налазять
}
```

  `EventReminder` отримує `tripTo: String? = null` («до Львова») і `eventDay: String? = null` («у суботу»). `ReminderRules.trips(saved: List<SavedTrip>, enabled: Boolean, now: Instant): List<EventReminder>` з id `trip:<eventId>` і `trip-sale:<eventId>`; `ReminderRules.plan(…, trips: Set<String> = emptySet())` пропускає ці події.

- [ ] **Step 1: Тести, що падають**
  - `defaultWeekend`: ср 23.12 → 26–27.12; чт 24.12 23:59 → 26–27.12; пт 25.12 00:01 → 2–3.01.
  - `total`: 590 + 265 + 265 → 1120; нема ціни одного потяга чи події → `null`; вхід вільний → 530.
  - `link`: адреса з Task 6 → вона сама; `http://…`, `https://booking.uz.gov.ua.evil.com/`, `https://uz.gov.ua/` → `null`.
  - `live`: поїздка зникає після прибуття додому, не раніше.
  - `outline`: усі 16 міст і Сімферополь (44.95, 34.10) — усередині контуру; Варшава (52.23, 21.01) — ні.
  - `labels`: третій бокс перетинає перший → `[0, 1]`; бокс накриває чужу крапку → його нема.
  - `trips_eve`: виїзд сб 08:37, подія сб 19:30 → пт 18:00 за Києвом, `tripTo = "до Львова"`, `tomorrowAt = "08:37"`, `startsAt = "19:30"`, `eventDay = null`.
  - `trips_eve_friday_night`: виїзд пт 22:34, подія сб 19:30 → чт 18:00, `eventDay = "у суботу"`.
  - `trips_other_zone`: ті самі числа, коли пояс системи `Europe/Warsaw`.
  - `trips_sale`: у нічного назад `saleFrom` 28.12, туди 27.12 → 28.12 о 09:00 (коли продають обидва); продаж уже відкрито — нагадування нема; стан не `OK` чи `UNKNOWN` — нема жодного.
  - `plan` з `trips = {id}`: ні «завтра подія», ні «за годину» для неї.
  - `SupabaseTripsTest`: повна відповідь розбирається; невідоме поле не ламає; функції нема → `null`; `check` невідомий стан → `UNKNOWN`.
  - `LocalTripsTest`: запис і читання; зіпсований JSON → порожньо.
- [ ] **Step 2:** `./gradlew :core:domain:jvmTest :core:data:jvmTest`. Expected: FAIL (нема типів).
- [ ] **Step 3:** реалізувати. Проєкція: `S = 600 / ((40.2 − 22) · cos 48.5°)`, `x = (lon − 22) · cos 48.5° · S`, `y = (52.45 − lat) · S`. Точки контуру — з `path` затвердженого макета; точку берега (288, 292) зсунути на (294, 297), бо без цього Одеса на 2 пункти в морі. `LocalTrips` — за зразком `LocalTicketStore`, ключі `device:trips`, `device:trip-home`.
- [ ] **Step 4:** тести. Expected: PASS.
- [ ] **Step 5: Коміт** `feat(домен): поїздки, збереження й нагадування`

### Task 8: Спільна логіка

**Files:**
- Create: `shared/src/commonMain/kotlin/app/poruch/shared/{TripUseCases,TripsPresenter,TripPresenter}.kt`
- Modify: `AppState.kt`, `AppGraph.kt`, `PoruchApp.kt`, `ReminderSync.kt`, `docs/code/shared.md`
- Test: `shared/src/commonTest/kotlin/app/poruch/shared/TripsTest.kt`, `TestFakes.kt`

**Interfaces:**
- Consumes: Task 7.
- Produces:
  - `AppState.trips: TripsState(board: TripBoard?, home: String?, loading: Boolean, failed: Boolean, saved: List<SavedTrip>)`; `home` — вибір людини, інакше місто афіші, якщо воно серед 16, інакше `null`;
  - `PoruchApp`: `loadTrips(force: Boolean)`, `setTripHome(city: String)`, `saveTrip(trip: Trip, back: TripBackKind)`, `removeTrip(eventId: String)`, `tripLink(url: String, what: String): String?`;
  - `TripsPresenter(app, source: String, saturday: String?)`: `state: StateFlow<TripsScreenState>`, `selectWeekend(index: Int)`, `toggleDayTrips()`, `selectCity(city: String)`, `observe(…): Subscription`, `close()`;
  - `TripPresenter(app, home: String, eventId: String, source: String)`: `state: StateFlow<TripScreenState>`, `pickBack(kind: TripBackKind)`, `save()`, `remove()`, `observe(…)`, `close()`;
  - `TripsScreenState`: `chips, selected, dayTripsOnly: Boolean?` (null — чипа нема), `trips, showMap, offer: Int?, needHome, loading, offline, city`; `TripScreenState`: `trip, back, total, overnight, saved: SavedTrip?, broken: TripState?, saleFrom, loading, offline`.

- [ ] **Step 1: Тести, що падають**
  - дві поїздки → `showMap == false`; три → `true`;
  - нема жодної поїздки без ночівлі → `dayTripsOnly == null`;
  - вихідні порожні, наступні ні → `offer` вказує на них;
  - місто афіші поза 16 → `needHome`; після `setTripHome("Вінниця")` місто афіші не змінилось, а вибір пережив перезапуск;
  - `saveTrip` пише в `TripStore` і ставить закладку; `removeTrip` прибирає поїздку, закладка лишається;
  - збережена поїздка відкривається без мережі; з мережею й станом `OUT_GONE` — `broken`, нагадування нема, а звичайне «завтра подія» повернулось;
  - `check` упав чи дав `UNKNOWN` → збережене не чіпаємо;
  - аналітика: `trip_list(source)`, `trip_open(city, day)`, `trip_save`, `trip_buy(what)`; жодна не містить id події;
  - скасування корутини під час `loadTrips` не ставить `failed`.
- [ ] **Step 2:** `./gradlew :shared:jvmTest`. Expected: FAIL.
- [ ] **Step 3:** реалізувати. Дошку вантажимо при першому показі «Афіші» чи екрана й оновлюємо, коли їй понад годину. Збережені звіряємо при поверненні в застосунок, один запит на всі. `ReminderSync` додає `ReminderRules.trips` до наявного списку до `take(MAX_SCHEDULED)`.
- [ ] **Step 4:** `./gradlew :core:domain:jvmTest :core:data:jvmTest :shared:jvmTest`. Expected: PASS.
- [ ] **Step 5: Коміт** `feat(спільне): дошка поїздок і збережені поїздки`

### Task 9: Екрани Android

**Files:**
- Create: `androidApp/src/main/java/app/poruch/android/feature/trip/{TripsContract,TripsViewModel,TripsScreen,TripMapView,TripContract,TripViewModel,TripScreen,SavedTripTicket}.kt`
- Modify: `navigation/{Routes,NavigationModule}.kt`, `feature/Routes.kt`, `di/AppModule.kt`, `feature/mine/MyEventsScreen.kt`, `platform/Reminders.kt`, `MainActivity.kt`, `res/values/strings.xml`, `docs/code/android-features.md`

**Interfaces:**
- Consumes: Task 8.
- Produces: `TripsPage(source: String, saturday: String? = null)`, `TripPage(home: String, eventId: String, source: String)` : `NavKey`; `ReminderRules.TRIP_PREFIX = "trip:"` і `"trip-sale:"` відкривають `TripPage`.

- [ ] **Step 1:** тексти в `strings.xml`: з дизайну слово в слово, решта за голосом `PRODUCT.md`; `python3 tools/generate_copy.py`.
- [ ] **Step 2:** екран «Куди завгодно» за макетом. Підписи — перші шість міст списку, міряє `TextMeasurer`, відсіює `TripMap.labels`; обране місто підписане завжди. Мапа для TalkBack прихована: список — її повна заміна. Зона дотику крапки 48 dp. Кольори, відступи — лише з токенів; жанр — наявна палітра категорій. З «менше руху» вибір міста без анімації.
- [ ] **Step 3:** екран поїздки. «Купити квиток» — наявний вибір продавця з `DetailViewModel` і `app.ticketOpened(…, from = "trip", …)`; «Знайти на УЗ» — `app.tripLink`, далі наявне відкриття посилань. Тап по події — `Detail`.
- [ ] **Step 4:** збережені поїздки вгорі «Моїх», над вкладками; нагадування: `tripTo` і `eventDay` їдуть через `EXTRA_*` і JSON у `prefs`, інакше після перезавантаження телефону текст зникне. Старі записи без цих полів читаються.
- [ ] **Step 5:** `./gradlew :androidApp:compileDevDebugKotlin`, далі `installDevDebug` на емуляторі. Пройти й зняти скриншоти: Київ із мапою; Харків без мапи; без ночівлі; обидва варіанти назад; продаж ще закрито; нема ціни потяга; порожні вихідні; без звʼязку; збережена поїздка в режимі польоту; зламана поїздка; темна тема; шрифт 200%; 330 dp завширшки. Expected: нічого не обрізано, підписи не налазять.
- [ ] **Step 6: Коміт** `feat(android): «Куди завгодно»`

### Task 10: Екрани iOS

**Files:**
- Create: `iosApp/Poruch/Features/Trips/{TripsView,TripMapView,TripView,SavedTripTicket}.swift`
- Modify: `App/{PoruchApp,Wording}.swift`, `Features/MyEvents/MyEventsView.swift`, `Platform/Reminders.swift`, `docs/code/ios.md`

**Interfaces:**
- Consumes: Task 8, тексти Task 9.
- Produces: `TripsRoute(source: String, saturday: String?)`, `TripRoute(home: String, eventId: String, source: String)` : `Hashable`; `tripPrefix` поруч із `collectionPrefix`.

- [ ] **Step 1:** екрани за тим самим макетом; `observe` закривати через `Subscription.close()`. Мапа — `Canvas`, прихована для VoiceOver; список повний. Dynamic Type до найбільшого, Reduce Motion.
- [ ] **Step 2:** збережені вгорі «Моїх», тексти нагадувань, тап по `trip:` і `trip-sale:` відкриває поїздку й з холодного старту.
- [ ] **Step 3:** `python3 tools/sync_xcode_sources.py`; зібрати `Poruch-Dev` командою з CLAUDE.md. Expected: BUILD SUCCEEDED.
- [ ] **Step 4:** на симуляторі той самий список станів, що в Task 9, Step 5, зі скриншотами.
- [ ] **Step 5: Коміт** `feat(ios): «Куди завгодно»`

---

# Частина 6. Входи

### Task 11: Картка на «Афіші»

**Files:**
- Modify: `shared/…/HomePresenter.kt`; `androidApp/…/feature/home/{HomeScreen,HomeContract,HomeViewModel}.kt`, `feature/Routes.kt`; `iosApp/Poruch/Features/Home/HomeView.swift`
- Create: `androidApp/…/feature/home/HomeTrip.kt`, `iosApp/Poruch/Features/Home/HomeTrip.swift`
- Test: `shared/src/commonTest/kotlin/app/poruch/shared/TripsTest.kt`

**Interfaces:**
- Produces: `HomeScreenState.trip: Trip?` — перша поїздка вихідних за замовчуванням, інакше найближчих, де вони є.

- [ ] **Step 1: Тести, що падають:** дошки нема, помилка, порожньо чи дім невідомий → `trip == null`; нема на перших вихідних — береться з наступних; зміна міста афіші міняє картку.
- [ ] **Step 2:** `./gradlew :shared:jvmTest`. Expected: FAIL. Реалізувати. Expected: PASS.
- [ ] **Step 3:** картка одразу після «Вашого», перед жанрами, на обох платформах; на Android ключ елемента сталий, навіть коли порожньо (інакше список стрибає). Тап → `TripsPage("home")`.
- [ ] **Step 4:** обидві збірки, скриншот «Афіші» з карткою і без.
- [ ] **Step 5: Коміт** `feat(застосунки): «Куди завгодно» на «Афіші»`

### Task 12: «Поїхати» в артистів

**Files:**
- Create: `supabase/migrations/20261225140000_trip_radar.sql`
- Modify: `core/domain/…/Radar.kt`, `core/data/…/events/{EventDto,SupabaseEventDiscovery}.kt`, `shared/…/FollowUseCases.kt`; `androidApp/…/feature/account/{FollowsScreen,FollowsContract}.kt`, `feature/home/HomeRadar.kt`; `iosApp/Poruch/Features/Account/FollowsView.swift`, `Features/Home/HomeRadar.swift`; `docs/artist-radar.md`
- Test: `supabase/tests/artist_radar.sql`, `core/domain/…/RadarRulesTest.kt`

**Interfaces:**
- Consumes: `private.trip_matches(…, p_events)`.
- Produces: `public.artist_radar(p_ids uuid[], p_city text, p_home text default null)` (стару сигнатуру прибрати) з полем `trip: {id, city, starts_at}`; `ArtistRadar.trip: RadarTrip?`, `RadarTrip(eventId, city, startsAt)`; `EventDiscovery.artistRadar(ids, city, home)`.

- [ ] **Step 1: Тести, що падають** (`artist_radar.sql`):
  - артист лише в Луцьку → `elsewhere` містить Луцьк, а `private.radar_events` і `popular_artists` — ні;
  - дати у Львові в середу 6.01 і в суботу 9.01 → `trip` — субота, і рядок показує саме її;
  - `trip` подія з відбором 0 — є; поїздка не складається — `trip` нема;
  - виклик із двома параметрами працює, як раніше.
  - `RadarRulesTest`: рядок із `trip` показує місто й дату поїздки, без — як тепер.
- [ ] **Step 2:** запустити. Expected: FAIL. Реалізувати: власна вибірка `elsewhere` в `artist_radar`; `radar_events` не чіпаємо, бо з неї йдуть пуші. `trip_matches` кликати раз на вихідні з усіма подіями, а не на кожного артиста. Expected: PASS разом із `trip_cities.sql`.
- [ ] **Step 3:** кнопка «Поїхати» біля «Не стежити», тап → `TripPage(home, trip.eventId, "artist")`. Обидві збірки, скриншоти.
- [ ] **Step 4: Коміт** `feat(артисти): «Поїхати» на концерт в іншому місті`

### Task 13: Привід `trip` у «Підбірці»

**Files:**
- Create: `supabase/migrations/20261225150000_trip_digest.sql`
- Modify: `supabase/functions/push/{follow_text,index}.ts`; `core/domain/…/{Push,Reminders}.kt`, `core/data/…/events/SupabasePushTokens.kt`, `core/data/…/local/LocalDeviceTouch.kt`, `shared/…/PushSync.kt`; `androidApp/…/{MainActivity.kt,platform/Push.kt,platform/Reminders.kt}`; `iosApp/Poruch/{App/PoruchApp,Platform/Push,Platform/Reminders}.swift`; `docs/digest-angles.md`
- Test: `supabase/tests/digest.sql`, `supabase/functions/push/follow_text.test.mjs`, `shared/…/PushSyncTest.kt`, `core/data/…/DigestPushTest.kt`

**Interfaces:**
- Consumes: `private.trip_matches`.
- Produces:
  - `private.devices.trips boolean not null default false`; `touch_device(…, p_trips boolean default false)`; `private.digest_sends.saturday date`; `angle` дозволяє `trip`;
  - payload пуша: до наявних полів `saturday`, `out_departs`, `back: "night"|"sunday"`, `lead`; дані сповіщення: `trip` (id події), `home`, `saturday`;
  - `DeviceTouch.trips: Boolean = false`, нова збірка пише `true`; `DigestAngle.TRIP("trip")`.

- [ ] **Step 1: SQL-тести, що падають** (`digest.sql`, його четвер, 18:10):
  - пристрій із `trips`, Київ, поїздка у Львів 9–10.01 → `trip` замість `rare`, `saturday` = четвер + 16 днів: це найдальші вихідні, чий понеділок уже в продажу;
  - без `trips`, без міста, без вихідних у вільному часі → наявні приводи, як тепер;
  - поїздка 13 днів тому → інший привід; 14 днів → знову `trip`, але не про ту саму подію, хоч коли вона була;
  - інтереси вказано, а поїздки в них нема → не `trip`; інтересів нема → будь-яка;
  - сплячий 30 днів → `trip`; кожен пʼятий сплячий — контрольна група, без пуша;
  - розклад старший за 7 діб → не `trip`; решта `digest.sql` зелена.
- [ ] **Step 2: Тести тексту й клієнта, що падають**
  - `digestText`: заголовок «Львів, 9–10 січня: Rock Legends: Strings & Piano», текст «Туди сб о 08:37, назад уночі. Потяги вже в продажу»; для `sunday` — «назад у неділю»; 31 січня – 1 лютого — «31 січня – 1 лютого»; довга назва обрізана з «…», місто й дати цілі.
  - `index.ts` відхиляє `trip` без `lead`, `saturday` чи з `back: "x"`.
  - `PushSyncTest`: після оновлення застосунку пристрій записується знову, хоч минуло менше доби. `DigestPushTest`: сервер без `p_trips` → той самий виклик без нього, `served` лишається `true`.
- [ ] **Step 3:** запустити. Expected: FAIL.
- [ ] **Step 4:** реалізувати. `trip_matches` рахувати раз на місто, а не на пристрій. Тап: `digestPushOpened`, далі стек `Home → TripsPage("push", saturday) → TripPage(home, trip, "push")` на обох платформах, з холодного старту теж.
- [ ] **Step 5:** усі чотири набори. Expected: PASS. Функцію `push` викласти на dev **перед** міграцією: інакше база пошле привід, якого функція ще не знає.
- [ ] **Step 6:** на dev надіслати собі один `trip` на Android та iOS. Expected: текст, тап, «Назад» — як у дизайні.
- [ ] **Step 7: Коміт** `feat(пуші): поїздка як привід «Підбірки»`

### Task 14: Документи й викладка

**Files:**
- Create: `docs/trips.md`, `.github/workflows/timetable.yml`
- Modify: `docs/analytics.md`, `docs/roadmap.md`, `docs/code/README.md`

- [ ] **Step 1:** `docs/trips.md`: правила, звідки дані, як додати місто, як оновити ціни, коли прибираємо пуш. У `analytics.md` — чотири події й `trip_list` за тижнями. Записати два запити для висновку: частка `back_at` за 7 днів після `trip` проти інших приводів від 200 надісланих; те саме для сплячих проти контрольної групи.
- [ ] **Step 2:** `timetable.yml` за зразком `ingest.yml`: той самий runner і група `ingest` (паралельно не йдуть), `cron: "37 0 * * 1,4"`, `timeout-minutes: 60`, ручний запуск на dev і prod. У `main` файл іде останнім, уже після «так» зі Step 5: з цієї миті графік сам пише в prod.
- [ ] **Step 3:** уся перевірка: `./gradlew jvmTest`, обидві збірки, `python3 -m unittest` для `tools/ingest` і `tools/timetable`, `node --test worker/*.test.mjs tools/*_test.mjs`, `node supabase/functions/push/follow_text.test.mjs`, усі нові SQL-тести на dev.
- [ ] **Step 4: Власник, руками:** відкрити пошук УЗ для 10 міст без коду й дати коди; занести ціни «від» для 15 пар з Києва; підтвердити комендантську годину 11 нових міст.
- [ ] **Step 5: Питання власнику.** Prod лише після «так», у такому порядку: міграції 1–4 → повний обхід афіш → перший обхід розкладу → перевірка `trips` для Києва й Львова очима → функція `push` → міграції 5–6 → графік розкладу. Збірки в стори вивантажує власник. До виходу нової версії ніхто нічого не помітить: старі застосунки `p_trips` не шлють.
