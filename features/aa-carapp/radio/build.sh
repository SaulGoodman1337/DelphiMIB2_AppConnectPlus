#!/bin/sh
# Builds aaappd for armle-v7 (QNX 6.5.0, GCC 4.4.2), ARM mode (never Thumb).
#   QNX_HOST=... QNX_TARGET=... sh build.sh <out dir>
set -eu
here=$(cd "$(dirname "$0")" && pwd)
out=${1:-$here/out}
mkdir -p "$out"
PATH=$QNX_HOST/usr/bin:$PATH
ntoarmv7-gcc -marm -march=armv7-a -mfpu=vfpv3-d16 -mfloat-abi=softfp -mlittle-endian \
  -O2 -Wall -Wextra -Wno-unused-result -Wno-unused-parameter -D_QNX_SOURCE \
  -I"$QNX_TARGET/usr/include" -L"$QNX_TARGET/armle-v7/lib" -L"$QNX_TARGET/armle-v7/usr/lib" \
  -o "$out/aaappd" "$here/aaappd.c" -lsocket
ntoarmv7-gcc -marm -march=armv7-a -mfpu=vfpv3-d16 -mfloat-abi=softfp -mlittle-endian \
  -O2 -Wall -Wextra -Wno-unused-result -D_QNX_SOURCE \
  -I"$QNX_TARGET/usr/include" -L"$QNX_TARGET/armle-v7/lib" -L"$QNX_TARGET/armle-v7/usr/lib" \
  -o "$out/pspatch" "$here/pspatch.c"
ntoarmv7-strip "$out/aaappd" "$out/pspatch" 2>/dev/null || true
echo "built $out/aaappd $out/pspatch"
