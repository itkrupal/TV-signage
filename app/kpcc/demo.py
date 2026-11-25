"""First-run demo content: 4K banners, optional demo video, clock board, playlist, screen."""
from __future__ import annotations

import math
import random
import shutil
import subprocess
import tempfile
from pathlib import Path

try:
    from PIL import Image, ImageDraw, ImageFilter, ImageFont
except ImportError:
    Image = None

W, H = 3840, 2160
FONT_DIRS = ["/usr/share/fonts/truetype/lato", "/usr/share/fonts/truetype/dejavu"]


def font(weight: str, size: int):
    names = {"black": ["Lato-Black.ttf", "DejaVuSans-Bold.ttf"], "bold": ["Lato-Bold.ttf", "DejaVuSans-Bold.ttf"],
             "light": ["Lato-Light.ttf", "DejaVuSans.ttf"], "regular": ["Lato-Regular.ttf", "DejaVuSans.ttf"],
             "hair": ["Lato-Hairline.ttf", "Lato-Thin.ttf", "DejaVuSans.ttf"]}[weight]
    for n in names:
        for d in FONT_DIRS:
            p = Path(d) / n
            if p.exists():
                return ImageFont.truetype(str(p), size)
    return ImageFont.load_default(size=size)


def gradient(w, h, stops, angle=135):
    """Fast diagonal multi-stop gradient rendered small then upscaled."""
    sw, sh = 384, 216
    img = Image.new("RGB", (sw, sh))
    px = img.load()
    a = math.radians(angle)
    dx, dy = math.cos(a), math.sin(a)
    proj = [x * dx + y * dy for x in (0, sw) for y in (0, sh)]
    lo, hi = min(proj), max(proj)
    for y in range(sh):
        for x in range(sw):
            t = ((x * dx + y * dy) - lo) / (hi - lo)
            for i in range(len(stops) - 1):
                p0, c0 = stops[i]
                p1, c1 = stops[i + 1]
                if p0 <= t <= p1:
                    k = (t - p0) / (p1 - p0) if p1 > p0 else 0
                    px[x, y] = tuple(int(c0[j] + (c1[j] - c0[j]) * k) for j in range(3))
                    break
    return img.resize((w, h), Image.BICUBIC)


def glow(img, xy, radius, color, alpha=110):
    layer = Image.new("RGBA", img.size, (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    x, y = xy
    d.ellipse((x - radius, y - radius, x + radius, y + radius), fill=(*color, alpha))
    layer = layer.filter(ImageFilter.GaussianBlur(radius * 0.45))
    img.alpha_composite(layer)


def overlay(img):
    """Transparent layer: ImageDraw on RGBA replaces alpha instead of blending."""
    ov = Image.new("RGBA", img.size, (0, 0, 0, 0))
    return ov, ImageDraw.Draw(ov)


def hex_rgb(h):
    h = h.lstrip("#")
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))


def banner_welcome(path: Path):
    img = gradient(W, H, [(0, hex_rgb("#050b1a")), (0.55, hex_rgb("#0b1f45")), (1, hex_rgb("#123a7a"))]).convert("RGBA")
    glow(img, (3200, 300), 900, hex_rgb("#3b82f6"), 90)
    glow(img, (600, 2000), 700, hex_rgb("#22d3ee"), 50)
    ov, od = overlay(img)
    for i in range(14):  # architectural lines
        x = 2300 + i * 120
        od.line([(x, 0), (x - 900, H)], fill=(255, 255, 255, 18), width=3)
    img.alpha_composite(ov)
    d = ImageDraw.Draw(img)
    d.rounded_rectangle((300, 300, 420, 420), 28, outline=(255, 255, 255, 230), width=10)
    d.text((470, 300), "KPCC", font=font("black", 110), fill=(255, 255, 255, 240))
    d.text((300, 860), "Welcome to", font=font("light", 150), fill=(190, 210, 255, 255))
    d.text((290, 1010), "KPCC Headquarters", font=font("black", 260), fill=(255, 255, 255, 255))
    d.rectangle((300, 1360, 560, 1372), fill=hex_rgb("#38bdf8") + (255,))
    d.text((300, 1430), "Engineering excellence  ·  Trusted partnerships  ·  Global reach",
           font=font("regular", 84), fill=(200, 214, 240, 230))
    d.text((300, 1880), "Please check in at the reception desk", font=font("regular", 70), fill=(160, 180, 215, 220))
    img.convert("RGB").save(path, "JPEG", quality=90, optimize=True)


