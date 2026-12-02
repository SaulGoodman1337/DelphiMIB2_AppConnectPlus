#!/usr/bin/env python3
"""RC23: aa.cfg is read into a 16 KiB heap buffer. A 6 KB file with the key
at the very end must still take effect (RC17..RC22 stopped after 1711 bytes),
and keys after 16383 bytes are ignored without overrunning anything.

Usage: emu_rc23.py AndroidAuto.RC23-CfgHeap libautoreceiver.so.1
"""
import sys
import emu_base as B
check = B.check


def regs(e):
    return [c for c in e.calls if c[0] == 'register']


def main():
    aa, lib = (open(p, 'rb').read() for p in sys.argv[1:3])
    pad = ''.join('# Kommentarzeile %04d mit etwas Text zum Auffuellen der Datei\n' % i for i in range(100))
    check(len(pad) > 6000, 'padding size')
    e = B.Emu(aa, lib, pad + 'navtrace=1\nmedia=0\nphonetrace=0\n')
    e.site()
    news = [c for c in e.calls if c[0] == 'new']
    check(news and news[0][1] == 16384, f'heap buffer 16 KiB first: {news[:2]}')
    check([c[3] for c in regs(e)] == [9, 10], f'navtrace=1 after 6 KB honoured: {regs(e)}')
    big = ''.join('# %05d ' % i + 'x' * 90 + '\n' for i in range(200))
    check(len(big) > 16384, 'big file')
    e = B.Emu(aa, lib, big + 'navtrace=1\n')
    check(e.site() == 0x77, 'big file: return value')
    check(regs(e) == [], f'key beyond 16 KiB ignored: {regs(e)}')
    print(f'emu_rc23: {B.checks} checks OK')


if __name__ == '__main__':
    main()
