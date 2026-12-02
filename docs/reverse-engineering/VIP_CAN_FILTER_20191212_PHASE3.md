# VIP DCAN receive object configuration — phase 3

Issue [#61](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/61). Input VIP1(1).bin, 2621440 bytes, SHA-256 e1892b727050e11ae838a655f068e1bd9f4271fd6982d339611ab62fc0071716, verified again. Static read-only analysis with clang ELF wrapper and LLVM Thumb disassembly of initialized section (file 0x594, load 0x80000000, size 0x1efba8). Literal values independently read as little-endian words from source binary. File offsets and runtime addresses must not be interchanged.

## Initialization evidence
Function at runtime 0x80064fc8 / file 0x6555c selects controller base by indexed 32-bit load. The controller table is ordered DCAN2 then DCAN1. Three nonempty object initialization loops, plus an empty range, are supported by the literal-pool targets and two controller-indexed 16-bit bounds each. Zero-based loop ranges are [0,1), [1,1), [1,60), [60,64). Hardware object numbering is one-based (the loop counter is incremented by one for the transfer).

| Objects | Count per controller | Static configuration interpretation |
|---|---:|---|
| 1 | 1 | TX object; arbitration direction and TX interrupt enabled |
| 2–60 | 59 | Table-based RX; arbitration values in parallel halfword arrays, mask not enabled (UMask=0), receive interrupt enabled, EOB=1 |
| 61–64 | 4 | RX with UMask and receive interrupt enabled, alternating EOB; consistent with two two-object FIFO groups |

For DCAN2 the 59 regular arbitration records contain 19 standard and 40 extended formats; for DCAN1, 10 standard and 49 extended. Classification is by XTD bit (bit 30 of combined arbitration word). All 59 combined words within each controller are distinct, all have DIR=0, and all standard-format records have zero lower 18 ID bits. 118 total regular RX entries, not necessarily 118 globally distinct IDs. Four masked RX objects per controller are separate from that count. Their actual matched traffic is not implied by regular-entry counts.

## Important interpretation
UMask unset is not equivalent to accepting all frames: the arbitration fields still determine ordinary message-object matching. UMask set selects additional acceptance mask semantics. EOB marks the last object of a FIFO. Register semantics cross-checked with https://android.googlesource.com/kernel/lk/+/6119b03f801bcdfc52c9375d1e7637d5e7298528/platform/am335x/ti/include/hw/hw_dcan.h and https://docs.rtems.org/doxygen/releases/rtems-5.2/reg__dcan_8h_source.html .

## Limits and next step
This is reconstruction of a static initialization path, not a live controller dump or full decompilation. Physical MIBCAN/ICAN wiring, configuration variant selection for masked objects, application dispatch and signal semantics are not yet established. No firmware modification, no traffic injection, no changes to OEM protections. Next: read-only receive dispatch analysis and comparison against passive logs on an isolated bench. No raw CAN-ID-to-vehicle-function mapping inferred from arbitration words alone.
