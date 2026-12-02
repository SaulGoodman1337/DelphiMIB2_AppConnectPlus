# ProjectionKeys V1.0 persistent beta

Owner decision 2026-11-27: abandon temporary live-HMI restart work. Use a persistent launcher with normal manual reboot and independent recovery.

## Research
- https://github.com/Matze89x/mst2d-carplay-aid : dual verified backups, install/uninstall scripts, four modified OEM files. Two real vehicle tests experienced crashes; original files restored byte for byte. See docs/FAHRZEUGTESTS.md upstream.
- https://github.com/tehfalcon-vw/mst2-nar-carplay-maps : exact version/size/hash guards, internal backup and rollback, manual reboot, root shell recovery. Experimental.
- ProjectionKeys does not reuse their binaries. Only the original H29.319.115 runHMI.sh is changed, by inserting a block after the bootclasspath assignment. No changes to procman, IFS, bootloader, watchdog, Telnet or OEM vehicle service configuration.

## Package
ProjectionKeys_v1.0_Persistent_Beta.zip
SHA-256: 93da0f721c8129b606d1803ef4cd909fb94963efd8adf25b42e634653a373412
Generated locally; ZIP CRC verified. Binary ZIP not yet uploaded to Git LFS.
Original runHMI.sh SHA-256: 915877546533cbac2c254e13cbd3d3f0f0fc573b44f5e55317edf4a7afbe83d1
Active JAR SHA-256: 02ffc28307464dce72c82ab6cf2bfde1daead732cbd32813d62c440389918061

## Behavior
Installer: exact OEM compare, optional SHA-256 where utility exists, verified SD/internal backups, same-directory staged replacement. No reboot/remount/process kill. Refuses unknown existing patches or missing utilities. Default boot.txt DISABLED, mode.txt OFF. TEST marker is consumed before JVM start; ENABLE opts in persistently. No SD or invalid/missing marker = original JVM args. SWDL branch not modified. Do not remove SD while overlay JVM runs. Uninstaller verifies and restores original; retains both backups. Recovery requires working root shell; Telnet survivability is not proven. Independent recovery recommended.

## Test evidence
60 Linux bash/dash mock cases across both SD paths: normal install/uninstall, exact file preservation, repeat install refusal, unknown OEM, corrupt backup/JAR, simulated staging and rename failures, SD backup failure, restore from SD, marker consumption, missing/disabled/invalid marker, SWDL fallback.
92 isolated router assertions from V1 build passed on host. No new QNX or in-vehicle validation. Active routing still limited to PHONE/NAV/MEDIA while projection already visible; voice/wheel/context transitions outstanding.
No debug listener enabled.

## First test
Stationary vehicle, stable power. Run ksh /sdc1/projectionkeys/install.sh; only proceed on PK_INSTALL_PASS. Set boot.txt to TEST with mode OFF, sync, manually reboot. Verify OEM behavior and Telnet. Only after actual live hook evidence and basic safety checks arm active routing. If needed, power down fully and remove SD before reboot or run ksh /sdc1/projectionkeys/uninstall.sh. Never assume a bootloop is recoverable solely from Telnet.
