# MCP completion-to-request correlation (issue #27, 30.11.2026)

Static analysis only. No execution, no target change, no OEM bytes published.

## Inputs (verified this pass)
- `EXTBIN_APPS.bin` fetched via Git LFS from the private firmware reference repo: SHA256 `4241058e0d69dfdfaf1b0d7569b5cd42cf8db9c57037d3d6da6e3fbf91d6346c`.
- `extbin/apps.tmp/bin/mcp.bin` extracted with `tar -xOzf`: SHA256 `488588f4a7b6ff3570c5803aab0bccfffe3db2239bafe9f38dcb5226acb43ab5`. Record 2 (offset 632, length 0x1be742) wrapped as Thumb ELF at 0x85c72b00 (clang `-target armv7em-none-eabi`, `ld.lld -Ttext=0x85c72b00`), `llvm-objdump -D --triple=thumbv7em-none-eabi`.
- `AndroidAuto` from `research/androidauto-oem/input/analysis-input.zip`: SHA256 `797264def1eb4bc96d3b8adcb63d54c3344d50889f760a23e69b2bc574cb81e0`, `llvm-objdump -d` (ARM).

All MCP addresses are wrapper VAs, AndroidAuto addresses are ELF VAs.

## 1. AA request message (command 3, 48 bytes)
VP_Decode (AA 0x13ed00): msg+0 = 3 (0x13ee04), msg+4 = proxy sequence +0x74 after increment (0x13ee14), msg+8 = caller request word 0 (0x13ee24), msg+0xc = translated input address (0x13ee5c), msg+0x10 = input length (0x13ee6c), msg+0x14 = translated output address (0x13eed8 / 0x13ef08, two translation ranges). With the caller at 0x126b88, request word 0 is the AA object counter +0x28 (see [aa-output-buffer-selection.md](aa-output-buffer-selection.md)).

## 2. MCP command 3 handler 0x85e1b640
Copies request fields into decoder context: ctx+0x18 = msg+8 (0x85e1b65e), ctx+0x24 = msg+0xc, ctx+0x28 = msg+0x10, ctx+0x2c = msg+0x14 (destination), ctx+0x30 = msg+0x18 (capacity). msg+4 (AA sequence) is **not** read. If ctx+0x1c (async mode) is zero it decodes synchronously via 0x85e265be; otherwise it sets ctx+0x20 = 1 (0x85e1b680) and returns status 0.

**The handler does not check ctx+0x20 before overwriting.** A second async command 3 before the first one's notification overwrites ctx+0x18..0x30 and sets the flag again. The decoder task (0x85e22de6..0x85e22dee) calls the async wrapper 0x85e26628 when ctx+0x20 is set, and the wrapper clears ctx+0x20 at its end (0x85e2669c). If the second request arrives before the wrapper has copied ctx into its work block, it replaces the first (the first one's destination and tag are lost); if it arrives during the decode, the final clear of ctx+0x20 drops it. Either way one request never gets a notification. Exactly one outstanding async decode per context is a hard OEM constraint, not just a design choice.

## 3. Work block and H.264 decode 0x85e0f7d0
Async wrapper builds work block W at SP+0x20 (0x85e26642..0x85e26652): W+0 = ctx+0x10, W+4 = ctx+0x24 (input), W+8 = ctx+0x28 (length), W+0xc = ctx+0x2c (destination), W+0x10 = ctx+0x30 (capacity), W+0x1c = ctx+0x18 (**AA tag**), W+0x28 = 2.

H.264 slot 2 (0x85e0f7d0, r7 = W):
- clears W+0x14/W+0x18 (0x85e0f7e8/ec).
- acquires a picture descriptor via 0x85e249d2 with W+0x1c as fifth argument (0x85e0f86a..0x85e0f876). The helper stores it into descriptor +0x14 (0x85e24a04). The AA tag thus travels with the decoded picture.
- output path (dec+0x70 = picture handle nonzero, 0x85e101d2): W+0x1c = 0x85e24a2e(handle) = descriptor +0x14 (0x85e10200), i.e. the tag of the input that **produced the output picture**. W+0x20/W+0x24 = cropped width/height (0x85e10216/1c). Picture is written to r10 = W+0xc, the **current request's destination** (0x85e101e8), either as fill 0x85e2d236 or two plane transfers 0x85e1cf72 (selectors 0x10/0x11). W+0x18 = 1.5 × area or 0 (0x85e102b8). W+0x28 = 0/1 flag (0x85e102c6).
- no picture: W+0x18 stays 0 and W+0x1c keeps the current request's tag.

## 4. Notification to AA
Producer 0x85e23fa0 maps W into the 36-byte message (see [mcp-output-notification.md](mcp-output-notification.md)); AA's `Callback_OutputReady(vp_decodeResponse_t, void*)` receives aggregate words 0..6 = msg+8..+0x20 (see [aa-async-response.md](aa-async-response.md)). Combined:

| aggregate word | msg | W | meaning (this pass) |
|---|---|---|---|
| 0 | +8 | +0x1c | tag of the input that produced the picture (or current tag without picture) |
| 1 | +0xc | +0x14 | dec+0x6c (unresolved) |
| 2 | +0x10 | +0x18 | bytes written to destination, 0 = no picture |
| 3 | +0x14 | ctx+0x14 | context token (not per frame) |
| 4 | +0x18 | +0x28 | 0/1 flag, 2 if not overwritten (unresolved) |
| 5 | +0x1c | +0x20 | width |
| 6 | +0x20 | +0x24 | height |

The destination address and AA's msg+4 sequence are **not** echoed.

## Consequences for the two-buffer model
1. Correlation is by serialization plus tag: since only one decode can be outstanding, a notification belongs to the single outstanding request, and the picture is in *that request's* destination slot. The adapter calls `complete(outstanding_ticket, bytes != 0)`.
2. The tag is AP-chosen and echoed through the decoder's picture descriptor. The adapter should pass its own 32-bit tag (e.g. low 32 bits of the ticket serial) instead of AA's picture counter and check it: equal tag = picture from this input; a different, older tag = decoder output delay/reordering (picture still lands in the current destination, so slot ownership is unaffected); an unknown tag = protocol fault → `decode_timeout()`-style quarantine.
3. Submitting while a decode is outstanding loses that request in the OEM. The model's backpressure (`submit()` rejects while any slot is DECODING) is mandatory.
4. MCP's decode path writes only to the request-supplied destination (W+0xc). In the examined code MCP never selects output region 2 itself. Whether AA or another client uses region 2 (proxy +0x4c/+0x54) is still not excluded (see [mcp-buffer-ownership.md](mcp-buffer-ownership.md)).

## Open
- Meaning of W+0x14 (dec+0x6c) and the W+0x28 flag; whether the decoder can emit more than one picture per input (multiple notifications) — not seen in this function, which produces at most one notification per call.
- Transfer helpers 0x85e1cf72/0x85e2ddf4: DMA completion vs. notification ordering (cache/visibility before callback).
- AA-side use of output region 2 and the second translation range.
- No runtime confirmation. No QNX build. No firmware or device change.
