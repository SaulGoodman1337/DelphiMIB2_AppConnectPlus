#!/usr/bin/env python3
"""RC11 phone trace: RC10-NavTrace (nav trace, issue #5) plus an optional
Android Auto PhoneStatus trace (issue #10). Isolated bench candidate, not
device-tested. Same construction as build_rc10.py (copied from
release/rc10-navtrace, commit 162c0cc), new blob and state layout.

Input is the exact RC9-Profiler binary (AndroidAuto.RC9-Profiler, built by
release/rc9-profiler/build_rc9.py from the OEM AndroidAuto). The appended RC9
code segment is replaced by the RC11 blob (RC10 sources plus phone.c, four
new config keys in total), every RC9 call site is re-pointed to the new symbol addresses,
and one more ARM bl is redirected: GalReceiver::start at 0x11eb94.
No new imports, no other byte changes. See README-DE.md.
"""
import argparse
import hashlib
import json
import shutil
import struct
from pathlib import Path

HERE = Path(__file__).resolve().parent

RC9_SHA = '91a82a695dc6d55866aa39b4926f817b4a9f354a955581535daa35354ca05779'
RC9_SIZE = 485838
RC9_BLOB_SHA = '9b0c85126eb69d1ccd45f418a4049ed50408221684c4823c6efdc20af432b66a'
BLOB_SHA = '3e539784017bc403057b999b7db02215cb2ea3c4f3b99e46142b73cdcebe16fc'

VA_BASE, PAGE = 0x100000, 0x1000
CODE_VA, CODE_OFF, CODE_MAX = 0x200000, 0x76000, 0x3000
PHDR_OFF, PHDR_SIZE, RW_INDEX, CODE_INDEX = 0x34, 0x20, 3, 5
RW_VADDR, RW_FILESZ = 0x175bfc, 0xa08
RC9_STATE_END, STATE_END = 0x176f8c, 0x176fa4

# ARM call sites already redirected by RC7..RC9 (VA, symbol)
RC9_CALLS = [
    (0x1252dc, 'pipeline_decode'),
    (0x12567c, 'pipeline_flush'), (0x126f20, 'pipeline_flush'),
    (0x1267b0, 'pipeline_uninit'), (0x126f30, 'pipeline_uninit'),
    (0x124d98, 'cfg_credits'), (0x125010, 'cfg_video'),
    (0x120cc4, 'cfg_car'), (0x120d08, 'cfg_hu'),
]
# New: bl GalReceiver::start (PLT 0x104aac) in the session run function 0x11eb74
NAV_HOOK, GAL_START = 0x11eb94, 0x104aac


def sha(b):
    return hashlib.sha256(b).hexdigest()


def bl(at, target):
    return struct.pack('<I', 0xeb000000 | (((target - at - 8) >> 2) & 0xffffff))


def blx(at, target):
    """ARM BLX (immediate) to a Thumb target (bit 0 ignored)."""
    off = (target & ~1) - at - 8
    return struct.pack('<I', 0xfa000000 | ((off & 2) << 23) | ((off >> 2) & 0xffffff))


def syms(path):
    out = {}
    for line in Path(path).read_text().split('\n'):
        if line.strip():
            name, addr = line.split()
            out[name] = int(addr, 16)
    return out


def load_blob():
    blob = (HERE / 'aa.bin').read_bytes()
    if BLOB_SHA and sha(blob) != BLOB_SHA:
        raise ValueError('aa.bin does not match the documented build')
    s = syms(HERE / 'aa.sym')
    if s.get('pipeline_decode') != CODE_VA or len(blob) > CODE_MAX:
        raise ValueError('unexpected code layout')
    if (s['pipe'], s['prof'], s['cfg_state'], s['nav'], s['phone']) != (0x176740, 0x176778, 0x176850, 0x176f9c, 0x176fa0):
        raise ValueError('unexpected state layout')
    return blob, s


def build(rc9):
    if len(rc9) != RC9_SIZE or sha(rc9) != RC9_SHA:
        raise ValueError('Not the documented RC9-Profiler binary')
    if sha(rc9[CODE_OFF:]) != RC9_BLOB_SHA:
        raise ValueError('Unexpected RC9 code segment')
    old = syms(HERE / 'rc9.sym')
    blob, new = load_blob()
    out = bytearray(rc9[:CODE_OFF])

    for at, name in RC9_CALLS:
        o = at - VA_BASE
        if bytes(out[o:o + 4]) != blx(at, old[name]):
            raise ValueError(f'Unexpected instruction at {at:#x}')
        out[o:o + 4] = blx(at, new[name])

    o = NAV_HOOK - VA_BASE
    if bytes(out[o:o + 4]) != bl(NAV_HOOK, GAL_START):
        raise ValueError(f'Unexpected instruction at {NAV_HOOK:#x}')
    out[o:o + 4] = blx(NAV_HOOK, new['nav_gal_start'])

    ph = PHDR_OFF + RW_INDEX * PHDR_SIZE
    p = struct.unpack_from('<8I', out, ph)
    if (p[0], p[2], p[4], p[5], p[6]) != (1, RW_VADDR, RW_FILESZ, RC9_STATE_END - RW_VADDR, 6):
        raise ValueError('Unexpected RW program header')
    if (STATE_END - 1) // PAGE != (RC9_STATE_END - 1) // PAGE:
        raise ValueError('state beyond the .bss page')
    struct.pack_into('<I', out, ph + 20, STATE_END - RW_VADDR)

    ph = PHDR_OFF + CODE_INDEX * PHDR_SIZE
    n9 = RC9_SIZE - CODE_OFF
    if struct.unpack_from('<8I', out, ph) != (1, CODE_OFF, CODE_VA, CODE_VA, n9, n9, 5, PAGE):
        raise ValueError('Unexpected code program header')
    struct.pack_into('<8I', out, ph, 1, CODE_OFF, CODE_VA, CODE_VA, len(blob), len(blob), 5, PAGE)

    out += blob
    return bytes(out)


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('rc9', type=Path, help='AndroidAuto.RC9-Profiler')
    ap.add_argument('output', type=Path, help='new directory for the SD card')
    args = ap.parse_args()
    rc11 = build(args.rc9.read_bytes())
    out = args.output
    (out / 'mods' / 'aa').mkdir(parents=True, exist_ok=False)
    (out / 'AndroidAuto.RC13-PhoneTrace').write_bytes(rc11)
    shutil.copy(HERE / 'aa.cfg', out / 'mods' / 'aa' / 'aa.cfg')
    shutil.copy(HERE / 'README-DE.md', out / 'README-DE.md')
    manifest = {
        'status': 'BENCH CANDIDATE; NOT DEVICE-TESTED; NO RELEASE',
        'AndroidAuto.RC13-PhoneTrace': {'bytes': len(rc11), 'sha256': sha(rc11)},
        'base': {'AndroidAuto.RC9-Profiler': RC9_SHA},
        'aa_bin_sha256': sha((HERE / 'aa.bin').read_bytes()),
        'config': 'mods/aa/aa.cfg (read from /ramdisk/sdmods/aa.cfg, then /sdc1/mods/aa/aa.cfg)',
    }
    (out / 'manifest.json').write_text(json.dumps(manifest, indent=2) + '\n')
    print('AndroidAuto.RC13-PhoneTrace', sha(rc11), len(rc11))


if __name__ == '__main__':
    main()
