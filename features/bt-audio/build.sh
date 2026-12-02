#!/bin/sh
# Baut btaudio fuer armle-v7 (QNX 6.5.0, GCC 4.4.2), ARM-Modus (nie Thumb).
#   QNX_HOST=.../sdk/x86 QNX_TARGET=.../sdk/qnx6 sh build.sh [ausgabe]
set -eu
here=$(cd "$(dirname "$0")" && pwd)
out=${1:-$here/out}
mkdir -p "$out"
PATH=$QNX_HOST/usr/bin:$PATH
ntoarmv7-gcc -marm -march=armv7-a -mfpu=vfpv3-d16 -mfloat-abi=softfp -mlittle-endian \
  -O2 -Wall -Wextra -D_QNX_SOURCE \
  -I"$QNX_TARGET/usr/include" -L"$QNX_TARGET/armle-v7/lib" -L"$QNX_TARGET/armle-v7/usr/lib" \
  -o "$out/btaudio" "$here/src/btaudio.c"
ntoarmv7-strip "$out/btaudio" 2>/dev/null || true
echo "gebaut: $out/btaudio"
