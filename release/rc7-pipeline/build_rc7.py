#!/usr/bin/env python3
"""Offline RC7 candidate: RC3-4Credits (60 FPS, 110 DPI, 4 credits, OEM identity)
plus the two-slot decode/render pipeline (issue #27). Isolated bench only.

Input is the exact OEM AndroidAuto. Output file size is unchanged; no new imports.
No installation, no target execution. See README-DE.md.
"""
import argparse
import hashlib
import json
import shutil
import struct
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent / 'rc6'))
import build_from_oem as rc6  # noqa: E402

OEM = rc6.OEM
SIZE = rc6.SIZE
RC3_4 = rc6.RC3_4
VA_BASE = 0x100000                   # RX LOAD: file offset = VA - 0x100000

FUNC_VA, FUNC_END_VA = 0x126b88, 0x126edc   # OEM decode function incl. literal pool
FUNC_SHA = '747d4d65988c98311409568bdd2399c9bc8b6b6b16d6e48c372f3bf9fbb07e2c'  # OEM bytes 0x126b88..0x126edb
BLOB_SHA = '72a2d218aef094cf9e3d631a9cd3edd4daf5f88aeb0630084836ab47749e9420'
UDF = bytes.fromhex('f000f0e7')     # permanently undefined, traps if reached

# bl call sites: (VA, old target, new symbol)
REDIRECTS = [
    (0x12567c, 0x126864, 'pipeline_flush'),
    (0x126f20, 0x126864, 'pipeline_flush'),
    (0x1267b0, 0x13e47c, 'pipeline_uninit'),
    (0x126f30, 0x13e47c, 'pipeline_uninit'),
]
CALLER_VA, CALLER_TARGET = 0x1252dc, 0x126b88   # unchanged: bl to the new entry

# Second PT_LOAD (RW): grow p_memsz so the zero-filled pipeline state at
# 0x176740..0x176778 is mapped. Same page as the existing .bss; file unchanged.
PHDR_OFF, PHDR_SIZE, RW_INDEX = 0x34, 32, 3
RW_VADDR, RW_FILESZ, RW_MEMSZ_OLD, RW_MEMSZ_NEW = 0x175bfc, 0xa08, 0xb38, 0xb84
STATE_VA, STATE_SIZE, BSS_END = 0x176740, 0x38, 0x176608 + 0x12c


def sha(data):
    return hashlib.sha256(data).hexdigest()


def bl(at, target):
    off = target - (at + 8)
    if off % 4 or not -(1 << 25) <= off < (1 << 25):
        raise ValueError(f'bl out of range {at:#x}->{target:#x}')
    return struct.pack('<I', 0xeb000000 | ((off >> 2) & 0xffffff))


def load_blob():
    blob = (HERE / 'pipeline.bin').read_bytes()
    if sha(blob) != BLOB_SHA:
        raise ValueError('pipeline.bin does not match the documented build')
    syms = {}
    for line in (HERE / 'pipeline.sym').read_text().split('\n'):
        if line.strip():
            name, addr = line.split()
            syms[name] = int(addr, 16)
    if syms.get('pipeline_decode') != FUNC_VA:
        raise ValueError('entry must be at the OEM function address')
    if FUNC_VA + len(blob) > FUNC_END_VA:
        raise ValueError('pipeline does not fit into the OEM function')
    return blob, syms


