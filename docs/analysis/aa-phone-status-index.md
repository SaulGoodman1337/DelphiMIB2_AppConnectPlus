# PhoneStatus research index — #10

30.11.2026 — All nine analysis documents verified readable on the default branch. Historical notes are retained; later evidence supersedes earlier unknowns.

| Document | Scope |
|---|---|
| [Initial analysis](aa-phone-status.md) | Integration gates and acceptance matrix |
| [Native wire](aa-phone-status-native.md) | RX 0x8001, TX 0x8002, parser and callback |
| [Registration](aa-phone-status-registration.md) | Router and discovery |
| [Registration follow-up](aa-phone-status-registration-followup.md) | Eight direct sites audited |
| [Firmware inventory](aa-phone-status-firmware-inventory.md) | EMB/STDB/STDF offsets and hashes |
| [ELF symbols](aa-phone-status-elf-symbols.md) | Original field names, enum constants and addresses |
| [DSI ABI](aa-phone-status-dsi-abi.md) | Typed functors, relocations and dispatch |
| [DSI layout](aa-phone-status-dsi-layout.md) | Receiver 0x78 vs DSI 0x84 stride, comparison behavior |
| [Java mapping](aa-phone-status-java-mapping.md) | DSI fields, attributes and HMI trace-only callbacks |
| [Instantiation and callback ABI](aa-phone-status-instantiation.md) | Endpoint never instantiated in EXTBIN_APPS; assembly-verified 0x78 record and aggregate |

## Current gates
PhoneStatusEndpoint is never instantiated or advertised in EXTBIN_APPS (no constructor, no vtable import); an adapter needs its own endpoint in the AndroidAuto process. Receiver-to-DSI producer linkage not proven; signal scale, DSI enum mapping, call direction/identity and thumbnail resource handling unresolved. Isolated C++98 decoder/session model with synthetic host tests: [features/aa-phone-status](../../features/aa-phone-status/README.md). Next: verified OEM adapter. Preserve Bluetooth ownership and OEM priorities. No outbound actions or private data logging.

## Scope of push
Analysis documentation plus host-only prototype (decoder, session model, synthetic tests passed on host GCC 13.3, C++98). No OEM adapter, target build, new decompiler export or firmware patch. Existing original exports are referenced by [archive index](ARCHIVE.md); raw uploaded OEM firmware and ZIP files are not newly uploaded by this commit. No other feature files modified.
