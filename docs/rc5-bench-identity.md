# RC5 – Extended bench identity

Owner explicitly states the unit is on a bench and requests developer identification, with local distraction protection retained. 2026-11-29. P0 remains unchanged.

## Fresh source checks
Read actual /mnt/data/AndroidAuto and RC4 installer ZIP. OEM SHA256 797264def1eb4bc96d3b8adcb63d54c3344d50889f760a23e69b2bc574cb81e0; RC3 SHA256 99942554085533605d15986f304a67619178cbf635bc86d8269837b68b7cd6e0; RC4 SHA256 50173987dcb4412b4b999958fa860f04d162e468bc54a6210602d26818254a61. Re-extracted libautoreceiver.so.1 SHA256 e14aa58d7867955d968d291fd43b941223fb5072ca7184d8885ef40f2323c92d.

The legacy receiver has separate make, model, headUnitMake and headUnitModel fields (protobuf fields 2,3,7,8). AndroidAuto session initialization 0x11dfc8 supplies vehicle and HU strings in two groups at 0x11e238 and 0x11e32c. Controller::sendServiceDiscoveryResponse and SerializeWithCachedSizes corroborate separate fields. Public DHU 2.1 capture: https://github.com/mrmees/open-android-auto/blob/main/docs/channels/architecture.md . This is independent reverse-engineering documentation, not a Google compatibility guarantee.

RC5 derives from RC3 and changes the four core identity name fields. Actual software version/build, model year, local driving-state logic and protection mechanisms unchanged. RC5 is not a full DHU emulator. Phone-side app/developer recognition and preservation of phone-side distraction policy remain unverified. Isolated bench only; no vehicle use, no AP Protection bypass.

## Local verification and artifact
RC5 SHA256 e2907d04218c9b8f4731b5138519913b0c7419ac3045919dbb8808d2014ef51b. 482967 bytes; 38 differing bytes relative to RC3, 41 to OEM. Exact changes checked against source bytes; inverse patch returns RC3 byte-for-byte. LLVM disassembly verifies changed session-construction instructions. No execution of ARM firmware.

Delphi08xx_RC5_Bench_Identity_Installer_Kandidat.zip, 727939 bytes, SHA256 1e39c4f796e8b17a85f5ec2adc4a4828ecaff36801fd6ba54f191cacd26e7ba4. ZIP CRC and exact entries verified. Contains OEM reference, RC3, RC4, RC3-4Credits, RC5, manifest and installer/uninstaller based on previous RC4. Existing verified AndroidAuto.backup required and retained. Four host-only shell mock invocations passed with PATH limited to cp/mv: RC4->RC5, RC5->RC3, RC3->4Credits, 4Credits->OEM; both scripts passed sh -n. Not a QNX device test. P0 release not established; no automatic reboot or remount. No binary upload via current connector. No other repository changed.
