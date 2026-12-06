#!/usr/bin/env python3
"""Emulates the RC33 aa6 modules (six.c, carmedia.c) inside the real RC33 binary with the
real libautoreceiver.so.1 mapped next to it (unicorn). Host-only.

Usage: emu_rc33.py AndroidAuto.RC33-AA6M libautoreceiver.so.1 aa.sym

Checks: call sites 0x11e8c4/0x1124e4; hooks (AA GOT reportTouch/setVideoFocus,
lib GOT queueOutgoing, Controller vptr copy, lib vtable untouched); SDR rewrite
(field 11 AdditionalVideoConfig per VideoConfiguration, MediaSinkService 9,
SDR 12, everything else byte-identical), malformed SDR unchanged, fallback
after two rewritten SDRs without channel open; touch cancel on focus loss and
by watchdog; battery message (type 23) decoded and swallowed, known types
passed through; ByeBye POWER_DOWN on EV_SYSTEM_SHUTDOWN; guidance ctor rate;
all keys off = no module at all.
"""
import struct
import sys
import emu_base as B

check = B.check
LIB = B.LIB
L_QOUT, L_QOUT_GOT, L_TOUCH, L_VFOCUS, L_BYE, L_ROUTE = 0x7f5d8, 0x11b3cc, 0x78ae0, 0x8db50, 0x75460, 0x762a8
L_CTL_VPTR = 0x116fc0
L_CMQ, L_CMQ_GOT = 0x73d90, 0x11b64c   # RC33
CTL = B.GAL + 0xd20
GUID_CTOR, FRONTEND = 0x12196c, 0x104b78

ALL = ('touch=1\ntouch_to=1500\nui=1\nui_l=10\nui_t=20\nui_r=30\nui_b=40\nui_theme=2\nui_hide=1\n'
       'myou=3\nguid48=1\nbye=1\nnavtrace=0\nmedia=0\nphonetrace=0\n')


def var(v):
    out = b''
    while v >= 0x80:
        out += bytes([(v & 0x7f) | 0x80])
        v >>= 7
    return out + bytes([v])


def fv(n, v):
    return var(n << 3) + var(v)


def fl(n, b):
    return var((n << 3) | 2) + var(len(b)) + b


def parse(b):
    """list of (num, wt, value_or_bytes)"""
    out, i = [], 0
    while i < len(b):
        tag, i = rv(b, i)
        n, wt = tag >> 3, tag & 7
        if wt == 0:
            v, i = rv(b, i)
        elif wt == 2:
            ln, i = rv(b, i)
            v = b[i:i + ln]
            assert len(v) == ln, 'truncated'
            i += ln
        else:
            raise AssertionError('wire type %d' % wt)
        out.append((n, wt, v))
    return out


def rv(b, i):
    r = s = 0
    while True:
        c = b[i]
        i += 1
        r |= (c & 0x7f) << s
        s += 7
        if not c & 0x80:
            return r, i


VC = fv(1, 1) + fv(2, 1) + fv(5, 160)
SVC = [
    fv(1, 1) + fl(2, fv(1, 0)),                                                        # sensors
    fv(1, 2) + fl(3, fv(1, 3) + fl(4, VC)),                                            # video
    fv(1, 3) + fl(3, fv(1, 1) + fv(2, 3) + fl(3, fv(1, 48000) + fv(2, 16) + fv(3, 2))),  # media audio
    fv(1, 4) + fl(3, fv(1, 1) + fv(2, 1) + fl(3, fv(1, 16000) + fv(2, 16) + fv(3, 1))),  # guidance
    fv(1, 5) + fl(4, fv(1, 0)),                                                        # input
    fv(1, 9) + fl(7, fl(1, fv(1, 1) + fv(2, 0))),                                      # radio (RC32)
]
SDR = b''.join(fl(1, s) for s in SVC) + fl(2, b'Volkswagen') + fl(3, b'Golf') + fl(7, b'Delphi') + fv(13, 0)


