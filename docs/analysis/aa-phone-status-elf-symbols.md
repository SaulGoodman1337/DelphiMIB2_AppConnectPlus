# PhoneStatus original ELF evidence

Input EXTBIN_APPS.bin SHA256 4241058e0d69dfdfaf1b0d7569b5cd42cf8db9c57037d3d6da6e3fbf91d6346c. gzip -> GNU TAR. Extracted only named members under extbin/apps.tmp. ARM ELF32 little endian EABI5.

- lib/libautoreceiver.so and .so.1 identical SHA256 e14aa58d7867955d968d291fd43b941223fb5072ca7184d8885ef40f2323c92d; not stripped.
- bin/AndroidAuto SHA256 797264def1eb4bc96d3b8adcb63d54c3344d50889f760a23e69b2bc574cb81e0; stripped.
- bin/AndroidAutoServices SHA256 9e190449336276486538471fd3abf0dbaab3a5776fc26e9ed71a9024d482e3f8; stripped.

Method: readelf -Ws | c++filt; for each 4-byte OBJECT symbol read little-endian uint32 at section file offset + st_value - sh_addr (ELF32 section headers). Deduplicate symbols. No guessed field names.

| ELF VA | Symbol | Value |
|---|---|---:|
| ffa14 | Service::kPhoneStatusServiceFieldNumber | 10 |
| 1000a0 | PhoneStatus::IN_CALL | 1 |
| 1000a4 | PhoneStatus::ON_HOLD | 2 |
| 1000a8 | PhoneStatus::INACTIVE | 3 |
| 1000ac | PhoneStatus::INCOMING | 4 |
| 1000b0 | PhoneStatus::CONFERENCED | 5 |
| 1000b4 | PhoneStatus::MUTED | 6 |
| 1000b8 | PhoneStatus::State_MIN | 1 |
| 1000bc | PhoneStatus::State_MAX | 6 |
| 1000c0 | PhoneStatus::State_ARRAYSIZE | 7 |
| 1000c4 | PhoneStatus_Call::kPhoneStateFieldNumber | 1 |
| 1000c8 | PhoneStatus_Call::kCallDurationSecondsFieldNumber | 2 |
| 1000cc | PhoneStatus_Call::kCallerNumberFieldNumber | 3 |
| 1000d0 | PhoneStatus_Call::kCallerIdFieldNumber | 4 |
| 1000d4 | PhoneStatus_Call::kCallerNumberTypeFieldNumber | 5 |
| 1000d8 | PhoneStatus_Call::kCallerThumbnailFieldNumber | 6 |
| 1000dc | PhoneStatus::kCallsFieldNumber | 1 |
| 1000e0 | PhoneStatus::kSignalStrengthFieldNumber | 2 |
| 1000e4 | PhoneStatusInput::kInputFieldNumber | 1 |
| 1000e8 | PhoneStatusInput::kCallerNumberFieldNumber | 2 |
| 1000ec | PhoneStatusInput::kCallerIdFieldNumber | 3 |

ELF VA vs prior Ghidra export: handlePhoneStatus 0x816ec vs 0x916ec, routeMessage 0x820b8 vs 0x920b8, reportAction 0x82190 vs 0x92190; offset +0x10000 for these matched symbols. Do not mix address spaces. AndroidAuto imports GalReceiver::registerService, no matching PhoneStatus/CallState/TelephonyState symbols in filtered readelf output. AndroidAutoServices exposes dsi::Funktor1 vtables for vector<androidauto2::CallState> at 0x1490d0 and androidauto2::TelephonyState at 0x149010, both referencing DSIAndroidAuto2Impl member callbacks with int argument. This is native DSI type evidence, not proof of data flow. Signal scale, registration, callback layout, DSI producers, runtime support still open. No outbound actions or private data logging. No firmware patch or runtime test; no fresh Ghidra decompilation. No OEM binaries committed.
