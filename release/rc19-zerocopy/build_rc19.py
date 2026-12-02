#!/usr/bin/env python3
"""RC19: RC18 plus copy=4 zero copy (decoder output buffers attached to the AA window via libscreen, base from the GOT; falls back to copy=3); zc state at 0x176fd8. RC18: RC17 plus H.264 stream trace in the profile (I/P/B, IDR, SPS); stream state at 0x176fa4 (p_memsz grown to the page end). RC17: RC16 plus latency options (vsync=, buffers=, prio=) and lat in the profile; new hook bl screen_create_window_buffers at 0x11ce6c. RC16: all patch code compiled as ARM (QNX resumes preempted Thumb code in ARM state -> SIGILL on the device). RC15 (RC14 fix + card-relative logs). RC14 fast copy: RC13-PhoneTrace (phone thread, commit 4f75d2d) plus a
configurable render copy (copy=0..3), a cpy column in the profiler and the
gap fix (gap = largest packet gap, was the sum). Isolated bench candidate,
not device-tested.

Input is the exact RC13 binary (AndroidAuto.RC13-PhoneTrace). Its appended
code segment is replaced by the RC14 blob, every redirected call site is
re-pointed to the new symbol addresses (old ones from rc13.sym), and one
more ARM bl is redirected: memcpy (PLT 0x104944) at 0x11d498 inside the OEM
render function 0x11d36c, whose only caller is our pipeline. State layout
unchanged (prof keeps its size). No new imports, no other byte changes.
See README-DE.md.
"""
import argparse
import hashlib
import json
import shutil
import struct
from pathlib import Path

HERE = Path(__file__).resolve().parent

RC13_SHA = 'c6dfca2ffebfd39c9bce7703b3e1f58f609ef35bb15d33a89e5ba363b166f52e'
RC13_SIZE = 490108
RC13_BLOB_SHA = '3e539784017bc403057b999b7db02215cb2ea3c4f3b99e46142b73cdcebe16fc'
BLOB_SHA = '650cbbc34dc26545c4480c58362193f74d18a7ec7b119ed1182d7d6ee83b6ddf'

VA_BASE, PAGE = 0x100000, 0x1000
CODE_VA, CODE_OFF, CODE_MAX = 0x200000, 0x76000, 0x4000
PHDR_OFF, PHDR_SIZE, RW_INDEX, CODE_INDEX = 0x34, 0x20, 3, 5
RW_VADDR, RW_FILESZ = 0x175bfc, 0xa08
STATE_END = 0x176fa4   # unchanged since RC11 (RC13 input)
NEW_STATE_END = 0x177000   # RC18: stream state up to the page end

# ARM call sites already redirected by RC7..RC13 (VA, symbol)
OLD_CALLS = [
    (0x1252dc, 'pipeline_decode'),
    (0x12567c, 'pipeline_flush'), (0x126f20, 'pipeline_flush'),
    (0x1267b0, 'pipeline_uninit'), (0x126f30, 'pipeline_uninit'),
    (0x124d98, 'cfg_credits'), (0x125010, 'cfg_video'),
    (0x120cc4, 'cfg_car'), (0x120d08, 'cfg_hu'),
    (0x11eb94, 'nav_gal_start'),
]
# New in RC14: bl memcpy in the OEM render function
COPY_HOOK, MEMCPY = 0x11d498, 0x104944
# New in RC17: bl screen_create_window_buffers(win, 2) in the OEM window setup
WIN_HOOK, CREATE_BUFFERS = 0x11ce6c, 0x1050d0


def sha(b):
    return hashlib.sha256(b).hexdigest()


def bl(at, target):
    return struct.pack('<I', 0xeb000000 | (((target - at - 8) >> 2) & 0xffffff))


def blx(at, target):
    """ARM BLX (immediate) to a Thumb target (bit 0 ignored)."""
    off = (target & ~1) - at - 8
    return struct.pack('<I', 0xfa000000 | ((off & 2) << 23) | ((off >> 2) & 0xffffff))


