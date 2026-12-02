# VIP CAN acceptance filter — static investigation

Issue: [#61](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/61). Date: 2026-11-30.

## Input and method
`VIP1(1).bin`, 2,621,440 bytes (0x280000); SHA-256 `e1892b727050e11ae838a655f068e1bd9f4271fd6982d339611ab62fc0071716`. Header identifies `VIP_20191212_SOP4.1`, `STD2Nav_EU_VW`. Embedded TI SYS/BIOS 6.37.05.35 ARM M3/Ducati paths and Thumb-2 instructions. Method: string extraction with file offsets, little-endian word inspection, preliminary LLVM Thumb disassembly. No live hardware, complete decompilation or functional test. All offsets below are file offsets, not runtime addresses.

## Evidence
| File offset | Observation |
|---|---|
| 0x1E6904 | LE32 0x48480000, DRA7 DCAN2 base |
| 0x1E6908 | LE32 0x4AE3C000, DRA7 DCAN1 base |
| 0x008A4 | can_il_rx.c |
| 0x0A040 | Can_Rx_Stop_Polling_MIBCAN |
| 0x0A090 | Can_Rx_Stop_Polling_ICAN |
| 0x3C8F0 | can_ctrl.c |
| 0x6961C | can_il_tx.c |
| 0x88B30 | can_most_rtr.c |
| 0xE9464 | Com_Proxy CAN_MOST: Message discarded as CAN MOST thread is not active |
| 0xEEA04 | shell_comp_cmd_can.c |
| 0xF68A0 | can_diag.c |
| 0x108218 | can_appl.c |
| 0x11C060 | can_trcv.c |
| 0x122B80 | can_tp.c |

TI DRA7 device tree confirms both controller bases: https://git.ti.com/cgit/ti-linux-kernel/ti-linux-kernel-next/tree/arch/arm/boot/dts/dra7.dtsi?id=c4ce5d6f1a9c615b7665fd5d626fc776549db946 .

DCAN supports message-object acceptance filtering; the static presence of controller bases does not establish active mask values, bus-to-controller assignment, or physical board population. Repeated `0x7FF` words are ambiguous and cannot be identified as acceptance masks solely by their values. MIBCAN/ICAN receive polling strings and routing modules establish separate software paths but not an exhaustive ID whitelist. The discard log establishes a state-dependent routing condition, not an ID filter.

## Open questions
Read-only characterization of actual message-object configuration, controller assignment, RX dispatch and routing on an isolated bench. Do not modify vehicle protection mechanisms, safety-relevant messages or production configuration. No binary patch or hardware changes were performed.
