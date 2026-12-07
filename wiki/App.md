# Android-App AppConnect+

Paket `de.mib2mods.aafahrzeug`, Kotlin mit Jetpack Compose und Material 3, `minSdk 26`, `targetSdk 34`.
Die Version steht in `app/android/VERSION`. Die Signatur entspricht der alten App „AA-Fahrzeug“, die App installiert sich als Update darüber.
Ausführliche Beschreibung mit Begründungen und Prüfplan: [`app/android/README.md`](app/android/README.md).

### Bereiche der Oberfläche
- **Start:** Verbindungsstatus, Live-Werte, Hinweise (z. B. wenn der Tunnel läuft, aber WLAN direkt nicht).
- **Pakete:** SD-Pakete aus den Releases (`sd-*`, Kanal `stabil` oder `test`) oder ZIP-Datei, Flash mit Fortschritt in Prozent, Abbrechen, App-Update („Herunterladen und installieren“).
- **Dashboard:** Seiten mit bis zu sechs Instrumenten, Live-Vorschau im Format 800 x 480.
- **Werkzeuge:** Einstellungs-Editor der Karte (`aa.cfg`, `aacar.cfg`, `aanav.cfg`, `aakeys.cfg` …) mit Schaltern/Feldern und Kommentar als Erklärung, Textmodus, Wartung auf der Karte, Verbindung, OBD-Adapter, VZE.

### Verbindung zum Radio
- **Tunnel durch den Android-Auto-Datenstrom:** App → WebSocket zum Dongle (aa-proxy-rs, WASM-Hook `mib2link`) → Steuerkanal → AndroidAuto-Variante auf dem Radio (`link=1`). Der Weg läuft nur bei aktiver Android-Auto-Sitzung (`CarConnection` = Projection).
- **Dongle-Suche:** feste Adresse, zuletzt gefundene, Default-Gateway, DHCP-Server, `.1` des /24-Netzes, 10.0.0.1, 192.168.4.1. Sockets sind ans WLAN gebunden.
- **Reverse-Bridge:** Der Dongle verbindet sich selbst zum Handy (TCP 9998), weil Android Auto das Dongle-WLAN exklusiv hält.
- **WLAN-Direktverbindung:** Hängt das Radio im selben WLAN, spricht die App über TCP 7315 direkt mit `aaappd` (gleiches Dateiprotokoll wie der Tunnel).
- Hotspot-Alternative: Radio am Handy-Hotspot, App verbindet dann ungebunden.
- **Ohne MITM (ab der APK nach 1.0.40):** Die App findet das Radio auch ohne Tunnel: UDP-Beacon von `aaappd` (Port 7314), zuletzt bekannte Adresse, sonst Suche nach Port 7315 im Hotspot-Netz (1× pro Minute). Damit laufen Werte, Tempolimit, Logs und Flash über den Handy-Hotspot, aa-proxy bleibt im Passthrough und ungepatcht. Code `RadioFinder.java`, Befund `reverse-engineering/docs/android-auto/app-radio-ohne-mitm.md`.

### Flash und Updates
- Flash als Vordergrund-Dienst (`dataSync`) mit WakeLock und Benachrichtigung; läuft beim App-Wechsel weiter. Gemessen etwa 100 KB/s im Tunnel.
- Während des Flashs ruhen Statusfrage und Werteabruf, damit die Bandbreite dem Upload gehört.
- `delphi.sh` v2 auf dem Radio legt das neue Paket an und fällt bei einer Reboot-Schleife auf den alten Stand zurück.
- Releases-Quelle: `sd-<n>-<datum>` (SD-Paket SD-<n>, ältere `sd-<name>-rc<n>-<datum>`) und `app-v<version>` (APK). Die App fragt die GitHub-API beim Öffnen der Paketseite und auf Knopfdruck.
- **Automatische Update-Prüfung (seit 06.12.2026, ab der nächsten APK):**
  - *App:* Bei jedem Kaltstart fragt die App im Hintergrund den neuesten Tag `app-v…` ab. Ist er neuer als die installierte Version, kommt ein Dialog mit „Jetzt aktualisieren“ (APK laden, Android-Installer), „Später“ (beim nächsten Start wieder fragen) und „Diese Version überspringen“.
  - *SD-Image:* Steht der Tunnel zum Radio zum ersten Mal in einer AA-Sitzung, liest die App `VERSION.txt` der Karte (macht sie ohnehin) und vergleicht die Zeile `Release: <tag>` mit dem neuesten `sd-…`-Release. Den Kanal bestimmt der Schalter „Test“ auf der Paketseite. Bei neuerem Image: Dialog (App offen) oder Benachrichtigung (App im Hintergrund). „Jetzt übertragen“ startet den normalen Flash (Download über Mobilfunk, Upload nach `aaflash/`, Aktivierung beim nächsten Radiostart mit Rückfall).
  - Karten ohne `Release:`-Zeile (alle Bauten bis rc59) gelten als „Stand unbekannt“: Das neueste Image wird einmal angeboten. Mit „Überspringen“ ist Ruhe bis zum nächsten neueren Release.
  - Ist die Karte neuer als alles in der gefilterten Liste (z. B. Test-Image bei ausgeschaltetem Test-Kanal), wird nie ein älteres Image angeboten (Vergleich über das Datum `yyyyMMdd` am Tag-Ende).
  - Ein per App übertragenes Image wird 12 Stunden lang nicht erneut angeboten (die Karte zeigt den neuen Stand erst nach dem Radio-Neustart).
  - Offline oder bei Fehlern passiert nichts außer einer Logzeile (`Update-Prüfung …` in debug.log). Die Prüfung läuft auf einem eigenen Hintergrund-Scope, Statusfrage und Werteabruf zum Radio warten nicht darauf. GitHub-API: 10 Minuten Cache, also weit unter 60 Abrufen pro Stunde.
  - Beide Prüfungen sind auf der Paketseite unter „App-Update“ abschaltbar (Standard an). Code: `update/UpdateCheck.kt`, `update/UpdateLogic.java` (Hosttest `UpdateLogicTest`), `ui/UpdateDialog.kt`.

