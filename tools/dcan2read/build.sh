#!/bin/sh
# Baut dcan2read fuer den MIB2-AP (QNX 6.5, ARM Cortex-A15).
# WICHTIG: ARM, NICHT Thumb (-marm) - sonst SIGILL auf dem Geraet.
# Toolchain: ntoarmv7-gcc 4.4.2 aus dem QNX-6.5-SDK (ISO).
#
# Ergebnis muss sein:
#   ELF 32-bit LSB executable, ARM, EABI5, dynamisch, interpreter /usr/lib/ldqnx.so.2
#   (wie mods/chipid/chipid)
set -e
CC=${CC:-ntoarmv7-gcc}
"$CC" -marm -O2 -Wall -o dcan2read dcan2read.c
echo "Gebaut:"
file dcan2read 2>/dev/null || true
echo "Pruefen: 'ARM' und 'ldqnx.so.2' muessen auftauchen; KEIN 'Thumb'."
