#!/bin/sh
# Rebuild cp.bin (code+rodata at VA 0xd000 inside libScreenStream.so) and cp.sym from cp.c.
set -eu
here=$(cd "$(dirname "$0")" && pwd)
out=${1:-$here}
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
clang --target=armv7a-none-eabi -marm -mfloat-abi=soft -mfpu=neon -fropi -Oz -ffreestanding -fno-builtin \
  -fno-stack-protector -fno-unwind-tables -fno-asynchronous-unwind-tables -fno-jump-tables \
  -Wall -Wextra -Werror -c "$here/cp.c" -o "$tmp/cp.o"
ld.lld -T "$here/cp.ld" "$tmp/cp.o" -o "$tmp/cp.elf"
llvm-objcopy -O binary --only-section=.text "$tmp/cp.elf" "$out/cp.bin"
llvm-nm "$tmp/cp.elf" | awk '$2 ~ /[Tt]/ {print $3, $1}' | sort > "$out/cp.sym"
if [ -n "${CP_ELF_COPY:-}" ]; then cp "$tmp/cp.elf" "$CP_ELF_COPY"; fi
