#!/usr/bin/env python3
"""Runs the REAL OEM PhoneStatusEndpoint::handlePhoneStatus (libautoreceiver)
under unicorn and lets it call the compiled phone trace callback.

Usage: emu_phone.py /path/to/libautoreceiver.so.1 [phone_emu.elf]
Checks: record layout as the OEM code writes it, log line contents (lengths
only, no phone data), every OEM allocation freed exactly once with the matching
operator, uninitialised signal behaviour. Host-only; needs: pip install unicorn.
No OEM binary is stored in the repository.
"""
import hashlib
import struct
import subprocess
import sys
import tempfile
from pathlib import Path
from unicorn import Uc, UC_ARCH_ARM, UC_MODE_ARM, UC_HOOK_CODE
from unicorn.arm_const import (UC_ARM_REG_R0, UC_ARM_REG_R1, UC_ARM_REG_R2, UC_ARM_REG_SP,
                               UC_ARM_REG_LR, UC_ARM_REG_PC, UC_ARM_REG_CPSR)

LIB_SHA = 'e14aa58d7867955d968d291fd43b941223fb5072ca7184d8885ef40f2323c92d'
HANDLE = 0x816ec                                     # ELF VA
AA_DELETE, AA_DELETE_ARRAY = 0x104a40, 0x104908      # AndroidAuto PLT used by the callback
LIB = 0x01000000                                     # load base of libautoreceiver
TRAMP = 0x30000000                                   # one 'bx lr' per imported symbol
HEAP, STACK, DATA, STOP = 0x40000000, 0x50000000, 0x60000000, 0x70000000
REFBLOCK = DATA + 0xf000
HERE = Path(__file__).resolve().parent


def u32(b, o):
    return struct.unpack_from('<I', b, o)[0]


def jump_slots(lib):
    """GOT address -> symbol name from .rel.plt (R_ARM_JUMP_SLOT)."""
    shoff, shentsize, shnum, shstrndx = u32(lib, 0x20), *struct.unpack_from('<HHH', lib, 0x2e)
    secs = [struct.unpack_from('<10I', lib, shoff + i * shentsize) for i in range(shnum)]
    names = secs[shstrndx][4]
    sec = {lib[names + s[0]:lib.index(b'\0', names + s[0])].decode(): s for s in secs}
    dynsym, dynstr, rel = sec['.dynsym'], sec['.dynstr'], sec['.rel.plt']
    out = {}
    for o in range(rel[4], rel[4] + rel[5], 8):
        addr, info = struct.unpack_from('<II', lib, o)
        name_off = u32(lib, dynsym[4] + (info >> 8) * 16)
        s = dynstr[4] + name_off
        out[addr] = lib[s:lib.index(b'\0', s)].decode()
    return out


