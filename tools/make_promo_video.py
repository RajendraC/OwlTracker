"""Builds the Google Play promo video (1920x1080, 30 fps, about 75 s, no sound) from the raw emulator captures, using
the same phone frame and Mango & Cocoa colours as the listing screenshots. 9 Dec 2026: the listing's story. "Money runs
out before the month does?", Home, even the ₹20 chai (small UPI payments banks stop texting about from 1 Jan 2027),
Ask the owl and the coins; then starting out (split a bill, subscriptions, goals) and running a home (household,
bills, Diwali and wedding budgets); then the data staying on the phone, never uploaded, the seven languages, and the
price (7 days free, then ₹99 a year or ₹999 once).

CAPTURES_DIR is a store-screens folder plus 10_home_<code>.png for each language in LANGS.

    python3 tools/make_promo_video.py CAPTURES_DIR OUT.mp4            # full render
    python3 tools/make_promo_video.py CAPTURES_DIR OUT_DIR --preview 2.0,5.1,14.5

Each scene is encoded to its own mp4 (identical settings), then joined without re-encoding.
Upload the result to YouTube (unlisted, ads off) and paste its link into Play Console.
"""
import os
import subprocess
import sys

import numpy as np
from PIL import Image, ImageDraw

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from make_store_assets import (BEZEL, COCOA, COCOA_SOFT, INK, RIM, ROOT, SHADOW, balanced, font, mango, put, tlen,  # noqa: E402
                               play_icon, rounded_mask, tidy_status_bar)

W, H, FPS = 1920, 1080, 30
SW = 430                        # phone screen width in the video
SH = round(2400 * SW / 1080)
PHONE_CX, PHONE_TOP = 1335, 50  # phone centre x and top of the phone body
CAP_X, CAP_W = 210, 700         # caption column

CAPTIONS = {
    "home": ("See where it went", "Every bank, card and UPI spend, sorted for you, down to the last chai."),
    "chai": ("Even the ₹20 chai counts", "From 1 Jan banks stop SMS for ₹500 and less. Your owl reads your UPI apps' payment notifications instead, on your phone."),
    "ask": ("A kind owl, not a lecture", "How am I doing? Can I spend today? Answered from your own numbers."),
    "coins": ("Spot where money slips away", "A stack of coins for each category. Past its budget, the coins turn rose gold."),
    "split": ("Split the bill, not the friendship", "Paid for the gang? Split it in a tap and see who still owes you."),
    "subs": ("Netflix, Spotify, Swiggy One…", "Every subscription in one place, and a heads-up before each renews."),
    "goals": ("Goa trip? New phone? Save for it", "Goals you fill bit by bit, kept apart from what you spend."),
    "house": ("Run the house together", "Share the month's totals with your family by file. Nothing goes online."),
    "bills": ("EMIs, insurance, rent: nothing missed", "What's due this month, and a tick when each one is paid."),
    "events": ("Diwali, weddings, school trips", "A budget for each, without wrecking the month."),
    "private": ("Your data stays with you", "Stored only on your phone, never uploaded to any server. No account, no password."),
    "control": ("You're in full control", "Back up to your own file, delete by bank or by date, or erase it all."),
    "languages": ("In 7 Indian languages", "English, Hindi, Marathi, Bengali, Tamil, Telugu and Kannada. Switch any time."),
}
SECTIONS = {"split": "Starting out", "subs": "Starting out", "goals": "Starting out",
            "house": "Running a home", "bills": "Running a home", "events": "Running a home"}
# Home in each Indian language the app speaks (captures from the store-screens-<code> pre-releases, saved as 10_home_<code>.png)
LANGS = [("hi", "Hindi"), ("mr", "Marathi"), ("bn", "Bengali"), ("ta", "Tamil"), ("te", "Telugu"), ("kn", "Kannada")]
PROMISES = ["Stays on your phone", "Never uploaded", "No account needed"]


def ease(t):  # ease-in-out cubic, t in [0, 1]
    t = min(1.0, max(0.0, t))
    return 4 * t * t * t if t < 0.5 else 1 - (-2 * t + 2) ** 3 / 2


def ease_out(t):
    t = min(1.0, max(0.0, t))
    return 1 - (1 - t) ** 3