def call(at, target):
    """bl to ARM code (RC16), blx to Thumb code (RC9..RC15)."""
    return blx(at, target) if target & 1 else bl(at, target)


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
    if any(v & 1 for k, v in s.items() if k in ('pipeline_decode', 'copy_hook', 'cfg_credits')) or s.get('pipeline_decode') != CODE_VA or len(blob) > CODE_MAX:
        raise ValueError('unexpected code layout')
    if (s['pipe'], s['prof'], s['cfg_state'], s['nav'], s['phone']) != (0x176740, 0x176778, 0x176890, 0x176f9c, 0x176fa0) or s.get('stream') != 0x176fa4 or s.get('zc') != 0x176fd8:
        raise ValueError('unexpected state layout')
    return blob, s


def build(rc13):
    if len(rc13) != RC13_SIZE or sha(rc13) != RC13_SHA:
        raise ValueError('Not the documented RC13-PhoneTrace binary')
    if sha(rc13[CODE_OFF:]) != RC13_BLOB_SHA:
        raise ValueError('Unexpected RC13 code segment')
    old = syms(HERE / 'rc13.sym')
    blob, new = load_blob()
    out = bytearray(rc13[:CODE_OFF])

    for at, name in OLD_CALLS:
        o = at - VA_BASE
        if bytes(out[o:o + 4]) != blx(at, old[name]):
            raise ValueError(f'Unexpected instruction at {at:#x}')
        out[o:o + 4] = call(at, new[name])

    o = COPY_HOOK - VA_BASE
    if bytes(out[o:o + 4]) != bl(COPY_HOOK, MEMCPY):
        raise ValueError(f'Unexpected instruction at {COPY_HOOK:#x}')
    out[o:o + 4] = call(COPY_HOOK, new['copy_hook'])

    o = WIN_HOOK - VA_BASE
    if bytes(out[o:o + 4]) != bl(WIN_HOOK, CREATE_BUFFERS):
        raise ValueError(f'Unexpected instruction at {WIN_HOOK:#x}')
    out[o:o + 4] = call(WIN_HOOK, new['win_buffers'])

    ph = PHDR_OFF + RW_INDEX * PHDR_SIZE
    p = struct.unpack_from('<8I', out, ph)
    if (p[0], p[2], p[4], p[5], p[6]) != (1, RW_VADDR, RW_FILESZ, STATE_END - RW_VADDR, 6):
        raise ValueError('Unexpected RW program header')
    struct.pack_into('<I', out, ph + 20, NEW_STATE_END - RW_VADDR)   # p_memsz: RC18 stream state

    ph = PHDR_OFF + CODE_INDEX * PHDR_SIZE
    n13 = RC13_SIZE - CODE_OFF
    if struct.unpack_from('<8I', out, ph) != (1, CODE_OFF, CODE_VA, CODE_VA, n13, n13, 5, PAGE):
        raise ValueError('Unexpected code program header')
    struct.pack_into('<8I', out, ph, 1, CODE_OFF, CODE_VA, CODE_VA, len(blob), len(blob), 5, PAGE)

    out += blob
    return bytes(out)


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('rc13', type=Path, help='AndroidAuto.RC13-PhoneTrace')
    ap.add_argument('output', type=Path, help='new directory for the SD card')
    args = ap.parse_args()
    rc19 = build(args.rc13.read_bytes())
    out = args.output
    (out / 'mods' / 'aa').mkdir(parents=True, exist_ok=False)
    (out / 'AndroidAuto.RC19-ZeroCopy').write_bytes(rc19)
    shutil.copy(HERE / 'aa.cfg', out / 'mods' / 'aa' / 'aa.cfg')
    shutil.copy(HERE / 'README-DE.md', out / 'README-DE.md')
    manifest = {
        'status': 'BENCH CANDIDATE; NOT DEVICE-TESTED; NO RELEASE',
        'AndroidAuto.RC19-ZeroCopy': {'bytes': len(rc19), 'sha256': sha(rc19)},
        'base': {'AndroidAuto.RC13-PhoneTrace': RC13_SHA},
        'aa_bin_sha256': sha((HERE / 'aa.bin').read_bytes()),
        'config': 'mods/aa/aa.cfg (read from /ramdisk/sdmods/aa.cfg, then <card>/mods/aa/aa.cfg)',
    }
    (out / 'manifest.json').write_text(json.dumps(manifest, indent=2) + '\n')
    print('AndroidAuto.RC19-ZeroCopy', sha(rc19), len(rc19))


if __name__ == '__main__':
    main()
