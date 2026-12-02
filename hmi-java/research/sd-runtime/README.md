# MIB SD Runtime 0.1 — development foundation, not a native HMI app

Target H29.319.115. No OEM files changed. No install or uninstaller. Backup and independently verified recovery first. The package does not start a second HMI, register a menu tile, open a network service, access the CAN bus or start a daemon. The module runs as a separate, finite J9 program. It is not a security sandbox: only reviewed local JARs are to be used. The existing firmware checks /tmp/developer at boot; this package never creates it.

- delphi.sh: optional boot-time marker only. No JVM launch from the boot script. Without sdruntime/AUTORUN_TEST.txt it does nothing.
- sdruntime/run.sh: one-shot manual demo after backup; requires RUN_ONCE.txt containing DEMO_AFTER_BACKUP and no CONSUMED.txt. Consumes the marker on SD before starting the JVM; never retries automatically. No arm marker shipped. For the first real device test do not place delphi.sh on SD until the prior autorun marker test is verified. Don't remove SD while J9 is running.
- Runtime.jar and VehicleMonitor.jar: separate reviewed modules, classfile 46. The demo prints explicitly synthetic values and exits. No real data or on-screen app. Actual J9 compatibility pending; no claim of target validation.
- source/DsiSnapshot.java: passive copy adapter for five real OEM struct fields; not connected or included in runtime JARs. Raw units and per-signal availability semantics not established. Options must be independently fresh in any eventual host integration. No DSI subscription or CAN commands.
- build.py: PC build (JDK 17+, ASM 9.7). Optional --dsi points to original dsiifc.jar for offline adapter test. No proprietary code distributed.
- tests/test_runner.py: Linux mock only.

Build: python build.py /path/to/asm-9.7.jar --dsi /path/to/dsiifc.jar
Test after build on Linux: python tests/test_runner.py

Tested locally: 20 shell mock scenarios, 10 telemetry assertions, 8 DSI struct assertions; all passed. Four runtime classes converted to classfile 46. ZIP built locally, not uploaded to LFS. No QNX test. See FIRMWARE-FINDINGS.md for blockers.
