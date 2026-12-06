#!/bin/sh
# Rebuild cfg.bin from cfg.c (clang/ld.lld, Thumb-2, fixed addresses).
set -eu
here=$(cd "$(dirname "$0")" && pwd)
out=${1:-$here/cfg.bin}
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
clang --target=armv7a-none-eabi -mthumb -mfloat-abi=soft -Oz -ffreestanding -fno-builtin \
  -fno-pic -fno-stack-protector -fno-unwind-tables -fno-asynchronous-unwind-tables \
  -Wall -Wextra -Werror -c "$here/cfg.c" -o "$tmp/cfg.o"
ld.lld -T "$here/cfg.ld" "$tmp/cfg.o" -o "$tmp/cfg.elf"
llvm-objcopy -O binary --only-section=.text "$tmp/cfg.elf" "$out"
llvm-objcopy -O binary --only-section=.lists "$tmp/cfg.elf" "${out%.bin}-lists.bin"
llvm-nm "$tmp/cfg.elf" | awk '$2 ~ /[TtBbRr]/ {print $3, $1}' | sort > "${out%.bin}.sym"
