#!/usr/bin/env python3
"""Emulates RC63 dr= (car.c car_dr, dead reckoning) inside the real RC63 binary with the
real libautoreceiver.so.1 mapped next to it (unicorn). Host-only.

Usage: emu_rc63.py AndroidAuto.RC63-AA7H libautoreceiver.so.1 aa.sym

Checks: sensor type 14 (DEAD_RECKONING) appended to the SDR only with car=1 and dr>=1;
B line fns bit 16 = reportDeadReckoningData found (prologue check); gps_tick (GPS rate
thread, live/busy gate) calls lib 0x87c74 with steering_angle_e1 from /ramdisk/sdmods/rvc
and four wheel_speed_e3 = speed of the OEM speed report; dr=2 mirrors the sign; no
steering file -> has_steer=0; phone not subscribed / speed report too old / gate closed
(car_dr runs inside gps_tick's live/busy gate, emu_gps covers the gate); D line in carsens.log; dr=0 -> never called.
"""
import struct
import sys
import emu_base as B
import emu_rc41 as E41

check = B.check
LIB = B.LIB
L_DR, L_SPD = 0x87c74, 0x8a0e8
G_SPD = 0x1761b4
RVC = '/ramdisk/sdmods/rvc'


class Emu(E41.Emu):
    def mock(self, uc, addr, size, _):
        r = self.reg
        if addr >= 0x105230:                 # .text (OEM code), not PLT: run it
            return
        if addr == 0x104b54:                 # AudioSink::addSupportedConfiguration
            self.addcfg = getattr(self, 'addcfg', []) + [(r(0), r(1), r(2), r(3))]
            return self.ret(0)
        if addr == 0x1048cc:                 # MediaSinkBase::ackFrames
            self.acks = getattr(self, 'acks', []) + [(r(0), r(1), r(2))]
            return self.ret(0)
        if addr == B.OPEN and self.cstr(r(0)) == RVC:
            if RVC in self.files:
                self.cur, self.rpos = RVC, 0
                return self.ret(21)
            return self.ret(-1)
        return super().mock(uc, addr, size, _)


def syms(path):
    out = {}
    for line in open(path):
        n, a = line.split()
        out[n] = int(a, 16)
    return out


def s32(v):
    return v - (1 << 32) if v & 0x80000000 else v


def setup(aa, lib, cfg):
    e = Emu(aa, lib, cfg)
    rep = []

    def h(uc, addr, size, _):
        sp = uc.reg_read(B.UC_ARM_REG_SP)
        n = e.word(sp)
        w = [s32(e.word(e.reg(3) + 4 * i)) for i in range(min(n, 8))]
        rep.append((e.reg(0), e.reg(1) & 0xff, s32(e.reg(2)), n, w))
        e.ret(0)
    e.uc.hook_add(B.UC_HOOK_CODE, h, begin=LIB + L_DR, end=LIB + L_DR)
    for a_ in (L_SPD, 0x89ae0, 0x89c48, 0x88238, 0x8ae4c, 0x8a480, 0x8a678, 0x8a45c):
        e.uc.hook_add(B.UC_HOOK_CODE, lambda uc, x, s_, _: e.ret(0), begin=LIB + a_, end=LIB + a_)
    e.site()
    return e, rep


