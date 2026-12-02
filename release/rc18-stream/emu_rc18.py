#!/usr/bin/env python3
"""Emulates RC17 inside the real RC17 binary image (unicorn, ARMv7).

Usage: emu_rc18.py /path/to/AndroidAuto.RC17-FastCopy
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
WIN_SITE, CREATE_BUFFERS, SET_WIN_IV = 0x11ce6c, 0x1050d0, 0x104fd4
ATTR_INIT, ATTR_INHERIT, ATTR_POLICY, ATTR_PARAM = 0x1049bc, 0x10489c, 0x104e54, 0x10486c
SRC, DST = 0x910000, 0x920000


class Emu(r9.Emu):
    def __init__(self, path, files):
        super().__init__(path, files)
        self.uc.mem_map(0x900000 + 0x100000, 0x10000)
        self.uc.mem_map(SRC, 0x20000)
        self.uc.reg_write(UC_ARM_REG_C1_C0_2, 0xf << 20)    # CPACR: cp10/cp11 full access
        self.uc.reg_write(UC_ARM_REG_FPEXC, 0x40000000)     # FPEXC.EN
        self.memcpy_bytes = 0

    refuse_buffers = ()

    def mock(self, uc, addr, size, user):
        r = self.reg
        if addr == MEMCPY:
            self.memcpy_bytes += r(2)
        if addr == CREATE_BUFFERS:
            self.calls.append(('buffers', r(0), r(1)))
            return self.ret(-1 if r(1) in self.refuse_buffers else 0)
        if addr == SET_WIN_IV:
            self.calls.append(('win_iv', r(0), r(1), struct.unpack('<i', uc.mem_read(r(2), 4))[0]))
            return self.ret(0)
        if addr == ATTR_PARAM:
            self.calls.append(('prio', struct.unpack('<I', uc.mem_read(r(1), 4))[0]))
            return self.ret(0)
        if addr == ATTR_INHERIT:
            self.calls.append(('inherit', r(1))); return self.ret(0)
        if addr == ATTR_POLICY:
            self.calls.append(('policy', r(1))); return self.ret(0)
        if addr == ATTR_INIT:
            return self.ret(0)
        if addr == r9.PTHREAD:
            self.calls.append(('thread_attr', r(1)))
        if addr == r9.SNPRINTF:                             # %u and signed %d
            fmt = self.cstr(r(2))
            sp = uc.reg_read(r9.UC_ARM_REG_SP)
            specs = re.findall('%[ud]', fmt)
            args = ([r(3)] + [self.word(sp + 4 * i) for i in range(len(specs) - 1)])[:len(specs)]
            it = iter(args)
            def sub(m):
                v = next(it)
                return str(v - (1 << 32) if m.group(0) == '%d' and v & 0x80000000 else v)
            text = re.sub('%[ud]', sub, fmt).encode()[:r(1) - 1]
            uc.mem_write(r(0), text + b'\0')
            return self.ret(len(text))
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
    e.max_writes = 4
    e.thread(e.threads[0])
    lines = e.log.decode().split('\n')
    check(lines[0].startswith('# aa-profile v4:') and 'lat=sum/max' in lines[0] and 'kBI=' in lines[0], f'header {lines[0]!r}')
    check(lines[1].startswith('# cfg copy=2 vsync=-1 buffers=0 prio=0 -> win=0'), f'cfg line {lines[1]!r}')
    m = re.match(r'1 n=3 np=0 kB=0 dec=(\d+)/(\d+) wait=(\d+)/(\d+) ren=0/0 cpy=(\d+)/(\d+) lat=(\d+)/(\d+) gap=(\d+) c=2 I=\d+ P=\d+ B=0 idr=0 kBI=0 fmax=64 nos=\d+$', lines[2])
    check(m is not None, f'line {lines[2]!r}')
    if m:
        dec, decmax, _, _, cpy, cpymax, lat, latmax, gap = map(int, m.groups())
        check(cpy == cpymax == 1000, f'cpy {cpy}/{cpymax} (mock clock 1 ms per call)')
        check(0 < gap < 20000, f'gap {gap} must be the largest gap, not the sum')

    # RC18 stream trace with real x264 streams (testdata/, made with ffmpeg/libx264)
    for name, i_aus, want_cnt, want_sps in (
            ('base.h264', (0, 4), 'I=2 P=6 B=0 idr=2', 'profile=66 cs=192 level=31 coded=800x480 shown=800x480 chroma=1 frame_mbs=1'),
            ('high.h264', (0,), 'I=1 P=3 B=2 idr=1', 'profile=100 cs=0 level=42 coded=1920x1088 shown=1920x1080 chroma=1 frame_mbs=1')):
        raw = (Path(__file__).resolve().parent / 'testdata' / name).read_bytes()
        aus = [b'\x00\x00\x00\x01\x09' + a for a in raw.split(b'\x00\x00\x00\x01\x09') if a]
        e = Emu(path, {'/ramdisk/sdmods/aa.cfg': 'profile=1\n'})
        r9.video_obj(e)
        for au in aus:
            e.uc.mem_write(r9.DATA, au)
            e.site(0x1252dc, [r9.OBJ, 0, 0, 0], [r9.DATA, len(au)])
        e.max_writes = 5
        e.thread(e.threads[0])
        sl = e.log.decode().split('\n')
        fmax = max(map(len, aus))
        check(len(sl) > 3 and sl[2].endswith(f' {want_cnt} kBI={sum(len(aus[i]) for i in i_aus) >> 10} fmax={fmax} nos=0'),
              f'{name} counts {sl[2] if len(sl) > 2 else sl!r}')
        check(len(sl) > 3 and sl[3].startswith('# sps ' + want_sps), f'{name} sps {sl[3] if len(sl) > 3 else sl!r}')
        stream_lines = getattr(main, 'stream_lines', []) + sl[2:4]
        main.stream_lines = stream_lines

    # RC18 stream trace on garbage: random packets and truncated SPS must not fault
    import random
    rnd = random.Random(18)
    e = Emu(path, {'/ramdisk/sdmods/aa.cfg': 'profile=1\n'})
    r9.video_obj(e)
    sps = (Path(__file__).resolve().parent / 'testdata' / 'high.h264').read_bytes()[:40]
    pk = [bytes(rnd.randrange(256) for _ in range(rnd.randrange(1, 900))) for _ in range(30)]
    pk += [sps[:n] for n in range(1, 40)] + [b'\x00\x00\x01\x67' + b'\x00' * 40, b'\x00\x00\x01\x67' + b'\xff' * 40]
    try:
        for d in pk:
            e.uc.mem_write(r9.DATA, d)
            e.site(0x1252dc, [r9.OBJ, 0, 0, 0], [r9.DATA, len(d)])
    except Exception as ex:                          # noqa: BLE001
        check(False, f'garbage packet faulted: {ex}')

    # RC17 card-relative logs: default name under <card>/mods/log
    for files, want in (({'/ramdisk/sdmods/card': '/sdc2'}, '/sdc2/mods/log/profile.log'),
                        ({}, '/sdc1/mods/log/profile.log')):
        files = dict(files, **{'/ramdisk/sdmods/aa.cfg': 'profile=1\nprofile_log=p2.log\n' if not files else 'profile=1\n'})
        e = Emu(path, files)
        r9.video_obj(e)
        r9.decode(e)
        logs = [c[1] for c in e.calls if c[0] == 'open_log']
        exp = want if 'p2.log' not in files['/ramdisk/sdmods/aa.cfg'] else '/sdc1/mods/log/p2.log'
        check(logs == [exp], f'log path {logs} want {exp}')

    # RC17 window hook: default keeps OEM count 2, no swap interval call
    e = Emu(path, {})
    e.site(WIN_SITE, [0x907000, 2])
    check([c for c in e.calls if c[0] in ('buffers', 'win_iv')] == [('buffers', 0x907000, 2)], f'win default {e.calls}')
    e = Emu(path, {'/ramdisk/sdmods/aa.cfg': 'buffers=3\nvsync=0\n'})
    e.site(WIN_SITE, [0x907000, 2])
    got = [c for c in e.calls if c[0] in ('buffers', 'win_iv')]
    check(got == [('buffers', 0x907000, 3), ('win_iv', 0x907000, 45, 0)], f'win 3/vsync0 {got}')
    e = Emu(path, {'/ramdisk/sdmods/aa.cfg': 'buffers=3\nvsync=1\n'})
    e.refuse_buffers = (3,)
    rc = e.site(WIN_SITE, [0x907000, 2])
    got = [c for c in e.calls if c[0] in ('buffers', 'win_iv')]
    check(rc == 0 and got == [('buffers', 0x907000, 3), ('buffers', 0x907000, 2), ('win_iv', 0x907000, 45, 1)], f'win fallback {got} rc={rc}')

    # RC17 render thread priority
    e = Emu(path, {'/ramdisk/sdmods/aa.cfg': 'prio=21\n'})
    r9.video_obj(e)
    r9.decode(e)
    got = [c for c in e.calls if c[0] in ('inherit', 'policy', 'prio', 'thread_attr')]
    check(got[:3] == [('inherit', 2), ('policy', 2), ('prio', 21)] and got[3][1] != 0, f'prio {got}')
    check(len(e.threads) == 1 and e.threads[0] % 2 == 0, f'render thread {e.threads}')
    e = Emu(path, {})
    r9.video_obj(e)
    r9.decode(e)
    check([c for c in e.calls if c[0] == 'thread_attr'] == [('thread_attr', 0)], 'default render thread attr 0')

    # no config: profiler off, OEM copy
    ok, oem, e = copy_case(path, 0, 0, 0, 1000, False)
    check(ok and oem == 1000 and e.clock == 0, 'default: OEM copy, no clock')

    if fails:
        print('FAIL', *fails, sep='\n  ')
        sys.exit(1)
    print('PASS emulated RC18: copy=0..3, decode, flush, profiler v4 (lat, stream trace), card-relative logs, window hook, render priority')
    print('  ' + lines[1]); print('  ' + lines[2])
    for l in main.stream_lines:
        print('  ' + l)


if __name__ == '__main__':
    main()
