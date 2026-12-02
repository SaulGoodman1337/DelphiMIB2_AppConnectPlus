# Feature- und Entwicklungsbacklog

Stand 29.11.2026. Jedes Issue enthält Ziel/Abnahme, Ist-Zustand, offene Aufgaben und Evidenzgrenzen. Verwandte Teilfunktionen (z.B. Layoutprofile und Insets) sind als zusammengehöriges Feature gebündelt; Cover-Art, Anzeigewechsel und LocalMedia sind separat nachverfolgbar. `planned` = geplant, `wait` = bewusst pausiert, `in-progress` = aktives Feature, `deferred` = erst nach Feature-Abnahme. Alle bleiben offen. Machbarkeitsstudien sind keine Implementierungszusage. Status bezieht sich auf diesen Stand; GitHub-Label und Issue-Verlauf sind für spätere Änderungen maßgeblich.

| Issue | Phase | Ziel | Status | Stand |
|---|---|---|---|---|
| [#6](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/6) | A1 | Fehlende Systemlibs / dynamische Abhängigkeiten | planned | 12 unaufgelöste Namen |
| [#7](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/7) | A2/A3 | Vollständiger Funktionsatlas und HMI | planned | 38 ELF / 48.269 Funktionen; Java-Auswahl vorhanden, Semantik offen |
| [#8](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/8) | A4 | QNX-SDK, ARM-/J9-Toolchain und ABI | planned | ISO vorhanden, nicht installiert/geprüft |
| [#2](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/2) | B1 | AA Cold-Boot Autoconnect | wait | spontan wieder funktionsfähig, Ursache offen |
| [#34](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/34) | B1 | AA Auto Video Focus / Anzeigewechsel | wait | OEM-Pfad belegt, tatsächlicher Anzeigewechsel separat zu verifizieren |
| [#4](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/4) | B2 | AA Medienmetadaten / Playback | wait | C++-/Java-Hostmodelle getestet; native Integration offen |
| [#9](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/9) | B2 | AA Cover-Art | wait | DSI-Schnittstelle belegt; Ressourcenzuordnung offen, abhängig von #4 |
| [#5](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/5) | B2 | AA Navigation im Kombiinstrument | in-progress | OEM-Statuspfad und Varianten belegt; Legacy-Hostmodell inkl. Freshness-Regression getestet; OEM-Producer/Ownership und Gerätevariante offen |
| [#10](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/10) | B2 | AA Phone Status | planned | Receiver vorhanden; Registrierung/Anzeige offen |
| [#11](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/11) | B2 | AA Media Browser | planned | Receiver vorhanden; Registrierung/Browser offen |
| [#12](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/12) | B2 | AA dynamische DPI/Layout/Insets/Theme | planned | statische 110 DPI; dynamische Aushandlung offen |
| [#13](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/13) | B2 | AA zusätzliche Displays | planned | ein Video-Sink nachgewiesen; zusätzliche Ziele offen |
| [#14](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/14) | B2 | Native Wireless AA | planned | Machbarkeit offen, niedrige Priorität |
| [#15](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/15) | B2 | AA Benachrichtigungen | planned | Machbarkeit offen, niedrige Priorität |
| [#36](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/36) | B2 | AA native LocalMedia-Integration | planned | Machbarkeit offen, niedrige Priorität |
| [#16](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/16) | Basis | RC6 Baseline (FPS/DPI/Credits/Dev-Bench) | planned | Offline-Kandidaten, 60 FPS Eigentümerbericht; objektive Messung offen |
| [#17](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/17) | B3 | CarPlay Protokoll-/Funktionsaudit | planned | native Exporte vorhanden, Semantik offen |
| [#18](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/18) | B3 | CarPlay 60 FPS | planned | Patch-Kandidat, tatsächliche Aushandlung offen |
| [#19](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/19) | B3 | CarPlay Autostart/Resume | planned | OEM-Pfad offen |
| [#20](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/20) | B3 | CarPlay Medienmetadaten/Playback | planned | DSI-Publisher belegt, ASL-Anbindung offen |
| [#35](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/35) | B3 | CarPlay Cover-Art | planned | DSI-Publisher belegt, ResourceLocator/Anzeige offen |
| [#21](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/21) | B3 | CarPlay Navigation im Kombiinstrument | planned | eigener Datenpfad offen |
| [#22](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/22) | B3 | CarPlay Display-Konfiguration/Input | planned | ScreenRegister belegt, Profile/weitere Ziele offen |
| [#23](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/23) | B3 | Native Wireless CarPlay | planned | Machbarkeit offen |
| [#24](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/24) | B4 | Feature-Abnahme/Release-Kandidaten | planned | Gerätetests und reproduzierbare Builds offen |
| [#25](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/25) | C1 | Profiler und Baseline-Messung | deferred | nach B4 |
| [#26](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/26) | C1 | Zero-Copy | deferred | nach B4 |
| [#27](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/27) | C1 | Hardwaredecoder / H.265/VP9/AV1 | in-progress (Eigentümer 30.11.2026) | MCP kennt nur Codec-ID 1 (H.264) und 2 (starke Evidenz MPEG-4 Part 2), kein HEVC/VP9/AV1; Fokus Zwei-Puffer-Pipeline, Host-Modell mit phasenspezifischen Timeouts getestet, OEM-Callback-Zuordnung offen |
| [#28](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/28) | C1 | Frame-Pacing/FPS | deferred | nach B4 |
| [#29](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/29) | C1 | Frame-Credits/Pufferung | deferred | nach B4 |
| [#30](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/30) | C1 | Touch-/Eingabelatenz | deferred | nach B4 |
| [#31](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/31) | C1 | Bitrate/Bildqualität | deferred | nach B4 |
| [#32](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/32) | C1 | CPU/RAM | deferred | nach B4 |
| [#33](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/33) | C1 | Audio-/Video-Sync | deferred | nach B4 |
| [#37](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/37) | B2 | AA Upgrade auf aktuelle Protokollversion | planned | OEM VersionRequest 1.3 statisch nachgewiesen; aktuellste kompatible Version und Machbarkeit offen |
| [#75](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/75) | B2 | aa-link App -> Radio ohne MITM/WASM | planned | Klartext-Frame im Durchreich-Modus; Annahme durch VW-Bibliothek statisch belegt, aa-proxy-rs-Patch und Gerätetest offen ([Analyse](analysis/aa-link-app-radio.md), Abschnitt 6a) |
| - | B2 | Navigation vom Kombi/Radio aus beenden | proposed | Daniel 2026-12-02: "Nav stoppen aus dem MFA nicht moeglich". Idee: NavFocusNotification "nativ" ans Handy, dann beendet Google Maps die Fuehrung. Nicht gebaut ([Test 15:26](test-20261202-1526-auswertung.md)) |
| - | B2 | aa-link beidseitig (Werte in AA, Logs, Configs, SD-Pakete) | testing | RC43-AA6M + Hook mib2link 0.2 + App 0.8: Wartung (Version, Logs, Settings, Schalter, ZIP flashen) und Debug (Tempolimit, Pfeile); delphi.sh v2 mit Rueckfall. Nur Emulator/Hosttest, Gerätetest offen. Fahrzeugwerte in AA noch offen ([Analyse](analysis/aa-link-bidirectional.md)) |

Aktives Feature: [#5](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/5), [Navigationsanalyse](analysis/aa-cluster-navigation.md). [Roadmap](ROADMAP.md) · [Capability-Katalog](CAPABILITIES.md). Keine Zielgeräteänderung in diesem Schritt.
