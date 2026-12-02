# Roadmap

## P0 — Backup first, SD-only runtime research (current)
- [x] Inspect original STDF boot script and confirm conditional SD autorun (developer marker required, procman starts earlier).
- [x] Create marker-only SD probe and read-only inventory script; four Linux marker mock tests pass, actual device pending.
- [ ] Verify device inventory, sizes and backup utilities. Capture and verify complete accessible raw regions and assess offline recovery.
- [x] Inspect original firmware and decompress both embedded IFS images; document OEM Telnet binaries, separate WLAN stack and SD developer marker in docs/developer-wlan-analysis.md.
- [x] Trace creation of /tmp/developer: on the owner unit the community D-Link patch appends `touch /tmp/developer` to emmcstart (docs/fs0-dump-analysis.md).
- [ ] Inventory and document current Telnet access; preserve it as fallback. Verify WLAN interfaces and listeners on the separate stack, without enabling a service or altering firewall.
- [ ] Investigate compatible SSH server and key-authenticated SSH/SFTP/SCP on a trusted maintenance network; prefer volatile SD activation.
- [ ] Identify exact hardware UART pinout, voltage and serial settings from reliable sources; passive boot-log capture first.
- [ ] Verify UART output, interactive console and recovery availability separately across bootloader, early QNX, normal boot, HMI crash, bootloop, emergency/update and recovery states; maximize availability without persistent changes or security bypass.
- [ ] Document independent recovery access; any necessary persistent change requires separate owner approval after verified backup.
- [ ] Verify SD autorun after backup; do not activate developer mode or modify internal storage for test.
- [x] Reconcile repository source to exact v0.9 archive and build/test reproducibly (tools/build.py, 2026-11-28).
- [x] Build isolated SD Runtime 0.1 with separate module JARs, marker-only autorun, one-shot manual runner and passive DSI data adapter (20 shell mocks, 18 Java checks passed; no QNX execution).
- [x] Disassemble native main menu and OSGi paths; dynamic CIO registration triggers persistence; installBundle unsupported. See research/sd-runtime/FIRMWARE-FINDINGS.md.
- [ ] Research supported RAM-only HMI integration; no parallel MIBMain or unverified live class replacement.
- [x] Implement all six key paths in the active adapter (v0.10): category keys incl. wheel PHONE, VOICE short via OEM long-press assistant path.
- [x] Reproducible build from firmware dump, v0.9 byte-identical, link check, bytecode verification, OEM key-path integration test (docs/v0.10).
- [ ] Context transition from native VW screen into projection on PHONE/NAV/MEDIA (still OEM).
- [ ] Validate 0.10 in stationary vehicle (docs/v0.10/ANLEITUNG.txt).
- [x] Prepare Codex handoff and AGENTS.md.

## Historical V1.0 persistent installation with recovery (ON HOLD — DO NOT INSTALL)
- [x] Locate DSI Android Auto and CarPlay interfaces.
- [x] Identify four display keys and two steering wheel keys.
- [x] Test J9 overlay loading on the actual device.
- [x] Test v0.9 nine replacement classes and isolated routing (207 + 92 assertions on Delphi).
- [x] Locate HMI supervisor configuration in the supplied STDF image.
- [x] Change deployment strategy per owner: persistent launcher, normal reboot, independent Telnet recovery; no live process replacement.
- [x] Build V1.0 beta installer and uninstaller with exact OEM comparison, verified internal and SD backups, same-directory staging and SD boot opt-in.
- [x] Pass 60 Linux mock filesystem and boot-fragment scenarios. QNX remains unverified.
- [ ] Deferred: actual persistent install and cold-boot validation. Not part of current strategy.
- [ ] Defer debug port activation unless necessary; no exposed debug port in V1.0.
- [ ] Validate actual HMI boot and OEM key-lock behavior with the overlay disabled.
- [ ] Validate PHONE/NAV/MEDIA on both platforms while stationary; preserve camera/PDC/phone priorities.
- [ ] Add switch from native VW UI into projection using existing context management.
- [ ] Integrate display VOICE and both steering wheel keys, retaining call answer/end and OEM voice semantics.
- [ ] Test disconnect, reconnect, long press, cancellation, and rollback.
- [ ] Bundle tests in one SD package; avoid unnecessary garage visits.
- [ ] Deferred: V1.0 beta installer/uninstaller validation.

## P1 — related modding research
- [ ] Study [Matze89x/mst2d-carplay-aid](https://github.com/Matze89x/mst2d-carplay-aid): CarPlay navigation in the first-generation AID cluster for Delphi MST2_EU_VW_P0879D. Upstream has documented two vehicle trials with crashes and successful restoration; not a working CarPlay-AID release.
- [x] Review backup/rollback strategy and documented vehicle trials; use independent own launcher design.
- [x] Compare [tehfalcon-vw/mst2-nar-carplay-maps](https://github.com/tehfalcon-vw/mst2-nar-carplay-maps), the NAR-oriented upstream. Do not install either project until hardware/firmware compatibility is checked.
- [ ] Investigate whether cluster integration is relevant to the Golf 7 GTD and its actual instrument cluster.

## P2 — ProjectionVoice (deferred)
- [ ] Investigate OEM microphone ownership and wakeword support for Hey Google/Hey Siri. Keep local, opt-in and separate from ProjectionKeys.

## New STDF evidence (2026-11-27)
The supplied 10,092,544-byte STDF image contains an ASCII occurrence of the procman HMI launch line at offset 0x16210 (path begins there). The file also references /etc/procman_core.cfg and /etc/procman_mfg.cfg. This is static evidence of the launch path, not proof of a safe runtime restart procedure. Next: extract and analyze the supervisor and startup configuration locally.

## Safety / publication
Repository is private. Authorized owner-supplied OEM assets and build artifacts may be archived in designated Git LFS directories; no public redistribution. LFS pointers verified against expected SHA-256. Keep the runtime patch disabled by default; never bypass OEM key-lock or priority screens.

- [x] Configure private asset directories for Git LFS.
- [x] Archive firmware and v0.9 package via Git LFS; all three pointers match expected SHA-256. Independent payload download not verified.

## VehicleMonitor — native read-only dashboard (new research)
- [x] Verify DSI vehicle-state and instrument-cluster data classes and identify native grid menu/CIO/app framework symbols in supplied firmware; see docs/vehiclemonitor-analysis.md.
- [ ] Trace actual Sport HMI and DSI callback code, signal units, validity and availability; investigate DPF/regen data availability separately.
- [ ] Build offline dashboard mock and telemetry model; no vehicle writes or active CAN/UDS diagnostics.
- [ ] After backup and recovery verification, validate existing signals on stationary vehicle.
- [ ] Investigate volatile native app registration with its own main-menu tile, view resources and OEM display priority; no persistent firmware modification or license bypass.