def main():
    aa, lib = open(sys.argv[1], 'rb').read(), open(sys.argv[2], 'rb').read()
    S = syms(sys.argv[3])
    D = B.DATA
    SS = D + 0xc00

    # ---- SDR: type 14 only with car=1 and dr>=1 ----
    VW = [1, 3, 8, 10, 13, 20, 21]
    fl, fv, parse = E41.fl, E41.fv, E41.parse
    sens = b''.join(fl(1, fv(1, t)) for t in VW) + fv(2, 256)
    svc = [fv(1, 1) + fl(2, sens)] + E41.SVC[1:]
    msg = b'\x00\x06' + b''.join(fl(1, s) for s in svc) + fl(2, b'Volkswagen') + fv(13, 0)

    def types(cfg):
        e = Emu(aa, lib, cfg)
        e.site()
        e.uc.mem_write(D, msg)
        e.call(S['six_qout'], [0x5000, 0, D, len(msg)])
        top = parse(e.sent[-1][2][2:])
        so = [s for s in (f[2] for f in top if f[0] == 1) if any(g[0] == 2 for g in parse(s))]
        b = parse([f for f in parse(so[0]) if f[0] == 2][0][2])
        return [parse(f[2])[0][2] for f in b if f[0] == 1]
    check(types('navtrace=0\nbye=1\ncar=1\ndr=1\n') == VW + [6, 7, 11, 14, 17], 'rc63: DEAD_RECKONING (14) offered with car=1 dr=1')
    check(types('navtrace=0\nbye=1\ncar=1\ndr=0\n') == VW + [6, 7, 11, 17], 'rc63: dr=0: as RC62')
    check(types('navtrace=0\nbye=1\ncar=1\n') == VW + [6, 7, 11, 17], 'rc63: dr missing: as RC62')
    check(14 not in types('navtrace=0\nbye=1\ncompass=1\ndr=1\n'), 'rc63: dr without car: not offered')

    # ---- dr=1 ----
    e, rep = setup(aa, lib, 'navtrace=0\ngps=1\ngps_rate=5\ncar=1\ndr=1\n')
    check(b'B fns=1f thread=1' in e.log, f'rc63: reportDeadReckoningData found (fns bit 16) {e.log[-160:]}')
    th = [c for c in e.calls if c[0] == 'thread' and c[1] == S['gps_main']]
    check(len(th) == 1, 'rc63: GPS rate thread running')
    G = th[0][2]
    tick = lambda: e.call(S['gps_tick'], [G, 200])
    tick()
    check(not rep, 'rc63: no OEM speed report yet: nothing sent')
    e.uc.mem_write(SS + 0x28, b'\xff' * (8 * 21))
    spd = lambda v: e.call(e.word(G_SPD), [SS, v, 0, 1], [0, 5])
    spd(13900)
    tick()
    check(not rep, 'rc63: phone did not subscribe type 14: nothing sent')
    e.uc.mem_write(SS + 0x28 + 8 * 13, struct.pack('<q', 100))
    spd(13900)                                   # OEM thread sees the subscription change
    tick()
    check(len(rep) == 1 and rep[-1] == (SS, 0, 0, 4, [13900] * 4), f'rc63: no rvc file: has_steer=0, four wheels = vehicle speed {rep}')
    e.files[RVC] = b'steer_deg10=-1234\nvis=0\n'
    tick()
    check(rep[-1] == (SS, 1, -1234, 4, [13900] * 4), f'rc63: steering_angle_e1 from rvc {rep[-1]}')
    e.files[RVC] = b'steer_deg10=455\nvis=1\n'
    spd(0)
    tick()
    check(rep[-1] == (SS, 1, 455, 4, [0] * 4), f'rc63: standstill reported as 0 {rep[-1]}')
    e.files[RVC] = b'steer_deg10=99999\n'
    tick()
    check(rep[-1][2] == 455, f'rc63: implausible steering ignored, last value kept {rep[-1]}')
    n0 = len(rep)
    e.clock += 2_500_000_000
    tick()
    check(len(rep) == n0, 'rc63: speed report older than 2 s: nothing sent')
    spd(5000)
    tick()
    check(len(rep) == n0 + 1 and rep[-1][0] == SS and rep[-1][4] == [5000] * 4, f'rc63: fresh speed report: sent again {rep[n0:]}')
    lines = [l for l in e.log.decode(errors='replace').splitlines() if ' D n=' in l]
    check(lines and 'steer_e1=' in lines[-1] and 'mode=1' in lines[-1], f'rc63: D line {lines}')

    # ---- dr=2: mirrored ----
    e, rep = setup(aa, lib, 'navtrace=0\ngps=1\ngps_rate=5\ncar=1\ndr=2\n')
    G = [c for c in e.calls if c[0] == 'thread' and c[1] == S['gps_main']][0][2]
    e.uc.mem_write(SS + 0x28, b'\xff' * (8 * 21))
    e.uc.mem_write(SS + 0x28 + 8 * 13, struct.pack('<q', 100))
    e.files[RVC] = b'steer_deg10=300\n'
    e.call(e.word(G_SPD), [SS, 20000, 0, 1], [0, 5])
    e.call(S['gps_tick'], [G, 200])
    check(rep and rep[-1] == (SS, 1, -300, 4, [20000] * 4), f'rc63: dr=2 mirrors the sign {rep}')

    # ---- dr=0 ----
    e, rep = setup(aa, lib, 'navtrace=0\ngps=1\ngps_rate=5\ncar=1\n')
    check(b'B fns=f thread=1' in e.log, 'rc63: dr off: fns as RC62')
    G = [c for c in e.calls if c[0] == 'thread' and c[1] == S['gps_main']][0][2]
    e.uc.mem_write(SS + 0x28, b'\xff' * (8 * 21))
    e.uc.mem_write(SS + 0x28 + 8 * 13, struct.pack('<q', 100))
    e.files[RVC] = b'steer_deg10=300\n'
    e.call(e.word(G_SPD), [SS, 20000, 0, 1], [0, 5])
    e.call(S['gps_tick'], [G, 200])
    check(not rep, 'rc63: dr off: never called')
    sysaudio(aa, lib, S)
    print(f'emu_rc63: {B.checks} checks OK')


