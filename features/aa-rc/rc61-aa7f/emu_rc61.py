#!/usr/bin/env python3
"""RC61 vkeep= (six.c vk_*) inside the real RC61 binary (unicorn, host-only).

Usage: emu_rc61.py AndroidAuto.RC61-AA7F aa.sym

six_vfocus (AA GOT hook of VideoSink::setVideoFocus) runs with a minimal six
state whose real setVideoFocus is a recorded "bx lr"; the OEM visibility
function 0x11d590 and the playback callbacks 0x1254e4/0x1255d0 are recorded
stubs; pictures go through the decode call site 0x1252dc (vk_tick).
Checks: radio menu (2) hides the window and sends nothing, back (1) shows it
and sends nothing, the timeout sends the real NATIVE once from the receive
thread, showing after the timeout sends PROJECTED, mode 3 and vkeep=0 pass
through unchanged, vk_session makes the window visible again, the vtable
slots 0x175d28/0x175d2c point to vk_pstart/vk_pstop and those log and pass
arguments and return values through.
"""
import re
import struct
import sys
import emu_rc50 as E50
from unicorn import UC_HOOK_CODE

r9 = E50.r9
check = E50.check
CFG_SIX = 0x6f4                      # struct cfg offset of six (cfg.c, RC61)
O_FOCUS, O_VFOCUS = 0x28, 0x10       # six_state offsets (clang offsetof, RC61)
O_VK_SEC, O_VK_ST, O_VK_MS, O_VK_SELF, O_VK_UNSOL = 0x46f0, 0x46f4, 0x46f8, 0x46fc, 0x4700
SIX_SIZE = 0x4704
FAKE = r9.DATA + 0x8000
STUB = FAKE + 0x4800                 # "bx lr" = lib setVideoFocus
VIS_STORE = 0x1765c8
OEM_VIS, OEM_PSTART, OEM_PSTOP = 0x11d590, 0x1254e4, 0x1255d0
BXLR = 0xe12fff1e
SELF = 0x104d94                      # pthread_self PLT (crash.c)


class Emu(E50.Emu):
    def __init__(self, path, files):
        super().__init__(path, files)
        self.vis, self.sent, self.play = [], [], []
        self.uc.hook_add(UC_HOOK_CODE, self.oemf, begin=OEM_VIS, end=OEM_VIS)
        self.uc.hook_add(UC_HOOK_CODE, self.oemf, begin=OEM_PSTART, end=OEM_PSTART)
        self.uc.hook_add(UC_HOOK_CODE, self.oemf, begin=OEM_PSTOP, end=OEM_PSTOP)

    def oemf(self, uc, addr, size, user):
        if addr == OEM_VIS:
            self.vis.append(self.reg(0))
            uc.mem_write(VIS_STORE, struct.pack('<I', 1 if self.reg(0) else 0))
            return self.ret(1 if self.reg(0) else 0)
        self.play.append((addr, self.reg(0), self.reg(1)))
        return self.ret(0x55 if addr == OEM_PSTART else 0x66)

    def mock(self, uc, addr, size, user):
        if addr == SELF:
            return self.ret(0x2a)
        if addr == r9.SNPRINTF:                          # emu_rc19 knows only %u/%d/%x: add %03u and %s
            r = self.reg
            fmt = self.cstr(r(2))
            if '%s' in fmt or '%03u' in fmt:
                sp = uc.reg_read(r9.UC_ARM_REG_SP)
                it = iter([r(3)] + [self.word(sp + 4 * i) for i in range(12)])

                def sub(m):
                    v = next(it)
                    if m.group(2) == 's':
                        return self.cstr(v)
                    if m.group(2) == 'd' and v & 0x80000000:
                        v -= 1 << 32
                    return str(v).rjust(int(m.group(1)), '0') if m.group(1) else str(v)
                text = re.sub(r'%(0\d+)?([dus])', sub, fmt).encode()[:r(1) - 1]
                uc.mem_write(r(0), text + b'\0')
                return self.ret(len(text))
        return super().mock(uc, addr, size, user)


