"""Збирає графіку для сторів із сирих екранів у store/screens/.

Світ «Корінець» на папері (DESIGN.md): кожен слайд — квиток. Угорі, на тілі квитка, телефон, обрізаний перфорацією;
унизу великий кольоровий корінець із заголовком Sofia Sans Condensed. Кольори корінців — тонові панелі застосунку,
у ряду стору вони складаються в смугу. Рендерить headless Chrome. Перезняти екрани після зміни UI (див. store/listing.md)
і запустити:

    python3 tools/store_shots.py
"""
import pathlib
import subprocess
import tempfile

ROOT = pathlib.Path(__file__).resolve().parent.parent
SCREENS = ROOT / "store" / "screens"
FONTS = ROOT / "site" / "fonts"  # Sofia Sans з вшитою українською кирилицею — та сама, що на сайті й у застосунку
CHROME = "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"

# Сирі розміри екранів: iPhone 16 Pro і Android-емулятор з `wm size 1080x2400`.
RAW = {"ios": (1206, 2622), "and": (1080, 2400)}
# Рядок сирого кадру, що лягає на перфорацію; над ним має бути щонайменше 24 px порожнього тла.
# iOS — під таббаром і нижніми панелями, над смужкою «додому»; Android — у щілині між блоками
# (над каруселлю мапи, між картками «Від людей»). Після перезйомки перевірити кожен кадр.
CUT = {"ios": 2560, "and": 1788}

# Тонові панелі застосунку (DESIGN.md): тло корінця, чорнило заголовка, чорнило підзаголовка.
TONES = {
    "deep": ("#14110D", "#F6F0E4", "rgba(246,240,228,.72)"),
    "orange": ("#EE7440", "#140F1F", "rgba(20,15,31,.74)"),
    "violet": ("#6A4FD8", "#FFF8EE", "rgba(255,248,238,.8)"),
    "blue": ("#3A60D6", "#FFF8EE", "rgba(255,248,238,.8)"),
    "yellow": ("#F2C23A", "#1B1712", "rgba(27,23,18,.74)"),
}

# Перші три слайди видно в пошуку стору: афіша, зустрічі від людей і мапа — два світи порівну. Жодних чужих постерів,
# облич, імен виконавців і логотипів (docs/legal-audit-afisha-2026-10-28.md, P0): знімати на dev, зустрічі — від
# демо-профілів без фото. Без підказок інтерфейсу («Гортайте», «Натисніть») і без точних чисел.
SLIDES = [
    dict(key="home_afisha", tone="deep", title="Уся афіша міста",
         sub="Концерти, вистави, стендап — на&nbsp;сьогодні, завтра й вихідні"),
    dict(key="home_people", tone="orange", title="І зустрічі, які збирають люди",
         sub="Настолки, прогулянки, пробіжки — з&nbsp;вільними місцями"),
    dict(key="map", tone="violet", title="Усе — на&nbsp;одній мапі",
         sub="Що поруч із вами і що вже почалось"),
    dict(key="meetup", tone="blue", title="Можна прийти й&nbsp;самому",
         sub="Хто збирає, де, о котрій і скільки ще вільних&nbsp;місць"),
    dict(key="create", tone="yellow", title="Зберіть своїх",
         sub="Настолки, кіно чи прогулянка: назва, місце й час — і&nbsp;квиток готовий"),
]

TARGETS = [
    # (тека, префікс, платформа, ширина, висота)
    ("appstore", "iphone69_", "ios", 1320, 2868),
    ("appstore", "iphone67_", "ios", 1290, 2796),
    ("appstore", "iphone65_", "ios", 1242, 2688),
    ("appstore", "iphone63_", "ios", 1206, 2622),  # обов'язковий слот ASC «Dynamic Island, medium display»
    ("play", "phone_", "and", 1080, 1920),
]

