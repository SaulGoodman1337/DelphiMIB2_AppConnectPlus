# PhoneStatus registration audit (#10)

Source: uploaded native exports ZIP SHA256 b51ff715eb3f41b93751e836e576bb5b81ed6f79b000c12d80bb89f140e5c82a, verified locally. Existing Ghidra export, no new decompilation.

## Receiver
Shard 3 / 6cf863df8aecd52d / decompiled.c lines 26741–26748: GalReceiver::registerService delegates to MessageRouter. Lines 26858–26876: GalReceiver::init registers embedded Controller at this+0xd20, maps channel 0. Lines 33063–33077: router reads endpoint byte +0xc, rejects 0xff and occupied slots, stores pointer at router+0x100+4*channel. Lines 33080–33100: populateServiceDiscoveryResponse at 0x8f57c iterates 255 slots, invokes non-null endpoint vtable+0x1c. Thus compiled endpoint alone does not establish advertisement.

## AndroidAuto direct registration audit
Shard 0 / 0e68680f805bab2e / decompiled.c: eight direct call sites at lines 22302 (video callback context), 23446 and 24089 (audio sink), 25400 (unresolved), 27166 (Bluetooth), 27596 (sensor), 28144 (unresolved), 29291 (audio source). These descriptions are context evidence, not full type recovery. No explicit PhoneStatusEndpoint, CallState or TelephonyState name in this pseudocode or corresponding external-functions.tsv. No positive PhoneStatus registration proof; indirect or stripped code remains possible. Prioritize unresolved call sites 25400 and 28144, resolve constructors/vtables from original ELF before drawing negative conclusion.

## Enum
Shard 3 lines 57556–57565, 0xa65ac: unsigned (value-1)<6 followed by byte lookup at DAT_000a65d8 + DAT_000a65dc + value + 0xa66b7. Outside 1..6 returns zero. Lookup contents and symbolic meanings unavailable in this pseudocode; do not treat all six as verified valid. Original ELF data/symbols needed.

## Gates
Original libautoreceiver.so and AndroidAuto ELF needed for data tables, relocations and constructor/vtable identity. HMI bytecode needed for DSI linkage. No firmware changes, no outbound action, no runtime tests. No changes to other issues.
