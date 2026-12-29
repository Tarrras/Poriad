"""Межі й перетворення чернеток радара на JSON-LD (radar.py)."""
import datetime as dt
import json
import pathlib
import tempfile
import types
import unittest

from . import pipeline, place_cards, radar
from .__main__ import _may_retire
from .sources import by_slug, enabled_sources


class RadarTests(unittest.TestCase):
    def test_complete_fresh_future_events_except_optout(self):
        now = dt.datetime(2026, 12, 1, tzinfo=dt.timezone.utc)
        sample = {"city": "Одеса", "accounts": {"ok": {"consent": "2026-11-30"}, "no": {"kind": "person"},
                                                "bar": {"kind": "venue"}, "gone": {"kind": "club", "optout": "2026-12-20"}},
                  "events": {
                      "ok/1": {"extracted": "2026-11-30", "account": "ok", "post": "https://www.instagram.com/p/1/", "title": "Квіз",
                               "day": "2026-12-04", "starts_at": "2026-12-04T19:00", "place": "Реберня (з біо), вул. Дерибасівська, 20, Одеса",
                               "price": "від 300 грн", "category": "games", "review": None},
                      "ok/2": {"extracted": "2026-11-30", "account": "ok", "post": "https://www.instagram.com/p/2/", "title": "Вечір",
                               "day": "2026-12-05", "starts_at": "2026-12-05T19:00", "place": "Бар", "review": "помилка: дата"},
                      "ok/3": {"extracted": "2026-11-30", "account": "ok", "post": "https://www.instagram.com/p/3/", "title": "Минуле",
                               "day": "2026-11-20", "starts_at": "2026-11-20T19:00", "place": "Бар"},
                      "ok/4": {"extracted": "2026-11-30", "account": "ok", "post": "https://www.instagram.com/p/4/", "title": "Без часу",
                               "day": "2026-12-06", "starts_at": None, "place": "Бар"},
                      "ok/5": {"extracted": "2026-11-30", "account": "ok", "post": "https://www.instagram.com/p/5/", "title": "Йога",
                               "day": "2026-12-07", "starts_at": "2026-12-07T10:00", "place": "Парк", "price": "вхід вільний"},
                      "no/1": {"extracted": "2026-11-30", "account": "no", "post": "https://www.instagram.com/p/9/", "title": "Без згоди",
                               "day": "2026-12-04", "starts_at": "2026-12-04T19:00", "place": "Бар"},
                      "bar/1": {"extracted": "2026-11-28", "account": "bar", "post": "https://www.instagram.com/p/10/", "title": "Настолки",
                                "day": "2026-12-03", "starts_at": "2026-12-03T18:00", "place": "Бар, вул. Грецька, 7",
                                "description": "Наш опис", "category": "games"},
                      "bar/2": {"extracted": "2026-11-20", "account": "bar", "post": "https://www.instagram.com/p/11/", "title": "Старе",
                                "day": "2026-12-08", "starts_at": "2026-12-08T18:00", "place": "Бар"},
                      "bar/3": {"extracted": "2026-11-20", "account": "bar", "post": "https://www.instagram.com/p/13/", "title": "Перевірене",
                                "day": "2026-12-09", "starts_at": "2026-12-09T18:00", "place": "Бар", "review": "ok"},
                      "bar/4": {"extracted": "2026-11-30", "account": "bar", "post": "https://www.threads.com/@bar/post/1", "title": "Не з Instagram",
                                "day": "2026-12-09", "starts_at": "2026-12-09T18:00", "place": "Бар"},
                      "gone/1": {"extracted": "2026-11-30", "account": "gone", "post": "https://www.instagram.com/p/12/", "title": "Прибрати",
                                 "day": "2026-12-04", "starts_at": "2026-12-04T19:00", "place": "Клуб"}}}
        with tempfile.NamedTemporaryFile("w", suffix=".json", delete=False, encoding="utf-8") as f:
            json.dump(sample, f, ensure_ascii=False)
        raw, report = radar.collect(f.name, "Одеса", now)
        pathlib.Path(f.name).unlink()
        assert [r["name"] for r in raw] == ["Квіз", "Йога", "Без згоди", "Настолки", "Перевірене"], raw
        assert raw[3]["description"] == "Наш опис", "опис чернетки — наш текст, згода йому не потрібна"
        assert raw[4]["description"] == "", "чернетка без опису"
        assert raw[0]["location"] == {"@type": "Place", "name": "Реберня",
                                      "address": {"streetAddress": "вул. Дерибасівська, 20", "addressLocality": "Одеса"}}
        assert raw[0]["offers"] == {"price": "300", "priceCurrency": "UAH"}
        assert raw[1]["offers"]["price"] == "0"
        assert radar._place("вул. Генуезька, 5, Одеса", "Одеса") == ("", "вул. Генуезька, 5")
        assert radar._place("Вирій, Пасаж (бар «Порт», 2 поверх)", "Одеса") == ("Вирій", "Пасаж")
        assert radar._place("BEERTEKA, вул. Генуезька 5/2, ТРЦ Gagarinn Plaza, 4 поверх", "Одеса") == (
            "BEERTEKA", "вул. Генуезька 5/2")
        assert report["skipped"] == {"REVIEW_ERROR": 1, "PAST": 1, "INCOMPLETE": 1, "STALE": 1,
                                     "OPT_OUT": 1, "NOT_INSTAGRAM": 1}, report


    def test_live_event_from_cabinet_drops_draft(self):
        """Організатор завів подію в кабінеті після чернетки: імпорт її не бере, а свою копію з поста лишає."""
        now = dt.datetime(2026, 12, 21, tzinfo=dt.timezone.utc)
        ev = lambda post, title, day: {"account": "quiz", "post": f"https://www.instagram.com/p/{post}/", "title": title,
                                       "day": day, "starts_at": f"{day}T19:00", "extracted": "2026-12-20",
                                       "place": "BEERTEKA, вул. Генуезька 5/2"}
        sample = {"city": "Одеса", "accounts": {"quiz": {"kind": "club"}},
                  "events": {"quiz/A": ev("A", "Квіз Quiz Time у Beerteka", "2026-12-24"),
                             "quiz/B": ev("B", "Новорічний квіз", "2026-12-26")}}
        rows = [{"title": "Квіз «Про все потрошки»", "starts_at": "2026-12-24T19:00",      # з кабінету
                 "address": "BEERTEKA, вулиця Генуезька, 5/2", "urls": []},
                {"title": "Новорічний квіз", "starts_at": "2026-12-26T19:00",               # імпорт із поста B
                 "address": "BEERTEKA, вулиця Генуезька, 5/2", "urls": ["https://www.instagram.com/p/B/"]}]
        asked = []
        with tempfile.NamedTemporaryFile("w", suffix=".json", delete=False, encoding="utf-8") as f:
            json.dump(sample, f, ensure_ascii=False)
        raw, report = radar.collect(f.name, "Одеса", now, live_rows=lambda city, days: asked.append(days) or rows)
        pathlib.Path(f.name).unlink()
        assert asked == [["2026-12-24", "2026-12-26"]], asked
        assert [r["url"] for r in raw] == ["https://www.instagram.com/p/B/"], raw
        assert report["skipped"] == {"ON_PROD": 1}, report

    def test_cabinet_event_with_bare_address(self):
        """У кабінеті часто пишуть лише адресу без назви закладу: тоді звіряємо вулицю й номер будинку."""
        events = {"lampa/X": {"title": "«Від Дунаю до Бога»: кутя з істориком", "day": "2026-12-25",
                              "starts_at": "2026-12-25T18:00", "post": "https://www.instagram.com/p/X/",
                              "place": "Дегустаційна зала «Лямпа», просп. Українських Героїв, 4"}}
        row = lambda address: [{"title": "КУТЯ від Дунаю до Бога — лекція-дегустація", "urls": [],
                                "starts_at": "2026-12-25T18:00", "address": address}]
        assert radar.prod_matches(events, row("проспект Українських Героїв, 4"), "Одеса") == {
            "lampa/X": "КУТЯ від Дунаю до Бога — лекція-дегустація"}
        assert radar.prod_matches(events, row("проспект Українських Героїв, 16"), "Одеса") == {}
        assert radar.prod_matches(events, row("вулиця Грецька, 4"), "Одеса") == {}

    def test_one_event_one_draft(self):
        def ev(account, title, place, at="2026-12-09T19:00", **kw):
            return {"account": account, "title": title, "place": place, "day": at[:10], "starts_at": at,
                    "post": f"https://www.instagram.com/p/{account}/", "extracted": "2026-12-08", **kw}
        accounts = {"bar": {"kind": "venue"}, "quiz": {"kind": "club"}, "cafe": {"kind": "venue"},
                    "party": {"kind": "club", "consent": "2026-12-01"}}
        events = {
            "bar/1": ev("bar", "Квіз", "Пивбар (заклад акаунта)"),
            "quiz/1": ev("quiz", "City Quiz #12", "THIS IS ПИВБАР, вул. Хрещатик, 5"),   # та сама хвилина й заклад
            "cafe/1": ev("cafe", "Квіз", "Кавярня, вул. Грецька, 7"),                    # той самий час, інший заклад
            "quiz/2": ev("quiz", "Квіз за «Гаррі Поттером»", "Пивбар", at="2026-12-10T19:00"),
            "bar/2": ev("bar", "Гаррі Поттер квіз", "Пивбар", at="2026-12-10T19:00"),
            "party/1": ev("party", "Різдвяна вечірка", "Пивбар", at="2026-12-11T21:00"),
            "bar/3": ev("bar", "Вечірка до Різдва", "Пивбар", at="2026-12-11T21:00"),
            "bar/4": ev("bar", "Театр ляльок", "Одеський обласний театр ляльок", at="2026-12-12T16:00"),
            "bar/5": ev("bar", "Колядки", "Одеський обласний центр культури", at="2026-12-12T16:00"),
        }
        # Лишається пост організатора: клубу, а не бару; зі згодою — понад усе.
        assert radar.duplicates(events, accounts, "Одеса") == {"bar/1": "quiz/1", "bar/2": "quiz/2",
                                                               "bar/3": "party/1"}
        rows = [{"title": "PubQuiz Київ #134", "starts_at": "2026-12-09T19:00", "address": "Кавярня, вул. Грецька, 7, Одеса",
                 "urls": ["https://kyiv.pubquiz.me/"]},
                {"title": "Різдвяна вечірка", "starts_at": "2026-12-11T21:00", "address": "Пивбар, Одеса",
                 "urls": ["https://www.instagram.com/p/party/"]}]
        # Кавярня — та сама хвилина й заклад. Вечірку імпорт уже поставив з поста клубу: для нього це не дубль,
        # а для поста бару — дубль.
        assert radar.prod_matches(events, rows, "Одеса") == {"cafe/1": "PubQuiz Київ #134",
                                                             "bar/3": "Різдвяна вечірка"}
        sample = {"city": "Одеса", "accounts": accounts,
                  "events": {**events, "cafe/1": dict(events["cafe/1"], on_prod=True)}}
        with tempfile.NamedTemporaryFile("w", suffix=".json", delete=False, encoding="utf-8") as f:
            json.dump(sample, f, ensure_ascii=False)
        raw, report = radar.collect(f.name, "Одеса", dt.datetime(2026, 12, 9, tzinfo=dt.timezone.utc))
        pathlib.Path(f.name).unlink()
        assert report["skipped"] == {"ON_PROD": 1, "DUPLICATE": 3}, report
        assert sorted(r["url"].split("/")[-2] for r in raw) == ["bar", "bar", "party", "quiz", "quiz"], raw

    def test_two_events_of_one_post_need_two_keys(self):
        """29.12: київське «Винне казино» перезаписало львівську дегустацію — той самий пост і час, один source_uid."""
        post = "https://www.instagram.com/p/DhgG7kCjNWJ/"
        kyiv = {"title": "Винне казино", "post": post, "day": "2027-01-07", "starts_at": "2027-01-07T19:00", "review": None}
        lviv = {**kyiv, "title": "Новинки з полиці Шампані"}

        def clashes(other, today="2026-12-29"):
            return radar.key_clashes({"a/X": kyiv, "lviv.json: a/X": other}, today)
        assert clashes(lviv) == {"lviv.json: a/X": "a/X"}
        assert clashes({**lviv, "review": "ok"}) == {"lviv.json: a/X": "a/X"}
        assert clashes({**lviv, "post": post + "?img_index=2"}) == {}
        assert clashes({**lviv, "starts_at": "2027-01-07T20:00"}) == {}
        assert clashes({**lviv, "review": "помилка: нема адреси"}) == {}
        assert clashes(lviv, today="2027-01-08") == {}, "минулі в імпорт не йдуть"
        assert radar.key_clashes({"a/bio": {**kyiv, "starts_at": None}, "a/bio#2": {**lviv, "starts_at": None}}, "2026-12-29") == {}
        # Порада з validate.py справді дає інший ключ, а голий пост лишається з тим самим.
        start = dt.datetime(2027, 1, 7, 17, tzinfo=dt.timezone.utc)
        assert pipeline.occurrence_uid(post, start) == post + "#poruch-start=2027-01-07T17:00:00+00:00"
        assert pipeline.occurrence_uid(post + "?img_index=2", start) != pipeline.occurrence_uid(post, start)

    def test_a_venue_event_lands_on_its_card(self):
        """Картка показує події свого майданчика: точка події має бути точкою картки, навіть коли назву знає довідник."""
        event = {"title": "Концерт хору", "starts_at": "2026-12-27T14:00", "ends_at": None, "price": "вхід вільний",
                 "category": "music", "url": "https://museum.example/concert", "description": "Опис."}
        card = {"ref": "D2", "name": "Музей", "address": "вул. Грецька, 7", "latitude": 46.47, "longitude": 30.74, "events": [event]}
        with tempfile.NamedTemporaryFile("w", suffix=".json", delete=False, encoding="utf-8") as f:
            json.dump([card, {**card, "ref": "D3", "off": True}], f, ensure_ascii=False)
        raw, report = radar.collect(f.name, "Одеса", dt.datetime(2026, 12, 26, tzinfo=dt.timezone.utc))
        pathlib.Path(f.name).unlink()
        assert [(r["name"], r["startDate"], r["offers"]["price"]) for r in raw] == [("Концерт хору", "2026-12-27T14:00", "0")], raw
        assert report["skipped"] == {}, report
        other = types.SimpleNamespace(match=lambda name: {"lat": 46.4, "lon": 30.7, "ref": "x", "how": "osm", "confidence": 0.9})
        item = pipeline._build(raw[0], by_slug("places"), "Одеса", other, dt.datetime(2026, 12, 26, tzinfo=dt.timezone.utc))
        assert (item.latitude, item.longitude, item.venue_name) == (46.47, 30.74, "Музей"), item

    def test_the_daily_import_leaves_places_to_their_own_task(self):
        """CI обходить афіші; події місць пише завдання через `--source places`, і лише воно знімає прибране з файлу."""
        assert "places" not in {s.slug for s in enabled_sources()}
        source, items = by_slug("places"), [object()] * 10
        assert source.enabled, "вимкнене джерело база не пише (emit.events_sql)"
        assert _may_retire(source, items, {}) == (True, "")
        assert not _may_retire(source, items, {"error": "база недоступна"})[0]
        assert not _may_retire(by_slug("instagram"), items, {})[0]

    def test_an_event_in_another_building_stands_there(self):
        card = {"ref": "D15", "name": "Музей", "address": "вул. Гаванна, 4", "latitude": 46.48, "longitude": 30.73, "events": [
            {"title": "Магія Різдва", "starts_at": "2026-12-24T11:00", "url": "https://m.example/a",
             "point": {"lat": 46.49, "lon": 30.74, "name": "Степова Україна", "street": "вул. Ланжеронівська, 24-а"}}]}
        (draft,) = place_cards.drafts([card])["events"].values()
        assert draft["point"]["street"] == "вул. Ланжеронівська, 24-а", draft

    def test_exhibitions_that_run_reach_the_import(self):
        """Дві виставки, відкриті в одну хвилину, — не дубль; почались давно й тривають понад 90 днів — не минуле й не «постійна пропозиція»."""
        run = {"starts_at": "2026-08-28T12:00", "ends_at": "2027-02-28T18:00", "price": None, "category": "art", "description": "Опис.", "image": "https://m.example/a.jpg"}
        card = {"ref": "X", "name": "Музей", "address": "вул. Грецька, 7", "latitude": 46.47, "longitude": 30.74, "events": [
            {**run, "title": "Виставка «Знайомі хвилі»", "url": "https://m.example/a"}, {**run, "title": "Виставка «Ненадійний оповідач»", "url": "https://m.example/b"},
            {**run, "title": "Закрита", "url": "https://m.example/c", "ends_at": "2026-12-01T18:00"}]}
        now = dt.datetime(2026, 12, 27, tzinfo=dt.timezone.utc)
        with tempfile.NamedTemporaryFile("w", suffix=".json", delete=False, encoding="utf-8") as f:
            json.dump([card], f, ensure_ascii=False)
        raw, report = radar.collect(f.name, "Одеса", now)
        pathlib.Path(f.name).unlink()
        assert (len(raw), report["skipped"], raw[0]["image"]) == (2, {"PAST": 1}, "https://m.example/a.jpg"), (raw, report)
        counters = {"rejected": 0, "reasons": {}, "withdrawals": []}
        assert len(pipeline._build_items(raw, by_slug("places"), "Одеса", None, now, None, counters)) == 2, counters


if __name__ == "__main__":
    unittest.main()