class Emu(B.Emu):
    def __init__(self, aa, lib, cfg):
        super().__init__(aa, lib, cfg)
        uc = self.uc
        self.files, self.sent, self.touches, self.foci, self.byes, self.routed, self.ctor = {}, [], [], [], [], [], []
        # lazy JUMP_SLOT in the lib points into its PLT (relocated by base)
        uc.mem_write(LIB + L_QOUT_GOT, struct.pack('<I', LIB + 0x68b00))
        uc.mem_write(LIB + L_CMQ_GOT, struct.pack('<I', LIB + 0x68b00))
        self.cmq = []
        uc.hook_add(B.UC_HOOK_CODE, self.h_cmq, begin=LIB + L_CMQ, end=LIB + L_CMQ)
        uc.mem_write(CTL, struct.pack('<I', LIB + L_CTL_VPTR))
        for a, f in ((L_QOUT, self.h_qout), (L_TOUCH, self.h_touch), (L_VFOCUS, self.h_vfocus),
                     (L_BYE, self.h_bye), (L_ROUTE, self.h_route), (0x7900c, self.h_key)):
            uc.hook_add(B.UC_HOOK_CODE, f, begin=LIB + a, end=LIB + a)
        uc.hook_add(B.UC_HOOK_CODE, self.h_ctor, begin=GUID_CTOR, end=GUID_CTOR)

    def printf(self, fmt, first, sp):
        import re
        args = iter([first] + [self.word(sp + 4 * i) for i in range(16)])

        def conv(m):
            v = next(args)
            w, c = m.group(1), m.group(2)
            if c == 'd':
                return str(v - (1 << 32) if v & 0x80000000 else v)
            if c == 'u':
                return str(v).rjust(int(w), '0') if w else str(v)
            if c == 'x':
                return '%x' % v
            if c == 'c':
                return chr(v & 0xff)
            return self.cstr(v)
        return re.sub(r'%(0\d+)?([dusxc])', conv, fmt)

    def h_qout(self, uc, addr, size, _):
        self.sent.append((self.reg(0), self.reg(1), bytes(uc.mem_read(self.reg(2), self.reg(3)))))
        self.ret(0x31)

    def h_cmq(self, uc, addr, size, _):
        sp = uc.reg_read(B.UC_ARM_REG_SP)
        self.cmq.append((self.reg(0), self.reg(1), self.reg(2), bytes(uc.mem_read(self.reg(3), self.word(sp)))))
        self.ret(0x52)

    def h_touch(self, uc, addr, size, _):
        sp = uc.reg_read(B.UC_ARM_REG_SP)
        st = [self.word(sp + 4 * i) for i in range(6)]
        n = st[0]
        pts = [tuple(self.word(st[k] + 4 * i) for k in (1, 2, 3)) for i in range(n)]
        self.touches.append((self.reg(0), self.reg(2) | self.reg(3) << 32, n, pts, st[4], st[5]))
        self.ret(0)

    def h_key(self, uc, addr, size, _):
        sp = uc.reg_read(B.UC_ARM_REG_SP)
        if not hasattr(self, 'keys'):
            self.keys = []
        self.keys.append((self.reg(0), self.reg(3) << 32 | self.reg(2), self.word(sp), self.word(sp + 4) & 0xff, self.word(sp + 8)))
        self.ret(0)

    def h_vfocus(self, uc, addr, size, _):
        self.foci.append((self.reg(0), self.reg(1), self.reg(2)))
        self.ret(0)

    def h_bye(self, uc, addr, size, _):
        self.byes.append((self.reg(0), self.reg(1)))
        self.ret(0)

    def h_route(self, uc, addr, size, _):
        self.routed.append(tuple(self.reg(i) for i in range(4)))
        self.ret(0x44)

    def h_ctor(self, uc, addr, size, _):
        sp = uc.reg_read(B.UC_ARM_REG_SP)
        self.ctor.append(tuple(self.reg(i) for i in range(4)) + tuple(self.word(sp + 4 * i) for i in range(4)))
        self.ret(self.reg(0))

    def mock(self, uc, addr, size, _):
        r = self.reg
        if addr == B.OPEN:
            p = self.cstr(r(0))
            if p.startswith('/ramdisk/sdmods/aa'):
                if p.endswith('aa.cfg'):
                    return super().mock(uc, addr, size, _)
                if r(1) & 0x100:
                    self.files[p] = b''
                    self.cur = p
                    return self.ret(20)
                if p in self.files:
                    self.cur, self.rpos = p, 0
                    return self.ret(21)
                return self.ret(-1)
        if addr == B.WRITE and r(0) == 20:
            self.files[self.cur] += bytes(uc.mem_read(r(1), r(2)))
            return self.ret(r(2))
        if addr == B.READ and r(0) == 21:
            d = self.files[self.cur][self.rpos:self.rpos + r(2)]
            uc.mem_write(r(1), d)
            self.rpos += len(d)
            return self.ret(len(d))
        if addr == B.DELAY:
            self.delays += 1
            self.clock += r(0) * 1_000_000
            if self.max_delays and self.delays >= self.max_delays:
                uc.emu_stop()
            return self.ret(0)
        if addr == FRONTEND:
            return self.ret(0xf00d)
        if addr == 0x104a34:                 # malloc (media.c)
            a = self.heap
            self.heap += (r(0) + 15) & ~7
            return self.ret(a)
        return super().mock(uc, addr, size, _)

    def lines(self, tag):
        return [l.split(' ', 2)[2] for l in self.log.decode().splitlines()
                if not l.startswith('#') and len(l.split(' ')) > 2 and l.split(' ')[1] == tag]


def syms(path):
    out = {}
    for line in open(path).read().split('\n'):
        if line.strip():
            n, a = line.split()
            out[n] = int(a, 16)
    return out


def bl_target(word, at):
    off = word & 0xffffff
    if off & 0x800000:
        off -= 1 << 24
    return at + 8 + 4 * off


