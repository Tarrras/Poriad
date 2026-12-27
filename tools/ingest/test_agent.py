"""Перевірки агента-класифікатора. Мережі не потребують: клієнт підміняється.

Тестуються не здібності моделі, а запобіжники навколо неї. Здібності перевіряє живий прогін,
а запобіжники мають триматись і тоді, коли модель відповідає дурницями.
"""
from __future__ import annotations

import datetime as dt
import json
import pathlib
import tempfile
import unittest
from unittest.mock import patch
from zoneinfo import ZoneInfo

from . import trip
from .agent import Agent, PROVIDERS, _parse, load_env
from .normalize import CATEGORIES


KYIV = ZoneInfo("Europe/Kyiv")


class _Item:
    """Рівно ті поля, які читає агент."""

    def __init__(self, title, how="fallback", category="social", venue="", city="Львів", desc=""):
        self.title, self.category, self.category_how = title, category, how
        self.venue_name, self.city, self.description = venue, city, desc


def _agent(reply):
    return Agent(call=lambda prompt: reply, api_key="test")


class AgentGuards(unittest.TestCase):

    def test_classifies_and_marks_the_rung(self):
        items = [_Item("Вілла Айва"), _Item("Event Industry Forum 2027")]
        changed = _agent('[{"n":1,"category":"tours"},{"n":2,"category":"conference"}]').classify(items)
        self.assertEqual(changed, 2)
        self.assertEqual([i.category for i in items], ["tours", "conference"])
        # Щабель агента у звіті окремо: видно, яка частка бази тримається на судженні моделі.
        self.assertEqual([i.category_how for i in items], ["agent", "agent"])

    def test_only_fallback_is_offered(self):
        """Те, що вирішив тип або словник, моделі не показують і нею не перезаписують."""
        decided = _Item("Концерт", how="type", category="music")
        agent = _agent('[{"n":1,"category":"tours"}]')
        self.assertEqual(agent.classify([decided]), 0)
        self.assertEqual(decided.category, "music")

    def test_invented_category_is_refused(self):
        """Запобіжник 1: модель не може завести дванадцяту полицю."""
        item = _Item("CAREER EXPO 2026")
        self.assertEqual(_agent('[{"n":1,"category":"business"}]').classify([item]), 0)
        self.assertEqual(item.category, "social")
        self.assertEqual(item.category_how, "fallback")

    def test_none_is_a_valid_answer_and_is_recorded(self):
        """«Жодна» корисніша за натягнуту категорію: за нею видно, якої полиці бракує."""
        item = _Item("Зібрання клубу нумізматів")
        agent = _agent('[{"n":1,"category":"none"}]')
        self.assertEqual(agent.classify([item]), 0)
        self.assertEqual(item.category, "social")
        self.assertEqual(agent.unknown, [("Зібрання клубу нумізматів", "")])

    def test_failure_leaves_the_crawl_intact(self):
        """Невдача агента робить обхід біднішим, а не зламаним."""
        def boom(prompt):
            raise TimeoutError("no answer")
        item = _Item("Вілла Айва")
        agent = Agent(call=boom, api_key="test")
        self.assertEqual(agent.classify([item]), 0)
        self.assertEqual(item.category, "social")
        self.assertEqual(len(agent.errors), 1)

    def test_out_of_range_row_is_ignored(self):
        item = _Item("Вілла Айва")
        self.assertEqual(_agent('[{"n":9,"category":"tours"}]').classify([item]), 0)

    def test_no_key_no_call(self):
        """Без ключа агент мовчить, а не падає посеред обходу."""
        agent = Agent(provider="openai", api_key="")
        self.assertFalse(agent.ready)
        self.assertEqual(agent.classify([_Item("Вілла Айва")]), 0)

    def test_batches_are_independent(self):
        """Збій однієї пачки не забирає з собою решту."""
        items = [_Item(f"Подія {n}") for n in range(4)]
        calls = {"n": 0}

        def flaky(prompt):
            calls["n"] += 1
            if calls["n"] == 1:
                raise ConnectionError("dropped")
            return '[{"n":1,"category":"tours"},{"n":2,"category":"tours"}]'

        agent = Agent(call=flaky, api_key="test", batch=2)
        self.assertEqual(agent.classify(items), 2)
        self.assertEqual([i.category for i in items], ["social", "social", "tours", "tours"])

    def test_decisions_and_refusals_are_recorded_with_reasons(self):
        """Рішення, відмови й «жодна» лягають у списки з підставою — це вхід для полірування."""
        items = [_Item("Вілла Айва"), _Item("CAREER EXPO")]
        agent = _agent('[{"n":1,"category":"tours","why":"будівля, туристичний сайт"},'
                       ' {"n":2,"category":"business","why":"фахова подія"}]')
        agent.classify(items)
        self.assertEqual(agent.decisions, [("Вілла Айва", "tours", "будівля, туристичний сайт")])
        self.assertEqual(agent.refused, [("CAREER EXPO", "business", "фахова подія")])

    def test_agent_cannot_return_coordinates(self):
        """Запобіжник 2: правило «координати вигадувати не можна» не слабшає через модель."""
        self.assertFalse(hasattr(Agent, "geocode"))
        self.assertFalse(hasattr(Agent, "locate"))
        item = _Item("Вілла Айва")
        _agent('[{"n":1,"category":"tours","lat":49.8,"lon":24.0}]').classify([item])
        self.assertFalse(hasattr(item, "latitude"))


