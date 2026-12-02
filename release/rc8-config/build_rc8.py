#!/usr/bin/env python3
"""Offline RC8 candidate: RC7-Pipeline plus settings from an SD card config
(DPI, credits, FPS, resolution, identity). Isolated bench only.

Input is the exact OEM AndroidAuto. RC8 inserts one zero page into the file
before the RW segment so that the RX segment can grow by 0x404 bytes for the
config code. All virtual addresses stay the same; no new imports.
No installation, no target execution. See README-DE.md.
"""
import argparse
import json
import shutil
import struct
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent / 'rc7-pipeline'))
import build_rc7 as rc7  # noqa: E402

sha = rc7.sha
OEM, SIZE, VA_BASE = rc7.OEM, rc7.SIZE, rc7.VA_BASE
RC7_SHA = '320cee024f5dbc22032afc006eec4e0e45d9b6ca49ae8631916e66cfb757f997'
CODE_SHA = 'f199fa137c4a3dea854ad22e9117c9e412646ceb05107de6d53d7ce53ccf9ebe'
LISTS_SHA = 'e9bd0012eedcd0988fd497b78e9c09667a8c5283826982a06d1ad87bcfb32233'

PAGE = 0x1000
INSERT_OFF = 0x74bfc               # end of RX file data = start of RW file data
CODE_VA, CODE_END_VA = 0x174bfc, 0x175000
LISTS_VA = 0x126e44                # free tail of the RC7 decode region
LISTS_END_VA = rc7.FUNC_END_VA
STATE_VA, STATE_SIZE = 0x176780, 0x834
PIPE_END = rc7.STATE_VA + rc7.STATE_SIZE

# ELF program headers (index, expected p_offset, p_filesz, p_memsz)
RX = (2, 0x0, 0x74bfc, 0x74bfc)
RW = (3, 0x74bfc, 0xa08, rc7.RW_MEMSZ_NEW)
DYN = (4, 0x75000, 0x130, 0x130)
RX_SIZE_NEW = CODE_END_VA - VA_BASE
RW_MEMSZ_NEW = STATE_VA + STATE_SIZE - rc7.RW_VADDR

# ARM bl call sites replaced by blx to Thumb hooks: (VA, old target, hook)
HOOKS = [
    (0x124d98, 0x125b88, 'cfg_credits'),   # setMaxUnackedFrames(sink, 4)
    (0x125010, 0x104e78, 'cfg_video'),     # VideoSink::addSupportedConfiguration
    (0x120cc4, 0x120aa4, 'cfg_car'),       # make, model, year, vehicle id
    (0x120d08, 0x120b14, 'cfg_hu'),        # hu make, hu model, sw build, sw version
]


def blx(at, target):
    """ARM-state BLX (immediate) to a Thumb function."""
    off = target - (at + 8)
    if off % 2 or not -(1 << 25) <= off < (1 << 25):
        raise ValueError(f'blx out of range {at:#x}->{target:#x}')
    return struct.pack('<I', 0xfa000000 | ((off >> 1) & 1) << 24 | ((off >> 2) & 0xffffff))


def load_blobs():
    code = (HERE / 'cfg.bin').read_bytes()
    lists = (HERE / 'cfg-lists.bin').read_bytes()
    if sha(code) != CODE_SHA or sha(lists) != LISTS_SHA:
        raise ValueError('cfg.bin / cfg-lists.bin do not match the documented build')
    syms = {}
    for line in (HERE / 'cfg.sym').read_text().split('\n'):
        if line.strip():
            name, addr = line.split()
            syms[name] = int(addr, 16)
    if syms.get('cfg_credits') != CODE_VA or syms.get('cfg_state') != STATE_VA:
        raise ValueError('unexpected symbol layout')
    if syms.get('paths') != LISTS_VA:
        raise ValueError('lists must start at the free decode tail')
    if CODE_VA + len(code) > CODE_END_VA or LISTS_VA + len(lists) > LISTS_END_VA:
        raise ValueError('config code does not fit')
    return code, lists, syms


def phdr(data, index):
    return rc7.PHDR_OFF + index * rc7.PHDR_SIZE