FONT_CSS = f"""
@font-face{{font-family:Cond;font-weight:700;src:url({(FONTS / 'sofia-sans-condensed-700.woff2').as_uri()})}}
@font-face{{font-family:Cond;font-weight:800;src:url({(FONTS / 'sofia-sans-condensed-800.woff2').as_uri()})}}
"""

# 1rem = 1% ширини слайда. Вирізи й крапки перфорації — кольору паперу, наскрізь.
CSS = FONT_CSS + """
*{margin:0;box-sizing:border-box}
html{font-size:calc(var(--w)/100)}
body{width:var(--w);height:var(--h);overflow:hidden;position:relative;background:#F3EEE4;-webkit-font-smoothing:antialiased}
.main{position:absolute;left:4rem;right:4rem;top:4rem;height:calc(var(--perf) - 4rem);background:#FFFDF8;
 border-radius:7rem 7rem 0 0;overflow:hidden;box-shadow:0 0 0 .3rem rgba(27,23,18,.07) inset}
.phone{position:absolute;left:50%;top:7rem;width:var(--phonew);transform:translateX(-50%);padding:1.3rem;
 border-radius:var(--rad);background:#1B1712;box-shadow:0 3rem 7rem rgba(20,17,13,.24),0 .8rem 2rem rgba(20,17,13,.18)}
.phone img{display:block;width:100%;border-radius:calc(var(--rad) - 1.3rem)}
.hole{position:absolute;left:50%;top:2.8rem;width:2.4rem;height:2.4rem;margin-left:-1.2rem;border-radius:50%;background:#050505}
.stub{position:absolute;left:4rem;right:4rem;top:var(--perf);bottom:4rem;border-radius:0 0 7rem 7rem;
 padding:var(--pad) 7.5rem 0;background:var(--bg);color:var(--ink)}
.perf{position:absolute;left:9rem;right:9rem;top:calc(var(--perf) - .6rem);height:1.2rem;
 background:radial-gradient(circle at .6rem .6rem,#F3EEE4 .5rem,transparent .56rem) 0 0/2.3rem 1.2rem repeat-x}
.notch{position:absolute;top:calc(var(--perf) - 4rem);width:8rem;height:8rem;border-radius:50%;background:#F3EEE4}
h1{font:800 var(--h1)/.92 Cond,sans-serif;letter-spacing:-.01em;text-wrap:balance}
p{font:700 var(--sub)/1.22 Cond,sans-serif;margin-top:.75em;color:var(--ink2);text-wrap:pretty}
"""


def slide_html(s, plat, w, h):
    tall = h / w > 2  # iPhone 19.5:9 проти Play 16:9
    phonew = 72 if tall else 68
    bg, ink, ink2 = TONES[s["tone"]]
    vars_ = {
        "--w": f"{w}px", "--h": f"{h}px", "--bg": bg, "--ink": ink, "--ink2": ink2,
        # Однакова лінія відриву на всіх слайдах платформи: у ряду стору корінці складаються в смугу.
        "--perf": f"{12.3 + CUT[plat] * (phonew - 2.6) / RAW[plat][0]}rem",
        "--phonew": f"{phonew}rem", "--rad": "11rem" if plat == "ios" else "8.5rem",
        "--h1": "12.8rem" if tall else "11.4rem", "--sub": "5.6rem" if tall else "5rem",
        "--pad": "9rem" if tall else "7.5rem",
    }
    style = ";".join(f"{k}:{v}" for k, v in vars_.items())
    img = (SCREENS / f"{plat}_{s['key']}.png").as_uri()
    hole = '<div class="hole"></div>' if plat == "and" else ""
    return f"""<!doctype html><html lang="uk" style="{style}"><head><meta charset="utf-8"><style>{CSS}</style></head><body>
<div class="main"><div class="phone"><img src="{img}">{hole}</div></div>
<div class="stub"><h1>{s['title']}</h1><p>{s['sub']}</p></div>
<div class="perf"></div><div class="notch" style="left:0"></div><div class="notch" style="right:0"></div>
</body></html>"""


