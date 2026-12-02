# PhoneStatus endpoint instantiation and callback ABI (#10)

30.11.2026. Static analysis of original ELF files only; nothing executed, no firmware modified, no OEM binary committed.

## Inputs
- mib2patch `firmware/EXTBIN_APPS.bin` (Git LFS) SHA256 4241058e0d69dfdfaf1b0d7569b5cd42cf8db9c57037d3d6da6e3fbf91d6346c, gzip → tar, extracted to a scratch directory.
- `lib/libautoreceiver.so` e14aa58d…c92d, `bin/AndroidAuto` 797264de…81e0, `bin/AndroidAutoServices` 9e190449…e3f8 (hashes match [ELF symbols](aa-phone-status-elf-symbols.md)).
- Native export ZIP b51ff715…c82a, shard-3/6cf863df8aecd52d (libautoreceiver), shard-0/0e68680f805bab2e (AndroidAuto).
- Tools: readelf, c++filt, `llvm-objdump -d --triple=armv7`. Addresses below are ELF VAs (export VA = ELF VA + 0x10000 for libautoreceiver).

## Result 1: PhoneStatusEndpoint is never instantiated in EXTBIN_APPS
- libautoreceiver exports vtable `_ZTV19PhoneStatusEndpoint` at 0x1171d8 (GOT slot 0x11c048, GOT base 0x11a478, PIC literal 0x1bd0), typeinfo, `addDiscoveryInfo`, `handlePhoneStatus`, `routeMessage`, `reportAction` and two destructors. There is **no constructor symbol** and no callback interface type (no `IPhoneStatusCallbacks`).
- In the full libautoreceiver disassembly the literal 0x1bd0 occurs exactly twice: in the two destructors (pools at 0x8278c, 0x8282c). No in-library code builds the object.
- No other file of the extracted EXTBIN_APPS tree contains the mangled name `19PhoneStatusEndpoint` (byte search over all members, including bin/delphibin.ifs and bin/vwjxe.ifs; both start with QNX IFS magic eb 7e ff 00 and contain readable strings, but IFS compression was not verified per file). An inline constructor in another binary would have to import the vtable symbol by name.
- Method control: `InputSource` shows the same pattern inside libautoreceiver (literal only in destructors) but AndroidAuto imports `vtable for InputSource` and is known to create it ([registration follow-up](aa-phone-status-registration-followup.md)).
- AndroidAuto imports vtables/constructors for AudioSink, AudioSource, BluetoothEndpoint, InputSource, SensorSource, VideoSink, VendorExtension(Service), Controller. It imports none for PhoneStatusEndpoint, NavigationStatusEndpoint, MediaPlaybackStatusEndpoint, MediaBrowserEndpoint, NotificationEndpoint or RadioEndpoint; none of these names appears in any other EXTBIN_APPS file either.

Conclusion: on P0876D the receiver PhoneStatus service is not created, not registered and, since `addDiscoveryInfo` is only reachable through an instance, not advertised to the phone. This replaces "registration not proven" with "no instantiation path exists in EXTBIN_APPS". Not excluded: other partitions (the [firmware inventory](aa-phone-status-firmware-inventory.md) identified no libautoreceiver or AndroidAuto ELF in EMB/STDB/STDF, and STDF starts AndroidAuto from /extbin), dlsym with computed names, runtime code loading. The same applies to the navigation and media status endpoints (relevant for #5 and #4).

## Result 2: handlePhoneStatus callback ABI (assembly-verified, 0x816ec–0x820b4)
- Returns immediately if callback pointer `this+0x18` is null (0x816fc).
- `operator new[]((n*15+1)*8)`, ARM EABI array cookie `{0x78, n}`; records start at +8.
- Record (0x78): +0x00 phone_state (Call+4), +0x04 string caller_number (presence 0x4, Call+0xc), +0x20 string caller_id (0x8, +0x10), +0x3c string caller_number_type (0x10, +0x14), +0x58 call_duration_seconds (Call+8), +0x5c string caller_thumbnail (0x20, +0x18; bytes stored in a string object). String objects are 0x1c bytes (word, 16-byte inline buffer, size +0x14, capacity +0x18, initialised to 15) — OEM Dinkumware layout, not host STL compatible.
- Aggregate on stack at sp+0x1c: `{records* (+0), count (+4), signal_strength (+8)}`. Signal is stored (0x82094) only when presence bit 2 is set; otherwise sp+0x24 is **uninitialised**. The aggregate carries no validity flag, so a consumer cannot distinguish "absent" from any value.
- Dispatch: `(*(*(this+0x18)) + 8)(cb, &aggregate)` (0x82098–0x820ac), i.e. virtual slot 2. No `delete[]` after the call: the record array is either taken over by the callee or leaked.

## Consequences for the adapter
1. Reusing the OEM endpoint would require constructing an object whose constructor does not exist in the firmware (hand-built vtable/layout) plus a callback that must free a cookie-prefixed array with OEM string ABI and must ignore the signal value. Rejected as fragile.
2. Preferred direction: own endpoint (ProtocolEndpointBase subclass) in new native code, decoding with the host decoder from [features/aa-phone-status](../../features/aa-phone-status/README.md) (which keeps `has_signal`), registered through `GalReceiver::registerService`. This changes the service list advertised to the phone and requires code inside the AndroidAuto process.
3. Gates before any implementation: QNX toolchain (#8); how new native code can be loaded without modifying protected or hash-listed files (AP protection, signatures and hash lists must stay untouched); DSI producer in AndroidAutoServices (CallState 0x84 / TelephonyState) still unlinked; HMI consumers are trace-only ([Java mapping](aa-phone-status-java-mapping.md)), so a visible result also needs an HMI consumer.

No phone data, no runtime test, no target change.
