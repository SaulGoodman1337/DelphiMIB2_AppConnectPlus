# AndroidAuto OEM binary atlas — 2026-11-29

Fresh offline analysis of uploaded AndroidAuto backup: SHA256 797264def1eb4bc96d3b8adcb63d54c3344d50889f760a23e69b2bc574cb81e0, 482967 bytes. ELF32 little ARM EABI5, stripped, QNX interpreter /usr/lib/ldqnx.so.2. Entry 0x105230, .text offset 0x5230 size 0x62b08. 25 sections, six program headers, 13 NEEDED libraries, 347 dynamic symbols (234 UND, including null symbol; 55 defined FUNC symbols). No target execution.

Local downloadable AndroidAuto_Delphi08xx_Binary_Atlas.zip contains full LLVM executable-section disassembly, readelf metadata, strings with offsets, section hex, symbol TSV, direct call TSV, heuristic function candidates, 34 source path hints, module/patch atlas and SHA256SUMS. ZIP integrity test passed. It is not uploaded to GitHub. No actual decompiler installed; complete C/C++ pseudocode and control-flow/semantic reconstruction remain outstanding. Linear dump has 101680 records, 1274 unknown, 8431 direct call sites, 1665 distinct direct targets, 846 prologue candidates; literal data may be disassembled as code, indirect calls/tailcalls omitted, counts not actual function counts. readelf reports a malformed/short QNX note; other metadata obtained.

## Module map
Observed source path hints (file offsets): Application 0x67d40, Dispatcher 0x67f38, Server 0x68200, SinkThread 0x692ac, Graphics 0x69ec0, AaSink 0x6a070, AaVideoSink 0x6c168, MediaVideoPlayer 0x6c770, AaMediaAudioSink 0x6cbe0, AaGuidAudioSink 0x6d1dc, MediaAudioPlayer 0x6d8f0, AaInputSource 0x6dd90, AaBluetoothEndpoint 0x6e298, AaSensorSource 0x6e7e0, AaVendorExtension 0x6ee18, SensorData 0x6f270, AaAudioSource 0x6f608, AaController 0x6fb30, UsbTransport 0x70068, Microphone 0x70438, Logger 0x70954, HeadUnit 0x70a04, HuTime 0x70ff8. XSAL C++ and SystemTimeAccess paths also present. Imports corroborate USB/AOA, GAL, audio, input, Bluetooth, sensors, QNX Screen, timing and SAL. These are source path hints, not recovered source files.

## Directly rechecked OEM instructions
- VA 0x124d94 mov r1,#4 (credits), file 0x24d94.
- VA 0x124df8 mov r3,#160 (density), file 0x24df8.
- VA 0x125008 mov r2,#2 (FPS argument), file 0x25008; call at 0x125010 to VideoSink::addSupportedConfiguration PLT 0x104e78.
- VA 0x126cc8 call decoder path 0x13ed00; 0x126db4 call display path 0x11d36c; 0x11d498 calls memcpy PLT 0x104944; 0x11d4d0 calls screen_post_window PLT 0x105040, flags=0. VA 0x125318 calls MediaSinkBase::ackFrames PLT 0x1048cc.
Semantics also rely on previous receiver/MCP audits. RC3 comprises 60 FPS, one credit, 110 density. No new patch generated. Actual frame rate, bitrate, latency, phone credit acceptance and RC3 behavior are unmeasured.

## Modifications roadmap
Prioritize actual FPS/pacing and encoder stream measurements, then credits, native profiler, zero-copy and GPU copy; async decode only after ownership and synchronization are understood. No established encoder bitrate field, no reason to increase MCP decoder maxBitRate without evidence. OEM HMI rendering is separate. Preserve resolution, touch mapping, readability, authentication, vehicle safety signals, focus/priority screens and protection mechanisms. P0 unchanged; no further deployment approved by this audit.

Owner reports successful earlier AA patch without AP Protection/EMB; record as observed test, not a universal safety guarantee. RC3 test pending.
