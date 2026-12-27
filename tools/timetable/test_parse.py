import datetime as dt
import pathlib
import unittest

from tools.timetable import parse

DATA = pathlib.Path(__file__).parent / "testdata"
FIRST, LAST = dt.date(2026, 12, 24), dt.date(2027, 1, 23)


def day(text):
    d, m = map(int, text.split("."))
    return dt.date(2026 if m == 12 else 2027, m, d)


def days(text):
    return {day(t) for t in text.split()}


ALL = {FIRST + dt.timedelta(n) for n in range((LAST - FIRST).days + 1)}


def page(name):
    return (DATA / name).read_text(encoding="utf-8")


def row(departs, arrives, number="1", fast=False, periodicity="щоденно"):
    return parse.Row(1, number, fast, periodicity, "Київ-Пас.", "Львів",
                     dt.time.fromisoformat(departs),
                     dt.time.fromisoformat(arrives))


class RunDays(unittest.TestCase):
    def check(self, periodicity, has, has_not):
        days = parse.run_days(periodicity, FIRST, LAST)
        for text in has.split():
            self.assertIn(day(text), days, f"{periodicity}: {text}")
        for text in has_not.split():
            self.assertNotIn(day(text), days, f"{periodicity}: {text}")

    def check_exact(self, cases):
        for periodicity, days in cases:
            with self.subTest(periodicity):
                self.assertEqual(days, parse.run_days(periodicity, FIRST, LAST))

    def test_table(self):
        self.check_exact([
            ("з 13/12/2026 щоденно * курсує зі змінами з 26/12/2026", days("24.12 25.12")),
            ("26, 30/12/2026; 1, 3, 5, 7, 9/01/2027", days("26.12 30.12 1.01 3.01 5.01 7.01 9.01")),
            ("13–31/12/2026 по непарних; 1–31/01 по парних",
             days("25.12 27.12 29.12 31.12 2.01 4.01 6.01 8.01 10.01 12.01 14.01 16.01 18.01 20.01 22.01")),
            ("з 13/12/2026 по пт, сб, нд, додатково 28, 29/12/2026",
             days("25.12 26.12 27.12 28.12 29.12 1.01 2.01 3.01 8.01 9.01 10.01 15.01 16.01 17.01 22.01 23.01")),
            ("з 13/12/2026 щоденно, крім ср, додатково 30/12/2026 * відмінено 31/12/2026",
             ALL - days("31.12 6.01 13.01 20.01")),
            ("13–31/12/2026, 5–23/01/2027 щоденно", ALL - days("1.01 2.01 3.01 4.01")),
        ])

    def test_bare_day_before_first_of_month(self):
        self.check_exact([
            ("28, 30, 1/01/2027", days("28.12 30.12 1.01")),
            ("31–2/01/2027 щоденно", days("31.12 1.01 2.01")),
            ("з 1/12/2026 щоденно, крім 30, 1/01/2027", ALL - days("30.12 1.01")),
            ("щоденно * відмінено 30, 1/01/2027", ALL - days("30.12 1.01")),
        ])

    def test_leap_day_without_year(self):
        self.assertEqual(set(), parse.run_days("29/02", FIRST, LAST))
        self.assertEqual({dt.date(2028, 2, 29)},
                         parse.run_days("29/02", dt.date(2028, 2, 1), dt.date(2028, 3, 1)))

    def test_real_wordings(self):
        for case in [
            # дата без року перед діапазоном; «крім» датою; змінені дні діапазоном через Новий рік
            ("13/12; 19–25/12 щоденно; 26/12/2026–10/01/2027 щоденно, крім 31/12/2026 "
             "* курсує зі змінами 26/12/2026–10/01/2027", "25.12", "26.12 31.12 09.01"),
            ("24/12; з 26/12/2026 по пт, сб, нд, додатково 29, 30/12/2026",
             "24.12 26.12 29.12 01.01", "25.12 28.12"),
            # рік лише в наступному відрізку
            ("26, 27, 28, 29/12/2026; 2–4/01, 9–12/01, 17, 18/01, 23–26/01 щоденно; 30, 31/01/2027",
             "29.12 03.01 23.01", "30.12 05.01"),
            ("з 26/12/2026 щоденно * відмінено 12/01; 16/02; 16/11/2027", "26.12 11.01 13.01", "25.12 12.01"),
            ("25/12/2026; 1–3/01, 8–11/01 щоденно * курсує зі змінами 1–3/01, 8–11/01/2027",
             "25.12", "01.01 09.01"),
            ("13–31/12/2026, 2–30/01/2027 щоденно * відмінено 24/12/2026 "
             "* курсує зі змінами 26–31/12/2026, 2–30/01/2027", "25.12", "24.12 27.12 03.01"),
            ("з 26/12/2026 щоденно, крім вт, ср, додатково 30/12/2026, 6/01/2027 * відмінено 1/01/2027",
             "30.12 06.01 31.12", "29.12 05.01 01.01"),
            ("з 11/01/2027 по пн, ср, пт", "11.01 13.01", "08.01 12.01"),
        ]:
            with self.subTest(case[0]):
                self.check(*case)

    def test_unknown_periodicity(self):
        for text in ["за окремим графіком", "", "щоденно * з пересадкою", "з 13/12/2026 щоденно, крім свят",
                     "31/02/2027", "31/02", "5 щоденно",
                     "31–2/12/2026 щоденно"]:
            with self.subTest(text), self.assertRaises(parse.UnknownPeriodicity):
                parse.run_days(text, FIRST, LAST)


