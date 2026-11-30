"""Згода, межі й перетворення чернеток радара на JSON-LD (radar.py)."""
import datetime as dt
import json
import pathlib
import tempfile
import unittest

from . import radar


class RadarTests(unittest.TestCase):
    def test_only_consented_complete_future_events(self):
        now = dt.datetime(2026, 12, 1, tzinfo=dt.timezone.utc)
        sample = {"city": "Одеса", "accounts": {"ok": {"consent": "2026-11-30"}, "no": {}},
                  "events": {
                      "ok/1": {"account": "ok", "post": "https://www.instagram.com/p/1/", "title": "Квіз",
                               "day": "2026-12-04", "starts_at": "2026-12-04T19:00", "place": "Реберня (з біо), вул. Дерибасівська, 20, Одеса",
                               "price": "від 300 грн", "category": "games", "review": None},
                      "ok/2": {"account": "ok", "post": "https://www.instagram.com/p/2/", "title": "Вечір",
                               "day": "2026-12-05", "starts_at": "2026-12-05T19:00", "place": "Бар", "review": "помилка: дата"},
                      "ok/3": {"account": "ok", "post": "https://www.instagram.com/p/3/", "title": "Минуле",
                               "day": "2026-11-20", "starts_at": "2026-11-20T19:00", "place": "Бар"},
                      "ok/4": {"account": "ok", "post": "https://www.instagram.com/p/4/", "title": "Без часу",
                               "day": "2026-12-06", "starts_at": None, "place": "Бар"},
                      "ok/5": {"account": "ok", "post": "https://www.instagram.com/p/5/", "title": "Йога",
                               "day": "2026-12-07", "starts_at": "2026-12-07T10:00", "place": "Парк", "price": "вхід вільний"},
                      "no/1": {"account": "no", "post": "https://www.instagram.com/p/9/", "title": "Без згоди",
                               "day": "2026-12-04", "starts_at": "2026-12-04T19:00", "place": "Бар"}}}
        with tempfile.NamedTemporaryFile("w", suffix=".json", delete=False, encoding="utf-8") as f:
            json.dump(sample, f, ensure_ascii=False)
        raw, report = radar.collect(f.name, "Одеса", now)
        pathlib.Path(f.name).unlink()
        assert [r["name"] for r in raw] == ["Квіз", "Йога"], raw
        assert raw[0]["location"] == {"@type": "Place", "name": "Реберня",
                                      "address": {"streetAddress": "вул. Дерибасівська, 20", "addressLocality": "Одеса"}}
        assert raw[0]["offers"] == {"price": "300", "priceCurrency": "UAH"}
        assert raw[1]["offers"]["price"] == "0"
        assert radar._place("вул. Генуезька, 5, Одеса", "Одеса") == ("", "вул. Генуезька, 5")
        assert radar._place("Вирій, Пасаж (бар «Порт», 2 поверх)", "Одеса") == ("Вирій", "Пасаж")
        assert radar._place("BEERTEKA, вул. Генуезька 5/2, ТРЦ Gagarinn Plaza, 4 поверх", "Одеса") == (
            "BEERTEKA", "вул. Генуезька 5/2")
        assert report["skipped"] == {"REVIEW_ERROR": 1, "PAST": 1, "INCOMPLETE": 1, "NO_CONSENT": 1}, report


if __name__ == "__main__":
    unittest.main()
