#!/usr/bin/env python3
"""Emulates the RC57 per session control channel wrapper (six.c six_ctl, link.c link_session)
inside the real RC57 binary with the real libautoreceiver.so.1 mapped next to it (unicorn). Host-only.

Usage: emu_rc57.py AndroidAuto.RC57-AA7B libautoreceiver.so.1 aa.sym

Background (drive 05.12.2026): the Controller (GalReceiver+0xd20) is rebuilt with every
GalReceiver, but RC43..RC56 installed the vtable wrapper only once per process. From the
second AA session on, link messages 0x4d32/0x4d34 went to the lib ("Sending unexpected
message on channel 0") and the app tunnel never got an answer (brx=0).

Checks: session 1 is wrapped by six_gal (aalink "S session ... rewraps=0", no R line);
a fresh Controller (lib vptr again) in session 2 is rewrapped ("R ctl rewrap n=1", S line rewraps=1) and a link message
reaches link_msg (limit.txt written, not routed to the lib); calling start on an already
wrapped Controller does not count again; a foreign vptr is left alone and logged once.
"""
import sys
import emu_base as B
import emu_rc41 as M
import emu_rc42 as L

check = B.check
CTL, LIB = M.CTL, B.LIB
LIM = '/ramdisk/sdmods/aaapp/limit.txt'


def main():
    aa = open(sys.argv[1], 'rb').read()
    lib = open(sys.argv[2], 'rb').read()
    S = M.syms(sys.argv[3])
    e = L.Emu(aa, lib, 'link=1\nnavtrace=0\nmedia=0\n')
    wrap = lambda: e.word(CTL) != LIB + M.L_CTL_VPTR and e.word(e.word(CTL) + 4 * 5) == S['six_route']

    # ---- session 1 ----
    check(e.site() == 0x77, 'session 1: GalReceiver::start result passed through')
    check(wrap(), 'session 1: Controller route slot -> six_route')
    check(not [l for l in e.lines('R') if l.startswith('ctl rewrap')], 'session 1: wrapped by six_gal, no rewrap line %r' % e.lines('R'))
    check(e.lines('S') == ['session control wrapper=1 rewraps=0'], 'session 1: aalink S line %r' % e.lines('S'))
    check(e.msg(S, L.T, b'limit=50 here') == 0 and not e.routed, 'session 1: link message consumed')
    check(e.files.get(LIM) == L.rec('50 here'), 'session 1: limit.txt %r' % e.files.get(LIM))

    # ---- session 2: GalReceiver rebuilt, Controller has the lib vptr again ----
    e.uc.mem_write(CTL, (LIB + M.L_CTL_VPTR).to_bytes(4, 'little'))
    check(e.site() == 0x77, 'session 2: GalReceiver::start result passed through')
    check(wrap(), 'session 2: fresh Controller rewrapped')
    check(any(l.startswith('ctl rewrap n=1 ') for l in e.lines('R')), 'session 2: R ctl rewrap n=1 %r' % e.lines('R'))
    check(e.lines('S')[-1] == 'session control wrapper=1 rewraps=1', 'session 2: aalink S line %r' % e.lines('S'))
    check(e.log.count(b'# aalink v2') == 1, 'session 2: log head only once per process')
    check(e.msg(S, L.T, b'limit=70 osm') == 0 and not e.routed, 'session 2: link message reaches link_msg, not the lib')
    check(e.files.get(LIM) == L.rec('70 osm'), 'session 2: limit.txt %r' % e.files.get(LIM))
    check(e.word(LIB + M.L_CTL_VPTR + 4 * 5) == LIB + M.L_ROUTE, 'lib vtable untouched')

    # ---- start again on the same, already wrapped Controller ----
    e.site()
    check(len([l for l in e.lines('R') if l.startswith('ctl rewrap')]) == 1, 'already wrapped: no new rewrap')
    check(len(e.lines('S')) == 3, 'already wrapped: session line still written %r' % e.lines('S'))

    # ---- foreign vptr: left alone, logged ----
    e.uc.mem_write(CTL, (0x12345678).to_bytes(4, 'little'))
    e.site()
    check(e.word(CTL) == 0x12345678, 'foreign vptr untouched')
    check(any(l.startswith('ctl vptr=12345678') for l in e.lines('E')), 'foreign vptr logged %r' % e.lines('E'))
    print('emu_rc57: %d checks ok' % B.checks)


if __name__ == '__main__':
    main()
