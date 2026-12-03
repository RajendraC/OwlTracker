"""The app's owl (Owl.kt drawLaunchOwl), drawn as SVG from the same paths, colours and keyframes; rendered with rsvg-convert."""
import re, subprocess, io, math
from PIL import Image
import os
SRC = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "app/src/main/kotlin/com/owl/tracker/ui/components/Owl.kt")).read()
P = dict(re.findall(r'val (\w+) = svg\("([^"]+)"\)', SRC))
DARK, MID, LIGHT, PALE, BELLY, MANGO = "#5A2F14", "#A8612D", "#E2A86C", "#F5D9B4", "#FFF4E2", "#FF9A1F"
EL_X, ER_X, E_Y, E_R = 520, 735, 415, 104

def smooth(x):
    t = max(0, min(1, x)); return t * t * (3 - 2 * t)

def kf(p, *fr):
    if p <= fr[0][0]: return fr[0][1]
    for i in range(1, len(fr)):
        t1, v1 = fr[i]
        if p <= t1:
            t0, v0 = fr[i - 1]; return v0 + (v1 - v0) * smooth((p - t0) / max(t1 - t0, 1e-4))
    return fr[-1][1]

def svg(act="REST", p=0.0, box=(140, 40, 970, 1000)):
    lidL = lidR = px = py = head = tuft = ty = 0.0; sy = 1.0
    if act == "BLINK":
        lidL = kf(p, (0, 0), (.22, 0), (.3, 1), (.4, 0), (.52, 0), (.6, 1), (.7, 0), (1, 0)); lidR = lidL
    elif act == "WAKE_UP":
        lidL = kf(p, (0, 1), (.45, 1), (.53, .15), (.58, .05), (.64, 0), (1, 0)); lidR = lidL
        sy = kf(p, (0, .96), (.45, .96), (.55, 1.06), (.64, .98), (.74, 1), (1, 1))
        tuft = kf(p, (0, -18), (.45, -18), (.57, 8), (.66, 0), (1, 0))
    elif act == "LID":
        lidL = lidR = p
    elif act == "SLEEP":
        lidL = lidR = 1; sy = .96; tuft = -18
    elif act == "LOOK_AROUND":
        look = kf(p, (0, 0), (.08, 0), (.2, -1), (.36, -1), (.5, 1), (.64, 1), (.74, 0), (1, 0))
        px = 34 * look; py = 4 * abs(look); head = 5 * look
        lidL = kf(p, (0, 0), (.78, 0), (.85, 1), (.93, 0), (1, 0)); lidR = lidL
    elif act == "HELLO":
        ty = -110 * kf(p, (0, 0), (.1, 1), (.22, 0), (1, 0))
        lidL = kf(p, (0, 0), (.76, 0), (.83, 1), (.91, 0), (1, 0)); lidR = lidL
    fx, fy = 625, 968
    o = [f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="{box[0]} {box[1]} {box[2]} {box[3]}">',
         f'<defs><linearGradient id="wg" gradientUnits="userSpaceOnUse" x1="345" y1="565" x2="650" y2="965"><stop offset="0" stop-color="{LIGHT}"/><stop offset="1" stop-color="{MID}"/></linearGradient>',
         f'<clipPath id="cl"><circle cx="{EL_X}" cy="{E_Y}" r="{E_R}"/></clipPath><clipPath id="cr"><circle cx="{ER_X}" cy="{E_Y}" r="{E_R}"/></clipPath></defs>',
         f'<g transform="translate(0 {ty}) translate({fx} {fy}) scale({2 - sy} {sy}) translate({-fx} {-fy})">']
    for n, c in (("body", DARK), ("belly", BELLY), ("bellyShade", PALE), ("feet", DARK)):
        o.append(f'<path d="{P[n]}" fill="{c}"/>')
    o.append(f'<path d="{P["wing"]}" fill="url(#wg)"/><path d="{P["wingIn1"]}" fill="{DARK}"/><path d="{P["wingIn2"]}" fill="{DARK}"/>')
    if act == "HELLO":
        show = kf(p, (0, 0), (.1, 1), (.72, 1), (.84, 0), (1, 0))
        if show > .02:
            a = kf(p, (0, -70), (.1, 0), (.2, -16), (.3, 6), (.4, -16), (.5, 6), (.62, 0), (.84, -70), (1, -70))
            s = .4 + .6 * show
            o.append(f'<g transform="rotate({a} 830 640) translate(830 640) scale({s}) translate(-830 -640)"><path d="{P["wave"]}" fill="{DARK}"/><path d="{P["waveLine"]}" fill="none" stroke="{MID}" stroke-width="14" stroke-linecap="round"/></g>')
    o.append(f'<g transform="rotate({head} 625 540)">')
    o.append(f'<path d="{P["tuftL"]}" fill="{DARK}" transform="rotate({tuft} 480 290)"/><path d="{P["tuftR"]}" fill="{DARK}" transform="rotate({-tuft} 770 290)"/>')
    o.append(f'<path d="{P["head"]}" fill="{DARK}"/>')
    for cx, lid, cid in ((EL_X, lidL, "cl"), (ER_X, lidR, "cr")):
        o.append(f'<circle cx="{cx}" cy="{E_Y}" r="{E_R}" fill="#fff"/><circle cx="{cx + px}" cy="{E_Y + py}" r="52" fill="{DARK}"/><circle cx="{cx + px + 16}" cy="{E_Y + py - 18}" r="16" fill="#fff"/>')
        if lid > .01:
            o.append(f'<g clip-path="url(#{cid})"><rect x="{cx - E_R}" y="{E_Y - E_R}" width="{2 * E_R}" height="{2 * E_R * lid}" fill="{DARK}"/>')
            if lid > .85:
                o.append(f'<path d="M{cx - 70} {E_Y + 25} Q{cx} {E_Y + 65} {cx + 70} {E_Y + 25}" fill="none" stroke="{LIGHT}" stroke-width="12" stroke-linecap="round"/>')
            o.append('</g>')
    o.append(f'<path d="{P["brow"]}" fill="{DARK}"/><path d="{P["beak"]}" fill="{MANGO}"/></g></g>')
    if act in ("WAKE_UP", "SLEEP"):
        q0 = p if act == "WAKE_UP" else (p % 1.0) * 0.45
        for i, (ox, oy, d) in enumerate(((900, 250, 0), (960, 170, .12))):
            q = max(0, min(1, (q0 - d) / .4))
            a = kf(q, (0, 0), (.3, 1), (.8, 1), (1, 0))
            if a <= 0: continue
            s = 60 if i == 0 else 85
            o.append(f'<path transform="translate({ox + 30 * q} {oy - 50 * q})" d="M0 0 L{s} 0 L0 {s} L{s} {s}" fill="none" stroke="{DARK}" stroke-opacity="{a * .8}" stroke-width="16" stroke-linecap="round" stroke-linejoin="round"/>')
    o.append('</svg>')
    return "".join(o)

_cache = {}
def owl_img(act="REST", p=0.0, w=300, box=(140, 40, 970, 1000)):
    key = (act, round(p, 3), w, box)
    if key not in _cache:
        h = int(w * box[3] / box[2])
        png = subprocess.run(["rsvg-convert", "-w", str(w), "-h", str(h)], input=svg(act, p, box).encode(), capture_output=True, check=True).stdout
        _cache[key] = Image.open(io.BytesIO(png)).convert("RGBA")
    return _cache[key]