class Emu:
    def __init__(self, lib, elf):
        self.uc = uc = Uc(UC_ARCH_ARM, UC_MODE_ARM)
        uc.mem_map(LIB, 0x11d000)
        uc.mem_write(LIB, lib[:0x115e68])
        uc.mem_write(LIB + 0x116e68, lib[0x115e68:0x115e68 + 0x566c])
        for base in (HEAP, STACK, DATA, STOP, 0x20000000, 0x104000, TRAMP):
            uc.mem_map(base, 0x100000)
        # Imports: every GOT jump slot points to its own 'bx lr' trampoline; the
        # hook only performs the side effect, the real instruction returns.
        bx_lr = struct.pack('<I', 0xe12fff1e)
        self.names = {}
        for i, (got, name) in enumerate(sorted(jump_slots(lib).items())):
            t = TRAMP + 4 * i
            self.names[t] = name
            uc.mem_write(t, bx_lr)
            uc.mem_write(LIB + got, struct.pack('<I', t))
        uc.mem_write(0x104000, bx_lr * 0x400)
        self.live, self.events, self.next = {}, [], HEAP + 0x1000
        uc.hook_add(UC_HOOK_CODE, self.plt, begin=TRAMP, end=TRAMP + 0x10000)
        uc.hook_add(UC_HOOK_CODE, self.aa, begin=0x104000, end=0x105000)
        self.load_elf(elf)

    def load_elf(self, elf):
        phoff, phnum = u32(elf, 0x1c), struct.unpack_from('<H', elf, 0x2c)[0]
        for i in range(phnum):
            p = struct.unpack_from('<8I', elf, phoff + 32 * i)
            if p[0] == 1 and p[4]:
                self.uc.mem_write(p[2], elf[p[1]:p[1] + p[4]])
        out = subprocess.run(['llvm-nm', '-'], input=elf, capture_output=True, check=True).stdout
        self.sym = {l.split()[2]: int(l.split()[0], 16) for l in out.decode().splitlines() if len(l.split()) == 3}

    r = lambda self, n: self.uc.reg_read([UC_ARM_REG_R0, UC_ARM_REG_R1, UC_ARM_REG_R2][n])
    word = lambda self, a: struct.unpack('<I', self.uc.mem_read(a, 4))[0]

    def set(self, value):
        self.uc.reg_write(UC_ARM_REG_R0, value)

    def alloc(self, n, kind):
        a = self.next
        self.next += (n + 15) & ~7
        self.live[a] = (kind, n)
        return a

    def free(self, a, kind):
        assert a in self.live, f'free of unknown pointer {a:#x}'
        assert self.live[a][0] == kind, f'{kind} on {self.live[a][0]} block'
        del self.live[a]
        self.events.append((kind, a))

    def plt(self, uc, addr, size, user):
        name = self.names[addr]
        if name == '_Znaj':
            return self.set(self.alloc(self.r(0), 'new[]'))
        if name == '_Znwj':
            return self.set(self.alloc(self.r(0), 'new'))
        if name == 'memcpy':
            uc.mem_write(self.r(0), bytes(uc.mem_read(self.r(1), self.r(2))))
            return
        raise AssertionError(f'unexpected OEM call {name}')

    def aa(self, uc, addr, size, user):
        if addr == AA_DELETE:
            return self.free(self.r(0), 'new')
        if addr == AA_DELETE_ARRAY:
            return self.free(self.r(0), 'new[]')
        raise AssertionError(f'unexpected AndroidAuto call {addr:#x}')

    def call(self, pc, *args, thumb=False):
        uc = self.uc
        for reg, v in zip((UC_ARM_REG_R0, UC_ARM_REG_R1, UC_ARM_REG_R2), args):
            uc.reg_write(reg, v)
        uc.reg_write(UC_ARM_REG_SP, STACK + 0xff000)
        uc.reg_write(UC_ARM_REG_LR, STOP)
        cpsr = uc.reg_read(UC_ARM_REG_CPSR)
        uc.reg_write(UC_ARM_REG_CPSR, (cpsr | 0x20) if thumb else (cpsr & ~0x20))
        uc.emu_start(pc | (1 if thumb else 0), STOP, count=2_000_000)
        assert uc.reg_read(UC_ARM_REG_PC) == STOP, 'did not return'


def dstring(emu, at, text):
    """Builds a source Dinkum std::string at `at` (heap buffer when > 15)."""
    b = text.encode('latin-1')
    if len(b) < 16:
        body = b + bytes(16 - len(b)); cap = 15
    else:
        buf = emu.alloc(len(b) + 1, 'src'); emu.uc.mem_write(buf, b + b'\0')
        body = struct.pack('<I', buf) + bytes(12); cap = len(b)
    emu.uc.mem_write(at, struct.pack('<I', 0) + body + struct.pack('<II', len(b), cap))
    return at


def phone_status(emu, calls, signal):
    """PhoneStatus protobuf object: +4 Call**, +8 count, +0x24 signal, +0x2c has-bits."""
    ps, arr, cur = DATA, DATA + 0x100, DATA + 0x400
    for i, c in enumerate(calls):
        obj = cur; cur += 0x40
        mask, ptrs = 3, [0, 0, 0, 0]
        for k, key in enumerate(('number', 'id', 'type', 'thumb')):
            if key in c:
                ptrs[k] = dstring(emu, cur, c[key]); cur += 0x20; mask |= 4 << k
        emu.uc.mem_write(obj, struct.pack('<9I', 0, c['state'], c['dur'], *ptrs, 0, mask))
        emu.uc.mem_write(arr + 4 * i, struct.pack('<I', obj))
    emu.uc.mem_write(ps, struct.pack('<12I', 0, arr, len(calls), *([0] * 6), signal or 0, 0,
                                     2 if signal is not None else 0))
    return ps


