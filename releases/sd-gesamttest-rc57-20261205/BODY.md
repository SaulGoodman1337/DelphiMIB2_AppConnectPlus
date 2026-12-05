Kanal: test

gesamttest vom 05.12.2026 21:25 MEZ. Grundlage ist `sd-gesamttest-rc55-20261205` (4514944e). Neu seitdem:

- **RC57-AA7B Standard** (RC56-AA7A Rückfall, RC55 entfernt): Der Control-Kanal-Wrapper wird bei jedem `GalReceiver::start` gesetzt, nicht nur in der ersten AA-Sitzung. Das war die Ursache für „unexpected message on channel 0“ und für Link/Flash über die App mit `brx=0` ab der zweiten AA-Sitzung. Keine neuen aa.cfg-Schlüssel.
- **RC56: Navi-Ansage macht Musik leiser statt Pause** (`guidduck=1` in aa.cfg): Während einer Ansage meldet das Radio dem Handy „kurz leiser“ (LOSS_TRANSIENT_CAN_DUCK) statt „Verlust“. Spotify läuft leiser weiter. `mods/log/media.log` zeigt pro Ansage `G on n=..` und `A focus=3 ... sent=4`, wenn geduckt wurde. GEM „AA Audio und Logger“.
- **HMI-Jar 7211c8fb** (statt 8d7b71a1, wird beim Start automatisch aktualisiert): aaradio v3.6 stellt nicht neu ein, wenn der Sender schon läuft. aaapp v4 kopiert die gepoolten DSI-Argumente, damit verschwinden falsche Bluetooth-Beschriftungen und die Log-Flut. aacar loggt MidFrequent höchstens alle 60 s.
- **GEM-Diagnose App-Link**: Status zeigt „AA-Hooks“, „Hook-Fehler“, „App-Link“, dazu Eintrag „Log aalink anzeigen“.
- **PAN-Patch entfernt**: GEM-Seite „AA PAN-Patch“ und die Befehle dazu sind raus, `aaapp.cfg` ohne `pan_patch`, `pan=0`.
- **Breitband-Telefonie repariert**: btaudio meldete bei jedem Start „pspatch hook haengt schon am PhoneServer“. Die Prüfung fand dabei ihren eigenen awk-Aufruf in `pidin ar`, deshalb lief der Breitband-Hook nie. Jetzt startet er mit Schalter `BT_WIDEBAND`.
- **HMI_LAT standardmäßig aus** (lieferte in drei Paketen kein Ergebnis), im GEM einschaltbar.

Unverändert aus RC55: Tastatur breit (`dpi=130`, `par=11800`), Video während der Fahrt (`vim=2`), `radio=3`, aakeys v4.1, WLAN-Direkt, WLAN ohne Zündung, nettest, therm, Rückfahrlinien Stufe 2 (`sign=-1`).

Nichts davon ist am Radio getestet. RC56/RC57 sind im Emulator geprüft. Per App: delphi.sh tauscht mods/ selbst, Logs bleiben. Per PC: mods/ ersetzen, mods/log behalten.
ZIP-SHA-256 beginnt mit 3f31e545. Quelle: `release/sd-karte-neu`, CHANGELOG im ZIP.
