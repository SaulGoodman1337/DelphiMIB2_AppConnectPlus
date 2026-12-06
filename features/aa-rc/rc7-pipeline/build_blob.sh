#!/bin/sh
# Rebuild pipeline.bin from pipeline.c (clang/ld.lld, ARM mode, fixed addresses).
set -eu
here=$(cd "$(dirname "$0")" && pwd)
out=${1:-$here/pipeline.bin}
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
clang --target=armv7a-none-eabi -marm -mfloat-abi=soft -Os -ffreestanding -fno-builtin \
  -fno-pic -fno-stack-protector -fno-unwind-tables -fno-asynchronous-unwind-tables \
  -Wall -Wextra -Werror -c "$here/pipeline.c" -o "$tmp/pipeline.o"
ld.lld -T "$here/pipeline.ld" "$tmp/pipeline.o" -o "$tmp/pipeline.elf"
llvm-objcopy -O binary --only-section=.text "$tmp/pipeline.elf" "$out"
llvm-nm "$tmp/pipeline.elf" | awk '$2 ~ /[Tt]/ {print $3, $1}' | sort > "${out%.bin}.sym"
