Kanal: test

gesamttest vom 05.12.2026 23:39 MEZ. Grundlage ist `sd-gesamttest-rc57-20261205` (3f31e545). Neu seitdem:

- **RC58-AA7C Standard** (RC57-AA7B Rückfall, RC56 entfernt): Telefon-Fix. guidduck wandelt nur noch unaufgeforderte VW-Verluste (unsol=1) in CAN_DUCK um. Mit RC57 ging die Antwort auf die Fokus-Abgabe des Handys beim Anruf (unsol=0) als CAN_DUCK raus, danach gab es keinen Gesprächston. `guidduck=1` bleibt an, Navi-Ansagen machen Spotify weiter nur leiser.
- **Telefon-Diagnose btaudio v2**: Der Breitband-Hook (Debugger am PhoneServer) startet nicht mehr, Breitband läuft ab Werk. Schalter `BT_WIDEBAND` ist raus. Ein Monitor liest alle 100 ms nur lesend und schreibt jeden Auf- und Abbau der Sprachverbindung samt Codec nach `mods/log/btaudio.log`. Nach jedem Abbau wird der Trace des Telefondienstes nach `mods/log/btdts/` kopiert.
- **GEM „AA Bluetooth / WLAN“**: „Telefon Breitband: ab Werk an (Monitor, …)“ zeigt den Zustand, neu ist „Telefon-Trace sichern“.
- **aa.cfg**: `dpi=120` (vorher 130), `par=0` (aus). „Tastatur breit“ (dpi 130 + par 11800) bleibt im GEM wählbar.

Unverändert aus RC57: Link-Fix ab 2. AA-Sitzung, HMI-Jar 7211c8fb (aaradio v3.6, aaapp v4), GEM-Diagnose App-Link, ohne PAN-Patch, HMI_LAT aus, `vim=2`, `radio=3`, aakeys v4.1, WLAN-Direkt, WLAN ohne Zündung, nettest, therm, Rückfahrlinien Stufe 2.

Test: zwei Anrufe, einer in der AA-Telefon-App getippt und einer per Sprachbefehl. Danach `mods/log` komplett schicken. Nichts davon ist am Radio getestet, RC58 ist im Emulator geprüft.
ZIP-SHA-256 beginnt mit c23a9139. Quelle: `release/sd-karte-neu`, CHANGELOG im ZIP.
