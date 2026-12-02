#!/bin/sh
# Rebuild aa.bin (RC10 code+rodata at VA 0x200000) and aa.sym from aa.c.
set -eu
here=$(cd "$(dirname "$0")" && pwd)
out=${1:-$here}
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
clang --target=armv7a-none-eabi -mthumb -mfloat-abi=soft -Oz -ffreestanding -fno-builtin \
  -fno-pic -fno-stack-protector -fno-unwind-tables -fno-asynchronous-unwind-tables \
  -Wall -Wextra -Werror -c "$here/aa.c" -o "$tmp/aa.o"
ld.lld -T "$here/aa.ld" "$tmp/aa.o" -o "$tmp/aa.elf"
llvm-objcopy -O binary --only-section=.text "$tmp/aa.elf" "$out/aa.bin"
llvm-nm "$tmp/aa.elf" | awk '$2 ~ /[TtBbRr]/ {print $3, $1}' | sort > "$out/aa.sym"
if [ -n "${AA_ELF_COPY:-}" ]; then cp "$tmp/aa.elf" "$AA_ELF_COPY"; fi
