#!/usr/bin/env python3
"""Lottie застосунків у живому «Корінці» (docs/design-live.md): сплеш, лоадер, нема зв'язку й «публікується».

Усе зібрано з двох знаків продукту: квитка з корінцем фарби жанру за перфорацією (як на екранах) і шпильки з
іконки застосунку (чорнило або папір і помаранчева крапка «ви тут»). Кольори запечені, тож кожна анімація має світлий і
темний варіант: Android бере їх із raw / raw-night під одним іменем, iOS — з Data Set `<Name>Light` / `<Name>Dark`.
Корінець «публікується» — окремий шар `Stub`: застосунок фарбує його в жанр події (keypath `**.Stub.**.Color`).

    python3 tools/generate_lottie.py              # у застосунки
    python3 tools/generate_lottie.py --out DIR    # плоско в DIR: <name>_<light|dark>.json (превʼю)
"""

from __future__ import annotations

import json
import sys
from pathlib import Path

from generate_icons import ICONS

ROOT = Path(__file__).resolve().parent.parent
FPS = 60
ORANGE = "#D9603A"  # крапка шпильки, як на іконці
PAPER, PAPER_INK, RULE = "#FFF8EE", "#140F1F", "#E6DDCB"
# Фарба жанру й друк на ній — DesignSystem.swift `paints` / Tokens.kt; однакові вдень і вночі.
PAINT = {"art": ("#E5487E", PAPER_INK), "music": ("#7656E0", PAPER), "comedy": ("#F2C23A", PAPER_INK),
         "games": ("#3A60D6", PAPER), "sport": ("#2BAA8E", PAPER_INK), "other": ("#B8AE9C", PAPER_INK)}
# Полотно `canvas`; шпилька — `ink`; уночі папір і так відділений від полотна, вдень — тінню й волосиною.
THEMES = {
    "light": {"canvas": "#F3EEE4", "pin": "#1B1712", "slot": "#1B1712", "shade": 16, "edge": "#E2D8C6"},
    "dark": {"canvas": "#14110D", "pin": "#F6F0E4", "slot": "#2C2721", "shade": 0, "edge": None},
}

EASE_IN = ({"x": 0.55, "y": 0}, {"x": 0.9, "y": 0.6})
EASE_OUT = ({"x": 0.2, "y": 0.8}, {"x": 0.3, "y": 1})
SMOOTH = ({"x": 0.4, "y": 0}, {"x": 0.2, "y": 1})
LINEAR = ({"x": 0, "y": 0}, {"x": 1, "y": 1})
HOLD = None  # ключ без кривої: значення стоїть до наступного


# ---------- примітиви формату ----------

def rgba(hex_: str) -> list[float]:
    return [int(hex_[i:i + 2], 16) / 255 for i in (1, 3, 5)] + [1]


def static(v):
    return {"a": 0, "k": v}


def anim(*keys):
    """keys: (кадр, значення[, крива до наступного ключа]); крива HOLD — стрибок."""
    frames = []
    for n, key in enumerate(keys):
        k = {"t": key[0], "s": key[1] if isinstance(key[1], list) else [key[1]]}
        if n < len(keys) - 1:
            curve = key[2] if len(key) > 2 else SMOOTH
            k |= {"h": 1} if curve is HOLD else {"o": curve[0], "i": curve[1]}
        frames.append(k)
    return {"a": 1, "k": frames}


def transform(p=(0, 0), a=(0, 0), s=None, o=None, r=None):
    return {"o": o or static(100), "r": r or static(0), "p": static(list(p)) if isinstance(p, tuple) else p,
            "a": static(list(a)), "s": s or static([100, 100])}


def group(*items, at=(0, 0), anchor=(0, 0), scale=100, opacity=100):
    tr = transform(p=at, a=anchor, s=static([scale, scale]), o=static(opacity))
    return {"ty": "gr", "it": [*items, {"ty": "tr", **tr, "sk": static(0), "sa": static(0)}]}


def fill(hex_, opacity=100):
    return {"ty": "fl", "c": static(rgba(hex_)), "o": static(opacity), "r": 1}


def stroke(hex_, width):
    return {"ty": "st", "c": static(rgba(hex_)), "o": static(100), "w": static(width), "lc": 2, "lj": 2, "ml": 4}