def main():
    aa = open(sys.argv[1], 'rb').read()
    lib = open(sys.argv[2], 'rb').read()
    S = syms(sys.argv[3])
    for at, name in ((0x11e8c4, 'six_guid'), (0x1124e4, 'six_shutdown')):
        w = struct.unpack_from('<I', aa, at - 0x100000)[0]
        check(w >> 24 == 0xeb and bl_target(w, at) == S[name], f'call site {at:#x} -> {name}')

    # ---- everything off: no module ----
    e = Emu(aa, lib, 'navtrace=0\nmedia=0\n')
    check(e.site() == 0x77, 'off: GalReceiver::start result')
    check(b'aa6' not in e.log and e.word(0x1761b0) == 0x1047ec and e.word(LIB + L_QOUT_GOT) == LIB + 0x68b00 and e.word(LIB + L_CMQ_GOT) == LIB + 0x68b00,
          'off: no log, no hook')
    check(e.word(CTL) == LIB + L_CTL_VPTR, 'off: Controller vptr untouched')

    # ---- guidance ctor ----
    for cfg, typ, rate, want in (('guid48=1\n', 1, 16000, 48000), ('guid48=0\n', 1, 16000, 16000),
                                 ('', 1, 16000, 16000), ('guid48=1\n', 3, 48000, 48000)):
        e = Emu(aa, lib, cfg)
        e.call(S['six_guid'], [0xa01000, 0xa02000, 5, 1], stack=[typ, rate, 16, 1 if typ == 1 else 2])
        c = e.ctor[-1]
        check(c[:4] == (0xa01000, 0xa02000, 5, 1) and c[4] == typ and c[5] == want and c[6] == 16,
              f'guid ctor {cfg.strip() or "-"} type={typ} -> rate {c[5]}')

    # ---- all features on ----
    e = Emu(aa, lib, ALL)
    e.call(S['six_guid'], [0xa01000, 0xa02000, 5, 1], stack=[1, 16000, 16, 1])
    check(e.site() == 0x77, 'GalReceiver::start result passed through')
    cfgl = [l for l in e.log.decode().splitlines() if l.startswith('# cfg')]
    check(cfgl == ['# cfg touch=1 touch_to=1500 ui=1 l=10 t=20 r=30 b=40 theme=2 hide=1 myou=3 guid48=1 bye=1 guid_rate=48000',
                   '# cfg38 phone_gps=0 nav_back=0', '# cfg39 compass=0 call_avail=0 sdu=0 ui_upd=0 car=0', '# cfg37 vr_media=0 ping_to=0 fuel=0 car_name=-'],
          'cfg line: %r' % cfgl)
    check(e.lines('I') == ['lib=40000000 hooks=1f'], 'hooks touch|sdr|cmq|ctl|thread: %r' % e.lines('I'))
    check(e.word(LIB + L_CMQ_GOT) == S['six_cmq'], 'lib GOT ChannelManager::queueOutgoing')
    check(e.word(0x1761b0) == S['six_touch'] and e.word(0x17635c) == S['six_vfocus'], 'AA GOT touch/focus')
    check(e.word(LIB + L_QOUT_GOT) == S['six_qout'], 'lib GOT queueOutgoing')
    vp = e.word(CTL)
    check(vp != LIB + L_CTL_VPTR and e.word(vp + 4 * 5) == S['six_route'], 'Controller vptr -> copy, route slot')
    check(all(e.word(vp + 4 * i) == e.word(LIB + L_CTL_VPTR + 4 * i) for i in (-2, -1, 0, 1, 2, 3, 4, 6, 7)),
          'other vtable words copied')
    check(e.word(LIB + L_CTL_VPTR + 4 * 5) == LIB + L_ROUTE, 'lib vtable untouched')
    thread = [c for c in e.calls if c[0] == 'thread']
    check(len(thread) == 1 and thread[0][1] == S['six_main'], 'watchdog thread')

    # SDR rewrite
    D = B.DATA
    msg = b'\x00\x06' + SDR
    e.uc.mem_write(D, msg)
    check(e.call(S['six_qout'], [0x5000, 0, D, len(msg)]) == 0x31, 'qout result passed through')
    router, ch, out = e.sent[-1]
    check(router == 0x5000 and ch == 0 and out[:2] == b'\x00\x06', 'SDR sent on ch 0')
    top = parse(out[2:])
    orig = parse(SDR)
    check([f for f in top if f[0] != 1 and f[0] != 12] == [f for f in orig if f[0] != 1], 'non-service fields identical')
    check((12, 0, 1) in top, 'SDR 12 hide_projected_clock=1')
    svcs = [f[2] for f in top if f[0] == 1]
    check(len(svcs) == 6, 'six services incl. radio')
    for i, s in enumerate(svcs):
        if i != 1:
            check(s == SVC[i], f'service {i + 1} byte-identical')
    vs = parse(svcs[1])
    ms = parse([f for f in vs if f[0] == 3][0][2])
    check([f for f in ms if f[0] == 1] == [(1, 0, 3)] and (9, 0, 3) in ms, 'video sink: codec kept, field 9 = 3')
    vc = parse([f for f in ms if f[0] == 4][0][2])
    check(vc[:3] == parse(VC), 'VideoConfiguration fields kept')
    avc = parse([f for f in vc if f[0] == 11][0][2])
    check(avc[0] == (4, 0, 2) and avc[1] == (5, 0, 1), 'AVC theme=2 hidden clock')
    mc = parse(avc[2][2])
    ins = parse(mc[0][2])
    check(avc[2][0] == 7 and ins == [(1, 0, 10), (2, 0, 20), (3, 0, 30), (4, 0, 40)], 'AVC margins l/t/r/b')
    check(e.files.get('/ramdisk/sdmods/aa6_sdr') == b'1', 'safety mark = 1')
    hexl = e.lines('S')
    check(hexl[0].startswith('sdr in=%d out=%d video=1 vc=1 myou=1 clock=1 try=1' % (len(SDR), len(out) - 2)), hexl[0])
    check(bytes.fromhex(''.join(l.split(' ', 2)[2] for l in hexl[1:])) == out, 'hex dump = sent SDR')

    # channel open response -> accepted
    e.uc.mem_write(D, b'\x00\x08\x08\x00')
    e.call(S['six_qout'], [0x5000, 3, D, 4])
    check(e.sent[-1][2] == b'\x00\x08\x08\x00', 'other messages unchanged')
    check(e.files['/ramdisk/sdmods/aa6_sdr'] == b'0' and e.lines('S')[-1] == 'channel open ch=3 -> sdr accepted',
          'accept clears mark')

    # malformed SDR -> unchanged
    bad = b'\x00\x06\x0a\x50\x08'
    e.uc.mem_write(D, bad)
    e.call(S['six_qout'], [0x5000, 0, D, len(bad)])
    check(e.sent[-1][2] == bad and 'malformed' in e.lines('E')[-1], 'malformed SDR sent unchanged')

    # fallback after two rewritten SDRs without channel open
    for k in range(3):
        e.uc.mem_write(D, msg)
        e.call(S['six_qout'], [0x5000, 0, D, len(msg)])
    check(e.sent[-3][2] != msg and e.sent[-2][2] != msg and e.sent[-1][2] == msg, 'third SDR original')
    check('sdr fallback' in e.lines('E')[-1], 'fallback logged')
    e.uc.mem_write(D, msg)
    e.call(S['six_qout'], [0x5000, 0, D, len(msg)])
    check(e.sent[-1][2] == msg, 'stays off until radio restart')

    # touch: down, move, focus loss -> cancel
    X, Y, I = D + 0x800, D + 0x840, D + 0x880
    e.uc.mem_write(X, struct.pack('<2I', 400, 410))
    e.uc.mem_write(Y, struct.pack('<2I', 200, 210))
    e.uc.mem_write(I, struct.pack('<2I', 0, 1))
    tsl, tsh = 0x12345678, 0x9
    for act in (0, 2):
        e.call(S['six_touch'], [0x6000, 0, tsl, tsh], stack=[1, I, X, Y, act, 0])
    check(len(e.touches) == 2 and e.touches[0] == (0x6000, tsh << 32 | tsl, 1, [(0, 400, 200)], 0, 0),
          'touch passed through unchanged')
    e.call(S['six_vfocus'], [0x7000, 2, 1])
    check(len(e.touches) == 3 and e.touches[2][0] == 0x6000 and e.touches[2][4] == 3 and e.touches[2][3] == [(0, 400, 200)],
          'CANCEL with last pointer on focus loss')
    check(e.foci[-1] == (0x7000, 2, 1), 'focus passed through')
    e.call(S['six_vfocus'], [0x7000, 2, 0])
    check(len(e.touches) == 3, 'no second cancel')
    tl = e.lines('T')
    check(tl[0] == 'D n=1 x=400 y=200' and tl[1].startswith('C why=focus act=3 n=1'), 'touch log %r' % tl)
    check(e.lines('F')[0] == 'mode=2 unsol=1 down=1', 'focus log')
    # down + up: no cancel
    e.call(S['six_touch'], [0x6000, 0, tsl, tsh], stack=[1, I, X, Y, 0, 0])
    e.call(S['six_touch'], [0x6000, 0, tsl, tsh], stack=[1, I, X, Y, 1, 0])
    e.call(S['six_vfocus'], [0x7000, 1, 0])
    e.call(S['six_vfocus'], [0x7000, 3, 0])
    check(len(e.touches) == 5, 'released touch is not cancelled')
    # watchdog: down, no event for 1.5 s
    e.call(S['six_touch'], [0x6000, 0, tsl, tsh], stack=[2, I, X, Y, 5, 1])
    e.max_delays = e.delays + 20
    e.call(thread[0][1], [thread[0][2]])
    check(len(e.touches) == 7 and e.touches[6][4] == 3 and e.touches[6][2] == 2, 'watchdog CANCEL with 2 pointers')
    check(e.lines('T')[-1].startswith('C why=timeout act=3 n=2'), 'watchdog log')

    # control: battery + passthrough
    def iob(at, t, pl):
        data = at + 0x100
        e.uc.mem_write(data, b'\xaa' * 4 + struct.pack('>H', t) + pl)
        e.uc.mem_write(at + 0x40, struct.pack('<4I', data, 0, 4, 4 + 2 + len(pl)))
        e.uc.mem_write(at, struct.pack('<2I', 0, at + 0x40))
        return at
    sp = iob(D + 0x1000, 23, fv(1, 85) + fv(2, 3600) + fv(3, 0))
    check(e.call(e.word(vp + 20), [CTL, 0, 23, sp]) == 0, 'battery handled (0)')
    check(e.lines('B') == ['level=85 time_s=3600 critical=0'], 'battery log %r' % e.lines('B'))
    check(e.files.get('/ramdisk/sdmods/aa_battery') == b'85 3600 0\n', 'battery file')
    check(not e.routed, 'battery not passed to lib')
    sp = iob(D + 0x1000, 5, b'\x08\x01')
    check(e.call(S['six_route'], [CTL, 0, 5, sp]) == 0x44 and e.routed[-1] == (CTL, 0, 5, sp), 'known type passed')
    sp = iob(D + 0x1000, 24, b'\x08\x02')
    check(e.call(S['six_route'], [CTL, 0, 24, sp]) == 0x44, 'unknown type 24 passed to lib after log')
    check(e.lines('U')[-1] == 'type=24 len=2 hex=0802', 'unknown logged')
    check(e.call(S['six_route'], [CTL, 0, 25, 0]) == 0x44, 'null shared_ptr')

    # shutdown -> byebye (session up from the channel open above? reset by later SDRs -> open again)
    e.uc.mem_write(D, b'\x00\x08\x08\x00')
    e.call(S['six_qout'], [0x5000, 2, D, 4])
    check(e.call(S['six_shutdown'], []) == 0xf00d, 'frontend result returned')
    check(e.byes == [(CTL, 7)], 'ByeByeRequest POWER_DOWN')
    check(e.lines('X')[-1].startswith('EV_SYSTEM_SHUTDOWN byebye=1'), 'shutdown log')
    e.uc.mem_write(D, msg)
    e.call(S['six_qout'], [0x5000, 0, D, len(msg)])   # new session, not yet open
    e.call(S['six_shutdown'], [])
    check(len(e.byes) == 1 and 'byebye=0' in e.lines('X')[-1], 'no byebye without open session')

    # only bye: no SDR rewrite, qout still watches for the session
    e = Emu(aa, lib, 'bye=1\n')
    e.site()
    check(e.lines('I') == ['lib=40000000 hooks=e'], 'bye only: qout + cmq + ctl hooks')
    e.uc.mem_write(D, msg)
    e.call(S['six_qout'], [0x5000, 0, D, len(msg)])
    check(e.sent[-1][2] == msg and '/ramdisk/sdmods/aa6_sdr' not in e.files, 'bye only: SDR unchanged, no mark')

    # ui with nothing to say: field 11 not added, myou only
    e = Emu(aa, lib, 'ui=1\nmyou=2\n')
    e.site()
    e.uc.mem_write(D, msg)
    e.call(S['six_qout'], [0x5000, 0, D, len(msg)])
    ms = parse([f for f in parse([f for f in parse(e.sent[-1][2][2:]) if f[0] == 1][1][2]) if f[0] == 3][0][2])
    check(parse([f for f in ms if f[0] == 4][0][2]) == parse(VC) and (9, 0, 2) in ms, 'empty AVC skipped, myou=2')

    # ---- RC33: ChannelOpenResponse through ChannelManager::queueOutgoing (the real path) ----
    e = Emu(aa, lib, ALL)
    e.site()
    e.uc.mem_write(D, msg)
    e.call(S['six_qout'], [0x5000, 0, D, len(msg)])
    check(e.files['/ramdisk/sdmods/aa6_sdr'] == b'1', 'rc33: mark set by SDR')
    e.uc.mem_write(D, b'\x00\x08\x08\x00')
    check(e.call(S['six_cmq'], [0x5100, 3, 1, D], stack=[4]) == 0x52, 'rc33: cmq result passed through')
    check(e.cmq[-1] == (0x5100, 3, 1, b'\x00\x08\x08\x00'), 'rc33: cmq arguments unchanged: %r' % (e.cmq[-1],))
    check(e.files['/ramdisk/sdmods/aa6_sdr'] == b'0' and e.lines('S')[-1] == 'channel open ch=3 -> sdr accepted',
          'rc33: channel open via ChannelManager clears mark')
    n_s = len(e.lines('S'))
    e.call(S['six_cmq'], [0x5100, 4, 1, D], stack=[4])
    e.uc.mem_write(D, b'\x80\x01\x08\x00')
    e.call(S['six_cmq'], [0x5100, 4, 1, D], stack=[4])
    check(len(e.lines('S')) == n_s and len(e.cmq) == 3, 'rc33: later messages only passed through')
    e.call(S['six_shutdown'], [])
    check(e.byes[-1] == (CTL, 7), 'rc33: ByeBye after accept through ChannelManager')

    # ---- RC33: fallback removes our radio service ----
    e = Emu(aa, lib, ALL + 'radio=1\n')
    e.site()
    for k in range(3):
        e.uc.mem_write(D, msg)
        e.call(S['six_qout'], [0x5000, 0, D, len(msg)])
    out = e.sent[-1][2]
    svcs = [f[2] for f in parse(out[2:]) if f[0] == 1]
    check(svcs == SVC[:5], 'rc33: fallback SDR = original services without radio')
    check([f for f in parse(out[2:]) if f[0] != 1] == [f for f in parse(SDR) if f[0] != 1], 'rc33: fallback keeps other fields, no field 12')
    check('sdr fallback in=%d out=%d removed_services=1' % (len(SDR), len(out) - 2) == e.lines('S')[-1], e.lines('S')[-1])
    e.uc.mem_write(D, msg)
    e.call(S['six_qout'], [0x5000, 0, D, len(msg)])
    check(e.sent[-1][2] == out and len([l for l in e.lines('E') if 'sdr fallback' in l]) == 1, 'rc33: fallback stays, logged once')

    # ---- RC33: radio only (no ui/myou): list unchanged but counted by the safety net ----
    e = Emu(aa, lib, 'radio=1\nnavtrace=0\nmedia=0\n')
    e.site()
    e.uc.mem_write(D, msg)
    e.call(S['six_qout'], [0x5000, 0, D, len(msg)])
    check(e.sent[-1][2] == msg and e.files['/ramdisk/sdmods/aa6_sdr'] == b'1', 'rc33: radio only: same bytes, mark set')

    # ---- RC33: car local media logger ----
    e = Emu(aa, lib, ALL + 'cmedia=1\n')
    e.site()
    regs = [c for c in e.calls if c[0] == 'register']
    cid = regs[-1][3]
    check(regs and cid == max(9, e.reg_ok_from) and len(regs) == cid - 8, 'cmedia: registered with the first free id: %r' % regs)
    ep = regs[-1][2]
    check(e.word(ep + 0xc) == cid and e.word(ep + 8) == B.GAL, 'cmedia: endpoint id and router')
    vt = e.word(ep)
    check([e.word(vt + 4 * i) for i in (2, 4, 5, 7)] == [S['cm_closed'], S['cm_opened'], S['cm_route'], S['cm_disc']],
          'cmedia: vtable slots closed/opened/route/disc')
    check(e.word(vt + 4 * 3) == LIB + 0x82844 and e.word(vt + 4 * 6) == LIB + 0x6e190, 'cmedia: mayOpenChannel/handleRawMessage from the base class')
    e.uc.mem_write(D, msg)
    e.call(S['six_qout'], [0x5000, 0, D, len(msg)])
    svcs = [f[2] for f in parse(e.sent[-1][2][2:]) if f[0] == 1]
    check(len(svcs) == 7 and parse(svcs[6]) == [(1, 0, cid), (16, 2, b'')], 'cmedia: Service {id, field 16 {}} appended: %r' % svcs[6:])
    e.call(e.word(vt + 4 * 7), [ep, 0xb000])
    e.call(e.word(vt + 4 * 4), [ep, 7])
    check(e.uc.mem_read(ep + 4, 2) == b'\x01\x07', 'cmedia: base onChannelOpened ran (open, channel 7)')
    io, sp = D + 0x1000, D + 0x1100
    pay = b'\x80\x01' + bytes(range(1, 120))
    e.uc.mem_write(D + 0x1200, pay)
    e.uc.mem_write(io, struct.pack('<4I', D + 0x1200, 0, 0, len(pay)))
    e.uc.mem_write(sp, struct.pack('<2I', 0, io))
    check(e.call(e.word(vt + 4 * 5), [ep, 7, 0x8001, sp]) == 0, 'cmedia: route returns 0')
    check(e.call(e.word(vt + 4 * 5), [ep, 7, 0x8002, 0]) == 0, 'cmedia: route with null buffer')
    lg = e.log.decode().splitlines()
    check(any(l.endswith('O ch=7') for l in lg) and any('M type=8001 len=119 hex=' + bytes(range(1, 97)).hex() == l.split(' ', 1)[1] for l in lg)
          and any(l.endswith('M type=8002 len=0 hex=') for l in lg), 'cmedia: O and M lines')
    for k in range(3):
        e.uc.mem_write(D, msg)
        e.call(S['six_qout'], [0x5000, 0, D, len(msg)])
    check(e.sent[-1][2] == msg, 'cmedia: fallback sends the list without the media service')
    e = Emu(aa, lib, 'cmedia=1\nnavtrace=0\nmedia=0\n')
    e.site()
    check([c for c in e.calls if c[0] == 'register'] and e.word(LIB + L_QOUT_GOT) == S['six_qout'], 'cmedia alone: sdr hook + registration')

    # ---- RC36: protocol trace, outgoing side and control channel ----
    e = Emu(aa, lib, ALL + 'trace=1\n')
    e.site()
    msg = bytes([0x80, 0x03, 0x08, 0x07])
    e.uc.mem_write(D, msg)
    e.call(S['six_qout'], [0x5000, 5, D, len(msg)])
    out = [l for l in e.lines('>') if l.startswith('ch=')]
    check(out and out[-1] == 'ch=5 type=8003 len=2 #1' and e.sent[-1][2] == msg, f'trace: outgoing message logged and passed on {out}')
    check(any(l == '  hex 0 0807' for l in e.log.decode().splitlines()), 'trace: outgoing payload')
    e = Emu(aa, lib, ALL)
    e.site()
    e.uc.mem_write(D, msg)
    e.call(S['six_qout'], [0x5000, 5, D, len(msg)])
    check(not [l for l in e.lines('>') if l.startswith('ch=')], 'trace off: no trace lines')
    # ---- RC37: vr_media, car_name, ping_to, fuel in the service list ----
    msg = b'\x00\x06' + SDR
    e = Emu(aa, lib, 'navtrace=0\nvr_media=1\ncar_name=Golf\nping_to=8000\nfuel=1\n')
    e.site()
    e.uc.mem_write(D, msg)
    e.call(S['six_qout'], [0x5000, 0, D, len(msg)])
    top = parse(e.sent[-1][2][2:])
    check([f for f in top if f[0] == 13] == [(13, 0, 8)], f'rc37: session_configuration bit 8 {[f for f in top if f[0] == 13]}')
    check([f[2] for f in top if f[0] == 14] == [b'Golf'], 'rc37: display_name')
    cc = [f[2] for f in top if f[0] == 16]
    check(len(cc) == 1 and parse(parse(cc[0])[0][2]) == [(1, 0, 8000)], 'rc37: ping timeout')
    sens_in = [s for s in SVC if any(f[0] == 2 for f in parse(s))]
    sens_out = [s for s in (f[2] for f in top if f[0] == 1) if any(g[0] == 2 for g in parse(s))]
    if sens_in:
        a = parse([f for f in parse(sens_in[0]) if f[0] == 2][0][2])
        b = parse([f for f in parse(sens_out[0]) if f[0] == 2][0][2])
        check(b == a + [(3, 0, 1)], f'rc37: fuel type appended to the sensor service {b}')
    check([f for f in top if f[0] not in (1, 13, 14, 16)] == [f for f in parse(SDR) if f[0] not in (1, 13, 14, 16)], 'rc37: other top level fields unchanged')
    check('# cfg37 vr_media=1 ping_to=8000 fuel=1 car_name=Golf' in e.log.decode().splitlines(), 'rc37: cfg line')
    e = Emu(aa, lib, 'navtrace=0\nbye=1\n')
    e.site()
    e.uc.mem_write(D, msg)
    e.call(S['six_qout'], [0x5000, 0, D, len(msg)])
    check(e.sent[-1][2] == msg, 'rc37 keys off: SDR untouched')
    # ---- RC38: phone_gps hides the car position sensors ----
    VW = [1, 3, 8, 10, 13, 20, 21]                       # what the VW library offers
    sens = b''.join(fl(1, fv(1, t)) for t in VW) + fv(2, 256)
    SVC2 = [fv(1, 1) + fl(2, sens)] + SVC[1:]
    SDR2 = b''.join(fl(1, s) for s in SVC2) + fl(2, b'Volkswagen') + fv(13, 0)
    msg2 = b'\x00\x06' + SDR2
    a = parse(sens)

    def sensors(cfgtxt):
        e = Emu(aa, lib, cfgtxt)
        e.site()
        e.uc.mem_write(D, msg2)
        e.call(S['six_qout'], [0x5000, 0, D, len(msg2)])
        top = parse(e.sent[-1][2][2:])
        so = [s for s in (f[2] for f in top if f[0] == 1) if any(g[0] == 2 for g in parse(s))]
        return e, top, parse([f for f in parse(so[0]) if f[0] == 2][0][2])
    types = lambda fs: [parse(f[2])[0][2] for f in fs if f[0] == 1]
    e, top, b = sensors('navtrace=0\nphone_gps=1\n')
    check(types(b) == [3, 8, 10, 13, 20], f'rc38: phone_gps=1 drops location and satellites {types(b)}')
    check(not [f for f in b if f[0] == 2], 'rc38: location_characterization dropped')
    check([f for f in top if f[0] != 1] == [f for f in parse(SDR2) if f[0] != 1], 'rc38: top level unchanged')
    check([f[2] for f in top if f[0] == 1][1:] == SVC2[1:], 'rc38: other services byte-identical')
    lg = e.log.decode().splitlines()
    check('# cfg38 phone_gps=1 nav_back=0' in lg, 'rc38: cfg line')
    check(any(l.endswith('S sensors dropped=2 kept=5') for l in lg), f'rc38: S sensors line {[l for l in lg if "sensors" in l]}')
    e, top, b = sensors('navtrace=0\nphone_gps=2\nfuel=3\n')
    check(types(b) == [3, 8, 10, 13], f'rc38: phone_gps=2 also drops gyro {types(b)}')
    check(b[-1] == (3, 0, 3), 'rc38: fuel still appended with phone_gps')
    e, top, b = sensors('navtrace=0\nfuel=3\n')
    check(b == a + [(3, 0, 3)], 'rc38: phone_gps off, sensors unchanged')
    e = Emu(aa, lib, 'navtrace=0\nbye=1\ngps_lead=500\n')
    e.site()
    e.uc.mem_write(D, msg2)
    e.call(S['six_qout'], [0x5000, 0, D, len(msg2)])
    check(e.sent[-1][2] == msg2, 'rc38: gps_lead alone leaves the SDR untouched')
    # ---- RC38 nav_back: navigation key when the radio hands the screen back ----
    X, Y, I = D + 0x800, D + 0x840, D + 0x880
    def nb(cfgtxt):
        e = Emu(aa, lib, cfgtxt)
        e.keys = []
        e.site()
        e.uc.mem_write(X, struct.pack('<2I', 400, 410))
        e.uc.mem_write(Y, struct.pack('<2I', 200, 210))
        e.uc.mem_write(I, struct.pack('<2I', 0, 1))
        return e
    tap = lambda e: [e.call(S['six_touch'], [0x6000, 0, 1, 0], stack=[1, I, X, Y, act, 0]) for act in (0, 1)]
    e = nb('navtrace=0\ntouch=1\nnav_back=2\n')
    e.call(S['six_vfocus'], [0x7000, 1, 0])
    check(not e.keys, 'nav_back: first focus of the session sends no key')
    e.call(S['six_vfocus'], [0x7000, 2, 0])
    e.call(S['six_vfocus'], [0x7000, 1, 0])
    check(not e.keys, 'nav_back: no InputSource seen yet, no key')
    tap(e)
    e.call(S['six_vfocus'], [0x7000, 2, 0])
    check(not e.keys, 'nav_back: no key on focus loss')
    e.call(S['six_vfocus'], [0x7000, 1, 0])
    check([(k[0], k[2], k[3], k[4]) for k in e.keys] == [(0x6000, 65538, 1, 0), (0x6000, 65538, 0, 0)], f'nav_back=2: KEYCODE_NAVIGATION down and up {e.keys}')
    check(e.keys[1][1] - e.keys[0][1] == 50_000_000, 'nav_back: 50 ms between down and up')
    check(e.foci[-1] == (0x7000, 1, 0), 'nav_back: focus passed through')
    check(e.lines('K') == ['nav key sent after focus 2 -> 1 rc=0'], f"nav_back: K line {e.lines('K')}")
    e.call(S['six_vfocus'], [0x7000, 1, 0])
    check(len(e.keys) == 2, 'nav_back: repeated focus 1 sends nothing')
    e.call(S['six_vfocus'], [0x7000, 3, 0])
    e.call(S['six_vfocus'], [0x7000, 1, 0])
    check(len(e.keys) == 4, 'nav_back: also after a transient native screen')
    check('# cfg38 phone_gps=0 nav_back=2' in e.log.decode().splitlines(), 'nav_back: cfg line')
    e = nb('navtrace=0\ntouch=1\n')
    tap(e)
    e.call(S['six_vfocus'], [0x7000, 2, 0])
    e.call(S['six_vfocus'], [0x7000, 1, 0])
    check(not e.keys, 'nav_back off: no key')
    e = nb('navtrace=0\nnav_back=2\n')
    check(e.word(0x17635c) == S['six_vfocus'], 'nav_back alone installs the focus hook')
    tap(e)
    e.call(S['six_vfocus'], [0x7000, 2, 0])
    e.call(S['six_vfocus'], [0x7000, 1, 0])
    check(len(e.keys) == 2, 'nav_back without touch=: key sent')
    # nav_back=1: only while the phone is guiding
    back = lambda e: (e.call(S['six_vfocus'], [0x7000, 2, 0]), e.call(S['six_vfocus'], [0x7000, 1, 0]))
    e = nb('navtrace=0\ntouch=1\nnav_back=1\n')
    tap(e)
    back(e)
    check(not e.keys and e.lines('K') == ['no nav key after focus 2 -> 1: no active guidance'], f"nav_back=1 without nav module: no key {e.lines('K')}")
    e = nb('navtrace=1\ntouch=1\nnav_back=1\n')
    tap(e)
    back(e)
    check(not e.keys, 'nav_back=1: no status and no guidance yet: no key')
    e.call(S['cb_status'], [0, 1])
    back(e)
    check(len(e.keys) == 2, 'nav_back=1: status ACTIVE: key')
    e.call(S['cb_status'], [0, 2])
    back(e)
    check(len(e.keys) == 2, 'nav_back=1: status INACTIVE: no key')
    e.call(S['cb_status'], [0, 3])
    back(e)
    check(len(e.keys) == 4, 'nav_back=1: REROUTING counts as guiding')
    e = nb('navtrace=1\ntouch=1\nnav_back=1\n')
    tap(e)
    e.call(S['cb_distance'], [0, 300, 20, 300000], stack=[1])
    back(e)
    check(len(e.keys) == 2, 'nav_back=1: no status but distance message just now: key')
    e.clock += 31_000_000_000
    back(e)
    check(len(e.keys) == 2, 'nav_back=1: last guidance 31 s ago: no key')
    # ---- RC39: compass in the sensor service, one-shot messages after the list was accepted ----
    COR = b'\x00\x08\x08\x00'                      # ChannelOpenResponse
    e, top, b = sensors('navtrace=0\nbye=1\ncompass=1\ncall_avail=1\nsdu=1\n')
    check(types(b) == VW + [2] and [f for f in b if f[0] == 2] == [(2, 0, 256)], f'rc39: compass sensor appended {types(b)}')
    check('# cfg39 compass=1 call_avail=1 sdu=1 ui_upd=0 car=0' in e.log.decode().splitlines(), 'rc39: cfg line')
    sens_svc = [s for s in (f[2] for f in top if f[0] == 1) if any(g[0] == 2 for g in parse(s))][0]
    n0 = len(e.sent)
    e.uc.mem_write(D, b'\x80\x01\x08\x01')
    e.call(S['six_qout'], [0x5000, 3, D, 4])
    check(len(e.sent) == n0 + 1, 'rc39: nothing extra before the phone accepted the list')
    e.uc.mem_write(D, COR)
    e.call(S['six_qout'], [0x5000, 0, D, len(COR)])
    check(len(e.sent) == n0 + 2 and e.sent[-1][2] == COR, 'rc39: ChannelOpenResponse itself goes first')
    e.uc.mem_write(D, b'\x80\x01\x08\x01')
    e.call(S['six_qout'], [0x5000, 3, D, 4])
    new = e.sent[n0 + 2:]
    check(len(new) == 3 and new[2][1:] == (3, b'\x80\x01\x08\x01'), f'rc39: two messages before the next regular one {[(x[1], x[2][:4]) for x in new]}')
    check(new[0] == (0x5000, 0, b'\x00\x18\x08\x01'), 'rc39: CallAvailabilityStatus available')
    check(new[1][:2] == (0x5000, 0) and new[1][2][:2] == b'\x00\x1a' and parse(new[1][2][2:]) == [(1, 2, sens_svc)], 'rc39: ServiceDiscoveryUpdate carries the sensor service as sent')
    check(len(e.lines('P')) == 2 and e.lines('P')[0].startswith('sent CallAvailabilityStatus(24)') and e.lines('P')[1].startswith('sent ServiceDiscoveryUpdate(26)'), f"rc39: P lines {e.lines('P')}")
    e.call(S['six_qout'], [0x5000, 3, D, 4])
    check(len(e.sent) == n0 + 6, 'rc39: only once per session')
    e, top, b = sensors('navtrace=0\nphone_gps=2\ncompass=1\n')
    check(2 not in types(b), 'rc39: phone_gps=2 wins over compass')
    # ui_upd: 0x8009 on the video channel once that channel was seen
    e = Emu(aa, lib, 'navtrace=0\nui=1\nui_t=20\nui_theme=2\nui_upd=1\n')
    e.site()
    e.uc.mem_write(D, msg2)
    e.call(S['six_qout'], [0x5000, 0, D, len(msg2)])
    e.uc.mem_write(D, COR)
    e.call(S['six_qout'], [0x5000, 0, D, len(COR)])
    n0 = len(e.sent)
    e.uc.mem_write(D, b'\x80\x01\x08\x01')
    e.call(S['six_qout'], [0x5000, 3, D, 4])
    check(len(e.sent) == n0 + 1, 'rc39 ui_upd: waits for the video channel')
    IO, PAY = D + 0x900, D + 0xa00
    reply = b'\x80\x0a\x0a\x02\x20\x01'
    e.uc.mem_write(PAY, reply)
    e.uc.mem_write(IO, struct.pack('<4I', PAY, 0, 0, len(reply)))
    e.uc.mem_write(D + 0x980, struct.pack('<2I', 0, IO))
    r = e.call(S['six_vroute'], [0x7000, 2, 0x800a, D + 0x980])
    check(r == 0 and e.lines('P')[-1] == 'phone answered UpdateUiConfigReply(0x800a) len=4 hex=0a022001', f"rc39 ui_upd: reply swallowed and logged {e.lines('P')}")
    e.uc.mem_write(D, b'\x80\x01\x08\x01')
    e.call(S['six_qout'], [0x5000, 3, D, 4])
    u = e.sent[-2]
    check(u[1] == 2 and u[2][:2] == b'\x80\x09', f'rc39 ui_upd: 0x8009 on the video channel {u[1]} {u[2][:2]}')
    avc = parse(parse(u[2][2:])[0][2])
    check((4, 0, 2) in avc and any(f[0] == 7 for f in avc), f'rc39 ui_upd: carries theme and margins {avc}')
    e.call(S['six_qout'], [0x5000, 3, D, 4])
    check(len([x for x in e.sent if x[2][:2] == b'\x80\x09']) == 1, 'rc39 ui_upd: once per session')
    # ---- RC41 car=1: vehicle sensors from /ramdisk/sdmods/aa_car ----
    e, top, b = sensors('navtrace=0\nbye=1\ncar=1\ncompass=1\n')
    check(types(b) == VW + [2, 6, 7, 11, 17], f'rc41: car sensors appended {types(b)}')
    e, top, b = sensors('navtrace=0\nbye=1\ncar=1\nphone_gps=1\n')
    check(types(b) == [3, 8, 10, 13, 20, 6, 7, 11, 17], f'rc41: with phone_gps {types(b)}')

    CF = '/ramdisk/sdmods/aa_car'
    SS = D + 0xc00                               # SensorSource object of the OEM calls
    e = Emu(aa, lib, 'navtrace=0\ngps=1\ncar=1\n')
    rep = []
    for name, a_ in (('pb', 0x89ae0), ('fuel', 0x89c48), ('env', 0x88238), ('light', 0x8ae4c)):
        def h(uc, addr, size, _, name=name, e=e):
            sp = uc.reg_read(B.UC_ARM_REG_SP)
            rep.append((name, e.reg(0), e.reg(1) & 0xff, e.reg(2), e.reg(3) & 0xff, e.word(sp), e.word(sp + 4) & 0xff, e.word(sp + 8)))
            e.ret(0)
        e.uc.hook_add(B.UC_HOOK_CODE, h, begin=LIB + a_, end=LIB + a_)
    e.uc.hook_add(B.UC_HOOK_CODE, lambda uc, a_, s_, _, e=e: e.ret(0), begin=LIB + 0x8a0e8, end=LIB + 0x8a0e8)
    e.uc.mem_write(SS + 0x28, b'\xff' * (8 * 21))
    e.site()
    th = [c for c in e.calls if c[0] == 'thread' and c[1] == S['car_main']]
    check(len(th) == 1 and b'B fns=f thread=1' in e.log, f'rc41: thread started, all four functions found {e.log[-120:]}')
    CS = th[0][2]
    tick = lambda: e.call(S['car_tick'], [CS])
    check(tick() == 0 and e.log.count(b'E no file') == 1, 'rc41: no file: nothing sent, logged')
    tick()
    check(e.log.count(b'E no file') == 1, 'rc41: error logged once')
    e.files[CF] = b'pbrake=1\nrange_km=420\ntemp_c10=-35\nlight=1\nrpm=900\n'
    check(tick() == 0 and not rep and b'E no sensor source' in e.log, 'rc41: no OEM sensor call yet: nothing sent')
    e.call(e.word(0x1761b4), [SS, 13900, 0, 1], [0, 5])          # speed report of the OEM code -> SensorSource known
    spd = lambda: e.call(e.word(0x1761b4), [SS, 13900, 0, 1], [0, 5])
    check(tick() == 4 and not rep, 'rc44: four values due, the car thread itself calls nothing in the library')
    spd()
    check(len(rep) == 4, f'rc44: the OEM speed report sends them {rep}')
    check(rep[0][:3] == ('pb', SS, 1), f'rc41: parking brake {rep[0]}')
    check(rep[1] == ('fuel', SS, 0, 0, 1, 420000, 1, 0), f'rc41: range in metres {rep[1]}')
    check(rep[2][:4] == ('env', SS, 1, (-3500) & 0xffffffff) and rep[2][4] == 0, f'rc41: temperature_e3 {rep[2]}')
    check(rep[3][:4] == ('light', SS, 1, 2) and rep[3][4] == 0, f'rc41: low beam = HEAD_LIGHT_STATE_ON {rep[3]}')
    check(b'C pbrake=1 range_km=420 temp_c10=-35 light=1' in e.log, 'rc41: C line')
    spd()
    check(len(rep) == 4, 'rc44: nothing due: speed report sends nothing more')
    n0 = len(rep)
    for k in range(5):
        tick()
        spd()
    check(len(rep) - n0 == 4, f'rc41: unchanged values go out once in five seconds, not every second {len(rep) - n0}')
    e.files[CF] = b'pbrake=0\nrange_km=40\ntemp_c10=-35\n'
    n0 = len(rep)
    tick()
    spd()
    new = rep[n0:]
    check(('pb', SS, 0) in [x[:3] for x in new] and ('fuel', SS, 0, 0, 1, 40000, 1, 1) in new, f'rc41: change reported at once, low fuel below 60 km {new}')
    check(not [x for x in new if x[0] == 'light'], 'rc41: value missing in the file is not reported')
    # session over: OEM sensor calls stop. Due values are dropped, nothing is called.
    e.files[CF] = b'pbrake=1\nrange_km=41\ntemp_c10=-30\nlight=2\n'
    tick()                                        # due, but no speed report follows
    e.clock += 3_000_000_000
    n0 = len(rep)
    check(tick() == 0 and len(rep) == n0, 'rc41: OEM sensor calls stopped (session over): nothing sent')
    SS2 = D + 0xe00                               # next session: new SensorSource object
    e.uc.mem_write(SS2 + 0x28, b'\xff' * (8 * 21))
    e.call(e.word(0x1761b4), [SS2, 0, 0, 1], [0, 5])
    check(len(rep) == n0, 'rc44: values that were due in the old session are not sent into the new one unasked')
    tick()
    e.call(e.word(0x1761b4), [SS2, 0, 0, 1], [0, 5])
    new = rep[n0:]
    check(len(new) == 4 and all(x[1] == SS2 for x in new), f'rc44: new session: all values again, on the new object only {new}')
    e.files[CF] = b'pbrake=7x\nrange_km=99999\ntemp_c10=9999\nlight=5\ngarbage\n=\n'
    n0 = len(rep)
    tick()
    e.call(e.word(0x1761b4), [SS2, 0, 0, 1], [0, 5])
    new = rep[n0:]
    check([x[:3] for x in new] == [('pb', SS2, 1)], f'rc41: out of range values are dropped {new}')
    e = Emu(aa, lib, 'navtrace=0\ngps=1\n')
    e.site()
    check(not [c for c in e.calls if c[0] == 'thread' and c[1] == S['car_main']], 'rc41: car off: no thread')
    print(f'emu_rc41: {B.checks} checks OK')


if __name__ == '__main__':
    main()
