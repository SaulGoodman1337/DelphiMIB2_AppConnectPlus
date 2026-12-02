# MCP output notification producer
Verified original archive SHA256 4241058e0d69dfdfaf1b0d7569b5cd42cf8db9c57037d3d6da6e3fbf91d6346c and MCP 488588f4a7b6ff3570c5803aab0bccfffe3db2239bafe9f38dcb5226acb43ab5 using sha256sum after tar -xOzf extraction. Extract record 2 with dd skip=632 count=0x1be742 (decimal count passed to dd); assemble .thumb .text .incbin with clang -target armv7em-none-eabi, link ld.lld -Ttext=0x85c72b00, llvm-objdump -D --triple=thumbv7em-none-eabi. Data regions may be misinterpreted as instructions; only selected control flow used.

Output notification producer 0x85e23fa0 allocates 0x24 bytes via 0x85e13930 at 0x85e23fb2; sends via 0x85e13296 at 0x85e23fe4. ADR at 0x85e23ff2 resolves output-ready send failure string 0x85e240e4; 0x85e24002 resolves allocation failure 0x85e24114. Type zero written at 0x85e23fd8. Error producer 0x85e2401c writes type 1. Message +4 not established.

Direct caller 0x85e26628: constructs local work block at SP+0x20, calls codec dispatch via context+0xc -> table+8 at 0x85e26658. Success calls stats helper 0x85e2651c, then notification producer at 0x85e26678; failure calls error producer at 0x85e26694. Both clear context+0x20 at 0x85e2669c after notification call. This is a state word, not proven buffer-release flag. No AP consumption handshake established in this function.

Mapping from caller work block (base SP+0x20) to message:
| msg offset | source | store VA |
|---|---|---|
|8|work+0x1c|85e23fce|
|c|work+0x14|85e23fc8|
|10|work+0x18|85e23fcc|
|14|context+0x14|85e23fde|
|18|work+0x28|85e23fd0|
|1c|work+0x20|85e23fd4|
|20|work+0x24|85e23fda|

Token comes from context, not a proven per-frame ID. Sync wrapper starts 0x85e265be and uses identical logical mapping, with status +0x18 (0 or 9), remaining three fields at +0x1c/+0x20/+0x24. Work+0x28 initialized to 2 before codec call in both wrappers; meaning unknown.

Existing MCP timing candidate: helper 0x85e2651c subtracts context+0x48 from +0x50, converts via helper calls, accumulates +0x58/+0x5c, increments +0x64/+0x68, computes average +0x54 and max +0x60; when +0x5c exceeds 999 logs and resets +0x5c/+0x68. Adjacent strings at 0x85e266a0 and 0x85e266be describe decoded frames/time in ms and average/high/number. Exact clock units and enablement still unverified; investigate existing diagnostics before adding instrumentation.

No full decompilation, target execution or firmware changes. Buffer ownership, cache maintenance and producer work field semantics remain open. C1 remains deferred until B4.
