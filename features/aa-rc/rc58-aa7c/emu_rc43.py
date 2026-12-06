#!/usr/bin/env python3
"""Emulates the RC43 additions of link.c inside the real RC43 binary with the
real libautoreceiver.so.1 mapped next to it (unicorn). Host-only.
Usage: emu_rc43.py AndroidAuto.RC43-AA6M libautoreceiver.so.1 aa.sym
Checks: binary requests 0x4d34 are consumed (never routed to the lib) and
answered as control message 0x4d33 through the router seen by six_qout
(INFO, READ with offset and end status, OPENW/WRITE/CLOSE with parent
directories and offset check, REMOVE, LIST from QNX dirent records with
start index and "more" flag, MKDIR); paths with "..", a leading "/" or
control characters are refused; ram/ maps to /ramdisk/sdmods; nav= goes into
nav.log with a time stamp; ram=<rel>|<text> writes the ramdisk file with
line breaks; link=0 ignores binary requests.
"""
import struct
import sys
import emu_base as B
import emu_rc41 as M
import emu_rc42 as R
check = B.check
CTL = M.CTL
D = B.DATA
BIN = 0x4d34
MKDIR, REMOVE, FOPEN, FSEEK, FREAD, FCLOSE = 0x104a28, 0x1049d4, 0x104c8c, 0x104f80, 0x104c74, 0x104c50
CARD = '/ramdisk/sdmods/card'


def dirent(name):
    nb = name.encode() + b'\0'
    rl = (20 + len(nb) + 3) & ~3
    return struct.pack('<4IhH', 1, 0, 0, 0, rl, len(name)) + nb.ljust(rl - 20, b'\0')


class Emu(R.Emu):
    def __init__(self, aa, lib, cfg):
        super().__init__(aa, lib, cfg)
        self.fs = {}            # path -> bytes (card and ramdisk files)
        self.dirs = {'/sdc1', '/sdc1/mods', '/sdc1/mods/log', '/ramdisk/sdmods'}
        self.fds, self.nfd, self.streams = {}, 40, {}
        self.removed, self.mk = [], []

    def owned(self, p):
        return (p.startswith('/sdc1/') or p.startswith('/ramdisk/sdmods/')) and not p.startswith('/ramdisk/sdmods/aa') \
            and not ('/mods/log/' in p and p.endswith('.log'))

    def mock(self, uc, addr, size, _):
        r = self.reg
        if addr == B.OPEN:
            p = self.cstr(r(0))
            if p == CARD:
                self.nfd += 1
                self.fds[self.nfd] = ['r', b'/sdc1\n', 0]
                return self.ret(self.nfd)
            if self.owned(p):
                fl = r(1)
                if p in self.dirs and not fl & 1:
                    data = dirent('.') + dirent('..') + b''.join(dirent(n) for n in sorted(
                        {x[len(p) + 1:].split('/')[0] for x in list(self.fs) + list(self.dirs) if x.startswith(p + '/')}))
                    self.nfd += 1
                    self.fds[self.nfd] = ['d', data, 0]
                    return self.ret(self.nfd)
                if fl & 1:
                    if p.rsplit('/', 1)[0] not in self.dirs:
                        return self.ret(-1)
                    if fl & 0x200 or p not in self.fs:
                        self.fs[p] = b''
                    self.nfd += 1
                    self.fds[self.nfd] = ['w', p, fl]
                    return self.ret(self.nfd)
                return self.ret(-1)
        if addr == B.READ and r(0) in self.fds:
            f = self.fds[r(0)]
            if f[0] == 'd':                          # QNX: only whole dirent records, a few per read
                o, end = f[2], f[2]
                while end + 20 <= len(f[1]) and end - o + struct.unpack_from('<h', f[1], end + 16)[0] <= min(r(2), 700):
                    end += struct.unpack_from('<h', f[1], end + 16)[0]
                d = f[1][o:end]
            else:
                d = f[1][f[2]:f[2] + min(r(2), 700)]     # short reads like a real device
            uc.mem_write(r(1), d)
            f[2] += len(d)
            return self.ret(len(d))
        if addr == B.WRITE and r(0) in self.fds:
            f = self.fds[r(0)]
            self.fs[f[1]] += bytes(uc.mem_read(r(1), r(2)))
            return self.ret(r(2))
        if addr == B.CLOSE and r(0) in self.fds:
            del self.fds[r(0)]
            return self.ret(0)
        if addr == 0x104944:                 # memcpy
            uc.mem_write(r(0), bytes(uc.mem_read(r(1), r(2))))
            return self.ret(r(0))
        if addr == MKDIR:
            p = self.cstr(r(0))
            if p.startswith('/sdc1') or p.startswith('/ramdisk/sdmods'):
                self.mk.append(p)
                if p.rsplit('/', 1)[0] in self.dirs or p in ('/sdc1', '/ramdisk'):
                    self.dirs.add(p)
                    return self.ret(0)
                return self.ret(-1)
        if addr == REMOVE:
            p = self.cstr(r(0))
            self.removed.append(p)
            return self.ret(0 if self.fs.pop(p, None) is not None else -1)
        if addr == FOPEN:
            p = self.cstr(r(0))
            if p in self.fs and self.cstr(r(1)) == 'rb':
                h = 0x7000 + len(self.streams) * 16
                self.streams[h] = [p, 0]
                return self.ret(h)
            return self.ret(0)
        if addr == FSEEK:
            self.streams[r(0)][1] = r(1)
            return self.ret(0)
        if addr == FREAD:
            st = self.streams[r(3)]
            d = self.fs[st[0]][st[1]:st[1] + r(1) * r(2)]
            uc.mem_write(r(0), d)
            st[1] += len(d)
            return self.ret(len(d))
        if addr == FCLOSE:
            del self.streams[r(0)]
            return self.ret(0)
        return super().mock(uc, addr, size, _)

    def req(self, S, op, seq, args=b''):
        n0 = len(self.sent)
        rc = self.msg(S, BIN, bytes([op]) + struct.pack('>H', seq) + args)
        out = [x for x in self.sent[n0:]]
        return rc, out


