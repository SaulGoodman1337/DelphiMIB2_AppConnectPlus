#!/usr/bin/env python3
"""Emulates the RC20 media endpoint inside the real RC20 binary with the real
libautoreceiver.so.1 mapped next to it (unicorn, ARMv7). Host-only.

Usage: emu_rc20.py AndroidAuto.RC20-Media libautoreceiver.so.1

media=0: only GalReceiver::start. media=1: registration with the OEM vtable
(onChannelOpened/Closed run as real library code), callbacks called exactly
with the record layouts of handleMediaPlaybackStatus (0x7de0c) and
handleMediaPlaybackMetadata (0x7d734), writer thread rounds, now.txt/cover
contents, session close clears the data. Needs: pip install unicorn
"""
import struct
import sys
import emu_base as B
from unicorn.arm_const import UC_ARM_REG_SP

MEDIA_PTR = 0x176ff8
MALLOC, MKDIR, MEMCPY = 0x104a34, 0x104a28, 0x104944
L_MVT = 0x1170d8
ROUTE = 0x7e258
check = B.check


class Emu(B.Emu):
    def __init__(self, aa, lib, cfg, **kw):
        super().__init__(aa, lib, cfg, **kw)
        self.uc.mem_map(0x2000000, 0x200000)   # malloc arena
        self.arena = 0x2000000
        self.files, self.fd_path, self.nextfd = {}, {}, 20
        self.uc.mem_write(B.GOT_BT, struct.pack('<I', B.LIB + 0x116f80))
        self.routed = []
        self.uc.hook_add(B.UC_HOOK_CODE, self.lib_route, begin=B.LIB + ROUTE, end=B.LIB + ROUTE)

    def lib_route(self, uc, addr, size, _):
        self.routed.append(tuple(self.reg(i) for i in range(4)))
        self.ret(0x55)

    def mock(self, uc, addr, size, _):
        r = self.reg
        if addr == MALLOC:
            a = self.arena
            self.arena += (r(0) + 15) & ~15
            return self.ret(a)
        if addr == MKDIR:
            self.calls.append(('mkdir', self.cstr(r(0))))
            return self.ret(0)
        if addr == MEMCPY:
            uc.mem_write(r(0), bytes(uc.mem_read(r(1), r(2))))
            return self.ret(r(0))
        if addr == B.OPEN:
            p = self.cstr(r(0))
            if p.startswith('/ramdisk/sdmods/media/'):
                self.calls.append(('open', p, r(1), r(2)))
                fd = self.nextfd
                self.nextfd += 1
                self.fd_path[fd] = p
                if r(1) & 0x200:
                    self.files[p] = b''
                return self.ret(fd)
        if addr == B.WRITE and r(0) in self.fd_path:
            p = self.fd_path[r(0)]
            self.files[p] += bytes(uc.mem_read(r(1), r(2)))
            return self.ret(r(2))
        if addr == B.DELAY and r(0) == 1:
            return self.ret(0)
        return super().mock(uc, addr, size, _)

    def blob(self, at, data):
        """std::string with arbitrary bytes (heap pointer form when > 15)."""
        if len(data) <= 15:
            body, cap = data + b'\0' * (16 - len(data)), 15
        else:
            self.uc.mem_write(at + 0x40, data)
            body, cap = struct.pack('<I', at + 0x40) + b'\0' * 12, len(data)
        self.uc.mem_write(at, b'\0' * 4 + body + struct.pack('<II', len(data), cap))


def iobuf(e, at, payload, off=4, bogus=None):
    """shared_ptr<IoBuffer> at `at`: {ctrl, IoBuffer*}; IoBuffer {data, ?, start, end}."""
    data = at + 0x100
    e.uc.mem_write(data, b'\xaa' * off + b'\x80\x03' + payload)
    e.uc.mem_write(at + 0x40, struct.pack('<4I', data, 0, off, off + 2 + len(payload) if bogus is None else bogus))
    e.uc.mem_write(at, struct.pack('<2I', 0, at + 0x40))
    return at


def now(e):
    t = e.files['/ramdisk/sdmods/media/now.txt'].decode()
    kv = dict(l.split('=', 1) for l in t.splitlines())
    return t, kv