def ellipse(size, p=(0, 0)):
    return {"ty": "el", "d": 1, "p": static(list(p)), "s": size if isinstance(size, dict) else static(list(size))}


def rect(x0, y0, x1, y1, radius=0):
    return {"ty": "rc", "d": 1, "p": static([(x0 + x1) / 2, (y0 + y1) / 2]), "s": static([x1 - x0, y1 - y0]),
            "r": static(radius)}


def line(x0, x1, y, width, hex_):
    """Рядок друку — капсула."""
    return group({"ty": "sh", "ks": static({"c": False, "v": [[x0, y], [x1, y]], "i": [[0, 0]] * 2, "o": [[0, 0]] * 2})},
                 stroke(hex_, width))


def path(points, closed=False):
    return {"ty": "sh", "ks": static({"c": closed, "v": [list(p) for p in points],
                                      "i": [[0, 0]] * len(points), "o": [[0, 0]] * len(points)})}


def bezier(commands):
    """Підшлях генератора іконок (M/L/C/Z в абсолютних координатах) → фігура Lottie з відносними дотичними."""
    v, i, o, closed = [], [], [], False
    for op, args in commands:
        if op in ("M", "L"):
            v.append(list(args)); i.append([0, 0]); o.append([0, 0])
        elif op == "C":
            x1, y1, x2, y2, x, y = args
            o[-1] = [x1 - v[-1][0], y1 - v[-1][1]]
            v.append([x, y]); i.append([x2 - x, y2 - y]); o.append([0, 0])
        else:
            closed = True
    if closed and len(v) > 1 and v[-1] == v[0]:  # остання точка збігається з першою: зливаємо
        i[0] = i.pop(); v.pop(); o.pop()
    return {"ty": "sh", "ks": static({"c": closed, "v": v, "i": i, "o": o})}


def glyph(name, hex_, **placement):
    """Іконка з tools/generate_icons.py (сітка 24): штрихи лінією, решта заливкою."""
    strokes, fills, _, _ = ICONS[name]
    items = []
    if strokes:
        items.append(group(*map(bezier, strokes), stroke(hex_, 2.2)))
    if fills:
        items.append(group(*map(bezier, fills), fill(hex_)))
    return group(*items, anchor=(12, 12), **placement)


def layer(name, shapes, ks, ip=0, **extra):
    return {"ddd": 0, "ty": 4, "nm": name, "sr": 1, "ks": ks, "ao": 0, "shapes": shapes, "ip": ip, "st": 0,
            "bm": 0, **extra}


def compose(name, w, h, end, layers):
    """Шари — згори донизу: перший малюється поверх усіх."""
    for n, lr in enumerate(layers, 1):
        lr.setdefault("ind", n)
        lr.setdefault("op", end)
    return {"v": "5.7.4", "fr": FPS, "ip": 0, "op": end, "w": w, "h": h, "nm": name, "ddd": 0, "assets": [],
            "layers": layers}


# ---------- знаки ----------

# Шпилька з ic_launcher_foreground.xml відносно вістря: голова — коло r 21.5 з центром на 40 вище. Висота 61.5.
K = 21.5 * 0.5523
BRAND_PIN = {"ty": "sh", "ks": static({"c": True,
                                       "v": [[0, 0], [-21.5, -40], [0, -61.5], [21.5, -40]],
                                       "i": [[0, 0], [0, 13], [-K, 0], [0, -K]],
                                       "o": [[0, 0], [0, -K], [K, 0], [0, 13]]})}


def ticket_part(x0, x1, y0, y1, radius, cut, left):
    """Половина квитка до лінії відриву: заокруглені кути з одного боку, півкруглі вирізи [cut] — з другого."""
    k, c = radius * 0.5523, cut * 0.5523
    tear, edge = (x1, x0) if left else (x0, x1)
    s = -1 if left else 1  # куди від лінії відриву лежить ця половина
    return bezier([
        ("M", (tear, y0 + cut)),
        ("C", (tear + s * c, y0 + cut, tear + s * cut, y0 + c, tear + s * cut, y0)),
        ("L", (edge - s * radius, y0)),
        ("C", (edge - s * (radius - k), y0, edge, y0 + radius - k, edge, y0 + radius)),
        ("L", (edge, y1 - radius)),
        ("C", (edge, y1 - radius + k, edge - s * (radius - k), y1, edge - s * radius, y1)),
        ("L", (tear + s * cut, y1)),
        ("C", (tear + s * cut, y1 - c, tear + s * c, y1 - cut, tear, y1 - cut)),
        ("Z", ()),
    ])


