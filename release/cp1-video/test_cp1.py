#!/usr/bin/env python3
"""Host tests for CP1-Video (no device). usage: test_cp1.py <dir with OEM libScreenStream.so, libAirPlay.so, CarPlay>

Static: blob is ARM only, only the planned bytes differ from the OEM files, layout fits.
Emulation (Unicorn): the patched libScreenStream.so is mapped at a non-zero base
(PIC check) and the real OEM code runs through the redirected call sites with
stubbed PLT functions: window setup (vsync/buffers + fallback), gfxDisplayFrame
(NEON copy exact, prio once, profile lines), VP_Decode pass-through, and the
OEM behaviour without cp.cfg."""
import struct, subprocess, sys, tempfile, unittest
from pathlib import Path
from unicorn import Uc, UC_ARCH_ARM, UC_MODE_ARM, UC_HOOK_CODE
from unicorn.arm_const import *

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import build_cp1 as B  # noqa: E402

SRC = Path(sys.argv.pop(1)) if len(sys.argv) > 1 else None
BASE, LIBC, STACK, HEAP, SENT = 0x40000000, 0x1000000, 0x70000000, 0x50000000, 0x7fff0000
PLT = {0x1fe8: 'memcpy', 0x23fc: 'create_buffers', 0x2348: 'set_window_iv', 0x2378: 'post_window',
       0x230c: 'VP_Decode', 0x1f94: 'clock_gettime', 0x2180: 'fopen', 0x2174: 'fclose', 0x2444: 'fscanf',
       0x22c4: 'fprintf', 0x22ac: 'fflush', 0x2210: 'pthread_self', 0x2354: 'getschedparam',
       0x20f0: 'DTS_Client_Get_Frontend', 0x1fac: 'get_window_pv', 0x2318: 'get_buffer_pv',
       0x23e4: 'showFPS', 0x236c: 'testpattern'}


def build():
    out = Path(tempfile.mkdtemp())
    subprocess.check_call(['sh', str(HERE / 'build_blob.sh'), str(out)], env={'PATH': '/usr/bin:/bin', 'CP_ELF_COPY': str(out / 'cp.elf')})
    blob = (out / 'cp.bin').read_bytes()
    syms = B.read_syms(out / 'cp.sym')
    return out, blob, syms


