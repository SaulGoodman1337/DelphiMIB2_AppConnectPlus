#!/usr/bin/env python3
"""RC51: radio API v2 in the service discovery response (six.c).
radio=3 appends RadioService.bands (field 2) = {1 group {1 FM, 2 hide_empty true}}
to our radio service (Service field 7); radio=1/2 leave it untouched; a radio
service that already has field 2 is not changed twice; all other services stay
byte-identical; the safety-net fallback still removes the radio service.
For the radio channel (0x801A/0x801B/0x8020, v2 requests) see emu_radio.py.

Usage: emu_rc51.py AndroidAuto.RC51-AA6V libautoreceiver.so.1 aa.sym
"""
import sys
import emu_base as B
import emu_rc37 as E
check, fv, fl, parse = B.check, E.fv, E.fl, E.parse
BANDS = bytes([0x12, 0x1e, 0x0a, 0x0d, 0x08, 0x02, 0x10, 0x01, 0x1a, 0x07]) + b'scan_fm' + bytes([0x0a, 0x0d, 0x08, 0x01, 0x10, 0x01, 0x1a, 0x07]) + b'scan_am'   # RC52: FM + AM


def sdr(aa, lib, S, cfg, svc_list):
    e = E.Emu(aa, lib, cfg + 'navtrace=0\nmedia=0\nphonetrace=0\n')
    e.site()
    msg = b'\x00\x06' + b''.join(fl(1, s) for s in svc_list) + fl(2, b'Volkswagen') + fv(13, 0)
    e.uc.mem_write(B.DATA, msg)
    e.call(S['six_qout'], [0x5000, 0, B.DATA, len(msg)])
    out = e.sent[-1][2]
    return e, msg, [f[2] for f in parse(out[2:]) if f[0] == 1]


def main():
    aa, lib = (open(p, 'rb').read() for p in sys.argv[1:3])
    S = E.syms(sys.argv[3])
    RADIO = E.SVC[5]                                  # fv(1, 9) + fl(7, RadioService{1 props})
    rs = parse(RADIO)[1][2]
    e, msg, svcs = sdr(aa, lib, S, 'radio=3\n', E.SVC)
    check(len(svcs) == 6 and svcs[:5] == E.SVC[:5], 'radio=3: other services byte-identical')
    check(svcs[5] == fv(1, 9) + fl(7, rs + BANDS), 'radio=3: RadioService gets bands {FM}, {AM}: %s' % svcs[5].hex())
    check(parse(parse(svcs[5])[1][2]) == [(1, 2, parse(rs)[0][2]), (2, 2, fl(1, fv(1, 2) + fv(2, 1) + fl(3, b'scan_fm')) + fl(1, fv(1, 1) + fv(2, 1) + fl(3, b'scan_am')))], 'radio=3: field 1 kept, field 2 added')
    check('radio_v2_bands=1' in e.log.decode(), 'radio=3: logged')
    for cfg in ('radio=1\n', 'radio=2\n'):
        e, msg, svcs = sdr(aa, lib, S, cfg, E.SVC)
        check(e.sent[-1][2] == msg, f'{cfg.strip()}: SDR unchanged')
    pre = fv(1, 9) + fl(7, rs + BANDS)
    e, msg, svcs = sdr(aa, lib, S, 'radio=3\n', E.SVC[:5] + [pre])
    check(svcs[5] == pre, 'radio=3: existing bands not added twice')
    e, msg, svcs = sdr(aa, lib, S, 'radio=3\nui=1\nui_hide=1\n', E.SVC)
    check(svcs[5] == fv(1, 9) + fl(7, rs + BANDS) and svcs[0] == E.SVC[0], 'radio=3 with ui: bands still added')
    print(f'emu_rc51: {B.checks} checks OK')


if __name__ == '__main__':
    main()
