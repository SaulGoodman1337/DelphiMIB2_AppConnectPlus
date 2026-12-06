#!/usr/bin/env python3
"""Checks for build_rc11.py (copied from release/rc10-navtrace). Usage:
  test_build_rc11.py AndroidAuto.RC9-Profiler libautoreceiver.so.1
Needs clang/ld.lld/llvm-objcopy (blob rebuild) and unicorn (emulation)."""
import os
import struct
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import build_rc11 as b  # noqa: E402

RC9 = LIB = None


class T(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.rc9 = Path(RC9).read_bytes()
        cls.out = b.build(cls.rc9)

    def test_layout(self):
        o = self.out
        self.assertEqual(o[:b.CODE_OFF][:0x34], self.rc9[:0x34])
        self.assertEqual(o[b.CODE_OFF:], (HERE / 'aa.bin').read_bytes())
        p = struct.unpack_from('<8I', o, b.PHDR_OFF + b.CODE_INDEX * b.PHDR_SIZE)
        self.assertEqual(p, (1, b.CODE_OFF, b.CODE_VA, b.CODE_VA, len(o) - b.CODE_OFF, len(o) - b.CODE_OFF, 5, 0x1000))
        p = struct.unpack_from('<8I', o, b.PHDR_OFF + b.RW_INDEX * b.PHDR_SIZE)
        self.assertEqual(p[5], b.STATE_END - b.RW_VADDR)

    def test_only_expected_bytes(self):
        sites = {at for at, _ in b.RC9_CALLS} | {b.NAV_HOOK}
        allowed = set()
        for at in sites:
            allowed |= set(range(at - b.VA_BASE, at - b.VA_BASE + 4))
        for idx in (b.RW_INDEX, b.CODE_INDEX):
            ph = b.PHDR_OFF + idx * b.PHDR_SIZE
            allowed |= set(range(ph, ph + 32))
        diff = {i for i in range(b.CODE_OFF) if self.out[i] != self.rc9[i]}
        self.assertTrue(diff <= allowed, sorted(hex(i) for i in diff - allowed))
        self.assertIn(b.NAV_HOOK - b.VA_BASE, diff)

    def test_calls(self):
        s = b.syms(HERE / 'aa.sym')
        for at, name in b.RC9_CALLS:
            o = at - b.VA_BASE
            self.assertEqual(self.out[o:o + 4], b.blx(at, s[name]))
        o = b.NAV_HOOK - b.VA_BASE
        self.assertEqual(self.out[o:o + 4], b.blx(b.NAV_HOOK, s['nav_gal_start']))

    def test_wrong_input(self):
        with self.assertRaises(ValueError):
            b.build(self.rc9[:-1] + bytes([self.rc9[-1] ^ 1]))

    def test_blob_reproducible(self):
        with tempfile.TemporaryDirectory() as d:
            subprocess.run(['sh', str(HERE / 'build_blob.sh'), d], check=True)
            self.assertEqual(Path(d, 'aa.bin').read_bytes(), (HERE / 'aa.bin').read_bytes())
            self.assertEqual(Path(d, 'aa.sym').read_text(), (HERE / 'aa.sym').read_text())

    def test_emulation(self):
        with tempfile.NamedTemporaryFile(delete=False) as f:
            f.write(self.out)
        try:
            for emu in ('emu_rc10.py', 'emu_rc11.py'):
                r = subprocess.run([sys.executable, str(HERE / emu), f.name, LIB],
                                   capture_output=True, text=True)
                self.assertEqual(r.returncode, 0, emu + r.stdout + r.stderr)
        finally:
            os.unlink(f.name)


if __name__ == '__main__':
    RC9, LIB = sys.argv[1], sys.argv[2]
    unittest.main(argv=sys.argv[:1], verbosity=2)