class PitchWriting(unittest.TestCase):
    """Опис, що чіпляє (docs/return-hooks.md): лише після речення «що це», запобіжник проби v1–v4, рядок у дампі."""

    class _E:
        def __init__(self, title, starts, blurb="Що це за подія."):
            self.title, self.starts_at, self.stage, self.text = title, starts, "published", "Текст картки."
            self.description, self.category, self.artists, self.blurb, self.pitch = "", "art", [], blurb, None
            self.source_slug, self.source_uid = "karabas", title

    def test_after_blurb_guards_and_sql(self):
        from .emit import pitches_sql
        items = [self._E("Перша", 1), self._E("Друга", 2), self._E("Третя", 3), self._E("Без речення", 0, blurb=None)]
        prompts = []
        reply = ('{"events":[{"n":1,"pitch":"Коміки виходять на бій з диванними експертами. Проти коментарів у них одна зброя: аргументи."},'
                 '{"n":2,"pitch":"Сеанс має назву «Ніч». Організатори обіцяють атмосферу."},'
                 '{"n":3,"pitch":"До них приєднуються ще двоє коміків."}]}')
        agent = Agent(call=lambda p: prompts.append(p) or reply, api_key="test")
        stats = agent.pitch(items, cache_path=pathlib.Path("/nonexistent/pitches.json"))
        self.assertEqual(len(prompts), 1)
        self.assertIn("Що це: Що це за подія.", prompts[0])
        self.assertNotIn("Без речення", prompts[0], "опис — лише після речення «що це»")
        self.assertEqual(items[0].pitch, "Коміки виходять на бій з диванними експертами. Проти коментарів у них одна зброя: аргументи.")
        self.assertEqual([i.pitch for i in items[1:]], ["", "", None])
        self.assertEqual([why for *_, why in agent.pitch_refused], ["формула", "формула"])
        self.assertEqual((stats["targets"], stats["written"], stats["empty"]), (3, 1, 2))
        sql = pitches_sql(items)
        self.assertIn("('karabas','Перша','Коміки виходять на бій з диванними експертами.", sql)
        self.assertIn("('karabas','Друга',null)", sql, "порожньо в базі, а не вигадка")
        self.assertNotIn("Без речення", sql, "непитаний опис базу не чіпає")

    def test_no_text_no_pitch(self):
        from .emit import pitches_sql
        item, prompts = self._E("Різдвяний вечір: колядки, ігри й солом’яний павук", 1, blurb=""), []
        item.text = ""
        Agent(call=lambda p: prompts.append(p) or "{}", api_key="test").pitch([item], cache_path=pathlib.Path("/nonexistent/pitches.json"))
        self.assertEqual((prompts, item.pitch), ([], ""), "з самої назви опису не пишемо")
        self.assertIn("павук',null)", pitches_sql([item]), "і старий з бази прибираємо")