def build(oem):
    if len(oem) != SIZE or sha(oem) != OEM:
        raise ValueError('Not the documented OEM ELF')
    base = bytearray(rc6.build(oem)['AndroidAuto.RC6-OEM-Identity'])
    if sha(base) != RC3_4:
        raise ValueError('RC3-4Credits base mismatch')
    blob, syms = load_blob()
    lo, hi = FUNC_VA - VA_BASE, FUNC_END_VA - VA_BASE
    if sha(bytes(base[lo:hi])) != FUNC_SHA:
        raise ValueError('Unexpected bytes in OEM decode function')
    if bytes(base[CALLER_VA - VA_BASE:CALLER_VA - VA_BASE + 4]) != bl(CALLER_VA, CALLER_TARGET):
        raise ValueError('Unexpected caller of decode function')
    region = blob + UDF * ((hi - lo - len(blob)) // 4)
    if len(region) != hi - lo:
        raise ValueError('region size')
    base[lo:hi] = region
    for at, old, name in REDIRECTS:
        o = at - VA_BASE
        if bytes(base[o:o + 4]) != bl(at, old):
            raise ValueError(f'Unexpected instruction at {at:#x}')
        base[o:o + 4] = bl(at, syms[name])
    ph = PHDR_OFF + RW_INDEX * PHDR_SIZE
    p_type, p_off, p_vaddr, p_paddr, p_filesz, p_memsz, p_flags, p_align = struct.unpack_from('<8I', base, ph)
    if (p_type, p_vaddr, p_filesz, p_memsz, p_flags) != (1, RW_VADDR, RW_FILESZ, RW_MEMSZ_OLD, 6):
        raise ValueError('Unexpected RW program header')
    if not (BSS_END <= STATE_VA and STATE_VA + STATE_SIZE <= RW_VADDR + RW_MEMSZ_NEW
            and (RW_VADDR + RW_MEMSZ_NEW - 1) // 0x1000 == (RW_VADDR + RW_MEMSZ_OLD - 1) // 0x1000):
        raise ValueError('State area layout')
    struct.pack_into('<I', base, ph + 20, RW_MEMSZ_NEW)
    if len(base) != SIZE:
        raise ValueError('size changed')
    return bytes(base)


def changes(a, b):
    return [i for i, (x, y) in enumerate(zip(a, b)) if x != y]


INSTALL = r'''#!/bin/ksh
# RC7 pipeline candidate, isolated bench only. No automatic reboot.
set -e
case "${1-}" in aa7) variant=RC7-Pipeline;; *) echo 'Usage: install.sh aa7'; exit 1;; esac
case "$0" in */*) b=${0%/*};; *) b=.;; esac
b=$(cd "$b" && pwd)
case "$b" in /sdc1/delphi60fps|/sdc2/delphi60fps) ;; *) echo 'Wrong SD folder'; exit 1;; esac
live=/extbin/apps/bin/AndroidAuto
backup=$b/AndroidAuto.backup
stage=$live.60fps-new
patch=$b/patched/AndroidAuto.$variant
[ -f "$live" ] && [ ! -L "$live" ] && [ ! -e "$stage" ] && [ ! -L "$stage" ] || { echo 'Missing live file or existing stage'; exit 1; }
[ -f "$backup" ] && [ ! -L "$backup" ] || { echo 'Existing verified OEM backup required'; exit 1; }
[ -f "$patch" ] && [ ! -L "$patch" ] || { echo 'Missing candidate'; exit 1; }
if command -v cmp >/dev/null 2>&1; then
 cmp -s "$backup" "$b/original/AndroidAuto" || { echo 'Backup mismatch'; exit 1; }
 cmp -s "$live" "$b/reference/AndroidAuto.RC3-4Credits" || cmp -s "$live" "$patch" || cmp -s "$live" "$b/original/AndroidAuto" || { echo 'Unknown live version'; exit 1; }
else echo 'WARNING: no cmp; PC verification of live and backup required'; fi
cp -p "$live" "$stage"
cp "$patch" "$stage"
if command -v cmp >/dev/null 2>&1; then cmp "$stage" "$patch"; fi
mv -f "$stage" "$live"
if command -v sync >/dev/null 2>&1; then sync; fi
echo "install_PASS AndroidAuto $variant (no restart; OEM backup retained)"
'''

UNINSTALL = r'''#!/bin/ksh
# Back to RC3-4Credits (last owner-confirmed) or OEM backup. No automatic reboot.
set -e
case "${1-}" in aa) restore=OEM;; rc3) restore=RC3-4Credits;; *) echo 'Usage: uninstall.sh aa|rc3'; exit 1;; esac
case "$0" in */*) b=${0%/*};; *) b=.;; esac
b=$(cd "$b" && pwd)
case "$b" in /sdc1/delphi60fps|/sdc2/delphi60fps) ;; *) echo 'Wrong SD folder'; exit 1;; esac
live=/extbin/apps/bin/AndroidAuto
backup=$b/AndroidAuto.backup
stage=$live.60fps-new
[ -f "$live" ] && [ ! -L "$live" ] && [ ! -e "$stage" ] && [ ! -L "$stage" ] || { echo 'Missing live file or existing stage'; exit 1; }
[ -f "$backup" ] && [ ! -L "$backup" ] || { echo 'Existing verified OEM backup required'; exit 1; }
case "$restore" in OEM) src=$backup;; *) src=$b/reference/AndroidAuto.RC3-4Credits;; esac
[ -f "$src" ] && [ ! -L "$src" ] || { echo 'Missing restore file'; exit 1; }
if command -v cmp >/dev/null 2>&1; then cmp "$backup" "$b/original/AndroidAuto"; else echo 'WARNING: no cmp; PC verification required'; fi
cp -p "$live" "$stage"
cp "$src" "$stage"
if command -v cmp >/dev/null 2>&1; then cmp "$stage" "$src"; fi
mv -f "$stage" "$live"
if command -v sync >/dev/null 2>&1; then sync; fi
echo "uninstall_PASS AndroidAuto $restore (no restart; OEM backup retained)"
'''


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('oem', type=Path, help='exact OEM AndroidAuto')
    ap.add_argument('output', type=Path, help='new directory for the SD folder')
    args = ap.parse_args()
    oem = args.oem.read_bytes()
    rc7 = build(oem)
    rc3_4 = rc6.build(oem)['AndroidAuto.RC6-OEM-Identity']
    sd = args.output / 'delphi60fps'
    (sd / 'original').mkdir(parents=True, exist_ok=False)
    (sd / 'reference').mkdir()
    (sd / 'patched').mkdir()
    files = {'original/AndroidAuto': oem, 'reference/AndroidAuto.RC3-4Credits': rc3_4,
             'patched/AndroidAuto.RC7-Pipeline': rc7}
    for rel, data in files.items():
        (sd / rel).write_bytes(data)
    for name, text in (('install.sh', INSTALL), ('uninstall.sh', UNINSTALL)):
        (sd / name).write_bytes(text.encode())
    shutil.copy(HERE / 'README-DE.md', sd / 'README-DE.md')
    manifest = {
        'status': 'ISOLATED BENCH CANDIDATE; NOT DEVICE-TESTED; NO RELEASE',
        'files': {rel: {'bytes': len(d), 'sha256': sha(d)} for rel, d in files.items()},
        'rc7_vs_rc3_4_byte_differences': len(changes(rc3_4, rc7)),
        'pipeline_bin_sha256': BLOB_SHA,
    }
    (sd / 'manifest.json').write_text(json.dumps(manifest, indent=2) + '\n')
    print('AndroidAuto.RC7-Pipeline', sha(rc7), len(changes(rc3_4, rc7)), 'bytes differ from RC3-4Credits')


if __name__ == '__main__':
    main()
