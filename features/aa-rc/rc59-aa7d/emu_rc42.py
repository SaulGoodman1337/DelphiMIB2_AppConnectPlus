#!/usr/bin/env python3
"""Emulates the RC42 phone app link (RC43 binary: log head v2) (link.c) inside the real RC42 binary with the
real libautoreceiver.so.1 mapped next to it (unicorn). Host-only.

Usage: emu_rc42.py AndroidAuto.RC42-AA6L libautoreceiver.so.1 aa.sym

Checks: link=1 alone installs the control channel wrapper; a control message of
type 0x4d32 is consumed (0, never routed to the lib); limit=... rewrites
/ramdisk/sdmods/aaapp/limit.txt in place as a blank padded 33 byte record and
creates the directory when missing; other keys go to /ramdisk/sdmods/aalink;
long values truncate the file; malformed messages are rejected and logged;
repeats are written but logged only every 12th time; link=0 swallows the
message without any effect; other control messages behave as before.
"""
import struct
import sys
import emu_base as B
import emu_rc41 as M

check = B.check
CTL, LIB = M.CTL, B.LIB
MKDIR = 0x104a28
T = 0x4d32
D = B.DATA


class Emu(M.Emu):
    def __init__(self, aa, lib, cfg, dirs=(), mkdir_ok=True):
        super().__init__(aa, lib, cfg)
        self.dirs, self.mkdirs, self.mkdir_ok, self.opens, self.wpos = set(dirs), [], mkdir_ok, [], 0

    def mock(self, uc, addr, size, _):
        r = self.reg
        if addr == MKDIR:
            p = self.cstr(r(0))
            self.mkdirs.append((p, r(1)))
            if self.mkdir_ok:
                self.dirs.add(p)
            return self.ret(0 if self.mkdir_ok else -1)
        if addr == B.OPEN:
            p = self.cstr(r(0))
            if p.startswith('/ramdisk/sdmods/aaapp/') or p.startswith('/ramdisk/sdmods/aalink/'):
                self.opens.append((p, r(1), r(2)))
                if p.rsplit('/', 1)[0] not in self.dirs or not r(1) & 0x100:
                    return self.ret(-1)
                if r(1) & 0x200 or p not in self.files:
                    self.files[p] = b''
                self.cur, self.wpos = p, 0
                return self.ret(20)
        if addr == B.WRITE and r(0) == 20 and (self.cur.startswith('/ramdisk/sdmods/aaapp/') or self.cur.startswith('/ramdisk/sdmods/aalink/')):
            d = bytes(uc.mem_read(r(1), r(2)))
            f = self.files[self.cur]
            self.files[self.cur] = f[:self.wpos] + d + f[self.wpos + len(d):]   # in place, like write() without O_TRUNC
            self.wpos += len(d)
            return self.ret(len(d))
        return super().mock(uc, addr, size, _)

    def msg(self, S, t, pl):
        at = D + 0x1000
        data = at + 0x100
        self.uc.mem_write(data, b'\xaa' * 4 + struct.pack('>H', t) + pl)
        self.uc.mem_write(at + 0x40, struct.pack('<4I', data, 0, 4, 4 + 2 + len(pl)))
        self.uc.mem_write(at, struct.pack('<2I', 0, at + 0x40))
        return self.call(S['six_route'], [CTL, 0, t, at])


def rec(v):
    return v.ljust(32).encode() + b'\n'


