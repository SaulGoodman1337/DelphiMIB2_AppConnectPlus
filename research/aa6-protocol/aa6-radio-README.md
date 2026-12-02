# aa6-radio: radio service in AA, stage 1 (for integration into RC31/RC32)

Files: radio.c (module), emu_radio.py (39 checks), integrate.patch (cfg.c: BUF_SIZE 1612 -> 1608 + `void *radio;` at the END of struct cfg; aa.c: include after six.c; nav.c: radio_gal(c, gal) after six_gal).
Based on /mnt/project-files/rc31-aa6/src as of 2026-12-01 20:52 UTC. Key: radio=1 (K_RADIO, already reserved). EV kind 'q'. Log: mods/log/radio.log (no FAT collision with any mods/ entry: check again in the package).

What it does: builds a libautoreceiver RadioEndpoint (vtable lib+0x117240) like nav.c, registers it with the next free service id before GalReceiver::start. The library's own addDiscoveryInfo adds radio_service (FM, id 1, 87500..108000 kHz, spacing 100, ITU region 1, RDS) to the SDR; no SDR patch needed, does not touch six_sdr. Slots 4/6/7 are wrapped: open/close go to ProtocolEndpointBase only, routeMessage logs raw ("M type= len= hex=") and returns 0. The library never parses radio messages and never calls the callbacks (stub table anyway). Nothing is answered yet.

Why only stage 1: phones with AA >= 16.2 use radio v2 (0x801A..0x8023), the 1.3 lib only knows v1, and v2 may need RadioService field 2 (band groups). The device log decides: does the phone open the channel, and does it send v1 or v2 ids.

Tests: emu_radio.py runs the REAL RadioEndpoint::addDiscoveryInfo on our object and checks the resulting RadioProperties fields and has-bits (layout proof). With radio.c in the tree: emu_rc31 64, emu_rc30/27/26/25/24/23/22/21/20, emu_gps, emu_bt all OK (binary sha 5cfab2be...16f7, blob 50e104fe22ebb852...).
Usage: python3 emu_radio.py <AndroidAuto binary> libautoreceiver.so.1   (aa.sym in cwd)

Note for six_sdr: after radio registers, the SDR contains one more Service (field 7 radio_service). Your rewrite must pass unknown services through unchanged.
