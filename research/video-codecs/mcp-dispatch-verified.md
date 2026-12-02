# MCP dispatch — original binary verification

Archive SHA256 4241058e0d69dfdfaf1b0d7569b5cd42cf8db9c57037d3d6da6e3fbf91d6346c; MCP SHA256 488588f4a7b6ff3570c5803aab0bccfffe3db2239bafe9f38dcb5226acb43ab5 (1837070 bytes). Both match prior evidence; all seven segment CRC32 verified. Receiver .so and .so.1 both SHA256 e14aa58d7867955d968d291fd43b941223fb5072ca7184d8885ef40f2323c92d (1621327 bytes). No original bytes published.

Table VA 0x85e0ea28, file 0x19c1a0, little endian:
| ID | slot 0 | slot 1 | slot 2 | slot 3 |
|---|---|---|---|---|
|0|85e1b413|85e1b411|85e1b40b|85e1b405|
|1|85e0f263|85e0f571|85e0f7d1|85e0f191|
|2|85e1795b|85e17c4d|85e17ead|85e17889|

Method: Python tarfile read regular archive members, hashlib, struct, zlib; synthetic ELF wrapping record 2 (load 0x85c72b00, offset 0x278, size 0x1be742), clang -target armv7em-none-eabi, ld.lld -Ttext=0x85c72b00, llvm-objdump -d --triple=thumbv7em-none-eabi with selected address ranges. No execution.

Handler 0x85e1b49a loads codec from request +0xc; 0x85e1b49c compares zero, 0x85e1b49e branches to 0x85e1b55a; 0x85e1b4a0 compares 2, 0x85e1b4a2 signed BGT to same target. 0x85e1b4a4 loads table literal at 0x85e1b59c (verified value 0x85e0ea28); 0x85e1b4a6 indexes by ID<<4. Positive IDs 1 and 2 accepted by this check; negative values not proven rejected here, upstream validation unknown. ID0 stubs return 0/-1 or immediately return. ID3 bytes are 0x30,0,0,0x85e0ea80, not a decoder record.

ID2 open 0x85e1795a allocates context, initializes creation block size 0x6c, sets 30000 at block +0xc, aligns dimensions to 16, calls same creation routine as H264 at 0x85e17a64 -> 0x85e26b42. M4VDecoderOpen strings at file 0x1a544f, 0x1a5488, 0x1a54bf, 0x1a54f3, 0x1a552b lie in this function's adjacent literal/log region. Strong evidence ID2 is MPEG-4 Visual decoder; exact profile and runtime support unknown. Misleading generic H264 failure string at 0x1a55c0 does not override M4V evidence. No HEVC/H265/VP9/AV1 matches in printable MCP strings under case-insensitive search; absence alone is not proof of silicon limitations. No positive ID for these in this handler.

Conclusion: retain H264; MPEG-4 Visual is not HEVC and no AA negotiation support established. HEVC cannot be enabled merely by selecting another positive codec ID in this handler. Next receiver enum/negotiation and silicon identification. Partial targeted disassembly, not complete decompilation; no device test. Existing inspector not executed verbatim; equivalent direct extraction plus CRC checks performed. C1 deferred until B4.