def syms(path):
    out = {}
    for line in open(path).read().split('\n'):
        if line.strip():
            n, a = line.split()
            out[n] = int(a, 16)
    return out


def setup(e, vk_sec):
    st = bytearray(SIX_SIZE)
    struct.pack_into('<I', st, 0, 9)                     # fd = log fd of the mock
    struct.pack_into('<I', st, O_VFOCUS, STUB)
    struct.pack_into('<i', st, O_FOCUS, 1)
    struct.pack_into('<i', st, O_VK_SEC, vk_sec)
    e.uc.mem_write(FAKE, bytes(st))
    e.uc.mem_write(STUB, struct.pack('<I', BXLR))
    e.uc.hook_add(UC_HOOK_CODE, lambda uc, a, s, u: e.sent.append(tuple(e.reg(i) for i in range(3))),
                  begin=STUB, end=STUB)
    e.uc.mem_write(r9.cfg_state if hasattr(r9, 'cfg_state') else 0, b'') if False else None


def word(e, a):
    return struct.unpack('<I', e.uc.mem_read(a, 4))[0]


def call(e, fn, regs):
    tramp = r9.STOP + 0x100                              # bl fn
    off = (fn - (tramp + 8)) >> 2
    e.uc.mem_write(tramp, struct.pack('<I', 0xeb000000 | off & 0xffffff))
    return e.site(tramp, regs)


def kl(e):
    return [l for l in e.log.decode('latin-1').splitlines() if re.search(r' [KP] ', l)]


