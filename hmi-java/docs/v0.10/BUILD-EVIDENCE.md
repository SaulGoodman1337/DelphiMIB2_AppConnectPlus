# ProjectionKeys 0.10: build and firmware verification (2026-11-28)

All checks were run on the host against the owner's firmware dump. None of them ran on QNX or in the car.

## Source of truth
- `firmware/EXTBIN_APPS.bin` (LFS, SHA-256 `4241058e…346c`) -> `bin/vwjxe.ifs` (QNX IFS, LZO) -> `MIBHMI.jxe` at
  0x10000, size 0x2840e79, SHA-256 `8a5bd5fb…f152` (matches research/sd-runtime/FIRMWARE-FINDINGS.md).
- Converted with [luka-dev/jxe2jar](https://github.com/luka-dev/jxe2jar) (owner approved, host only). 19,403 classes.
  All nine OEM input classes match the SHA-256 fingerprints hard-coded in `source/WeaveActive.java`.

## Reproduction of v0.9
With the unchanged v0.9 sources, the pipeline rebuilt every class in
`artifacts/ProjectionKeys_v0.9_Active_Runtime.zip` byte for byte: 8 ProjectionKeys classes, the 9 woven OEM classes,
and the passive probe jars, RouterCore and RouterSelfTest. Repository source = archive source, except a
reordered `instanceof` list in `LegacyClassfile.java` that has no effect on the output.

## 0.10 checks (`python3 tools/build.py --jxe2jar <checkout>`)
| Check | Result |
|---|---|
| WeaveActive fingerprints and call-site counts (9 classes, 4 key call sites) | PASS |
| `tools/LinkCheck`: every class/method/field referenced by the 17 overlay classes resolves in MIBHMI + dsiifc + J9 Foundation 1.1, plus 19 reflection targets used by `OemHost` | 4084 refs, 0 failures |
| `tools/VerifyOverlay`: ASM data-flow verification of all 311 methods (J9 runs the HMI with `-noverify`) | 0 failures |
| `ActiveSelfTest` (state machine, all six keys, VOICE -> OEM long) | 110 assertions |
| `PkRouterSelfTest` (unchanged dry-run core) | 207 assertions |
| `tools/it/OemKeyPathIT` with the real woven `KeyLockServiceImpl` and real `SystemKeyUtil`, run unconfigured and configured | 19 checks each |
| Two builds give identical SHA-256 for every file | PASS |

`OemKeyPathIT` proves the following against the real OEM code:
- Without an armed SD `mode.txt`, all six keys plus an unrelated key reach the OEM unchanged, both short and long presses.
- OEM key lock: a locked key never reaches the hook.
- The VOICE gesture is re-submitted through the OEM sink as press, long and long-release.
- OEM listener mapping: DSI 50 on keyboard 13 and keyboard 4 -> ASL key 15 (the PTT listener of the OEM AA `KeyHandler` and the
  CarPlay `speech.KeyHandler`). DSI 53 -> 32. Front 3/4/1 -> 2/3/1.

## OEM behaviour the 0.10 logic relies on (javap of converted classes)
- `androidauto.target.KeyHandler` (listener 15): `onLongPressed` -> `SpeechHandler.checkAndStartGALSpeech` ->
  dialog-activation arbitration -> `postButtonEvent(BUTTON_SEARCH 84)`. A short press only forwards SEARCH while GAL speech
  is already active.
- `carplay.speech.KeyHandler` (listener 15): `onPressed` prewarms Siri, `onLongPressed` -> `SpeechApplicant.readActivationState`.
- So "short VOICE = OEM long press" uses the OEM's own assistant start with its arbitration. No new DSI calls or microphone grants.

## Not verified
- Behaviour inside the running HMI on the car: thread ownership gates, call-state gates, and real DSI answers.
- Whether `-Xbootclasspath/p` from `runHMI.sh` takes precedence on the device for the *live* HMI. v0.6.1 proved it only in a separate J9.
- `/etc/rc` starts procman (and with it the HMI) before `sleep 12; waitfor /sdc1 10`. The overlay JAR must therefore live on
  internal storage when added to `runHMI.sh`; a JAR on the SD card is normally not mounted yet at HMI start.
  `mode.txt` stays on SD because it is read lazily on every key press.

## Package
`ProjectionKeys_v0.10.zip` (not in LFS: LFS upload was blocked from the build environment; delivered to the owner directly), SHA-256 `1625ee2a3060f240fd9f0aa91d6561cf7ec2f782aa9b18cd158d51252acc1632`. It contains the SD folder `projectionkeys/` with its `SHA256SUMS.txt`, plus ANLEITUNG.txt.
