# AppConnect+ (Android-App, früher „AA-Fahrzeug“)

Handy-App und zwei Android-Auto-Apps für das Delphi MIB2 (MST2_EU_VW_P0879D).
Ausführliche Beschreibung, Begründungen und Prüfplan: [docs/app/appconnect-plus.md](../../docs/app/appconnect-plus.md).

## Bauen

Nur auf GitHub Actions (die Cloud-Sitzungen erreichen das Android SDK nicht):
`.github/workflows/app-apk.yml` baut bei jedem Push auf `app/android/**`, lässt die
JVM-Tests laufen und legt APK, Log und Status auf den Branch `ci/app-build`.
Auf `main` hängt der Workflow die APK an das Release `app-v<VERSION>`
(Datei `VERSION`), von anderen Branches an das Vorab-Release `app-dev`.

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
