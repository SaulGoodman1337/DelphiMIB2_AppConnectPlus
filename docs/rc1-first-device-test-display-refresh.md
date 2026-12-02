# RC1 first owner test and Delphi panel refresh research

2026-11-29. P0 AP Protection remains highest priority; no release authorization inferred. No device action by assistant. No modifications to reference firmware repositories.

## Owner-reported device test

- QNX Fix2 AndroidAuto install returned install_PASS (no restart) with WARNING: live version not verified (no cmp). SD backup and installed file reported 482967 bytes. Owner subsequently reported Android Auto works. No AP Protection/EMB event reported in this test. Whether cold boot, warm reboot or only a projection reconnect occurred, exact test duration, and live executable hash are not established.
- Owner is unsure of actual FPS and requests research into panel refresh and remaining optimizations. CarPlay not reported tested. This is a functional observation, not proof of 60 FPS, general AP Protection compatibility, or verified live rollback. P0 hold remains.
- Rechecked actual uploaded backup /mnt/data/AndroidAuto in this session: SHA-256 797264def1eb4bc96d3b8adcb63d54c3344d50889f760a23e69b2bc574cb81e0 (exact OEM reference). Reopened Fix2 ZIP original and candidate: 482967 bytes each, original hash as above, candidate 2bbc06adbca20ff93bc74cce41b1fcf9e396631ab55c943e06f30170d65c8f80, bytes at 0x25008 0220a0e3 / 3c20a0e3. Local ZIP inspection does not establish installed executable identity.

## New independent firmware evidence: nominal panel refresh

Rehashed original EXTBIN_APPS.bin: 4241058e0d69dfdfaf1b0d7569b5cd42cf8db9c57037d3d6da6e3fbf91d6346c. Read members directly from TAR; readelf and llvm-objdump on extracted copies only.

- usr/lib/graphics/jacinto6/graphics.conf SHA-256 97cf36e6257672d4b5437e80159f63b3c420e044da5945b0d5fbd825d1fdc69a; jacinto6-debug/graphics.conf SHA-256 982c4afce0de77faf7c69571e876e34829844cc68c5977005f4d14c4fc9f67d5. Both specify display 2, J6-LCD1 -> LVDS, video-mode = 800 x 480 @ 60, formats rgba8888 rgbx8888 nv12. Gfx/video1/video2/video3 bound to 2. OEM framebuffer RGBA8888, pipeline 4.
- usr/lib/graphics/jacinto6/libwfdcfg-delphi-j6.so (identical debug copy), SHA-256 be89675915253ef2c652a9af0800822c43cf9eb8d5595a54f8e0fe0e4f8d7c91. dumpTiming at VA 0x1030, instructions 0x1058..0x10cc compute horizontal/vertical totals from uint32 active dimensions at +4/+8 and three uint16 blanking fields per axis; 0x10e4..0x110c compute pixel clock kHz * 1000 / (Htotal*Vtotal). Diagnostic string at file 0x36e4. wfdcfg_mode_list_create 0x2b64, port 2 branch 0x2d84, fallback 0x2de0..0x2dfc references table VA 0x5110 (file 0x4110), stride 32. Two embedded timing records:

| File offset | Pixel clock kHz | active | H blanking fields | V blanking fields | total H x V | nominal refresh Hz |
|---|---:|---|---|---|---|---:|
| 0x4110 | 33200 | 800x480 | 126,40,88 | 4,10,31 | 1054x525 | 59.998193 |
| 0x4130 | 30000 | 800x480 | 48,41,40 | 3,26,29 | 929x538 | 60.023769 |

These values are computed from the actual embedded data, not measured display behavior. Port 2 has alternate selection branches and user timing handling. String /etc/user_timing.cfg at file 0x3634, parseTimingConfig at VA 0x22ac; no on-device config inspected. Do not edit timing or create override files. libWFDjacinto6.so contains wfdWaitForVSyncQNX and LCD1 pixel-clock-change diagnostic at file 0x31050. Actual clock, selected mode and runtime panel refresh remain to be verified. Strong evidence stock LVDS output is designed for approximately 60 Hz. No proof OEM HMI renders at 60 fps, no proof AA negotiated or delivered 60 frames. No need to modify display mode to test current hypothesis.

## Measurement before further patches

1. Stationary, external 120/240 fps phone video of continuous map movement or scrolling, fixed camera/lighting. Compare visibly distinct frame changes in 1–3 s segments, exclude rolling-shutter partial updates, static intervals and camera duplicate frames; at 240 fps a 60 fps source ideally changes every 4 camera frames, 30 fps every 8. Also test OEM UI separately. This can estimate visible content cadence, not prove physical refresh from a static image. No system change necessary. Do not request further installations or restarts solely for comparison under P0 hold.
2. Read-only existing boot diagnostics if available: use command -v sloginfo first; capture existing timing log (pixelClock/refresh/video-mode) if present, no debug setting or logger change. No claim command/log present on device.
3. Separately inspect OEM HMI scheduling/animation cadence and negotiated AA stream rate; no identified HMI FPS cap yet.
4. Native QNX profiler once licensed 6.5 SP1 ARM toolchain and compatible headers available. Measure receive, decode+IPC, YUV copy, post, ACK and independent visible presentation. No new injection.
5. Existing candidate maxUnacked 4 -> 3/2 may reduce backlog but can harm throughput. No next on-device patch before evidence and P0 gate.
6. Zero-copy removes theoretical 576000 B/frame CPU NV12 copy (34.56 MB/s payload at 60 fps; approx 69.12 MB/s read+write), not a measured bottleneck. GPU blit alternative. Buffer mapping, cache, ownership, stride, release synchronization and OEM priorities remain constraints.
7. Decoder pipelining/async only after profiling; cannot simply flip mode; OEM displayDelay=0, dpb=-1 per previous MCP audit. No arbitrary timeout, DPB, priority or global compositor changes.
8. Quality: measure actual H.264 bitrate, SPS/PPS, range, profile and artifacts; no confirmed bitrate control in legacy AA video configuration. Do not raise resolution above 800x480 without evidence. Frame pacing and latency more useful than speculative quality flags.

No new patch generated, no real FPS measured, no device writes, and no AP Protection bypass. Research only.
