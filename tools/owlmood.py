"""2.4: the widget owl's moods. The app's owl (Owl.kt's paths through owlsvg.py), acting out a mood in a loop: PROUD, HAPPY,
CALM, ANXIOUS, WORRIED, SAD, ANGRY. Each mood's motions repeat within its LOOP seconds, so its frames play without a seam."""
import io, subprocess
from PIL import Image
import os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from owlsvg import P, DARK, MID, LIGHT, PALE, BELLY, MANGO, EL_X, ER_X, E_Y, E_R
TEAR, SPARK, RED = "#6FB7E8", "#FFB21A", "#E5533D"

import math
def _ph(t, per, d=0.0): return ((t - d) % per) / per
def _wave(t, per): return math.sin(2 * math.pi * t / per)

def svg(m, box=(140, 40, 970, 1000), t=None):
    ty, sx, sy, head, droop, tx = 0, 1, 1, 0, 0, 0
    A = t is not None
    blink = 0.0
    if A:
        from owlsvg import kf
        def blinks(per, off=0.0):
            p = _ph(t, per, off); return kf(p, (0, 0), (.04, 1), (.09, 0), (1, 0))
    if m in ("SAD",): ty, sx, sy, droop = 16, 1.03, .96, 22
    if m == "CRYING": ty, sx, sy, droop = 18, 1.04, .95, 22
    if m == "WORRIED": head = -6
    if m == "CURIOUS": head = -8
    if m == "CHEERING": ty = -30
    if m == "ANGRY": droop = -14
    if m == "CALM": sy, sx = .99, 1.01
    tear = sweat = steam = spark = qa = 1.0; wave_a = None; dart = 0
    if A:
        from owlsvg import kf
        b = lambda per, off=0.0: kf(_ph(t, per, off), (0, 0), (.04, 1), (.09, 0), (1, 0))
        if m == "PROUD":
            p = _ph(t, .9); ty += -40 * kf(p, (0, 0), (.5, 1), (1, 0)); wave_a = -14 + 30 * _wave(t, .9)
            spark = .3 + .7 * abs(_wave(t, 1.2))
        if m == "HAPPY":
            sy = 1 - .02 * _wave(t, 1.6); sx = 2 - sy; blink = b(3.2, 1.0)
        if m == "CALM":
            sy = 1 - .015 * _wave(t, 4.0); sx = 2 - sy; blink = b(4.0, 1.5) * .6
        if m == "ANXIOUS":
            tx = 4 * math.sin(2 * math.pi * t / .14); dart = -1 if _ph(t, 1.4) < .5 else 1
            sweat = _ph(t, 1.4)
        if m == "WORRIED":
            head = -6 - 6 * kf(_ph(t, 3.0), (0, 0), (.3, 1), (.7, 1), (1, 0))
            qa = kf(_ph(t, 3.0), (0, 0), (.2, 0), (.35, 1), (.85, 1), (1, 0)); blink = b(3.0, 2.2)
        if m == "SAD":
            ty += 6 * _wave(t, 3.2); tear = _ph(t, 1.6)
        if m == "ANGRY":
            tx = 3 * math.sin(2 * math.pi * t / .12) if _ph(t, 1.5) < .45 else 0
            steam = _ph(t, 1.5)
    o = [f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="{box[0]} {box[1]} {box[2]} {box[3]}"><defs>',
         f'<linearGradient id="wg" gradientUnits="userSpaceOnUse" x1="345" y1="565" x2="650" y2="965"><stop offset="0" stop-color="{LIGHT}"/><stop offset="1" stop-color="{MID}"/></linearGradient>',
         f'<clipPath id="cl"><circle cx="{EL_X}" cy="{E_Y}" r="{E_R}"/></clipPath><clipPath id="cr"><circle cx="{ER_X}" cy="{E_Y}" r="{E_R}"/></clipPath></defs>',
         f'<ellipse cx="630" cy="970" rx="160" ry="20" fill="{DARK}" fill-opacity=".18"/>',
         f'<g transform="translate({tx} {ty}) translate(625 968) scale({sx} {sy}) translate(-625 -968)">']
    for n, c in (("body", DARK), ("belly", BELLY), ("bellyShade", PALE), ("feet", DARK)):
        o.append(f'<path d="{P[n]}" fill="{c}"/>')
    o.append(f'<path d="{P["wing"]}" fill="url(#wg)"/><path d="{P["wingIn1"]}" fill="{DARK}"/><path d="{P["wingIn2"]}" fill="{DARK}"/>')
    if m in ("CHEERING", "PROUD"):
        a = -14 if m == "CHEERING" else 0
        if wave_a is not None: a = wave_a
        o.append(f'<g transform="rotate({a} 830 610)"><path d="{P["wave"]}" fill="{DARK}"/><path d="{P["waveLine"]}" fill="none" stroke="{MID}" stroke-width="14" stroke-linecap="round"/></g>')
    if m == "WORRIED":
        o.append(f'<path d="{P["chin"]}" fill="{DARK}"/><path d="{P["chinLine"]}" fill="none" stroke="{MID}" stroke-width="14" stroke-linecap="round"/>')
    o.append(f'<g transform="rotate({head} 625 540)">')
    o.append(f'<path d="{P["tuftL"]}" fill="{DARK}" transform="rotate({-droop} 480 290)"/><path d="{P["tuftR"]}" fill="{DARK}" transform="rotate({droop} 770 290)"/>')
    o.append(f'<path d="{P["head"]}" fill="{DARK}"/>')
    px = py = 0; pr = 52
    if m == "WORRIED": px, py = -14, -16
    if m == "CURIOUS": px = 26
    if m in ("SAD", "CRYING"): py = 18
    if m == "ANXIOUS": px, py, pr = 24 * (dart or 1), -6, 38
    if m == "ANGRY": py = 8
    for cx, left, cid in ((EL_X, True, "cl"), (ER_X, False, "cr")):
        o.append(f'<circle cx="{cx}" cy="{E_Y}" r="{E_R}" fill="#fff"/>')
        if m in ("CHEERING", "PROUD"):
            o.append(f'<path d="M{cx-48} {E_Y+12} Q{cx} {E_Y-38} {cx+48} {E_Y+12}" fill="none" stroke="{DARK}" stroke-width="18" stroke-linecap="round"/>')
            continue
        o.append(f'<circle cx="{cx+px}" cy="{E_Y+py}" r="{pr}" fill="{DARK}"/><circle cx="{cx+px+16}" cy="{E_Y+py-18}" r="{pr*.31:.0f}" fill="#fff"/>')
        lid = None
        if blink > .01:
            o.append(f'<g clip-path="url(#{cid})"><rect x="{cx-110}" y="{E_Y-110}" width="220" height="{6 + 208 * blink}" fill="{DARK}"/></g>')
        if m in ("SAD", "CRYING"):
            lid = (-6, 30) if left else (30, -6)    # (y at right edge, y at left edge) offsets
            lid = (lid[0], lid[1])
            o.append(f'<g clip-path="url(#{cid})"><path d="M{cx-110} {E_Y-110} L{cx+110} {E_Y-110} L{cx+110} {E_Y+lid[0]} L{cx-110} {E_Y+lid[1]} Z" fill="{DARK}"/></g>')
        elif m in ("UPSET", "WORRIED"):
            r, l = (-40, -20) if left else (-20, -40)
            o.append(f'<g clip-path="url(#{cid})"><path d="M{cx-110} {E_Y-110} L{cx+110} {E_Y-110} L{cx+110} {E_Y+r} L{cx-110} {E_Y+l} Z" fill="{DARK}"/></g>')
        elif m == "ANGRY":   # lids low at the inner side: a frown
            r, l = (-2, -62) if left else (-62, -2)
            o.append(f'<g clip-path="url(#{cid})"><path d="M{cx-110} {E_Y-110} L{cx+110} {E_Y-110} L{cx+110} {E_Y+r} L{cx-110} {E_Y+l} Z" fill="{DARK}"/></g>')
        elif m == "CALM":    # relaxed half-lids
            o.append(f'<g clip-path="url(#{cid})"><rect x="{cx-110}" y="{E_Y-110}" width="220" height="{110-48}" fill="{DARK}"/></g>')
    o.append(f'<path d="{P["brow"]}" fill="{DARK}"/><path d="{P["beak"]}" fill="{MANGO}"/>')
    if m in ("HAPPY", "CHEERING", "PROUD", "CALM"):
        for x in (440, 815): o.append(f'<ellipse cx="{x}" cy="513" rx="34" ry="13" fill="#FF7A6B" fill-opacity="{.22 if m=="CALM" else .35}"/>')
    if m == "ANGRY":
        for x in (440, 815): o.append(f'<ellipse cx="{x}" cy="513" rx="40" ry="16" fill="{RED}" fill-opacity=".55"/>')
    o.append('</g>')
    if m == "SAD": o.append(f'<path transform="translate(470 {545 + 90 * (tear if A else .15)}) scale(.6)" d="{P["drop"]}" fill="{TEAR}" fill-opacity="{1 - tear if A else 1}"/>')
    if m == "CRYING":
        for x, y in ((470, 545), (785, 590)): o.append(f'<path transform="translate({x} {y}) scale(.6)" d="{P["drop"]}" fill="{TEAR}"/>')
    if m in ("UPSET", "ANXIOUS"):
        q = sweat if A else 0
        o.append(f'<path transform="translate(900 {333 + 80 * q})" d="{P["drop"]}" fill="{TEAR}" fill-opacity="{min(1, 4 * (1 - q)) if A else 1}"/>')
    o.append('</g>')
    if m in ("CHEERING", "PROUD"):
        for i, (x, y, s) in enumerate(((330, 330, 1), (980, 250, .8))):
            k = spark if i == 0 else (1.3 - spark)
            o.append(f'<path transform="translate({x} {y}) scale({s * k:.2f})" d="{P["star"]}" fill="{SPARK}"/>')
    if m in ("WORRIED", "CURIOUS"):
        o.append(f'<g opacity="{qa:.2f}"><path d="{P["question"]}" fill="none" stroke="{MID}" stroke-width="34" stroke-linecap="round"/><circle cx="930" cy="350" r="20" fill="{MID}"/></g>')
    if m == "ANXIOUS":   # little shiver marks either side
        for x, d in ((300, -1), (960, 1)):
            for k in range(3): o.append(f'<path d="M{x + d*k*26} {560+k*40} q{d*18} 14 0 28" fill="none" stroke="{MID}" stroke-width="12" stroke-linecap="round"/>')
    if m == "ANGRY":     # steam puffs
        for side in (-1, 1):
            for k in range(3):
                q = ((steam if A else .5) + k / 3) % 1
                x = 630 + side * (270 + 40 * q); y = 250 - 150 * q; r = 18 + 26 * q
                o.append(f'<circle cx="{x:.0f}" cy="{y:.0f}" r="{r:.0f}" fill="#D8CEC8" fill-opacity="{.85 * (1 - q):.2f}"/>')
    if m == "CALM":
        o.append(f'<path d="M930 300 q30 -30 60 0" fill="none" stroke="{MID}" stroke-width="12" stroke-linecap="round" stroke-opacity=".6"/>')
    o.append('</svg>')
    return "".join(o)

def mood_img(m, w=300, box=(140, 40, 970, 1000), t=None):
    h = int(w * box[3] / box[2])
    png = subprocess.run(["rsvg-convert", "-w", str(w), "-h", str(h)], input=svg(m, box, t).encode(), capture_output=True, check=True).stdout
    return Image.open(io.BytesIO(png)).convert("RGBA")

LOOP = {"PROUD": (1.8, 18), "HAPPY": (3.2, 24), "CALM": (4.0, 25), "ANXIOUS": (1.4, 14), "WORRIED": (3.0, 25), "SAD": (3.2, 20), "ANGRY": (1.5, 15)}

if __name__ == "__main__":
    ms = ["PROUD", "CALM", "HAPPY", "ANXIOUS", "WORRIED", "SAD", "ANGRY", "CRYING"]
    S = Image.new("RGBA", (len(ms) * 260, 300), (255, 255, 255, 255))
    for i, m in enumerate(ms): S.alpha_composite(mood_img(m, 240, (100, 100, 1050, 950)), (i * 260 + 10, 20))
    S.save("moods_strip.png")
