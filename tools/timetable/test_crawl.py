import datetime as dt
import json
import pathlib
import tempfile
import unittest
import urllib.parse
from unittest import mock

from tools.ingest.fetch import Response
from tools.timetable import crawl

NOW = dt.datetime(2026, 12, 25, 12, 0, tzinfo=crawl.parse.KYIV)
CITIES = {"Київ": [22000], "Львів": [23200], "Полтава": [22590, 22580]}
HEAD = "<table><tr><th>Періодичність з початкової станції маршруту</th></tr>"


def direction(*rows):
    """Сторінка напрямку: (id, номер, дні, звідки, куди, виїзд, прибуття)."""
    return HEAD + "".join(
        f'<tr><td><a href="?ntrain={i}&by_id=1">{number}</a></td><td>маршрут</td><td>{per}</td><td>{a}</td>'
        f"<td></td><td>{dep}</td><td>{b}</td><td>{arr}</td><td></td></tr>"
        for i, number, per, a, b, dep, arr in rows) + "</table>"


def train(*stations):
    return "<table>" + "".join(
        f'<tr><td><a href="?by_station=1">{name}</a></td><td>{arrives}</td><td>{departs}</td></tr>'
        for name, arrives, departs in stations) + "</table>"


ROW = (7, "91 К", "щоденно", "Київ", "Львів", "22:50", "08:34")
TRAIN = train(("Київ", "", "22:50"), ("Львів", "08:34", ""))