class TripVerdict(unittest.TestCase):
    """«Чи варте це дороги»: які події питаємо, в якому порядку і що з відповіді доходить до бази."""

    NOW = dt.datetime(2027, 1, 4, 12, tzinfo=dt.timezone.utc)          # понеділок; суботи: 9, 16, 23, 30 січня

    class _E:
        def __init__(self, title, day, hour=18, minute=0, category="music", month=1):
            self.title, self.category, self.stage = title, category, "published"
            # У UTC, щоб перевірка ловила порівняння не за Києвом (взимку +2).
            self.starts_at = dt.datetime(2027, month, day, hour, minute, tzinfo=KYIV).astimezone(dt.timezone.utc)
            self.text, self.description, self.artists, self.trip = "Текст картки.", "", [], None
            self.city, self.venue_name = "Львів", "Органний зал"
            self.source_slug, self.source_uid = "karabas", title

    def test_trip_fits(self):
        e = self._E
        for item, want in ((e("a", 9, 11), True), (e("b", 10, 14), True), (e("c", 9, 10, 59), False),
                           (e("d", 10, 14, 1), False), (e("e", 30), True), (e("f", 6, month=2), False),
                           (e("g", 8), False), (e("h", 9, category="kids"), False),
                           (e("i", 9, category="cinema"), False), (e("Стендап (18+)", 9), False)):
            self.assertEqual(trip.fits(item, self.NOW), want, f"{item.title} {item.starts_at}")
        sunday = dt.datetime(2027, 1, 10, 9, tzinfo=KYIV)                 # з неділі лік від 16-го
        self.assertFalse(trip.fits(e("j", 10, 12), sunday))
        self.assertTrue(trip.fits(e("k", 6, month=2), sunday))

    def test_trip_answers(self):
        items = [self._E(str(n), 9) for n in range(6)]
        replies = ["2|Орган у костелі XV століття", "1|щось", "0", "2|" + "а" * 161, "так"]
        reply = json.dumps({"events": [{"n": n, "trip": v} for n, v in enumerate(replies, 1)]}, ensure_ascii=False)
        prompts = []
        with tempfile.TemporaryDirectory() as tmp:
            cache = pathlib.Path(tmp) / "trip.json"
            agent = Agent(call=lambda p: prompts.append(p) or reply, api_key="test")
            stats = agent.trip(items, self.NOW, cache_path=cache)
            self.assertEqual([i.trip for i in items],
                             [(2, "Орган у костелі XV століття"), (1, ""), (0, ""), (2, ""), None, None])
            self.assertEqual((stats["asked"], stats["twos"]), (1, 2))
            self.assertIn("Місто: Львів", prompts[0])
            # Незрозумілу відповідь не кешуємо: наступний прогін спитає знову.
            again = agent.trip(items, self.NOW, cache_path=cache)
            self.assertEqual((again["cached"], len(prompts)), (4, 2))
            self.assertNotIn("Назва: «0»", prompts[1])
            items[0].title = "Інша програма"                            # змінилась подія, отже й оцінка
            self.assertEqual(agent.trip(items, self.NOW, cache_path=cache)["cached"], 5)

    def test_trip_why_is_checked(self):
        """Текст картки чужий: у `trip_why` не проходять посилання, телефон, NUL і те, що відкинули б в описах."""
        good = ["Органна програма 1720 року з Токатою BWV 565", "Фестиваль сезону 2026-2027, дата 09.01.2027"]
        bad = ["Квитки на http://evil.example", "Деталі на evil.example", "Дзвоніть +380000000000",
               "Бронь за номером 067 123 45 67", "Пишіть @organizer", "Орган\x00у костелі", "Такого ви ще не чули!"]
        items = [self._E(str(n), 9) for n in range(len(good) + len(bad))]
        reply = json.dumps({"events": [{"n": n, "trip": f"2|{why}"} for n, why in enumerate(good + bad, 1)]})
        agent = Agent(call=lambda p: reply, api_key="test")
        agent.trip(items, self.NOW, cache_path=pathlib.Path("/nonexistent/trip.json"))
        self.assertEqual([i.trip for i in items], [(2, why) for why in good] + [(2, "")] * len(bad))
        self.assertEqual(len(agent.trip_refused), len(bad))

    def test_trip_why_needs_description(self):
        item, prompts = self._E("Орган", 9), []
        item.text = ""
        reply = '{"events":[{"n":1,"trip":"2|Орган у костелі"}]}'
        Agent(call=lambda p: prompts.append(p) or reply, api_key="test").trip(
            [item], self.NOW, cache_path=pathlib.Path("/nonexistent/trip.json"))
        self.assertEqual((len(prompts), item.trip), (1, (2, "")), "оцінку питаємо, речення без опису не беремо")

    def test_trip_far_weekend_not_starved(self):
        items = [self._E(f"ближня {n}", 9, 12, n) for n in range(10)] + [self._E(f"дальня {n}", 30, 12, n) for n in range(10)]
        prompts = []
        with patch("tools.ingest.agent.TRIP_NEW", 4):
            stats = Agent(call=lambda p: prompts.append(p) or "{}", api_key="test").trip(
                items, self.NOW, cache_path=pathlib.Path("/nonexistent/trip.json"))
        self.assertEqual((prompts[0].count("Назва: «ближня"), prompts[0].count("Назва: «дальня")), (2, 2))
        self.assertEqual(stats["left"], 16)

    def test_trips_sql_skips_unanswered(self):
        from .emit import trips_sql
        items = [self._E("Нуль", 9), self._E("Двійка", 9), self._E("Мовчить", 9)]
        items[0].trip, items[1].trip = (0, ""), (2, "Орган")
        sql = trips_sql(items)
        self.assertIn("('karabas','Нуль',0,null)", sql)
        self.assertIn("('karabas','Двійка',2,'Орган')", sql)
        self.assertNotIn("Мовчить", sql)
        self.assertIn("e.origin = 'import'", sql)
        self.assertEqual(trips_sql([items[2]]), "")