def main():
    path, S = sys.argv[1], syms(sys.argv[2])
    cs = S['cfg_state']
    A = 20_000_000                                       # clock in us
    e = Emu(path, {'/ramdisk/sdmods/aa.cfg': 'vkeep=300\n'})
    r9.video_obj(e)
    frame = lambda at: E50.put(e, 0x5_0000_0000 + at, at, b'v', 64)
    frame(A)
    setup(e, 300)
    e.uc.mem_write(cs + CFG_SIX, struct.pack('<I', FAKE))
    e.uc.mem_write(VIS_STORE, struct.pack('<I', 1))
    focus = lambda mode, at: (setattr(e, 'clock', at), call(e, S['six_vfocus'], [0x7000, mode, 1]))
    # cfg key parsed (K_VKEEP = 0x35 -> num[0x35] at +4 + 0x35*4)
    check(word(e, cs + 4 + 0x35 * 4) == 300, 'aa.cfg vkeep=300 parsed into num[K_VKEEP]')
    focus(2, A + 1_000_000)
    check(e.vis == [0] and not e.sent, f'menu: window hidden, nothing to the phone {e.vis} {e.sent}')
    check(word(e, FAKE + O_VK_ST) == 1 and word(e, FAKE + O_VK_SELF) == 0x7000, 'state hidden, VideoSink kept')
    check(word(e, VIS_STORE) == 0, 'stored visibility 0')
    frame(A + 2_000_000)
    check(not e.sent, 'pictures keep running, no send before the timeout')
    focus(1, A + 1_400_000 + 1_000_000)
    check(e.vis == [0, 1] and not e.sent, f'back to AA: window shown, nothing sent {e.vis} {e.sent}')
    check(word(e, FAKE + O_VK_ST) == 0 and word(e, VIS_STORE) == 1, 'state shown, visibility 1')
    L = kl(e)
    check(L[0].endswith('K vkeep hide st=1 ms=0') and re.search(r'K vkeep show st=0 ms=\d+$', L[1]), f'K lines {L}')
    # nav focus state for touch cancel / nav_back still follows the HMI
    check(word(e, FAKE + O_FOCUS) == 1, 'six focus follows the HMI')
    # second visit with timeout
    focus(2, A + 10_000_000)
    focus(2, A + 11_000_000)
    check(e.vis == [0, 1, 0] and not e.sent, 'repeated 2 while hidden: no second hide, no send')
    frame(A + 10_000_000 + 299_000_000)
    check(not e.sent, '299 s hidden: nothing sent')
    frame(A + 10_000_000 + 301_000_000)
    check(e.sent == [(0x7000, 2, 1)], f'301 s: real NATIVE sent once with the kept VideoSink {e.sent}')
    check(word(e, FAKE + O_VK_ST) == 3, 'state native')
    frame(A + 10_000_000 + 302_000_000)
    focus(2, A + 10_000_000 + 303_000_000)
    check(len(e.sent) == 1, 'no further send while native')
    check(any(l.endswith(' st=2 ms=301000') or re.search(r'K vkeep timeout st=\d ms=30\d\d\d\d$', l) for l in kl(e)), f'timeout line {kl(e)}')
    focus(1, A + 10_000_000 + 400_000_000)
    check(e.sent[-1] == (0x7000, 1, 1) and e.vis[-1] == 1, f'shown after the timeout: PROJECTED sent, visible {e.sent} {e.vis}')
    check(word(e, FAKE + O_VK_ST) == 0 and any('K vkeep native' in l for l in kl(e)), 'state shown again, native line')
    # other modes pass through untouched
    n = len(e.vis)
    focus(3, A + 500_000_000)
    check(e.sent[-1] == (0x7000, 3, 1) and len(e.vis) == n, 'mode 3 passes through, window untouched')
    focus(1, A + 501_000_000)
    check(e.sent[-1] == (0x7000, 1, 1), 'mode 1 while shown passes through')
    # session start: visible again, state reset
    focus(2, A + 600_000_000)
    check(word(e, VIS_STORE) == 0, 'hidden before the new session')
    call(e, S['vk_session'], [])
    check(e.vis[-1] == 1 and word(e, VIS_STORE) == 1 and word(e, FAKE + O_VK_ST) == 0, 'vk_session: visible, state shown')
    n = len(e.vis)
    call(e, S['vk_session'], [])
    check(len(e.vis) == n, 'vk_session with visibility 1: no OEM call')
    # playback callbacks
    check(word(e, 0x175d28) == S['vk_pstart'] and word(e, 0x175d2c) == S['vk_pstop'], 'vtable slots point to vk_pstart/vk_pstop')
    r = call(e, S['vk_pstart'], [0x8000, 5])
    check(r == 0x55 and e.play[-1] == (OEM_PSTART, 0x8000, 5), f'playbackStart passes args and return {r:#x} {e.play}')
    r = call(e, S['vk_pstop'], [0x8000, 5])
    check(r == 0x66 and e.play[-1] == (OEM_PSTOP, 0x8000, 5), 'playbackStop passes args and return')
    P = [l.split(' P ')[1] for l in kl(e) if ' P ' in l]
    check(P == ['start sess=5 st=0', 'ready sess=5 st=0', 'stop sess=5 st=0', 'down sess=5 st=0'], f'P lines {P}')
    # vkeep=0: OEM behaviour
    e = Emu(path, {'/ramdisk/sdmods/aa.cfg': 'tlat=0\n'})
    r9.video_obj(e)
    E50.put(e, 0x5_0000_0000 + A, A, b'v', 64)
    setup(e, 0)
    e.uc.mem_write(cs + CFG_SIX, struct.pack('<I', FAKE))
    e.clock = A + 1_000_000
    call(e, S['six_vfocus'], [0x7000, 2, 1])
    call(e, S['six_vfocus'], [0x7000, 1, 1])
    check(e.sent == [(0x7000, 2, 1), (0x7000, 1, 1)] and not e.vis, f'vkeep=0: both sent, window untouched {e.sent} {e.vis}')
    check(not [l for l in kl(e) if ' K vkeep' in l], 'vkeep=0: no K vkeep lines')
    print('emu_rc61: %d checks OK' % E50.n_ok)


if __name__ == '__main__':
    main()
