#!/usr/bin/env python3
"""RC64 plat=1 (plat.c) inside the real RC64 binary (unicorn, host-only).

Usage: emu_rc64.py AndroidAuto.RC64-AA7I aa.sym

Touch side through six_touch, receive side through six_route, both with a
minimal six state (emu_rc60): reportTouch, queueOutgoing and the library's
routeMessage are "bx lr" stubs that record their arguments. Checks: a touch
DOWN sends PingRequest {timestamp = now_us | kind 1 << 32} on channel 0 behind
the real reportTouch; the matching PingResponse is not shown to the library
and gives a P line with rtt and vgap; no ping within 200 ms of the last one,
none without a picture in the last second, none when the router's
ChannelManager pointer is 0; a PingRequest of the phone is answered by the
library first and then followed by a ping of kind 2; a foreign PingResponse
(timestamp 0) still reaches the library; S line after 10 s; plat=0 sends
nothing and allocates no state.
"""
import re
import struct
import sys
import emu_rc50 as E50
import emu_rc60 as E60
from unicorn import UC_HOOK_CODE
from unicorn.arm_const import UC_ARM_REG_CPSR, UC_ARM_REG_SP, UC_ARM_REG_LR, UC_ARM_REG_R0

r9 = E50.r9
check = E50.check
CFG_PLAT = 0x6bc                    # struct cfg offset (cfg.c, RC64)
SIX_QOUT, SIX_ROUTE, SIX_ROUTER = 176, 188, 628   # six_state offsets (six.c)
FAKE = E60.FAKE
QOUT, ROUTE, ROUTER = FAKE + 0x3e0, FAKE + 0x3e8, r9.DATA + 0x6000
IO = r9.DATA + 0x7000


def setup(e, S, cm=1):
    P = E60.setup(e, S)
    e.sent, e.routed = [], []
    e.uc.mem_write(QOUT, struct.pack('<I', E60.BXLR))
    e.uc.mem_write(ROUTE, struct.pack('<I', E60.BXLR))
    e.uc.mem_write(FAKE + SIX_QOUT, struct.pack('<I', QOUT))
    e.uc.mem_write(FAKE + SIX_ROUTE, struct.pack('<I', ROUTE))
    e.uc.mem_write(FAKE + SIX_ROUTER, struct.pack('<I', ROUTER))
    e.uc.mem_write(ROUTER + 0x4fc, struct.pack('<I', 0x1234 if cm else 0))

    def on_qout(uc, a, s, u):
        r = [e.reg(i) for i in range(4)]
        e.sent.append((r[0], r[1], bytes(uc.mem_read(r[2], r[3])), len(e.reported)))
    e.uc.hook_add(UC_HOOK_CODE, on_qout, begin=QOUT, end=QOUT)
    e.uc.hook_add(UC_HOOK_CODE, lambda uc, a, s, u: e.routed.append((e.reg(1), e.reg(2), len(e.sent))), begin=ROUTE, end=ROUTE)
    return P


def route(e, S, typ, payload, at):
    """six_route(self, ch 0, type, shared_ptr<IoBuffer>) on the receive thread"""
    uc = e.uc
    e.clock = at
    msg = struct.pack('>H', typ) + payload
    uc.mem_write(IO + 0x100, msg)
    uc.mem_write(IO + 0x40, struct.pack('<4I', IO + 0x100, 0, 0, len(msg)))     # IoBuffer: base, ?, offset, end
    uc.mem_write(IO, struct.pack('<2I', 0, IO + 0x40))                          # shared_ptr: [1] = object
    uc.reg_write(UC_ARM_REG_CPSR, 0x10)
    uc.reg_write(UC_ARM_REG_SP, r9.base.STACK - 0x100)
    for i, v in enumerate((0x7700, 0, typ, IO)):
        uc.reg_write(r9.base.R[i], v)
    uc.reg_write(UC_ARM_REG_LR, r9.STOP)
    uc.emu_start(S['six_route'], r9.STOP, count=2_000_000)
    return uc.reg_read(UC_ARM_REG_R0)


def ping(now, kind):
    v = (now & 0xffffffff) | (kind << 32)
    return b'\x00\x0b\x08' + bytes([(v >> (7 * i)) & 0x7f | (0x80 if i < 4 else 0) for i in range(5)])


def pl(e):
    return [l for l in e.log.decode('latin-1').splitlines() if re.match(r'^(P \d+ k=|S \d+ t=)', l)]


def plat_ptr(e, S):
    return struct.unpack('<I', e.uc.mem_read(S['cfg_state'] + CFG_PLAT, 4))[0]


