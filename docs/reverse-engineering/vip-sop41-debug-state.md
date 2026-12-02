# VIP SOP4.1: debug input and unit state

Issue: #60

## Sample

- VIP1.bin, 2621440 bytes
- SHA-256: `e1892b727050e11ae838a655f068e1bd9f4271fd6982d339611ab62fc0071716`
- Header: `VIP_20191212_SOP4.1`, `STD2Nav_EU_VW`, SW `1251`, build 2019-12-12.
- ARM Thumb-2 instructions confirmed using LLVM 19 disassembler. All offsets are raw file offsets, not QNX physical addresses.

## Observations

| File offset | Observation |
|---|---|
| 0x122480 | dbg_unlock shell command |
| 0x12248C | Unlock debug input |
| 0x1224A0 | dbg_lock |
| 0x45A3C | TRANSITION FROM DEVELOPMENT UNIT TO PRODUCTION UNIT |
| 0x46748 | `%s DEVELOPMENT UNIT DETECTED on early stage` (0x46747 is preceding byte 0x46; NUL at 0x46773) |
| 0x46E23 | PS checksums are non-initial - Production Unit detected |
| 0x46EDB | Initial checksums received - DEVELOPMENT UNIT DETECTED |
| 0xA1F50 | Dev unit - ignore PS contents and enable debug input |
| 0xE6054 | Debug input NOT unlocked! |
| 0xE6070 | Debug input unlocked! |
| 0xE6CF4 | Attempt limiting log region |

## Analysis

The shell registration and input parser were inspected with LLVM Thumb disassembly. Checksum-related code compares pairs of 32-bit values; log strings identify SWDL and Apps. The firmware distinguishes debug-input authorization from unit classification. Development classification appears to enable debug input automatically. No reverse transition from production to development through dbg_unlock has been established. SC data logs mention AES jobs and redundant AP/HKP blocks, but the live storage map and credential provisioning are not verified.

## Limits and validation

This is static analysis, not a fully recovered source tree. No credentials were recovered, no persistent memory was modified, and no unlock or conversion was tested. Verify unit classification and debug-input status independently on authorized bench hardware using read-only logs. Do not equate file offsets to physical addresses or infer a supported conversion procedure from debug access alone.

## Follow-up: production unit with authorized debug access

Raw printable-string scan of the same SHA-256 verified sample identifies retained function names for separate debug input status management and manufacturing UART-state reporting. These are names, not recovered function bodies.

| File offset | String / name |
|---|---|
| 0x1DE451 | theft_Set_Debug_Input_Status |
| 0x1EED39 | theft_Process_Debug_Unlock_Request |
| 0x1EE782 | theft_Process_Mfg_Debug_Unlock_Request |
| 0x1EE923 | theft_Process_Mfg_Get_Uarts_Ps_State |
| 0x1EE88F | Send_Mfg_Get_Uarts_Ps_State_Response |
| 0xE68E8 | Uarts PS state: pending |
| 0xE6904 | Uarts PS state: unlocked |
| 0xE6920 | Uarts PS state: locked |
| 0xE61EB | Debug input enabled: %d (preceding printable byte included) |
| 0xA1FBB | Notify other processors to enable debug input (preceding printable byte included) |

The named status and notification paths indicate a separate runtime/persistent debug status interface. Persistence after reboot and the exact protocol are not verified. A scan of EMB, STDB, STDF and the 480327680-byte gzip-decompressed EXTBIN_APPS stream found no literal matches for dbg_unlock, Debug input enabled, THEFT_EV_MD_GET_LOCK_ALL_UARTS_STATE, COM_PROXY_THEFT_UNLOCK_DEBUG_INPUT_REPORT, Uarts PS state or theft_Process_Mfg_Get_Uarts_Ps_State. This does not exclude compressed nested files or symbol-stripped implementations.

Recommended validation on authorized bench hardware: collect boot unit classification, UART PS state, debug input enabled status and authorized service unlock outcome; compare after an orderly restart. Preserve production classification and integrity/theft protection. No firmware modifications, credentials, or live tests in this follow-up. No supported production-to-development conversion has been demonstrated.

## Phase 3: status reporting and initialization diagnostics (2026-11-30)

Reopened the uploaded VIP1.bin and verified its SHA-256 against the sample above. Method: `sha256sum VIP1.bin` and `strings -a -t x VIP1.bin` with status-related filters. This pass is string-level evidence, not recovered handlers or protocol payloads.

