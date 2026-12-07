# Bauen mit GitHub Actions

Alle Workflows laufen auf `ubuntu-latest`. Gebaut wird nur auf Anweisung (`workflow_dispatch`), außer dem App-Build.

| Workflow | Auslöser | Ergebnis |
|---|---|---|
| `app-apk.yml` | Push auf `app/android/**` | baut die APK und führt JVM-Tests aus; auf `main` Release `app-v<VERSION>`, sonst Vorab-Release `app-dev`; Log und Status auf Branch `ci/app-build` |
| `build-sd.yml` | manuell, Eingaben `nummer` (leer = nächste freie Paketnummer) und `kanal`; Tag `sd-<n>-<datum>`, Titel `SD-<n> …` | setzt MIBHMI.jar aus den Teilen zusammen und prüft den Hash, installiert die QNX-Toolchain (`libc6:i386`, `ntoarmv7-gcc 4.4.2`, immer `-marm`), baut die RC-Kette und btaudio aus Quellen, baut die HMI-Erweiterung, erzeugt ZIP und Prüfsummen und legt das Release an |
| `build-blobs.yml` | manuell | baut die AA-Blobs RC45/RC46 neu und gibt ihre Hashes aus (Artefakte, kein Release) |
| `qnx-probe.yml` | manuell | prüft nur, ob die QNX-Toolchain läuft |

Lokal: `gradle -p app/android assembleRelease testReleaseUnitTest` (mit Android SDK). Die Blob-Kette: `sh features/aa-rc/build.sh build-deps/oem/AndroidAuto.OEM <Ausgabe>`.

### Build-Bauteile (`build-deps/`)
Nur, was nicht aus Quellen entsteht:
- `hmi/MIBHMI.parts/` (die VW-HMI als Jar in drei Teilen mit SHA256SUMS), `hmi/MIBHMI.jar.sha256`, `hmi/delphi.jar`
- `oem/TestInterface-H29.319.115.jar`, `oem/bundles.properties` (OEM-Originale), `oem/AndroidAuto.OEM`
- `qnx-toolchain.tgz` (QNX 6.5 ARM, gcc 4.4.2) mit `.sha256`

Noch nicht alle Radio-Programme (z. B. thermrd, aaappd, CarPlay-Teile) entstehen im Build aus Quellen; das Image des Test-Builds ist deshalb unvollständig, bis sie ergänzt sind.

---
