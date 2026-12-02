# Android Auto output buffer selection

## Evidence and reproducibility

Existing locally extracted AndroidAuto (/tmp/aa-next) SHA256 verified: 797264def1eb4bc96d3b8adcb63d54c3344d50889f760a23e69b2bc574cb81e0. Archive not rehashed or freshly extracted in this pass. Commands: sha256sum; llvm-objdump -d --start-address=... --stop-address=...; readelf -rW; strings -a -t x. Inspected ranges 0x126334..0x126490, 0x13e008..0x13e47c, 0x13f7cc..0x13fb0c, 0x126b88..0x126e50, 0x13ee70..0x13ef10, 0x11d36c..0x11d4dc. All addresses are ELF VAs. No proprietary binary published.

## Proxy initialization and object mapping

The init call at 0x126470 passes pointers to object fields in a descriptor at stack+0x20. The proxy init function 0x13e008 writes six values through those pointers at 0x13e314..0x13e388. Mapping (object offset / proxy source / inferred semantics):
- +0x10 / +0x2c / input virtual pointer
- +0x1c / +0x34 / input size
- +0x14 / +0x3c / output 1 virtual pointer
- +0x18 / +0x4c / output 2 virtual pointer
- +0x20 / +0x44 / output 1 size
- +0x24 / +0x54 / output 2 size

The three mmap_device_memory call sites 0x13f8a0, 0x13f98c and 0x13fa78 and response field pairs +0x14/+0x18, +0x1c/+0x20, +0x24/+0x28 independently support this mapping. OEM diagnostic string at file offset 0x6c8b4 names input and output buffers 1 and 2. This does not establish exclusive ownership of output 2.

## Current synchronous processing

Function entry 0x126b88: object+0x10 plus object+0x30 is input memcpy destination (call 0x126be8); accumulated input length is incremented at 0x126c00. Request at SP+0x34 has five words: counter (object+0x28), input pointer (+0x10), input length (+0x30), output pointer (+0x14), output capacity (+0x20). Stores at 0x126c78, 0x126c90, 0x126c6c, 0x126c9c, 0x126c84 respectively. VP_Decode called at 0x126cc8 with response at SP+0x48 and timeout argument 300 (units unknown).

On return status zero and nonzero response word +8 (0x126d60..0x126d74), counter increments at 0x126d88. Renderer receives the same object+0x14 pointer, width and height from +4/+8 at 0x126d90..0x126db4. Input length reset at 0x126e48. No output-2 selection or alternating branch in this function. This is a local call-path conclusion, not proof output 2 is unused globally or safe to repurpose.

Proxy VP_Decode accepts an output pointer in request+0xc. At 0x13ee70..0x13eed8, checks pointer start within proxy+0x40..+0x40+size(+0x44), translates offset plus bus base(+0x48). Else 0x13eee0..0x13ef08 translates relative to proxy+0x50 and bus base(+0x58). Second range and end-of-buffer validation not established in this excerpt. This supports a candidate alternating destination mechanism but does not prove asynchronous or concurrent decode support.

## Rendering

Renderer 0x11d36c calculates width*height*1.5 (0x11d3fc..0x11d420). Relocations verify imported names: screen_get_window_property_pv PLT 0x1048f0, screen_get_buffer_property_pv 0x104f50, memcpy 0x104944, screen_post_window 0x105040. Calls at 0x11d458, 0x11d47c, 0x11d498, 0x11d4d0 respectively. Property IDs 37 and 34, post count 1 and flags 0. No result checking between these calls in this excerpt. No proof of display-release fence, stride compatibility or physical presentation. CPU copy still present.

## Next gate

Do not change firmware or allocation dimensions. First check cross-references and ownership of output 2, especially encoder/other clients and proxy close lifecycle. Then design a host-only buffer ownership model (FREE -> DECODING -> READY -> COPYING/SCREEN_OWNED -> FREE), separate decoder completion from display release, require validated bounds and cache contract. Copy-based two-buffer staging is lower risk than direct Screen import; neither is proven operational. No claim of FPS improvement. C1 remains deferred until B4; no target execution, no full decompilation or device changes.