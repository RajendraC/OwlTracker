"""Builds the Google Play listing images from raw emulator captures, in the Mango & Cocoa look.

    python3 tools/make_store_assets.py CAPTURES_DIR

CAPTURES_DIR holds the PNGs saved by StoreScreenshots#capture (download the "store-screens"
pre-release of the "Store screenshots" workflow). Writes into store/:
  play-feature-graphic-1024x500.png 1024x500, 24-bit PNG, centre kept clear for the video play button
  phone/NN-name.png                 1080x1920 captioned phone screenshots, 24-bit PNG, no alpha
The icon (store/play-icon-512.png) comes from tools/make_icon.py, and is used here as it is.
"""
import glob
import json
import os
import sys

from PIL import Image, ImageDraw, ImageFilter, ImageFont

# Mango & Cocoa
MANGO_TOP = (255, 241, 179)
MANGO_MID = (255, 200, 92)
MANGO_DEEP = (255, 154, 61)
INK = (42, 23, 8)
COCOA = (75, 36, 18)
COCOA_SOFT = (122, 59, 24)
CREAM = (255, 248, 238)
WHITE = (255, 255, 255)
BEZEL = (28, 20, 16)
RIM = (92, 70, 58)
SHADOW = (90, 40, 0)
ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")
OUT = os.path.join(ROOT, "store")
FONTS = os.path.join(ROOT, "app", "src", "main", "res", "font")
WEIGHTS = {"Medium": "medium", "SemiBold": "semibold", "Bold": "bold", "ExtraBold": "extrabold", "Regular": "regular"}


TOOL_FONTS = os.path.join(ROOT, "tools", "fonts")
# Noto Sans for each Indian script (SIL Open Font License, tools/fonts/OFL-Noto.txt); Latin letters, digits and ₹ stay in Jakarta.
SCRIPT_FONT = {"hi": "Devanagari", "mr": "Devanagari", "bn": "Bengali", "ta": "Tamil", "te": "Telugu", "kn": "Kannada"}
LANG = "en"


SCRIPT_RANGES = [(0x0900, 0x097F, "Devanagari"), (0x0980, 0x09FF, "Bengali"), (0x0B80, 0x0BFF, "Tamil"),
                 (0x0C00, 0x0C7F, "Telugu"), (0x0C80, 0x0CFF, "Kannada")]


class Face:
    """A font size and weight: Plus Jakarta Sans, the app's own font, with a Noto font for each Indian script."""

    def __init__(self, weight, size):
        self.size = size
        self.bold = "Regular" if weight in ("Regular", "Medium") else "Bold"
        self.latin = ImageFont.truetype(os.path.join(FONTS, f"jakarta_{WEIGHTS[weight]}.ttf"), size)
        self.scripts = {}
        self.ascent = self.latin.getmetrics()[0]
        self.line = round(size * 1.32) if LANG in SCRIPT_FONT else size  # room for vowel signs above and below

    def script(self, name):
        if name not in self.scripts:
            path = os.path.join(TOOL_FONTS, f"NotoSans{name}-{self.bold}.ttf")
            self.scripts[name] = ImageFont.truetype(path, round(self.size * 0.94))
        return self.scripts[name]

    def runs(self, text):
        """[text] cut into pieces, each with the font that draws it; spaces, marks and punctuation join the piece before."""
        out = []
        for ch in text:
            o = ord(ch)
            name = next((n for lo, hi, n in SCRIPT_RANGES if lo <= o <= hi), None)
            if name:
                f = self.script(name)
            elif ch.isalnum() or ch in "₹%&+":
                f = self.latin
            else:
                f = out[-1][1] if out else self.latin
            if out and out[-1][1] is f:
                out[-1][0] += ch
            else:
                out.append([ch, f])
        return out


def font(weight, size):
    return Face(weight, size)


def tlen(draw, text, f):
    return sum(draw.textlength(t, font=ff) for t, ff in f.runs(text))


def put(draw, xy, text, f, fill):
    x, y = xy
    for t, ff in f.runs(text):
        draw.text((x, y + f.ascent), t, font=ff, fill=fill, anchor="ls")
        x += draw.textlength(t, font=ff)


