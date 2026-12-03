# aaappd v3 (Radio-Seite der WLAN-Direktverbindung)

Kleiner Dienst für das Radio (QNX 6.5, armle-v7). Läuft auf dem WLAN-Netzwerkstack
(`SOCK=/dev/d_ugzzf`) und liest bzw. schreibt nur Dateien auf der SD-Karte und in
`/ramdisk/sdmods`. Keine AP-geschützte Datei wird geändert, überlagert oder angelegt.

- `aaappd.c`: Quelltext (v2-HTTP-Teil auf Port 7313 unverändert, v3: Port 7315 und `wlan.txt`,
  Protokoll im Kopfkommentar).
- `build.sh`: Bau mit dem QNX-6.5-Toolchain (`ntoarmv7-gcc` 4.4.2, immer `-marm`).
- `sd/mods/bin/wlan/`: Kartenteil für das SD-Image (`aaappd` gebaut, `wlan.sh` Start, Firewall,
  Log `mods/log/wlan.log`). Start aus `boot.sh`, wenn `mods/config/schalter/WLAN_DIREKT` existiert:
  `sh $SD/mods/bin/wlan/wlan.sh --boot &`.
- `test/rf_test.py`: Host-Test aller Operationen (baut aaappd für Linux, falsches /ramdisk über
  `AAAPPD_RAM`).

Gebaut am 03.12.2026: `aaappd` sha256 siehe `sd/mods/bin/wlan/SHA256SUMS`.
Beschreibung, Begründung und App-Seite: `app/android/README.md`, Abschnitt 9.
