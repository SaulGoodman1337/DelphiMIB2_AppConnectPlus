# RC3 installer candidate and stream bitrate recheck

2026-11-29. Owner requests stream quality investigation, RC3 installer, simple scripts and direct implementation. P0 remains unchanged.

## Fresh checks
Original EXTBIN_APPS.bin and uploaded AndroidAuto backup SHA256 match documented values. Re-extracted AndroidAuto, libautoreceiver.so.1 and mcp.bin; all three hashes match prior audit. Exact little-endian 10000000 literal is absent from both AndroidAuto and libautoreceiver.so.1; mcp.bin contains it at file offsets 0x19ccd4 and 0x1a53ac. The first is the previously traced decoder maxBitRate literal (VA 0x85e0f55c); the second is not newly classified here. MCP has VE encoder bitrate log strings, which do not establish control of the phone's AA encoder. Fresh readelf symbol inspection confirms the eight VideoConfiguration field constants and no bitrate field among them. This is not exhaustive proof no other negotiation path exists. Actual stream bitrate has not been measured. No bitrate or MCP patch.

## Installer candidate
Local Delphi08xx_RC3_AA_Installer.zip, 582502 bytes, SHA256 aae79795fd178983a1ce5d85ee8a6bb78c75786c5015ea35bab2bd1f1dc4f995. RC3 SHA256 99942554085533605d15986f304a67619178cbf635bc86d8269837b68b7cd6e0; exact three byte differences from verified 482967-byte OEM. Includes OEM, RC1, RC2 and RC3 files, manifest, AA-only install/uninstall scripts. Retains existing AndroidAuto.backup, refuses missing backup; no overwrite of original backup even when upgrading RC1/RC2. cp/mv required, cmp/sync optional. Without cmp no live identity verification, PC check required before any later release. No automatic reboot or remount. Uninstall restores OEM backup rather than RC1.

Actual local checks: both script syntax checks passed with /bin/sh; host mock path substitutions only, with restricted PATH containing cp/mv and with normal PATH. RC1->RC3, RC3->OEM and missing-backup refusal passed in both environments (six invocations); OEM backup unchanged, binary contents verified. ZIP CRC and all entry bytes checked. No QNX test or device execution. Not a P0 deployment approval. Do not remove existing backup or change protection. Local ZIP not committed.
