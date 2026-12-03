#!/usr/bin/env python3
"""rvcdyn Stufe 1: erzeugt die Overlay-Bilder fuer den Rueckfahrkamera-Test.

Ausgabe (800x480 RGBA, ausserhalb der Linien voll transparent):
  var1.png .. var6.png     Sichtbarkeitsprobe: Linien bei Lenkwinkel 0 + grosse Variantennummer
  s_m450.png .. s_p450.png Live-Bilder je Lenkradwinkel (Schritt 30 Grad), Dateiname = Bucket

Modell (Annahmen, Kalibrierung folgt mit Massband-Foto, siehe Doku):
  * Kamerabild fuellt das Display 800 x VIDEO_H (Rest unten = HMI-Leiste).
  * Bodenkoordinaten: x quer (m, rechts positiv, Blick nach hinten wie im Kamerabild),
    y Abstand hinter dem Stossfaenger (m).
  * Homographie Boden -> Bild aus den eingebrannten gruenen Kameralinien (Foto 03.12.):
    gruene Linien = Fahrzeugbreite +-HALF_W, unteres Ende y=Y_NEAR, oberes Ende y=Y_FAR.
  * Einspurmodell: Radwinkel aus Lenkradwinkel (progressive Lenkung, zwei Abschnitte),
    Drehpunkt auf der Hinterachse, Hinterachse OVERHANG m vor dem Stossfaenger.
Aufruf: python3 gen_png.py <ausgabeordner>
"""
import math
import os
import sys

from PIL import Image, ImageDraw, ImageFont

W, H = 800, 480
VIDEO_H = 430
HALF_W = 0.90          # halbe Fahrzeugbreite Golf 7 (1,80 m)
Y_NEAR, Y_FAR = 0.30, 2.00
WHEELBASE = 2.637
OVERHANG = 0.77        # Hinterachse bis Stossfaenger (Annahme)
PATH_LEN = 2.5         # gezeichnete Laenge der Fahrspur in m
RATIO_C, RATIO_O, KNEE = 14.5, 8.6, 100.0   # Lenkuebersetzung Mitte/aussen, Knick bei 100 Grad
YELLOW = (255, 210, 0, 230)

# Punkte im Foto (Ausschnitt crop.jpg, 1134x925) -> Bildschirm per Homographie aus den Videoecken
PHOTO_CORNERS = [(0, 140), (1050, 62), (1075, 650), (0, 745)]
SCREEN_CORNERS = [(0, 0), (W, 0), (W, VIDEO_H), (0, VIDEO_H)]
PHOTO_GREEN = {"l_near": (65, 700), "l_far": (330, 440), "r_near": (965, 570), "r_far": (690, 400)}


def solve(a, b):
    """Gauss-Elimination fuer 8x8."""
    n = len(b)
    m = [row[:] + [b[i]] for i, row in enumerate(a)]
    for c in range(n):
        p = max(range(c, n), key=lambda r: abs(m[r][c]))
        m[c], m[p] = m[p], m[c]
        for r in range(n):
            if r != c:
                f = m[r][c] / m[c][c]
                for k in range(c, n + 1):
                    m[r][k] -= f * m[c][k]
    return [m[i][n] / m[i][i] for i in range(n)]


def homography(src, dst):
    a, b = [], []
    for (x, y), (u, v) in zip(src, dst):
        a.append([x, y, 1, 0, 0, 0, -u * x, -u * y]); b.append(u)
        a.append([0, 0, 0, x, y, 1, -v * x, -v * y]); b.append(v)
    h = solve(a, b) + [1.0]
    return [h[0:3], h[3:6], h[6:9]]


def apply(h, p):
    x, y = p
    w = h[2][0] * x + h[2][1] * y + h[2][2]
    return ((h[0][0] * x + h[0][1] * y + h[0][2]) / w, (h[1][0] * x + h[1][1] * y + h[1][2]) / w)


H_PS = homography(PHOTO_CORNERS, SCREEN_CORNERS)
G = {k: apply(H_PS, v) for k, v in PHOTO_GREEN.items()}
H_GS = homography([(-HALF_W, Y_NEAR), (-HALF_W, Y_FAR), (HALF_W, Y_NEAR), (HALF_W, Y_FAR)],
                  [G["l_near"], G["l_far"], G["r_near"], G["r_far"]])