def run(lib, elf, calls, signal, ms=12345, stack_fill=0xdeadbeef):
    emu = Emu(lib, elf)
    emu.uc.mem_write(STACK, struct.pack('<I', stack_fill) * (0x100000 // 4))
    emu.uc.mem_write(REFBLOCK, struct.pack('<I', 0x40000000))
    ep = DATA + 0xe000
    emu.call(emu.sym['phone_ep_init'] & ~1, ep, LIB, REFBLOCK, thumb=True)
    assert emu.word(ep) == LIB + 0x1171d8 + 8 and emu.word(ep + 0x14) == REFBLOCK
    assert emu.word(emu.word(ep + 0x18) + 0) == emu.sym['phone_cb_vtbl']
    emu.uc.mem_write(emu.sym['phone_emu_ms'], struct.pack('<I', ms))
    ps = phone_status(emu, calls, signal)
    src = {a for a, (k, _) in emu.live.items() if k == 'src'}
    emu.call(LIB + HANDLE, ep, ps)
    log = bytes(emu.uc.mem_read(emu.sym['phone_emu_log'], emu.word(emu.sym['phone_emu_len']))).decode()
    leaks = {a: v for a, v in emu.live.items() if a not in src}
    return log, leaks, emu.events


def main():
    lib = Path(sys.argv[1]).read_bytes()
    if hashlib.sha256(lib).hexdigest() != LIB_SHA:
        sys.exit('not the documented libautoreceiver.so.1')
    if len(sys.argv) > 2:
        elf = Path(sys.argv[2]).read_bytes()
    else:
        with tempfile.TemporaryDirectory() as t:
            subprocess.run(['sh', str(HERE / 'build_emu.sh'), f'{t}/e.elf'], check=True)
            elf = Path(f'{t}/e.elf').read_bytes()
    secret = '+49 170 0000000 00'     # synthetic; must never appear in the log
    calls = [dict(state=1, dur=65, number=secret, id='Max Mustermann Langname', type='mobile',
                  thumb='\x89PNG' + 'x' * 996),
             dict(state=4, dur=0, number='112')]
    log, leaks, ev = run(lib, elf, calls, 3)
    assert log == ('12.345 P n=2 sig_raw=0x00000003 [st=1 dur=65 num=18 id=23 typ=6 img=1000]'
                   ' [st=4 dur=0 num=3 id=0 typ=0 img=0]\n'), log
    assert secret not in log and 'Muster' not in log
    assert not leaks, leaks
    assert [k for k, _ in ev].count('new') == 3 and ev[-1][0] == 'new[]', ev   # 3 heap strings, then array
    # signal absent: OEM passes uninitialised stack; logged raw, never interpreted
    log, leaks, _ = run(lib, elf, [dict(state=2, dur=7)], None, ms=5)
    assert log == '0.005 P n=1 sig_raw=0xdeadbeef [st=2 dur=7 num=0 id=0 typ=0 img=0]\n', log
    assert not leaks
    # no calls: empty array with cookie is still freed
    log, leaks, ev = run(lib, elf, [], 0, ms=1000)
    assert log == '1.000 P n=0 sig_raw=0x00000000\n' and not leaks and ev == [('new[]', ev[0][1])], (log, ev)
    # more calls than described: count exact, all freed
    many = [dict(state=3, dur=i, id='y' * 20) for i in range(6)]
    log, leaks, _ = run(lib, elf, many, 1)
    assert log.startswith('12.345 P n=6 ') and log.count('[st=3') == 3 and not leaks, log
    # huge thumbnail: printed length clamped, line bounded
    log, leaks, _ = run(lib, elf, [dict(state=1, dur=4294967295, thumb='z' * 100001)] * 3, 4294967295, ms=4294967295)
    assert '[st=1 dur=4294967295 num=0 id=0 typ=0 img=99999]' in log and len(log) < 256 and not leaks, log
    print('phone trace emulation passed (OEM handlePhoneStatus -> callback, 5 cases)')


if __name__ == '__main__':
    main()
