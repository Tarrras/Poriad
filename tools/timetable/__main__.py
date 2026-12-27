"""python3 -m tools.timetable --env dev|prod [--from МІСТО] [--force] [--report FILE] — див. README.md."""
from __future__ import annotations

import argparse
import datetime as dt
import json
import pathlib
import sys
import time

from tools import apply_sql
from tools.timetable import crawl


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(prog="python3 -m tools.timetable", description="Розклад УЗ → база")
    ap.add_argument("--env", choices=sorted(apply_sql.ENVS), required=True, help="у яку базу писати")
    ap.add_argument("--yes", action="store_true", help="не питати ref перед записом у prod (для CI)")
    ap.add_argument("--from", dest="origin", metavar="МІСТО", help="лише напрямки з цього міста")
    ap.add_argument("--to", dest="destination", metavar="МІСТО", help="лише напрямки в це місто")
    ap.add_argument("--force", action="store_true",
                    help="замінити, навіть якщо рейсів різко менше, і не пропускати порожні напрямки")
    ap.add_argument("--report", type=pathlib.Path, metavar="FILE", help="звіт обходу в JSON")
    args = ap.parse_args(argv)
    sys.stdout.reconfigure(line_buffering=True)

    fares = crawl.fares()
    url = apply_sql.database_url(argparse.Namespace(env=args.env, yes=args.yes, db_url=None), writing=True)
    with apply_sql.connect(url, "2min") as conn:
        cities = dict(conn.execute("select city, stations from private.trip_cities order by city").fetchall())
        for city in (args.origin, args.destination):
            if city and city not in cities:
                raise SystemExit(f"Нема такого міста: {city}. Є: {', '.join(cities)}")
        routes = {(a, b): (at, runs) for a, b, at, runs in conn.execute(
            "select from_city, to_city, loaded_at, runs from private.train_routes").fetchall()}
        print(f"Цін: {conn.execute('select private.load_fares(%s::jsonb)', (fares,)).fetchone()[0]}")
        now = dt.datetime.now(dt.timezone.utc)

        def load(a: str, b: str, runs: list[dict], skipped: int) -> str:
            return conn.execute("select private.load_route(%s, %s, %s::jsonb, %s, %s, %s)",
                                (a, b, json.dumps(runs), now, args.force, skipped)).fetchone()[0]

        started = time.monotonic()
        report = crawl.crawl(cities, routes, now, load, origin=args.origin, destination=args.destination,
                             force=args.force)
    report["minutes"] = round((time.monotonic() - started) / 60, 1)
    if args.report:
        args.report.write_text(json.dumps(report, ensure_ascii=False, indent=1), encoding="utf-8")
    print(f"Запитів напрямків {report['directions']}, пар {report['pairs']}, рейсів {report['runs']}, "
          f"без рейсів {len(report['zero_run'])}, пропущено порожніх {len(report['skipped_empty'])}, "
          f"пропущено рядків {len(report['skipped_rows'])}, {report['minutes']} хв")
    for key, title in (("unknown", "Незрозумілі дні курсування"), ("kept", "Лишились старі рейси"),
                       ("failed", "Не прочитались")):
        if report[key]:
            print(f"{title}: {'; '.join(report[key])}")
    return crawl.exit_code(report)


if __name__ == "__main__":
    sys.exit(main())
