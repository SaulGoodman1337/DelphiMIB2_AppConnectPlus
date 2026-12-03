#!/bin/sh
# Baut mods/bin/rvcdyn/rvcdyn (QNX 6.5 ARMv7). Toolchain: qnx650-linux-arm-subset.tgz entpackt,
# QNX_HOST/QNX_TARGET gesetzt, ntoarmv7-gcc im PATH. Immer -marm (Thumb -> SIGILL auf dem Radio).
set -e
cd "$(dirname "$0")"
ntoarmv7-gcc -marm -O2 -fno-strict-aliasing -Wall -o mods/bin/rvcdyn/rvcdyn src/rvcdyn.c -lm
ntoarmv7-strip mods/bin/rvcdyn/rvcdyn 2>/dev/null || true
ls -l mods/bin/rvcdyn/rvcdyn
