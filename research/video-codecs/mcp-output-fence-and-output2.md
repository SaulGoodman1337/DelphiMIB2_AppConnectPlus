# Output DMA ordering and output-2 use (issue #27, 30.11.2026)

Static analysis only, same verified inputs and wrapper as [mcp-completion-correlation.md](mcp-completion-correlation.md) (EXTBIN `4241058e…6346c`, MCP `488588f4…43ab5`, AndroidAuto `797264de…1e0`). No execution, no target change.

## 1. Is the picture complete when the notification is sent?
H.264 output path (0x85e1026c..0x85e102a6) per plane:
1. 0x85e1cf72 fills a transfer descriptor (r2 → +4, r3 → +0xc, stack halfwords → +8/+a/+10/+12) and calls 0x85e2219c with event 0x10 (luma) or 0x11 (chroma).
2. 0x85e2219c writes `1 << event` to base+0x2810/+0x2814: a manual event trigger (register layout consistent with TI EDMA3 shadow ESR, see [mcp-dma-transfer.md](mcp-dma-transfer.md)).
3. 0x85e2ddf4(2): RTOS wait/delay with argument 2 (BASEPRI critical section, scheduler calls). Seven call sites, six with 2 and one with 10.

There is **no completion check** between trigger and notification. The polling helper 0x85e1d03c (reads pending register +0x2868/+0x286c via 0x85e221dc, retriggers after 1000 polls, string "Waiting for DMA completion on event %d...") has **no direct BL caller and no literal pointer** in the MCP segment (whole-segment text search and byte search for 0x85e1d03c/0x85e1d03d). After the second plane the decoder stores the size (0x85e102b8), runs the descriptor release loop and returns; the wrapper then sends the notification.

Conclusion: the OEM treats "trigger + fixed delay of 2 units" as completion. The notification is **not a proven DMA fence**. Tick length is unknown. The OEM synchronous path renders immediately after the response, so the existing system already relies on this delay; an async pipeline would not be weaker than OEM as long as the reader starts only after the notification. It must not start reading earlier (e.g. on its own timer) and should not assume more than OEM does. Cache maintenance on the AP side is still not established.

## 2. Is output region 2 used?
AndroidAuto proxy fields for output 2 (virtual +0x4c, size +0x54; translation base +0x50/+0x58) are referenced only in:
- mmap setup 0x13fa2c..0x13fb08,
- init export to the video object 0x13e370/0x13e384 (object +0x18/+0x24),
- VP_Decode second translation range 0x13eee4/0x13eefc,
- uninit unmap 0x13e6d0/0x13e6d8.

In the AA video-sink functions 0x126000..0x126fff the object's output-2 pointer (+0x18) is **never read**; +0x24 (output-2 size) is read only for the init log at 0x1264d4. Decoding (0x126b88) uses only +0x14/+0x20. Reads of +0x18 at 0x127178/0x1272b8 belong to a function whose object has different field semantics (+0x18 compared with 1, +0x1c with 3); not shown to be the video object.

MCP side: the decoder writes only to the request destination (see correlation doc) and rejects a second decoder initialization while one is active (ctx+0x38, status 0x11, see [mcp-buffer-ownership.md](mcp-buffer-ownership.md)), so another client cannot open a parallel decoder on the same regions.

Conclusion: within the examined code, output region 2 is mapped, exported, accepted as a decode destination by the proxy translation, and otherwise unused. That supports using it as the second slot of the two-buffer model. Not excluded: indirect accesses, other processes mapping the same physical range (physical addresses come from the MCP init response at runtime), and Screen/other consumers.

## Effect on the host model
No model change needed: `complete()` already requires a correlated notification, and the reader is acquired only after it. Adapter contract additions:
- start reading a slot only after its notification (OEM has no stronger fence);
- use output 1 and output 2 as the two slots, each passed as the request destination;
- one outstanding decode (OEM loses concurrent requests);
- never unmap/uninit while a slot is READING (see teardown hazard).

## Open
Tick length of 0x85e2ddf4, AP cache handling for the output mappings, physical-address overlap with other processes, runtime behaviour. No QNX build, no device test.
