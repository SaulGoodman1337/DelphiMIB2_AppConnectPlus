#!/usr/bin/env python3
"""Offline RC9 candidate: RC8-Config (RC7 pipeline + SD config) plus an
optional profiler that logs to the SD card. Isolated bench only.

Input is the exact OEM AndroidAuto. All RC9 code lives in a new R+X PT_LOAD
at VA 0x200000 appended to the file (the former PT_NOTE program header,
which only carried the default QNX stack note). Existing bytes keep their
file offsets; no new imports. No installation, no target execution.
See README-DE.md.
"""
import argparse
import json
import shutil
import struct
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent / 'rc7-pipeline'))
sys.path.insert(0, str(HERE.parent / 'rc8-config'))
import build_rc7 as rc7  # noqa: E402
import build_rc8 as rc8  # noqa: E402

sha, bl, blx = rc7.sha, rc7.bl, rc8.blx
OEM, SIZE, VA_BASE = rc7.OEM, rc7.SIZE, rc7.VA_BASE
BLOB_SHA = 'd816a9302ec208ddd5b8f534d59067e2719d7bf59544ccf12c365c89765e996c'

PAGE = 0x1000
CODE_VA, CODE_MAX = 0x200000, 0x2000
CODE_OFF = (SIZE + PAGE - 1) & ~(PAGE - 1)       # 0x76000, congruent with CODE_VA
STATE_END = 0x176f8c                             # pipe, prof, cfg_state (aa.ld)
RW_MEMSZ_NEW = STATE_END - rc7.RW_VADDR

NOTE_INDEX = 5
NOTE_OLD = (4, 0x108, 0x100108, 0x100108, 0x18, 0x18, 4, 1)   # PT_NOTE, R
NOTE_DESC = bytes.fromhex('040000000800000003000000514e58000000000000100000')  # QNT_STACK 0 / 0x1000

# ARM bl call sites redirected to Thumb code: (VA, old target, symbol)
CALLS = ([(rc7.CALLER_VA, rc7.CALLER_TARGET, 'pipeline_decode')] + rc7.REDIRECTS + rc8.HOOKS)


def load_blob():
    blob = (HERE / 'aa.bin').read_bytes()
    if sha(blob) != BLOB_SHA:
        raise ValueError('aa.bin does not match the documented build')
    syms = {}
    for line in (HERE / 'aa.sym').read_text().split('\n'):
        if line.strip():
            name, addr = line.split()
            syms[name] = int(addr, 16)
    if syms.get('pipeline_decode') != CODE_VA or len(blob) > CODE_MAX:
        raise ValueError('unexpected code layout')
    if (syms['pipe'], syms['prof'], syms['cfg_state']) != (rc7.STATE_VA, 0x176778, 0x176850):
        raise ValueError('unexpected state layout')
    return blob, syms


def build(oem):
    if len(oem) != SIZE or sha(oem) != OEM:
        raise ValueError('Not the documented OEM ELF')
    out = bytearray(rc7.rc6.build(oem)['AndroidAuto.RC6-OEM-Identity'])
    if sha(out) != rc7.RC3_4:
        raise ValueError('RC3-4Credits base mismatch')
    blob, syms = load_blob()

    # 1. OEM decode function becomes unreachable: fill with UDF
    lo, hi = rc7.FUNC_VA - VA_BASE, rc7.FUNC_END_VA - VA_BASE
    if sha(bytes(out[lo:hi])) != rc7.FUNC_SHA:
        raise ValueError('Unexpected bytes in OEM decode function')
    out[lo:hi] = rc7.UDF * ((hi - lo) // 4)

    # 2. call sites
    for at, old, name in CALLS:
        o = at - VA_BASE
        if bytes(out[o:o + 4]) != bl(at, old):
            raise ValueError(f'Unexpected instruction at {at:#x}')
        out[o:o + 4] = blx(at, syms[name])

    # 3. RW p_memsz: zero-filled state, same page as .bss
    ph = rc7.PHDR_OFF + rc7.RW_INDEX * rc7.PHDR_SIZE
    p = struct.unpack_from('<8I', out, ph)
    if (p[0], p[2], p[4], p[5], p[6]) != (1, rc7.RW_VADDR, rc7.RW_FILESZ, rc7.RW_MEMSZ_OLD, 6):
        raise ValueError('Unexpected RW program header')
    if (STATE_END - 1) // PAGE != (rc7.RW_VADDR + rc7.RW_MEMSZ_OLD - 1) // PAGE:
        raise ValueError('state beyond the .bss page')
    struct.pack_into('<I', out, ph + 20, RW_MEMSZ_NEW)

    # 4. PT_NOTE (default stack note) -> PT_LOAD R+X for the appended code
    ph = rc7.PHDR_OFF + NOTE_INDEX * rc7.PHDR_SIZE
    if struct.unpack_from('<8I', out, ph) != NOTE_OLD or bytes(out[0x108:0x120]) != NOTE_DESC:
        raise ValueError('Unexpected note program header')
    loads = [struct.unpack_from('<8I', out, rc7.PHDR_OFF + i * rc7.PHDR_SIZE) for i in range(NOTE_INDEX)]
    if max(q[2] + q[5] for q in loads if q[0] == 1) > CODE_VA:
        raise ValueError('new segment must be above all PT_LOADs')
    struct.pack_into('<8I', out, ph, 1, CODE_OFF, CODE_VA, CODE_VA, len(blob), len(blob), 5, PAGE)

    # 5. append
    out += bytes(CODE_OFF - len(out)) + blob
    return bytes(out)


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('oem', type=Path, help='exact OEM AndroidAuto')
    ap.add_argument('output', type=Path, help='new directory for the SD card')
    args = ap.parse_args()
    oem = args.oem.read_bytes()
    rc9 = build(oem)
    out = args.output
    (out / 'mods' / 'aa').mkdir(parents=True, exist_ok=False)
    (out / 'AndroidAuto.RC9a-Profiler').write_bytes(rc9)
    shutil.copy(HERE / 'aa.cfg', out / 'mods' / 'aa' / 'aa.cfg')
    shutil.copy(HERE / 'README-DE.md', out / 'README-DE.md')
    manifest = {
        'status': 'ISOLATED BENCH CANDIDATE; NOT DEVICE-TESTED; NO RELEASE',
        'AndroidAuto.RC9a-Profiler': {'bytes': len(rc9), 'sha256': sha(rc9)},
        'aa_bin_sha256': BLOB_SHA,
        'config': 'mods/aa/aa.cfg (read from /ramdisk/sdmods/aa.cfg, then /sdc1/mods/aa/aa.cfg)',
    }
    (out / 'manifest.json').write_text(json.dumps(manifest, indent=2) + '\n')
    print('AndroidAuto.RC9a-Profiler', sha(rc9), len(rc9))


if __name__ == '__main__':
    main()