# Phone screenshots, in listing order (Google Play takes at most 8): capture file(s), headline, line under it.
# "languages" is the home screen in three languages; a pair of captures is drawn as two phones.
SCREENS = [
    ("10_home", "Where did the money go?", "Every bank, card and UPI spend, sorted for you, down to the last chai"),
    (("10k_nosms_gap", "10m_paynotifs_sheet"), "Even the ₹20 chai counts", "Banks stop SMS for ₹500 and less from 1 Jan. Your owl still counts them"),
    (("10d_shared_ask", "10e_friends_owe"), "Split the bill, not the friendship", "Paid for the gang? Split it in a tap and see who still owes you"),
    ("98c_subscriptions_list", "Netflix, Spotify, Swiggy One…", "Every subscription in one place, and a heads-up before each renews"),
    ("99b_goals", "Goa trip? New phone? Save for it", "Goals you fill bit by bit, kept apart from what you spend"),
    (("99f_house_home", "99g_house_screen"), "Run the house together", "Share the month's totals with your family by file. Nothing goes online"),
    (("10j_bill_paid_on", "98a_bills_coming_up"), "EMIs, insurance, rent: nothing missed", "What's due this month, and a tick when each one is paid"),
    (("99b1_budgets_events", "99b_event_screen"), "Diwali, weddings, school trips", "A budget for each, without wrecking the month"),
]


NAMES = ["home", "small-payments", "split", "subscriptions", "goals", "household", "bills", "events"]

# The languages screenshot: the left, middle and right phones for each listing's language.
LANG_PHONES = {"en": ["ta", "hi", "bn"], "hi": ["ta", "hi", "bn"], "mr": ["bn", "mr", "te"], "bn": ["hi", "bn", "ta"],
               "ta": ["te", "ta", "hi"], "te": ["kn", "te", "ta"], "kn": ["te", "kn", "hi"]}


# ---------- drawing helpers ----------

def play_icon(size):
    """The Play icon (made by tools/make_icon.py) with rounded corners, as Play shows it."""
    im = Image.open(os.path.join(OUT, "play-icon-512.png")).convert("RGBA").resize((size, size), Image.LANCZOS)
    im.putalpha(rounded_mask((size, size), round(size * 0.22)))
    return im


def mango(w, h):
    """The listing's ground: ripe mango from the top left to the bottom right, with a soft sun up top."""
    small = Image.new("RGB", (64, 64))
    for y in range(64):
        for x in range(64):
            t = (x * 0.35 + y) / (64 * 1.35)
            c = [MANGO_TOP, MANGO_MID, MANGO_DEEP]
            a, b, u = (c[0], c[1], t / 0.55) if t < 0.55 else (c[1], c[2], (t - 0.55) / 0.45)
            small.putpixel((x, y), tuple(round(a[i] + (b[i] - a[i]) * u) for i in range(3)))
    im = small.resize((w, h), Image.BICUBIC).convert("RGBA")
    return Image.alpha_composite(im, glow((w, h), (round(w * 0.22), round(h * 0.06)), round(max(w, h) * 0.42), WHITE, 120))


def vertical_gradient(w, h, top, bottom):
    g = Image.new("RGB", (1, h))
    for y in range(h):
        t = y / max(1, h - 1)
        g.putpixel((0, y), tuple(round(top[i] + (bottom[i] - top[i]) * t) for i in range(3)))
    return g.resize((w, h))


def glow(size, center, radius, color, alpha):
    """A soft round light, for depth behind the phone."""
    layer = Image.new("RGBA", size, color + (0,))
    d = ImageDraw.Draw(layer)
    x, y = center
    d.ellipse([x - radius, y - radius, x + radius, y + radius], fill=color + (alpha,))
    return layer.filter(ImageFilter.GaussianBlur(radius * 0.45))


def rounded_mask(size, radius, scale=4):
    w, h = size
    m = Image.new("L", (w * scale, h * scale), 0)
    ImageDraw.Draw(m).rounded_rectangle([0, 0, w * scale - 1, h * scale - 1], radius=radius * scale, fill=255)
    return m.resize(size, Image.LANCZOS)


STATUS_BAR = 63  # px on the 1080x2400 pixel_6 emulator (24 dp at 420 dpi)


