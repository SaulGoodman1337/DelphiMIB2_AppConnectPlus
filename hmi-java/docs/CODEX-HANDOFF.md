# Codex handoff — 2026-11-28

## Source evidence freshly inspected
STDF.bin (local upload named STDF(2).bin, 10,092,544 bytes): embedded /etc/rc at approximately 0x10200. Mount statements:
- 0x102ed: /dev/mmc0t177 -> /extbin
- 0x10327: /dev/mmc0t180 -> /persistence
- 0x1069f: /dev/mmc0t178 -> /lng
- 0x106d6: /dev/mmc0t179 -> /media
- 0x1098a: procman -f /etc/procman_core.cfg starts in background, before SD autorun.
- 0x10b19: if [ -f /tmp/developer ]; then check /sdc1/delphi.sh (0x10b37); call it with /sdc1/ (0x10bd2); else check slot 2 (0x10ce4, call 0x10d8b). OEM shows update and result screens. Trigger is boot-time; hot insertion not proven. Origin of /tmp/developer not found in STDF string search. Do not create it or alter developer settings solely for this test.
- 0x1620b: procman HMI launcher entry. No proven controlled restart interface.
- /dev/mmc0 and /dev/fs0 occur elsewhere in STDF; exact live geometry, extra boot areas and NOR raw-access semantics unknown.
EXTBIN_APPS.bin: original runHMI.sh builds bootclasspath /ifs1/delphi.jxe:/ifs1/MIBHMI.jxe plus OEM JARs, then starts de.vw.mib.MIBMain. Overlay proven only at startup in separate J9. Do not alter launcher in current phase.

## Backup scope and next task
Inventory via research/sd-preflight/inventory.sh, read-only on internal storage. Then design manual, read-only chunked raw capture from verified internal device nodes to verified removable SD; FAT32 file size limit 4 GiB minus 1 byte. Use independently confirmed geometry and byte counts, SHA-256 on PC, fail on short read or missing chunk, no ignored I/O errors, no writes to internal devices. Preserve file-level data separately where appropriate. Live mounted filesystem dumps may be inconsistent; distinguish full user-area dump from complete physical backup including boot regions and other stores. Investigate hardware recovery before calling a dump restorable. Store backups locally, not in GitHub by default (VIN, licenses, personal data). Do not use community backup script verbatim: it force-unmounts /persistence, and captures only selected files plus fs0. Reference: https://mibwiki.latealways.dev/MST2%20Delphi/D-Link%20patch%20%20FEC%2C%20SWaP%2C%20CP%2C%20CID

## Recovery and maintenance access (owner request)
- Preserve and document the existing root Telnet path, including network prerequisites and behavior without HMI. Do not expose it to untrusted networks.
- Inspect supplied firmware for SSH server binaries, libraries, startup scripts and supported authentication. Prefer key-authenticated SSH, limited to a trusted maintenance interface; first evaluate a volatile SD-based launch using compatible binaries and temporary configuration. SFTP/SCP if supported. Keep Telnet as fallback until SSH is verified. Do not store private keys or passwords in the repository.
- Investigate physical UART independently of HMI/network. Identify exact board and documented test points, voltage and pinout, serial settings, bootloader and QNX console stages. Start with passive RX-only logs; no assumed pinout or voltage. Establish a state matrix for cold boot, bootloader, early QNX, normal HMI, HMI failure, bootloop, emergency update and recovery. Record separately whether output, interactive input, authenticated shell or recovery is available.
- Aim for UART visibility/access in every technically possible powered state, including failures, but do not promise it. Power loss, hardware failure, or a disabled boot-stage console can make it unavailable. Persistent console activation, if necessary, requires separate approval after backup and risk assessment; no bootloader/IFS modifications in current phase.
- All device-side activation/tests require owner action, stable power and stationary vehicle or bench. Document recovery prerequisites and independent validation before any HMI patch.

## SD-only integration
After verified backup, marker-only autorun test. Local host mock tested four cases: invalid slot, missing sentinel, successful marker, existing result preserved. Syntax checked on bash, not QNX. Then examine actual J9/JXE mechanisms and process lifecycle; no persistent edits. An early startup overlay or supported debugger could be investigated if proven, but no known hot-load path yet. Do not start a parallel HMI, disable supervision, or expose unauthenticated debug.

## Existing work
V0.9 isolated tests on actual unit: base/overlay class probes, 207 routing and 92 active assertions, nine classes loaded in separate JVM; live HMI not verified. Actual adapter implements front PHONE/NAV/MEDIA only when projection already visible; VOICE/wheel and context transition not implemented. V1.0 persistent installer has 60 reported mock cases, never installed/validated on target; on hold. The original LFS ZIP is ground truth for source reconciliation.

## Definition of done for next PR
Reconcile v0.9 source with archive; reproducible tests; backup tool design and mock tests with explicit device/size/mount checks and no internal writes; inventory existing maintenance interfaces and create UART availability matrix; document unknowns. No install or vehicle interaction. Subsequent PR for runtime approach only after verified backup and marker test.

## Additional owner request — VehicleMonitor
Develop a native read-only vehicle-data dashboard with own main-menu tile if feasible. Static firmware findings and constraints: [vehiclemonitor-analysis.md](vehiclemonitor-analysis.md). Research may proceed offline; backup/recovery gates apply. Do not sidetrack current ProjectionKeys priorities or use active CAN/UDS, coding changes or license bypass.

## SD Runtime 0.1 foundation
See [research/sd-runtime](../research/sd-runtime/README.md). Separate J9 demo and passive DSI struct-copy adapter built locally. 20 shell mock scenarios and 18 Java checks passed. This is not a loader inside the live HMI. Actual native CIO registration is dynamic but writes to the persistence model; OSGi installBundle is unsupported. Next PR should research a supported volatile HMI entrypoint and a nonpersistent display/menu path. No new vehicle tests before backup/recovery. The binary ZIP is a local artifact, not uploaded to LFS.