def main():
    aa = open(sys.argv[1], 'rb').read()
    lib = open(sys.argv[2], 'rb').read()

    for cfg in ('media=0\n', ''):
        e = Emu(aa, lib, cfg)
        check(e.site() == 0x77, 'return value passed through')
        check([c[0] for c in e.calls if c[0] not in ('open', 'new')] == ['gal_start'], f'media off: {e.calls}')
        check(e.word(MEDIA_PTR) == 0, 'no state when off')

    e = Emu(aa, lib, 'media=1\nmedia_log=/x/media.log\n')
    check(e.site() == 0x77, 'media: return value')
    regs = [c for c in e.calls if c[0] == 'register']
    check([c[3] for c in regs] == [9, 10], f'register ids {regs}')
    check(e.calls[-1] == ('gal_start', B.GAL), 'GalReceiver::start last')
    state = e.word(MEDIA_PTR)
    check(state != 0, 'state pointer stored in zc slack')
    ep = regs[-1][2]
    ov = [e.word(B.LIB + L_MVT + 4 * i) for i in range(10)]
    vt = e.word(ep)
    mine = [e.word(vt - 8 + 4 * i) for i in range(10)]
    check(ov[2] == B.LIB + 0x7e3d0 and ov[7] == B.LIB + 0x7e258 and ov[9] == B.LIB + 0x7d64c, 'OEM vtable relocated')
    check(all(mine[i] == ov[i] for i in (0, 1, 2, 3, 5, 8, 9)), 'vtable copy')
    check(all(not (mine[i] & 1) and mine[i] >> 20 == 2 for i in (4, 6, 7)), 'wrapped slots ARM RC20 code')
    w = struct.unpack('<7I', bytes(e.uc.mem_read(ep, 0x1c)))
    check(w[2] == B.GAL and w[3] == 10 and e.word(w[5]) == 0x10000000, f'endpoint fields {w}')
    cb = w[6]
    check(cb == state, 'callback object = state')
    cbvt = e.word(cb)
    thread = [c for c in e.calls if c[0] == 'thread'][0]
    check(thread[2] == state, 'thread arg = state')

    # writer: first round publishes the empty state
    e.max_delays = 1
    e.call(thread[1], [state])
    t, kv = now(e)
    check(kv['conn'] == '0' and kv['title'] == '' and kv['seq'] == kv['end'], f'initial now.txt {t}')
    check(('mkdir', '/ramdisk/sdmods/media') in e.calls, 'mkdir')

    e.call(mine[6], [ep, 6])
    check(bytes(e.uc.mem_read(ep + 4, 2)) == b'\x01\x06', 'open via OEM code')

    D = B.DATA
    # status record: int state, string source, u32 seconds, 3 flags
    e.uc.mem_write(D, struct.pack('<i', 2))
    e.blob(D + 4, 'Spotify'.encode())
    e.uc.mem_write(D + 0x20, struct.pack('<IBBB', 42, 1, 0, 1))
    e.call(e.word(cbvt + 8), [cb, D])
    # metadata record: song, album, artist, art, playlist, duration, rating
    M = D + 0x1000
    art = b'\xff\xd8\xff\xe0' + bytes(range(256)) * 20 + b'\xff\xd9'
    title = 'Für Elise – Ünïcødé\nZeile'.encode()
    e.blob(M, title)
    e.blob(M + 0x200, 'Album X'.encode())
    e.blob(M + 0x400, 'Ludwig van Beethoven'.encode())
    e.blob(M + 0x600, art)
    e.blob(M + 0x2000, b'')
    e.uc.mem_write(M + 0x8c, struct.pack('<ii', 215, 0))
    # place strings at the record offsets (copy 0x1c-byte objects)
    rec = M + 0x3000
    for off, src in ((0, M), (0x1c, M + 0x200), (0x38, M + 0x400), (0x54, M + 0x600), (0x70, M + 0x2000)):
        e.uc.mem_write(rec + off, bytes(e.uc.mem_read(src, 0x1c)))
    e.uc.mem_write(rec + 0x8c, struct.pack('<ii', 215, 0))
    e.call(e.word(cbvt + 0xc), [cb, rec])
    st = e.word(MEDIA_PTR)
    check(st == state, 'state unchanged')

    e.delays, e.max_delays = 0, 2
    e.call(thread[1], [state])
    t, kv = now(e)
    check(kv['conn'] == '1' and kv['state'] == '2' and kv['pos'] == '42' and kv['dur'] == '215', f'now.txt {t}')
    check(kv['shuffle'] == '1' and kv['repeat'] == '0' and kv['repeat_one'] == '1', 'flags')
    check(kv['title'] == 'Für Elise – Ünïcødé Zeile', f'title sanitized: {kv["title"]!r}')
    check(kv['artist'] == 'Ludwig van Beethoven' and kv['album'] == 'Album X' and kv['app'] == 'Spotify', 'fields')
    check(kv['seq'] == kv['end'], 'seq/end match')
    cov = '/ramdisk/sdmods/media/' + kv['cover']
    check(kv['cover'] in ('cover0', 'cover1') and e.files.get(cov) == art and kv['coverlen'] == str(len(art)), 'cover file')
    lg = e.log.decode('utf-8', 'replace')
    check('M dur=215 rating=0 art=%d title=' % len(art) in lg and 'S state=2 pos=42' in lg, 'log:\n' + lg)

    # position update only: cover not rewritten
    opens_before = len([c for c in e.calls if c[0] == 'open' and 'cover' in c[1]])
    e.uc.mem_write(D + 0x20, struct.pack('<I', 43))
    e.call(e.word(cbvt + 8), [cb, D])
    e.delays, e.max_delays = 0, 2
    e.call(thread[1], [state])
    t, kv = now(e)
    check(kv['pos'] == '43' and len([c for c in e.calls if c[0] == 'open' and 'cover' in c[1]]) == opens_before, 'no cover rewrite')

    # next track: other cover file
    old = kv['cover']
    e.blob(M + 0x600, b'\x89PNG\r\n\x1a\n' + b'x' * 100)
    e.uc.mem_write(rec + 0x54, bytes(e.uc.mem_read(M + 0x600, 0x1c)))
    e.call(e.word(cbvt + 0xc), [cb, rec])
    e.delays, e.max_delays = 0, 2
    e.call(thread[1], [state])
    t, kv = now(e)
    check(kv['cover'] != old and e.files['/ramdisk/sdmods/media/' + kv['cover']].startswith(b'\x89PNG'), 'alternating cover')

    # session end clears everything
    e.call(mine[4], [ep, 6])
    check(e.uc.mem_read(ep + 4, 1)[0] == 0, 'closed via OEM code')
    e.delays, e.max_delays = 0, 2
    e.call(thread[1], [state])
    t, kv = now(e)
    check(kv['conn'] == '0' and kv['title'] == '' and kv['cover'] == '' and kv['state'] == '0', f'cleared {t}')

    # routeMessage wrapper: 0x8001/0x8003 to the library, the rest logged + 0
    D2 = B.DATA + 0x8000
    for t in (0x8001, 0x8003):
        sp = iobuf(e, D2, b'\x0a\x01x' * 100)
        check(e.call(mine[7], [ep, 11, t, sp]) == 0x55 and e.routed[-1] == (ep, 11, t, sp), f'{t:#x} passed through')
    cases = [(0x8002, bytes(range(10))), (0x8004, bytes(range(200))), (0x0001, b''), (0xffff, b'\x01\x02')]
    for t, pl in cases:
        check(e.call(mine[7], [ep, 11, t, iobuf(e, D2, pl)]) == 0, f'unknown {t:#x} acked with 0')
    check(e.call(mine[7], [ep, 11, 0x8005, iobuf(e, D2, b'\x01', bogus=1)]) == 0, 'inconsistent buffer')
    check(e.call(mine[7], [ep, 11, 0x8006, 0]) == 0, 'null shared_ptr')
    check(len(e.routed) == 2, 'unknown types never reach the library')
    e.delays, e.max_delays = 0, 2
    e.call(thread[1], [state])
    lg = [l.split(' ', 1)[1] for l in e.log.decode('utf-8', 'replace').splitlines() if not l.startswith('#')]
    want = ['P type=8003 len=300',
            'U type=8002 len=10 hex=' + bytes(range(10)).hex(),
            'U type=8004 len=200 hex=' + bytes(range(96)).hex(),
            'U type=1 len=0 hex=', 'U type=ffff len=2 hex=0102',
            'U type=8005 len=0 hex=', 'U type=8006 len=0 hex=']
    got = [l for l in lg if l[:2] in ('P ', 'U ')]
    check(got == want, 'route log:\n' + '\n'.join(got))

    n = len([c for c in e.calls if c[0] == 'register'])
    e.site()
    check(len([c for c in e.calls if c[0] == 'register']) == n, 'no double registration')

    e = Emu(aa, lib, 'media=1\n', break_vt=False)
    e.uc.mem_write(B.LIB + L_MVT + 4 * 7, struct.pack('<I', 0))
    check(e.site() == 0x77, 'broken vtable: return value')
    check(not [c for c in e.calls if c[0] == 'register'], 'broken vtable: no registration')

    print(f'emu_rc20: {B.checks} checks passed')


if __name__ == '__main__':
    main()