class BlurbWriting(unittest.TestCase):
    """Речення «що це»: кеш за вмістом, порожньо замість вигадки, запобіжник поверх підказки."""

    class _E:
        def __init__(self, title, starts, stage="published", text="Текст картки."):
            self.title, self.starts_at, self.stage, self.text = title, starts, stage, text
            self.description, self.category, self.artists, self.blurb = "", "art", [], None

    def test_cache_guards_and_nearest_first(self):
        import tempfile
        from . import agent as agent_module
        items = [self._E("Пізня", 3), self._E("Хор «Гомін»", 1), self._E("Порожня", 2),
                 self._E("Хор «Гомін»", 4), self._E("Чернетка", 0, stage="review")]
        prompts = []
        reply = ('{"events":[{"n":1,"blurb":"Хор «Гомін» співає колядки."},{"n":2,"blurb":""},'
                 '{"n":3,"blurb":"Комедія про сусідів — без гальм."}]}')
        with tempfile.TemporaryDirectory() as tmp:
            cache = pathlib.Path(tmp) / "blurbs.json"
            agent = Agent(call=lambda p: prompts.append(p) or reply, api_key="test")
            stats = agent.describe(items, cache_path=cache)
            # Однаковий вміст — один рядок у запиті; найближча подія першою; черга перегляду не питається.
            self.assertEqual(len(prompts), 1)
            self.assertLess(prompts[0].index("Хор"), prompts[0].index("Порожня"))
            self.assertNotIn("Чернетка", prompts[0])
            # Повтор назви й тире відкинуто, порожня відповідь — "", непитана — None.
            self.assertEqual([i.blurb for i in items], ["", "", "", "", None])
            self.assertEqual([why for *_, why in agent.blurb_refused], ["повтор назви", "повтор назви", "тире чи знак"])
            self.assertEqual((stats["targets"], stats["asked"], stats["written"]), (4, 1, 0))

            items[0].blurb = None
            again = Agent(call=lambda p: self.fail("кеш мав відповісти"), api_key="test")
            self.assertEqual(again.describe(items[:1], cache_path=cache)["cached"], 1)

            old_cap, agent_module.BLURB_NEW = agent_module.BLURB_NEW, 0
            try:
                fresh = self._E("Нова", 5)
                stats = Agent(call=lambda p: self.fail("понад ліміт"), api_key="test").describe([fresh], cache_path=cache)
                self.assertEqual((stats["left"], fresh.blurb), (1, None))
            finally:
                agent_module.BLURB_NEW = old_cap

    def test_sentence_passes_and_reaches_sql(self):
        from .emit import blurbs_sql
        item = self._E("Енеїда", 1)
        item.source_slug, item.source_uid = "karabas", "42"
        Agent(call=lambda p: '{"events":[{"n":1,"blurb":" Травестія Котляревського, де троянці ходять у шароварах. "}]}',
              api_key="test").describe([item], cache_path=pathlib.Path("/nonexistent/blurbs.json"))
        self.assertEqual(item.blurb, "Травестія Котляревського, де троянці ходять у шароварах.")
        sql = blurbs_sql([item])
        self.assertIn("('karabas','42','Травестія Котляревського, де троянці ходять у шароварах.')", sql)
        self.assertIn("e.blurb is distinct from v.blurb", sql)
        self.assertEqual(Agent(api_key="test")._blurb_ok("Перенесений з вересня концерт, квитки дійсні.", item), "")
        item.blurb = ""
        self.assertIn("('karabas','42',null)", blurbs_sql([item]), "порожньо в базі, а не вигадка")
        item.blurb = None
        self.assertEqual(blurbs_sql([item]), "", "без агента базу не чіпаємо")