| Raw string offset | Evidence |
|---|---|
| 0xA1F88 | Notify other processors to disable debug input |
| 0xA1FF0 | Sending debug input broadcast %d/%d |
| 0xA2018 | Setting debug input broadcast time to %d |
| 0xE68B3 | Unsupported input state: %d. Reporting pending. |
| 0xE6967 | Unknown input state: %d. Reporting pending. |
| 0xE6998 | SC Data not ready: %d. Reporting pending |
| 0x10F71C | Request to get uarts state stored in PS |
| 0x16380C | THEFT_EV_MD_GET_LOCK_ALL_UARTS_STATE |
| 0x1638A4 | THEFT_EV_MD_RD_UARTS_PS_STATE |
| 0x168DFc | COM_PROXY_THEFT_UNLOCK_DEBUG_INPUT_REPORT |
| 0x168E27 | COM_PROXY_THEFT_LOCK_DEBUG_INPUT_REPORT |

Some offsets include a preceding printable byte. Pending is explicitly logged for unavailable security data and unknown/unsupported input states; it is not evidence of successful authorization. Separate broadcast logs suggest asynchronous propagation across processors; the timing and acknowledgment semantics remain unverified. Retained source names include theft_sc_fsm.c, theft_sc_data.c, theft_ps.c, theft_services.c, theft_diagservices.c, theft_task.c, com_proxy_theft.c, com_mgr_encode_hisip_theft.c and com_mgr_decode_hisip_theft.c.

Bench validation: record production/development classification, SC readiness messages, stored UART state and debug-enabled log separately before and after an authorized service action and restart. Do not treat pending as unlocked or a report as proof of a class change. No live hardware, credential recovery, memory writes, protocol injection or firmware modification was performed. An approved service procedure and a bench boot log remain missing.

## Phase 4: CAN status and AP interface (2026-11-30)

Recomputed VIP1.bin SHA-256: e1892b727050e11ae838a655f068e1bd9f4271fd6982d339611ab62fc0071716. Method: `strings -a -t x` on VIP1.bin, EMB.bin, STDB.bin and STDF.bin. The following are raw string offsets, not runtime addresses or verified function entry points. Some include a preceding printable byte.

| VIP offset | Evidence |
|---|---|
| 0x3C8F0 | can_ctrl.c |
| 0x3CE08 | trcv_state MIB:%d ICAN:%d |
| 0x3DC04 | MIBCAN single_wire_err=%d |
| 0x3DCE3 | ICAN single_wire_err=%d |
| 0x88B30 | can_most_rtr.c |
| 0xE9257 | com_proxy_can_most_rtr.c |
| 0xE96D4 | CAN_MOST Handshake complete |
| 0xE9754 | HiSIP version mismatch diagnostic between VIP and AP |
| 0xEEA04 | shell_comp_cmd_can.c |
| 0xEEBD8 | trcv_state |
| 0xEEBE4 | To print CAN transceiver state |
| 0xF68A0 | can_diag.c |
| 0x108217 | can_appl.c |
| 0x11C060 | can_trcv.c |
| 0x122B80 | can_tp.c |
| 0x1310D4 | can_most_rtr_callouts.c |

`trcv_state` is a candidate read-only VIP shell status command, with the printed format `trcv_state MIB:%d ICAN:%d`. Enum meanings and execution have not been verified. Other shell descriptions include active CAN test/diagnostic operations, but no general-purpose raw CAN API has been established.

STDB.bin evidence: 0x677934 `HiSIP-Version-ReportMessage from %s detected: SAL-EventID = %d`; 0x67C5F0 `Vehicle Group: Unexpected HiSIP-Event with FID = %x received`; 0x67CDAC `VehicleGroup-Message detected`; 0x6B78F0 `HiSIP_VIP_to_AP_Queue`; 0x6B7AE4 `HiSIP_AP_to_VIP_Queue`. Queue names do not prove that these can be opened as public QNX device nodes, nor do they establish a raw CAN transport. No SocketCAN device found in the limited literal scan of EMB/STDB/STDF. Prefer existing typed HiSIP vehicle events or passive external CAN capture for a read-only monitoring feature. On isolated bench hardware, compare physical bus activity and transceiver status without transmitting; preserve vehicle safety and theft/integrity controls. Authorized debug credentials/procedure, actual queue ABI, transceiver enum mappings, and live logs are still missing. No firmware patch, active CAN injection or hardware tests performed.
