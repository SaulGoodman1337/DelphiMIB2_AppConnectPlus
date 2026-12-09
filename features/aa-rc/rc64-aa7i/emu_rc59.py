#!/usr/bin/env python3
"""Emulates the RC59 addition of link.c (clear text answers for the aa-proxy-rs
patch plain_link) inside the real RC59 binary with the real libautoreceiver.so.1
mapped next to it (unicorn). Host-only.

Usage: emu_rc59.py AndroidAuto.RC59-AA7D libautoreceiver.so.1 aa.sym

Checks: without "plain=1" answers go through MessageRouter::queueOutgoing
(encrypted, as RC43..RC58); "plain=1" is consumed (no file, not routed to the
lib), answered at once with op 0 "RC60-AA7E plain" through
MessageRouter::queueOutgoingUnencrypted (lib 0x7f758) and logged as P line;
then INFO/READ answers go out unencrypted only; "plain=0" or any other value
switches back; with link=0 nothing answers; a new AA session (Controller rebuilt, six_ctl -> link_session)
starts encrypted again; the hello is not answered before the router is known.
"""
import struct
import sys
import emu_base as B
import emu_rc41 as M
import emu_rc43 as R

check = B.check
CTL, LIB, D = M.CTL, B.LIB, B.DATA
T = 0x4d32
L_QOUTU = 0x7f758


class Emu(R.Emu):
    def __init__(self, aa, lib, cfg):
        super().__init__(aa, lib, cfg)
        self.plain = []
        self.uc.hook_add(B.UC_HOOK_CODE, self.h_qoutu, begin=LIB + L_QOUTU, end=LIB + L_QOUTU)

    def h_qoutu(self, uc, addr, size, _):
        self.plain.append((self.reg(0), self.reg(1), bytes(uc.mem_read(self.reg(2), self.reg(3)))))
        self.ret(0x32)

    def text(self, S, t):
        n0, p0 = len(self.sent), len(self.plain)
        rc = self.msg(S, T, t)
        return rc, self.sent[n0:], self.plain[p0:]

    def breq(self, S, op, seq, args=b''):
        n0, p0 = len(self.sent), len(self.plain)
        rc = self.msg(S, R.BIN, bytes([op]) + struct.pack('>H', seq) + args)
        return rc, self.sent[n0:], self.plain[p0:]


def ans(lst):
    check(len(lst) == 1 and lst[0][0] == 0x5000 and lst[0][1] == 0, 'one answer on channel 0 via the router %r' % lst[:1])
    b = lst[0][2]
    check(b[:2] == b'\x4d\x33', 'answer type 0x4d33')
    return b[2], struct.unpack('>H', b[3:5])[0], b[5], b[6:]


def main():
    aa = open(sys.argv[1], 'rb').read()
    lib = open(sys.argv[2], 'rb').read()
    S = M.syms(sys.argv[3])
    check(lib[L_QOUTU:L_QOUTU + 4] == bytes.fromhex('04e02de5'), 'lib queueOutgoingUnencrypted prologue word e52de004')
    e = Emu(aa, lib, 'link=1\nnavtrace=0\nmedia=0\n')
    e.site()

    # router unknown: hello consumed, no answer anywhere
    rc, enc, pl = e.text(S, b'plain=1')
    check(rc == 0 and not e.routed and not enc and not pl, 'hello before the router is known: consumed, no answer')
    e.call(S['six_qout'], [0x5000, 3, D, 4])     # the lib sends something: router known
    e.sent.clear()

    rc, enc, pl = e.text(S, b'plain=0')
    check(rc == 0 and not enc and not pl, 'plain=0: no answer')
    rc, enc, pl = e.breq(S, 1, 5)
    op, seq, st, data = ans(enc)
    check(not pl and op == 1 and seq == 5 and data.startswith(b'RC43-AA6M card='), 'without plain=1: INFO answered encrypted (queueOutgoing)')

    rc, enc, pl = e.text(S, b'plain=1')
    check(rc == 0 and not e.routed, 'plain=1 consumed, not routed to the lib')
    check(not enc, 'hello answer not encrypted')
    op, seq, st, data = ans(pl)
    check(op == 0 and seq == 0 and st == 0 and data == b'RC60-AA7E plain', 'hello answer op 0 "RC60-AA7E plain" %r' % data)
    check(not any(k.endswith('plain.txt') for k in list(e.files) + list(e.fs)), 'no plain.txt written')
    check(any(l.startswith('plain=1 answers=clear') for l in e.lines('P')), 'aalink P line %r' % e.lines('P'))

    rc, enc, pl = e.breq(S, 1, 6)
    op, seq, st, data = ans(pl)
    check(not enc and op == 1 and seq == 6 and data.startswith(b'RC43-AA6M card=/sdc1 link=1'), 'INFO answered in clear text')
    e.fs['/sdc1/mods/log/aa6.log'] = bytes(range(256)) * 8
    rc, enc, pl = e.breq(S, 2, 7, struct.pack('>IH', 0, 4000) + b'mods/log/aa6.log')
    op, seq, st, data = ans(pl)
    check(not enc and st == 1 and data == e.fs['/sdc1/mods/log/aa6.log'], 'READ answered in clear text (end status 1)')
    rc, enc, pl = e.breq(S, 2, 8, struct.pack('>IH', 0, 10) + b'../etc/rc')
    check(not enc and ans(pl)[2] == 0xff, 'error answer (-1) in clear text too')

    rc, enc, pl = e.text(S, b'plain=2')
    check(not enc and not pl, 'plain=2: off, no answer')
    rc, enc, pl = e.breq(S, 1, 9)
    check(not pl and ans(enc)[1] == 9, 'after plain=2: encrypted again')

    # new session: Controller rebuilt with the lib vptr, six_ctl -> link_session resets
    e.text(S, b'plain=1')
    rc, enc, pl = e.breq(S, 1, 10)
    check(not enc and ans(pl)[1] == 10, 'plain again before the new session')
    e.uc.mem_write(CTL, (LIB + M.L_CTL_VPTR).to_bytes(4, 'little'))
    check(e.site() == 0x77, 'session 2 started')
    rc, enc, pl = e.breq(S, 1, 11)
    check(not pl and ans(enc)[1] == 11, 'session 2 starts encrypted (MITM or old dongle)')
    rc, enc, pl = e.text(S, b'plain=1')
    check(ans(pl)[3] == b'RC60-AA7E plain', 'session 2: hello answered again')

    # link=0: no hello answer
    e2 = Emu(aa, lib, 'link=0\nnavtrace=0\nmedia=0\n')
    e2.site()
    e2.call(S['six_qout'], [0x5000, 3, D, 4])
    rc, enc, pl = e2.text(S, b'plain=1')
    check(not enc and not pl, 'link=0: no hello answer (as RC58: no wrapper, no link)')
    print('emu_rc59: %d checks OK' % B.checks)


if __name__ == '__main__':
    main()
