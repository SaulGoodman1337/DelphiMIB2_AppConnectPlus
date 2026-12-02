# Codec inventory — issue #27 (2026-11-29)

Status: preparatory A1/A2 evidence review only; C1 remains deferred until B4. No device action, binary patch, new decompilation or benchmark.

## Evidence reviewed
- [ELF inventory](../androidauto-oem/02-elf-inventory.txt): ARM ELF32; DT_NEEDED includes libautoreceiver.so.1, libscreen.so.1; no direct libavcodec dependency.
- [Strings](../androidauto-oem/04-strings.txt): file offsets 0x6c1c8 codec log, 0x6c2f0 mediaCodecType, 0x6c940 VP_Open(VP_CODEC_H264, ..., SYNCHRONOUS, VP_YUV_420SP, VP_MEMTYPE_RAW).
- [Binary atlas](../../docs/androidauto-oem-binary-atlas.md): AndroidAuto SHA256 797264def1eb4bc96d3b8adcb63d54c3344d50889f760a23e69b2bc574cb81e0; 482967 bytes. Decode call VA 0x126cc8, memcpy 0x11d498, screen_post_window 0x11d4d0.
- [MCP trace](../../docs/v0.2.1-mcp-decoder.md): MCP SHA256 488588f4a7b6ff3570c5803aab0bccfffe3db2239bafe9f38dcb5226acb43ab5. AA open 0x1265b8, IPC proxy 0x13e7f4; CP libScreenStream VP_Open 0x5e0c. Both request codec=1, chroma=9, mode=0, displayDelay=0, dpb=-1, memType=0. MCP handler 0x85e1b466, dispatch table 0x85e0ea28, stride 16, codec 1 open 0x85e0f262. Cortex-M4 IPU2 evidence. Exact silicon and accelerator revision unverified.
- Existing MCP maxFrameRate=30000 and maxBitRate=10000000 are creation parameters, not proven throughput limits. No change recommended.

These are reviewed existing exports and documented traces, not independently rehashed original binaries.

## Decision matrix
H.264: existing AA/CP path, baseline. HEVC: unknown protocol negotiation, dispatch and silicon support; research only. VP8/VP9/AV1: no positive projection or installed decoder evidence in reviewed artifacts. Do not advertise unsupported codecs. Software FFmpeg is a separate feasibility candidate, not an OEM replacement; verify ABI, CPU, memory, licensing and output integration first.

## Next evidence gates
1. Locate hash-verified original MCP and receiver binaries; inspect all valid dispatch entries, bounds, relocations, function targets and codec creation symbols. Do not infer codec IDs from table layout alone.
2. Trace receiver discovery codec enums, advertised capabilities and actual negotiated stream separately from MCP codec IDs. Check CP separately.
3. Identify SoC and exact accelerator revision from OEM evidence and vendor documentation.
4. Verify QNX SDP 6.5.0 ARM ABI and SDK availability; no build claim.
5. After B4 and explicit bench approval: controlled H.264 800x480 30/60 comparison, SPS/PPS, decoded/presented counts, CPU, memory, latency and errors. Only consider HEVC if protocol and backend support are established. Preserve OEM fallback, focus, camera/PDC and safety rules.

No persistent writes, no original firmware modification, no deployment. Roadmap: [C1](../../docs/ROADMAP.md).


## 30.11.2026
- [MCP completion correlation](mcp-completion-correlation.md): notification belongs to the single outstanding request; AP tag (request msg+8) is echoed via the picture descriptor; OEM handler drops a second concurrent async request.
- [Phase-specific timeouts](host/phase-timeouts.md) in the host model.
- [Output DMA ordering and output 2](mcp-output-fence-and-output2.md): notification follows trigger + fixed RTOS delay, no DMA completion poll; output region 2 mapped but unused by AA video sink.
