import copy
import datetime as dt
import json
import unittest
from pathlib import Path
from types import SimpleNamespace

from tools.ingest.place_cards import CARD, check, load, problems, stale, to_sql

TODAY = dt.date(2026, 12, 27)
CARD_OK = {
    "id": "00000000-0000-4000-8000-0000000ca101", "name": "Зал", "city": "Одеса", "address": "Буй, 1", "latitude": 46.1, "longitude": 30.1,
    "genre": "sport", "kind": "скеледром", "about": [{"text": "Є траси.", "proof": [{"url": "https://a.example/", "quote": "є траси"}]}], "price": "100 грн", "hours": None, "link": "https://a.example/",
    "phone": None, "checked_at": "2026-12-20", "until": None,
    "proof": {"price": {"url": "https://a.example/", "seen": "2026-12-20"},
              "address": {"url": "https://a.example/"}, "checked_at": {"url": "https://a.example/"}},
}


def broken(**change):
    card = copy.deepcopy(CARD_OK)
    proof = change.pop("proof", {})
    card.update(change)
    card["proof"].update(proof)
    return problems([card], TODAY)


class PlaceCardsTest(unittest.TestCase):
    def test_the_real_file_is_proven(self):
        # Скільки карток, не рахуємо: цей набір тестів стоїть перед щоденним імпортом, а прибрати заклад треба того ж дня.
        self.assertEqual(problems(load(), dt.date.today()), [])

    def test_a_card_without_proof_is_refused(self):
        self.assertEqual(problems([CARD_OK], TODAY), [])
        for change in (
            {"proof": {"price": None}}, {"hours": "щодня"}, {"phone": "+380000000000"}, {"about": []},
            {"about": [{"text": "Є траси.", "proof": []}]}, {"about": [{**CARD_OK["about"][0], "until": "2026-12-31"}]}, {"about": [{**CARD_OK["about"][0], "now": True}]},
            {"about": [{"text": "Є траси.", "proof": [{"url": "https://a.example/", "quote": "слово " * 16}]}]},
            {"events": [{"title": "Турнір", "starts_at": "2026-12-28T19:00", "category": "sport", "url": "https://a.example/"}]}, {"proof": {"checked_at": {}}},
            {"checked_at": "2026-12-28"}, {"checked_at": None}, {"kind": ""}, {"genre": "padel"}, {"link": "http://a.example/"},
            {"proof": {"price": {"url": "https://a.example/"}}}, {"hours": "щодня", "proof": {"hours": {"url": "https://a.example/"}}},
        ):
            self.assertTrue(broken(**change), change)
        self.assertEqual(len(problems([CARD_OK, CARD_OK], TODAY)), 2, "той самий id і та сама точка")

    def test_an_old_price_is_left_out_but_blocks_nothing(self):
        def dated(price, hours):
            url = "https://a.example/"
            return {**CARD_OK, "hours": "щодня", "proof": {**CARD_OK["proof"], "price": {"url": url, **price}, "hours": {"url": url, **hours}}}
        old = dated({"date": "2026-06"}, {"date": "2025-12-01"})
        self.assertEqual(stale(old, TODAY), ["price", "hours"])
        self.assertEqual(problems([old], TODAY), [])
        sql = to_sql([old], TODAY)
        self.assertNotIn("100 грн", sql)
        self.assertNotIn("щодня", sql)
        self.assertEqual(stale(dated({"date": "2026-07"}, {"seen": "2026-01-01"}), TODAY), [])
        self.assertEqual(stale({**old, "off": True}, TODAY), [])

    def test_quotes_never_reach_the_database(self):
        dated = {"text": "Виставка до кінця року.", "until": "2026-12-31", "now": True, "proof": CARD_OK["about"][0]["proof"]}
        sql = to_sql([{**CARD_OK, "about": [*CARD_OK["about"], dated]}], TODAY)
        self.assertIn('\'[{"text": "Є траси."}, {"text": "Виставка до кінця року.", "until": "2026-12-31", "now": true}]\'::jsonb', sql)
        self.assertNotIn("quote", sql)

    def test_check_finds_a_quote_that_left_the_page(self):
        page = SimpleNamespace(status=200, body="<script>є траси</script><p>Є <b>траси</b>&nbsp;для&nbsp;новачків</p>")
        self.assertEqual(check([CARD_OK], lambda url, **_: page), (1, 1, []))
        page.body = "<script>є траси</script><p>Зачинено</p>"
        self.assertEqual(check([CARD_OK], lambda url, **_: page)[:2], (0, 1))

    def test_off_clears_the_card_and_keeps_the_place(self):
        off = {**CARD_OK, "off": True, "proof": {}}
        self.assertEqual(problems([off], TODAY), [])
        row = to_sql([off], TODAY).split("values\n")[1].split("\non conflict")[0]
        self.assertIn("'Зал','Одеса','Буй, 1'", row)
        self.assertEqual(row.count("null"), len(CARD))

    def test_sql_touches_neither_owner_nor_address_of_the_page(self):
        sql = to_sql([{**CARD_OK, "name": "Кафе «О'Нілл»"}], TODAY)
        self.assertIn("'Кафе «О''Нілл»'", sql)
        self.assertNotIn("owner_id", sql)
        self.assertNotIn("slug", sql)

    def test_an_alias_at_a_card_keeps_its_name(self):
        """Імпорт перезаписує `manual` псевдонімом у тій самій точці: назва має збігатись із карткою."""
        at = {(c["latitude"], c["longitude"]): c for c in load()}
        aliases = json.loads(Path(__file__).with_name("aliases.json").read_text(encoding="utf-8"))
        for alias in aliases.values():
            card = isinstance(alias, dict) and at.get((alias.get("lat"), alias.get("lon")))
            if card:
                self.assertEqual(alias.get("name"), card["name"])


if __name__ == "__main__":
    unittest.main()
