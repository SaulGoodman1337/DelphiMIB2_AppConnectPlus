#!/usr/bin/env python3
"""Checks for build_rc19.py. Usage:
  test_build_rc19.py AndroidAuto.RC13-PhoneTrace [libautoreceiver.so.1]
Without the library only emu_rc19.py (pipeline, copy hook, profiler) runs;
with it also emu_rc10.py / emu_rc11.py (nav and phone trace).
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
import build_rc19 as b  # noqa: E402

RC13 = LIB = None


class T(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.rc13 = Path(RC13).read_bytes()
        cls.out = b.build(cls.rc13)

    def test_layout(self):
        o = self.out
        self.assertEqual(o[:b.CODE_OFF][:0x34], self.rc13[:0x34])
        self.assertEqual(o[b.CODE_OFF:], (HERE / 'aa.bin').read_bytes())
        p = struct.unpack_from('<8I', o, b.PHDR_OFF + b.CODE_INDEX * b.PHDR_SIZE)
        self.assertEqual(p, (1, b.CODE_OFF, b.CODE_VA, b.CODE_VA, len(o) - b.CODE_OFF, len(o) - b.CODE_OFF, 5, 0x1000))
        p = struct.unpack_from('<8I', o, b.PHDR_OFF + b.RW_INDEX * b.PHDR_SIZE)
        self.assertEqual(p[5], b.NEW_STATE_END - b.RW_VADDR)

    def test_only_expected_bytes(self):
        sites = {at for at, _ in b.OLD_CALLS} | {b.COPY_HOOK, b.WIN_HOOK}
        allowed = set()
        for at in sites:
            allowed |= set(range(at - b.VA_BASE, at - b.VA_BASE + 4))
        for idx in (b.RW_INDEX, b.CODE_INDEX):
            ph = b.PHDR_OFF + idx * b.PHDR_SIZE
            allowed |= set(range(ph, ph + 32))
        diff = {i for i in range(b.CODE_OFF) if self.out[i] != self.rc13[i]}
        self.assertTrue(diff <= allowed, sorted(hex(i) for i in diff - allowed))
        self.assertIn(b.COPY_HOOK - b.VA_BASE, diff)

    def test_calls(self):
        s = b.syms(HERE / 'aa.sym')
        for at, name in b.OLD_CALLS:
            o = at - b.VA_BASE
            self.assertEqual(self.out[o:o + 4], b.call(at, s[name]))
            self.assertEqual(s[name] & 1, 0, name + ' must be ARM')
        o = b.COPY_HOOK - b.VA_BASE
        self.assertEqual(self.out[o:o + 4], b.call(b.COPY_HOOK, s['copy_hook']))
        o = b.WIN_HOOK - b.VA_BASE
        self.assertEqual(self.out[o:o + 4], b.call(b.WIN_HOOK, s['win_buffers']))

    def test_cfg_template_fits(self):
        # cfg.c reads at most BUF_SIZE - 1 bytes; keys beyond are silently ignored
        import re
        n = int(re.search(r'#define BUF_SIZE (\d+)', (HERE / 'cfg.c').read_text()).group(1))
        self.assertLess(len((HERE / 'aa.cfg').read_bytes()), n - 1)

    def test_no_thumb(self):
        # RC16: no Thumb code at all (QNX resumes preempted Thumb code in ARM state)
        with tempfile.TemporaryDirectory() as d:
            elf = Path(d, 'aa.elf')
            subprocess.run(['sh', str(HERE / 'build_blob.sh'), d], check=True, env=dict(os.environ, AA_ELF_COPY=str(elf)))
            out = subprocess.run(['llvm-readelf', '-s', str(elf)], check=True, capture_output=True, text=True).stdout
        funcs = [l.split() for l in out.splitlines() if ' FUNC ' in l]
        self.assertTrue(funcs)
        self.assertEqual([f[-1] for f in funcs if int(f[1], 16) & 1], [])
        self.assertNotIn('$t', out)

    def test_wrong_input(self):
        with self.assertRaises(ValueError):
            b.build(self.rc13[:-1] + bytes([self.rc13[-1] ^ 1]))

    def test_blob_reproducible(self):
        with tempfile.TemporaryDirectory() as d:
            subprocess.run(['sh', str(HERE / 'build_blob.sh'), d], check=True)
            self.assertEqual(Path(d, 'aa.bin').read_bytes(), (HERE / 'aa.bin').read_bytes())
            self.assertEqual(Path(d, 'aa.sym').read_text(), (HERE / 'aa.sym').read_text())

    def test_emulation(self):
        with tempfile.NamedTemporaryFile(delete=False) as f:
            f.write(self.out)
        try:
            runs = [('emu_rc19.py',), ('emu_render.py',)] + ([('emu_rc10.py', LIB), ('emu_rc11.py', LIB)] if LIB else [])
            for emu, *extra in runs:
                r = subprocess.run([sys.executable, str(HERE / emu), f.name, *extra],
                                   capture_output=True, text=True)
                self.assertEqual(r.returncode, 0, emu + r.stdout + r.stderr)
        finally:
            os.unlink(f.name)


if __name__ == '__main__':
    RC13, LIB = sys.argv[1], (sys.argv[2] if len(sys.argv) > 2 else None)
    unittest.main(argv=sys.argv[:1], verbosity=2)