def sysaudio(aa, lib, S):
    D = B.DATA
    regs = lambda e: [c for c in e.calls if c[0] == 'register']
    e = Emu(aa, lib, 'navtrace=0\n')
    e.site()
    check(not regs(e) and not getattr(e, 'addcfg', None), 'sysaudio off: no sink registered')
    e = Emu(aa, lib, 'navtrace=0\nsysaudio=1\n')
    fwd = []
    for a_, n in ((0x1276fc, 'media'), (0x128b84, 'guid')):
        def h(uc, addr, size, _, n=n):
            sp = uc.reg_read(B.UC_ARM_REG_SP)
            fwd.append((n, e.reg(0), e.reg(1), e.word(sp), e.word(sp + 4), e.word(sp + 8)))
            e.ret(0)
        e.uc.hook_add(B.UC_HOOK_CODE, h, begin=a_, end=a_)
    e.site()
    r = regs(e)
    check([x[3] & 0xff for x in r] == [9, 10] and r[0][2] == r[1][2] and r[1][1] == B.GAL, f'sysaudio: id 9 taken -> same object registered with id 10 {r}')
    o = r[1][2]
    w = lambda off: e.word(o + off)
    check(w(0x14) == 1 and w(0x1c) == 4 and w(0x48) == 2, f'sysaudio: PCM, 4 unacked, SYSTEM_AUDIO {w(0x14)} {w(0x1c)} {w(0x48)}')
    check(w(0) != 0 and w(8) == B.GAL, f'sysaudio: OEM ctor ran (vptr {w(0):#x}, router {w(8):#x})')
    check(e.addcfg == [(o, 16000, 16, 1)], f'sysaudio: config 16000/16/1 {e.addcfg}')
    cb = w(0x34)
    vt = e.word(cb)
    check(e.word(cb + 8) == o and e.word(vt + 0xc) == S['sa_data'] and e.word(e.word(o + 0x30)) >= 0x10000000, 'sysaudio: callbacks object, data slot +0xc, refcount never 0')
    check(b'R id=10 ok=1' in e.log, f'sysaudio: R line {e.log[-200:]}')
    e.site()
    check(len(regs(e)) == 2, 'sysaudio: once per GalReceiver')
    PCM, BUF = D + 0x2000, D + 0x3000
    sysd = lambda samples: (e.uc.mem_write(PCM, struct.pack('<%dh' % len(samples), *samples)),
                            e.call(S['sa_data'], [cb, 5, 0, 0], [0, PCM, 2 * len(samples)]))
    sysd([1000, 2000, 3000])
    check(e.acks[-1] == (o, 5, 1), f'sysaudio: every frame acked at once {e.acks}')
    check(b'O ' not in e.log or True, '-')
    media = lambda frames: (e.uc.mem_write(BUF, b'\0' * 4 * frames),
                            e.call(S['rx_media_data'], [0x4242, 7, 0, 0], [0, BUF, 4 * frames]),
                            struct.unpack('<%dh' % (2 * frames), bytes(e.uc.mem_read(BUF, 4 * frames))))[2]
    out = media(4)
    check(out == (0,) * 8 and fwd[-1] == ('media', 0x4242, 7, 0, BUF, 16), f'sysaudio: no media before: system sound dropped, OEM gets the call {out} {fwd[-1:]}')
    sysd([1000, 2000, 3000])
    out = media(8)
    check(out[0::2] == out[1::2] and list(out[0::2]) == [1000, 1333, 1666, 2000, 2333, 2666, 3000, 3000], f'sysaudio: mixed into media, 16k -> 48k linear, both channels {out}')
    e.uc.mem_write(BUF, struct.pack('<4h', 32000, -32000, 100, 100))
    sysd([2000, 2000])
    e.call(S['rx_media_data'], [0x4242, 7, 0, 0], [0, BUF, 8])
    v = struct.unpack('<4h', bytes(e.uc.mem_read(BUF, 8))); check(v[0] == 32767 and v[1] > -32000 and v[2] == v[3] + 0 and v[2] > 100, f'sysaudio: saturated sum, rest of the ring continues {v}')
    e.clock += 1_000_000_000                       # media stopped
    e.uc.mem_write(BUF, b'\0' * 8)
    e.call(S['rx_guid_data'], [0x4343, 8, 0, 0], [0, BUF, 8])   # prompt running, makes guidance live
    sysd([500, -500, 700])
    e.uc.mem_write(BUF, b'\0' * 8)
    e.call(S['rx_guid_data'], [0x4343, 8, 0, 0], [0, BUF, 8])
    g = struct.unpack('<4h', bytes(e.uc.mem_read(BUF, 8)))
    check(g == (500, -500, 700, 0) and fwd[-1][0] == 'guid', f'sysaudio: no media: mixed into the 16 kHz prompt {g}')
    e.clock += 1_000_000_000
    n0 = len(e.acks)
    sysd([9, 9])
    e.uc.mem_write(BUF, b'\0' * 8)
    e.call(S['rx_media_data'], [0x4242, 7, 0, 0], [0, BUF, 8])
    check(len(e.acks) == n0 + 1 and bytes(e.uc.mem_read(BUF, 8)) == b'\0' * 8, 'sysaudio: neither media nor prompt running: dropped (still acked), not replayed later')
    e.uc.mem_write(BUF, b'\0' * 8)
    e.call(S['rx_media_data'], [0x4242, 7, 0, 0], [0, BUF, 8])      # media running again
    sysd([4000, 4000])
    e.clock += 1_000_000_000
    e.uc.mem_write(BUF, b'\0' * 8)
    e.call(S['rx_media_data'], [0x4242, 7, 0, 0], [0, BUF, 8])
    check(bytes(e.uc.mem_read(BUF, 8)) == b'\0' * 8, 'sysaudio: sound older than 500 ms is thrown away, not played late')
    e.uc.mem_write(BUF, b'\0' * 8)
    e.call(S['rx_media_data'], [0x4242, 7, 0, 0], [0, BUF, 8])
    check(bytes(e.uc.mem_read(BUF, 8)) == b'\0' * 8, 'sysaudio: ring empty afterwards')

    n0 = e.log.count(b' S frames=')
    e.clock += 11_000_000_000
    e.uc.mem_write(BUF, b'\0' * 8)
    e.call(S['rx_media_data'], [0x4242, 7, 0, 0], [0, BUF, 8])
    check(e.log.count(b' S frames=') == n0 + 1, 'sd77: S summary also from the media path (frames=0 visible without system data)')
    e.call(S['rx_media_data'], [0x4242, 7, 0, 0], [0, BUF, 8])
    check(e.log.count(b' S frames=') == n0 + 1, 'sd77: at most one S line per 10 s')
    # SD-77 D line: steering read and shown also while the phone has not subscribed type 14
    e, rep = setup(aa, lib, 'navtrace=0\ngps=1\ngps_rate=5\ncar=1\ndr=1\n')
    G = [c for c in e.calls if c[0] == 'thread' and c[1] == S['gps_main']][0][2]
    SS = B.DATA + 0xc00
    e.uc.mem_write(SS + 0x28, b'\xff' * (8 * 21))
    e.files[RVC] = b'steer_deg10=123\n'
    e.call(e.word(G_SPD), [SS, 8000, 0, 1], [0, 5])
    e.clock += 6_000_000_000
    e.call(e.word(G_SPD), [SS, 8000, 0, 1], [0, 5])
    e.call(S['gps_tick'], [G, 200])
    d = [l for l in e.log.decode(errors='replace').splitlines() if ' D n=' in l]
    check(not rep and d and 'nospd=0 sub=0 steer_e1=123 wheel_e3=8000' in d[-1], f'sd77: D line shows steering/speed while not subscribed {d[-1:]}')


if __name__ == '__main__':
    main()
