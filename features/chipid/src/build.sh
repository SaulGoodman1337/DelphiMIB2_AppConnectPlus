#!/bin/sh
# Baut chipid fuer QNX 6.5.0 armle-v7 (ARM, -marm) ohne SDK, wie features/full-backup/src/build.sh.
# Mit SDP alternativ: ntoarmv7-gcc -O2 -marm -o chipid chipid.c && ntoarmv7-strip chipid
set -eu
here=$(cd "$(dirname "$0")" && pwd)
out=${1:-$here/../../../release/sd-overlay/chipid}
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
T="--target=armv7a-none-eabi -marm -mcpu=cortex-a15 -mfloat-abi=soft"
clang $T -fPIC -fno-builtin -w -c "$here/libc_stub.c" -o "$tmp/stub.o"
ld.lld -shared -soname libc.so.3 --hash-style=sysv -o "$tmp/libc.so.3" "$tmp/stub.o"
clang $T -O2 -ffreestanding -fno-builtin -fno-stack-protector -fno-unwind-tables \
  -fno-asynchronous-unwind-tables -Wall -Wextra -Werror -c "$here/chipid.c" -o "$tmp/chipid.o"
clang $T -c "$here/crt0.S" -o "$tmp/crt0.o"
mkdir -p "$out"
ld.lld -o "$out/chipid" --dynamic-linker=/usr/lib/ldqnx.so.2 --hash-style=sysv \
  -z norelro -z nognustack -z max-page-size=0x1000 --no-rosegment -z noseparate-code --image-base=0x100000 \
  --build-id=none -e _start -s "$tmp/crt0.o" "$tmp/chipid.o" "$tmp/libc.so.3"
python3 - "$out/chipid" <<'PY'
import sys, struct
p = sys.argv[1]; d = bytearray(open(p, 'rb').read())
struct.pack_into('<I', d, 0x24, 0x5000002); open(p, 'wb').write(d)
PY
llvm-readelf --dyn-syms "$out/chipid" | awk '$7=="UND" && $8!="" {print $8}' | sort | tr '\n' ' '; echo