def main():
    path, S = sys.argv[1], E60.syms(sys.argv[2])
    A = 20_000_000
    e = E60.Emu(path, {'/ramdisk/sdmods/aa.cfg': 'plat=1\n'})
    r9.video_obj(e)
    E60.frame(e, A)                                    # config loaded by the first picture
    P = setup(e, S)
    check(plat_ptr(e, S) == 0, 'no state before the first touch')
    E60.touch(e, S, P, 0, A + 50_000)                  # DOWN: state is made now, no picture seen by it yet
    check(plat_ptr(e, S) != 0, 'state allocated on the first touch')
    check(not e.sent and len(e.reported) == 1, 'no ping before the first picture after the state exists %r' % e.sent)
    E60.frame(e, A + 100_000)
    E60.touch(e, S, P, 1, A + 110_000)                 # UP: never a ping
    check(not e.sent, 'UP sends no ping')
    E60.touch(e, S, P, 0, A + 400_000)                 # DOWN 300 ms after the picture
    check(len(e.sent) == 1, 'DOWN sends one ping %r' % e.sent)
    check(e.sent[0][0] == ROUTER and e.sent[0][1] == 0, 'through the router on channel 0')
    check(e.sent[0][2] == ping(A + 400_000, 1), 'PingRequest with now_us and kind 1: %s' % e.sent[0][2].hex())
    check(e.sent[0][3] == 3, 'ping goes out behind the real reportTouch (%d)' % e.sent[0][3])
    n = len(e.routed)
    rc = route(e, S, 12, ping(A + 400_000, 1)[2:], A + 409_000)
    check(rc == 0 and len(e.routed) == n, 'our PingResponse is not shown to the library')
    L = pl(e)
    check(L == ['P %u k=1 rtt=9000 vgap=300000' % (A + 409_000)], 'P line %r' % L)
    E60.touch(e, S, P, 1, A + 420_000)
    E60.touch(e, S, P, 0, A + 500_000)                 # 100 ms after the last ping
    check(len(e.sent) == 1, 'no second ping within 200 ms')
    E60.touch(e, S, P, 1, A + 520_000)
    E60.touch(e, S, P, 0, A + 1_200_000)               # last picture 1.1 s ago
    check(len(e.sent) == 1, 'no ping without a picture in the last second')
    # the phone's ping: library first, then ours with kind 2
    E60.frame(e, A + 1_250_000)
    n = len(e.routed)
    route(e, S, 11, b'\x08\x99\xb9\xb1\xb0\x85\x97\x27\x10\x00', A + 1_300_000)
    check(len(e.routed) == n + 1 and e.routed[-1][1] == 11 and e.routed[-1][2] == 1, 'phone ping reaches the library before our ping')
    check(len(e.sent) == 2 and e.sent[1][2] == ping(A + 1_300_000, 2), 'ping of kind 2 after the phone ping %r' % e.sent[1:])
    rc = route(e, S, 12, ping(A + 1_300_000, 2)[2:], A + 1_304_000)
    check(rc == 0 and pl(e)[-1] == 'P %u k=2 rtt=4000 vgap=50000' % (A + 1_304_000), 'P line kind 2 %r' % pl(e)[-1:])
    # foreign PingResponse (dongle replacement ping, timestamp 0) -> library
    n = len(e.routed)
    route(e, S, 12, b'\x08\x00', A + 1_310_000)
    check(len(e.routed) == n + 1 and e.routed[-1][1] == 12, 'foreign PingResponse still reaches the library')
    check(len(pl(e)) == 2, 'and gives no line')
    # other message types untouched
    n = len(e.routed)
    route(e, S, 15, b'', A + 1_320_000)
    check(len(e.routed) == n + 1 and len(e.sent) == 2, 'other control messages pass, no ping')
    # router shut down: no ping from the touch thread
    e.uc.mem_write(ROUTER + 0x4fc, struct.pack('<I', 0))
    E60.frame(e, A + 2_000_000)
    E60.touch(e, S, P, 0, A + 2_050_000)
    check(len(e.sent) == 2, 'no ping when the ChannelManager pointer is 0')
    e.uc.mem_write(ROUTER + 0x4fc, struct.pack('<I', 0x1234))
    # S line 10 s after the first answer (window start A + 409 ms)
    E60.touch(e, S, P, 1, A + 2_060_000)
    E60.frame(e, A + 10_400_000)
    E60.touch(e, S, P, 0, A + 10_410_000)
    route(e, S, 12, ping(A + 10_410_000, 1)[2:], A + 10_425_000)
    s = [l for l in pl(e) if l.startswith('S ')]
    check(s == ['S %u t=2/24000/15000 p=1/4000/4000 lost=0' % (A + 10_425_000)], 'S line %r' % s)
    # an answer that never comes counts as lost with the next ping of that kind
    E60.touch(e, S, P, 1, A + 10_430_000)
    E60.frame(e, A + 13_000_000)
    E60.touch(e, S, P, 0, A + 13_010_000)              # open ping, no answer
    E60.touch(e, S, P, 1, A + 13_020_000)
    E60.frame(e, A + 16_000_000)
    E60.touch(e, S, P, 0, A + 16_010_000)
    route(e, S, 12, ping(A + 16_010_000, 1)[2:], A + 16_020_000)
    E60.touch(e, S, P, 1, A + 16_030_000)
    E60.frame(e, A + 26_500_000)
    E60.touch(e, S, P, 0, A + 26_510_000)
    route(e, S, 12, ping(A + 26_510_000, 1)[2:], A + 26_520_000)
    s = [l for l in pl(e) if l.startswith('S ')]
    check(s[-1] == 'S %u t=2/20000/10000 p=0/0/0 lost=1' % (A + 26_520_000), 'lost counted %r' % s[-1:])
    # plat=0: nothing
    e = E60.Emu(path, {'/ramdisk/sdmods/aa.cfg': 'plat=0\n'})
    r9.video_obj(e)
    E60.frame(e, A)
    P = setup(e, S)
    E60.touch(e, S, P, 0, A + 50_000)
    E60.frame(e, A + 100_000)
    E60.touch(e, S, P, 1, A + 110_000)
    E60.touch(e, S, P, 0, A + 400_000)
    route(e, S, 11, b'\x08\x01\x10\x00', A + 500_000)
    check(not e.sent and not pl(e) and plat_ptr(e, S) == 0, 'plat=0: no ping, no line, no state')
    check(len(e.reported) == 3 and e.routed[-1][1] == 11, 'plat=0: touch and phone ping pass unchanged')
    print('emu_rc64: %d checks OK' % E50.n_ok)


if __name__ == '__main__':
    main()
