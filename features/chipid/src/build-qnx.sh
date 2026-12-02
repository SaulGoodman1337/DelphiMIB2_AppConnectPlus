#!/bin/sh
# Offizieller Build mit der QNX-6.5-Toolchain (ntoarmv7-gcc 4.4.2 aus qnxsdp-6.5.0, Linux-Host-Teil
# _build-staging/qnx650-linux-arm-subset.tgz). ARM, nicht Thumb.
#   QNX_HOST=<sdk>/x86 QNX_TARGET=<sdk>/qnx6 PATH=$QNX_HOST/usr/bin:$PATH ./build-qnx.sh [ausgabeverz]
set -eu
here=$(cd "$(dirname "$0")" && pwd)
out=${1:-$here/../../../release/sd-overlay/chipid}
ntoarmv7-gcc -O2 -marm -Wall -o "$out/chipid" "$here/chipid.c" && ntoarmv7-strip "$out/chipid"
