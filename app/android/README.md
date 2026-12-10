# AppConnect+ (Android-App, früher „AA-Fahrzeug“)

Handy-App und zwei Android-Auto-Apps für das Delphi MIB2 (MST2_EU_VW_P0879D). Erst Kurzüberblick (Bauen, Aufbau), danach die ausführliche Beschreibung mit Begründungen und Prüfplan. Befunde, Backlog und Forschung liegen im privaten Begleit-Repo (`privat/docs/`).

## Bauen

Nur auf GitHub Actions (die Cloud-Sitzungen erreichen das Android SDK nicht):
`.github/workflows/app-apk.yml` baut bei jedem Push auf `app/android/**`, lässt die
JVM-Tests laufen und legt APK, Log und Status auf den Branch `ci/app-build`.
Auf `main` hängt der Workflow die APK an das Release `app-v<VERSION>`
(Datei `VERSION`), von anderen Branches an das Vorab-Release `app-dev` (Prüfbau).
Neue `app-v…`-Releases sind Kanal **dev** (Vorabversion, Zeile `Kanal: dev`); stabil werden sie
nur über den Workflow `release-kanal` (siehe 3.1a). Ein schon stabiles Release wird nie
überschrieben: dann bricht der Lauf ab, `VERSION` erhöhen. Release-Text = Abschnitte aus
`CHANGELOG.md` seit dem vorigen `app-v…`-Release.

Lokal, mit Android SDK: `gradle -p app/android assembleRelease testReleaseUnitTest`.

Tests ohne Android:
- `sh hosttest/run.sh`: WebSocket-Client, Datei-Protokoll RadioFiles gegen simulierten Hook + Radio, OSM-Tempolimit (Java).
- `app/src/test/.../PureLogicTest.kt`: Formeln, ELM-Antworten, OBD-Befehlsformat, Wertedateien, cfg-Editor (Kotlin, JUnit).

## Aufbau (Paket `de.mib2mods.aafahrzeug`)

| Ordner | Inhalt |
|---|---|
| `link/` | `DongleLink` (Dongle-Suche, WebSocket zum Hook mib2link), `LinkManager` (nur bei aktivem AA, Statusfrage, Werte-Abruf, aaapp-Befehle), `RadioPaths` (alle Kartenpfade, altes/neues Layout) |
| `RadioFiles.java`, `WsLink.java` | Datei-Protokoll RC43 link_bin und WebSocket-Client (unverändert aus 0.9.4, Host-getestet) |
| `flash/` | `FlashService` (Vordergrund-Dienst dataSync, Fortschritt in %), `FlashState` |
| `update/` | GitHub-Releases (SD-Pakete `sd-*`, App `app-v*`), App-Selbstupdate per PackageInstaller |
| `data/` | `DataHub` (alle Live-Werte), `Signals` (Katalog), `RadioValues` (Wertedateien), `PhoneSensors` (GPS) |
| `obd/` | OBDLink MX+ über Bluetooth SPP: `ObdSource`, `ObdCommand` (eigene Befehle), `Formula`, `ElmParser` |
| `dash/` | `DashRenderer` (animierte Instrumente, gleicher Code im Auto und in der Vorschau), `DashConfig` |
| `car/` | AA-App „AppConnect+“ (Vorlagen) und AA-App „AC+ Dashboard“ (Navigations-Kategorie, eigene Surface) |
| `ui/` | Handy-Oberfläche (Jetpack Compose, Material 3) |
| `tools/` | cfg-Editor (`CfgFile`), Wartung auf der Karte (`RadioTools`) |
| `LimitService.java`, `OsmLimit.java`, `GpsLog.java` | Tempolimit aus GPS + OpenStreetMap (aus 0.9.4, angepasst) |

Signaturschlüssel `app/sideload.keystore` (Passwort `android`, kein Geheimnis): gleiche
Signatur wie AA-Fahrzeug 0.x, daher installiert sich 1.0 als Update über die alte App.

---

## AppConnect+ 1.0: modernisierte Android-App mit AA-Dashboard

Stand 2026-12-03. Auftrag Daniel (2026-12-02 23:42): moderne, aufgeräumte Oberfläche;
Flash läuft beim App-Wechsel weiter und zeigt sich oben als Benachrichtigung mit Prozent;
Pakete aus Releases dieses Repos; Bluetooth-/WLAN-Verbindung raus, Verbindung nur bei
verbundenem Android Auto, Dongle findet sich selbst; AA-Oberfläche modernisieren; zweite
AA-App als animiertes Dashboard mit konfigurierbaren Anzeigen; Werte später auch vom
OBDLink MX+, mit eigenen Befehlen.

Code: `app/android` (Vorgänger AA-Fahrzeug 0.9.4, Branch `claude/project-thread-9u1xjz`
im alten Repo Mib2DelphiAppconnect60fpsmod, `features/aa-carapp/android`).

### 1. Was sich gegenüber 0.9.4 ändert

| Bereich | 0.9.4 | 1.0 |
|---|---|---|
| Sprache/UI | Java, Views per Code, eine lange Seite | Kotlin + Jetpack Compose, Material 3, fünf Bereiche (Start, Auto, Cockpit, Pakete, Tools; siehe „Navigation und Tools-Tab“) |
| Weg zum Radio | Tunnel über Dongle **und** aaappd direkt (BT-PAN / gemeinsames WLAN, UDP-Beacon, /24-Scan) | nur Tunnel über Dongle; aaappd-Weg (`RadioLink`) gelöscht |
| Verbindungsaufbau | jederzeit, sobald WLAN da | nur wenn Android Auto verbunden ist (`CarConnection` = PROJECTION) |
| Dongle-Adresse | Gateway oder Handeingabe | automatische Suche über mehrere Kandidaten, Handeingabe nur noch als Notnagel |
| Flash | im Activity-Thread, bricht beim App-Wechsel ab | Vordergrund-Dienst `dataSync` mit WakeLock, Benachrichtigung mit Prozent und Abbrechen |
| Paketquelle | ZIP-Datei am Handy | GitHub-Releases (`sd-*`) oder ZIP-Datei |
| App-Update | APK von Hand | Release `app-v*`, in der App „Herunterladen und installieren“ |
| Fahrzeugwerte | über aaappd HTTP `/v` (seit dem Dongle-Umstieg tot) | über den Tunnel aus `ram/aaapp/values.txt`, `ram/aa_car`, `ram/aa_battery` |
| Einstellungen | Texteditor | Editor mit Schaltern/Feldern je Schlüssel und Kommentar als Erklärung, Textmodus bleibt |
| AA | eine App (Kacheln, Listen) | „AppConnect+“ (Vorlagen, überarbeitet) + „AC+ Dashboard“ (eigene Zeichenfläche, animiert) |
| Datenquellen | nur Radio | Radio, Handy-GPS, OBDLink MX+ mit eigenen OBD-/UDS-Befehlen |

