# Firmware, ODX, Flashdateien

Große und proprietäre Dateien liegen **nicht im Git**, sondern als Assets an Releases mit Tag-Präfix `fw-`
(die App ignoriert diese Releases). Prüfen nach dem Download: `sha256sum -c` gegen die Werte unten.

| Datei | Größe | SHA-256 | Release | Inhalt |
|---|---|---|---|---|
| FL_5F0920790A_1710___S.odx | 411.570.498 B | `c51f91c1268d8b78cefcc0b0be2c42161aacb5f873dd0115e76aa6d4046688e8` | fw-golf7-vze-20261202 | Flash-Container Frontkamera (VZE/Lane Assist) 5F0920790A SW 1710 |
| FL_5Q0980653G__0060.odx | 33.992.500 B | `dd7cdc674f218ef51044ab464f7cc54cb8bc4b9b97c2d6edf5ec2193beb4916f` | fw-golf7-vze-20261202 | Flash-Container 5Q0980653G SW 0060 |
| Golf7_GTD_VZE_Gateway_Hauptarchiv.zip | 137.219.324 B | `62930f804edf84f3daadaa0c70041091f2f4346de86a1a1532861be0b148611b` | fw-golf7-vze-20261202 | Gateway 5Q0907530 AD_2227 und AF_1224 (ODX + extrahierte FD-Blöcke + Disassembly-Hilfen) |
| Golf7_GTD_VZE_Seat_Firmware.zip | 232.746.723 B | `53fe4f2e649e96b94208f986c9411e1ac68ff19de1b8acb003fd147900086757` | fw-golf7-vze-20261202 | Original-ODX 5F0920790A (gleicher Inhalt wie oben, gezippt) |
| MIBHMI.jar | 95.962.928 B | `fd630fee377c19accce1fb876b920690c29fab3b9cf15e4b2b0b2adc84cddf10` | fw-mib2-hmi-jars | per jxe2jar konvertierte VW-HMI (H29.319.115), Basis der hmi-ext-Builds |
| delphi.jar | 412 B | `7dc395f0437125fbcbb07e66d1a9aef887fb861b711224480c0bb13e9416ad55` | fw-mib2-hmi-jars | siehe [hmi-jars/LIESMICH.txt](hmi-jars/LIESMICH.txt) |
| qnx650-linux-arm-subset.tgz | 59.878.243 B | `f592d12dde9ccc9e0fbc847d46b5cdab26c1cb65382170de63f60c052581f7c5` | fw-qnx650-toolchain | QNX 6.5 ARM-Toolchain (gcc 4.4.2), Build-Anleitung in [docs/analysis/qnx-sdk.md](../docs/analysis/qnx-sdk.md) |

## Radio-Firmware MST2_EU_VW_P0879D

Die vollständigen OEM-Images (EXTBIN_APPS.bin, IFS, VIP usw.) liegen auf Daniels PC unter
`Documents\Delphi MIB2 Software Upgrade` und waren im alten mib2patch nur als Git-LFS-Zeiger eingetragen
(Bytes nie hochgeladen). Referenz-Hashes stehen in [docs/README-alt-60fpsmod.md](../docs/README-alt-60fpsmod.md)
(EXTBIN_APPS.bin `4241058e…`, AndroidAuto OEM `797264de…`). Wenn sie als Asset gebraucht werden, kommen sie als
`fw-mst2-p0879d` dazu.

Gerätedumps (fs0.bin, Full-Backups, Persistenz-Datenbanken) werden nie hochgeladen.

## Weitere Flashdateien

Quelle für MQB-Flashdateien: mibvault.com (VAG_FlashFiles/MQB). Tools: bri3d/VW_Flash, kolyandex/VAG-FRF-Extractor.
Welche Dateien für die Tempolimit-in-MFA-Arbeit gebraucht werden, steht im zugehörigen Thread bzw. in docs/analysis/mfa-vze-schild-wege-stufenplan.md.
