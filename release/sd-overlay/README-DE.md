# SD-Overlay Testimage (RC6 + Dropbear)

Nur die Skripte. OEM-abgeleitete Binaries gehören nicht ins Repo. Das Image baut man so:

1. `python3 release/rc6/build_from_oem.py <OEM AndroidAuto> out/` liefert `AndroidAuto.RC6-OEM-Identity` und `AndroidAuto.RC6-Dev-Bench`.
2. Kartenwurzel: `delphi.sh`, `mods/boot.sh`, `mods/aa/<RC6-Varianten und RC7-Pipeline aus PR #40>`, die leeren Schalter `mods/ENABLE_AA`, `mods/ENABLE_SSH` und `mods/HIDE_STATUS`, dazu `ssh/` aus dem Dropbear-Paket (PR #45).

Hintergrund steht in `docs/analysis/sd-overlay-boot.md`. `mock_test.sh` ist ein Host-Mock mit Stubs für pidin, ln, slay und ksh. Er wurde mit dash für drei Szenarien ausgeführt: normal, AA läuft schon, Dev-Variante. Es gab keinen QNX- oder Gerätetest.