`applicationId` bleibt `de.mib2mods.aafahrzeug`, Signatur bleibt `sideload.keystore`:
1.0 installiert sich als Update über 0.9.x, Einstellungen der alten App werden nicht
übernommen (neue Datei `app`), das Tempolimit ist standardmäßig an wie vorher.

### 2. Verbindung zum Radio

#### 2.1 Warum nur noch der Tunnel
Das Handy-WLAN hängt während Wireless AA am Access Point des Dongles (aa-proxy-rs), das
Radio ist per IP nicht erreichbar; PAN/RFCOMM sind tot (PR #71), siehe
`privat/docs/analysis/aa-link-app-radio.md`. Der einzige funktionierende Weg ist der Tunnel im
AA-Datenstrom: App → WebSocket `ws://<dongle>/ws` → WASM-Hook `mib2link` → Steuerkanal
0x4D32/0x4D34 → AndroidAuto RC43+ `link=1` → Dateien auf der Karte bzw. in
`/ramdisk/sdmods`. Die Kartenseite (aaappd, aaapp.sh, PAN-Patch) ist laut
`privat/docs/sd-karte-struktur.md` ebenfalls entfernt.

#### 2.2 Nur bei verbundenem Android Auto
`LinkManager` beobachtet `androidx.car.app.connection.CarConnection.getType()`. Der Wert
kommt vom Android-Auto-Dienst des Handys und ist `CONNECTION_TYPE_PROJECTION`, solange
eine AA-Sitzung läuft, auch drahtlos über den Dongle. Nur dann laufen Statusfrage,
Werte-Abruf und Tempolimit-Versand; `DongleLink` verweigert ohne AA jede Verbindung
(„Android Auto ist nicht verbunden“). Begründung: ohne AA-Sitzung trägt der Tunnel keine
Daten (Hook meldet `aa=0`), jeder Versuch kostet nur Akku. Falls CarConnection auf einem
Handy nicht zuverlässig meldet, gibt es in Tools > Verbindung „Auch ohne erkannte
AA-Verbindung versuchen“.

#### 2.3 Dongle-Suche
Kandidaten der Reihe nach, je 1,5 s Zeit für WebSocket-Aufbau und Antwort auf `?`:
1. feste Adresse (nur wenn eingetragen),
2. zuletzt gefundene Adresse (Prefs `last_dongle`),
3. Default-Gateway des WLANs (aa-proxy-rs: 10.0.0.1),
4. DHCP-Server des WLANs (Android 11+, für Access Points ohne Default-Route),
5. `.1` des eigenen /24-Netzes, dann 10.0.0.1 und 192.168.4.1.
Der erste Kandidat, dessen Hook mit `ok …`/`err …` antwortet, gewinnt. Antwortet nur
der WebSocket (Hook stumm), meldet die App „Hook mib2link antwortet nicht (nicht
installiert oder mitm aus?)“. Die Sockets werden an das WLAN-Netz gebunden
(`Network.bindSocket`), weil Android sonst Mobilfunk nimmt (WLAN ohne Internet).

#### 2.4 Ablauf im Betrieb
- alle 5 s Statusfrage `?` an den Hook (geht nicht ans Radio, kostet keine Tunnel-Bandbreite);
- beim ersten aktiven Tunnel einmal `INFO`, `VERSION.txt` und Layout-Erkennung
  (`mods/config/aa.cfg` vorhanden = neues Kartenlayout);
- solange jemand Werte braucht (Startseite, Dashboard am Handy, Dashboard/Werte im Auto)
  alle 2 s die drei Wertedateien lesen (je Datei ein `READ`, typisch < 4 KB);
- während eines Flashs ruhen Statusfrage und Werte, damit der Upload die volle
  Tunnel-Bandbreite bekommt (gemessen ~100 KB/s, `aa-link-app-radio.md`).

### 3. Pakete und Flash

#### 3.1 Releases (abgestimmt mit dem Repo-Umzug)
Die App liest `https://api.github.com/repos/SaulGoodman1337/DelphiMIB2_AppConnectPlus/releases`
(öffentlich, kein Token; GitHub erlaubt 60 Abrufe pro Stunde und IP, die App fragt nur
beim Öffnen der Paketseite und auf Knopfdruck):
- Tag `sd-<n>-<datum>` mit einem `.zip` im Kartenformat = SD-Paket; Release-Text mit
  Zeile `Kanal: stabil` oder `Kanal: dev` (alt `test` = dev; ohne Zeile: Vorab-Release = dev).
- Tag `app-v<version>` mit `.apk` = App-Update, ebenfalls mit Kanalzeile (alte ohne = stabil).
- Der Release-Text ist der Changelog, den die App zeigt (ohne die Kopfzeilen Kanal/Paket/
  AA-Variante/ZIP-SHA-256/APK-SHA-256).
- Tag `dongle-<n>-<datum>` mit `.swu` = Dongle-Firmware (AAWireless CS317, ab 1.0.49), Kopfzeilen
  Kanal/Paket/SWU-SHA-256; eigener Kanal wie SD (Stabil = eigener Bau). Einspielen siehe 3.1c.
- `fw-*`, `archive-*` (Firmware, Dumps) und `app-dev` ignoriert die App.
Downloads laufen über ein Netz mit bestätigtem Internet, das kein WLAN ist (Mobilfunk),
weil das WLAN während AA der Dongle ohne Internet ist (`core/Net.kt`, wie Overpass in 0.9.4).

#### 3.1a Update-Kanal Stabil/Dev (ab 1.0.44, Daniel 09.12.2026)
Regel: Ein neuer Bau (App oder SD) gehört zum Kanal Dev, bis Daniel sagt, dass er stabil ist.

| Schritt | wie |
|---|---|
| Bauen | `app-apk` (main-Push) bzw. `build-sd` (Eingabe `kanal`, Standard `dev`) legen das Release als Vorabversion mit `Kanal: dev` an |
| Freigeben | Actions → `release-kanal` → Tag + `stabil`. App (`app-v…`): Kanalzeile → `stabil`, prerelease aus, APK bitgleich. SD (`sd-…`): startet einen eigenen Stabil-Bau (`build-sd kanal=stabil`, neue Nummer, ohne Logger und Testdinge), das Dev-Release bleibt dev |
| Zurückziehen | dasselbe mit `dev` |

App (Pakete-Seite): je eine Kanalwahl für App und SD (`Prefs.appChannel`/`sdChannel`, Schlüssel
`chan_app`/`chan_sd`, Standard dev; `chan_sd` übernimmt den alten Schalter `show_test`).
App: Stabil zeigt nur stabile Releases, Dev zeigt alle (gleiche APK). SD: jeder Kanal zeigt nur seine eigenen Pakete (`UpdateLogic.visibleSd`), weil Stabil ein eigener Bau ohne Logger ist.
Logik rein in `update/UpdateLogic.java` (Hosttest `hosttest/UpdateLogicTest.java`).

Wechsel Dev → Stabil:
- **App**: versionCode = a·10000+b·100+c. Android lehnt eine kleinere versionCode über einer
  größeren ab (`INSTALL_FAILED_VERSION_DOWNGRADE`; `setRequestDowngrade` gilt nur für System-/
  Debug-Apps). Ist die installierte Version dev (oder gar kein Release = Prüfbau) und neuer als
  jede stabile (`UpdateLogic.appBackToStable`), zeigt die Seite: (1) warten, bis eine Version ≥
  installiert stabil wird, oder (2) `ChannelSwitch`: Einstellungen als JSON + stabile APK nach
  Download/AppConnectPlus (MediaStore, ab Android 10), dann `ACTION_UNINSTALL_PACKAGE`
  (Berechtigung `REQUEST_DELETE_PACKAGES`); danach APK installieren, „Einstellungen importieren“.
- **SD**: Kartentag gehört zum anderen Kanal → `UpdateLogic.sdChannelSwitch` bietet beim Verbinden das
  neueste Paket des gewählten Kanals an (beide Richtungen). Abwärts flashen ist bei SD unkritisch
  (delphi.sh v3 tauscht ein, vorheriger Stand in aaflash/old; kein Probelauf/Rückfall mehr).

Wechsel Stabil → Dev: sofort; die Prüfung nimmt beim nächsten Mal alle Releases.

Changelog: Update-Dialog = Sammel-Changelog (App: alle Versionen in (installiert, angeboten],
SD: alle Pakete zwischen Kartennummer und Angebot), scrollbar. Pakete-Seite: Paketkarte antippen
= ganzer Text; „Changelog aller Versionen“ listet die App-Releases des Kanals.
Erzeugt von `.github/scripts/release_notes.py` (App: `CHANGELOG.md`; SD: neue Zeilen in
`sd-karte/CHANGELOG.txt` per `git diff <voriges sd-Tag>..HEAD`).

#### 3.1b Radio-Backup (fs0) aus der App (ab 1.0.47)
Tools > „Radio-Backup (fs0)“ (`ui/BackupSection.kt`, `tools/BackupTool.kt`, Parser `BackupState.java`
mit Hosttest). Zustand vom Radio: `ram/aaapp/backup.state` (`lauf=`, `dump=`, `status=`, `datei=<pfad> <byte>`),
alle 5 s von `mods/bin/backup/backup.sh watch` geschrieben. Auftrag: `ram/aaapp/backup.req` = `start` |
`start neu` | `verify`. Download: `FlashService.backupDownload` streamt jede Datei mit `RadioFiles.readTo`
nach Download/AppConnectPlus/<ordner>/ und vergleicht SHA-256 mit SHA256SUMS.txt des Dumps.

#### 3.1c Dongle-Firmware über die App (ab 1.0.49)
Pakete → „Dongle-Firmware“ listet die Releases `dongle-*` des gewählten Kanals. „Auf den Dongle“:
1. `.swu` über Mobilfunk laden, SHA-256 gegen `SWU-SHA-256:` im Release-Text prüfen (Pflicht).
2. Socket holen: Rückwärts-Brücke Port 9997 (aa-proxy-rs `tcp_bridge SWUPDATE`, nur während einer
   AA-Sitzung, verbindet sich erst, wenn swupdate auf 127.0.0.1:8080 lauscht, Wiederholung alle 10 s),
   sonst direkt `10.0.0.1:8080` (Handy im Dongle-WLAN, ohne AA).
3. `POST /upload`, `multipart/form-data`, ein Teil mit `filename` (swupdate 2025.05,
   `mongoose_interface.c`: Gesamtlänge aus Content-Length, Daten gehen direkt in den Installer).
   Antwort `200 Ok, <name> - <n> bytes.` am Ende; scheitert die Installation, schließt swupdate die
   Verbindung ohne 200.
4. swupdate (`-e stable,part<n>`) schreibt die inaktive Partition, `postupdatecmd "(sleep 3 && reboot) &"`
   startet neu; Rückfall über U-Boot `altbootcmd`.
Das Image enthält die Paketnummer nicht; die App merkt sich den Tag nach HTTP 200 (`Prefs.dongleFlashed`).
Ab 1.0.50 / Dongle-2: `GET /version` liefert `image` (erste Zeile `/etc/image-version`, „<tag> <kanal> <commit>“);
„Version vom Dongle abfragen“ übernimmt den Tag (`UpdateLogic.dongleImageTag`). Dongle-1 hat das Feld nicht.

#### 3.2 Flash als Vordergrund-Dienst
`FlashService` ist ein Vordergrund-Dienst vom Typ `dataSync` (Android 14 verlangt einen
Typ; `dataSync` ist der für Datenübertragungen vorgesehene) mit `PARTIAL_WAKE_LOCK`
(höchstens 3 h). Er läuft unabhängig von der Activity weiter: App wechseln, Display aus,
Android-Auto-Ansicht wechseln ändern nichts. Die Benachrichtigung zeigt Phase, Prozent,
MB, KB/s und Restzeit, aktualisiert höchstens einmal pro Sekunde (Android drosselt
häufigere Updates), und hat „Abbrechen“.

Ablauf:
1. ZIP holen: Release-Asset herunterladen bzw. die gewählte Datei in den App-Cache
   kopieren (die Leseberechtigung einer gewählten Datei hängt an der Activity; als Kopie
   übersteht sie den App-Wechsel).
2. `RadioFiles.flash` (unverändert aus 0.9.4, Host-Test 38 Prüfungen): ZIP prüfen
   (`mods/boot.sh` Pflicht, Pfade, die das Radio annimmt), nach `aaflash/up_<zeit>/`
   hochladen, jede Datei über Größe + letztes Byte nachprüfen, fehlerhafte bis zu zweimal
   neu senden, dann `READY` setzen. Leere Karte ohne `delphi.sh`: direkt in die Wurzel,
   `delphi.sh` zuletzt.
3. Optional (Schalter auf der Paketseite) Neustart über aareboot.
Aktiviert wird beim nächsten Radiostart durch `delphi.sh` v3 (alte Version nach
`aaflash/old`; seit 09.12.2026 kein Probelauf und kein automatischer Rückfall mehr, zurück
geht es durch Einspielen eines älteren Pakets). Abbrechen ist
jederzeit sicher: ohne `READY` aktiviert das Radio nichts.

### 4. Fahrzeugwerte

| Datei (Tunnel-Pfad) | geschrieben von | Schlüssel in der App |
|---|---|---|
| `ram/aaapp/values.txt` | HMI-Komponente aaapp, jede Sekunde | `v.oil v.cool v.gbx v.out v.volt v.brake v.cons v.range …`, `rdk.cmd` |
| `ram/aa_car` | aacar `feed=1` (RC40+) | `car.range_km car.temp car.rpm car.odo_km car.pbrake car.light …` |
| `ram/aa_battery` | AndroidAuto RC31+ | `phone.batt` |
| Handy-GPS | `PhoneSensors`, `LimitService` | `gps.speed gps.alt` |
| OpenStreetMap | `LimitService` | `limit` |
| OBDLink MX+ | `ObdSource` | `obd.<schlüssel>` |

**Abhängigkeit:** `values.txt` und der Reifendruck-Befehl (`cmd.txt` → `res.txt`,
`rdk_set`) kommen von der Java-Komponente aaapp im HMI-Jar, nicht vom gelöschten nativen
aaappd. Die Komponente muss im HMI-Jar bleiben (nur ihr PAN-Teil kann raus); an den
HMI-Thread weitergegeben 2026-12-03. Fehlt sie, zeigt die App nur die aacar-feed-Werte.

Werte älter als 10 s gelten als veraltet (Anzeige „--“, Instrument abgedunkelt).

### 5. Android Auto

#### 5.1 „AppConnect+“ (Kategorie IOT, Vorlagen)
Startkacheln mit Live-Text: Werte (Öltemperatur), Tempolimit, Reifen, SD-Paket
(Fortschritt), Verbindung (grün/rot). Seiten aktualisieren sich alle 2 s nur bei
geändertem Inhalt (gleiche Vorlage = Refresh, zählt nicht gegen das AA-Schrittlimit).
Tempolimit mit Schalter, Reifen-SET mit Rückfrage, Paketseite mit Status/Abbrechen.

#### 5.2 „AC+ Dashboard“ (Kategorie NAVIGATION, eigene Zeichenfläche)
Android Auto gibt eine eigene Surface nur Navigations-Apps (Car App Library:
`NavigationTemplate` + `SurfaceCallback`, Berechtigungen `NAVIGATION_TEMPLATES` und
`ACCESS_SURFACE`); IOT-Apps dürfen nur Listen/Kacheln. Deshalb meldet sich das Dashboard
als zweite App (zweiter `CarAppService` im selben APK, eigener Name und eigenes Symbol)
in der Navigations-Kategorie an. Es ruft nie `navigationStarted()`: Google Maps behält die
Zielführung, man wechselt nur die Anzeige.

Zeichnen: eigener Render-Thread, 30 Bilder/s, Hardware-Canvas der Surface (Rückfall auf
Software-Canvas). Gezeichnet wird nur im sichtbaren Bereich (`onVisibleAreaChanged`), die
Aktionsleiste (Pfeile) bleibt frei. Tippen auf die Fläche = nächste Seite.

Instrumente (`DashRenderer`, gleicher Code für Handy-Vorschau und Auto):
- **Ring:** 270°-Bogen mit Farbverlauf Cyan→Violett, Schein darunter, Spitzenmarke.
- **Zeiger:** Skala 240° mit 41 Strichen und Zahlen, leuchtender Zeiger, Strichmarken bis
  zum Wert eingefärbt.
- **Balken:** 24 LED-Segmente, Farbe Cyan→Violett→Orange→Rot.
- **Digital + Verlauf:** große Zahl und Linie der letzten 60 s mit Fläche.
Animation: Zeiger folgen dem Messwert gedämpft (Zeitkonstante 0,22 s, ohne Überschwingen),
beim Seitenwechsel einmal Vollausschlag und zurück, Spitzenmarke sinkt langsam. Warnfarbe
ab Grenzwert (z. B. Öl ≥ 120 °C). Bis zu 6 Instrumente je Seite, beliebig viele Seiten;
eingestellt in der Handy-App (Tab Dashboard, Live-Vorschau im Format 800×480).

**Modernes Layout ab 1.0.52** (`DashRenderer.drawDeck`, `DashIcons`, `DashDebug`):
- Seitenaufbau: Kopfzeile (12 % der Höhe) mit Seitenname und rechtsbündigen Zusatzwert-Chips
  (Kompaktauswahl minus Werte der Seite, so viele wie Platz haben; Schalter
  `dash_header_vals`), Instrumentenraster, Fußzeile (7,5 %) mit Linkzustand
  (`LinkManager.state`: Tunnel/WLAN, Alter `lastValues`) und Seiten-Pillen.
- Karte je Instrument: Kopf mit Material-Icon (dieselben `Icons.Rounded.*` wie in der
  Handy-App; `ImageVector` → `PathParser` → `android.graphics.Path`, je Teilpfad mit
  Füllregel, zwischengespeichert) und Name, Anzeige, Infozeile mit Tiefst-/Höchstwert seit
  Seitenaufruf und Trend (Differenz zum Wert vor 10 s, Schwelle 1 % der Skala).
  Warnbereich als roter Bogen außen am Ring bzw. rote Striche/Segmente.
- Raster: Spaltenzahl mit kleinster Abweichung |ln(Kartenformat/Ideal)| (Ideal Ring/Zeiger
  0,95, Balken/Digital 1,7, gemittelt), leere Plätze kosten 0,15.
- Animation: Seitenwechsel = Gleiten beider Seiten um die volle Breite, 320 ms,
  kubisch abbremsend, Richtung aus Blätterrichtung; die neue Seite setzt ihre Anzeigen auf
  die Skalenuntergrenze und füllt gedämpft (0,22 s). Zahl zählt getrennt gedämpft
  (0,30 s), Warnfarbe und „veraltet“ blenden mit 0,35 s. Startanimation nur nach
  `restart()` (Öffnen). Renderthread: 16 ms je Bild während `animating()`, sonst 33 ms.
- Diagnose-Seite (`DashConfig.debugPage`, Pref `dash_debug`, Standard an): 2 oder 3 Spalten
  (ab Format 1,55:1) Zeilen mit Icon in Ampelfarbe, Name und Wert. Quellen nur vorhandene
  Zustände; einzige eigene Abfrage `DongleApi.latency()` alle 5 s in eigener Coroutine,
  nur solange die Seite gezeichnet wird (`DashDebug.seen`, Abbruch 4 s nach dem letzten Bild)
  und AA verbunden ist.

Risiken: (a) Die Car App Library erlaubt Navigations-Apps offiziell nur mit Navigation;
bei privaten Apps mit „Desktop Head Unit“-Kennung prüft AA das nicht (bei uns sind
private Apps sichtbar, `aa-private-apps-dhu.md`), am Gerät noch nicht geprüft.
(b) Wechselt man im Auto auf das Dashboard, steht Maps im Hintergrund; Abbiegehinweise
kommen weiter (Benachrichtigung, Kombi über aanav).

### 6. OBDLink MX+ (zweite Datenquelle)

OBDLink MX+ = STN2255-Chip, Bluetooth Classic SPP (UUID 00001101-…), ELM327-kompatibel
plus ST-Befehle. Die App verbindet sich direkt (Handy↔Adapter, unabhängig vom Radio und
vom Dongle) und fragt die Befehle reihum ab, solange ein Dashboard oder die Startseite
sichtbar ist und „OBD an“ gesetzt ist.

Init: `ATZ, ATE0, ATL0, ATS1, ATH0, ATCAF1, ATAT1, ATSP6` (ISO 15765-4, CAN 11 Bit,
500 kbit/s). Je Befehl `ATSH <CAN-ID>` nur bei Wechsel; 29-Bit-IDs schalten auf `ATSP7`.

Eigene Befehle (Tools > OBD-Adapter): Name, Schlüssel, CAN-ID der Anfrage, Anfrage in
Hex (z. B. `010C` OBD Mode 01, `22xxxx` UDS ReadDataByIdentifier, oder Adapterbefehl wie
`ATRV`), Formel, Einheit, Skala, Abstand. Formeln: Bytes `A..Z` nach Service-Echo und
PID/DID, `V` für Textantworten, `+ - * / % ( )`, Vergleiche, `& | << >>`, `s8 u16 s16
u32 bit min max abs round`. Negative Antworten (`7F xx NRC`) und `NO DATA` schalten den
Befehl auf ≥ 10 s Abstand. Vorbelegt sind nur genormte OBD-II-PIDs (SAE J1979: Drehzahl,
Tempo, Kühlmittel, Ansaugluft, Saugrohrdruck, Last, Gaspedal) und `ATRV`.

Sicherheit: nur Lesedienste (Mode 01, UDS 0x22). Keine Diagnosesitzung, kein Schreiben,
kein Codieren. Passives Mitschneiden (`STP 31`/`STMA`, rohes CAN) und VW-spezifische
UDS-Kennungen folgen aus dem Thread „Original-Tempolimitschild in der MFA erzwingen“
(Forschung ab 2026-12-03 16 Uhr), die App nimmt sie dann als eigene Befehle auf.

### 7. Berechtigungen

| Berechtigung | wofür |
|---|---|
| `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE` | Dongle, GitHub, Overpass |
| `ACCESS_FINE_LOCATION`, `FOREGROUND_SERVICE_LOCATION` | Tempolimit, GPS-Tempo |
| `FOREGROUND_SERVICE_DATA_SYNC`, `WAKE_LOCK` | Flash im Hintergrund |
| `POST_NOTIFICATIONS` | Fortschritt oben |
| `REQUEST_INSTALL_PACKAGES` | App-Update aus Releases |
| `REQUEST_DELETE_PACKAGES` | Rückwechsel Dev → Stabil (Deinstallationsdialog) |
| `BLUETOOTH_CONNECT` | OBDLink MX+ |
| `androidx.car.app.NAVIGATION_TEMPLATES`, `ACCESS_SURFACE` | AA-Dashboard |

### 8. Prüfplan (nicht am Gerät getestet)

Getestet ohne Gerät: Host-Tests (WebSocket 14, RadioFiles 38, OSM), JVM-Tests der neuen
Logik (Formeln, ELM-Antworten, Befehlsformat, Wertedateien, cfg-Editor), CI-Build.

Am Auto, in dieser Reihenfolge:
1. APK installieren (über 0.9.4). Start: „Android Auto nicht verbunden“.
2. AA über den Dongle starten: Startseite zeigt Handy → AA → Dongle → Radio grün, Karte
   mit Version. Tools > Verbindung: Dongle 10.0.0.1, Hook-Antwort mit `aa=1`.
3. In AA beide Apps sichtbar: „AppConnect+“ und „AC+ Dashboard“.
4. Dashboard öffnen: Startanimation, Werte von Öl/Kühlmittel/DSG (falls aaapp im Jar),
   Seiten blättern. Debug: `debug.log` „Dashboard: Surface WxH dpi“.
5. Pakete: Liste aus Releases; kleines Test-Paket flashen, während des Uploads App
   wechseln und Display ausschalten: Benachrichtigung zählt weiter, am Ende „fertig“.
6. Einstellungen laden/ändern/speichern (neues Layout: mods/config/…), `.bak` entsteht.
7. OBD: MX+ koppeln, auswählen, „OBD an“: Status „verbunden: STN…“, Drehzahl im Dashboard.

### 9. Version 1.0.2 (Testfahrt 03.12.2026)

**Befunde aus dem Log-Export 03.12. 08:06** (`mib2-logs-20261203-080620.zip`):

- *App stürzt nach dem Dashboard ab und startet nicht mehr*: Auf dem Handy lief noch **1.0.0**
  (`debug.log`: „AppConnect+ 1.0.0 gestartet“, danach im Takt von 33 ms „Dashboard: Zeichnen
  fehlgeschlagen: … Collection.isEmpty() on a null object reference“). Ursache war die
  Initialisierungsreihenfolge in `DashConfig` (DEFAULT nach `_pages`), behoben in 1.0.1. 1.0.2
  schreibt zusätzlich jeden Absturz mit Stack in `debug.log` (Handler in `App.kt`), damit ein
  Absturz der Handy-Oberfläche im nächsten Export sichtbar ist.
- *Keine OSM-Daten*: „lade OSM“ 08:04:29.9, „keine OSM-Daten“ 08:04:54.9, also genau nach dem
  Lese-Timeout von 25 s. Die eigentliche Fehlermeldung (Timeout bzw. HTTP 429/504 von
  overpass-api.de) wurde von `evaluate()` sofort mit „keine OSM-Daten“ überschrieben. 1.0.2:
  Fehlertext bleibt stehen und steht mit Server und Dauer im Log („OSM-Fehler …“); vier
  Overpass-Server werden der Reihe nach versucht (overpass-api.de, overpass.private.coffee,
  overpass.kumi.systems, maps.mail.ru), der zuletzt erfolgreiche zuerst; Zeitlimits 8 s
  Verbindung / 15 s Lesen, Server-Timeout 12 s. Aus der Cloud nicht prüfbar (Hosts gesperrt).
- *Motoröl „--“*: Das Radio bekommt den Wert (`aacar.log`: `updateBCOilTemperatureValue`
  50 bis 52 °C). Der Kombi meldet ihn mit `state: 2` bei 50 °C und darunter (Anzeigegrenze, wie
  „--- °C“ im Kombi), `aacar.Values.temp()` gibt bei state ≠ 1 „--“ aus. Bei kaltem Motor ist
  „--“ also korrekt. Vorschlag an den HMI-Thread: bei state 2 „<50“ exportieren; die App zeigt
  Texte mit „<“ oder „>“ unverändert an (Renderer `valueText`).
- *Kühlmittel „--“*: Dieses Auto sendet die Kühlmitteltemperatur nicht an das Radio
  (`BCConfiguration.fisAdditionalConfiguration coolantTemp=false`, kein
  `updateBCCoolantTemperature` im Log, analoges Kombi mit Zeiger). Quelle dafür ist nur OBD
  (MX+, Mode 01 PID 05, Signal `obd.coolant`).

**WLAN-Direktverbindung (Wunsch Daniel 03.12.)**

Daniel verbindet das Radio als Client mit dem WLAN des aa-proxy-Dongles. Handy und Radio sind
dann im selben Netz (10.0.0.x), und die App kann am Tunnel vorbei direkt mit dem Radio reden.

- Radio: `aaappd` v3 (`app/radio/aaappd/`, Start über `mods/bin/wlan/wlan.sh`, Schalter
  `mods/config/schalter/WLAN_DIREKT`, im gesamttest an). Neuer TCP-Port 7315 mit dem
  **gleichen Dateiprotokoll wie der Tunnel** (RC43 `link_bin`: INFO, READ, OPENW, WRITE, CLOSE,
  REMOVE, LIST, MKDIR, gleiche Pfadregeln) plus `key=value`-Nachrichten (limit, nav, ram,
  sonst aalink). Alle 5 s schreibt aaappd `/ramdisk/sdmods/aaapp/wlan.txt`
  (`ip=<adressen> rport=7315 http=7313 v=3 t=<zeit>`). `wlan.sh` öffnet die Ports 7313 und 7315
  in der WLAN-Firewall (pfctl -R, nur RAM, PhoneServer-Regel blockt sonst alles außer
  192.168.1.0/24) und prüft das alle 30 s. AP-Protection: keine der geschützten Dateien wird
  berührt (nur SD-Karte und /ramdisk).
- App (`DirectTransport.java`, `DongleLink.tryDirect()`): Sobald der Tunnel steht, liest die
  App `ram/aaapp/wlan.txt` über den Tunnel, sortiert Adressen im eigenen WLAN-Netz nach vorn,
  verbindet sich per TCP (an das WLAN-Netz gebunden, 1,5 s Timeout) und prüft mit einem
  Ping „aaappd 3“. Danach laufen alle Anfragen direkt; `DirectTransport` verhält sich nach
  außen wie der Dongle-Hook („b:“, „get“, „?“, „key=value“), deshalb funktionieren Werte,
  Tempolimit, Dateien, Logs und Flash unverändert. Abfrage-Pause 3 ms statt 40 ms.
- Rückfall: Jeder Fehler auf dem Direktweg (Abbruch, Timeout 2,5 s, Senden schlägt fehl)
  schließt ihn sofort, die laufende Anfrage geht über den Tunnel weiter, alle 30 s wird der
  Direktweg neu versucht. Ohne wlan.txt (Schalter aus, Radio nicht im aa-proxy-WLAN) bleibt
  alles beim Tunnel. Ein Flash, der mitten im Wechsel abbricht, meldet einen Fehler und
  aktiviert nichts (Karte ohne READY); einfach erneut starten.
- Voraussetzungen: Das Radio-WLAN kann nur 2,4 GHz (Befund PR #56), der aa-proxy-Access-Point
  muss also im 2,4-GHz-Band laufen oder ein zweites 2,4-GHz-Netz anbieten; keine
  Client-Isolation am Access Point.
- Schalter in der App: Tools > Verbindung > „WLAN direkt“ (Standard an). Startseite und
  Tools zeigen den aktiven Weg („WLAN direkt 10.0.0.x“ oder „Tunnel“).
- Test ohne Auto: `sh app/android/hosttest/run.sh` baut aaappd für Linux und prüft
  RadioFiles über DirectTransport (300 kB schreiben und lesen, Liste, Tempolimit, Abbruch
  erkannt); `python3 app/radio/aaappd/test/rf_test.py` prüft jede Operation einzeln.

**AA-Dashboard**

- Wischen: links = nächste Seite, rechts = vorherige (`onScroll` sammelt 18 % der Breite,
  `onFling` ab 600 px/s). Zusätzlich steht `Action.PAN` in der Kartenleiste, falls der Host
  Gesten nur im Verschiebemodus meldet; Tippen und Pfeile bleiben.
- Kompaktansicht für den geteilten Bildschirm: Wird die sichtbare Fläche kleiner als
  400 dp hoch oder 520 dp breit, zeichnet das Dashboard bis zu 8 Zahlenkacheln (Name, große
  Zahl mit Einheit, animierter Balken, rot ab Warnschwelle). Auswahl in der Handy-App, Tab
  Dashboard, Abschnitt „Kompaktansicht“ (mit Live-Vorschau).
- Grenze: Die kleine Kachel unten links (Wetter, Vorschläge) gehört Google; Fremd-Apps
  können dort nichts anzeigen. Im geteilten Bildschirm bekommt nur die **Navigations-Kachel**
  (große Karte) eine App-Zeichenfläche. Das AC+ Dashboard erscheint dort, wenn es die zuletzt
  geöffnete Navigations-App ist; läuft eine Zielführung in Waze/Maps, belegt diese die Kachel.


### 10. Version 1.0.3: Radio am Handy-Hotspot

Der aa-proxy-Dongle (AAWireless 1) hat einen WLAN-Chip und betreibt einen Access Point auf
einem Band (5 GHz fürs AA-Video); das Radio kann nur 2,4 GHz. Empfohlener Weg (Vorschlag an
Daniel 03.12.): Das Radio verbindet sich mit dem Hotspot des Pixel 8 Pro. Das Handy ist
gleichzeitig WLAN-Client am Dongle (5 GHz) und Hotspot (2,4 GHz, „Kompatibilität erweitern“).

- App: Adressen aus wlan.txt, die nicht im Dongle-WLAN liegen, werden **ungebunden**
  verbunden. Android routet Hotspot-Clients über die lokale Route des Hotspot-Netzes
  (Routing-Tabelle local_network), eine Bindung ans Dongle-WLAN würde sie unerreichbar machen.
- Hotspot einschalten kann eine normale App nicht (Tethering braucht System-Rechte;
  der „Local-only Hotspot“ hat wechselnde Zugangsdaten, kein Internet, oft 5 GHz). Darum:
  Knopf „Hotspot-Einstellungen öffnen“ (Tools > Verbindung) und auf der Startseite ein
  Hinweis mit Knopf, wenn der Tunnel läuft, WLAN direkt aber nicht. Voll automatisch ginge nur
  über Shizuku (Shell-Rechte ohne Root, nach jedem Handy-Neustart neu freigeben), offen.
- Einmalig am Pixel: Hotspot mit festem Namen/Passwort, „Kompatibilität erweitern“ an,
  „Hotspot automatisch deaktivieren“ aus; das Radio speichert das Netz.

Entscheidung Daniel 03.12.2026 18:14: **Dongle auf 2,4 GHz** (statt Handy-Hotspot). Handy und
Radio hängen dann beide im Dongle-WLAN; die App verbindet gebunden an dieses WLAN (1.0.2/1.0.3,
keine Änderung nötig). Zu beobachten: Ruckeln im AA-Video (weniger Durchsatz als 5 GHz) und
Bluetooth-Störungen (gleiches Band). Der Hotspot-Weg bleibt in der App als Alternative erhalten.

**Befund 03.12.2026 20:18 (Radio im aa-proxy-WLAN, App findet es nicht):** `wlan.log` zeigt
aaappd 3 läuft und `ip=10.0.0.18`, `NET 5.TXT` zeigt 7313/7315 im LISTEN, aber in der
WLAN-Firewall steht nur die SSH-Regel (Port 22); vor dem OEM-Block „from ! 192.168.1.0/24“
fehlen die Regeln für 7313/7315. Ursache: `wlan.sh` suchte pfctl nur in festen Pfaden, nicht
im PATH (ssh-fw.sh nutzt `command -v pfctl`), und brach dann still ab. Behoben in wlan.sh
(PATH zuerst, Fehler im Log, Regel nach dem Laden geprüft); braucht ein neues Karten-ZIP.

### 11. Radio ohne Tunnel finden (nach 1.0.40, Daniel 07.12.2026: „Alternative ohne Patch an aa-proxy“)

Bis 1.0.40 kam die Radio-Adresse für WLAN direkt nur aus `wlan.txt` über den Tunnel, und der Tunnel braucht
`mitm=true` am Dongle. Ohne MITM startete der Direktweg deshalb nie. Jetzt (`RadioFinder.java`,
`DongleLink.tryDirect()`, `LinkManager.run()`):

- Kandidaten: UDP-Beacon des Radios (aaappd sendet `AAAPP 1 7313` seit v2 alle 2 s an 255.255.255.255:7314,
  ab dem nächsten SD-Bau zusätzlich an die gerichtete Broadcast-Adresse und mit `r=<rport>`), zuletzt erfolgreiche
  Adresse, `wlan.txt` über den Tunnel (nur wenn er läuft), Netzscan Port 7315 in allen lokalen /24-Netzen
  (32 parallel, 400 ms, höchstens 1× pro 60 s). Jeder Treffer muss mit `aaappd 3` antworten.
- Der Versuch läuft alle 5 s vor der Statusfrage, ohne Tunnel-Bedingung. Mit offenem Direktweg geht alles direkt.
- `MulticastLock` (Recht `CHANGE_WIFI_MULTICAST_STATE`) nur bei verbundenem AA, für Broadcasts im Dongle-WLAN.
- Hosttest: `RadioFinderTest` (Parser, Listener, echter aaappd-Beacon, Scan + Ping gegen aaappd).
- Voraussetzung: Radio im Handy-Hotspot (2,4 GHz, „Kompatibilität erweitern“) oder im Dongle-WLAN auf 2,4 GHz;
  Schalter `WLAN_DIREKT` auf der Karte. Bewertung aller Alternativen: `reverse-engineering/docs/android-auto/app-radio-ohne-mitm.md`.

## VZE automatisch nur bei wachem Auto (CarGate)

`VzeAutoService` startet und laeuft nur, solange das Auto wach ist: Auto-Radio per Bluetooth verbunden (nur bei
Zuendung/Zubehoer an) oder Android Auto verbunden (`CarGate`, Schalter "Nur bei wachem Auto", Standard an).
Beim Oeffnen der App oder Umlegen des Schalters ohne wachem Auto passiert nichts (kein MX+-Suchen, kein GPS).
2 min ohne Signal beendet den Dienst. Grund fuer diese Signale: sie brauchen keine Hardware und keinen
Verbindungsversuch zum MX+ (der Versuch selbst kostet den Akku); Radio und Android Auto laufen nur bei wachem Auto.
Grenze: Bleibt das Radio nach dem Abschalten kurz verbunden, endet der Dienst erst 2 min nach dessen Trennung.

## WLAN automatisch aushandeln (WlanAuto, ab 1.0.42)

`link/WlanAuto.kt`: Solange Android Auto verbunden ist und WLAN direkt noch nicht steht, startet die App per
`WifiManager.startLocalOnlyHotspot()` einen eigenen Hotspot (zufällige SSID und Passwort, kein Root, kein
Tethering-Recht; Berechtigung `NEARBY_WIFI_DEVICES` ab Android 13, `CHANGE_WIFI_STATE`) und schickt die
Zugangsdaten alle 20 s (bis das Radio direkt erreichbar ist) durch den Tunnel:
`wlanap=<id> <enc> <ssid hex> <passwort hex>`. Radio: `link.c` (RC43+) legt das in
`/ramdisk/sdmods/aalink/wlanap.txt` ab, die HMI-Komponente `aawlan` ruft `DSIWLAN.requestConnectNetwork`
wie das VW-WLAN-Menü (Karte: Schalter `WLAN_AUTO`, Log `mods/log/wlanap.log`, Status `ram/aaapp/wlanap.txt`).
Danach findet `RadioFinder` das Radio im Hotspot-Netz. Das debug.log zeigt Hotspot-Start/-Fehler, SSID,
Sicherheitstyp, Band laut `SoftApConfiguration` (Passwort ausgeblendet), Hotspot-Schnittstelle und die
Rückmeldung des Radios. Schalter in Tools > Verbindung „WLAN automatisch aushandeln“ (Standard an).
Befund und Prüfplan: RE-Repo `docs/android-auto/wlan-aushandlung-tunnel.md`.

## Navigation und Tools-Tab (ab 1.0.51, Neuordnung 09./10.12.2026)

Daniel 09.12.: „Werkzeug(-Tab) neu sortieren, effizient aufbauen“. Bis 1.0.50 hatte die untere Leiste sechs
Einträge (Start, Sound, Fahrzeug, Pakete, Cockpit, Tools), und der Tools-Tab war eine lange Liste aus 17
einklappbaren Karten in drei Gruppen. Mit Radio-Tab und SD-Einstellungen wären es acht Einträge geworden.

**Untere Leiste (5):** Start (0) · Auto (4) · Cockpit (2) · Pakete (1) · Tools (3). Die Nummern sind die
festen Tab-Nummern im Intent-Extra `tab` (Flash- und Update-Benachrichtigungen öffnen `tab=1`). `tab=5`
(früher Tab Fahrzeug) öffnet jetzt Auto mit der Seite Fahrzeug.

**Auto:** Umschalter oben (Material 3 `SingleChoiceSegmentedButtonRow`) zwischen den Seiten der VW-Bedienung
über die HMI-Erweiterung: Radio (eigener Thread, `ui/RadioTab.kt`, wird als erster Eintrag in
`MainActivity.autoPages` eingehängt), Sound (`SoundTab`, aasound), Fahrzeug (`SetupTab`, aasetup). Nur die
sichtbare Seite ist aufgebaut, also hält auch nur sie per `LinkManager.acquire()` die Abfragen am Laufen.

**Tools:** Kopfkarte (`TabHero`, gleicher Stil wie Sound/Fahrzeug: Statuspunkt, Verbindungsstand, Neu prüfen),
darunter vier Gruppen mit je einer Zeile pro Werkzeug (Symbol, Titel, Zustand in der Unterzeile, Pfeil).
Tippen öffnet die Seite ganzseitig mit Zurück-Pfeil und Zurück-Geste (`BackHandler`). Seiten mit einem
Bereich öffnen aufgeklappt (`LocalSectionsOpen`). Radio-Werkzeuge ohne Verbindung sind blass und tragen
„Radio nicht verbunden“ in der Unterzeile.

| Gruppe | Seite | Inhalt (Datei) |
|---|---|---|
| Radio & SD-Karte | SD-Einstellungen | `SdTab()` (Thread „Einstellungs-Tab fürs SD-Image“, Vollseite über `ToolPage.full`); ersetzt die alten Roh-Editoren `CfgSection`/`SwitchSection` (gelöscht, Rohansicht in SdTab > Experten) |
| | Livelog | `LiveLogPage()` (Vollseite); Knopf auf der Seite Logs führt hierher (`LocalToolNav`) |
| | Radio-Backup (fs0) | `BackupSection` |
| Verbindung | Verbindung zum Radio | `LinkSection` (Status, feste Dongle-Adresse, WLAN direkt/automatisch, Hotspot) |
| | Dongle (aa-proxy) | `DongleSection` (Brücke 9999, Latenz live, Profil, Schlüssel, Neustart) |
| Funktionen im Auto | Nachrichten & Playlist | `NotifSection` (aanotif) |
| | Tempolimit-Schild (VZE) | `VzeSection` (vier Bereiche: automatisch, Quellen HERE/OSM, Kartencache, Experten) |
| | VZE-Modul (WeAct) | `VzeModulSection` |
| | OBD-Adapter (MX+) | `ObdSection` |
| App & Diagnose | Logs & Protokoll | `LogSection` (ZIP teilen) + `DiagSection` (App-Protokoll) |
| | Darstellung | `LookSection` |
| | Android-Auto-Flags (Root) | `AaFlagsSection` |

**Effizienz:** Bis 1.0.50 waren alle Karten gleichzeitig aufgebaut. `BackupSection` las beim Öffnen des Tabs
sofort den Backup-Zustand übers Radio (`BackupTool.stateOrNull`, auch zugeklappt), `NotifSection` lief mit
einer 2-s-Schleife. Jetzt entsteht nur die geöffnete Seite; die Übersicht liest nur Werte, die ohnehin im
Speicher liegen (LinkState, Prefs, `ObdSource.status`, `MfaBridge.status`, `DongleApi.bridgeStatus()`).
Lange Erklärtexte (Verbindung, Backup, Nachrichten) stehen hinter „Wie funktioniert das?“ (`MoreInfo`).

**Verschoben bzw. entfernt:**
- „App-Update“ im Tools-Tab entfernt: doppelt zu Pakete > App-Update (dort mit Kanal, Changelog, Auto-Prüfung).
- GitHub-Token: von Verbindung nach Pakete > „GitHub-Zugang“ (gehört zur Release-Quelle, gilt für App, SD, Dongle).
- Schalter „Navi-Vorschlagskarte“ (LSPosed): von AA-Flags (Root) nach Cockpit unter die Kompaktansicht, weil
  die Karte genau diese Kompaktwerte zeigt und kein Root braucht.
- Doku: RE-Repo `docs/android-auto/app-navigation-tools.md`.
