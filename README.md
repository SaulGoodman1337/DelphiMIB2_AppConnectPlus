# DelphiMIB2 AppConnect+

Mods für das VW-Radio **MIB2 STD Delphi 08xx** (Teilenummer 3Q0 035 874 C, Firmware `MST2_EU_VW_P0879D`,
HMI `H29.319.115`, QNX 6.5, ARMv7) und die zugehörige Android-App **AppConnect+**.

Das Repo liefert alles, was nötig ist, um aus Quellen zwei Dinge zu bauen:

1. das **SD-Karten-Paket** (Autostart auf dem Radio, ohne Eingriff in geschützte Firmware-Dateien),
2. die **Android-App** AppConnect+ (Handy-Oberfläche plus zwei Android-Auto-Apps).

Gebaut wird ausschließlich auf GitHub Actions. Im Repo liegen keine fertigen Binaries, ZIPs oder APKs; die Ergebnisse hängen
an den [Releases](https://github.com/SaulGoodman1337/DelphiMIB2_AppConnectPlus/releases), und die App lädt SD-Pakete und ihre
eigenen Updates von dort. Reverse Engineering, Firmware-Befunde und Dekompilate liegen im Schwesterrepo
[DelphiMIB2_ReverseEngineering](https://github.com/SaulGoodman1337/DelphiMIB2_ReverseEngineering), eingehängt als Submodul
`reverse-engineering/`.

> **Teststand.** Die meisten Funktionen sind im Emulator, per Host-Test oder statisch geprüft und teils auf dem Radio bestätigt.
> Was am Gerät bestätigt ist, steht in `sd-karte/CHANGELOG.txt` und in den README-Dateien der Bausteine unter `features/`.
> Neue Varianten gelten bis zur Testfahrt als Prüfstand-Kandidaten.

---

## Inhalt

1. [Was das Repo bietet](#was-das-repo-bietet)
2. [Repo-Struktur](#repo-struktur)
3. [Android-App AppConnect+](#android-app-appconnect)
4. [SD-Karten-Paket](#sd-karten-paket)
5. [AndroidAuto-Varianten (RC-Linie)](#androidauto-varianten-rc-linie)
6. [HMI-Erweiterung (Java im VW-HMI)](#hmi-erweiterung-java-im-vw-hmi)
7. [Weitere Radio-Bausteine](#weitere-radio-bausteine)
8. [Bauen mit GitHub Actions](#bauen-mit-github-actions)
9. [Releases](#releases)
10. [Reverse Engineering](#reverse-engineering)
11. [Regeln und Sicherheit](#regeln-und-sicherheit)

---

## Was das Repo bietet

**Für das Radio (SD-Karte, nur RAM und Nicht-AP-Dateien):**
- Android Auto mit eigenem Patch der VW-Bibliothek: Bildrate bis 60 fps, DPI und Pixel-Seitenverhältnis einstellbar, Video auch während der Fahrt (`vim=`), AA-Protokoll-6.x-Funktionen (Touch-Abbruch, UI-Einrückungen, Dark/Material-You-Flag, 48-kHz-Navigationsansage, Handy-Akku, sauberes Beenden).
- Navigation im Kombi: Abbiegepfeile und Entfernungen aus Android Auto im analogen Kombi (MFA), Zieldaten, Kreisverkehr-Ausfahrten.
- Fahrzeugwerte in der MFA (Öl, Kühlmittel, Getriebeöl, Spannung, Außentemperatur, Tempolimit, Handy-Akku u. a.) als Seiten oder als Werteliste im Telefonmenü des Kombis.
- AA-Radio: VW-Tuner (UKW und MW) über die AA-Oberfläche bedienen, Sender als VW-Favoriten.
- Tasten am Radio und Lenkrad umbelegen (Radio-Taste, Media-Taste, langer Druck = Original-Funktion).
- Telefonie: Diagnose für Breitband (WBS/mSBC) und Telefonaudio; Navi-Ansage macht Musik leiser statt Pause (`guidduck`).
- Rückfahrkamera mit dynamischen Linien (Lenkwinkel, native Stufe 2, kalibrierbar).
- WLAN auch ohne Zündung, WLAN-Direktverbindung zwischen Handy und Radio, Durchsatzmessung (nettest), Chip- und Kerntemperatur (therm).
- Wartung: Full-Backup von FS0 und eMMC auf die Karte, SSH (Dropbear, flüchtig), Neustart, Kern-Aufteilung (cpupin), Diagnose-Logger.
- Flashen neuer Pakete aus der App mit automatischem Rückfall bei Reboot-Schleife.
- Bedienung ohne Rechner über das Green Engineering Menu (GEM), Seite „AA-Mods“.

**Für das Handy (App):**
- Pakete aus GitHub-Releases einspielen (Flash als Vordergrund-Dienst), App-Selbstupdate.
- Einstellungen der Karte als Editor mit Schaltern und Feldern, Logs exportieren.
- Live-Werte von Radio, Handy-GPS und OBDLink MX+, animiertes Dashboard am Handy und im Auto.
- Tempolimit aus HERE (Karte) mit OpenStreetMap als Rückfall, Anzeige im Kombi über das Radio.
- VZE-Verkehrszeichen im Kombi über OBDLink MX+ und Gateway-Routing (BAP).

---

## Repo-Struktur

```
app/android/          Android-App (Kotlin, Jetpack Compose, Gradle). Version in app/android/VERSION
app/radio/aaappd/     Radio-Dienst für die WLAN-Direktverbindung (C, QNX)
sd-karte/             Quelle des SD-Karten-Pakets: delphi.sh, mods/boot.sh, mods/bin, mods/config, Werkzeuge
features/aa-rc/       AndroidAuto-Varianten aus Quellen (RC9 bis RC58), Emulator-Tests, build.sh
features/aa-hmi-ext/  Java-Erweiterung der VW-HMI (aacar, aanav, aakeys, aaapp, aaradio, aamedia, aareboot)
features/aa-link/     Kanal App <-> Radio durch den Android-Auto-Datenstrom (WASM-Hook für den Dongle)
features/aa-flash/    Flash über die App, delphi.sh v2, Rückfall
features/             weitere Bausteine: bt-audio, bt-persist, cpupin, dcan2, chipid, full-backup,
                      ssh-dropbear, wlan-no-ignition
build-deps/           Build-Bauteile, die nicht aus Quellen entstehen (siehe Abschnitt Bauen)
tools/                QNX-Toolchain-Helfer (qnx_cc.py, stage_qnx_sdk.py, check_qnx_sdk.py, compare_qnx_abi.py)
reverse-engineering/  Submodul: Analysen, Dekompilate, Firmware-Befunde (eigenes Repo)
.github/workflows/    app-apk, build-sd, build-blobs, qnx-probe
AGENTS.md             verbindliche Regeln für Änderungen (AP-Schutz, Datenschutz, Build)
```

---

## Android-App AppConnect+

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

### Flash und Updates
- Flash als Vordergrund-Dienst (`dataSync`) mit WakeLock und Benachrichtigung; läuft beim App-Wechsel weiter. Gemessen etwa 100 KB/s im Tunnel.
- Während des Flashs ruhen Statusfrage und Werteabruf, damit die Bandbreite dem Upload gehört.
- `delphi.sh` v2 auf dem Radio legt das neue Paket an und fällt bei einer Reboot-Schleife auf den alten Stand zurück.
- Releases-Quelle: `sd-<name>-<datum>` (SD-Paket) und `app-v<version>` (APK). Die App fragt die GitHub-API beim Öffnen der Paketseite und auf Knopfdruck.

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

## SD-Karten-Paket

Quelle: `sd-karte/`. Alles läuft aus RAM oder aus Nicht-AP-Dateien; die AP-geprüften Dateien (Liste in `AGENTS.md`) werden nie geändert oder überlagert.

### Aufbau auf der Karte
```
delphi.sh              Autostart des Radios (Wurzel, v2 mit App-Flash und Rückfall)
VERSION.txt            Stand der Karte (die App zeigt ihn an)
LIESMICH.txt           Aufbau und Bedienung
CHANGELOG.txt          alle Änderungen
mods/boot.sh           Startskript, ruft delphi.sh auf
mods/bin/              Programme
mods/config/           Einstellungen (aa.cfg, aacar.cfg, aanav.cfg, aakeys.cfg, aaapp.cfg, cp.cfg, rvcdyn.cfg, radio.txt)
mods/config/schalter/  Schalter: leere Datei = an, Datei löschen = aus
mods/log/              alle Logs (der App-Export nimmt den Ordner mit)
```
Programme in `mods/bin/`: `aa` (AndroidAuto-Varianten), `starter`, `cp` (CarPlay), `hmi-ext`, `menu` (GEM), `ssh`, `backup`, `btaudio`, `btpers`, `cpupin`, `diaglog`, `hmilat`, `nettest`, `reboot`, `rvcdyn`, `therm`, `wlan`, `wlanign`, `aaapp`.

### Schalter (`mods/config/schalter/`)
| Schalter | Wirkung |
|---|---|
| `AA_RC57`, `AA_RC58` | wählt die AndroidAuto-Variante, die höchste Nummer gewinnt (RC58 Standard, RC57 Rückfall) |
| `AA_PROTO` | AA-Protokollstufe (gepatchte Bibliothek im RAM) |
| `ENABLE_AA`, `ENABLE_AAAPP`, `ENABLE_CP` | Android-Auto-Mods, Handy-App-Komponente, CarPlay-Mods |
| `INSTALL_STARTER`, `INSTALL_CP_STARTER`, `INSTALL_MENU`, `INSTALL_HMI_EXT` | Starter, CarPlay-Starter, GEM-Menü, HMI-Erweiterung beim Start installieren |
| `WLAN_DIREKT`, `WLAN_NO_IGNITION` | WLAN-Direktverbindung zur App, WLAN ohne Zündung |
| `BT_PERSIST` | Bluetooth-Kopplung und WLAN-Netze sichern |
| `NET_TEST`, `THERM_LOG`, `DIAG`, `DUMPER`, `WATCH`, `HKP_HILFE` | Messung und Diagnose |
| `ENABLE_SSH`, `HIDE_STATUS`, `AUTO_REBOOT` | SSH, Statusanzeige verbergen, automatischer Neustart |
| `HMI_NO_AUTOUPDATE` | schaltet die automatische Aktualisierung der HMI-Erweiterung ab |
| `HMI_OFF_<Komponente>` | einzelne HMI-Komponente abschalten |

### GEM-Menü „AA-Mods“
Im Green Engineering Menu: MENU etwa 10 s halten → „AA-Mods“. Die Seiten haben höchstens etwa zehn Einträge und werden beim Start neu erzeugt. Per SSH entspricht dem `menu.sh <befehl>`:
- AA-Variante wählen, Werte setzen (Bild, DPI, Pixel-Seitenverhältnis, Tastatur-Voreinstellung, Ton, Logger), Standardwerte, Ident (Google/VW), Protokollstufe.
- Kombi: `nav` (Pfeiltest, Richtung spiegeln, Entfernung herunterzählen, Kreisverkehr, Ziel), `car` (MFA-Seiten, Testbild, Werteliste im Telefonmenü).
- Tasten: Umbelegung an/aus, einzelne Regeln, langer Druck = Original, Logger.
- CarPlay: Einstellungen, Starter, Neustart.
- Telefon: btaudio-Monitor, Telefon-Trace sichern.
- Netz und Wartung: WLAN-Adressen, SSH, WLAN ohne Zündung, nettest, therm, Backup (`fs0`, `voll`), Reboot, Android Auto neu starten, Rückfahrlinien (rvc), Log anzeigen.

### Logger
Alle Logger schreiben direkt auf die Karte nach `mods/log/`, gepuffert (`logbuf=1`, Ring und Schreib-Thread, `logio.log` misst die Karte). Wichtige Dateien:
`boot.log`, `menu.log`, `crash.log`, `aa6.log`, `aalink.log`, `nav.log`, `phone.log`, `media.log`, `bt.log`, `gps.log`, `profile.log`, `jitter.log`, `vim.log`, `aacar.log`, `aakeys.log`, `btaudio.log`, `therm.log`, `logio.log`, dazu `btdts/` (Telefon-Trace).

### Die wichtigsten Einstellungen (`aa.cfg`)
`dpi`, `par`, `fps`, `resolution`, `copy`, `vsync`, `buffers`, `prio`, `rxprio` (Video und Leistung); `vim` (Video während der Fahrt); `guidduck` (Navi-Ansage ducken); `radio` (AA-Radio-Stufe); `car`, `fuel`, `gps`, `gps_rate`, `gps_lead`, `nav_back`, `compass`, `call_avail`, `bye` (Fahrzeug-, GPS- und Telefon-Daten); `ui`, `ui_hide`, `myou`, `guid48` (6.x-Funktionen); `link` (Kanal zur App); `cpu` (Kern-Aufteilung); `jitter`, `pace` (Ruckel-Messung). Die Datei ist kommentiert und über GEM oder App editierbar.

---

## AndroidAuto-Varianten (RC-Linie)

`features/aa-rc/` baut aus Quellen die gesamte Kette **OEM → RC9 → RC13 → RC19 → RC57-AA7B / RC58-AA7C** und prüft jede Stufe per SHA-256. Die OEM-`AndroidAuto` (SHA-256 `797264de…`, 482.967 B) liegt in `build-deps/oem/`.

- Die Varianten sind ARM-Blobs in C, per Patch in die Original-Datei gelinkt (`-marm`, Thumb führt zu SIGILL), mit eigenen Modulen für Fokus, Navigation, Telefon, Medien, Radio, GPS, Link, Logger und Absturzbericht.
- **RC58-AA7C (Standard):** `guidduck` wandelt nur unaufgeforderte VW-Verluste in „kurz leiser“ um (Telefon-Fix).
- **RC57-AA7B (Rückfall):** Control-Kanal-Wrapper pro AA-Sitzung (Link und Flash ab der zweiten Sitzung).
- Ältere Stufen und ihre Quellen: `rc6` bis `rc19`, `rc45`, `rc46`. Emulator-Tests (unicorn) liegen bei den Stufen.
- Der Build der Blobs braucht LLVM 18 (`clang`, `ld.lld`); die Bytes hängen von der LLVM-Version ab.

---

## HMI-Erweiterung (Java im VW-HMI)

`features/aa-hmi-ext/` ist ein gemeinsames Bundle `AAHmiExt` (ID 77), das beim HMI-Start (5 s Verzögerung) Komponenten in eigenen Threads startet. Es wird gegen die echten OEM-Klassen übersetzt (`build.sh`, `--release 8`, danach `downgrade.py` auf Klassenversion 48) und per `package.py` in die OEM-Jar eingepatcht. Der Installer legt die Erweiterung über `INSTALL_HMI_EXT` an; `boot.sh` aktualisiert sie automatisch, wenn die installierte Jar von `sizes.txt` abweicht.

| Komponente | Funktion |
|---|---|
| `aacar` | Fahrzeugwerte lesen und loggen, MFA-Seiten und Werteliste im Telefonmenü, Fahrzeugwerte für das Handy (`feed`), Lenkwinkel für Rückfahrlinien (`rvc`) |
| `aanav` | AA-Abbiegepfeile, Entfernung und Kreisverkehr im Kombi, GPS-Tempo-Vorhersage |
| `aakeys` | Tasten am Radio und Lenkrad loggen und umbelegen (RADIO → AA-Radio, MEDIA → AA-Start, langer Druck = Original) |
| `aaapp` | Brücke zur Handy-App: Werte, Reifendruck-SET, Befehle |
| `aaradio` | AA-Radio: VW-Tuner steuern (UKW, MW, direkte Frequenz, Favoriten als VW-Presets), Ansicht nicht wechseln lassen (ViewGuard) |
| `aamedia` | Medienanzeige |
| `aareboot` | Neustart aus der HMI |

Jede Komponente ist über `mods/config/schalter/HMI_OFF_<Komponente>` abschaltbar.

---

## Weitere Radio-Bausteine

| Ordner | Funktion |
|---|---|
| `features/aa-link` | App ↔ Radio durch den AA-Datenstrom: WASM-Hook `mib2link` für aa-proxy-rs und Radio-Seite (`link=1`); Dateiprotokoll INFO/READ/OPENW/WRITE/CLOSE/REMOVE/LIST/MKDIR |
| `features/aa-flash` | `delphi.sh` v2: Flash aus der App, automatischer Rückfall |
| `features/bt-audio` | Bluetooth-Telefonie Breitband (WBS/mSBC): Monitor, Trace |
| `features/bt-persist` | Bluetooth-Kopplung und WLAN-Netze nach Start ohne Karte sichern |
| `features/cpupin` | Kern-Aufteilung für fremde Prozesse (Run-Masken über `/proc/<pid>/as`) |
| `features/dcan2` | DCAN-Register lesen (`dcan2read`, nur lesend) |
| `features/chipid` | Chip-ID lesen (nur lesend) |
| `features/full-backup` | `mibdump` + `backup.sh`: FS0 und eMMC auf die Karte (nur lesend, mit Prüfung) |
| `features/ssh-dropbear` | SSH über WLAN und USB-Ethernet, flüchtig, ohne Änderung an Flash oder `/etc` |
| `features/wlan-no-ignition` | WLAN ohne Zündung (`wlanhold`, `wlanign`) |
| `app/radio/aaappd` | Dienst für die WLAN-Direktverbindung (TCP 7315, HTTP 7313) |

---

## Bauen mit GitHub Actions

Alle Workflows laufen auf `ubuntu-latest`. Gebaut wird nur auf Anweisung (`workflow_dispatch`), außer dem App-Build.

| Workflow | Auslöser | Ergebnis |
|---|---|---|
| `app-apk.yml` | Push auf `app/android/**` | baut die APK und führt JVM-Tests aus; auf `main` Release `app-v<VERSION>`, sonst Vorab-Release `app-dev`; Log und Status auf Branch `ci/app-build` |
| `build-sd.yml` | manuell, Eingaben `tag` und `kanal` | setzt MIBHMI.jar aus den Teilen zusammen und prüft den Hash, installiert die QNX-Toolchain (`libc6:i386`, `ntoarmv7-gcc 4.4.2`, immer `-marm`), baut die RC-Kette und btaudio aus Quellen, baut die HMI-Erweiterung, erzeugt ZIP und Prüfsummen und legt das Release an |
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

## Releases

| Tag-Präfix | Inhalt |
|---|---|
| `sd-<name>-<datum>` | SD-Karten-Paket als `.zip` im Kartenformat. Der Release-Text enthält `Kanal: stabil` oder `Kanal: test`. Die App listet alle `sd-*`, neueste zuerst |
| `app-v<version>` | APK. Die App aktualisiert sich darüber selbst |
| `app-dev` | Vorab-Release der Entwicklungsstände (Pre-release) |

Ein neues SD-Paket entsteht über Actions → `build-sd` → Run workflow (Tag, z. B. `sd-gesamttest-rc59-20261206`, und Kanal). Im Repo liegen keine Release-Dateien.

---

## Reverse Engineering

Das Submodul `reverse-engineering/` (Repo DelphiMIB2_ReverseEngineering) sammelt, was über Firmware und Hardware bekannt ist: Befunde nach Themen (Android Auto, Telefon, Kombi/VZE, Radio/HMI, Firmware/System, Hardware, Fahrten-Auswertungen), die Dekompilate der OEM-AndroidAuto (Disassembly, Symbole, Ghidra-Export), Werkzeuge und Notizen aus MIB2toDevUnit und mib2patch. Einstieg: `reverse-engineering/INDEX.md`.

```
git clone --recurse-submodules https://github.com/SaulGoodman1337/DelphiMIB2_AppConnectPlus
# oder nachträglich: git submodule update --init
```

---

## Regeln und Sicherheit

Vollständig in [`AGENTS.md`](AGENTS.md). Kurz:
- **AP-Schutz nie auslösen:** die in `AGENTS.md` genannten geschützten Pfade nie ändern oder überlagern; `/extbin/apps/bin/AudioManager` und `/proc/boot/ConsoleManager` nie anlegen. Sicher sind AndroidAuto, CarPlay, `iv`, `starter` und `/ramdisk`.
- Neue Funktionen sind im Gesamttest standardmäßig an und im GEM-Menü schaltbar; Logs gehen direkt auf die SD-Karte.
- Diagnose und Hardwarezugriffe sind nur lesend (Backup, Chip-ID, DCAN, OBD-Lesedienste).
- Nie in dieses Repo: Logs mit persönlichen Daten, Gerätedumps, Persistenz-Datenbanken, Secrets (aa-proxy-Export, Schlüssel, Tokens).
- Änderungen gehen als normale Commits auf `main`; SD-Paket und APK entstehen nur über Actions.
