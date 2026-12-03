#!/bin/sh
# Baut mods/bin/aakompakt/aakompakt (QNX 6.5 ARMv7). Toolchain: qnx650-linux-arm-subset.tgz entpackt,
# QNX_HOST/QNX_TARGET gesetzt, ntoarmv7-gcc im PATH. Immer -marm (Thumb -> SIGILL auf dem Radio).
# src/font.h neu erzeugen (nur bei Schriftaenderung): python3 tools/gen_font.py > src/font.h
set -e
cd "$(dirname "$0")"
ntoarmv7-gcc -marm -O2 -fno-strict-aliasing -Wall -o mods/bin/aakompakt/aakompakt src/aakompakt.c
ntoarmv7-strip mods/bin/aakompakt/aakompakt 2>/dev/null || true
ls -l mods/bin/aakompakt/aakompakt
