#!/usr/bin/env python3
"""Extract images from MIB2 Delphi skin container images.mcf (P0879D, /extbin/apps/hmi/Resources/skin0).
Format (reverse-engineered 2026-11-30): magic '\\x89MCF\\r\\n\\x1a\\n', 'TOC ' then entries
'IMG ' <id u32> <offset u32> <size u32>. Each image block: 'IMG ' id, 4x u32 (8,12,4,1), crc u32,
then u16 width, u16 height, u16 format, u16 ?, then zlib data. format 0x1104 = BGRA8888, 0x1000 = 8-bit (alpha/grey).
Usage: mcf_extract.py images.mcf outdir"""
import struct, sys, zlib, os
from PIL import Image
src, out = sys.argv[1], sys.argv[2]
os.makedirs(out, exist_ok=True)
d = open(src, 'rb').read()
o = d.find(b'IMG ')
n = 0
while d[o:o+4] == b'IMG ':
    i, off, sz = struct.unpack_from('<III', d, o + 4); o += 16
    h = d[off:off+sz]
    w, hh, fmt, _ = struct.unpack_from('<HHHH', h, 28)
    raw = zlib.decompress(h[36:])
    if fmt == 0x1104 and len(raw) == w * hh * 4:
        b, g, r, a = Image.frombytes('RGBA', (w, hh), raw).split()
        im = Image.merge('RGBA', (r, g, b, a))
    elif len(raw) == w * hh:
        im = Image.frombytes('L', (w, hh), raw)
    else:
        continue
    im.save(f'{out}/{i:04d}_{w}x{hh}_{fmt:04x}.png'); n += 1
print(n, 'images')