def swapped(shape):
    """Та сама фігура, віддзеркалена по діагоналі: горизонтальна половина квитка стає вертикальною."""
    k = shape["ks"]["k"]
    for key in ("v", "i", "o"):
        k[key] = [[y, x] for x, y in k[key]]
    return shape


def perforation(a0, a1, at, vertical, hex_=PAPER):
    """Крапки 3 на кроці 6 уздовж лінії відриву, як `border: 3px dotted` на сайті."""
    n = int((a1 - a0) // 6)
    start = (a0 + a1) / 2 - (n - 1) * 3
    return [group(ellipse((3, 3), (at, start + i * 6) if vertical else (start + i * 6, at)), fill(hex_)) for i in range(n)]


def shade(t, *parts):
    """Плаский відкидний слід удень — ті самі половини квитка на 5 нижче, щоб вирізи лишались вирізами (Lottie не
    розмиває тіні однаково на всіх платформах); уночі нема."""
    return [group(*parts, fill(PAPER_INK, t["shade"]))] if t["shade"] else []


def edge(t):
    return [stroke(t["edge"], 1)] if t["edge"] else []


def vticket(t, genre, w, h, stub, radius=13, cut=7):
    """Вертикальний квиток з центром у (0, 0): корінець фарбою жанру з гліфом угорі, під перфорацією — папір із
    назвою й двома рядками, як квитки віяла у вітанні онбордингу."""
    paint, ink = PAINT[genre]
    x0, x1, y0, y1 = -w / 2, w / 2, -h / 2, h / 2
    tear = y0 + stub
    bx, bh, k = x0 + w * 0.16, h - stub, w / 104
    rows = [line(bx, bx + w * 0.56, tear + bh * 0.27, 9 * k, PAPER_INK), line(bx, bx + w * 0.46, tear + bh * 0.45, 5 * k, RULE),
            line(bx, bx + w * 0.3, tear + bh * 0.57, 5 * k, RULE)]
    return [
        *perforation(x0 + cut + 3, x1 - cut - 3, tear - 1.5, vertical=False),
        glyph(genre, ink, at=(0, y0 + stub / 2), scale=round(stub * 2.1)),
        group(swapped(ticket_part(y0, tear, x0, x1, radius, cut, left=True)), fill(paint)),
        *rows,
        group(swapped(ticket_part(tear, y1, x0, x1, radius, cut, left=False)), *edge(t), fill(PAPER)),
        *shade(t, swapped(ticket_part(y0 + 5, tear + 5, x0, x1, radius, cut, left=True)),
               swapped(ticket_part(tear + 5, y1 + 5, x0, x1, radius, cut, left=False))),
    ]


# ---------- сплеш: квитки міста розкриваються віялом за шпилькою ----------

def splash(t):
    """Два маркери. «intro» — 1,5 с один раз: шпилька з іконки виростає з вістря, з-за неї віялом розкриваються
    п'ять квитків жанрів, як у вітанні онбордингу (спершу середній, далі крайні, з пружиною), і наостанок
    спалахує крапка «ви тут». «idle» — безшовна петля 1,2 с, поки застосунок довантажує головну: віяло ледь
    дихає, крапка блимає. Назву застосунок малює під анімацією своїм шрифтом."""
    intro, idle = 90, 72
    end, w, h = intro + idle, 104, 160
    breath = intro + idle // 2
    pivot = (200, 342)  # вісь віяла нижче квитків, як transform-origin 50% 150% у вітанні
    fan = [("music", -34), ("art", -17), ("games", 0), ("sport", 17), ("comedy", 34)]
    tickets = []
    for n, (genre, angle) in enumerate(fan):
        go = 10 + abs(n - 2) * 4
        tickets.append(layer(f"Ticket {genre}", [group(*vticket(t, genre, w, h, 54))], transform(
            a=(0, h),
            p=anim((go, [pivot[0], pivot[1] + 40], EASE_OUT), (go + 22, list(pivot))),
            r=anim((go, 0, EASE_OUT), (go + 22, angle * 1.12), (go + 38, angle, HOLD), (intro, angle),
                   (breath, angle * 1.05), (end, angle)),
            s=anim((go, [88, 88], EASE_OUT), (go + 22, [100, 100])),
            o=anim((go, 0), (go + 5, 100)))))
    tip, scale = (200, 354), 205
    pin = layer("Pin", [group(BRAND_PIN, fill(t["pin"]), stroke(t["canvas"], 9))], transform(
        p=tip, s=anim((0, [55, 55], EASE_OUT), (16, [scale * 1.06] * 2), (27, [scale] * 2)), o=anim((0, 0), (6, 100))))
    dot = layer("Dot", [group(ellipse((17, 17)), fill(ORANGE))], transform(
        p=(0, -42.5), s=anim((50, [0, 0], EASE_OUT), (62, [118, 118]), (74, [100, 100], HOLD), (intro, [100, 100]),
                             (intro + 12, [114, 114]), (intro + 24, [100, 100]))), parent=2)
    return compose("Poriad splash", 400, 400, end, [dot, pin, *reversed(tickets)]) | {
        "markers": [{"tm": 0, "cm": "intro", "dr": intro}, {"tm": intro, "cm": "idle", "dr": idle}]}


# ---------- лоадер: квитки перебираються ----------

def loader(t):
    """Безшовна петля 1,6 с: квиток перевертається ребром, і з кожним обертом у руці інший жанр — перебираємо
    афішу. Полотно 120, квиток 54×82."""
    genres, step = ["art", "comedy", "games", "sport"], 24
    end, flip = len(genres) * step, 7
    layers = []
    for n, genre in enumerate(genres):
        start = n * step
        layers.append(layer(f"Ticket {genre}", [group(*vticket(t, genre, 54, 82, 28, radius=8, cut=4.5))], transform(
            p=anim((start, [60, 62], EASE_OUT), (start + flip, [60, 60]), (start + step - flip, [60, 60], EASE_IN),
                   (start + step, [60, 62])),
            s=anim((start, [0, 100], EASE_OUT), (start + flip, [100, 100], HOLD), (start + step - flip, [100, 100], EASE_IN),
                   (start + step, [0, 100]))),
            ip=start, op=start + step))
    return compose("Poriad loader", 120, 120, end, layers)


# ---------- нема зв'язку: корінець обірвався ----------

def offline(t):
    """Раз, 1,5 с, далі стоп-кадр: квиток цілий — і корінець відривається, повисає на верхньому кутку й
    відгойдується. Квиток 188×76 зі стубом 56 «інше» з гліфом wifiOff; полотно 240×140."""
    end = 90
    x0, tear, x1, y0, y1, r, cut = 26, 158, 214, 32, 108, 13, 7
    paint, ink = PAINT["other"]
    body = layer("Body", [
        line(x0 + 18, x0 + 100, 56, 9, PAPER_INK), line(x0 + 18, x0 + 82, 74, 5, RULE), line(x0 + 18, x0 + 58, 86, 5, RULE),
        group(ticket_part(x0, tear, y0, y1, r, cut, left=True), *edge(t), fill(PAPER)),
        *shade(t, ticket_part(x0, tear, y0 + 5, y1 + 5, r, cut, left=True)),
    ], transform())
    hinge = [tear + cut, y0]
    stub = layer("Stub", [
        *perforation(y0 + cut + 3, y1 - cut - 3, tear + 1.5, vertical=True),
        glyph("wifiOff", ink, at=((tear + x1) / 2, (y0 + y1) / 2), scale=100),
        group(ticket_part(tear, x1, y0, y1, r, cut, left=False), fill(paint)),
        *shade(t, ticket_part(tear, x1, y0 + 5, y1 + 5, r, cut, left=False)),
    ], transform(a=hinge, p=anim((0, hinge), (14, hinge, EASE_IN), (24, [hinge[0] + 2, hinge[1] + 1])),
                 r=anim((0, 0), (14, 0, EASE_IN), (24, 19, EASE_OUT), (38, 9, SMOOTH), (52, 15, SMOOTH),
                        (66, 11.5, SMOOTH), (80, 13))))
    return compose("Poriad offline", 240, 140, end, [stub, body])


# ---------- «публікується»: квиток друкується з принтера ----------

def publishing(t):
    """Петля 2,4 с, як друк на екрані «Квиток на місці»: квиток виїжджає зі щілини принтера, стоїть, іде вниз і
    тане, щілина друкує наступний. Кадр 0 — надрукований квиток (стоп-кадр «зменшити рух»). Корінець — шар `Stub`
    кольору музики, друк на ньому — окремий шар, щоб перефарбування жанром його не зачепило. Полотно 240×160."""
    end = 144
    x0, tear, x1, h, top, slot = 26, 90, 214, 100, 24, 30
    rest, hidden = [0, 0], [0, -(top + h - slot) - 4]  # спокій: верх квитка ще в щілині
    move = anim((0, rest, HOLD), (30, rest, EASE_IN), (48, [0, 26], HOLD), (60, hidden, SMOOTH), (126, rest))
    fade = anim((0, 100, HOLD), (30, 100, EASE_IN), (48, 0, HOLD), (60, 100))
    ks = lambda: transform(p=move, o=fade)
    y0, y1 = top, top + h
    paint = PAINT["music"][0]
    mid = (x0 + tear) / 2
    # Друк на корінці — чорнилом напівпрозоро: тримається на будь-якій фарбі, в яку застосунок перефарбує `Stub`.
    stub_ink = layer("Stub print", [group(line(mid - 15, mid + 15, y0 + 46, 11, PAPER_INK),
                                          line(mid - 10, mid + 10, y0 + 66, 6, PAPER_INK), opacity=72)], ks())
    perf = layer("Perforation", perforation(y0 + 10, y1 - 10, tear - 1.5, vertical=True), ks())
    stub = layer("Stub", [group(ticket_part(x0, tear, y0, y1, 14, 8, left=True), fill(paint))], ks())
    body = layer("Body", [
        line(tear + 16, tear + 96, y0 + 40, 10, PAPER_INK), line(tear + 16, tear + 78, y0 + 60, 6, RULE),
        line(tear + 16, tear + 58, y0 + 74, 6, RULE),
        group(ticket_part(tear, x1, y0, y1, 14, 8, left=False), *edge(t), fill(PAPER)),
        *shade(t, ticket_part(x0, tear, y0 + 5, y1 + 5, 14, 8, left=True),
               ticket_part(tear, x1, y0 + 5, y1 + 5, 14, 8, left=False))], ks())
    # Над квитком — полотно до середини щілини: квиток з'являється з-під неї, як з принтера.
    mouth = layer("Slot", [group(rect(14, slot - 7, 226, slot + 7, 7), fill(t["slot"])),
                           group(rect(0, -40, 240, slot), fill(t["canvas"]))], transform())
    return compose("Poriad publishing", 240, 160, end, [mouth, perf, stub_ink, stub, body])


ANIMATIONS = {"splash": splash, "loader": loader, "offline": offline, "publishing": publishing}

if __name__ == "__main__":
    out = Path(sys.argv[sys.argv.index("--out") + 1]) if "--out" in sys.argv else None
    for name, build in ANIMATIONS.items():
        for theme_name, theme in THEMES.items():
            data = json.dumps(build(theme), separators=(",", ":"))
            if out:
                out.mkdir(parents=True, exist_ok=True)
                (out / f"{name}_{theme_name}.json").write_text(data)
            else:
                night = "-night" if theme_name == "dark" else ""
                dataset = ROOT / f"iosApp/Poruch/Assets.xcassets/{name.title()}{theme_name.title()}.dataset"
                for target in (ROOT / f"androidApp/src/main/res/raw{night}/{name}.json", dataset / f"{name}_{theme_name}.json"):
                    target.parent.mkdir(parents=True, exist_ok=True)
                    target.write_text(data)
                (dataset / "Contents.json").write_text(json.dumps(
                    {"data": [{"filename": f"{name}_{theme_name}.json", "idiom": "universal",
                               "universal-type-identifier": "public.json"}],
                     "info": {"author": "xcode", "version": 1}}, indent=2) + "\n")
            print(f"{name:10} {theme_name:5} {len(data):6} B")
