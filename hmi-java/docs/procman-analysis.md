# Delphi HMI startup research

Static verification against the supplied STDF.bin and EXTBIN_APPS.bin, 2026-11-27.

## STDF

- Offset 0x1098a: normal boot invokes procman using /etc/procman_core.cfg.
- Offset 0x10957: manufacturing boot uses /etc/procman_mfg.cfg.
- Offset 0x1620b: HMI entry names the runHMI.sh executable, service hmi, priority argument -p21, and -c0.
- RearViewCam, DisplayManagement and other vehicle services are separately listed. Do not restart the entire supervisor for HMI testing.

## EXTBIN_APPS

Original runHMI.sh (lines 332–363): builds the bootclasspath, appends the VM options, and launches MIBMain in the background through the OEM J9VM command. The variables VMOPTIONS and PARAMETERS are extended, not unconditionally reset at these lines.

The optional debug port and overlay arguments are startup options. This is not a hot-load capability, and environment variables exported by a Telnet shell do not automatically reach an already-running supervisor.

## Outstanding

No verified procman service restart API or supported temporary launch override yet. A parallel MIBMain process or whole-supervisor restart is not an acceptable workaround. Preserve OEM camera, parking, telephone and display priority handling. First live test must be on a stationary vehicle or bench, with mode OFF and verified restoration path.
