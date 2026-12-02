# VIP DCAN filter initialization — phase 2

Issue [#61](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/61). 2026-11-30. Input `VIP1(1).bin`, SHA-256 `e1892b727050e11ae838a655f068e1bd9f4271fd6982d339611ab62fc0071716`.

## Address mapping
The section header at file 0x34C contains relative offset 0x394, load base 0x80000000, size 0x1EFBA8. Relative offsets are based at file 0x200, so the actual section starts at 0x594. For this section only, runtime address = 0x80000000 + file_offset - 0x594. Validation: of 3904 distinct odd candidate code pointers found as aligned words in file range 0x178000–0x203000, 2982 map to Thumb PUSH encodings (16-bit B5xx or 32-bit E92D) at displacement 0x594; displacement 0x394 yields only 115. Examples 0x800011F1 -> 0x1784, 0x800011B5 -> 0x1748, 0x80001351 -> 0x18E4. Thumb bit cleared for address translation.

## DCAN confirmation
The table at file 0x1E6904 maps to 0x801E6370 and holds DCAN2 then DCAN1 base addresses. Seven aligned literal-pool occurrences refer to this table; Thumb loads followed by indexed word loads confirm actual controller selection, rather than a coincidental address value. The unaligned 0x19F5C2 byte sequence is not a valid additional pointer. The following two words are not classified as acceptance masks.

LLVM Thumb disassembly of the controller driver proves writes to IF1 mask, arbitration and message control registers, followed by message-object transfers in loops. One initialization path loads mask and arbitration values from indexed tables and sets the message control UMask and receive interrupt bits. Other initialization paths write different constant configurations; these must not be interpreted as a global ID policy. IF2 arbitration/data reads confirm a receive-side transfer path. Hardware acceptance filtering is therefore implemented in the firmware, not merely a capability of the SoC. Execution and current configuration on a specific unit remain unverified.

## References and limits
- TI DRA7 device tree: https://git.ti.com/cgit/ti-linux-kernel/ti-linux-kernel-next/tree/arch/arm/boot/dts/dra7.dtsi?id=c4ce5d6f1a9c615b7665fd5d626fc776549db946
- Linux C_CAN/DCAN register field definitions: https://linux.googlesource.com/linux/kernel/git/torvalds/linux/+/aaed66fadba2d2de8fe0daa0aa3eac827d2076b9/drivers/net/can/c_can/c_can_main.c
- Static analysis only, partial disassembly rather than full decompilation. No hardware writes or firmware modification. Physical MIBCAN/ICAN assignment, exact operational RX object configuration, and complete ID allowlist remain open. Next: read-only validation on isolated bench and correlation with non-safety-relevant receive events.
