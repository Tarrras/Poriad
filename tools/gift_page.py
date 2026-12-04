"""Сторінка-подарунок організатору: акаунт-заготовка й подія «Лише за посиланням» одним запуском.

Те саме, що Тарас робив руками в кабінеті (docs/organizer-handover.md), але без пароля й коду з листа:

    python3 tools/gift_page.py gift.json --env dev
    python3 tools/gift_page.py gift.json --env prod --yes

gift.json (шляхи до картинок — локальні файли; формат описано в docs/organizer-handover.md):

    {"email": "…+нік@gmail.com", "name": "Лямпа Дегустаційна", "bio": "instagram.com/liampazal", "avatar": "/…/avatar.jpg",
     "event": {"title": "…", "description": "…", "category": "food", "city": "Одеса", "address": "…",
               "start": "2026-12-11 18:00", "hours": 3, "how": "signup", "capacity": 20, "price": 850, "prepay": true,
               "photos": ["/…/poster.jpg"]}}

Акаунт створює звичайна реєстрація GoTrue (на пошту прийде лист підтвердження — його можна не відкривати), пошту
підтверджуємо в базі, а входимо одноразовим паролем, який скрипт ставить і нікому не показує. Далі все йде тими самими
запитами, що й кабінет: профіль, `confirm_adult`, Storage, `create_event`, `update_event`. Наприкінці — вихід.
Повтор з тим самим email, назвою й початком нічого не дублює: подія з цим id уже є — скрипт лише друкує посилання.
"""

from __future__ import annotations

import argparse
import datetime as dt
import json
import pathlib
import re
import secrets
import subprocess
import sys
import tempfile
import urllib.error
import urllib.parse
import urllib.request
import uuid
import zoneinfo

if __package__ in (None, ""):
    sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent))
from tools.apply_sql import ROOT, connect, database_url

TZ = "Europe/Kyiv"
ENTRIES = {"signup", "tickets", "open"}


def supabase(env: str) -> tuple[str, str]:
    """Адреса й публічний ключ — ті самі, що в сайту (site/js/poriad.js), щоб не тримати їх двічі."""
    src = (ROOT / "site/js/poriad.js").read_text("utf-8")
    m = re.search(rf'const {env.upper()} = {{ url: "([^"]+)", key: "([^"]+)" }}', src)
    if not m:
        raise SystemExit(f"Не знайшов {env.upper()} у site/js/poriad.js")
    return m.group(1), m.group(2)


def call(method: str, url: str, key: str, token: str | None = None, body=None, ctype="application/json"):
    data = body if isinstance(body, bytes) or body is None else json.dumps(body).encode()
    headers = {"apikey": key, "content-type": ctype, **({"authorization": f"Bearer {token}"} if token else {})}
    req = urllib.request.Request(url, data=data, method=method, headers=headers)
    try:
        with urllib.request.urlopen(req, timeout=60) as res:
            raw = res.read()
    except urllib.error.HTTPError as e:
        raise SystemExit(f"{method} {url.split('?')[0]} → {e.code}: {e.read().decode('utf-8', 'replace')[:300]}")
    return json.loads(raw) if raw else None


def photon(address: str, city: str) -> tuple[float, float]:
    """Точка адреси через Photon у межах міста, як `/api/geocode` воркера (до самого воркера Cloudflare скрипт не пускає)."""
    src = (ROOT / "site/js/poriad.js").read_text("utf-8")
    m = re.search(rf'name: "{city}", lat: ([\d.]+), lng: ([\d.]+)', src)
    if not m:
        raise SystemExit(f"Міста «{city}» нема в CITIES site/js/poriad.js")
    clat, clon = float(m.group(1)), float(m.group(2))
    q = urllib.parse.urlencode({"q": f"{address}, {city}", "lat": clat, "lon": clon, "limit": 1,
                                "bbox": f"{clon - 0.45:.4f},{clat - 0.3:.4f},{clon + 0.45:.4f},{clat + 0.3:.4f}"})
    req = urllib.request.Request(f"https://photon.komoot.io/api/?{q}", headers={"user-agent": "PoriadKabinet/1.0 (+https://poriad.app; hello@poriad.app)"})
    with urllib.request.urlopen(req, timeout=30) as res:
        found = json.load(res)["features"]
    if not found:
        raise SystemExit(f"Photon не знайшов «{address}»: задайте lat/lon у файлі.")
    lon, lat = found[0]["geometry"]["coordinates"]
    p = found[0]["properties"]
    print(f"Точка: {p.get('name', '')} {p.get('street', '')} {p.get('housenumber', '')}, {p.get('city', '')} ({lat}, {lon})")
    return lat, lon


def jpeg(path: str, side: int) -> bytes:
    """JPEG не більше `side` по довшій стороні, як `jpegFile` кабінету (sips є на кожному Mac)."""
    out = pathlib.Path(tempfile.mkdtemp()) / "x.jpg"
    dims = subprocess.run(["sips", "-g", "pixelWidth", "-g", "pixelHeight", path], capture_output=True, text=True, check=True)
    longest = max(int(n) for n in re.findall(r"pixel\w+: (\d+)", dims.stdout))
    resize = ["-Z", str(side)] if longest > side else []
    subprocess.run(["sips", "-s", "format", "jpeg", "-s", "formatOptions", "86", *resize, path, "--out", str(out)],
                   capture_output=True, check=True)
    return out.read_bytes()