class Pages(unittest.TestCase):
    def test_parse_rows(self):
        rows = parse.parse_rows(page("kyiv_lviv.html"))
        first = rows[0]
        self.assertEqual(parse.Row(130005, "1", False, "з 13/12/2026 щоденно * курсує зі змінами з 26/12/2026",
                                   "Київ-Пас.", "Львів", dt.time(21, 37), dt.time(3, 52)), first)
        self.assertTrue(next(r for r in rows if r.number == "741").fast)

    def test_parse_rows_rejects_changed_markup(self):
        broken = '<tr><td><a href="?ntrain=1&by_id=1">1</a></td><td>Харків Рахів</td></tr>'
        with self.assertRaisesRegex(ValueError, "2"):
            parse.parse_rows(broken)

    def test_day_offset(self):
        stops = parse.parse_stops(page("train_130005.html"))
        self.assertEqual(parse.Stop("Харків-Пас.", None, dt.time(14, 55)), stops[0])
        self.assertEqual(parse.Stop("Рахів", dt.time(9, 55), None), stops[-1])
        self.assertEqual(0, parse.day_offset(stops, "Київ-Пас."))
        self.assertEqual(1, parse.day_offset(stops, "Львів"))
        self.assertEqual(1, parse.day_offset(stops, "Львів", arriving=True))
        self.assertEqual(0, parse.day_offset(stops, "Київ-Пас.", arriving=True))
        for arriving in (False, True):
            with self.assertRaisesRegex(ValueError, "Одеса-Головна"):
                parse.day_offset(stops, "Одеса-Головна", arriving)

    def test_longer_than_a_day(self):
        stops = parse.parse_stops(page("train_130006.html"))
        offset = parse.day_offset(stops, "Дніпро-Головний")
        arrive = parse.day_offset(stops, "Ужгород", arriving=True)
        d = dt.date(2026, 12, 25)
        (run,) = parse.runs(row("16:00", "17:00", "3"), offset, arrive, d, d)
        self.assertEqual("2026-12-26T17:00:00+02:00", run.arrives_at.isoformat())
        self.assertEqual(dt.timedelta(hours=25), run.arrives_at - run.departs_at)

    def test_overnight(self):
        stops = parse.parse_stops(page("train_130005.html"))
        d = dt.date(2026, 12, 25)
        (run,) = parse.runs(row("21:37", "03:52"), parse.day_offset(stops, "Київ-Пас."),
                            parse.day_offset(stops, "Львів", arriving=True), d, d)
        self.assertEqual("2026-12-26T03:52:00+02:00", run.arrives_at.isoformat())
        self.assertEqual(dt.timedelta(hours=6, minutes=15), run.arrives_at - run.departs_at)

    def test_kyiv_lviv_25_december(self):
        day_ = dt.date(2026, 12, 25)
        found = set()
        for r in parse.parse_rows(page("kyiv_lviv.html")):
            found |= {(x.number, f"{x.departs_at:%H:%M}", f"{x.arrives_at:%H:%M}")
                      for x in parse.runs(r, 0, int(r.arrives < r.departs), day_, day_)}
        self.assertLessEqual({("103", "22:50", "08:34"), ("741", "15:55", "22:01"), ("43", "22:34", "05:10")}, found)


class Runs(unittest.TestCase):
    def test_offset_shifts_the_day_from_first_station(self):
        r = row("04:12", "06:17", periodicity="31/12/2026")
        got = parse.runs(r, 1, 1, dt.date(2027, 1, 1), dt.date(2027, 1, 1))
        self.assertEqual(["2027-01-01T04:12:00+02:00"], [x.departs_at.isoformat() for x in got])
        self.assertEqual([], parse.runs(r, 1, 1, dt.date(2026, 12, 31), dt.date(2026, 12, 31)))

    def test_merge(self):
        d = dt.date(2026, 12, 25)
        a = parse.runs(row("22:00", "06:00", "9"), 0, 1, d, d)
        b = parse.runs(row("22:00", "06:00", "10"), 0, 1, d, d)
        c = parse.runs(row("07:00", "12:00", "741", True), 0, 0, d, d)
        self.assertEqual(["741", "9"], [x.number for x in parse.merge(a + b + c)])

    def test_clock_change(self):
        d = dt.date(2027, 3, 27)
        (run,) = parse.runs(row("22:00", "06:00"), 0, 1, d, d)
        self.assertEqual("2027-03-27T22:00:00+02:00", run.departs_at.isoformat())
        self.assertEqual("2027-03-28T06:00:00+03:00", run.arrives_at.isoformat())
        self.assertEqual(dt.timedelta(hours=7), run.arrives_at - run.departs_at)


if __name__ == "__main__":
    unittest.main()
