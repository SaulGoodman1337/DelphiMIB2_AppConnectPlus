# VIP DCAN receive dispatcher — phase 4

Issue [#61](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/61). 2026-11-30. Source `VIP1(1).bin`, SHA-256 `e1892b727050e11ae838a655f068e1bd9f4271fd6982d339611ab62fc0071716`, reverified. Initialized section extracted in phase 3 was compared byte for byte to original file slice [0x594, 0x594+0x1efba8). LLVM Thumb disassembly and little-endian reads from original binary were used. No runtime execution, firmware modification or CAN transmission.

## Receive flow
Shared controller interrupt handler reads the interrupt register and dispatches by object range. Two receive paths transfer message objects through IF2 and read arbitration halfwords, DLC/control and eight payload bytes. Both use a 20-byte-stride per-controller staging buffer and a 16-byte-stride receive descriptor, then controller-specific indirect preprocessing callbacks. One path normalizes the received arbitration information and searches a bounded logical-message table, with additional masked comparisons; the other derives a logical index from the regular object number. Both converge at a shared validation and data-delivery stage. It compares received DLC against a per-message minimum, optionally calls a message-specific validator and rejects zero return values, optionally copies the configured byte count into a destination buffer, and then marks a notification bit and invokes an optional notification callback. This is a partial static reconstruction, not recovered original C or a claim that all callbacks enforce security.

## Logical table counts
The two halfword arbitration arrays are separated by 838 bytes = 419 * 2. Controller-indexed software lookup range boundaries read from original binary are (0,312,419) and (253,360,419), with end-exclusive bounds. This yields 253 and 48 additional software-lookup entries respectively; the remaining two 59-entry ranges account for the regular hardware objects described in phase 3. The 419 logical records are not necessarily unique CAN IDs, and this is not proof of an exhaustive runtime allowlist. Controller table order is DCAN2 then DCAN1; physical MIBCAN/ICAN wiring still unknown.

| Controller | Regular entries | Additional software lookup entries | Total |
|---|---:|---:|---:|
| DCAN2 | 59 | 253 | 312 |
| DCAN1 | 59 | 48 | 107 |
| Total | 118 | 301 | 419 |

Minimum DLC table: 1=137, 2=12, 3=35, 4=22, 5=12, 6=15, 7=13, 8=173. Three corresponding 419-slot 32-bit tables contain 248 nonzero validator slots, 211 nonzero destination-buffer slots, and 14 nonzero notification callback slots. Counts are occupied slots, not distinct functions. DLC is checked as a minimum, not equality. The staging buffer stride is not a complete recovered C structure.

## Register semantics and limitations
IF2 register naming agrees with TI DCAN message interface register map: https://www.manualshelf.com/manual/texas-instruments/launchxl2-570lc43/datasheet-english/page-1605.html ; reference driver https://android.googlesource.com/kernel/lk/+/6119b03f801bcdfc52c9375d1e7637d5e7298528/platform/am335x/ti/drivers/dcan.c . This analysis documents the existing receive architecture only. Application signal semantics, callback purposes, physical bus assignment, variant selection, and live behavior remain open. No bypass or changes to OEM protections. Recommended next step: read-only identification of infotainment-specific consumer modules and comparison to passive bench logs.