class Crawl(unittest.TestCase):
    def setUp(self):
        self.cache = pathlib.Path(tempfile.mkdtemp())
        self.pages, self.trains, self.requests, self.loaded, self.skipped = {}, {7: TRAIN}, [], {}, {}

    def fetch(self, url, **_):
        query = dict(urllib.parse.parse_qsl(urllib.parse.urlsplit(url).query))
        if "ntrain" in query:
            key = int(query["ntrain"])
            page = self.trains.get(key)
        else:
            key = (int(query["from_station"]), int(query["to_station"]))
            page = self.pages.get(key, HEAD + "</table>")
        self.requests.append(key)
        return Response(url, 500 if page is None else 200, page or "", final_url=url)

    def run_crawl(self, routes=None, result="loaded", **kwargs):
        def load(a, b, runs, skipped):
            self.loaded[a, b], self.skipped[a, b] = runs, skipped
            return result
        self.log = []
        with mock.patch.object(crawl.fetch, "get", self.fetch):
            return crawl.crawl(CITIES, routes or {}, NOW, load, cache=self.cache, log=self.log.append, **kwargs)

    def cached(self, page):
        (self.cache / "train_7.html").write_text(page, encoding="utf-8")

    def test_runs_from_today_for_36_days_friday_to_monday(self):
        self.pages[22000, 23200] = direction(ROW)
        self.run_crawl()
        days = [dt.datetime.fromisoformat(r["departs_at"]).date() for r in self.loaded["Київ", "Львів"]]
        self.assertEqual(dt.date(2026, 12, 25), days[0])
        self.assertEqual(dt.date(2027, 1, 30), days[-1])  # сьогодні + 36, субота
        self.assertEqual({4, 5, 6, 0}, {d.weekday() for d in days})
        self.assertEqual({"departs_at": "2026-12-25T22:50:00+02:00", "arrives_at": "2026-12-26T08:34:00+02:00",
                          "number": "91", "fast": False}, self.loaded["Київ", "Львів"][0])

    def test_train_page_is_cached_forever(self):
        self.pages[22000, 23200] = direction(ROW)
        self.run_crawl()
        self.run_crawl()
        self.assertEqual(1, self.requests.count(7))

    def test_stale_cache_is_refetched(self):
        # У кеші потяг ще прибував до опівночі, тепер — наступного ранку.
        self.cached(train(("Київ", "", "14:00"), ("Львів", "23:00", "")))
        self.pages[22000, 23200] = direction(ROW)
        report = self.run_crawl()
        self.assertEqual([], report["skipped_rows"])
        self.assertEqual("2026-12-26T08:34:00+02:00", self.loaded["Київ", "Львів"][0]["arrives_at"])
        self.assertEqual(1, self.requests.count(7))
        self.assertEqual(TRAIN, (self.cache / "train_7.html").read_text(encoding="utf-8"))

    def test_station_absent_from_cache_is_refetched(self):
        self.cached(train(("Київ-Старий", "", "22:50"), ("Львів", "08:34", "")))
        self.pages[22000, 23200] = direction(ROW)
        self.assertEqual([], self.run_crawl()["skipped_rows"])
        self.assertEqual(1, self.requests.count(7))

    def test_train_page_that_still_differs_skips_the_row(self):
        self.cached(TRAIN)
        self.pages[22000, 23200] = direction((7, "91 К", "щоденно", "Київ", "Львів", "23:10", "08:40"))
        report = self.run_crawl()
        self.assertEqual([], self.loaded["Київ", "Львів"])
        why = report["skipped_rows"][0]["why"]
        for moment in ("23:10", "08:40", "22:50", "08:34"):
            self.assertIn(moment, why)
        self.assertEqual(1, self.requests.count(7))
        line = next(line for line in self.log if "пропущено" in line)
        for part in ("91", "Київ → Львів", why):
            self.assertIn(part, line)

    def test_page_fetched_in_this_crawl_is_not_fetched_again(self):
        self.pages[22000, 23200] = direction(ROW)
        self.pages[22000, 22590] = direction((7, "91 К", "щоденно", "Київ", "Львів", "23:10", "08:40"))
        self.run_crawl()
        self.assertEqual(1, self.requests.count(7))

    def test_kept_is_reported_and_fails_the_run(self):
        report = self.run_crawl(result="kept")
        self.assertEqual(6, len(report["kept"]))
        self.assertEqual(1, crawl.exit_code(report))

    def test_failed_direction_keeps_others(self):
        self.pages[22000, 23200] = None  # 500
        report = self.run_crawl()
        self.assertNotIn(("Київ", "Львів"), self.loaded)
        self.assertEqual(5, len(self.loaded))
        self.assertEqual(["Київ → Львів"], report["failed"])
        self.assertEqual(1, crawl.exit_code(report))

    def test_page_without_timetable_is_a_failure(self):
        self.pages[22000, 23200] = "<html>технічні роботи</html>"
        self.assertEqual(["Київ → Львів"], self.run_crawl()["failed"])
        self.assertNotIn(("Київ", "Львів"), self.loaded)

    def test_broken_train_page_fails_direction_and_is_not_cached(self):
        self.pages[22000, 23200] = direction(ROW)
        self.trains[7] = "<html>технічні роботи</html>"
        self.assertEqual(["Київ → Львів"], self.run_crawl()["failed"])
        self.assertEqual([], list(self.cache.iterdir()))

    def test_short_row_fails_direction(self):
        self.pages[22000, 23200] = direction(ROW).replace("<td></td></tr>", "</tr>")
        self.assertEqual(["Київ → Львів"], self.run_crawl()["failed"])

    def test_unknown_periodicity_goes_to_report(self):
        self.pages[22000, 23200] = direction(ROW, (7, "1", "коли як", "Київ", "Львів", "22:50", "08:34"))
        report = self.run_crawl()
        self.assertEqual({"91"}, {r["number"] for r in self.loaded["Київ", "Львів"]})
        self.assertEqual(["коли як"], report["unknown"])
        self.assertEqual("Київ → Львів", report["skipped_rows"][0]["direction"])
        self.assertEqual(0, crawl.exit_code(report))

    def test_skipped_rows_are_counted_per_pair(self):
        # Полтава має дві станції: рахуємо пропуски з обох, а сусідня пара свого не отримує.
        odd = (7, "1", "коли як", "Полтава", "Київ", "22:50", "08:34")
        self.pages[22590, 22000] = direction(odd, odd)
        self.pages[22580, 22000] = direction(odd)
        self.pages[22000, 23200] = direction(ROW)
        self.trains[7] = train(("Київ", "", "22:50"), ("Полтава", "", "22:50"), ("Львів", "08:34", ""), ("Київ", "08:34", ""))
        self.run_crawl()
        self.assertEqual(3, self.skipped["Полтава", "Київ"])
        self.assertEqual({0}, {n for pair, n in self.skipped.items() if pair != ("Полтава", "Київ")})

    def test_station_missing_from_train_page_goes_to_report(self):
        self.pages[22000, 23200] = direction((7, "1", "щоденно", "Київ-Інший", "Львів", "10:00", "15:00"))
        report = self.run_crawl()
        self.assertEqual([], self.loaded["Київ", "Львів"])
        self.assertIn("Київ-Інший", report["skipped_rows"][0]["why"])

    def test_empty_direction_is_skipped_for_six_days(self):
        for age, asked in ((3, False), (7, True)):
            self.requests.clear()
            self.run_crawl({("Київ", "Львів"): (NOW - dt.timedelta(age), 0)})
            self.assertEqual(asked, (22000, 23200) in self.requests, age)
        self.requests.clear()
        self.run_crawl({("Київ", "Львів"): (NOW - dt.timedelta(3), 0)}, force=True)
        self.assertIn((22000, 23200), self.requests)

    def test_two_stations(self):
        self.pages[22590, 22000] = direction((8, "1", "щоденно", "Полтава", "Київ", "07:00", "10:00"))
        self.pages[22580, 22000] = direction((9, "2", "щоденно", "Полтава-Київська", "Київ", "12:00", "15:00"),
                                             (8, "3", "щоденно", "Полтава", "Київ", "07:00", "10:00"))
        self.trains[8] = train(("Полтава", "", "07:00"), ("Київ", "10:00", ""))
        self.trains[9] = train(("Полтава-Київська", "", "12:00"), ("Київ", "15:00", ""))
        self.run_crawl()
        runs = self.loaded["Полтава", "Київ"]
        first_day = [r["number"] for r in runs if r["departs_at"].startswith("2026-12-25")]
        self.assertEqual(["1", "2"], first_day)

    def test_second_station_failed(self):
        self.pages[22580, 22000] = None
        report = self.run_crawl()
        self.assertEqual(["Полтава → Київ"], report["failed"])
        self.assertNotIn(("Полтава", "Київ"), self.loaded)

    def test_from_one_city(self):
        self.run_crawl(origin="Львів")
        self.assertEqual({("Львів", "Київ"), ("Львів", "Полтава")}, set(self.loaded))

    def test_one_pair(self):
        self.run_crawl(origin="Київ", destination="Львів")
        self.assertEqual({("Київ", "Львів")}, set(self.loaded))


