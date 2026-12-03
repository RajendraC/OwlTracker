"""The widget's moving owl (1.9.53): frames of the app's own owl (Owl.kt, through tools/owlsvg.py) as PNGs, and the
animation lists the home screen plays (blink, asleep, a hop when you add, waking up), plus falling rain.
Run: python3 tools/make_widget_owl.py (needs rsvg-convert and Pillow). Writes res/drawable-nodpi/wowl_*.png and
res/drawable/widget_owl_*.xml, widget_rain*.  Each owl frame: x 150..1100 and y -26..1044 in the owl's units (MoodOwl's 870 box is x 190..1060, y 174..1044)."""
import os, random, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import owlsvg
from PIL import Image, ImageDraw

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "app/src/main/res")
NODPI, DRAW = os.path.join(ROOT, "drawable-nodpi"), os.path.join(ROOT, "drawable")
BOX = (150, -26, 950, 1070)   # wide enough for the "z Z" of sleep
W = 210


def frame(name, act, p):
    im = owlsvg.owl_img(act, p, W, BOX)
    im.save(os.path.join(NODPI, f"wowl_{name}.png"), optimize=True)
    return f"wowl_{name}"


def anim(name, frames, oneshot=False):
    items = "\n".join(f'    <item android:drawable="@drawable/{f}" android:duration="{ms}" />' for f, ms in frames)
    with open(os.path.join(DRAW, f"{name}.xml"), "w") as f:
        f.write(f'<?xml version="1.0" encoding="utf-8"?>\n<!-- Made by tools/make_widget_owl.py: do not edit by hand. -->\n'
                f'<animation-list xmlns:android="http://schemas.android.com/apk/res/android" android:oneshot="{str(oneshot).lower()}">\n{items}\n</animation-list>\n')


rest, half, shut = frame("rest", "LID", 0), frame("half", "LID", .5), frame("shut", "LID", 1)
# Blinks now and then: the app's double blink, about every five seconds
anim("widget_owl_blink", [(rest, 4600), (half, 40), (shut, 90), (half, 40), (rest, 260), (half, 40), (shut, 90), (half, 40)])
# Asleep (owl hours): eyes shut, "z Z" drifting up, then a pause
sleep = [frame(f"sleep_{i}", "SLEEP", i / 9) for i in range(10)]
anim("widget_owl_sleep", [(sleep[0], 1400)] + [(f, 170) for f in sleep[1:]])
# A hop and a wave when you add (Owl.kt's HELLO, 1.5 s), once, then sitting still
hop = [frame(f"hop_{i:02d}", "HELLO", i / 19) for i in range(20)]
anim("widget_owl_hop", [(f, 75) for f in hop] + [(rest, 100)], oneshot=True)
# Waking up in the evening (Owl.kt's WAKE_UP, 1.5 s), once
wake = [frame(f"wake_{i:02d}", "WAKE_UP", i / 14) for i in range(15)]
anim("widget_owl_wake", [(wake[0], 500)] + [(f, 100) for f in wake[1:]] + [(rest, 100)], oneshot=True)

# Rain falling over the sky: six frames that loop without a seam
RW, RH, N = 640, 300, 6
random.seed(7)
drops = [(random.uniform(0, RW), random.uniform(0, 1)) for _ in range(40)]
names = []
for i in range(N):
    im = Image.new("RGBA", (RW, RH), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    for x, ph in drops:
        y = ((ph + i / N) % 1.0) * (RH + 30) - 24
        d.line((x, y, x - 2, y + 16), fill=(141, 189, 230, 200), width=3)
    n = f"wrain_{i}"
    im.save(os.path.join(NODPI, n + ".png"), optimize=True)
    names.append(n)
anim("widget_rain", [(n, 90) for n in names])
print("frames:", 3 + len(sleep) + len(hop) + len(wake) + N)
