#!/bin/sh
# Builds phone_emu.elf (phone_trace.c + emu_stubs.c, Thumb-2) for emu_phone.py.
set -eu
here=$(cd "$(dirname "$0")" && pwd)
out=${1:-$here/phone_emu.elf}
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
for f in phone_trace emu_stubs; do
  clang --target=armv7a-none-eabi -mthumb -mfloat-abi=soft -Oz -ffreestanding -fno-builtin \
    -fno-pic -fno-stack-protector -fno-unwind-tables -fno-asynchronous-unwind-tables \
    -Wall -Wextra -Werror -c "$here/$f.c" -o "$tmp/$f.o"
done
ld.lld -T "$here/phone_emu.ld" "$tmp/phone_trace.o" "$tmp/emu_stubs.o" -o "$out"