def build(oem):
    base = rc7.build(oem)                      # checks the OEM hash itself
    if sha(base) != RC7_SHA:
        raise ValueError('RC7 base mismatch')
    code, lists, syms = load_blobs()
    out = bytearray(base)

    # 1. string lists into the UDF-filled tail of the RC7 decode region
    lo, hi = LISTS_VA - VA_BASE, LISTS_END_VA - VA_BASE
    if bytes(out[lo:hi]) != rc7.UDF * ((hi - lo) // 4):
        raise ValueError('decode tail is not free')
    out[lo:lo + len(lists)] = lists

    # 2. hooks
    for at, old, name in HOOKS:
        o = at - VA_BASE
        if bytes(out[o:o + 4]) != rc7.bl(at, old):
            raise ValueError(f'Unexpected instruction at {at:#x}')
        out[o:o + 4] = blx(at, syms[name])

    # 3. program headers and section headers before the insert
    for index, off, filesz, memsz in (RX, RW, DYN):
        p = phdr(out, index)
        if struct.unpack_from('<I', out, p + 4)[0] != off or \
                struct.unpack_from('<2I', out, p + 16) != (filesz, memsz):
            raise ValueError(f'Unexpected program header {index}')
    if not (PIPE_END <= STATE_VA and (STATE_VA + STATE_SIZE - 1) // PAGE == (rc7.RW_VADDR + rc7.RW_MEMSZ_OLD - 1) // PAGE):
        raise ValueError('state layout')
    struct.pack_into('<2I', out, phdr(out, RX[0]) + 16, RX_SIZE_NEW, RX_SIZE_NEW)
    struct.pack_into('<I', out, phdr(out, RW[0]) + 4, RW[1] + PAGE)
    struct.pack_into('<I', out, phdr(out, RW[0]) + 20, RW_MEMSZ_NEW)
    struct.pack_into('<I', out, phdr(out, DYN[0]) + 4, DYN[1] + PAGE)
    e_shoff, = struct.unpack_from('<I', out, 0x20)
    e_shentsize, e_shnum = struct.unpack_from('<2H', out, 0x2e)
    if e_shoff < INSERT_OFF or e_shentsize != 40:
        raise ValueError('section header table')
    struct.pack_into('<I', out, 0x20, e_shoff + PAGE)
    for i in range(e_shnum):
        sh = e_shoff + i * 40
        off, = struct.unpack_from('<I', out, sh + 16)
        if off >= INSERT_OFF:
            struct.pack_into('<I', out, sh + 16, off + PAGE)

    # 4. insert one page: config code, then zeros
    page = code + bytes(PAGE - len(code))
    out[INSERT_OFF:INSERT_OFF] = page
    if len(out) != SIZE + PAGE:
        raise ValueError('size')
    return bytes(out)


INSTALL = rc7.INSTALL.replace('RC7 pipeline candidate', 'RC8 config candidate') \
    .replace('aa7) variant=RC7-Pipeline', 'aa8) variant=RC8-Config') \
    .replace('install.sh aa7', 'install.sh aa8') \
    .replace('cmp -s "$live" "$b/reference/AndroidAuto.RC3-4Credits"',
             'cmp -s "$live" "$b/reference/AndroidAuto.RC7-Pipeline" || cmp -s "$live" "$b/reference/AndroidAuto.RC3-4Credits"')

UNINSTALL = rc7.UNINSTALL.replace('Back to RC3-4Credits (last owner-confirmed)', 'Back to RC7-Pipeline (owner-confirmed)') \
    .replace("rc3) restore=RC3-4Credits;; *) echo 'Usage: uninstall.sh aa|rc3'", "rc7) restore=RC7-Pipeline;; *) echo 'Usage: uninstall.sh aa|rc7'") \
    .replace('src=$b/reference/AndroidAuto.RC3-4Credits', 'src=$b/reference/AndroidAuto.RC7-Pipeline')


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('oem', type=Path, help='exact OEM AndroidAuto')
    ap.add_argument('output', type=Path, help='new directory for the SD card')
    args = ap.parse_args()
    oem = args.oem.read_bytes()
    rc8 = build(oem)
    rc7_bin = rc7.build(oem)
    rc3_4 = rc7.rc6.build(oem)['AndroidAuto.RC6-OEM-Identity']
    sd = args.output / 'delphi60fps'
    for d in ('original', 'reference', 'patched'):
        (sd / d).mkdir(parents=True, exist_ok=False)
    files = {'original/AndroidAuto': oem, 'AndroidAuto.backup': oem,
             'reference/AndroidAuto.RC7-Pipeline': rc7_bin,
             'reference/AndroidAuto.RC3-4Credits': rc3_4,
             'patched/AndroidAuto.RC8-Config': rc8}
    for rel, data in files.items():
        (sd / rel).write_bytes(data)
    for name, text in (('install.sh', INSTALL), ('uninstall.sh', UNINSTALL)):
        (sd / name).write_bytes(text.encode())
    shutil.copy(HERE / 'README-DE.md', sd / 'README-DE.md')
    cfg = args.output / 'mods' / 'aa'
    cfg.mkdir(parents=True)
    shutil.copy(HERE / 'aa.cfg', cfg / 'aa.cfg')
    manifest = {
        'status': 'ISOLATED BENCH CANDIDATE; NOT DEVICE-TESTED; NO RELEASE',
        'files': {rel: {'bytes': len(d), 'sha256': sha(d)} for rel, d in files.items()},
        'config': 'mods/aa/aa.cfg (read from /ramdisk/sdmods/aa.cfg, then /sdc1/mods/aa/aa.cfg)',
        'cfg_bin_sha256': CODE_SHA, 'cfg_lists_sha256': LISTS_SHA,
    }
    (sd / 'manifest.json').write_text(json.dumps(manifest, indent=2) + '\n')
    print('AndroidAuto.RC8-Config', sha(rc8), len(rc8))


if __name__ == '__main__':
    main()
