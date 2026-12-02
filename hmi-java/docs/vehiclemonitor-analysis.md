# VehicleMonitor — native read-only vehicle dashboard (research)

Owner request 2026-11-28: standalone app with its own tile in VW main menu, displaying useful CAN-derived vehicle information without a phone or external OBD adapter. Backup and maintenance/recovery access remain prerequisites; no persistent modifications or vehicle-side tests in this research phase.

## Verified static firmware evidence
Inputs: supplied EXTBIN_APPS.bin (SHA-256 4241058e0d69dfdfaf1b0d7569b5cd42cf8db9c57037d3d6da6e3fbf91d6346c).
Extracted member extbin/apps.tmp/jar/dsiifc.jar, 1184373 bytes, SHA-256 6a18114142295fe2bd7cf0b739f40e9ce082bbbaa272eb35e2bea02d4bf92341. Inspected with javap.
- org.dsi.ifc.carvehiclestates.DSICarVehicleStatesListener: updateDynamicVehicleInfoHighFrequent, updateDynamicVehicleInfoMidFrequent, corresponding ViewOptions callbacks, updateSemiStaticVehicleData and updateDynamicVehicleInfoSCR. HighFrequent fields include engineSpeed, absChargingAirPressure, relChargingAirPressure, currentOutputPower, currentTorque, longitudinalAcceleration, lateralAcceleration, acceleratorPosition, wheelAngle, vehicleSpeed and realVehicleSpeed. MidFrequent fields include gearboxOilTemperature, currentGear, batteryVoltage and four tirePressure fields. SCR includes range, level, status, units; applicability unverified.
- org.dsi.ifc.carkombi.DSICarKombiListener: updateBCOilTemperatureValue, updateBCCoolantTemperature, updateBCOutsideTemperature, updateBCCurrentConsumption1, updateBCCurrentRange1, updateBCTotalDistance. Note updateBCOilTemperature(boolean,int) is not numeric oil temperature; use Value callback instead.
- org.dsi.ifc.global.CarBCTemperature has state, temperatureValue and temperatureUnit. CarViewOption has state and reason. DSIListener has UNKNOWN/VALID/INVALID flags; DSIBase exposes setNotification/clearNotification. Use existing data publication or a read-only subscription only after verifying ownership, validity and view options. Do not call vehicle setters.
- org.dsi.ifc.generalvehiclestates.TankInfo contains boolean fuelWarning, fuelLevelState, fuelWarningSecondary; not verified as numeric fuel percentage.
- Native bin/Exlap and lib/libexlap.so are present; Exlap strings mention received coolant/oil temperature messages and engineSpeed/vehicleSpeed sent to ExlapServer. DSIExlap only exposes start/stop and service availability; not itself a telemetry getter. Do not start/stop service or modify feature licenses. ExLAP may be an alternate local read-only data source if already available.
- DPF soot load, regeneration status, exhaust temperatures and rail pressure not established by the inspected APIs. Do not invent signals, use active diagnostics or transmit CAN frames.

## Menu/HMI
Decompressed vwjxe.ifs.raw (48737560 bytes, SHA-256 a347ca5af80e076507401096b3ddd44f43ea7a25eae70fba9f9c2fdc99237f22) contains the following ASCII evidence (offsets in decompressed image, not original file):
- de/vw/mib/asl/internal/impl/gridmenu/MainMenuTarget at 0x1848a57; getMainMenuEntryCioIds at 0x184a22e.
- de/vw/mib/app/framework/assembly/AppDefinitionData at 0x798ac9; de/vw/mib/configuration/internal/AppDefinitionDataProviderImpl at 0x877c92; registerCioIntents at 0x7a727a.
- de/vw/mib/asl/internal/impl/homescreen/model/Tile at 0x1544290 (home screen tiles are not necessarily main menu tiles).
- de/vw/mib/asl/internal/car/sport/ASLTargetSportHmi at 0x138ef38.
- updateDynamicVehicleInfoHighFrequent at 0x696188 and updateDynamicVehicleInfoMidFrequent at 0x696208.
- Original hmi/HMI/config/bundles.properties names Views bundle 41 with generated view Activator, app framework Activator 45 and CIO Activator 47. No supported third-party app SDK or dynamic tile registration proven. Need actual class disassembly and resource/assembly/lifecycle analysis, not string inference.

## Proposed stages
1. Read-only static analysis: reconcile converted classes, trace existing sport HMI and DSI callbacks, identify signal scaling, validity, update frequency, UI restrictions and app registration.
2. Build offline dashboard mock and telemetry model with synthetic data; display unavailable/stale values as dashes, not zeros. Prioritize oil/coolant temperature, voltage, RPM, boost, power/torque, consumption/range. DPF data is a separate feasibility question.
3. After verified backup and independent recovery, verify actual available signal values in stationary vehicle via existing trusted maintenance path; no active CAN/UDS diagnostics, no coding, no FEC/SWaP bypass, no new exposed service.
4. Investigate supported volatile menu registration and display integration through OEM framework; if impossible, report blocker, don't patch OEM files under current rules. Own main-menu tile is goal, not proven.
5. Native UI must respect OEM camera/PDC/call/priority screens and distraction restrictions. No warning suppression, no substitute for instrument cluster, no vehicle control commands. No persistent installation.

External references (not proof for this unit):
https://wiki.mib-helper.com/index.php?title=SPORT_HMI_Performance_Monitor
https://github.com/automotive-stuff/vag-mqb-android-auto
https://github.com/ijord/EXLAP-mib2-atlas