def answer(out):
    check(len(out) == 1 and out[0][0] == 0x5000 and out[0][1] == 0, 'one answer on channel 0 via the router %r' % out[:1])
    b = out[0][2]
    check(b[:2] == b'\x4d\x33', 'answer type 0x4d33')
    st = b[5] - 256 if b[5] > 127 else b[5]
    return b[2], struct.unpack('>H', b[3:5])[0], st, b[6:]


def main():
    aa = open(sys.argv[1], 'rb').read()
    lib = open(sys.argv[2], 'rb').read()
    S = M.syms(sys.argv[3])
    e = Emu(aa, lib, 'link=1\nnavtrace=0\nmedia=0\n')
    e.site()
    # no router yet: request consumed, no answer
    rc, out = e.req(S, 1, 1)
    check(rc == 0 and not out and not e.routed, 'before any outgoing message: consumed, no answer')
    e.call(S['six_qout'], [0x5000, 3, D, 4])     # the lib sends something: router known
    rc, out = e.req(S, 1, 7)
    op, seq, st, data = answer(out)
    check(rc == 0 and not e.routed and op == 1 and seq == 7 and st == 0, 'INFO answered')
    check(data.startswith(b'RC43-AA6M card=/sdc1 link=1'), 'INFO text %r' % data)
    # READ
    e.fs['/sdc1/mods/log/aa6.log'] = bytes(range(256)) * 40          # 10240 bytes
    rc, out = e.req(S, 2, 8, struct.pack('>IH', 0, 4000) + b'mods/log/aa6.log')
    op, seq, st, data = answer(out)
    check(st == 0 and data == e.fs['/sdc1/mods/log/aa6.log'][:4000], 'READ first block')
    rc, out = e.req(S, 2, 9, struct.pack('>IH', 8000, 4000) + b'mods/log/aa6.log')
    op, seq, st, data = answer(out)
    check(st == 1 and data == e.fs['/sdc1/mods/log/aa6.log'][8000:], 'READ last block: short, status 1 (end)')
    rc, out = e.req(S, 2, 10, struct.pack('>IH', 0, 9000) + b'mods/log/aa6.log')
    check(len(answer(out)[3]) == 4000, 'READ length capped at 4000')
    rc, out = e.req(S, 2, 11, struct.pack('>IH', 0, 100) + b'mods/log/none.log')
    check(answer(out)[2] == -2, 'READ missing file: -2')
    e.fs['/ramdisk/sdmods/media/now.txt'] = b'title=x\n'
    rc, out = e.req(S, 2, 12, struct.pack('>IH', 0, 100) + b'ram/media/now.txt')
    check(answer(out)[3] == b'title=x\n', 'ram/ maps to /ramdisk/sdmods')
    for bad in (b'../etc/rc', b'mods/../../etc', b'/etc/rc', b'mods/a\x01b', b'mods\\x', b''):
        rc, out = e.req(S, 2, 13, struct.pack('>IH', 0, 10) + bad)
        check(answer(out)[2] == -1, 'path refused %r' % bad)
    # OPENW / WRITE / CLOSE with parent directories
    rc, out = e.req(S, 3, 20, b'\x00aaflash/up_1/mods/aa/aa.cfg')
    check(answer(out)[2] == 0, 'OPENW ok')
    check('/sdc1/aaflash' in e.dirs and '/sdc1/aaflash/up_1/mods/aa' in e.dirs, 'parent directories created %r' % e.mk)
    rc, out = e.req(S, 4, 21, struct.pack('>I', 0) + b'abc')
    check(not out, 'WRITE: no answer on success')
    rc, out = e.req(S, 4, 22, struct.pack('>I', 3) + b'defg')
    rc, out = e.req(S, 4, 23, struct.pack('>I', 99) + b'x')
    op, seq, st, data = answer(out)
    check(st == -5 and seq == 23, 'WRITE with wrong offset: -5')
    rc, out = e.req(S, 5, 24)
    op, seq, st, data = answer(out)
    check(st == 0 and struct.unpack('>I', data)[0] == 7 and e.fs['/sdc1/aaflash/up_1/mods/aa/aa.cfg'] == b'abcdefg', 'CLOSE: 7 bytes written')
    rc, out = e.req(S, 4, 25, struct.pack('>I', 0) + b'x')
    check(answer(out)[2] == -4, 'WRITE without open file: -4')
    e.fs['/sdc1/mods/aa/aa.cfg'] = b'old content that is long'
    e.dirs.add('/sdc1/mods/aa')
    e.req(S, 3, 26, b'\x00mods/aa/aa.cfg')
    e.req(S, 4, 27, struct.pack('>I', 0) + b'new')
    e.req(S, 5, 28)
    check(e.fs['/sdc1/mods/aa/aa.cfg'] == b'new', 'OPENW mode 0 truncates')
    e.req(S, 3, 29, b'\x01mods/aa/aa.cfg')
    e.req(S, 4, 30, struct.pack('>I', 0) + b'+1')
    e.req(S, 5, 31)
    check(e.fs['/sdc1/mods/aa/aa.cfg'] == b'new+1', 'OPENW mode 1 appends')
    # REMOVE / LIST / MKDIR
    e.fs['/sdc1/mods/WATCH'] = b''
    rc, out = e.req(S, 6, 32, b'mods/WATCH')
    check(answer(out)[2] == 0 and '/sdc1/mods/WATCH' not in e.fs, 'REMOVE ok')
    rc, out = e.req(S, 6, 33, b'mods/WATCH')
    check(answer(out)[2] == -2, 'REMOVE missing: -2')
    for i in range(30):
        e.fs['/sdc1/mods/log/f%02d.log' % i] = b'x'
    rc, out = e.req(S, 7, 34, struct.pack('>H', 0) + b'mods/log')
    op, seq, st, data = answer(out)
    names = data[1:].decode().split('\n')[:-1]
    check(st == 0 and data[0] == 0 and names[0] == 'aa6.log' and len(names) == 31 and '.' not in names and '..' not in names,
          'LIST: names without . and .. %r' % [len(names), data[0], st, names[-2:]])
    rc, out = e.req(S, 7, 35, struct.pack('>H', 29) + b'mods/log')
    check(answer(out)[3][1:].decode().split('\n')[:-1] == ['f28.log', 'f29.log'], 'LIST with start index')
    for i in range(400):
        e.fs['/sdc1/mods/big/name_number_%03d.txt' % i] = b''
    e.dirs.add('/sdc1/mods/big')
    rc, out = e.req(S, 7, 36, struct.pack('>H', 0) + b'mods/big')
    op, seq, st, data = answer(out)
    check(st == 0 and data[0] == 1 and len(data) <= 4001, 'LIST: more flag when the answer is full (%d bytes)' % len(data))
    rc, out = e.req(S, 8, 37, b'aaflash/up_2/mods')
    check(answer(out)[2] == 0 and '/sdc1/aaflash/up_2/mods' in e.dirs, 'MKDIR creates the whole path')
    rc, out = e.req(S, 99, 38)
    check(answer(out)[2] == -7, 'unknown op: -7')
    check(not e.routed, 'no binary request reached the lib')
    check(any(' B op=3 seq=20 st=0 ' in l for l in e.log.decode().splitlines()), 'B line for OPENW')
    check(not any(' B op=4 seq=21 ' in l for l in e.log.decode().splitlines()), 'successful WRITE not logged')
    check(any(' B op=4 seq=23 st=-5 ' in l for l in e.log.decode().splitlines()), 'failed WRITE logged')
    # nav= and ram= keys
    T = 0x4d32
    check(e.msg(S, T, b'nav=S 1') == 0, 'nav= consumed')
    nl = [l for l in e.log.decode().splitlines() if l.endswith(' S 1')]
    check(len(nl) == 1 and nl[0].split(' ')[0].count('.') == 1, 'nav= line with time stamp in nav.log %r' % nl)
    e.msg(S, T, b'nav=T side=2 ev=3 ang=0 num=0 img=0 rlen=0 road=4d61696e')
    check(any(l.endswith(' T side=2 ev=3 ang=0 num=0 img=0 rlen=0 road=4d61696e') for l in e.log.decode().splitlines()), 'nav= turn line')
    check(e.msg(S, T, b'ram=zz_test|85 3600 0\\nzwei') == 0 and e.fs.get('/ramdisk/sdmods/zz_test') == b'85 3600 0\nzwei',
          'ram= writes the file with line break %r' % e.fs.get('/ramdisk/sdmods/zz_test'))
    e.msg(S, T, b'ram=media/now.txt|title=Test\\nend=1')
    check(e.fs.get('/ramdisk/sdmods/media/now.txt') == b'title=Test\nend=1', 'ram= into a sub directory')
    n = len(e.fs)
    e.msg(S, T, b'ram=../x|1')
    e.msg(S, T, b'ram=nobar')
    check(len(e.fs) == n, 'ram= bad path or missing | refused')
    # link=0: binary request ignored
    e = Emu(aa, lib, 'bye=1\nlink=0\n')
    e.site()
    e.call(S['six_qout'], [0x5000, 3, D, 4])
    rc, out = e.req(S, 1, 1)
    check(rc == 0 and not out and not e.routed, 'link=0: binary request consumed, no answer')
    print(f'emu_rc43: {B.checks} checks OK')


if __name__ == '__main__':
    main()