class PairJudging(unittest.TestCase):
    """Другий обовʼязок агента: пари, яких правило за словами не бере."""

    class _E:
        def __init__(self, title, slug):
            self.title, self.source_slug = title, slug
            self.venue_name, self.city = "Момент", "Львів"

    def _pair(self):
        return (self._E("Львів Стартап Сніданок", "dou"),
                self._E("Lviv Startup Breakfast", "yoy"))

    def test_translation_pair_is_merged(self):
        agent = _agent('[{"n":1,"same":true,"why":"переклад тієї самої назви"}]')
        self.assertEqual(agent.judge_pairs([self._pair()]), [True])
        self.assertEqual(agent.merges[0][2], True)

    def test_different_events_stay_apart(self):
        agent = _agent('[{"n":1,"same":false,"why":"різні вистави в сусідніх залах"}]')
        self.assertEqual(agent.judge_pairs([self._pair()]), [False])

    def test_string_false_is_not_a_merge(self):
        """`bool("false")` — True; злиття лише за справжнім JSON `true`."""
        agent = _agent('[{"n":1,"same":"false"}]')
        self.assertEqual(agent.judge_pairs([self._pair()]), [False])

    def test_failure_means_no_merge(self):
        """Невдача мережі має лишити сьогоднішню поведінку, а не злити навмання."""
        def boom(_):
            raise TimeoutError("no answer")
        agent = Agent(call=boom, api_key="t")
        self.assertEqual(agent.judge_pairs([self._pair()]), [False])
        self.assertEqual(len(agent.errors), 1)

    def test_missing_answer_means_no_merge(self):
        """Мовчання про пару — теж «не зливати»: замовчування не є згодою."""
        self.assertEqual(_agent("[]").judge_pairs([self._pair()]), [False])

    def test_length_always_matches(self):
        agent = _agent('[{"n":1,"same":true}]')
        self.assertEqual(len(agent.judge_pairs([self._pair()] * 3)), 3)

    def test_no_key_no_merge(self):
        self.assertEqual(Agent(provider="openai", api_key="").judge_pairs([self._pair()]), [False])

    def test_prompt_warns_about_the_expensive_mistake(self):
        """Асиметрія має бути в підказці: хибне злиття ховає подію назавжди."""
        from .agent import _PAIR_RULES
        self.assertIn("false", _PAIR_RULES)
        self.assertIn("гірше", _PAIR_RULES)


class Providers(unittest.TestCase):
    """Постачальник — параметр. Запобіжники спільні, різні лише адреса, заголовки й поле тексту."""

    def test_claude_subscription_is_the_default_and_needs_no_key(self):
        agent = Agent(call=lambda prompt: "")
        self.assertEqual(agent.provider.name, "claude")
        self.assertTrue(agent.provider.keyless)
        self.assertIn("api.openai.com", Agent(provider="openai", api_key="k").provider.endpoint)

    def test_each_provider_reads_its_own_key(self):
        for name, provider in PROVIDERS.items():
            if provider.keyless:
                continue
            with self.subTest(name):
                self.assertTrue(provider.env_key.endswith("_API_KEY"))
                self.assertTrue(provider.headers("secret"))
                self.assertIn("secret", json.dumps(provider.headers("secret")))

    def test_openai_body_and_answer(self):
        p = PROVIDERS["openai"]
        self.assertEqual(p.body("m", "hi")["messages"][0]["content"], "hi")
        answer = {"choices": [{"message": {"content": '[{"n":1,"category":"tours"}]'}}]}
        self.assertEqual(_parse(p.text(answer)), {1: ("tours", "")})

    def test_anthropic_body_and_answer(self):
        p = PROVIDERS["anthropic"]
        self.assertEqual(p.body("m", "hi")["messages"][0]["content"], "hi")
        answer = {"content": [{"type": "text", "text": '[{"n":1,"category":"tours"}]'}]}
        self.assertEqual(_parse(p.text(answer)), {1: ("tours", "")})

    def test_empty_answer_does_not_explode(self):
        """Порожня відповідь — це нуль класифікацій, а не виняток посеред обходу."""
        for name, provider in PROVIDERS.items():
            if provider.keyless:
                continue
            with self.subTest(name):
                self.assertEqual(_parse(provider.text({})), {})

    def test_unknown_provider_is_refused_loudly(self):
        with self.assertRaises(ValueError):
            Agent(provider="gemini", api_key="k")

    def test_model_comes_from_the_environment(self):
        """Зміна моделі не має бути зміною коду: переліки оновлюються частіше за цей файл."""
        import os
        os.environ["OPENAI_MODEL"] = "gpt-test"
        try:
            self.assertEqual(Agent(provider="openai", api_key="k").model, "gpt-test")
        finally:
            del os.environ["OPENAI_MODEL"]
        self.assertEqual(Agent(provider="openai", api_key="k", model="explicit").model, "explicit")


