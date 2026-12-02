# Native DSI phone functors (#10)

Original AndroidAutoServices SHA256 9e190449336276486538471fd3abf0dbaab3a5776fc26e9ed71a9024d482e3f8. readelf -Ws, -rW, -x .data.rel.ro. Existing export shard-1/0d97394d41c30254/decompiled.c inspected at matching VAs.

TelephonyState vtable 0x149010, R_ARM_GLOB_DAT 0x149ac4; CallState vector vtable 0x1490d0, relocation 0x149a9c. Both typed member callbacks take const reference and int. Vtable words from section dump (not VA minus arbitrary image base): TelephonyState [0,0,0x124360,0x1243c4,0x124ac0,0x11420c,0x1142c0,0x124ce0]; CallState [0,0,0x124870,0x1248e4,0x125f78,0x11420c,0x1142c0,0x126198]. Section .data.rel.ro VA 0x148fd8, file offset 0x47fd8.

TelephonyState update 0x124ac0 (lines 20834ff): checks argument count ==1 (otherwise abort), compares cached value via 0x114690, copies two 32-bit words to functor+0xc/+0x10, sets state at +4 to 1, dispatches vtable+0x14 when byte +9 nonzero. 0x124ce0 invokes member callback with cached value at +0xc and state at +4, ARM member-pointer dispatch using +0x18/+0x1c and object +0x14.

CallState vector update 0x125f78 (21387ff): same count check, compare via 0x1282a0, copy via 0x1282d4 into +0xc, state +4=1, dispatch when byte +9 nonzero. 0x126198 is corresponding dispatch function. Cache comparison bypassed if byte +8 nonzero or state ==2. These are DSI functor internals, not Receiver callback ABI. Two TelephonyState words not semantically identified; state integer observed as 1 on update, full validity enum unknown. No producer linkage or signal scale proven. No new decompilation, target modification or tests; existing pseudocode and original ELF inspected. Other issues unchanged.
