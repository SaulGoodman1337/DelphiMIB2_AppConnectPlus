#!/usr/bin/env python3
"""Erzeugt src/font.h fuer aakompakt: kantengeglaettete 8-Bit-Alpha-Glyphen (Inter, SIL Open Font License).

Zeichensatz siehe CHARS_R/CHARS_B (Werte-Schrift nur Ziffern, Grossbuchstaben, Satzzeichen).
Groessen: Pixelhoehe der Schrift (em) in SIZES_R/SIZES_B. Das Radio waehlt je Feld die groesste passende Groesse.
Aufruf: python3 tools/gen_font.py [font_regular.otf] [font_bold.otf] > src/font.h
"""
import sys
from PIL import Image, ImageDraw, ImageFont

REG = sys.argv[1] if len(sys.argv) > 1 else "/usr/share/fonts/opentype/inter/Inter-Medium.otf"
BOLD = sys.argv[2] if len(sys.argv) > 2 else "/usr/share/fonts/opentype/inter/Inter-SemiBold.otf"
# Beschriftung/Einheit: normaler Schnitt, voller Zeichensatz, kleine Groessen
SIZES_R = [12, 14, 16, 18, 20, 24]
CHARS_R = [chr(c) for c in range(32, 127)] + list("°äöüÄÖÜß·↑↓")
# Werte: halbfetter Schnitt, nur Ziffern, Grossbuchstaben und Satzzeichen, grosse Groessen
SIZES_B = [16, 20, 24, 28, 32, 40, 48]
CHARS_B = list(" -+.,:<>/%°") + [chr(c) for c in range(ord("0"), ord("9") + 1)] + [chr(c) for c in range(ord("A"), ord("Z") + 1)]

out = []
data = bytearray()
fonts = []
for style, path, SIZES, CHARS in (("r", REG, SIZES_R, CHARS_R), ("b", BOLD, SIZES_B, CHARS_B)):
    for sz in SIZES:
        f = ImageFont.truetype(path, sz)
        asc, desc = f.getmetrics()
        glyphs = []
        for ch in CHARS:
            adv = int(round(f.getlength(ch)))
            bb = f.getbbox(ch, anchor="ls")  # relativ zur Grundlinie
            if bb is None or bb[2] <= bb[0] or bb[3] <= bb[1]:
                glyphs.append((ord(ch), 0, 0, 0, 0, adv, len(data)))
                continue
            x0, y0, x1, y1 = bb
            w, h = x1 - x0, y1 - y0
            im = Image.new("L", (w, h), 0)
            ImageDraw.Draw(im).text((-x0, -y0), ch, font=f, fill=255, anchor="ls")
            off = len(data)
            data += im.tobytes()
            glyphs.append((ord(ch), w, h, x0, y0, adv, off))
        fonts.append((style, sz, asc, desc, glyphs))

out.append("/* erzeugt von tools/gen_font.py aus Inter (SIL Open Font License 1.1, rsms.me/inter) - nicht von Hand aendern */")
out.append("typedef struct { unsigned short cp; unsigned char w, h; signed char bx, by; unsigned char adv; unsigned int off; } glyph_t;")
out.append("typedef struct { char style; unsigned char size, asc, desc; unsigned short n; const glyph_t *g; } font_t;")
for i, (style, sz, asc, desc, glyphs) in enumerate(fonts):
    out.append("static const glyph_t g_%d[%d] = {" % (i, len(glyphs)))
    out.append(",".join("{%d,%d,%d,%d,%d,%d,%d}" % g for g in glyphs) + "};")
out.append("static const font_t g_fonts[%d] = {" % len(fonts))
out.append(",".join("{'%s',%d,%d,%d,%d,g_%d}" % (s, sz, a, d, len(g), i) for i, (s, sz, a, d, g) in enumerate(fonts)) + "};")
out.append("#define N_FONTS %d" % len(fonts))
out.append("static const unsigned char g_bits[%d] = {" % len(data))
for i in range(0, len(data), 32):
    out.append(",".join(str(b) for b in data[i:i + 32]) + ",")
out.append("};")
print("\n".join(out))