def tidy_status_bar(screen, inset=40):
    """The emulator draws the clock and battery at the very edges of a square screen. Real phones
    keep them clear of the rounded corners, so move them inwards by [inset] px."""
    im = screen.convert("RGB").copy()
    if im.width != 1080:
        return im
    strip = im.crop((0, 0, im.width, STATUS_BAR))
    clean = Image.new("RGB", strip.size)
    for y in range(STATUS_BAR):  # each row's own background, taken from the empty middle
        clean.paste(strip.getpixel((im.width // 2, y)), (0, y, im.width, y + 1))
    half = im.width // 2 - 60
    clean.paste(strip.crop((0, 0, half, STATUS_BAR)), (inset, 0))
    clean.paste(strip.crop((im.width - half, 0, im.width, STATUS_BAR)), (im.width - half - inset, 0))
    im.paste(clean, (0, 0))
    return im


def phone(screen, width):
    """The screenshot in a plain modern phone body. Returns RGBA, with room around it for the shadow."""
    screen = tidy_status_bar(screen)
    sw = width
    sh = round(screen.height * sw / screen.width)
    scr = screen.convert("RGB").resize((sw, sh), Image.LANCZOS)
    bez = max(10, round(width * 0.028))
    pw, ph = sw + 2 * bez, sh + 2 * bez
    r_out = round(pw * 0.105)
    r_in = r_out - bez
    pad = round(width * 0.09)
    im = Image.new("RGBA", (pw + 2 * pad, ph + 2 * pad), (0, 0, 0, 0))

    shadow = Image.new("RGBA", im.size, (0, 0, 0, 0))
    ImageDraw.Draw(shadow).rounded_rectangle([pad, pad + round(pad * 0.35), pad + pw, pad + ph + round(pad * 0.35)], radius=r_out, fill=SHADOW + (110,))
    im = Image.alpha_composite(im, shadow.filter(ImageFilter.GaussianBlur(pad * 0.45)))

    body = Image.new("RGBA", (pw, ph), BEZEL + (255,))
    body.putalpha(rounded_mask((pw, ph), r_out))
    im.alpha_composite(body, (pad, pad))
    # thin lighter rim
    rim = Image.new("RGBA", (pw * 4, ph * 4), (0, 0, 0, 0))
    ImageDraw.Draw(rim).rounded_rectangle([2, 2, pw * 4 - 3, ph * 4 - 3], radius=r_out * 4, outline=RIM + (255,), width=6)
    im.alpha_composite(rim.resize((pw, ph), Image.LANCZOS), (pad, pad))

    s = scr.convert("RGBA")
    s.putalpha(rounded_mask((sw, sh), r_in))
    im.alpha_composite(s, (pad + bez, pad + bez))
    # front camera, centred in the status bar like a Pixel
    cam = max(6, round(sw * 0.026))
    cx, cy = pad + bez + sw // 2, pad + bez + round(sh * 0.0155)
    hole = Image.new("RGBA", (cam * 8, cam * 8), (0, 0, 0, 0))
    ImageDraw.Draw(hole).ellipse([0, 0, cam * 8 - 1, cam * 8 - 1], fill=(10, 8, 6, 255))
    im.alpha_composite(hole.resize((cam * 2, cam * 2), Image.LANCZOS), (cx - cam, cy - cam))
    return im, pad


def wrap(draw, text, fnt, max_w):
    words, lines, cur = text.split(), [], ""
    for w in words:
        t = (cur + " " + w).strip()
        if tlen(draw, t, fnt) <= max_w or not cur:
            cur = t
        else:
            lines.append(cur)
            cur = w
    if cur:
        lines.append(cur)
    return lines


def balanced(draw, text, fnt, max_w):
    """Like wrap, but two-line text is split near the middle so no word is left on its own."""
    lines = wrap(draw, text, fnt, max_w)
    if len(lines) != 2:
        return lines
    words = text.split()
    best = None
    for i in range(1, len(words)):
        a, b = " ".join(words[:i]), " ".join(words[i:])
        wa, wb = tlen(draw, a, fnt), tlen(draw, b, fnt)
        if max(wa, wb) <= max_w and (best is None or max(wa, wb) < best[0]):
            best = (max(wa, wb), [a, b])
    return best[1] if best else lines


def fitted(draw, text, weight, size, min_size, max_w):
    """The largest font size, down to [min_size], at which [text] fits on one line."""
    while size > min_size and tlen(draw, text, font(weight, size)) > max_w:
        size -= 2
    return font(weight, size)


def centered(draw, y, lines, fnt, fill, W, gap):
    for ln in lines:
        w = tlen(draw, ln, fnt)
        put(draw, ((W - w) / 2, y), ln, fnt, fill)
        y += fnt.line + gap
    return y


# ---------- assets ----------

def store_screenshot(raw, headline, sub, dest, h_size):
    """One 1080x1920 listing image. Every image uses the same headline size and phone position."""
    W, H = 1080, 1920
    canvas = mango(W, H)
    d = ImageDraw.Draw(canvas)
    h_font, s_font = font("ExtraBold", h_size), font("SemiBold", 36)
    y = centered(d, 100, [headline], h_font, INK, W, 6)
    lines = balanced(d, sub, s_font, 940)
    slot = 2 * (s_font.line + 10)               # room for two lines; one line sits in the middle
    centered(d, y + 22 + (slot - len(lines) * (s_font.line + 10)) // 2, lines, s_font, COCOA_SOFT, W, 10)
    top = y + 22 + slot + 34
    avail = H - 40 - top                        # whole phone visible, 40 px above the bottom edge
    if isinstance(raw, (list, tuple)):          # two phones: the first a little higher, the second overlapping it
        width = 560
        for k, (r, cx, dy) in enumerate(((raw[0], W * 0.29, 0), (raw[1], W * 0.71, 120))):
            ph, pad = phone(r, width)
            canvas.alpha_composite(ph, (round(cx - ph.width / 2), top + dy - pad))
    else:
        width = int(avail / (2400 / 1080 + 2 * 0.028))
        ph, pad = phone(raw, width)
        canvas.alpha_composite(ph, ((W - ph.width) // 2, top - pad))
    canvas.convert("RGB").save(dest, optimize=True)  # 24-bit, no alpha channel


NATIVE = ["English", "हिंदी", "मराठी", "বাংলা", "தமிழ்", "తెలుగు", "ಕನ್ನಡ"]


def languages_screenshot(raws, headline, sub, dest, h_size, here="en"):
    """Three phones, each in another language, under the headline and a chip for every language.
    [raws]: left, middle, right home captures; [here]: the chip that is filled in."""
    W, H = 1080, 1920
    canvas = mango(W, H)
    d = ImageDraw.Draw(canvas)
    h_font, s_font = font("ExtraBold", h_size), font("SemiBold", 36)
    y = centered(d, 100, [headline], h_font, INK, W, 6)
    lines = balanced(d, sub, s_font, 940)
    y = centered(d, y + 22, lines, s_font, COCOA_SOFT, W, 10) + 26
    # the chips, 4 then 3, centred
    c_font = font("Bold", 34)
    for row in (NATIVE[:4], NATIVE[4:]):
        widths = [tlen(d, t, c_font) + 56 for t in row]
        x = (W - sum(widths) - 16 * (len(row) - 1)) / 2
        for t, w in zip(row, widths):
            on = here != "en" and NATIVE.index(t) == ["en", "hi", "mr", "bn", "ta", "te", "kn"].index(here)
            d.rounded_rectangle([x, y, x + w, y + 70], radius=35, fill=COCOA if on else CREAM, outline=COCOA, width=3)
            put(d, (x + 28, y + 35 - c_font.ascent * 0.62), t, c_font, CREAM if on else COCOA)
            x += w + 16
        y += 86
    top = y + 40
    # side phones first, smaller, tilted, lower; the middle one in front
    side_w, mid_w = 470, 600
    for raw, cx, ang in ((raws[0], W * 0.25, 7), (raws[2], W * 0.75, -7)):
        ph, pad = phone(raw, side_w)
        ph = ph.rotate(ang, resample=Image.BICUBIC, expand=True)
        canvas.alpha_composite(ph, (round(cx - ph.width / 2), top + 150 - pad))
    ph, pad = phone(raws[1], mid_w)
    canvas.alpha_composite(ph, ((W - ph.width) // 2, top - pad))
    canvas.convert("RGB").save(dest, optimize=True)


def headline_size(screens):
    """The largest size at which every headline fits on one line."""
    d = ImageDraw.Draw(Image.new("RGB", (10, 10)))
    return min(fitted(d, head, "ExtraBold", 70, 48, 980).size for _, head, _ in screens)


FEATURE_EN = [["Money runs out before", "the month does?"], "See where it went. Your data stays on your phone, never uploaded."]


def feature_graphic(home_raw, dest, words=FEATURE_EN):
    W, H, k = 1024, 500, 2
    im = mango(W * k, H * k)
    d = ImageDraw.Draw(im)
    # the icon and the name, left
    tile = 96 * k
    tx, ty = 64 * k, 112 * k
    shade = Image.new("RGBA", im.size, (0, 0, 0, 0))
    ImageDraw.Draw(shade).rounded_rectangle([tx, ty + 8 * k, tx + tile, ty + tile + 8 * k], radius=22 * k, fill=SHADOW + (70,))
    im.alpha_composite(shade.filter(ImageFilter.GaussianBlur(10 * k)))
    im.alpha_composite(play_icon(tile), (tx, ty))
    put(d, (tx + tile + 22 * k, ty + 16 * k), "Owl Tracker", font("ExtraBold", 46 * k), INK)
    y = ty + tile + 34 * k
    lines, note = words
    line_f = fitted(d, max(lines, key=lambda t: tlen(d, t, font("Bold", 31 * k))), "Bold", 31 * k, 24 * k, 560 * k)
    for ln in lines:
        put(d, (tx, y), ln, line_f, INK)
        y += line_f.line + 11 * k
    put(d, (tx, y + 14 * k), note, fitted(d, note, "SemiBold", 20 * k, 15 * k, 590 * k), COCOA_SOFT)
    # the phone, right, rising from the bottom edge
    ph, pad = phone(home_raw, 250 * k)
    im.alpha_composite(ph, (690 * k - pad, 56 * k - pad))
    im.resize((W, H), Image.LANCZOS).convert("RGB").save(dest, optimize=True)


LOCALES = {"hi": "hi-IN", "mr": "mr-IN", "bn": "bn-BD", "ta": "ta-IN", "te": "te-IN", "kn": "kn-IN"}


def main():
    """CAPTURES_DIR [LANG [OTHERS]]: English goes to store/, another language to store/<locale>/ (hi -> store/hi-IN/).
    OTHERS: where the other languages' captures are, with {} for the code (default: caps_{} beside CAPTURES_DIR)."""
    global LANG
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    src = sys.argv[1]
    LANG = sys.argv[2] if len(sys.argv) > 2 else "en"
    screens, words, out = SCREENS, FEATURE_EN, OUT
    if LANG != "en":
        with open(os.path.join(ROOT, "tools", "store_captions.json"), encoding="utf-8") as f:
            cap = json.load(f)[LANG]
        screens = [(name, h, sub) for (name, _, _), (h, sub) in zip(SCREENS, cap["screens"])]
        words, out = cap["feature"], os.path.join(OUT, LOCALES[LANG])
    os.makedirs(os.path.join(out, "phone"), exist_ok=True)
    for old in glob.glob(os.path.join(out, "phone", "*.png")):
        os.remove(old)
    others = sys.argv[3] if len(sys.argv) > 3 else os.path.join(os.path.dirname(os.path.abspath(src)), "caps_{}")
    size = headline_size(screens)
    for i, (name, head, sub) in enumerate(screens, 1):
        dest = os.path.join(out, "phone", f"{i:02d}-{NAMES[i - 1]}.png")
        if name == "languages":
            raws = [Image.open(os.path.join(src if c == LANG else others.format(c), "10_home.png")) for c in LANG_PHONES[LANG]]
            languages_screenshot(raws, head, sub, dest, size, LANG)
        elif isinstance(name, tuple):
            store_screenshot([Image.open(os.path.join(src, n + ".png")) for n in name], head, sub, dest, size)
        else:
            store_screenshot(Image.open(os.path.join(src, name + ".png")), head, sub, dest, size)
        print("wrote", os.path.relpath(dest, ROOT))
    dest = os.path.join(out, "play-feature-graphic-1024x500.png")
    feature_graphic(Image.open(os.path.join(src, "10_home.png")), dest, words)
    print("wrote", os.path.relpath(dest, ROOT))


if __name__ == "__main__":
    main()
