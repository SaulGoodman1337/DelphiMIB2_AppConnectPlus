# AppConnect Funktionskatalog (AA + CarPlay)

Stand 29.11.2026. **Belegt** = statische OEM-Evidenz, nicht zwingend Laufzeitmessung. **Offen** = nicht nachgewiesen, keinesfalls als definitiv nicht unterstützt interpretieren. Native Receiver-Library und DSI-Interfaces analysiert; ASL-Klassenkörper und Laufzeitaktivierung offen.

## Android Auto

| Funktion | Delphi-Befund | Priorität |
|---|---|---|
| Session/USB AOA | Belegt; Server-Startservice separat | B1 |
| Auto-Launch / Video Focus | Mode 1/2, OEM-GEM-Option und ASL-Callback belegt; Wirkung und HMI-Reaktion offen | B1 |
| Video 60 FPS / Density / Frame-Credits | 60/110/4 RC6-Kandidat; Eigentümer meldet frühere 60 FPS positiv | Basis |
| H.264 Video / Audio Media / Audio Guidance / Mikrofon | Endpunkte belegt | Basis |
| Touch/Keys/Rotary, Sensoren, Bluetooth, Vendor Extension | Endpunkte belegt | Basis |
| Audio-/Navigation-Focus | Imports belegt; nicht identisch mit Status-/Metadata-Kanal | Basis |
| NavigationStatus / Abbiegehinweise | Receiver-Endpoint und DSI-Turn/Distance belegt; Session-Registrierung offen | B2 hoch |
| MediaPlaybackStatus / Metadata | Receiver-Endpoint, DSI-NowPlaying und CoverArt belegt; Session-Registrierung offen | B2 hoch |
| MediaBrowser | Receiver-Endpoint belegt; Session-Registrierung offen | B2 mittel |
| PhoneStatus | Receiver-Endpoint belegt; Session-Registrierung offen; Bluetooth vorhanden | B2 mittel |
| Mehrere Displays / Kombiinstrument | Ein Video-Sink nachgewiesen; zusätzliche Ziele offen | B2 mittel |
| Dynamische Layouts, Insets, Themes, Profile | Konfigurations-API vorhanden; moderne dynamische Handler offen | B2 mittel |
| H.265/VP9/AV1 | H.264 belegt; zusätzliche Codecs offen | C / niedrig |
| Native Wireless AA | USB/AOA belegt; nativer WiFi-Transport offen | B2 niedrig |
| Notifications, Radio/LocalMedia | Offen; Datenschutz und OEM-Regeln berücksichtigen | B2 niedrig |

## CarPlay

| Funktion | Delphi-Befund | Priorität |
|---|---|---|
| Session, iAP2/USB-Transport | Native Exporte vorhanden, iAP2/Session-Schnittstellen belegt; semantische HMI-Analyse offen | A2/A3 |
| Video maxFPS | Original-Literal 30, Kandidat 60 bei Datei-Offset 0x33628; frühere statische Evidenz | Basis |
| Auto-Launch / Session Resume | Offen; eigener Protokoll-/HMI-Pfad | B3 |
| Media/Audio/Navigation-Metadaten | NowPlaying/PPS und iAP2-CoverArt statisch belegt; Navigation und HMI-Aktivierung offen | B3 |
| Mehrere Displays, Layout, Touch, Eingabemodi | Offen | B3 |
| Native Wireless CarPlay, weitere Codecs/Services | Offen | B3 / C |

Ausführliche AA-Quellen und genaue Focus-Adressen: [RC6 Capability Audit](rc6-video-focus-capability-audit.md). CarPlay-60-FPS-Evidenz: [historischer Ausgangsbericht](archive/README-original.md). CP-Katalog wird aus dessen eigener Dekompilierung erweitert, nicht von AA abgeleitet. Keine Funktion im ServiceDiscoveryResponse anbieten, die tatsächlich nicht implementiert ist.

[Neue Evidenz, Adressen und native Abdeckung](analysis/native-coverage.md).

## Java-HMI-Nachtrag
NowPlaying, PlaybackState, Playposition, CoverArt, NavigationNextTurnEvent/Distance, CallState und TelephonyState: AndroidAutoTarget implementiert nur Trace-Logging; keine Nutzdatenverarbeitung in diesen Callbacks. OEM Reconnect und telefoninitiierter Contextswitch sind vorhanden. Details: [HMI-Autostart](analysis/hmi-autostart.md).

## Entwicklungsstatus
Cold-Boot Autoconnect: WAIT ([Issue #2](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/2)). B2.1 Medienmetadaten/Playback-Status: WAIT ([Issue #4](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/4)); NavigationStatus aktiv (#5). SDK 6.5.0 laut Eigentümer vorhanden, noch ungetestet.

B2.1: OEM AA HMI abonniert DSI-Attribute 3/4/5 nicht; 6 ist abonniert, aber Callback nur Trace. CarPlayServices-Producer für Attribute 3–6 statisch identifiziert, HMI-Nutzung offen. AA C++98 Host-Metadatenmodell getestet; keine Geräteintegration. Dauer-Feld im AA-Wire-Schema nicht belegt.

Medienmetadaten und Cover-Art pausiert auf Eigentümerwunsch; Wiederaufnahme über [Issue #4](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/4).

## Issue-Index und Navigation
[Feature-Backlog](FEATURE-BACKLOG.md) enthält alle Issues mit Ziel/Status. [Cluster-Navigation](analysis/aa-cluster-navigation.md): OEM NavigationStatusEndpoint/DSI/BAP-NAVSD-Consumer belegt, Producer/Ownership offen, kein Patch.

Protokollversion: OEM Controller::sendVersionRequest (Ghidra 0x84fc0) sendet 00 01 00 01 00 03 und loggt Version 1.3; tatsächliche Aushandlung mit aktuellem Telefon offen. [Upgrade-Machbarkeitsstudie #37](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/37).

AA Navigation (#5): Legacy-Wire-Schema statisch rekonstruiert, isoliertes C++98 Preview-Modell mit ASan/UBSan getestet; keine OEM-Publikation oder Geräteintegration. Separate OEM AA-Guidance-Verwaltung nachgewiesen; CP-/AA-Status nicht verwechseln. Protokoll-Upgrade #37 geplant.

AA Navigation (#5): OEM InfoStates (Smartphone-Guidance-Status) vorhanden, aber keine AA-Manövergetter; NAR-NoNavi-Factory ohne entsprechende Stages. 119 Guidance-Klassen exportiert (67 neue), Legacy-Wire-Feldnamen aus OEM-Symbolwerten bestätigt, Freshness-Hosttests bestanden. Gerätevariante/Producer/Ownership/QNX-Integration offen.
