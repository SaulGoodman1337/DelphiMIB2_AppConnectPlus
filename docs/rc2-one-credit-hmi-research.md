# RC2 – AA 60 FPS / one credit and HMI timing investigation

2026-11-29. Offline only; P0 AP Protection hold remains. No device action or installation authorization.

## One-credit variant
Reopened uploaded AndroidAuto backup and original EXTBIN_APPS.bin member bin/AndroidAuto; byte-identical (482967 bytes; SHA256 797264def1eb4bc96d3b8adcb63d54c3344d50889f760a23e69b2bc574cb81e0).
Re-disassembled original ELF at VA 0x124d94: mov r1,#4; call 0x125b88 at 0x124d98; setter at 0x125b9c stores r2 into sink+0x1c. No range check in this local setter. See v0.2.2-flow-control-quality for previous protocol serialization and ACK-path evidence. No proof the phone accepts 1.
RC2 sets file byte 0x24d94 to 01 instead of 04 and retains the RC1 FPS byte 0x25008=3c instead of 02. Exact diff against OEM: two bytes, against RC1: one byte; all lengths unchanged. Reverse patch tested against RC1 and OEM byte-for-byte.
- RC1 60/4 SHA256 2bbc06adbca20ff93bc74cce41b1fcf9e396631ab55c943e06f30170d65c8f80
- RC2 60/1 SHA256 3234cb2e3371d82164824df912bad4d54c4d49d7f91fb0888d7cf92142226a9e
- Local ZIP Delphi08xx_RC2_60FPS_1Credit_Offline.zip SHA256 70eb93e04cdb4cbde7650c4c0a063c14baa38740de692909c46e13e77aad0281, 436023 bytes; ZIP CRC and all three extracted binary comparisons passed. No installer; no binaries uploaded to GitHub. Reference copies are not a verified live rollback.
- Offline builder now accepts 1, retains default 4. 1 is the smallest positive window, not a proven operational minimum. 0 is not a useful candidate. With one credit, an effective credit round trip greater than 16.67 ms can limit throughput below 60 fps. No observed performance or protocol acceptance. Do not equate window size with physical display queue.

## HMI frame rate
Reopened original TAR and scanned selected renderer members with printable string extraction and readelf -Ws.
- lib/libRenderSystem.so SHA256 0510f71c6c87f05505d980dd5b5ba9fb5fe3040621888e13beaa821ea91f07e7: eglSwapInterval string at file 0x1b56ac.
- lib/PSF/libRenderSystem.so SHA256 9cd34a03511a83bf1a6b5a744279a5ccbd248750ee5753e6b8b5b00dbca53ddb: symbols Gfx::EGL::prv::eglSwapInterval (VA 0x32d558), eglSwapBuffers (0x32d580), Gfx::EGLWindowSurface::SwapBuffers() (0x1dbcb8), RSSwapBuffersTask::Execute() (0x1dc934). These are investigation targets, not a proven HMI framerate setting or a proof which library variant runs.
- hmi/HMI/runHMI.sh SHA256 915877546533cbac2c254e13cbd3d3f0f0fc573b44f5e55317edf4a7afbe83d1: lines 332, 359–360 refer to /ifs1/delphi.jxe and /ifs1/MIBHMI.jxe. Main HMI runtime must be traced beyond the debug JAR. Scanning class bytes of MIBTestDebug-H29.319.115-STD2Nav_EU.jar for frameRate, framesPerSecond, frameInterval, renderFPS, showFPS, fpsCounter, swapInterval and vsync found no matches. Narrow search only, not proof diagnostics do not exist.
- No verified simple HMI FPS cap or AA FPS toggle found. CarPlay OEM showFPS diagnostic from prior audit counts post calls, not physical presentation. Do not modify global swap intervals or renderer scheduling without evidence; preserve camera/PDC and priority windows.

## Measurement
External high-speed capture at 120/240 fps can estimate unique visible content FPS without a change to the radio. Record separate moving AA and OEM UI sequences. At 240 fps, 60 content fps typically yields changes every 4 captured frames vs 8 for 30. Static content and rolling shutter invalidate naive counting. A native on-device per-stage counter needs matching QNX SDK/ABI and safe integration, not merely an extra byte; no new native instrumentation implemented. Compare one variable at a time, no new deployment under P0 hold.
