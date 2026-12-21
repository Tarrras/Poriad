"""Сайти організаторів (sites.py) на збережених сторінках 2026-12-20 (tools/ingest/fixtures/)."""
import datetime as dt
import json
import pathlib
import unittest
from unittest.mock import patch

from tools.ingest import pipeline, sites
from tools.ingest.fetch import Response
from tools.ingest.normalize import zone
from tools.ingest.sources import by_slug
from tools.ingest.venues import VenueIndex

FIXTURES = pathlib.Path(__file__).parent / "fixtures"
NOW = dt.datetime(2026, 12, 20, 9, 0, tzinfo=dt.timezone.utc)
KYIV = zone("Europe/Kyiv")


def fixture(name: str) -> str:
    return (FIXTURES / name).read_text("utf-8")


def fake_site(pages: dict, asked: list):
    def get(url, **kwargs):
        asked.append(url)
        return Response(url, 200, pages[url]) if url in pages else Response(url, 404, "")
    return get


def harvest(slug: str, city: str, pages: dict, index: VenueIndex, now=NOW):
    asked = []
    with patch("tools.ingest.pipeline.get", side_effect=fake_site(pages, asked)):
        items, counters = pipeline.harvest(by_slug(slug), city, index, now=now)
    return items, counters, asked


def local(item) -> tuple[str, str]:
    return (item.starts_at.astimezone(KYIV).strftime("%d.%m %H:%M"), item.ends_at.astimezone(KYIV).strftime("%H:%M"))


class Interesniy(unittest.TestCase):
    calendar = by_slug("interesniy").listing_urls["Київ"]
    page = "https://www.interesniy.kiev.ua/excursion/podolskie-spletni-s-bokalom-vina/"

    def test_every_session_of_the_calendar_page_not_only_the_jsonld_one(self):
        index = VenueIndex([], "Київ", {"Скверик напроти церкви Миколи Набережного": {"lat": 50.467, "lon": 30.523}})
        items, counters, asked = harvest("interesniy", "Київ", {
            self.calendar: fixture("interesniy_calendar.html"), self.page: fixture("interesniy_excursion.html")}, index)
        self.assertEqual(asked, [self.calendar, self.page])            # «Куренівка» з меню — не сеанс календаря
        self.assertEqual(sorted(local(i) for i in items), [("09.01 15:00", "17:00"), ("24.01 15:00", "17:00"),
                                                            ("27.12 15:00", "17:00"), ("30.01 15:00", "17:00")])
        item = items[0]
        self.assertEqual((item.category, item.category_how, item.price_min, item.stage),
                         ("tours", "catalog", 650.0, "published"))
        self.assertEqual(item.venue_name, "Скверик напроти церкви Миколи Набережного")
        self.assertIn("Вулиця Григорія Сковороди 12/8", item.address)
        self.assertEqual(item.artists, [])                              # гід — не артист
        self.assertNotIn("error", counters)

    def test_meeting_point_keeps_the_street_with_a_house_number_for_the_geocoder(self):
        cases = {
            "Палац творчості молоді, Подільского района, Контрактова площа, 12":
                ("Палац творчості молоді, Подільского района", "Контрактова площа, 12"),
            "вул. Хорива, 8": ("", "вул. Хорива, 8"),
            "провулок Михайлівський, 8 (біля дерева, що росте із паркану)":
                ("біля дерева, що росте із паркану", "провулок Михайлівський, 8"),
            "біля прохідної на Кіностудію, м. Шулявська, проспект Перемоги, 44":
                ("біля прохідної на Кіностудію, м. Шулявська", "проспект Перемоги, 44"),
            "Мала Житомирська, 17 у галереї MODI Art&Wine": ("у галереї MODI Art&Wine", "Мала Житомирська, 17"),
            # Без будинку геокодувати нічого: лише псевдонім (aliases.json, `_цікавий_київ`) або review.
            "Фонтан «Самсон» на Контрактовій площі": ("Фонтан «Самсон» на Контрактовій площі", None),
            "Софійська площа, вхід біля дзвіниці": ("Софійська площа, вхід біля дзвіниці", None),
        }
        for text, (name, street) in cases.items():
            place = sites.meeting_point(text)
            self.assertEqual((place["name"], (place.get("address") or {}).get("streetAddress")), (name, street), text)


