#!/usr/bin/env python3
"""Checks for build_rc8.py. Usage: test_build_rc8.py /path/to/OEM/AndroidAuto"""
import shutil, struct, subprocess, sys, tempfile, unittest
from pathlib import Path
import build_rc8 as b

OEM_PATH = None


def image(d):
    """Virtual memory image of all PT_LOAD segments."""
    m = {}
    for i in range(6):
        t, off, va, _, fs, ms, _, _ = struct.unpack_from('<8I', d, 0x34 + 32 * i)
        if t == 1:
            for k in range(ms):
                m[va + k] = d[off + k] if k < fs else 0
    return m


class Rc8(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.oem = Path(OEM_PATH).read_bytes()
        cls.rc8 = b.build(cls.oem)
        cls.rc7 = b.rc7.build(cls.oem)

    def test_size_and_bases(self):
        self.assertEqual(len(self.rc8), b.SIZE + b.PAGE)
        self.assertEqual(b.sha(self.rc7), b.RC7_SHA)

    def test_file_is_rc7_plus_one_page(self):
        # after the insert, all bytes up to the section header table are unchanged;
        # the table itself differs only in shifted sh_offset values
        shoff, = struct.unpack_from('<I', self.rc7, 0x20)
        self.assertEqual(struct.unpack_from('<I', self.rc8, 0x20)[0], shoff + b.PAGE)
        self.assertEqual(self.rc8[b.INSERT_OFF + b.PAGE:shoff + b.PAGE], self.rc7[b.INSERT_OFF:shoff])
        for i in range(25):
            o7, o8 = shoff + 40 * i, shoff + b.PAGE + 40 * i
            off7, off8 = (struct.unpack_from('<I', d, o + 16)[0] for d, o in ((self.rc7, o7), (self.rc8, o8)))
            self.assertEqual(off8, off7 + (b.PAGE if off7 >= b.INSERT_OFF else 0))
            self.assertEqual(self.rc8[o8:o8 + 16] + self.rc8[o8 + 20:o8 + 40], self.rc7[o7:o7 + 16] + self.rc7[o7 + 20:o7 + 40])

    def test_only_expected_virtual_bytes_differ(self):
        a, c = image(self.rc7), image(self.rc8)
        allowed = set(range(0x100000, 0x100100))                        # ELF/program headers
        allowed |= set(range(b.LISTS_VA, b.LISTS_END_VA))
        allowed |= set(range(b.CODE_VA, b.CODE_END_VA))
        allowed |= set(range(b.STATE_VA, b.STATE_VA + b.STATE_SIZE))
        for at, _, _ in b.HOOKS:
            allowed |= set(range(at, at + 4))
        diff = {k for k in set(a) | set(c) if a.get(k) != c.get(k)}
        self.assertTrue(diff <= allowed, sorted(hex(x) for x in diff - allowed)[:8])
        for k in range(b.STATE_VA, b.STATE_VA + b.STATE_SIZE):
            self.assertEqual(c[k], 0)

    def test_hooks(self):
        _, _, syms = b.load_blobs()
        for at, _, name in b.HOOKS:
            o = at - b.VA_BASE
            self.assertEqual(self.rc8[o:o + 4], b.blx(at, syms[name]))

    def test_rejects_wrong_input(self):
        bad = bytearray(self.oem); bad[0x26c00] ^= 1
        with self.assertRaises(ValueError):
            b.build(bytes(bad))

    @unittest.skipUnless(shutil.which('clang') and shutil.which('ld.lld') and shutil.which('llvm-objcopy'), 'no clang')
    def test_blob_reproducible(self):
        with tempfile.TemporaryDirectory() as t:
            out = Path(t) / 'cfg.bin'
            subprocess.run(['sh', str(b.HERE / 'build_blob.sh'), str(out)], check=True,
                           stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            self.assertEqual(b.sha(out.read_bytes()), b.CODE_SHA)
            self.assertEqual(b.sha((Path(t) / 'cfg-lists.bin').read_bytes()), b.LISTS_SHA)
            self.assertEqual(out.with_suffix('.sym').read_text(), (b.HERE / 'cfg.sym').read_text())

    def test_emulated_call_sites(self):
        try:
            import unicorn  # noqa: F401
        except ImportError:
            self.skipTest('no unicorn')
        with tempfile.TemporaryDirectory() as t:
            f = Path(t) / 'AndroidAuto.RC8-Config'
            f.write_bytes(self.rc8)
            r = subprocess.run([sys.executable, str(b.HERE / 'emu_rc8.py'), str(f)], capture_output=True, text=True)
            self.assertEqual(r.returncode, 0, r.stdout + r.stderr)


if __name__ == '__main__':
    OEM_PATH = sys.argv.pop(1)
    unittest.main()
