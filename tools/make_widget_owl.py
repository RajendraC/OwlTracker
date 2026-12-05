"""The widget's moving owl: frames of the app's own owl (Owl.kt, through tools/owlsvg.py) as PNGs, and the animation lists
the home screen plays. 2.4: the owl acts out its mood (tools/owlmood.py: proud, happy, calm, anxious, worried, sad,
angry) in a loop, and hops when you add (1.9.53); the weather (rain, dozing, waking) is gone.
Run: python3 tools/make_widget_owl.py (needs rsvg-convert and Pillow). Writes res/drawable-nodpi/wowl_*.png and
res/drawable/widget_owl_*.xml, widget_rain*.  Each owl frame: x 150..1100 and y -26..1044 in the owl's units (MoodOwl's 870 box is x 190..1060, y 174..1044)."""
import os, random, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import owlsvg, owlmood, hashlib
from PIL import Image, ImageDraw, ImageFilter

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "app/src/main/res")
NODPI, DRAW = os.path.join(ROOT, "drawable-nodpi"), os.path.join(ROOT, "drawable")
BOX = (150, -26, 950, 1070)   # wide enough for the "z Z" of sleep
W = 210


def save(im, path):
    # 2.5: a thin cream outline, so the brown owl stands out on a night sky or a dark header (the user, 5 Dec)
    a = im.split()[3]
    ring = a.point(lambda v: 255 if v > 40 else 0).filter(ImageFilter.MaxFilter(5)).filter(ImageFilter.GaussianBlur(0.8))
    halo = Image.new("RGBA", im.size, (255, 244, 226, 0))
    halo.putalpha(ring.point(lambda v: int(v * 0.9)))
    halo.alpha_composite(im)
    # 2.4: a 256-colour palette keeps the ~150 frames small (about a third of full colour)
    halo.quantize(256, method=Image.Quantize.FASTOCTREE).save(path, optimize=True)


def frame(name, act, p):
    im = owlsvg.owl_img(act, p, W, BOX)
    save(im, os.path.join(NODPI, f"wowl_{name}.png"))
    return f"wowl_{name}"


def anim(name, frames, oneshot=False):
    items = "\n".join(f'    <item android:drawable="@drawable/{f}" android:duration="{ms}" />' for f, ms in frames)
    with open(os.path.join(DRAW, f"{name}.xml"), "w") as f:
        f.write(f'<?xml version="1.0" encoding="utf-8"?>\n<!-- Made by tools/make_widget_owl.py: do not edit by hand. -->\n'
                f'<animation-list xmlns:android="http://schemas.android.com/apk/res/android" android:oneshot="{str(oneshot).lower()}">\n{items}\n</animation-list>\n')


rest = frame("rest", "REST", 0)
# A hop and a wave when you add (Owl.kt's HELLO, 1.5 s), once, then sitting still
hop = [frame(f"hop_{i:02d}", "HELLO", i / 19) for i in range(20)]
anim("widget_owl_hop", [(f, 75) for f in hop] + [(rest, 100)], oneshot=True)

# 2.4: each mood as a loop; a frame the same as the one before only lengthens it
count = 1 + len(hop)
loops = {"HOP": [(f, 75) for f in hop] + [(rest, 100)]}
for mood, (loop, n) in owlmood.LOOP.items():
    items, last = [], None
    ms = round(loop * 1000 / n)
    for i in range(n):
        im = owlmood.mood_img(mood, W, BOX, t=i * loop / n)
        h = hashlib.md5(im.tobytes()).hexdigest()
        if h == last:
            items[-1] = (items[-1][0], items[-1][1] + ms); continue
        name = f"wowl_{mood.lower()}_{i:02d}"
        save(im, os.path.join(NODPI, name + ".png"))
        items.append((name, ms)); last = h; count += 1
    anim(f"widget_owl_{mood.lower()}", items)
    loops[mood] = items

# 2.5: the same frames for Home's owl (Compose plays them), as a Kotlin listing
KT = os.path.join(ROOT, "..", "kotlin/com/owl/tracker/ui/components/OwlFrames.kt")
with open(KT, "w") as f:
    f.write("package com.owl.tracker.ui.components\n\nimport com.owl.tracker.R\n\n"
            "/** Made by tools/make_widget_owl.py: do not edit by hand. The widget owl's frames (drawable, ms), for Home's owl. */\n"
            "internal object OwlFrames {\n")
    for k, items in loops.items():
        f.write(f"    val {k} = intArrayOf({', '.join('R.drawable.' + n for n, _ in items)})\n")
        f.write(f"    val {k}_MS = intArrayOf({', '.join(str(ms) for _, ms in items)})\n")
    f.write("}\n")
print("frames:", count)