def banner_brand(path: Path):
    img = gradient(W, H, [(0, hex_rgb("#1a0b2e")), (0.5, hex_rgb("#5b1a4a")), (1, hex_rgb("#f97316"))], 120).convert("RGBA")
    glow(img, (2900, 1100), 1100, hex_rgb("#fb923c"), 120)
    ov, od = overlay(img)
    cx, cy = 2850, 1080
    for r in range(260, 1300, 120):
        od.ellipse((cx - r, cy - r, cx + r, cy + r), outline=(255, 255, 255, 30), width=4)
    img.alpha_composite(ov)
    d = ImageDraw.Draw(img)
    d.text((300, 420), "NEW  ·  2026 COLLECTION", font=font("bold", 72), fill=(255, 220, 190, 255))
    d.text((290, 560), "Crafted for", font=font("light", 230), fill=(255, 255, 255, 255))
    d.text((290, 800), "Tomorrow.", font=font("black", 330), fill=(255, 255, 255, 255))
    d.text((300, 1240), "Precision components engineered to perform —", font=font("regular", 86),
           fill=(255, 232, 214, 235))
    d.text((300, 1350), "built by people who care about the details.", font=font("regular", 86),
           fill=(255, 232, 214, 235))
    d.rounded_rectangle((300, 1600, 1210, 1760), 80, fill=(255, 255, 255, 240))
    d.text((390, 1632), "Ask us at reception", font=font("bold", 72), fill=hex_rgb("#5b1a4a") + (255,))
    img.convert("RGB").save(path, "JPEG", quality=90, optimize=True)


def background_abstract(path: Path):
    img = gradient(W, H, [(0, hex_rgb("#0f172a")), (0.6, hex_rgb("#134e4a")), (1, hex_rgb("#0e7490"))], 160).convert("RGBA")
    rnd = random.Random(7)
    for _ in range(9):
        glow(img, (rnd.randint(0, W), rnd.randint(0, H)), rnd.randint(250, 700),
             rnd.choice([hex_rgb("#2dd4bf"), hex_rgb("#38bdf8"), hex_rgb("#a7f3d0")]), rnd.randint(40, 90))
    ov, od = overlay(img)
    for i in range(0, W, 160):
        od.line([(i, 0), (i, H)], fill=(255, 255, 255, 10), width=2)
    for j in range(0, H, 160):
        od.line([(0, j), (W, j)], fill=(255, 255, 255, 10), width=2)
    img.alpha_composite(ov)
    img.convert("RGB").save(path, "JPEG", quality=88, optimize=True)


def poster_portrait(path: Path):
    w, h = 2160, 3840
    img = gradient(w, h, [(0, hex_rgb("#f8fafc")), (1, hex_rgb("#dbeafe"))], 90).convert("RGBA")
    glow(img, (1700, 700), 800, hex_rgb("#93c5fd"), 120)
    d = ImageDraw.Draw(img)
    d.text((200, 500), "Guest Wi-Fi", font=font("black", 230), fill=hex_rgb("#0f172a") + (255,))
    d.text((210, 820), "Stay connected during your visit", font=font("regular", 92), fill=hex_rgb("#334155") + (255,))
    d.rounded_rectangle((200, 1200, w - 200, 2500), 90, fill=(255, 255, 255, 255))
    d.text((330, 1330), "NETWORK", font=font("bold", 70), fill=hex_rgb("#64748b") + (255,))
    d.text((330, 1430), "KPCC-Guest", font=font("black", 170), fill=hex_rgb("#1d4ed8") + (255,))
    d.text((330, 1800), "PASSWORD", font=font("bold", 70), fill=hex_rgb("#64748b") + (255,))
    d.text((330, 1900), "Welcome2026", font=font("black", 170), fill=hex_rgb("#1d4ed8") + (255,))
    d.text((200, 3300), "Ask reception for help at any time.", font=font("regular", 84), fill=hex_rgb("#475569") + (255,))
    img.convert("RGB").save(path, "JPEG", quality=90, optimize=True)


def demo_video(path: Path, width=1920, height=1080, seconds=12) -> bool:
    ffmpeg = shutil.which("ffmpeg")
    if not ffmpeg or Image is None:
        return False
    with tempfile.TemporaryDirectory() as td:
        ov = Path(td) / "overlay.png"
        img = Image.new("RGBA", (width, height), (0, 0, 0, 0))
        d = ImageDraw.Draw(img)
        s = width / 1920
        d.text((int(120 * s), int(380 * s)), "Innovation in Motion", font=font("black", int(120 * s)), fill=(255, 255, 255, 255))
        d.text((int(126 * s), int(540 * s)), "KPCC · Demo video (H.264)", font=font("light", int(56 * s)),
               fill=(220, 230, 255, 230))
        img.save(ov)
        src = (f"gradients=s={width}x{height}:c0=0x0b1d3a:c1=0x1e40af:c2=0x0891b2:c3=0x7c3aed:"
               f"n=4:speed=0.012:d={seconds}:r=30")
        cmd = [ffmpeg, "-v", "error", "-y", "-f", "lavfi", "-i", src, "-i", str(ov), "-filter_complex",
               "[0][1]overlay=format=auto,format=yuv420p", "-t", str(seconds), "-c:v", "libx264",
               "-preset", "veryfast", "-profile:v", "high", "-crf", "22", "-movflags", "+faststart", str(path)]
        r = subprocess.run(cmd, capture_output=True, timeout=600)
        if r.returncode != 0:  # very old ffmpeg without the gradients source
            cmd[5] = f"color=c=0x0b1d3a:s={width}x{height}:d={seconds}:r=30"
            r = subprocess.run(cmd, capture_output=True, timeout=600)
        return r.returncode == 0 and path.exists()