def ease_in(t):
    t = min(1.0, max(0.0, t))
    return t * t * t


def ramp(t, a, b):
    """0 before a, 1 after b, linear between."""
    return min(1.0, max(0.0, (t - a) / (b - a)))


ZMAX = 1.7  # the closest the camera comes to the phone


class PhoneBody:
    """A plain modern phone, [sw] px of screen wide, with room around it for its shadow."""

    def __init__(self, sw, pad):
        from PIL import ImageFilter
        sh = round(2400 * sw / 1080)
        bez = max(10, round(sw * 0.028))
        pw, ph = sw + 2 * bez, sh + 2 * bez
        r_out = round(pw * 0.105)
        im = Image.new("RGBA", (pw + 2 * pad, ph + 2 * pad), (0, 0, 0, 0))
        shadow = Image.new("RGBA", im.size, (0, 0, 0, 0))
        drop = round(pad * 0.3)
        ImageDraw.Draw(shadow).rounded_rectangle([pad, pad + drop, pad + pw, pad + ph + drop], radius=r_out, fill=SHADOW + (120,))
        im = Image.alpha_composite(im, shadow.filter(ImageFilter.GaussianBlur(pad * 0.43)))
        body = Image.new("RGBA", (pw, ph), BEZEL + (255,))
        body.putalpha(rounded_mask((pw, ph), r_out))
        im.alpha_composite(body, (pad, pad))
        rim = Image.new("RGBA", (pw * 4, ph * 4), (0, 0, 0, 0))
        ImageDraw.Draw(rim).rounded_rectangle([2, 2, pw * 4 - 3, ph * 4 - 3], radius=r_out * 4, outline=RIM + (255,), width=6)
        im.alpha_composite(rim.resize((pw, ph), Image.LANCZOS), (pad, pad))
        self.im, self.sw, self.sh, self.pad, self.bez = im, sw, sh, pad, bez
        self.mask = rounded_mask((sw, sh), r_out - bez)
        cam = max(6, round(sw * 0.026))
        hole = Image.new("RGBA", (cam * 8, cam * 8), (0, 0, 0, 0))
        ImageDraw.Draw(hole).ellipse([0, 0, cam * 8 - 1, cam * 8 - 1], fill=(10, 8, 6, 255))
        self.hole = hole.resize((cam * 2, cam * 2), Image.LANCZOS)
        self.hole_xy = (pad + bez + sw // 2 - cam, pad + bez + round(sh * 0.0155) - cam)

    def put(self, screen):
        """The phone showing [screen] (any size: it is fitted to the screen)."""
        im = self.im.copy()
        s = screen.convert("RGBA")
        if s.size != (self.sw, self.sh):
            s = s.resize((self.sw, self.sh), Image.LANCZOS)
        s.putalpha(self.mask)
        im.alpha_composite(s, (self.pad + self.bez, self.pad + self.bez))
        im.alpha_composite(self.hole, self.hole_xy)
        return im


class Kit:
    """Everything drawn once: background, phone body, scaled screens, caption and title layers."""

    SCREENS = ["10_home", "10k_nosms_gap", "10m_paynotifs_sheet", "10b_ask_owl", "14_home_ring", "10d_shared_ask", "10e_friends_owe",
               "98c_subscriptions_list", "99b_goals", "99f_house_home", "99g_house_screen", "10j_bill_paid_on", "98a_bills_coming_up",
               "99b1_budgets_events", "99b_event_screen", "02_disclosure", "70_backup", "75b_settings_reset", "01_welcome"] + \
              [f"10_home_{c}" for c, _ in LANGS]

    def __init__(self, src):
        self.bg = mango(W, H)
        self.full = {n: np.asarray(tidy_status_bar(Image.open(os.path.join(src, n + ".png")))) for n in self.SCREENS}
        self.small = {n: self.scale(a) for n, a in self.full.items()}
        self._phone_body()
        self.captions = {k: self._caption(*v) for k, v in CAPTIONS.items()}
        self.brand = self._brand_mark()
        self.title = self._title_card("Money runs out before the month does?")
        self.outro = self._title_card("See where it went. Save for what matters.")
        self.badges = [self._badge(t) for t in PROMISES]
        self.lang_pills = {name: self._badge(name) for _, name in LANGS}
        self.section_pills = {n: self._badge(n) for n in set(SECTIONS.values())}
        self.price = self._line("7 days free, then ₹99 a year or ₹999 once", 44)

    @staticmethod
    def _line(text, size):
        f = font("Bold", size)
        w = int(tlen(ImageDraw.Draw(Image.new("RGBA", (1, 1))), text, f))
        layer = Image.new("RGBA", (w + 4, size + 20), (0, 0, 0, 0))
        put(ImageDraw.Draw(layer), (2, 2), text, f, COCOA_SOFT)
        return layer

    @staticmethod
    def _browser(page, width):
        """[page] in a plain browser window [width] px wide, with a soft shadow."""
        from PIL import ImageFilter
        bar, r, pad = 44, 22, 50
        ph = round(page.height * width / page.width)
        win = Image.new("RGBA", (width, ph + bar), (255, 255, 255, 255))
        d = ImageDraw.Draw(win)
        d.rectangle([0, 0, width, bar], fill=(236, 228, 218, 255))
        for i, c in enumerate([(237, 106, 94), (245, 191, 79), (98, 197, 84)]):
            d.ellipse([18 + i * 26, bar / 2 - 7, 32 + i * 26, bar / 2 + 7], fill=c + (255,))
        d.rounded_rectangle([110, 9, width - 110, bar - 9], radius=13, fill=(255, 255, 255, 255))
        put(d, (128, 12), "owl-tracker-report.html", font("SemiBold", 18), (120, 100, 85))
        win.paste(page.resize((width, ph), Image.LANCZOS), (0, bar))
        win.putalpha(rounded_mask(win.size, r))
        out = Image.new("RGBA", (width + 2 * pad, ph + bar + 2 * pad), (0, 0, 0, 0))
        sh = Image.new("RGBA", out.size, (0, 0, 0, 0))
        ImageDraw.Draw(sh).rounded_rectangle([pad, pad + 18, pad + width, pad + ph + bar + 18], radius=r, fill=SHADOW + (110,))
        out.alpha_composite(sh.filter(ImageFilter.GaussianBlur(24)))
        out.alpha_composite(win, (pad, pad))
        return out

    @staticmethod
    def scale(arr):
        return Image.fromarray(arr).resize((SW, SH), Image.LANCZOS)

    def _phone_body(self):
        self.body_small = PhoneBody(SW, 60)
        self.body_big = PhoneBody(round(SW * ZMAX), round(60 * ZMAX))
        self.pad, self.bez = self.body_small.pad, self.body_small.bez

    def phone(self, screen):
        return self.body_small.put(screen)

    def _caption(self, head, sub):
        layer = Image.new("RGBA", (CAP_W + 40, 460), (0, 0, 0, 0))
        d = ImageDraw.Draw(layer)
        hf, sf = font("ExtraBold", 66), font("SemiBold", 36)
        y = 0
        for ln in balanced(d, head, hf, CAP_W):
            put(d, (0, y), ln, hf, INK)
            y += hf.size + 10
        y += 18
        for ln in balanced(d, sub, sf, CAP_W - 40):
            put(d, (0, y), ln, sf, COCOA_SOFT)
            y += sf.size + 12
        return layer.crop((0, 0, layer.width, y + 10))

    def _brand_mark(self):
        layer = Image.new("RGBA", (420, 80), (0, 0, 0, 0))
        d = ImageDraw.Draw(layer)
        layer.alpha_composite(play_icon(64), (0, 6))
        put(d, (84, 14), "Owl Tracker", font("ExtraBold", 38), INK)
        return layer

    def _title_card(self, line1):
        """The icon, the name and one line; the three promises go under it as badges."""
        layer = Image.new("RGBA", (W, H), (0, 0, 0, 0))
        d = ImageDraw.Draw(layer)
        layer.alpha_composite(play_icon(180), ((W - 180) // 2, 170))
        tf, f1 = font("ExtraBold", 100), font("Bold", 46)
        for text, f, y in (("Owl Tracker", tf, 382), (line1, f1, 526)):
            put(d, ((W - tlen(d, text, f)) / 2, y), text, f, INK)
        return layer

    @staticmethod
    def _badge(text):
        """A cream pill with a cocoa tick and [text]."""
        f = font("ExtraBold", 38)
        tw = tlen(ImageDraw.Draw(Image.new("RGBA", (1, 1))), text, f)
        w, h, k = int(tw) + 130, 84, 3
        big = Image.new("RGBA", (w * k, h * k), (0, 0, 0, 0))
        d = ImageDraw.Draw(big)
        d.rounded_rectangle([0, 0, w * k - 1, h * k - 1], radius=h * k // 2, fill=(255, 248, 238, 245), outline=COCOA + (60,), width=2 * k)
        r = 26 * k
        cx, cy = 48 * k, h * k // 2
        d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=COCOA + (255,))
        d.line([(cx - 11 * k, cy + 1 * k), (cx - 3 * k, cy + 9 * k), (cx + 12 * k, cy - 9 * k)], fill=(255, 210, 110, 255), width=6 * k, joint="curve")
        im = big.resize((w, h), Image.LANCZOS)
        put(ImageDraw.Draw(im), (88, (h - f.size) / 2 - 4), text, f, INK)
        return im


def with_alpha(layer, a):
    if a >= 0.999:
        return layer
    out = layer.copy()
    out.putalpha(out.getchannel("A").point(lambda v: int(v * a)))
    return out


def ripple(screen, x, y, p):
    """A touch ripple at full-resolution screen point (x, y), progress p in [0, 1]."""
    if p <= 0 or p >= 1:
        return screen
    k = SW / 1080
    r = 18 + 42 * ease_out(p)
    a = int(170 * (1 - p))
    over = Image.new("RGBA", screen.size, (0, 0, 0, 0))
    ImageDraw.Draw(over).ellipse([x * k - r, y * k - r, x * k + r, y * k + r], fill=(255, 255, 255, a), outline=COCOA + (min(255, a + 40),), width=2)
    return Image.alpha_composite(screen.convert("RGBA"), over).convert("RGB")


def crossfade(a, b, p):
    return b if p >= 1 else a if p <= 0 else Image.blend(a, b, ease(p))


# ---------- scenes: each returns the frame at local time t ----------

def place(frame, layer, x, y):
    """alpha_composite that also takes layers hanging off the frame's edges."""
    cx, cy = max(0, -x), max(0, -y)
    w, h = min(layer.width, frame.width - x) - cx, min(layer.height, frame.height - y) - cy
    if w > 0 and h > 0:
        frame.alpha_composite(layer.crop((cx, cy, cx + w, cy + h)), (x + cx, y + cy))


def compose(kit, screen, caption=None, cap_alpha=1.0, cap_dy=0.0, old=None, old_alpha=0.0, phone_dy=0.0, brand_alpha=1.0, extra=None,
            zoom=1.0, focus=None, full=None):
    """One frame. With [zoom] above 1, the camera moves in on the phone: [focus] (x, y in capture px) glides towards the
    middle of the frame, and the phone is drawn from [full] (the full-size screen) so it stays sharp."""
    frame = kit.bg.copy()
    if extra is not None:
        frame.alpha_composite(extra)
    if brand_alpha > 0:
        frame.alpha_composite(with_alpha(kit.brand, brand_alpha), (CAP_X, 84))
    for cap, a, dy in ((old, old_alpha, -16 * (1 - old_alpha)), (caption, cap_alpha, cap_dy)):
        if cap is not None and a > 0:
            layer = kit.captions[cap]
            frame.alpha_composite(with_alpha(layer, a), (CAP_X, int(540 - layer.height / 2 + dy)))
    if screen is not None and zoom > 1.001 and focus is not None:
        big = kit.body_big
        ph = big.put(full if full is not None else screen)
        k = zoom / ZMAX
        ph = ph.resize((round(ph.width * k), round(ph.height * k)), Image.LANCZOS)
        u = (zoom - 1) / (ZMAX - 1)
        fx, fy = focus
        # where the focus sits at zoom 1, and where it is heading
        x1 = PHONE_CX - SW / 2 + fx * SW / 1080
        y1 = PHONE_TOP + kit.bez + fy * SW / 1080
        tx, ty = x1 + (PHONE_CX - x1) * u, y1 + (540 - y1) * u
        sw = SW * zoom
        left = tx - (big.pad + big.bez) * k - fx * sw / 1080
        top = ty - (big.pad + big.bez) * k - fy * sw / 1080
        place(frame, ph, round(left), round(top + phone_dy))
    elif screen is not None:
        ph = kit.phone(screen)
        frame.alpha_composite(ph, (PHONE_CX - ph.width // 2, int(PHONE_TOP - kit.pad + phone_dy)))
    return frame


def caption_in(t, start=0.28, length=0.45):
    p = ramp(t, start, start + length)
    return ease_out(p), 22 * (1 - ease_out(p))


def badges_layer(kit, t, starts, y0=650):
    """The three promises, side by side under the title, each rising in from its start time."""
    gap = 26
    total = sum(b.width for b in kit.badges) + gap * (len(kit.badges) - 1)
    layer = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    x = (W - total) // 2
    for b, s0 in zip(kit.badges, starts):
        a = ease_out(ramp(t, s0, s0 + 0.45))
        if a > 0:
            layer.alpha_composite(with_alpha(b, a), (x, int(y0 + 30 * (1 - a))))
        x += b.width + gap
    return layer


def scene_intro(kit, t):
    a = ease_out(ramp(t, 0.1, 0.9))
    frame = kit.bg.copy()
    frame.alpha_composite(with_alpha(kit.title, a), (0, int(26 * (1 - a))))
    frame.alpha_composite(badges_layer(kit, t, [1.1, 1.6, 2.1]))
    return frame


def scene_internet(kit, t):
    """The welcome screen comes up; the camera moves in on "No internet permission"."""
    out = 1 - ease(ramp(t, 0.0, 0.35))
    extra = None
    if out > 0:
        extra = with_alpha(kit.title, out)
        extra.alpha_composite(with_alpha(badges_layer(kit, 9, [0, 0, 0]), out))
    slide = ease_out(ramp(t, 0.2, 1.1))
    ca, cdy = caption_in(t, 0.6, 0.5)
    z = 1.0  # 2.8: the festive welcome is shown whole (its promises sit below the doorway and languages)
    full = None
    return compose(kit, kit.small["01_welcome"], "internet", ca, cdy, phone_dy=(1 - slide) * 1100,
                   brand_alpha=ease(ramp(t, 0.6, 1.1)), extra=extra, zoom=z, focus=(540, 1040), full=full)


def scene_account(kit, t):
    """No sign-in: a tap on Get started goes straight in."""
    before = ripple(kit.small["01_welcome"], 540, 2083, ramp(t, 0.9, 1.4))
    p = ramp(t, 1.25, 1.75)
    ca, cdy = caption_in(t)
    return compose(kit, crossfade(before, kit.small["02_disclosure"], p), "account", ca, cdy, old="internet",
                   old_alpha=1 - ease(ramp(t, 0, 0.25)))


def switch(kit, t, prev_screen, screen, prev_cap, cap):
    p = ramp(t, 0.0, 0.5)
    ca, cdy = caption_in(t)
    return compose(kit, crossfade(prev_screen, screen, p), cap, ca, cdy, old=prev_cap, old_alpha=1 - ease(ramp(t, 0, 0.25)))


def scene_control(kit, t):
    """Backup & restore, then Settings' delete and reset."""
    s = kit.small
    screen = crossfade(s["70_backup"], s["75b_settings_reset"], ramp(t, 2.7, 3.2))
    if t < 0.5:
        screen = crossfade(s["05_import_done"], s["70_backup"], ramp(t, 0.0, 0.5))
    ca, cdy = caption_in(t)
    return compose(kit, screen, "control", ca, cdy, old="phone", old_alpha=1 - ease(ramp(t, 0, 0.25)))


def scene_paid(kit, t):
    """Paid by, then the first card opened into what it was used for."""
    s = kit.small
    if t < 0.5:
        screen = crossfade(s["13d2_home_category_calendar"], s["15g_home_paid_by"], ramp(t, 0.0, 0.5))
    else:
        screen = crossfade(ripple(s["15g_home_paid_by"], PAID_ROW[0], PAID_ROW[1], ramp(t, 2.1, 2.6)), s["15i_home_paid_by_open"], ramp(t, 2.45, 2.95))
    ca, cdy = caption_in(t)
    return compose(kit, screen, "paid", ca, cdy, old="calendar", old_alpha=1 - ease(ramp(t, 0, 0.25)))


def scene_review(kit, t):
    """Move to Groceries: Review and choose opens the list, and one payment is sent to Medicines instead."""
    s = kit.small
    if t < 0.5:
        screen = crossfade(s["15i_home_paid_by_open"], s["34c_one_or_all"], ramp(t, 0.0, 0.5))
    elif t < 2.2:
        screen = crossfade(ripple(s["34c_one_or_all"], *REVIEW_LINK, ramp(t, 1.2, 1.7)), s["34d_review_list"], ramp(t, 1.6, 2.1))
    else:
        screen = crossfade(ripple(s["34d_review_list"], *REVIEW_CHIP, ramp(t, 2.9, 3.4)), s["34f_review_changed"], ramp(t, 3.4, 3.9))
    ca, cdy = caption_in(t)
    return compose(kit, screen, "review", ca, cdy, old="paid", old_alpha=1 - ease(ramp(t, 0, 0.25)))


REVIEW_LINK = (360, 1274)  # "Review and choose" in 34c_one_or_all
REVIEW_CHIP = (480, 962)   # the first payment's "→ Groceries" chip in 34d_review_list
SHARE_BTN = (790, 2228)    # Share in 57_share_report


def scene_share(kit, t):
    """The Share sheet; Share is tapped, the phone steps aside and the report opens in a browser."""
    s = kit.small
    screen = crossfade(s["50_reports_top"], s["57_share_report"], ramp(t, 0.0, 0.5))
    screen = ripple(screen, *SHARE_BTN, ramp(t, 1.9, 2.4))
    away = ease_in(ramp(t, 2.4, 3.1))
    win_a = ease_out(ramp(t, 2.8, 3.6))
    extra = None
    if win_a > 0:
        extra = Image.new("RGBA", (W, H), (0, 0, 0, 0))
        w = kit.window
        extra.alpha_composite(with_alpha(w, win_a), (1370 - w.width // 2, int(540 - w.height / 2 + 60 * (1 - win_a))))
    ca, cdy = caption_in(t)
    return compose(kit, screen if away < 0.999 else None, "share", ca, cdy, old="reports", old_alpha=1 - ease(ramp(t, 0, 0.25)),
                   phone_dy=away * 1150, extra=extra)


PAID_ROW = (540, 1110)  # the first card's row in 15g_home_paid_by


def zoom_at(t, t_in, t_out, z):
    """The camera's zoom: in from t_in (over 0.8 s), out again from t_out (over 0.7 s)."""
    return 1 + (z - 1) * ease(ramp(t, t_in, t_in + 0.8)) * (1 - ease(ramp(t, t_out, t_out + 0.7)))


LANG_HOLD, LANG_STEP = 1.7, 0.9


def scene_languages(kit, t):
    """The welcome screen's language buttons, then Home in each language in turn, its name in a pill by the caption."""
    s = kit.small
    if t < LANG_HOLD:
        screen = crossfade(s["10b_ask_owl"], s["01_welcome"], ramp(t, 0.0, 0.5))
        name = None
    else:
        k = int((t - LANG_HOLD) // LANG_STEP)
        k = min(k, len(LANGS) - 1)
        prev = s["01_welcome"] if k == 0 else s[f"10_home_{LANGS[k - 1][0]}"]
        local = t - LANG_HOLD - k * LANG_STEP
        screen = crossfade(prev, s[f"10_home_{LANGS[k][0]}"], ramp(local, 0.0, 0.35))
        # the name changes halfway through the crossfade, with the screen
        name = LANGS[k][1] if local >= 0.18 or k == 0 else LANGS[k - 1][1]
    extra = None
    if name is not None:
        pill = kit.lang_pills[name]
        extra = Image.new("RGBA", (W, H), (0, 0, 0, 0))
        extra.alpha_composite(pill, (CAP_X, 760))
    ca, cdy = caption_in(t)
    return compose(kit, screen, "languages", ca, cdy, old="ask", old_alpha=1 - ease(ramp(t, 0, 0.25)), extra=extra)


def section_layer(kit, cap, a):
    """"Starting out" / "Running a home" above the caption, for the scenes in [SECTIONS]."""
    name = SECTIONS.get(cap)
    if name is None or a <= 0:
        return None
    pill = kit.section_pills[name]
    layer = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    top = int(540 - kit.captions[cap].height / 2) - pill.height - 26
    layer.alpha_composite(with_alpha(pill, a), (CAP_X, top))
    return layer


def show(kit, t, prev, a, b, prev_cap, cap, swap=2.5):
    """[a] comes in from [prev]; with [b], it changes to [b] at [swap] s. The caption, and its section pill if any."""
    s = kit.small
    screen = crossfade(s[prev], s[a], ramp(t, 0.0, 0.5))
    if b is not None:
        screen = crossfade(screen, s[b], ramp(t, swap, swap + 0.5))
    ca, cdy = caption_in(t)
    same = SECTIONS.get(prev_cap) == SECTIONS.get(cap)
    extra = section_layer(kit, cap, 1.0 if same else ca)
    return compose(kit, screen, cap, ca, cdy, old=prev_cap, old_alpha=1 - ease(ramp(t, 0, 0.25)), extra=extra)


def scene_open(kit, t):
    """The title and promises go; Home rises in."""
    out = 1 - ease(ramp(t, 0.0, 0.35))
    extra = None
    if out > 0:
        extra = with_alpha(kit.title, out)
        extra.alpha_composite(with_alpha(badges_layer(kit, 9, [0, 0, 0]), out))
    slide = ease_out(ramp(t, 0.2, 1.1))
    ca, cdy = caption_in(t, 0.6, 0.5)
    return compose(kit, kit.small["10_home"], "home", ca, cdy, phone_dy=(1 - slide) * 1100, brand_alpha=ease(ramp(t, 0.6, 1.1)), extra=extra)


def scene_langs(kit, t):
    """Home in each language in turn, its name in a pill under the caption."""
    s = kit.small
    if t < LANG_HOLD:
        screen = crossfade(s["75b_settings_reset"], s["01_welcome"], ramp(t, 0.0, 0.5))
        name = None
    else:
        k = min(int((t - LANG_HOLD) // LANG_STEP), len(LANGS) - 1)
        prev = s["01_welcome"] if k == 0 else s[f"10_home_{LANGS[k - 1][0]}"]
        local = t - LANG_HOLD - k * LANG_STEP
        screen = crossfade(prev, s[f"10_home_{LANGS[k][0]}"], ramp(local, 0.0, 0.35))
        name = LANGS[k][1] if local >= 0.18 or k == 0 else LANGS[k - 1][1]
    extra = None
    if name is not None:
        extra = Image.new("RGBA", (W, H), (0, 0, 0, 0))
        extra.alpha_composite(kit.lang_pills[name], (CAP_X, 760))
    ca, cdy = caption_in(t)
    return compose(kit, screen, "languages", ca, cdy, old="control", old_alpha=1 - ease(ramp(t, 0, 0.25)), extra=extra)


def scene_outro(kit, t):
    """Home in the last language and the caption fade; the name, the three promises and the price."""
    fade = 1 - ease(ramp(t, 0.0, 0.5))
    a = ease_out(ramp(t, 0.5, 1.3))
    frame = kit.bg.copy()
    if fade > 0:
        ph = kit.phone(kit.small[f"10_home_{LANGS[-1][0]}"])
        frame.alpha_composite(with_alpha(ph, fade), (PHONE_CX - ph.width // 2, int(PHONE_TOP - kit.pad + 400 * (1 - fade))))
        frame.alpha_composite(with_alpha(kit.captions["languages"], fade), (CAP_X, int(540 - kit.captions["languages"].height / 2)))
        frame.alpha_composite(with_alpha(kit.brand, fade), (CAP_X, 84))
    frame.alpha_composite(with_alpha(kit.outro, a), (0, int(26 * (1 - a))))
    frame.alpha_composite(badges_layer(kit, t, [1.3, 1.7, 2.1]))
    pa = ease_out(ramp(t, 2.6, 3.1))
    if pa > 0:
        frame.alpha_composite(with_alpha(kit.price, pa), ((W - kit.price.width) // 2, int(800 + 20 * (1 - pa))))
    return frame


def scenes(kit):
    return [
        ("01-intro", 4.2, lambda t: scene_intro(kit, t)),
        ("02-home", 4.6, lambda t: scene_open(kit, t)),
        ("03-chai", 6.4, lambda t: show(kit, t, "10_home", "10k_nosms_gap", "10m_paynotifs_sheet", "home", "chai", swap=3.2)),
        ("04-ask", 4.4, lambda t: show(kit, t, "10m_paynotifs_sheet", "10b_ask_owl", None, "chai", "ask")),
        ("05-coins", 4.4, lambda t: show(kit, t, "10b_ask_owl", "14_home_ring", None, "ask", "coins")),
        ("06-split", 5.4, lambda t: show(kit, t, "14_home_ring", "10d_shared_ask", "10e_friends_owe", "coins", "split")),
        ("07-subs", 4.4, lambda t: show(kit, t, "10e_friends_owe", "98c_subscriptions_list", None, "split", "subs")),
        ("08-goals", 4.4, lambda t: show(kit, t, "98c_subscriptions_list", "99b_goals", None, "subs", "goals")),
        ("09-house", 5.4, lambda t: show(kit, t, "99b_goals", "99f_house_home", "99g_house_screen", "goals", "house")),
        ("10-bills", 5.4, lambda t: show(kit, t, "99g_house_screen", "10j_bill_paid_on", "98a_bills_coming_up", "house", "bills")),
        ("11-events", 5.4, lambda t: show(kit, t, "98a_bills_coming_up", "99b1_budgets_events", "99b_event_screen", "bills", "events")),
        ("12-private", 4.8, lambda t: show(kit, t, "99b_event_screen", "02_disclosure", None, "events", "private")),
        ("13-control", 5.0, lambda t: show(kit, t, "02_disclosure", "70_backup", "75b_settings_reset", "private", "control")),
        ("14-languages", LANG_HOLD + LANG_STEP * len(LANGS) + 0.5, lambda t: scene_langs(kit, t)),
        ("15-outro", 6.0, lambda t: scene_outro(kit, t)),
    ]


def frame_at(sc, T):
    t0 = 0.0
    for name, dur, fn in sc:
        if T < t0 + dur:
            return fn(T - t0)
        t0 += dur
    return sc[-1][2](sc[-1][1] - 1 / FPS)


def render(sc, out, workdir):
    os.makedirs(workdir, exist_ok=True)
    parts = []
    for name, dur, fn in sc:
        tmp, final = os.path.join(workdir, name + ".part.mp4"), os.path.join(workdir, name + ".mp4")
        enc = subprocess.Popen(["ffmpeg", "-y", "-loglevel", "error", "-f", "rawvideo", "-pix_fmt", "rgb24", "-s", f"{W}x{H}",
                                "-r", str(FPS), "-i", "-", "-c:v", "libx264", "-crf", "18", "-preset", "veryfast",
                                "-pix_fmt", "yuv420p", "-r", str(FPS), tmp], stdin=subprocess.PIPE)
        for i in range(round(dur * FPS)):
            enc.stdin.write(fn(i / FPS).convert("RGB").tobytes())
        enc.stdin.close()
        if enc.wait() != 0:
            sys.exit(f"ffmpeg failed on {name}")
        os.replace(tmp, final)
        parts.append(final)
        print("scene", name, "done", flush=True)
    lst = os.path.join(workdir, "parts.txt")
    with open(lst, "w") as f:
        f.writelines(f"file '{os.path.abspath(p)}'\n" for p in parts)
    tmp = out[:-4] + ".part.mp4"
    subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-f", "concat", "-safe", "0", "-i", lst, "-c", "copy",
                    "-movflags", "+faststart", tmp], check=True)
    os.replace(tmp, out)


def main():
    if len(sys.argv) < 3:
        sys.exit(__doc__)
    kit = Kit(sys.argv[1])
    sc = scenes(kit)
    if "--preview" in sys.argv:
        os.makedirs(sys.argv[2], exist_ok=True)
        for T in sys.argv[sys.argv.index("--preview") + 1].split(","):
            path = os.path.join(sys.argv[2], f"frame-{float(T):05.2f}.png")
            frame_at(sc, float(T)).convert("RGB").save(path)
            print("wrote", path)
        return
    out = sys.argv[2]
    render(sc, out, os.path.join(os.path.dirname(os.path.abspath(out)) or ".", "promo-scenes"))
    print("total", sum(d for _, d, _ in sc), "s ->", out)


if __name__ == "__main__":
    main()