class Fares(unittest.TestCase):
    GOOD = {"a": "Київ", "b": "Львів", "fast": False, "price": 265, "checked": "2026-12-24"}

    def load(self, *fares):
        path = pathlib.Path(tempfile.mkdtemp()) / "fares.json"
        path.write_text(json.dumps(list(fares)), encoding="utf-8")
        return crawl.fares(path)

    def test_fares_file(self):
        self.assertTrue(json.loads(crawl.fares()))

    def test_bad_fares_are_refused(self):
        self.assertEqual([self.GOOD, dict(self.GOOD, fast=True)],
                         json.loads(self.load(self.GOOD, dict(self.GOOD, fast=True))))
        for change in ({"b": "Лвів"}, {"b": "Київ"}, {"fast": "ні"}, {"price": 0},
                       {"price": "265"}, {"checked": "2999-01-01"}, {"checked": "24.12.2026"}, {"note": "x"}):
            with self.subTest(change), self.assertRaisesRegex(SystemExit, "fares.json"):
                self.load(dict(self.GOOD, **change))
        reverse = dict(self.GOOD, a="Львів", b="Київ")
        self.assertEqual([reverse], json.loads(self.load(reverse)))
        for twice in (self.GOOD, reverse):
            with self.subTest(twice), self.assertRaisesRegex(SystemExit, "повторюється"):
                self.load(self.GOOD, twice)


if __name__ == "__main__":
    unittest.main()
