# RC1 validation and parallel graphics research

2026-11-29. User-requested local FPS-only bench kit, based on the exact uploaded original archive. No SDK or QNX execution; no radio changes. No OEM binary, generated ZIP or device backup committed.

## RC1

Local ZIP SHA-256 e3e739cf7fc33afc30bb0cd0b7a33666818d5eba7d402fbb61f991a696d8a99b. Source under release/rc1. Contains both candidate executables and original archive copies, manifest, manual read-only preflight and local generator. The archive members have mode 0777, uid/gid 0/0; ZIP copies deliberately non-executable. Actual live file metadata not verified.

Reproduce locally:
```sh
python3 release/rc1/build_bench_bundle.py build /path/to/EXTBIN_APPS.bin ./Delphi08xx_60FPS_RC1_Bench.zip
python3 release/rc1/build_bench_bundle.py verify ./Delphi08xx_60FPS_RC1_Bench.zip
```

Actual tests: archive SHA-256, both member SHA-256 and exact sizes, instruction/literal bytes, exactly one changed byte per candidate, reverse-to-original comparison, ZIP CRC all passed. A deliberately modified CarPlay candidate in a newly CRC-valid ZIP failed the hash test. Wrong archive STDF.bin rejected. Existing output ZIP refused. Shell syntax of preflight.sh checked with bash -n only (not QNX executed). Verify mode validates the four binary entries; it does not authenticate scripts or documentation. Trust only reviewed source.

RC1 uses OEM credit window 4 and leaves every other component unchanged. No claim that 60 FPS is actually negotiated or displayed. Original archive copies are not a live-device backup. Deployment blocked by unknown live hashes/mounts, independent recovery and supported temporary process activation. Read-only preflight is the next gate. No procman restart, flash/update, OEM overwrite or automated installer. Preserve camera/PDC/priority surfaces. See release/rc1/README-DE.md.

## Parallel graphics audit

Re-extracted and SHA-256 verified:
- libWFDjacinto6.so: 7f465462a495050dd14e0e9a088db47aa2c7caba8b935d9be80fbea8eae96e62
- screen-pvr2d.so: e3720e0355f54e53eeaaf6f71260af7847f3ff27822e1786a39ec7e4cbeb7cd2
- graphics.conf: 97cf36e6257672d4b5437e80159f63b3c420e044da5945b0d5fbd825d1fdc69a

Original graphics.conf selects SGX540rev120, pvr2d blit-config, binds gfx/video1/video2/video3 to display 2, advertises NV12 and 800x480@60. Framebuffer class uses RGBA8888 and pipeline 4. No change to this configuration.

readelf and ARM disassembly of screen-pvr2d.so:
- pvr2d_alloc 0x1824; call at 0x1a4c to PLT 0xac0, relocation 0x38c0 PVR2DMemWrap.
- pvr2d_blit 0x1120; calls at 0x13f8 to PLT 0xacc (PVR2DBlt, relocation 0x38c4) and 0x1608 to PLT 0xa00 (PVR2DBlt3DExt, relocation 0x3880).
- pvr2d_finish 0xd18; call 0xdac to PLT 0xa3c (PVR2DQueryBlitsComplete, relocation 0x3894).

This establishes GPU blit and memory wrapping paths in the stock Screen module, not that MCP allocations can be wrapped or that a GPU copy is faster. A GPU copy still consumes bandwidth. It is an alternative if shared-buffer import proves impractical.

libWFDjacinto6.so exports wfdCreateSourceFromImage (0x283b4), wfdBindSourceToPipeline (0x1d788), update_pipelines (0x1a120), wfdDeviceCommit (0x8708), and BT.601/709 full/limited YUV-to-RGB coefficient objects at 0x2d100/0x2d114/0x2d128/0x2d13c. These identify candidate investigation points, not proof of actual color-space selection or direct scanout. Do not patch color matrices or pipeline priorities without observed stream metadata and correct display ownership.

Next: validate live preflight and recovery for RC1, then measure stock vs 60 FPS. Separate profiler branch remains blocked by missing QNX 6.5 SP1 toolchain; separate zero-copy branch requires matching Screen headers and an isolated synthetic buffer test, measured ownership and cache constraints. No speculative new patch.
