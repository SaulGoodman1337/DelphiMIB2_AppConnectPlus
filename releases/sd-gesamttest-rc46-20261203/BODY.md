Kanal: test

gesamttest vom 03.12.2026 00:05 MEZ mit **neuer Kartenstruktur**: `mods/config/` (alle Einstellungen, Schalter in `mods/config/schalter/`), `mods/bin/` (alle Programme), `mods/log/` (Logs). Pfadtabelle: `docs/sd-karte-struktur.md`.

- RC46-AA6Q Standard (wie RC45, liest aa.cfg/radio.txt aus mods/config), RC45-AA6P als Rückfall, RC44 entfernt.
- HMI-Jar 764a2f14: liest mods/config und config/schalter, BT-PAN-Teil aus aaapp entfernt.
- AA-Starter v9, CarPlay-Starter v2 (erkennen alte und neue Struktur).
- Entfernt: mods/aaapp (aaappd, BT-PAN/WLAN-Brücke). Die HMI-Komponente aaapp für die App bleibt.

Per App: delphi.sh tauscht mods/ selbst, Logs bleiben. Per PC: mods/ komplett ersetzen, /ssh in der Kartenwurzel löschen, mods/log behalten.
ZIP-SHA-256 beginnt mit bb18a554. Quelle: `release/sd-karte-neu`, `release/rc46-aa6q`, `features/aa-hmi-ext`.