### Fahrzeugwerte und Datenquellen
- Radio: `values.txt` der HMI-Komponente aaapp, `aa_car`, `aa_battery` (Akku des Handys).
- Handy: GPS (Geschwindigkeit, Höhe), `PhoneSensors`.
- OBDLink MX+ (STN2255, Bluetooth SPP): Init `ATZ … ATSP6`, eigene Befehle mit CAN-ID, Anfrage, Formel, Einheit, Skala, Abstand. Nur lesend: OBD-Modus 01, UDS 0x22, `ATRV`. Kein Schreiben, keine Diagnosesitzung.
- Werte älter als 10 s gelten als veraltet.

### Tempolimit
- **HERE** (Geocoding & Search v7, Reverse-Geocoding mit Tempolimit) als primäre Quelle, wenn ein Schlüssel eingetragen ist (er bleibt nur auf dem Handy). Abruf nach 120 m oder 20 s, Ergebnis 250 m / 90 s gültig.
- **Quotenschutz:** Der Monatsverbrauch wird aus dem HERE-Account gelesen (nicht gezählt); 401/403/429 setzen HERE für 10 Minuten aus.
- **Zellen-Cache:** Befahrene Straßen kosten 30 Tage lang keine neue Transaktion.
- **Vorladen:** „Umgebung vorladen“ lädt Kacheln im Umkreis über unbegrenztes WLAN.
- **OpenStreetMap** (Overpass, `maxspeed`-Tags) als Rückfall; mehrere Server werden der Reihe nach versucht.
- Das Ergebnis geht über das Radio in die MFA (Platzhalter `{limit}`).

### VZE-Schild im Kombi
Das Verkehrszeichen im analogen Kombi lässt sich über BAP-Frames anzeigen:
- `BapSign`: Aufbau der Frames für das Verkehrszeichen (VZA), Vorlage editierbar.
- `GatewayRouting`: nachladbares Routing im Gateway J533 (10 freie Regeln) leitet die über den OBD-Stecker gesendeten BAP-Frames auf den Kombi-Bus.
- `VzeMx` und `VzeAutoService`: Ansteuerung über den OBDLink MX+, automatischer Betrieb.
- Testfahrt: echtes Schild 50/60 in der MFA mit entsprechender Kombi-Kodierung. Details im Reverse-Engineering-Repo.

### Android Auto (zwei Apps im selben APK)
- **AppConnect+** (Kategorie IOT, Vorlagen): Kacheln mit Live-Text (Werte, Tempolimit, Reifen, Paketstatus, Verbindung), Reifen-SET mit Rückfrage.
- **AC+ Dashboard** (Kategorie Navigation, eigene Zeichenfläche): 30 Bilder/s, Instrumente Ring, Zeiger, Balken, Digital mit Verlauf (letzte 60 s), gedämpfte Animation, Warnfarbe ab Grenzwert, Tippen = nächste Seite. Ruft nie `navigationStarted()`, die Zielführung bleibt bei Google Maps.

### Berechtigungen und Tests
- Berechtigungen und ihr Zweck: Abschnitt 7 in `app/android/README.md`.
- Tests: `sh app/android/hosttest/run.sh` (WebSocket, Datei-Protokoll, OSM, Reverse-Bridge) und JVM-Tests (`PureLogicTest`: Formeln, ELM-Antworten, OBD-Befehle, cfg-Editor).

---


Screenshots: siehe [Screenshots](Screenshots).
