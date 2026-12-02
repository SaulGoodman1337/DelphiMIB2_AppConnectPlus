# H.264 optimization assessment
Evidence review of docs/v0.2-latency-audit.md, docs/v0.2.1-mcp-decoder.md and research/androidauto-oem/10-patch-atlas.md. No new disassembly or device measurements in this review.

Recommendation: prioritize existing H264 MCP pipeline over software HEVC/VP9/AV1. Hardware acceleration strongly suggested by TI codec interface; exact silicon and capacity unknown. Software-only new codecs remain a hypothesis.

- Baseline: measure actual received, decoded, posted and presented frames separately, CPU, temperature, audio sync and p50/p95/p99 latency. 60 fps requires sustained 16.67 ms frame interval, not necessarily end-to-end latency below 16.67 ms.
- Credits: compare OEM 4 and candidate 1, 2, 3, 4 at same negotiated rate; do not move ACK before ownership is resolved.
- Async: MCP supports mode selection, but CP VP_Decode 0x65ec skips synchronous output population and Callback_OutputReady 0x2674 only logs. Implement bounded ownership, callbacks, backpressure and flush before considering a candidate.
- Copy: AA memcpy 0x11d498, CP memcpy 0x5368. At 800x480 NV12 576000 B/frame, 34.56 MB/s payload at 60 fps, theoretical read+write 69.12 MB/s excluding stride/cache. Measure actual time. MCP forces RAW at 0x85e1b4ac–0x85e1b4c8; zero-copy requires verified buffer interoperability, not a mode patch.
- Decoder settings: displayDelay=0, dpb=-1 already. maxFrameRate=30000 and maxBitRate=10000000 not proven limits; TI reference guide describes fields as irrelevant. Do not patch blindly.
- Stream: inspect SPS/PPS, GOP, profile, actual bitrate and frame cadence. Decoder parameters do not control phone encoder.
- Bench: existing MCPUtility can test isolated decoder capacity with controlled streams only after owner approval, exclusive access and recovery. No lock removal.
- Preserve OEM focus, priority screens, camera/PDC and safety. C1 remains deferred until B4; no firmware modification. Priorities are hypotheses, not measured gains. QNX SDK and target measurements remain blockers.