def main() -> None:
    p = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    p.add_argument("spec")
    p.add_argument("--env", choices=["dev", "prod"], required=True)
    p.add_argument("--yes", action="store_true", help="запис у prod без питання в терміналі")
    p.add_argument("--db-url")
    args = p.parse_args()

    gift = json.loads(pathlib.Path(args.spec).read_text("utf-8"))
    ev = gift["event"]
    how = ev.get("how", "signup")
    if how not in ENTRIES:
        raise SystemExit(f"how — одне з {sorted(ENTRIES)}")
    room = how == "signup"
    base, key = supabase(args.env)
    conn = connect(database_url(args, writing=True), "60s")
    email = gift["email"].strip().lower()

    # 1. Акаунт: реєстрація як у кабінеті, далі підтверджена пошта й одноразовий пароль у базі.
    password = secrets.token_urlsafe(32)
    row = conn.execute("select raw_app_meta_data->>'gift' from auth.users where lower(email) = %s", (email,)).fetchone()
    if row and row[0] != "true":  # чужий справжній акаунт: пароль йому не міняємо
        raise SystemExit(f"Акаунт {email} уже є і це не заготовка. Візьміть іншу пошту.")
    if not row:
        call("POST", f"{base}/auth/v1/signup", key, body={"email": email, "password": password,
                                                         "data": {"display_name": gift["name"], "adult_confirmed": True}})
    row = conn.execute("""update auth.users set email_confirmed_at = coalesce(email_confirmed_at, now()),
                          encrypted_password = extensions.crypt(%s, extensions.gen_salt('bf')),
                          raw_app_meta_data = raw_app_meta_data || '{"gift": true}'
                          where lower(email) = %s returning id""", (password, email)).fetchone()
    if not row:
        raise SystemExit("Реєстрація не створила акаунт: перевірте пошту й налаштування Auth.")
    uid = str(row[0])
    token = call("POST", f"{base}/auth/v1/token?grant_type=password", key,
                 body={"email": email, "password": password})["access_token"]

    def store(path: str, data: bytes) -> str:
        call("POST", f"{base}/storage/v1/object/event-images/{path}", key, token, data, "image/jpeg")
        return f"{base}/storage/v1/object/public/event-images/{path}"

    try:
        # 2. Профіль, який бачать гості: імʼя, аватар, «Про вас».
        profile = {"display_name": gift["name"], "bio": gift.get("bio") or None}
        had = conn.execute("select avatar_url from public.profiles where id = %s", (uid,)).fetchone()
        if gift.get("avatar") and not (had and had[0]):  # повтор запуску не вантажить аватар удруге
            profile["avatar_url"] = store(f"{uid}/avatar/{uuid.uuid4()}.jpg", jpeg(gift["avatar"], 512))
        call("PATCH", f"{base}/rest/v1/profiles?id=eq.{uid}", key, token, profile)
        call("POST", f"{base}/rest/v1/rpc/confirm_adult", key, token, {})

        # 3. Подія. id з пошти, назви й початку: повтор запуску не створить другу.
        event_id = str(uuid.uuid5(uuid.NAMESPACE_URL, f"{email}|{ev['title']}|{ev['start']}"))
        link = f"https://poriad.app/e/{event_id}"
        if conn.execute("select 1 from public.events where id = %s", (event_id,)).fetchone():
            print(f"Подія вже є: {link}")
        else:
            start = dt.datetime.strptime(ev["start"], "%Y-%m-%d %H:%M").replace(tzinfo=zoneinfo.ZoneInfo(TZ))
            end = start + dt.timedelta(hours=ev.get("hours", 2))
            lat, lon = ev.get("lat"), ev.get("lon")
            if lat is None:
                lat, lon = photon(ev["address"], ev["city"])
            params = {
                "p_id": event_id, "p_title": ev["title"].strip(), "p_description": ev["description"].strip(),
                "p_category": ev["category"], "p_city": ev["city"], "p_address": ev["address"].strip(),
                "p_latitude": lat, "p_longitude": lon, "p_starts_at": start.isoformat(), "p_ends_at": end.isoformat(),
                "p_time_zone": TZ, "p_capacity": int(ev["capacity"]) if room else None, "p_image_url": None,
                "p_min_age": int(ev.get("min_age", 18)), "p_max_age": None, "p_approval_required": room and bool(ev.get("approval")),
                "p_contact_url": None, "p_price": int(ev.get("price") or 0), "p_pay_online": None, "p_refund_policy": None,
                "p_prepay": room and bool(ev.get("prepay")), "p_link_only": True,
                "p_address_hidden": room and bool(ev.get("address_hidden")),
                **({} if room else {"p_entry": how, "p_ticket_url": ev.get("ticket") if how == "tickets" else None}),
            }
            call("POST", f"{base}/rest/v1/rpc/create_event", key, token, {**params, "p_media": None, "p_via": "web"})
            media = [{"kind": "photo", "url": store(f"{uid}/{event_id}/{uuid.uuid4()}.jpg", jpeg(photo, 2048))}
                     for photo in ev.get("photos", [])]
            call("POST", f"{base}/rest/v1/rpc/update_event", key, token, {**params, "p_media": media})
            print(f"Подія: {link}")
    finally:
        call("POST", f"{base}/auth/v1/logout", key, token)
    print(f"Заготовка: {email} · id {uid} (для hand_over_account)")


if __name__ == "__main__":
    main()
