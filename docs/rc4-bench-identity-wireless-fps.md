# RC4 – Bench identity and wireless FPS differential

2026-11-29. Owner reports Delphi is a standalone bench unit for app development. USB RC3 feels clearly like 60 FPS; AAWireless with passthrough feels like 30 FPS. No objective frame-rate measurement, confirmed model-specific dongle cap, or verified wireless protocol trace. Owner explicitly requests developer identity while retaining distraction protection. P0 and existing safety rules remain unchanged.

## Fresh verification

Local /mnt/data/AndroidAuto OEM hash 797264def1eb4bc96d3b8adcb63d54c3344d50889f760a23e69b2bc574cb81e0; RC3 extracted from prior ZIP hash 99942554085533605d15986f304a67619178cbf635bc86d8269837b68b7cd6e0; original and RC3 both 482967 bytes. Exact differences at 0x24d94, 0x24df8, 0x25008. Model string is unique and resides in .rodata. LLVM disassembly at 0x138334–0x138410 establishes its reference in the HeadUnit model getter, including related getHUModel diagnostic. Actual serialized identity and phone-side recognition not independently verified.

AAWireless developer comment (2026-06-23): https://github.com/AndreyPavlenko/Fermata/issues/773?timeline_page=1 describes changing the head-unit name to the DHU name. https://github.com/aa-proxy/aa-proxy-rs/issues/21 corroborates the approach. Neither source establishes a Delphi-specific wireless FPS cap or guarantees phone-side safety policy after the identity change.

## Offline candidates

- RC4 bench identity: SHA256 50173987dcb4412b4b999958fa860f04d162e468bc54a6210602d26818254a61. Only 19 byte differences from RC3 in the model string, no changed executable instructions or local driving-state code. Exact reverse comparison to RC3 passed. Developer-mode recognition and preservation of phone-side distraction policy not verified.
- RC3-4Credits: SHA256 b80670b5bb241611a44b5189298bd4ba4ba2d49d66b789e277ab26b46817c9bc. Only one byte difference from RC3; OEM model, 60 FPS advertisement, 110 DPI, four credits. Separates wireless ACK-roundtrip hypothesis from identification effects. One credit can constrain throughput at a round trip above a frame interval; actual wireless timing not measured.
- Original RC3 reference unchanged, all three binaries 482967 bytes. Local ZIP Delphi08xx_RC4_Bench_Identity_Research.zip, 435917 bytes, SHA256 f178baed223e4f37412c6b1adee334657f35939bfad84435226f51e89c54bc2e. ZIP CRC, exact entry verification, length, diff checks and RC4 reversal passed in local Python. No binaries uploaded to repo. No installer, no deployment, no device tests, no modification of vehicle-state signals, local safety logic or protection mechanism. Offline bench research only. Never use developer identity candidate in a vehicle. No P0 release or assertion that phone-side safety behavior is unchanged.

## Research interpretation

The one-credit wireless path may have additional transport/ACK latency, or the phone/dongle may negotiate differently. These are distinct hypotheses. Do not equate reported smoothness to a measured 30 or 60 FPS. Compare existing logs and external high-speed video before further changes. For supported app development, official Google DHU remains available. RC3 retained as reference. Only this project repository changed.

## Owner observation: direct USB connection

The owner supplied an Android Auto settings screenshot showing “Volkswagen” and “Über USB verbunden” after the RC4 package was provided. RC4 changes only the head-unit model string; the vehicle manufacturer is not intentionally changed. The displayed connection label alone does not establish which model string was serialized, which variant is running, or whether the phone recognizes a developer unit. Cached identification and an already-running process are additional unverified explanations. Exact live hash, restart after installation and selected variant (aa vs aa4) not yet confirmed. No new patch, no change to safety policy or P0. Wireless FPS and developer-mode recognition remain unverified.

## Follow-up: manufacturer label and GrapheneOS report failure

Owner reports Android Auto's phone-side bug-report UI fails on GrapheneOS and requests a complete developer identity. Fresh local inspection of /mnt/data/AndroidAuto and the exact Delphi08xx_RC4_AA_Installer_Kandidat.zip: OEM SHA-256 797264def1eb4bc96d3b8adcb63d54c3344d50889f760a23e69b2bc574cb81e0; RC4 SHA-256 50173987dcb4412b4b999958fa860f04d162e468bc54a6210602d26818254a61. RC4 differs from the RC3 reference at exactly 19 bytes, all within the model string. The OEM binary contains separate manufacturer/brand, market, model, software-version and OEM icon labels/diagnostics in HeadUnit.cpp-related strings. The Volkswagen manufacturer string is not modified in RC4. This explains why the observed UI label is compatible with the model-only patch; it does not prove which runtime identity was received. Public documentation distinguishes vehicle and head-unit manufacturer/model fields. Full developer recognition and preservation of phone-side distraction policy remain unverified. No new identity patch or installer; preserve OEM safety rules and P0. Official DHU supports app-development display settings independently of Delphi; read-only existing diagnostics may be collected without the broken report UI.