def road_angle(sw_deg):
    a = abs(sw_deg)
    d = a / RATIO_C if a <= KNEE else KNEE / RATIO_C + (a - KNEE) / RATIO_O
    return math.copysign(min(d, 40.0), sw_deg)


def side_path(sw_deg, x0):
    """Bodenpunkte der Spur, die die Fahrzeugkante x0 beim Rueckwaertsfahren ueberstreicht."""
    d = math.radians(road_angle(sw_deg))
    pts = []
    if abs(d) < 1e-3:
        return [(x0, Y_NEAR + i * (PATH_LEN / 40.0)) for i in range(41)]
    # Lenkrad nach links (positiv angenommen) -> Heck schwenkt im Kamerabild nach rechts?
    # Drehpunkt auf der Hinterachsverlaengerung: x = R, y = -OVERHANG (vor dem Stossfaenger).
    r = WHEELBASE / math.tan(d)
    cx, cy = r, -OVERHANG
    px, py = x0, Y_NEAR
    rad = math.hypot(px - cx, py - cy)
    a0 = math.atan2(py - cy, px - cx)
    sgn = -1.0 if r > 0 else 1.0
    for i in range(41):
        a = a0 + sgn * (PATH_LEN / rad) * i / 40.0
        x, y = cx + rad * math.cos(a), cy + rad * math.sin(a)
        if y < 0:
            break
        pts.append((x, y))
    return pts


def draw_lines(img, sw_deg):
    dr = ImageDraw.Draw(img)
    for x0 in (-HALF_W, HALF_W):
        pts = [apply(H_GS, p) for p in side_path(sw_deg, x0)]
        # Homographie gilt nur in Bodennaehe: abbrechen, sobald die Spur im Bild wieder nach unten
        # laeuft (Horizont-Naehe) oder das Bild verlaesst
        keep = []
        for x, y in pts:
            if not (-50 < x < W + 50 and 0 < y < VIDEO_H + 20) or (keep and y > keep[-1][1]):
                break
            keep.append((x, y))
        pts = keep
        if len(pts) > 1:
            dr.line(pts, fill=YELLOW, width=5, joint="curve")
    # Querstriche alle 1 m entlang der Mitte der beiden Spuren
    l, rr = side_path(sw_deg, -HALF_W), side_path(sw_deg, HALF_W)
    for i in (16, 32):
        if i < len(l) and i < len(rr):
            a, b = apply(H_GS, l[i]), apply(H_GS, rr[i])
            dr.line([a, (a[0] + (b[0] - a[0]) * 0.15, a[1] + (b[1] - a[1]) * 0.15)], fill=YELLOW, width=4)
            dr.line([b, (b[0] + (a[0] - b[0]) * 0.15, b[1] + (a[1] - b[1]) * 0.15)], fill=YELLOW, width=4)


def font(size):
    for f in ("/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",):
        if os.path.exists(f):
            return ImageFont.truetype(f, size)
    return ImageFont.load_default()


def main(out):
    os.makedirs(out, exist_ok=True)
    for v in range(1, 7):
        img = Image.new("RGBA", (W, H), (0, 0, 0, 0))
        draw_lines(img, 0)
        dr = ImageDraw.Draw(img)
        dr.rectangle([300, 40, 500, 200], fill=(0, 0, 0, 160))
        dr.text((400, 120), str(v), fill=YELLOW, font=font(130), anchor="mm")
        img.save(os.path.join(out, "var%d.png" % v), optimize=True)
    for sw in range(-450, 451, 30):
        img = Image.new("RGBA", (W, H), (0, 0, 0, 0))
        draw_lines(img, sw)
        dr = ImageDraw.Draw(img)
        dr.text((12, 12), "%+d" % sw, fill=YELLOW, font=font(22))
        name = "s_%s%d.png" % ("m" if sw < 0 else "p", abs(sw))
        img.save(os.path.join(out, name), optimize=True)
    print("green lines on screen:", {k: (round(x), round(y)) for k, (x, y) in G.items()})


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else "out")