DEFAULT_CITIES = [
    {"name": "Ahmedabad", "country": "India", "cc": "IN", "tz": "Asia/Kolkata", "label": "Headquarters"},
    {"name": "New York", "country": "USA", "cc": "US", "tz": "America/New_York", "label": ""},
    {"name": "Austin", "country": "USA", "cc": "US", "tz": "America/Chicago", "label": ""},
    {"name": "London", "country": "UK", "cc": "GB", "tz": "Europe/London", "label": ""},
    {"name": "Dubai", "country": "UAE", "cc": "AE", "tz": "Asia/Dubai", "label": ""},
    {"name": "Singapore", "country": "Singapore", "cc": "SG", "tz": "Asia/Singapore", "label": ""},
]


def install_demo(app, with_video: bool = True) -> dict:
    """Create demo content once. Safe to call on every start."""
    db = app.db
    if db.get_setting("demo_installed"):
        return {"skipped": True}
    root = app.config.media_root
    app.config.ensure_media_dirs()
    made = {}
    if Image is not None:
        for key, cat, fn, title, gen in (
            ("welcome", "banners", "kpcc-welcome-4k.jpg", "Corporate Welcome Banner", banner_welcome),
            ("brand", "banners", "kpcc-brand-2026-4k.jpg", "Brand Advertisement 2026", banner_brand),
            ("bg", "backgrounds", "kpcc-abstract-teal-4k.jpg", "Abstract Teal Background", background_abstract),
            ("wifi", "images", "kpcc-guest-wifi-portrait.jpg", "Guest Wi-Fi Poster (portrait)", poster_portrait),
        ):
            p = root / cat / fn
            if not p.exists():
                gen(p)
            made[key] = app.media._register(p, fn, cat, title, move=False)["id"]
    if with_video:
        p = root / "videos" / "kpcc-demo-1080p-h264.mp4"
        if p.exists() or demo_video(p):
            made["video"] = app.media._register(p, p.name, "videos", "Promotional Video (demo)", move=False)["id"]
    board = app.content.create_board({"name": "Global Offices", "cities": DEFAULT_CITIES,
                                      "settings": {"title": "Our Global Offices", "layout": "grid"}})
    hero = app.content.create_board({"name": "Headquarters Focus", "cities": DEFAULT_CITIES[:4],
                                     "settings": {"title": "", "layout": "hero", "theme": "premium-light"}})
    items = []
    if "welcome" in made:
        items.append({"type": "image", "title": "Corporate Banner", "media_id": made["welcome"], "duration": 15})
    if "video" in made:
        items.append({"type": "video", "title": "Promotional Video", "media_id": made["video"]})
    items.append({"type": "clock", "title": "World Clock", "clock_board_id": board["id"], "duration": 30})
    if "brand" in made:
        items.append({"type": "image", "title": "Brand Advertisement", "media_id": made["brand"], "duration": 20,
                      "transition": "zoom", "options": {"zoom": True}})
    items.append({"type": "promo", "title": "Reception Information", "media_id": made.get("bg"), "duration": 30,
                  "options": {"badge": "RECEPTION", "title": "Welcome, guests",
                              "subtitle": "We're glad you're here",
                              "body": "Please sign in at the front desk\nVisitor badges must be worn at all times\n"
                                      "Meeting rooms are on Level 2\nGuest Wi-Fi: KPCC-Guest",
                              "footer": "Reception open 08:30 – 18:30 · Monday to Saturday",
                              "media_side": "right", "show_clock": True}})
    if "wifi" in made:
        items.append({"type": "image", "title": "Guest Wi-Fi", "media_id": made["wifi"], "duration": 12,
                      "options": {"fit": "contain", "backdrop": "blur"}})
    items.append({"type": "split", "title": "Clock + Banner", "media_id": made.get("brand"),
                  "clock_board_id": hero["id"], "duration": 20,
                  "options": {"clock_side": "right", "max_cities": 4, "headline": "", "caption": ""}})
    pl = app.content.create_playlist({"name": "Reception — Default", "description": "Demo playlist created at install",
                                      "items": items})
    app.content.set_default_playlist(pl["id"])
    if not db.value("SELECT COUNT(*) FROM screens"):
        app.content.create_screen({"name": "Reception TV", "default_playlist_id": pl["id"],
                                   "settings": {"idle": {"mode": "clock", "clock_board_id": board["id"],
                                                         "message": "Welcome"}}})
    db.set_setting("demo_installed", True)
    app.events.info("setup", f"Demo content installed ({len(items)} playlist items)")
    return {"playlist": pl["id"], "media": made}