DEBUDE_TAG = "https://debude.in.ua/tags/{}/"


class Debude(unittest.TestCase):
    source = by_slug("debude")
    tag = DEBUDE_TAG
    empty = {DEBUDE_TAG.format(t): "<html></html>" for t in sites.DEBUDE_TAGS if t != "kviz"}

    def test_only_upcoming_games_with_the_place_from_the_description(self):
        items, counters, asked = harvest("debude", "Одеса", {**self.empty, self.tag.format("kviz"): fixture("debude_kviz.html")},
                                         VenueIndex([], "Одеса", {"TREF Beer Hub": {"lat": 46.43, "lon": 30.72}}))
        self.assertEqual([(i.title, i.category, i.venue_name, i.address, local(i)[0]) for i in items],
                         [('Квіз "Фінальні квізерунки"', "games", "TREF Beer Hub",
                           "TREF Beer Hub, Люстдорфська дорога, 55-3", "22.12 19:00")])
        self.assertNotIn(self.tag.format("kviz") + "?page=2", asked)  # на першій сторінці вже минулі
        self.assertNotIn("error", counters)

    def test_next_page_only_while_the_whole_page_is_upcoming(self):
        asked = []
        pages = {**self.empty, self.tag.format("kviz"): fixture("debude_kviz.html")}
        events, report = sites.collect("debude", self.source, "Одеса", get=fake_site(pages, asked),
                                       now=dt.datetime(2026, 11, 29, 9, 0, tzinfo=dt.timezone.utc))
        self.assertIn(self.tag.format("kviz") + "?page=2", asked)
        self.assertEqual(len(events), 12)
        places = {e["name"]: (e["location"]["name"], (e["location"].get("address") or {}).get("streetAddress"))
                  for e in events}
        # «Квізерунки відбудуться … у закладі Хмільна качка (…)»: організатор — не заклад.
        self.assertEqual(places["Квізерунки 30 листопада"], ("Хмільна качка", "вул. Рішельєвська, 31, на розі Троїцької"))
        self.assertEqual(places["The Quiz Lite 19 грудня"], ("UNIT", "вул. Тираспольська, 22"))   # «у UNIT CAFE»
        self.assertEqual(places['Благодійна гра "Увімкніть логіку" 10 грудня'], ("Тайм ресторан", None))  # без адреси


class Lukl(unittest.TestCase):
    url = by_slug("lukl").listing_urls["Київ"]
    index = VenueIndex([], "Київ", {"Відділ літератури іноземними мовами": {"lat": 50.435, "lon": 30.6}})

    def test_rest_events_in_utc_with_the_street_without_the_city(self):
        items, counters, _ = harvest("lukl", "Київ", {self.url: fixture("lukl_events.json")}, self.index)
        self.assertEqual(sorted(local(i) for i in items), [("02.01 11:00", "14:00"), ("26.12 11:00", "14:00")])
        self.assertEqual({(i.title, i.venue_name, i.address, i.stage) for i in items},
                         {("English Speaking Club", "Відділ літератури іноземними мовами",
                           "Відділ літератури іноземними мовами, бульвар І. Шамо, 2/7", "published")})
        self.assertNotIn("error", counters)

    def test_all_day_skipped_and_next_page_followed(self):
        data = json.loads(fixture("lukl_events.json"))
        first, second = data["events"]
        nxt = "https://lukl.kyiv.ua/wp-json/tribe/events/v1/events?per_page=50&page=2"
        pages = {self.url: json.dumps({"events": [first, {**first, "all_day": True, "url": first["url"] + "x/"}],
                                       "next_rest_url": nxt}),
                 nxt: json.dumps({"events": [second]})}
        items, _, asked = harvest("lukl", "Київ", pages, self.index)
        self.assertEqual(asked, [self.url, nxt])
        self.assertEqual(sorted(i.canonical_url for i in items), sorted([first["url"], second["url"]]))

    def test_empty_calendar_is_not_an_error(self):
        items, counters, _ = harvest("lukl", "Київ", {self.url: '{"events": []}'}, self.index)
        self.assertEqual(items, [])
        self.assertNotIn("error", counters)


if __name__ == "__main__":
    unittest.main()