class EnvFile(unittest.TestCase):
    """Читання `.env`. Ключ у файлі — зручність; правила навколо нього важливіші за неї."""

    def setUp(self):
        import os, tempfile
        self.dir = tempfile.TemporaryDirectory()
        self.path = pathlib.Path(self.dir.name) / ".env"
        self.saved = {k: os.environ.get(k) for k in ("OPENAI_T_KEY", "OPENAI_T_MODEL", "SUPABASE_DB_URL")}
        for k in self.saved:
            os.environ.pop(k, None)

    def tearDown(self):
        import os
        for k, v in self.saved.items():
            os.environ.pop(k, None)
            if v is not None:
                os.environ[k] = v
        self.dir.cleanup()

    def test_reads_pairs_and_skips_noise(self):
        import os
        self.path.write_text("# коментар\n\nOPENAI_T_KEY=sk-123\nбез-рівності\n", "utf-8")
        self.assertEqual(load_env(self.path), 1)
        self.assertEqual(os.environ["OPENAI_T_KEY"], "sk-123")

    def test_export_prefix_and_quotes_are_stripped(self):
        import os
        self.path.write_text('export OPENAI_T_KEY="sk-456"\n', "utf-8")
        load_env(self.path)
        self.assertEqual(os.environ["OPENAI_T_KEY"], "sk-456")

    def test_environment_beats_the_file(self):
        """Забутий старий ключ у файлі не має перебивати щойно заданий свідомо."""
        import os
        os.environ["OPENAI_T_KEY"] = "exported"
        self.path.write_text("OPENAI_T_KEY=from-file\n", "utf-8")
        self.assertEqual(load_env(self.path), 0)
        self.assertEqual(os.environ["OPENAI_T_KEY"], "exported")

    def test_missing_file_is_not_an_error(self):
        """Файла немає на свіжому клоні, і робота без агента від нього не залежить."""
        self.assertEqual(load_env(pathlib.Path(self.dir.name) / "немає"), 0)

    def test_only_model_keys_are_loaded(self):
        """Доступ до бази конвеєру не потрібен: `SUPABASE_DB_URL` з файлу в середовище не йде."""
        import os
        self.path.write_text("SUPABASE_DB_URL=postgres://x\nANTHROPIC_T=1\n", "utf-8")
        os.environ.pop("ANTHROPIC_T", None)
        self.assertEqual(load_env(self.path), 1)
        self.assertNotIn("SUPABASE_DB_URL", os.environ)
        os.environ.pop("ANTHROPIC_T", None)

    def test_empty_value_is_not_set(self):
        """Порожній рядок у зразку не має вдавати заданий ключ."""
        import os
        self.path.write_text("OPENAI_T_KEY=\n", "utf-8")
        self.assertEqual(load_env(self.path), 0)
        self.assertNotIn("OPENAI_T_KEY", os.environ)


class ReplyParsing(unittest.TestCase):

    def test_fenced_json_is_accepted(self):
        text = 'Ось результат:\n```json\n[{"n": 1, "category": "tours"}]\n```'
        self.assertEqual(_parse(text), {1: ("tours", "")})

    def test_reason_is_kept_for_the_human(self):
        """Підстава потрібна не базі, а людині: за нею видно, НА ЧОМУ модель помилилась."""
        self.assertEqual(_parse('[{"n":1,"category":"tours","why":"назва будівлі"}]'),
                         {1: ("tours", "назва будівлі")})

    def test_prose_without_json_yields_nothing(self):
        self.assertEqual(_parse("Вибач, не можу допомогти."), {})

    def test_broken_json_yields_nothing(self):
        self.assertEqual(_parse('[{"n": 1, "category":]'), {})

    def test_rules_name_every_category(self):
        """Перелік у підказці має збігатися з переліком у коді, інакше модель не знатиме нової."""
        from .agent import _RULES
        for category in CATEGORIES:
            self.assertIn(category, _RULES, f"категорії {category} немає в підказці агента")


if __name__ == "__main__":
    unittest.main()
