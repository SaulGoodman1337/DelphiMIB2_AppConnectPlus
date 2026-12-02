#!/usr/bin/env python3
"""Emulates RC16 inside the real RC16 binary image (unicorn, ARMv7).

Usage: emu_rc16.py /path/to/AndroidAuto.RC16-FastCopy
Pipeline part only (nav/phone need libautoreceiver, see emu_rc10/emu_rc11):
decode caller with two slots, flush hook, profiler v2 line (cpy column,
gap = max not sum), and the new copy hook at 0x11d498 for copy=0..3 with
aligned, misaligned and odd lengths. Host-only. Needs: pip install unicorn
"""
import os
import re
import struct
import sys
from pathlib import Path
from unicorn.arm_const import UC_ARM_REG_C1_C0_2, UC_ARM_REG_FPEXC

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / 'rc9-profiler'))
import emu_rc9 as r9  # noqa: E402
base = r9.base

COPY_SITE, MEMCPY = 0x11d498, 0x104944
SRC, DST = 0x910000, 0x920000


class Emu(r9.Emu):
    def __init__(self, path, files):
        super().__init__(path, files)
        self.uc.mem_map(0x900000 + 0x100000, 0x10000)
        self.uc.mem_map(SRC, 0x20000)
        self.uc.reg_write(UC_ARM_REG_C1_C0_2, 0xf << 20)    # CPACR: cp10/cp11 full access
        self.uc.reg_write(UC_ARM_REG_FPEXC, 0x40000000)     # FPEXC.EN
        self.memcpy_bytes = 0

    def mock(self, uc, addr, size, user):
        if addr == MEMCPY:
            self.memcpy_bytes += self.reg(2)
        return super().mock(uc, addr, size, user)


def copy_case(path, mode, src_off, dst_off, n, profile):
    cfg = f'copy={mode}\n' + ('profile=1\nprofile_log=/sdc1/p.log\n' if profile else '')
    e = Emu(path, {'/ramdisk/sdmods/aa.cfg': cfg})
    r9.video_obj(e)
    r9.decode(e)                                    # reads the config, starts threads
    data = os.urandom(n)
    e.uc.mem_write(SRC + src_off, data)
    e.uc.mem_write(DST + dst_off - 16, b'\xee' * (n + 32))
    e.memcpy_bytes = 0
    r0 = e.site(COPY_SITE, [DST + dst_off, SRC + src_off, n])
    got = bytes(e.uc.mem_read(DST + dst_off - 16, n + 32))
    ok = got == b'\xee' * 16 + data + b'\xee' * 16 and r0 == DST + dst_off
    return ok, e.memcpy_bytes, e


def main():
    path = sys.argv[1]
    fails = []

    def check(cond, what):
        if not cond:
            fails.append(what)

    # copy hook: every mode, aligned and misaligned, with a tail
    n = 576000 // 50 + 13
    for mode in range(4):
        blk = 32 if mode == 1 else 64
        ok, oem, _ = copy_case(path, mode, 0, 0, n, False)
        check(ok, f'copy={mode} aligned: wrong bytes')
        want = n if mode == 0 else n % blk
        check(oem == want, f'copy={mode} aligned: OEM memcpy got {oem}, want {want}')
        ok, oem, _ = copy_case(path, mode, 4 if mode == 3 else 2, 0, n, False)
        check(ok and oem == n, f'copy={mode} misaligned: ok={ok} oem={oem}')
        ok, oem, _ = copy_case(path, mode, 0, 0, blk - 1, False)
        check(ok and oem == blk - 1, f'copy={mode} short: ok={ok} oem={oem}')

    # profiler v2: cpy timed, gap is the max
    ok, _, e = copy_case(path, 2, 0, 0, 4096, True)
    check(ok, 'copy with profiler')
    for _ in range(2):
        r9.decode(e)
    check(len(e.threads) == 2 and all(t % 2 == 0 for t in e.threads), f'threads {e.threads}')
    e.site(0x12567c, [r9.OBJ])
    check(('flush', r9.OBJ) in e.calls, 'flush hook')
    e.max_writes = 2
    e.thread(e.threads[0])
    lines = e.log.decode().split('\n')
    check(lines[0].startswith('# aa-profile v2:') and 'cpy=sum/max' in lines[0], f'header {lines[0]!r}')
    m = re.match(r'1 n=3 np=0 kB=0 dec=(\d+)/(\d+) wait=(\d+)/(\d+) ren=0/0 cpy=(\d+)/(\d+) gap=(\d+) c=2$', lines[1])
    check(m is not None, f'line {lines[1]!r}')
    if m:
        dec, decmax, _, _, cpy, cpymax, gap = map(int, m.groups())
        check(cpy == cpymax == 1000, f'cpy {cpy}/{cpymax} (mock clock 1 ms per call)')
        check(0 < gap < 20000, f'gap {gap} must be the largest gap, not the sum')

    # RC16 card-relative logs: default name under <card>/mods/log
    for files, want in (({'/ramdisk/sdmods/card': '/sdc2'}, '/sdc2/mods/log/profile.log'),
                        ({}, '/sdc1/mods/log/profile.log')):
        files = dict(files, **{'/ramdisk/sdmods/aa.cfg': 'profile=1\nprofile_log=p2.log\n' if not files else 'profile=1\n'})
        e = Emu(path, files)
        r9.video_obj(e)
        r9.decode(e)
        logs = [c[1] for c in e.calls if c[0] == 'open_log']
        exp = want if 'p2.log' not in files['/ramdisk/sdmods/aa.cfg'] else '/sdc1/mods/log/p2.log'
        check(logs == [exp], f'log path {logs} want {exp}')

    # no config: profiler off, OEM copy
    ok, oem, e = copy_case(path, 0, 0, 0, 1000, False)
    check(ok and oem == 1000 and e.clock == 0, 'default: OEM copy, no clock')

    if fails:
        print('FAIL', *fails, sep='\n  ')
        sys.exit(1)
    print('PASS emulated RC16: copy=0..3 (aligned/misaligned/short), decode, flush, profiler v2, card-relative logs')
    print('  ' + lines[1])


if __name__ == '__main__':
    main()
