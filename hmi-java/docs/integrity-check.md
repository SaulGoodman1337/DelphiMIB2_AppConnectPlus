# Why the radio went into EMERGENCY UPDATE (2026-11-28)

## Observation
First live test of v0.10: `runHMI.sh` got three extra lines (bootclasspath/p + modefile). The HMI started with the overlay
(`pidin` showed the arguments). A little later the unit rebooted into the IML emergency screen (`IML v.2.31`,
"USB device not readable").

## Cause (from disassembly of `/proc/boot/SystemManager` in `firmware/STDB.bin`)
`SMCheckSumCalculation` (source `AP_SystemManager_MIB20_STD/source/SMCheckSumCalculation.cpp`) builds a CRC32 chain over a
fixed, hard-coded file list (vector of paths in the constructor at 0x12e268 / 0x12e5c4):

```
/etc/rc
/etc/procman_core.cfg
/ffs/sbin/InstallationManager
/ffs/sbin/APUpdate
/extbin/apps/bin/AudioManager
/ifs2/SWaP
/proc/boot/SystemManager
/proc/boot/ConsoleManager
/extbin/apps/GEM/OnlineCoreServices.esd
/extbin/apps/GEM/OnlineServices.esd
/extbin/apps/hmi/HMI/runHMI.sh
```

`CalculateChecksum()` (0x12d9e0) chains `obtainCRC(file, crc)` starting at 0xffffffff. `sendReportToTheft(mode)` (0x12da74)
sends `02 01 08 29 | mode | crc | crc` over ECD to the THEFT function on the VIP. Its message handler logs
`Trigger expected reason: RESTART_SWDL_NORMAL, enter to SWDL mode`: on a mismatch the VIP requests a restart into software
download, which shows up as the IML emergency screen. The D-Link patch never triggered it because it changes no file on the list.

## Consequences
- **Never modify a file on this list**, not even for a test. The `runHMI.sh` bootclasspath route (v0.6 to v0.10) is dead.
- Recovery: put back the byte-identical original `runHMI.sh` (12222 bytes, SHA-256 of the firmware copy). The EMB `/etc/rc`
  runs `/sdc1/delphi.sh` if it exists (and then skips the update branch); see `PK_Rescue.zip`. An EMB update only flashes
  STDB/STDF while `/extbin/apps` exists, so it would not repair `runHMI.sh` by itself.
- Candidate loading path not on the list: `hmi/HMI/config/bundles.properties` (`Bundle.Name.N` / `Bundle.Activator.N`,
  `Bundle.Startup.Lateload`) with the activator class inside `$MIBJAR/TestInterface-H29.319.115.jar`, which is already on the
  boot classpath. Classes there cannot shadow JXE classes (they come later on the bootclasspath), so the mod has to work at
  runtime on OEM objects, not by replacing OEM classes.