def main():
    aa = open(sys.argv[1], 'rb').read()
    lib = open(sys.argv[2], 'rb').read()
    S = M.syms(sys.argv[3])
    LIM, AL = '/ramdisk/sdmods/aaapp/limit.txt', '/ramdisk/sdmods/aalink/'

    # ---- link=1 alone: wrapper installed, message consumed, directory created ----
    e = Emu(aa, lib, 'link=1\nnavtrace=0\nmedia=0\n')
    check(e.site() == 0x77, 'GalReceiver::start result passed through')
    vp = e.word(CTL)
    check(vp != LIB + M.L_CTL_VPTR and e.word(vp + 4 * 5) == S['six_route'], 'link=1 alone: Controller route slot -> six_route')
    check(e.word(LIB + M.L_CTL_VPTR + 4 * 5) == LIB + M.L_ROUTE, 'lib vtable untouched')
    check(b'# aalink v2' in e.log and not e.lines('L'), 'RC57: link log opened at session start, no L line yet')
    check(e.msg(S, T, b'limit=80 osm') == 0 and not e.routed, 'link message consumed, not routed to the lib')
    check(e.mkdirs == [('/ramdisk/sdmods/aaapp', 0o755)], 'directory created on demand %r' % e.mkdirs)
    check(e.files.get(LIM) == rec('80 osm'), 'limit.txt = padded record %r' % e.files.get(LIM))
    check(e.opens[-1][1] == 0x101 and e.opens[-1][2] == 0o644, 'opened O_WRONLY|O_CREAT without O_TRUNC, mode 0644')
    check(e.log.count(b'# aalink v2') == 1, 'log head written once')
    check(e.lines('L') == ['#1 len=12 limit=80 osm'], 'L line %r' % e.lines('L'))
    check(e.lines('W') == [LIM + ' rc=33'], 'W line %r' % e.lines('W'))
    check(not e.lines('U'), 'not logged as unknown control message in aa6.log')

    # ---- repeats: file rewritten every time, log only every 12th ----
    n0 = len(e.opens)
    for _ in range(11):
        e.msg(S, T, b'limit=80 osm')
    check(len(e.opens) == n0 + 11 and len(e.mkdirs) == 1, 'repeat: file written each time, no second mkdir')
    check(len(e.lines('L')) == 1 and len(e.lines('W')) == 1, 'repeat: quiet in the log')
    e.msg(S, T, b'limit=80 osm')
    check(e.lines('L')[-1] == '#13 len=12 limit=80 osm' and len(e.lines('W')) == 2, '12th repeat logged %r' % e.lines('L'))
    check(e.log.count(b'# aalink v2') == 1, 'log head only once')

    # ---- change: shorter value overwrites in place, nothing left over ----
    e.msg(S, T, b'limit=120 osm')
    e.msg(S, T, b'limit=frei osm')
    check(e.files[LIM] == rec('frei osm'), 'in place overwrite %r' % e.files[LIM])
    check(e.lines('L')[-2:] == ['#14 len=13 limit=120 osm', '#15 len=14 limit=frei osm'], 'changes logged at once')
    e.msg(S, T, b'limit=')
    check(e.files[LIM] == rec(''), 'empty value = blank record (no limit)')

    # ---- other keys ----
    check(e.msg(S, T, b'ping=1') == 0 and e.files.get(AL + 'ping.txt') == rec('1'), 'generic key -> aalink/<key>.txt')
    check(e.mkdirs[-1] == ('/ramdisk/sdmods/aalink', 0o755) and len(e.mkdirs) == 2, 'aalink directory created')
    e.msg(S, T, b'a_b9=x=y z')
    check(e.files.get(AL + 'a_b9.txt') == rec('x=y z'), 'value may contain = and blanks')
    long = b'k=' + b'v' * 198
    e.msg(S, T, b'k=' + b'w' * 150)
    e.msg(S, T, long)
    check(e.files.get(AL + 'k.txt') == b'v' * 198 + b'\n' and e.opens[-1][1] == 0x301, 'long value: O_TRUNC, whole text')
    e.msg(S, T, b'k=short')
    check(e.opens[-1][1] == 0x101, 'short value after a long one: in place')
    e.msg(S, T, b'abcdefghijklmnop=1')
    check(AL + 'abcdefghijklmnop.txt' in e.files, '16 character key accepted')

    # ---- rejected ----
    nf, no, nl = dict(e.files), len(e.opens), len(e.lines('L'))
    bad = [b'limit', b'=5x', b'Limit=5', b'li mit=5', b'limit=5\xe4', b'limit=\x01', b'abcdefghijklmnopq=1',
           b'k=' + b'v' * 199, b'', b'a=', b'../x=1', b'a/b=1']
    for b in bad[:8] + bad[10:]:
        check(e.msg(S, T, b) == 0, 'bad message consumed %r' % b[:12])
    check(e.files == nf and len(e.opens) == no and len(e.lines('L')) == nl, 'bad messages: no file, no L line')
    check(len([l for l in e.lines('E') if l.startswith('bad message len=')]) == 10, 'bad messages logged %r' % e.lines('E'))
    check(e.msg(S, T, b'') == 0 and e.msg(S, T, b'a=') == 0 and e.files == nf, 'too short (under 3 bytes) rejected')
    check(not e.routed, 'nothing of all that reached the lib')

    # ---- neighbours unchanged ----
    check(e.msg(S, 5, b'\x08\x01') == 0x44 and e.routed[-1][2] == 5, 'known control type still routed')
    check(e.msg(S, 23, M.fv(1, 85) + M.fv(2, 3600) + M.fv(3, 0)) == 0 and e.files.get('/ramdisk/sdmods/aa_battery') == b'85 3600 0\n', 'battery message as before')
    check(e.msg(S, 24, b'\x08\x02') == 0x44 and e.lines('U')[-1] == 'type=24 len=2 hex=0802', 'unknown type still logged and routed')

    # ---- existing directory: no mkdir ----
    e = Emu(aa, lib, 'link=1\n', dirs=['/ramdisk/sdmods/aaapp'])
    e.site()
    e.msg(S, T, b'limit=30 osm')
    check(not e.mkdirs and e.files.get(LIM) == rec('30 osm') and len(e.opens) == 1, 'existing directory: one open, no mkdir')

    # ---- directory cannot be created ----
    e = Emu(aa, lib, 'link=1\n', mkdir_ok=False)
    e.site()
    check(e.msg(S, T, b'limit=30 osm') == 0 and LIM not in e.files, 'no directory: consumed, no file')
    check(e.lines('W') == [LIM + ' rc=-1'], 'failure logged %r' % e.lines('W'))
    for _ in range(3):
        e.msg(S, T, b'limit=30 osm')
    check(len(e.lines('W')) == 4 and len(e.lines('L')) == 1, 'every failed write is logged')

    # ---- link=0 (wrapper there because of bye=1): swallowed, no effect ----
    e = Emu(aa, lib, 'bye=1\nlink=0\n')
    e.site()
    check(e.msg(S, T, b'limit=80 osm') == 0 and not e.routed, 'link=0: consumed, lib does not see it')
    vis = '/ramdisk/sdmods/aa_vis'                          # RC48: written at GalReceiver start
    check(not [f for f in e.files if f != vis] and not [o for o in e.opens if o[0] != vis] and not e.mkdirs and b'aalink' not in e.log and not e.lines('U'), 'link=0: no file, no log')

    # ---- with the trace on the message shows up in aatrace.log ----
    e = Emu(aa, lib, 'link=1\ntrace=1\n')
    e.site()
    e.msg(S, T, b'limit=80 osm')
    tl = [l for l in e.log.decode().splitlines() if ' < ch=0 type=4d32 ' in l]
    check(len(tl) == 1 and 'len=12' in tl[0], 'trace line for the link message %r' % tl)
    check(e.files.get(LIM) == rec('80 osm'), 'link works together with the trace')
    print(f'emu_rc42: {B.checks} checks OK')


if __name__ == '__main__':
    main()