# Банер Play — горизонтальний квиток: на тілі два телефони (мапа й «Від людей»: на головній афіші видно назви з іменами виконавців),
# за вертикальною перфорацією нічний корінець із назвою. Другий телефон опущено так, що край квитка ріже кадр на рядку CUT["and"]:
# нижче в стрічці «Від людей» стоять тестові зустрічі.
FEATURE = """<!doctype html><html lang="uk"><head><meta charset="utf-8"><style>""" + FONT_CSS + """
*{margin:0;box-sizing:border-box}
body{width:1024px;height:500px;overflow:hidden;position:relative;background:#F3EEE4;-webkit-font-smoothing:antialiased}
.main{position:absolute;left:24px;top:24px;bottom:24px;width:452px;background:#FFFDF8;border-radius:28px 0 0 28px;
 overflow:hidden;box-shadow:0 0 0 1.5px rgba(27,23,18,.07) inset}
.ph{position:absolute;width:176px;padding:5px;border-radius:30px;background:#1B1712;
 box-shadow:0 18px 40px rgba(20,17,13,.22),0 4px 10px rgba(20,17,13,.16)}
.ph img{display:block;width:100%;border-radius:25px}
.stub{position:absolute;left:476px;right:24px;top:24px;bottom:24px;border-radius:0 28px 28px 0;background:#14110D;
 color:#F6F0E4;padding:62px 56px 0 64px}
.perf{position:absolute;left:470px;top:58px;bottom:58px;width:12px;
 background:radial-gradient(circle at 6px 6px,#F3EEE4 5px,transparent 5.6px) 0 0/12px 22px repeat-y}
.notch{position:absolute;left:452px;width:48px;height:48px;border-radius:50%;background:#F3EEE4}
.brand{display:flex;align-items:center;gap:14px;font:800 30px/1 Cond,sans-serif}
.brand img{width:48px;height:48px;border-radius:12px}
h1{font:800 70px/.92 Cond,sans-serif;letter-spacing:-.01em;margin-top:40px}
p{font:700 24px/1.25 Cond,sans-serif;color:rgba(246,240,228,.72);margin-top:20px;max-width:400px}
</style></head><body>
<div class="main">
<div class="ph" style="left:38px;top:44px"><img src="{a}"></div>
<div class="ph" style="left:238px;top:173px"><img src="{b}"></div></div>
<div class="stub"><div class="brand"><img src="{icon}">Поряд</div>
<h1>Місто багатше, ніж&nbsp;здається</h1><p>Афіша і зустрічі від людей на одній мапі</p></div>
<div class="perf"></div><div class="notch" style="top:0"></div><div class="notch" style="bottom:0"></div>
</body></html>"""


def render(html, out, w, h):
    with tempfile.NamedTemporaryFile("w", suffix=".html", delete=False, encoding="utf-8") as f:
        f.write(html)
    subprocess.run(
        [CHROME, "--headless", "--disable-gpu", "--hide-scrollbars", "--force-device-scale-factor=1",
         "--allow-file-access-from-files", "--virtual-time-budget=3000", f"--window-size={w},{h}",
         f"--screenshot={out}", f.name],
        check=True, capture_output=True,
    )
    pathlib.Path(f.name).unlink()
    print(out.relative_to(ROOT))


def main():
    for folder, prefix, plat, w, h in TARGETS:
        for old in (ROOT / "store" / folder).glob(f"{prefix}*.png"):
            old.unlink()  # слайдів могло стати менше
        for i, s in enumerate(SLIDES, 1):
            render(slide_html(s, plat, w, h), ROOT / "store" / folder / f"{prefix}{i:02d}.png", w, h)
    feature = (
        FEATURE.replace("{icon}", (ROOT / "store" / "play" / "icon_512.png").as_uri())
        .replace("{a}", (SCREENS / "and_map.png").as_uri())
        .replace("{b}", (SCREENS / "and_home_people.png").as_uri())
    )
    render(feature, ROOT / "store" / "play" / "feature_graphic_1024x500.png", 1024, 500)


if __name__ == "__main__":
    main()