class Emu:
    def __init__(self, lib, cfg, card='/sdc1', buf_ok=(2, 3), libc_ok=True):
        self.u = u = Uc(UC_ARCH_ARM, UC_MODE_ARM)
        u.mem_map(BASE, 0x10000)
        u.mem_write(BASE, lib[:0xb630])
        u.mem_write(BASE + 0xc630, lib[0xb630:0xb630 + 0x3b0])
        u.mem_write(BASE + 0xd000, lib[0xc000:])
        u.mem_map(LIBC, 0x100000)
        u.mem_write(LIBC + 0x5c228, b'\0' * 4)
        w = (B_W0, B_W1) if libc_ok else (0, 0)
        u.mem_write(LIBC + 0x202f0, struct.pack('<II', *w))
        u.mem_write(BASE + 0xc864, struct.pack('<I', LIBC + 0x5c228))   # GOT memset
        u.mem_map(STACK - 0x100000, 0x100000)
        u.mem_map(HEAP, 0x400000)
        u.mem_map(SENT, 0x1000)
        u.mem_write(SENT, struct.pack('<I', 0xe12fff1e) * 8 + struct.pack('<II', 0xe3a00000, 0xe12fff1e))  # bx lr; +0x20: return 0
        self.dts = HEAP + 0x3f0000                                       # trace frontend: +0x1c returns 0
        u.mem_write(self.dts + 0x1c, struct.pack("<I", SENT + 0x20))
        self.files = {'/ramdisk/sdmods/cp.cfg': cfg, '/ramdisk/sdmods/card': card}
        self.handles, self.calls, self.log = {}, [], []
        self.t = 1000 * 1000000
        self.buf_ok = buf_ok
        self.dst = HEAP + 0x200000
        # enable VFP/NEON
        u.reg_write(UC_ARM_REG_C1_C0_2, u.reg_read(UC_ARM_REG_C1_C0_2) | (0xf << 20))
        u.reg_write(UC_ARM_REG_FPEXC, 0x40000000)
        u.hook_add(UC_HOOK_CODE, self.plt, begin=BASE + 0x1ee4, end=BASE + 0x24d4)
        u.hook_add(UC_HOOK_CODE, self.setsched, begin=LIBC + 0x202f0, end=LIBC + 0x202f0)

    def cstr(self, a):
        b = bytes(self.u.mem_read(a, 256))
        return b.split(b'\0')[0].decode()

    def r(self, n):
        return self.u.reg_read([UC_ARM_REG_R0, UC_ARM_REG_R1, UC_ARM_REG_R2, UC_ARM_REG_R3][n])

    def stack(self, i):
        return struct.unpack('<I', self.u.mem_read(self.u.reg_read(UC_ARM_REG_SP) + 4 * i, 4))[0]

    def ret(self, v):
        self.u.reg_write(UC_ARM_REG_R0, v & 0xffffffff)
        self.u.reg_write(UC_ARM_REG_PC, self.u.reg_read(UC_ARM_REG_LR))

    def setsched(self, u, addr, size, _):
        self.calls.append(('setsched', self.r(0), self.r(1), struct.unpack('<I', u.mem_read(self.r(2), 4))[0]))
        self.ret(0)

    def plt(self, u, addr, size, _):
        n = PLT.get(addr - BASE)
        if n is None:
            raise AssertionError('unexpected PLT %x' % (addr - BASE))
        r = self.r
        if n == 'memcpy':
            u.mem_write(r(0), bytes(u.mem_read(r(1), r(2))))
            self.calls.append(('memcpy', r(2)))
            return self.ret(r(0))
        if n == 'clock_gettime':
            assert r(0) == 2
            u.mem_write(r(1), struct.pack('<ii', self.t // 1000000000, self.t % 1000000000))
            return self.ret(0)
        if n == 'fopen':
            p, m = self.cstr(r(0)), self.cstr(r(1))
            self.calls.append(('fopen', p, m))
            if m == 'a':
                return self.ret(0x900)
            if self.files.get(p) is None:
                return self.ret(0)
            h = 0x800 + len(self.handles)
            self.handles[h] = self.files[p].split()
            return self.ret(h)
        if n == 'fscanf':
            toks = self.handles[r(0)]
            if not toks:
                return self.ret(-1)
            u.mem_write(r(2), toks.pop(0).encode()[:95] + b'\0')
            return self.ret(1)
        if n in ('fclose', 'fflush', 'showFPS', 'testpattern', 'VP_Decode'):
            if n == 'VP_Decode':
                self.calls.append(('VP_Decode', r(0), r(1), r(2), r(3)))
                self.t += 6700000
            return self.ret(0)
        if n == 'fprintf':
            fmt = self.cstr(r(1))
            args = [r(2), r(3)] + [self.stack(i) for i in range(12)]
            self.log.append((fmt, args))
            return self.ret(len(fmt))
        if n == 'pthread_self':
            return self.ret(7)
        if n == 'getschedparam':
            u.mem_write(r(1), struct.pack('<i', 2))
            u.mem_write(r(2), struct.pack('<I', 13))
            return self.ret(0)
        if n == 'set_window_iv':
            self.calls.append(('set_iv', r(1), struct.unpack('<i', u.mem_read(r(2), 4))[0]))
            return self.ret(0)
        if n == 'create_buffers':
            self.calls.append(('buffers', r(1)))
            return self.ret(0 if r(1) in self.buf_ok else -1)
        if n == 'post_window':
            self.calls.append(('post', r(2), self.stack(0)))
            self.t += 16700000
            return self.ret(0)
        if n == 'DTS_Client_Get_Frontend':
            return self.ret(self.dts)
        if n == 'get_window_pv':
            assert r(1) == 37
            u.mem_write(r(2), struct.pack('<I', 0x1234))
            return self.ret(0)
        if n == 'get_buffer_pv':
            assert r(1) == 34
            u.mem_write(r(2), struct.pack('<I', self.dst))
            return self.ret(0)

    def run(self, start, until, regs=()):
        u = self.u
        u.reg_write(UC_ARM_REG_SP, STACK - 0x100)
        u.reg_write(UC_ARM_REG_LR, SENT)
        for i, v in enumerate(regs):
            u.reg_write([UC_ARM_REG_R0, UC_ARM_REG_R1, UC_ARM_REG_R2, UC_ARM_REG_R3][i], v)
        u.emu_start(BASE + start if start < 0x10000 else start, BASE + until if until < 0x10000 else until, count=5000000)
        return u.reg_read(UC_ARM_REG_R0)

    def frame(self, src):
        self.u.mem_write(BASE + 0xca00, struct.pack('<I', 0x4321))     # window handle (GOT+0x2e8)
        return self.run(0x5240, SENT, (src, 800, 480))


B_W0, B_W1 = B.u32(struct.pack('<I', 0xe1a0c001), 0), 0xe1a03002
FULL = 'vsync=0 buffers=3 copy=3 prio=21 profile=1'


@unittest.skipIf(SRC is None, 'needs OEM files')
class T(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.out, cls.blob, cls.syms = build()
        cls.oem = (SRC / 'libScreenStream.so').read_bytes()
        cls.lib = B.build_ss(cls.oem, cls.blob, cls.syms)

    def test_arm_only(self):
        nm = subprocess.check_output(['llvm-nm', '-a', str(self.out / 'cp.elf')]).decode()
        self.assertNotIn('$t', nm)
        self.assertLessEqual(len(self.blob), B.BLOB_MAX)

    def test_only_planned_bytes(self):
        lib, oem = self.lib, self.oem
        allowed = set()
        for site, _, _ in B.CALLS:
            allowed |= set(range(site, site + 4))
        allowed |= set(range(B.PHOFF + 0x20 * 3, B.PHOFF + 0x20 * 4))
        allowed |= set(range(B.PHOFF + 0x20 + 0x14, B.PHOFF + 0x20 + 0x18))
        diff = {i for i in range(len(oem)) if lib[i] != oem[i]}
        self.assertTrue(diff <= allowed, sorted(diff - allowed)[:8])
        self.assertEqual(lib[0xc000:], self.blob)
        self.assertEqual(lib[len(oem):0xc000], bytes(0xc000 - len(oem)))

    def test_state_fits(self):
        # struct st ends well before the blob segment; RW bss of the OEM ends at 0xca30
        elf = subprocess.check_output(['llvm-objdump', '-d', str(self.out / 'cp.elf')]).decode()
        self.assertIn('cp_copy', elf)
        self.assertLess(0xca30, 0xca40)

    def test_other_files(self):
        ap = B.build_ap((SRC / 'libAirPlay.so').read_bytes())
        oem = (SRC / 'libAirPlay.so').read_bytes()
        self.assertEqual([i for i in range(len(oem)) if ap[i] != oem[i]], [0x13de8, 0x1507c])
        cp = B.build_cp((SRC / 'CarPlay').read_bytes())
        oem = (SRC / 'CarPlay').read_bytes()
        self.assertEqual([i for i in range(len(oem)) if cp[i] != oem[i]], [0x33628])

    def test_window_setup(self):
        e = Emu(self.lib, FULL)
        e.run(0x4710, 0x4714, (0x4321, 2))
        self.assertEqual([c for c in e.calls if c[0] in ('set_iv', 'buffers')], [('set_iv', 45, 0), ('buffers', 3)])
        self.assertEqual(e.r(0), 0)

    def test_window_fallback(self):
        e = Emu(self.lib, FULL, buf_ok=(2,))
        e.run(0x4710, 0x4714, (0x4321, 2))
        self.assertEqual([c for c in e.calls if c[0] == 'buffers'], [('buffers', 3), ('buffers', 2)])
        self.assertEqual(e.r(0), 0)

    def test_frames_neon_prio_profile(self):
        e = Emu(self.lib, FULL)
        e.run(0x4710, 0x4714, (0x4321, 2))
        src = HEAP
        data = bytes((i * 7 + (i >> 9)) & 0xff for i in range(576000))
        e.u.mem_write(src, data)
        for _ in range(70):
            e.frame(src)
        self.assertEqual(bytes(e.u.mem_read(e.dst, 576000)), data)
        self.assertNotIn(('memcpy', 576000), e.calls)            # NEON did all of it (576000 = 9000*64)
        self.assertEqual([c for c in e.calls if c[0] == 'setsched'], [('setsched', 7, 2, 21)])
        posts = [c for c in e.calls if c[0] == 'post']
        self.assertEqual(len(posts), 70)
        self.assertEqual(posts[0][1:], (1, 0))
        fmts = [f for f, a in e.log]
        self.assertTrue(fmts[0].startswith('# cp-profile v1'))
        a = e.log[0][1]
        self.assertEqual(a[:4], [0, 3, 3, 21])                     # vsync buffers copy prio
        self.assertEqual(a[4:7], [0, 3, 0])                        # vsync_rc buf rc
        self.assertEqual(a[7:10], [7, 13, 0])                      # prio tid old rc
        lines = [a for f, a in e.log if f.startswith('%u n=')]
        self.assertTrue(lines)
        self.assertGreaterEqual(lines[0][1], 50)
        self.assertIn(('fopen', '/sdc1/mods/log/cp-profile.log', 'a'), e.calls)

    def test_odd_size_copy(self):
        e = Emu(self.lib, FULL)
        src = HEAP
        data = bytes((i * 13) & 0xff for i in range(int(799 * 481 * 1.5)))
        e.u.mem_write(src, data)
        e.u.mem_write(BASE + 0xca00, struct.pack('<I', 0x4321))
        e.run(0x5240, SENT, (src, 799, 481))
        self.assertEqual(bytes(e.u.mem_read(e.dst, len(data))), data)
        self.assertEqual([c for c in e.calls if c[0] == 'memcpy'], [('memcpy', len(data) % 64)])

    def test_decode_passthrough(self):
        e = Emu(self.lib, FULL)
        e.run(0x413c, 0x4140, (11, 22, 33, 44))
        self.assertEqual([c for c in e.calls if c[0] == 'VP_Decode'], [('VP_Decode', 11, 22, 33, 44)])

    def test_no_cfg_is_oem(self):
        e = Emu(self.lib, None)
        e.run(0x4710, 0x4714, (0x4321, 2))
        src = HEAP
        e.u.mem_write(src, b'\x5a' * 576000)
        for _ in range(70):
            e.frame(src)
        kinds = {c[0] for c in e.calls}
        self.assertNotIn('set_iv', kinds)
        self.assertNotIn('setsched', kinds)
        self.assertIn(('buffers', 2), e.calls)
        self.assertEqual(len([c for c in e.calls if c == ('memcpy', 576000)]), 70)
        self.assertFalse([c for c in e.calls if c[0] == 'fopen' and c[2] == 'a'])
        self.assertEqual(e.log, [])

    def test_libc_mismatch(self):
        e = Emu(self.lib, 'prio=21 profile=1', libc_ok=False)
        e.u.mem_write(HEAP, b'\1' * 576000)
        for _ in range(70):
            e.frame(HEAP)
        self.assertFalse([c for c in e.calls if c[0] == 'setsched'])
        self.assertEqual(e.log[0][1][9], (-100) & 0xffffffff)

    def test_bad_values_ignored(self):
        e = Emu(self.lib, 'vsync=7 buffers=9 copy=2 prio=99 # comment profile=0')
        e.run(0x4710, 0x4714, (0x4321, 2))
        self.assertEqual([c for c in e.calls if c[0] in ('set_iv', 'buffers')], [('buffers', 2)])


if __name__ == '__main__':
    unittest.main(verbosity=2)
