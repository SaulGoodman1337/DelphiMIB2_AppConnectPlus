# P0 — AP Protection / EMB evidence audit

2026-11-29. Highest-priority deployment blocker. Read-only inspection of original firmware; no radio access, modifications, or protection bypass.

## Reproduced evidence

Original EXTBIN_APPS.bin SHA-256 4241058e0d69dfdfaf1b0d7569b5cd42cf8db9c57037d3d6da6e3fbf91d6346c. Original STDF.bin SHA-256 ca4f7ac7264d6fd604f8339ecbedc5793f901fe39ab61986bd89d59367512caf. Both rehashed unchanged.

Archive member extbin/apps.tmp/hashes.txt: 315479 bytes, SHA-256 9f0df150218f09bae20fa16cad6a13e60e46cafd7c2b1fb4fb9f54a833096943. Lists both bin/AndroidAuto (482967 bytes) and bin/CarPlay (644087 bytes). Raw SHA-1 of OEM AndroidAuto matches its CheckSum entry; raw SHA-1 of OEM CarPlay matches neither CheckSum nor CheckSum1. Thus the exact checksum semantics are not fully established.

Archive member bin/PackageUpdate SHA-256 c06c1e055068c8eb66da829be9e88a96a6d865443536038951c437bf4e7cce02. File-offset string evidence:
- 0x65f68 /hashes.txt
- 0x66104 Pre checksum validation for package %s : %d
- 0x661b8 Post checksum validation for package %s : %d

STDF raw file offsets:
- 0x44b834 Cleared marker in persistency for %s because of recovery in EMB
- 0x44b8bc Finalize Update because of recovery in EMB
- 0x44b96c ! Emergency Guard : %d sec remains to reboot !

These support update-integrity and EMB-recovery functionality. Strings alone do not prove that AP Protection checks both executable files during normal boot, or that a mismatch in either is the precise EMB trigger. No inference of safe installation from the absence of an explicit AP Protection string.

## Release gate

HOLD. No on-device experiments with modified executable files. Do not edit hash lists, signatures, security mechanisms or recovery decisions. Need OEM-supported evidence of integrity compatibility and independently verified recovery before separately approved deployment. Prior RC1 Linux mock tests establish only file handling, not boot safety. Previously downloaded ZIPs retain old write-capable script and must not be used.

Current installer.sh (Git blob 0d95515e97e6d5cfd7cd6111e796ea2a187bd860) has all write operations removed; install and rollback exit 1 immediately. Host bash syntax check passed, and all four combinations of install/rollback with aa/cp and --confirm-recovery returned P0_HOLD and exit 1. Local file blob matched the committed blob. No QNX execution. Check mode remains read-only inventory, not installation authorization.

Offline profiler, SDK and graphics work may continue under AGENTS.md. No vehicle changes performed.

## Follow-up: update-only hypothesis (2026-11-29)

Reopened the locally supplied EXTBIN_APPS.bin, STDF.bin, STDB.bin and EMB.bin. Scanned all regular TAR members and the raw three images for case-insensitive literal hashes.txt, AP Protection/Application Protection variants and Emergency Guard. Outside the list itself, only PackageUpdate has direct hashes.txt matches in the TAR (four occurrences). STDF has three matches (0x2655e1, 0x265614, 0x2fd6a2); both string neighborhoods refer explicitly to archive extraction, update markers and post-extraction verification. No matching literals in raw STDB or EMB. Raw STDF boot-script text around 0x10200–0x11600 mounts EXTBIN, handles update markers and launches procman; no explicit hashes.txt reference in that inspected text. STDF EMB-marker/recovery strings around 0x44b7d4–0x44ba58 are also surrounded by SWDL-specific messages.

This strengthens the hypothesis that the observed hash-list consumers are update-related. It is not proof of update-only enforcement: string searches do not cover all compressed/nested contents, indirect references, or runtime control flow. A separate boot-time integrity mechanism remains unexcluded. No finding demonstrates that the two RC1 changes trigger AP Protection, and no finding establishes that they are safe. HOLD remains unchanged. No device action.

## Owner-reported device observation — AA RC1

The owner reports that the AA binary patch used so far has not triggered AP Protection or EMB and Android Auto operated successfully. Fix2 installation reported install_PASS with a missing-cmp warning; the uploaded backup has independently been rehashed as exact OEM (797264def1eb4bc96d3b8adcb63d54c3344d50889f760a23e69b2bc574cb81e0). This is positive compatibility evidence for the observed test, not a proof of universal safety for arbitrary binary changes, future updates, all boot paths or RC3. Exact boot sequence and observation duration are unknown; RC3 test result is pending. P0 remains unchanged. No protection modification or additional deployment approval.

## Follow-up — owner-reported RC3 restart, 2026-11-29

The owner reports a manual radio restart after the DPI change initially appeared ineffective. After restart the new DPI layout was visible, Android Auto felt distinctly smoother, and RC3 was reported to work excellently so far. No AP Protection or EMB event was reported. This is stronger empirical compatibility evidence for the tested AndroidAuto variants than the initial RC1 observation alone, including one explicitly reported radio restart. Not independent proof of all boot paths, future updates, long-term behavior or arbitrary binary changes. Exact running image hash, restart type and objective FPS not independently measured. Preserve P0 and OEM integrity mechanisms; no new deployment authorization or device writes.

## Nachtrag 30.11.2026 — Auslöser geklärt

Siehe [AP Protection – Auslöser](analysis/ap-protection-ausloeser.md). Kurz: Der VIP (`theft_sc_fsm`) vergleicht zur Laufzeit zwei CRC32-Werte, die `SystemManager` über 11 feste Dateien berechnet (u. a. `/etc/rc`, `procman_core.cfg`, `runHMI.sh`). AndroidAuto, CarPlay und `hashes.txt` gehören nicht dazu; `hashes.txt` wirkt nur beim Update. Die CheckSum-Semantik ist SHA-1 je 512-KiB-Block.
