#!/usr/bin/env python3
"""RC47: jitter.log (jitter.c) inside the real RC47 binary.

Usage: emu_rc47.py AndroidAuto.RC47-AA6R
Runs the decode call site with phone timestamps and a controlled clock:
header once, one F line per packet with arrival time, 64 bit timestamp and
length, S line per second with the gap counters (idle time between windows is
not counted), jitter=0 writes nothing and allocates nothing. Host-only.
"""
import re
import sys
import emu_rc19 as E19
r9 = E19.r9
n_ok = 0


def check(cond, what):
    global n_ok
    assert cond, 'FAILED: ' + what
    n_ok += 1


class Emu(E19.Emu):
    step = 1000

    def mock(self, uc, addr, size, user):
        if addr == r9.CLOCK:
            self.clock += self.step
            uc.mem_write(self.reg(1), r9.struct.pack('<II', self.clock // 1000000, (self.clock % 1000000) * 1000))
            return self.ret(0)
        return super().mock(uc, addr, size, user)


def frame(e, ts, at):
    e.clock = at - e.step                # next clock call returns exactly `at`
    return e.site(0x1252dc, [r9.OBJ, 0, ts & 0xffffffff, ts >> 32], [r9.DATA, 64])


def main():
    path = sys.argv[1]
    e = Emu(path, {'/ramdisk/sdmods/aa.cfg': 'jitter=1\n'})
    r9.video_obj(e)
    base_ts = 0x1_2345_6789
    arr = [5_000_000, 5_016_000, 5_033_000, 5_063_000, 5_120_000, 5_230_000,   # gaps 16 17 30 57 110 ms
           6_500_000, 6_516_000,                                               # new window after 1.27 s idle
           9_000_000]
    for i, a in enumerate(arr):
        check(frame(e, base_ts + i * 16667, a) == 0, f'decode result {i}')
    lines = e.log.decode().split('\n')
    check(lines[0].startswith('# aa-jitter v1 (RC47): F arr_us ts_hi ts_lo len') and e.log.count(b'# aa-jitter') == 1, f'header once {lines[0]!r}')
    opened = [c for c in e.calls if c[0] == 'open_log']
    check(len(opened) == 1 and opened[0][1].endswith('/mods/log/jitter.log'), f'log file {opened}')
    f = [l for l in lines if l.startswith('F ')]
    check(len(f) == len(arr), f'one F line per packet {len(f)}')
    for i, l in enumerate(f):
        ts = base_ts + i * 16667
        check(l == f'F {arr[i]} {ts >> 32:x} {ts & 0xffffffff:x} 64', f'F line {i}: {l!r}')
    s = [l for l in lines if l.startswith('S ')]
    check(s == ['S 6500000 n=6 a25=3 a50=2 a100=1 amax=110000', 'S 9000000 n=2 a25=0 a50=0 a100=0 amax=16000'], f'S lines {s}')
    check(lines.index(s[0]) == lines.index(f[6]) - 1, 'S line precedes the first packet of the next window')
    new1 = e.new_calls

    e = Emu(path, {'/ramdisk/sdmods/aa.cfg': 'jitter=0\n'})
    r9.video_obj(e)
    for i in range(3):
        check(frame(e, i, 5_000_000 + i * 16000) == 0, 'decode with jitter=0')
    check(e.log == b'' and not [c for c in e.calls if c[0] == 'open_log'], f'jitter=0: nothing written {e.log!r}')
    check(e.new_calls == new1 - 1, f'jitter=0: no state allocated ({e.new_calls} vs {new1})')

    e = Emu(path, {'/ramdisk/sdmods/aa.cfg': 'jitter=1\nprofile=1\n'})
    r9.video_obj(e)
    for i in range(3):
        check(frame(e, i, 5_000_000 + i * 16000) == 0, 'decode with jitter and profile')
    check(len(re.findall(rb'^F ', e.log, re.M)) == 3 and len(e.threads) >= 1, 'jitter next to the profiler')
    print(f'emu_rc47: {n_ok} checks OK')


if __name__ == '__main__':
    main()
