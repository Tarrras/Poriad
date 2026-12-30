import contextlib
import io
import tempfile
import unittest
from pathlib import Path
from unittest import mock

from tools import apply_sql


class JournalTest(unittest.TestCase):
    def test_dev_does_not_close_prod(self):
        with tempfile.TemporaryDirectory() as folder, \
                mock.patch.object(apply_sql, "run_sql", return_value=0.0) as run_sql, \
                mock.patch.object(apply_sql, "_event_count", return_value=None), \
                contextlib.redirect_stdout(io.StringIO()):
            file = Path(folder) / "cards.sql"
            file.write_text("select 1;", encoding="utf-8")
            calls = []
            for target in ("dev", "prod", "dev", "prod"):
                apply_sql.apply_dump_files(None, [file], target=target)
                calls.append(run_sql.call_count)
        self.assertEqual(calls, [1, 2, 2, 2])


if __name__ == "__main__":
    unittest.main()
