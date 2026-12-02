# AA Protokoll-Upgrade – Machbarkeit

[Issue #37](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/37) · Machbarkeitsstudie · Stand 30.11.2026, Evaluierung 6.x am 01.12.2026. Keine Implementierung, keine Änderung an Firmware oder Fahrzeug.

## Ergebnis in Kürze

- Der OEM-Receiver ist Googles GAL-Referenzstack **Version 1.3** (Build 28.06.2016). Das ist jetzt doppelt belegt: Buildpfad und Version-Request-Bytes.
- Aktuelle Telefone verhandeln bis **6.1/6.2** (Anfrage ab 1.8 → Maximum des Telefons). Bewertung siehe „Vollständige Evaluierung“: **1.7 ist der sinnvolle Zielstand, 6.x nur als einmalige Messung.**
- Öffentlich belegt: 1.6, 1.7, 5.0, 5.1, 6.0, 6.1, 6.2. Neue Funktionen schaltet das Telefon anhand der vom Headunit angefragten Version frei. Eine offizielle Liste je Version gibt es nicht.
- **Kein Go für ein vollständiges Protokoll-Upgrade oder einen neuen Receiver.** Aufwand, Zertifikats-/Identitätsbindung und fehlende Toolchain (#8) stehen in keinem Verhältnis zum Nutzen.
- **Bedingtes Go für einen schrittweisen Weg:** erst passiv messen, dann am Prüfstand eine höhere Version anfragen und unbekannte Nachrichten protokollieren, danach gezielt einzelne neue Nachrichten (zuerst Navigation, #5) auf vorhandene 1.3-Callbacks übersetzen.
- Zertifikate sind kein Treiber: das VW-Headunit-Zertifikat ist bis 2046 gültig. TLS 1.2 ist vorhanden.

## Untersuchte Dateien

Quelle: `MMC01/EXTBIN_APPS/1/default/EXTBIN_APPS.bin` (TAR/gzip) aus dem lokalen Firmwareordner des Eigentümers, nur gelesen. Einzelne Member in eine temporäre Arbeitskopie entpackt; Originalimage unverändert. Keine OEM-Programme ausgeführt.

| Member | Größe | SHA-256 |
|---|---|---|
| lib/libautoreceiver.so.1 | 1621327 | `e14aa58d7867955d968d291fd43b941223fb5072ca7184d8885ef40f2323c92d` |
| bin/AndroidAuto | 482967 | `797264def1eb4bc96d3b8adcb63d54c3344d50889f760a23e69b2bc574cb81e0` (= Atlas) |
| bin/AndroidAutoServices | 299599 | `9e190449336276486538471fd3abf0dbaab3a5776fc26e9ed71a9024d482e3f8` |
| lib/libprotobuf-lite.so.7 | 187672 | `defb440a4cccb95ee008689e3677af702105def38ebf7d135ca9b10e6041b961` |
| lib/libssl.so.2 | 453726 | `45b9aa2dcc5b4d0e193e2ad87ebb6ca3dbfedad4242c166d1a55b0a3aa315bec` |
| lib/libcrypto.so.2 | 1965829 | `877968c75eb4c6fcb8d28d8590c3b869eea24f4a12f096c6e46ecd73bc2764fe` |

libautoreceiver.so.1 ist nicht gestrippt (C++-Symbole vorhanden). NEEDED: libusbdi.so.2, libssl.so.2, libcpp.so.4, libc.so.3.

## OEM-Version (beobachtet)

1. Buildpfad-String: `.../mdf_androidauto_stack/bb_google_gal/gal_v1_3/qnx-head-unit/receiver/...`, `DESCRIPTION=GAL QNX reference implementation.`
2. `Controller::sendVersionRequest` (ELF-VA 0x74fc0, Ghidra mit Basis +0x10000: 0x84fc0) baut sechs Bytes `00 01 | 00 01 | 00 03`: Nachrichtentyp 1 (VersionRequest), Major 1, Minor 3. Unverschlüsselt gesendet.
3. `Controller::handleVersionResponse` (ELF-VA 0x74f50) liest Major (BE16, Byte 0–1), Minor (BE16, Byte 2–3) und Status (Byte 4), loggt `Phone reported version major=%hu minor=%hu` und setzt das Flag `this+0x11 = (status == 0)`. Die Telefonversion wird nur geloggt, nicht weiter geprüft. Nachgesehen per Capstone-Disassembly der Originalbytes.
4. Protobuf-Klassen (157 Nachrichtentypen, 876 `k…FieldNumber`): Navigation nur als Legacy `NavigationStatus`, `NavigationNextTurnEvent`, `NavigationNextTurnDistanceEvent`, Start/Stop. Keine Wifi-/Wireless-Klassen (0 Symbole), kein `NavigationState`/`CurrentPosition`, keine EV-/Energie-Nachrichten. Vorhanden u. a.: Media Sink/Source, MediaBrowser, MediaPlaybackStatus, PhoneStatus, Radio, Sensoren, Input, Bluetooth, GenericNotification, VendorExtension, GalVerification*.

Folgerung: Die Version 1.3 ist nicht nur eine Zahl, sondern der gesamte Nachrichten- und Feldbestand dieser Bibliothek.

## Aktueller öffentlicher Stand (nicht offiziell)

Google veröffentlicht keine Spezifikation. Quellen sind Reverse-Engineering-Projekte, Stand Oktober 2026:

- [DiAuto PR #28](https://github.com/shihabal3amri/DiAuto/pull/28) (08.10.2026): fragt 1.7 an, Rückfall auf 1.2 bei Status ≠ 0. „Ab 1.6 senden Telefone NavigationState und CurrentPosition“ (Schrittliste, Kreisverkehrsrichtung, Distanz/ETA). Test: Galaxy A55 antwortet `1.7 status=0`. Ein OnePlus 15 verweigerte die Cluster-Anzeige bei 1.2.
- [aasdk Issue #14](https://github.com/average-web-dev/aasdk/issues/14) (13.–18.10.2026): Standard auf 5.1 angehoben; aa-proxy-rs-Beispiele 1.7 → 5.1 und Headunits mit 6.0. „Welche Features jede Version freischaltet, ist nirgends dokumentiert“; das Telefon nutzt die angefragte HU-Version für Feature-Gating. Neuere Nachrichten z. B. VEHICLE_ENERGY_FORECAST (0x8008) im Navigationskanal, zusätzliche Media-IDs 32780–32789, UpdateUiConfigRequest.
- [aasdk PR #26](https://github.com/average-web-dev/aasdk/pull/26) (13.10.2026): Telefon antwortete auf eine 1.6-Anfrage mit 1.7.

Unsicherheiten: höchste derzeit von Telefonen akzeptierte Version unbekannt (mind. 6.0 belegt als Anfrage, nicht als Grenze). Pro-Version-Featureliste nur aus Mitschnitten ableitbar. Ältere Headunits (1.2/1.3) werden weiterhin bedient; neue Funktionen bleiben dann aus.

## Bewertung der Varianten

| Variante | Nutzen | Aufwand/Risiko | Urteil |
|---|---|---|---|
| A. Nur Versionsbytes 1.3 → 1.6/1.7 ändern | Telefon schickt evtl. neue Navigationsdaten | Receiver kennt die neuen Nachrichten nicht; Verhalten bei unbekannten IDs statisch nicht belegt (Ignorieren oder Kanalabbruch). Telefon könnte Fähigkeiten voraussetzen, die 1.3 nicht hat. Kein echtes Upgrade. | Nur als Prüfstands-Messvariante |
| B. Version anheben + Übersetzung einzelner neuer Nachrichten auf 1.3-Callbacks | Moderne Navigationsdaten für #5, ggf. Media | Native Erweiterung von libautoreceiver nötig, Protobuf-lite 2014/ABI libcpp.so.4, braucht #8 | **Empfohlen, schrittweise** |
| C. Neuer Receiver (z. B. aasdk-Port) | Volle aktuelle Protokollversion | Komplett neu: alle Endpoints, Video-/Audio-Pfad, DSI-Anbindung an AndroidAuto; muss OEM-Zertifikat und Schlüssel aus dem AndroidAuto-Binary weiterverwenden (Identität, rechtlich heikel); C++11+/OpenSSL-Neuportierung auf QNX 6.5; RAM/CPU unbekannt | No-Go |
| D. Wireless AA nativ | Kein Adapter mehr nötig | Receiver hat keinen Wifi-Pfad und nur USB-Transport; braucht RFCOMM-Handshake, WLAN-AP und TCP-Transport | Zukunftsthema, siehe Ausblick |

## Authentisierung und Zertifikate

- HU ist TLS-Client: `TLSv1_2_client_method`, `SSL_set_connect_state`, `SslWrapper::verifyPeer`. OpenSSL `libssl.so.2`/`libcrypto.so.2` vom 05.07.2019.
- Im AndroidAuto-Binary eingebettet (nur Metadaten hier dokumentiert, Schlüssel werden weder kopiert noch veröffentlicht): Google-Automotive-Link-Root (SHA-1, bis 05.06.2044), VW-Headunit-Zertifikat `O=Volkswagen, L=Wolfsburg`, ausgestellt von Google Automotive Link (SHA-256, gültig bis 16.12.2046), sowie ein Google-Qnx-Reference-Zertifikat (bis 2044).
- Keine öffentliche Quelle nennt geänderte TLS-/Zertifikatsanforderungen für neuere Protokollversionen. Daher: Authentisierung bleibt unverändert, kein Austausch von Zertifikaten oder Schlüsseln, `verifyPeer` nicht anfassen.

## AP Protection

- Eigentümerbefund 30.11.2026: Die gepatchten AndroidAuto-Binaries haben die AP Protection **nicht** ausgelöst. `hashes.txt` wird nur bei Firmwareupdates geprüft, und die Firmware wird nicht mehr aktualisiert.
- Statisch bestätigt in [PR #47](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/pull/47) (`ap-protection-ausloeser.md`): Der VIP prüft per CRC32 genau 11 feste Dateien (u. a. `/etc/rc`, `procman_core.cfg`, `runHMI.sh`, SystemManager). **`libautoreceiver.so.1`, AndroidAuto und der Starter stehen nicht darauf.** Ein Patch der Bibliothek, die nur im RAM liegt, berührt die Prüfung nicht.
- Unverändert bleiben trotzdem: die 11 geprüften Dateien, `hashes.txt`, Signaturen, Zertifikate/Schlüssel, `/extbin/apps/lib`.

## Ausblick: Wireless AA nativ ([#14](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/14))

Laut Eigentümer ein Zukunftsthema. Das Protokoll-Upgrade ist dafür eine Voraussetzung, nicht nur ein Nebenthema:

- Der 1.3-Receiver hat keinen Wireless-Teil (0 Wifi-Symbole) und hängt am USB-Transport (`libusbdi.so.2`). Nativer Wireless-Betrieb braucht drei neue Bausteine: Bluetooth-RFCOMM-Handshake (WifiVersion/WifiStart/WifiInfo, in aasdk und aa-proxy-rs als eigene Protos mit eigener Version), ein WLAN-Accesspoint des Radios, und einen TCP-Transport zum vorhandenen GAL-Stack statt USB.
- Firmwarehinweise auf WLAN-Hardware: io-pkt-Instanzen `/dev/d_ugzzf` und `/dev/d_carplay`, `btstart` mit `wlan0`/`wlan1`, `pf_wlan.conf`, GEM `Wifi.esd` (siehe mib2patch `docs/developer-wlan-analysis.md`). Ob das Gerät WLAN tatsächlich bestückt hat und ob 5 GHz verfügbar ist, ist offen.
- Bis dahin bleibt der AAWireless-Adapter bzw. aa-proxy der funktionierende Wireless-Weg; er spricht zum Radio weiter USB und GAL 1.3.
- Nächster Schritt dafür: WLAN-Bestückung und Treiber am Prüfstand passiv inventarisieren, dann prüfen, ob sich ein TCP-Transport in libautoreceiver einhängen lässt (Transport-Abstraktion statisch suchen).

## Konkreter Weg zu 1.6/1.7 (Stand 30.11.2026, 13 Uhr)

### Statische Befunde aus libautoreceiver.so.1 (llvm-objdump/Capstone)

| Frage | Befund | Adresse (VA = Dateioffset) |
|---|---|---|
| Wo steht die Version? | `Controller::sendVersionRequest` baut `00 01 00 01 00 03`; Minor kommt aus einem einzigen `mov r2,#3`. Ein zweites `mov r3,#3` speist nur den Logtext | 0x75004, 0x7503c |
| Was passiert mit der Antwort? | Major/Minor werden nur geloggt. Status 0 setzt `this+0x11`; ohne das Flag startet keine Authentisierung und ServiceDiscovery wird abgelehnt (-253) | 0x74f50, 0x76348, 0x76258 |
| Unbekannte Nachricht vom Telefon? | Endpoint liefert -253. `MessageRouter::routeMessage` ruft dann `sendUnexpectedMessage(channel)`: Log `Sending unexpected message on channel %d` und eine 2-Byte-Antwort `00 FF` auf diesem Kanal. **Kein Kanal- oder Sitzungsabbruch** | 0x7f874 → 0x7f780 (GOT 0x11a684) |
| Navigation-Kanal | kennt nur 0x8003, 0x8004 (NextTurn), 0x8005 (Distance); alles andere → unexpected | 0x805f4 |
| Control-Kanal | Typen 2–18 per Sprungtabelle, Rest → unexpected | 0x762e0 |
| Auflösung | `VideoSink::codecResolutionToPixels` kennt schon 1 = 800×480, 2 = **1280×720**, 3 = **1920×1080** | 0x8da54 |
| Codecs | `MediaCodecType_IsValid` 1–4 (PCM, AAC, H.264 BP, AAC-ADTS) | 0x91810 |
| VideoConfiguration-Felder | Auflösung, Framerate, Width/HeightMargin, Density, DecoderAdditionalDepth, ViewingDistance, PixelAspectRatioE4 | Symbole `k…FieldNumber` |

### Was ein Anheben bringt und was nicht

- **Video:** nichts Neues. 720p und 1080p, Margins und Density gibt es schon in 1.3. Für einen 1280×720-Test (Display-Thread) ist **kein** Protokoll-Upgrade nötig, nur ein anderer `codecResolution`-Wert im AndroidAuto-Binary und der passende Decoder-/Screen-Pfad. Eine Bitrate gibt es in keiner Version als Feld. Neuere Versionen bringen höchstens H.265/VP9 und größere Auflösungen, die dieses Radio ohnehin nicht nutzt.
- **Navigation:** Ab 1.6 schickt das Telefon NavigationState/CurrentPosition (Schrittliste, Kreisverkehr, ETA). Die würden vorerst nur „unexpected“ ausgelöst. Nutzen erst mit einem Übersetzer (#5, braucht #8). **Risiko:** Unbekannt ist, ob das Telefon bei 1.6+ die alten 0x8004/0x8005 weiterschickt. Wenn nicht, verliert der Nav-Trace seine Daten.
- **Feature-Gating:** Das Telefon kann bei höherer Version Funktionen freischalten (z. B. Cluster ab 1.6 laut DiAuto). Welche genau, zeigt nur der Test.
- **Ablehnung:** Antwortet das Telefon mit Status ≠ 0, startet keine Authentisierung und AA bleibt schwarz. Dann zurück auf 1.6 oder 1.3.

### Testweg über das SD-Image

Gebaut und unter `/mnt/project-files/proto-aa/` abgelegt (Zusatzpaket, orthogonal zu den RC-Varianten, mit dem Codec-Thread abgestimmt):

- `research/aa-protocol/patch_version.py`: erzeugt aus der OEM-Bibliothek (SHA-256 geprüft) eine 1.6- bzw. 1.7-Variante; genau 2 Bytes anders, Layout unverändert. `test_patch_version.py`: 4 Tests OK (nur 0x75004/0x7503c geändert, Disassembly baut `00 01 00 01 00 07`, falsche Eingaben abgelehnt, reproduzierbar). Die Nav-/Phone-Emulationen des Codec-Threads (`emu_rc10.py` 32 Checks, `emu_rc11.py` 42 Checks) laufen mit RC13 + 1.7-Bibliothek genauso grün wie mit der OEM-Bibliothek.
- Ergebnis-SHA-256: v7 `d43f4ac334f77a94b6be18f208ad620193f05bd8e280874a6d4d872a7035fcfe`, v6 `e278e1ffc96d090e7b934998f2af3ec5ec8260133e12f44a687cc38a32e0d397`.
- `research/aa-protocol/AndroidAuto.starter` (**v7**): Schalter `mods/AA_PROTO` (Inhalt 6 oder 7) kopiert die Bibliothek nach `/ramdisk/sdmods/lib` und setzt `LD_LIBRARY_PATH` davor, auch im procman-Neustartpfad. OEM-Rückfall lädt nie die gepatchte Bibliothek. `mock_starter_v7.sh`: 9 Fälle OK (inkl. Windows-Zeilenende, falsche Größe, ohne ENABLE_AA). Nicht auf QNX ausgeführt; dass ldqnx `LD_LIBRARY_PATH` vor `/extbin/apps/lib` auswertet, zeigt erst `pidin mem` am Gerät.
- Messpunkte am Prüfstand: `Phone reported version`, Anzahl `Sending unexpected message on channel N`, alte Abbiegehinweise in `nav.log`, H.264-Trace aus RC18 im Vergleich zu 1.3.

### Erster Gerätebefund (30.11.2026, Eigentümer, RC19-ZeroCopy copy=4 + Proto 1.7)

- Belegt: `Starting link, car major=1 minor=7` (HU-Seite) und `Phone reported version major=1 minor=7`; `LD_LIBRARY_PATH` des AA-Prozesses beginnt mit `/ramdisk/sdmods/lib`. Das Telefon akzeptiert 1.7 (Status 0), Video läuft.
- Hinweis: `Phone reported version … minor=7` kam auch schon mit der OEM-Anfrage 1.3. Das ist die Telefonversion, kein Beleg für den Patch.
- Keine einzige Meldung `Sending unexpected message` in der Sitzung. Das Telefon hat also nichts geschickt, was 1.3 nicht kennt (Navigation ohne aktive Route, deshalb nur `N start sent`).
- Absturz nach Mikrofon-Freigabe: `signal 11 … ip 0x105c280` im AndroidAuto-Prozess. Die Adresse liegt in `libc.so.3` (ab 0x1000000), nicht in libautoreceiver (ab 0x78100000). MicrophoneRequest (0x8005 auf dem Mikrofonkanal, `AudioSource::handleMicrophoneRequest` 0x6f670) ist eine 1.3-Nachricht. Zweiter Verdacht laut Codec-Thread: Zero-Copy-Rückbau bei Sitzungsende (RC19, copy=4, am Gerät neu). A/B-Tests (copy=4 ohne `AA_PROTO`, copy=3 mit `AA_PROTO`) laufen.

### Zweiter Gerätebefund (30.11.2026, 14:35, RC21 + lib v2 + Nav-Wrapper)

- Unter 1.7 schickt das Telefon auf dem Nav-Kanal etwa 1 Hz **0x8006** (ca. 62 Byte, Protobuf mit Straßen-/Richtungstext) und **0x8007** (ca. 33 Byte, Distanz und ETA als Text). Das passt zu NavigationState/CurrentPosition. Die 1.3-Bibliothek kennt beide nicht; der Wrapper loggt sie als `U type=… hex=…` und quittiert.
- Kein `Sending unexpected message` mehr, trotzdem nach 112 s wieder SIGSEGV in libc `memset` (tid 12). Der unexpected-Pfad war also nicht die Ursache. Drei Abstürze, alle nur mit 1.7. In libautoreceiver ruft nur Protobuf-Code mit festen Größen `memset` auf, die Stelle liegt vermutlich im AndroidAuto-Binary oder einer anderen Bibliothek, oder es ist eine frühere Heap-Beschädigung.
- 1.7 bleibt aus. Nächster Schritt: Core-Dump mit `/extbin/apps/usr/bin/dumper` (in der Firmware vorhanden) für einen Backtrace.

## Vollständige Evaluierung bis zur neuesten Version 6.x (Stand 01.12.2026)

### Was „neuestes Protokoll“ heute heißt
- Telefone (Android Auto 17.5 bis 18.2) antworten auf jede Anfrage bis **1.7** mit 1.7 und auf jede höhere Anfrage (ab 1.8) mit ihrem **Maximum: 6.1, ab AA 18.1 auch 6.2**. Ältere Apps liefern 5.0 (AA 14/15) bzw. 6.0 (AA 16 bis 17.2). Status ist immer SUCCESS. Die Version ist eine Obergrenze, die das Telefon selbst festlegt ([open-headunit PR #1220](https://github.com/andreknieriem/open-headunit/pull/1220), Messtabelle dort).
- Das Telefon schaltet Funktionen anhand der vom Headunit **angefragten** Version frei (CarInfo-/PDK-Gating laut aa-proxy-rs, zitiert in [aasdk #14](https://github.com/average-web-dev/aasdk/issues/14)). Welche Funktion an welcher Version hängt, ist nirgends dokumentiert ([aasdk #14](https://github.com/average-web-dev/aasdk/issues/14): „has to come from captures“).
- Es gibt keinen zusätzlichen Auth- oder Zertifikatsschritt. Unser VW-Zertifikat reicht auch für 6.x.

### Funktionsinventar: was neuere Versionen können, unsere 1.3-Lib/1.7 nicht
Quellen: [aasdk #14](https://github.com/average-web-dev/aasdk/issues/14), [#32](https://github.com/average-web-dev/aasdk/issues/32) (Abgleich mit open-android-auto), [#11](https://github.com/average-web-dev/aasdk/issues/11), [PR #22](https://github.com/average-web-dev/aasdk/pull/22), [PR #30](https://github.com/average-web-dev/aasdk/pull/30), [open-headunit PR #1220](https://github.com/andreknieriem/open-headunit/pull/1220). „Beobachtet“ = an einem echten Telefon gesehen, „Definition“ = nur Proto, Laufzeit unbelegt. „In Lib“ = Symbol in unserer libautoreceiver 1.3 vorhanden.

| Funktion | Kanal / ID | Status | In Lib | Nutzen hier | Hürde |
|---|---|---|---|---|---|
| **Radio v2**: Sender des Autos in AA, Senderliste, Favoriten (Herz), Tippen zum Umschalten, Suchlauf, Stumm | Radio 0x801A–0x8023 | beobachtet (AA ≥ 16.2) | nur Radio v1 (RadioEndpoint, von VW nie angemeldet) | hoch: Radio bedienen ohne AA zu verlassen | hoch: v2-Nachrichten selbst bauen + VW-Tuner anbinden. Erst prüfen, ob v1 schon unter 1.7 genutzt wird |
| **UI-Konfiguration**: Ränder, sichere Fläche, Elemente ausblenden, Größe, Uhr/Akku/Empfang; Laufzeit-Update | VideoConfiguration Feld 11 (+5–8), 0x8011/0x8012 | Definition, in open-headunit bei 6.1 genutzt | nein | mittel: Layout passend zum 800x480 und zur VW-Leiste | mittel: Feld in der ServiceDiscovery-Antwort ergänzen (Hook wie cfg_video) |
| **Ansagen in 48 kHz** statt 16 kHz | Audio, Ansagekanal | in open-headunit bei 1.6/6.1 | nein (bietet nur 16 kHz an) | mittel: klarere Navi-Ansagen | mittel: Angebot erweitern, VW-Audiopfad für 48 kHz prüfen |
| **Touch abbrechen** (CANCEL/OUTSIDE) | Input, PointerAction 3/4 | Definition | nein (nur 0–2) | klein–mittel: keine „hängenden“ Touches, wenn VW-Popups dazwischenfunken (#30) | klein |
| Material-You-Farben | MediaSinkService Feld 9 | Definition | nein | Kosmetik | klein |
| Fahrzeugsteuerung (Car Properties, z. B. Klima) | CarControlService Feld 15 | Definition, keine Property-IDs bekannt | nein | potenziell hoch | sehr hoch: Klima läuft über BAP/CAN, Protokoll unbelegt |
| Lokale Medien des Autos in AA (USB/SD) | Felder 16–18 | Definition | nein | mittel | hoch |
| Overlay/kritische Hinweise | 0x800D–0x800F, 0x8015 | Definition | nein | unklar | unklar |
| Medien-Start-Optionen, ACK-los, Statistik, MediaOptions | Start.options, 0x8013, 0x8014 | in open-headunit bei 6.1 | nein | weniger Overhead | **Risiko**: dort nur 12–24 fps im ACK-losen Modus |
| Video-Fokusgrund, Farbschema, session_type | VideoFocusReason 3/4, Start Feld 3 | Definition | nein | klein | klein |
| BatteryStatus, Trennungsgrund POWER_DOWN | Steuerkanal Typ 23, ByeBye 7 | beobachtet/Definition | nein | klein: sauberes Trennen bei Zündung aus | klein |
| Energieprognose, Ladestationen, EV-Sensoren, Anhängerdaten | Nav 0x8008, Sensoren 23–26 | 0x8008 beobachtet bei 6.1 | nein | keiner (Verbrenner), Anhänger marginal | – |
| Funktionsfreigaben im Telefon nach angefragter Version (CarInfo/PDK) | – | belegt, aber undokumentiert | – | unbekannt | nur per Messung |
| Neues Nav-Format (Straße, Distanz, ETA) | Nav 0x8006/0x8007 | beobachtet | nein | hoch | **schon mit 1.7 da**, kein 6.x nötig |
| H.265/VP9/AV1, kabellos | – | – | – | keiner | IVA-HD nur H.264; kabellos verworfen (#14) |

Wichtig: Fast keine dieser Funktionen kommt allein durch die höhere Versionsnummer. Der Headunit muss den Dienst bzw. das Feld in der ServiceDiscovery anmelden und die Nachrichten selbst verarbeiten. Die 1.3-Lib kennt keine davon außer Radio v1. Jede Funktion ist also ein eigenes Modul wie Medien und Nav (RC20/RC21). Die Version ist nötig, damit das Telefon sie freischaltet. Welche Version welche Funktion braucht, ist nicht dokumentiert.

### Technischer Stand bei uns
- `Controller::handleVersionResponse` (0x74f50) prüft **keine** Major-Version. Es wertet nur das Statusbyte aus. Ein 6.x-Telefon wird also angenommen.
- Eine 6.1-Anfrage braucht nur drei umgestellte Befehle in `sendVersionRequest`. `patch_version.py` kann das jetzt (`patch_version.py <OEM-lib> 6.1 <out>`): Puffer `00 01 00 06 00 01`, das Layout bleibt gleich, Test im Hosttest mit Capstone. Ausgabe lib v61, SHA-256 `523b0c9a…a2ec`.
- Die 1.7-Abstürze traten alle mit copy=4 auf. RC24-FocusFix hat seitdem einen memset-SIGSEGV unter Zero-Copy behoben. 1.7 ist deshalb neu zu bewerten, bevor man höher geht.

### Urteil (überarbeitet)
- Neuere Versionen bringen echte Funktionen. Für dieses Auto sind das vor allem **Radio in AA, UI-Ränder/sichere Fläche, 48-kHz-Ansagen und sauberer Touch-Abbruch**. Fahrzeugsteuerung wäre der große, aber teure Brocken.
- Der Haken ist nicht die Versionsnummer, sondern die 1.3-Lib. Jede Funktion muss als eigenes Modul nachgebaut werden. Das ist machbar (siehe Medien/Nav), aber pro Funktion Arbeit.
- Echte Nachteile von 6.x: mögliches fps-Problem durch ACK-losen Videomodus, widersprüchliche Proto-Definitionen (Mitschnitte nötig), unbekannte versionsabhängige Freischaltungen.
- Deshalb zuerst messen (lib v61), dann je Funktion entscheiden. 1.7 bleibt der stabile Standard, bis 6.1 am Gerät ohne fps-Verlust läuft.

### Empfohlene Reihenfolge
1. 1.7 erneut testen mit RC24 oder höher (copy=3, danach copy=4). Bleibt es stabil, wird 1.7 der Standard für Nav-Varianten.
2. 6.1 einmal messen: eine AA-Sitzung mit Musik, Navigation, Radio-Tab und Telefonat, danach profile.log (fps!), nav.log, media.log und Systemlog auswerten.
3. Reihenfolge der Module nach Nutzen/Aufwand: Touch-CANCEL, UI-Ränder, 48-kHz-Ansagen, Radio (zuerst v1-Test, dann v2), danach ggf. Fahrzeugsteuerung.

## Empfohlener Migrationsplan

1. **Passiv messen (sofort, ohne Patch):** beim normalen AA-Start am Prüfstand die OEM-Logzeile `Phone reported version major=… minor=…` aus dem Systemlog lesen. Liefert die Telefonantwort auf 1.3 mit aktuellen und älteren Telefonen.
2. **Prüfstands-Messvariante (nach Freigabe):** isolierte Kopie von libautoreceiver mit Anfrage 1.6 bzw. 1.7, nur volatil, plus Logging aller empfangenen Kanal/Message-IDs. Ziel: welche neuen Nachrichten kommen, wie reagiert der 1.3-Receiver darauf, bleibt die Session stabil. Sofortiger Rückfall auf OEM durch Neustart ohne SD.
3. **Offline-Testvektoren:** NavigationState/CurrentPosition-Protobufs aus öffentlichen Protos (aasdk/aa-proxy-rs, mit Commit) als Hosttests, Abbildung auf `NavigationNextTurnEvent`/`DistanceEvent`-Callbacks (#5).
4. **Native Übersetzung** einzelner Nachrichten erst mit QNX-SDP-6.5-Toolchain (#8) und ABI-Check gegen libcpp.so.4/libprotobuf-lite.so.7.
5. **Go/No-Go je Capability** nach Prüfstand; nur tatsächlich implementierte Fähigkeiten ankündigen.

## Offene Punkte

- Verhalten von `ProtocolEndpointBase::routeMessage`/Endpoints bei unbekannten Message-IDs (statisch noch nicht nachverfolgt).
- Exakte Message-IDs von NavigationState/CurrentPosition aus einer versionierten Proto-Quelle festhalten.
- ~~Ob der 1.3-Receiver bei Telefonantwort > 1.3 weiterläuft~~: am Gerät mit 1.7 belegt; `handleVersionResponse` prüft keine Major-Version.
- Welche Funktionen das Telefon ab 5.x/6.x anhand der angefragten Version freischaltet (nur per Messung, lib v61).
