#!/bin/sh
# Baut mibdump fuer QNX 6.5.0 armle-v7 (ARM-Befehlssatz, -marm), ohne SDK:
# clang/ld.lld gegen einen libc.so.3-Stub, eigener Start (crt0.S, nachgebaut aus SDP-crt1).
# Mit SDP alternativ:  ntoarmv7-gcc -O2 -marm -Wall -Wextra -o mibdump mibdump.c && ntoarmv7-strip mibdump
set -eu
here=$(cd "$(dirname "$0")" && pwd)
out=${1:-$here/../../../release/sd-overlay/backup}
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
T="--target=armv7a-none-eabi -marm -mcpu=cortex-a15 -mfloat-abi=soft"
clang $T -fPIC -fno-builtin -w -c "$here/libc_stub.c" -o "$tmp/stub.o"
ld.lld -shared -soname libc.so.3 --hash-style=sysv -o "$tmp/libc.so.3" "$tmp/stub.o"
clang $T -O2 -ffreestanding -fno-builtin -fno-stack-protector -fno-unwind-tables \
  -fno-asynchronous-unwind-tables -Wall -Wextra -Werror -c "$here/mibdump.c" -o "$tmp/mibdump.o"
clang $T -c "$here/crt0.S" -o "$tmp/crt0.o"
ld.lld -o "$out/mibdump" --dynamic-linker=/usr/lib/ldqnx.so.2 --hash-style=sysv \
  -z norelro -z nognustack -z max-page-size=0x1000 --no-rosegment -z noseparate-code --image-base=0x100000 \
  --build-id=none -e _start -s "$tmp/crt0.o" "$tmp/mibdump.o" "$tmp/libc.so.3"
# e_flags wie ntoarmv7-gcc (0x5000002), sonst identischer Aufbau wie SDK-Programme
python3 - "$out/mibdump" <<'PY'
import sys, struct
p = sys.argv[1]; d = bytearray(open(p, 'rb').read())
struct.pack_into('<I', d, 0x24, 0x5000002); open(p, 'wb').write(d)
PY
# keine nicht aufgeloesten Hilfsfunktionen ausser denen der echten libc
llvm-readelf --dyn-syms "$out/mibdump" | awk '$7=="UND" && $8!="" {print $8}' | sort > "$tmp/und"
echo "importiert: $(tr '\n' ' ' < "$tmp/und")"
