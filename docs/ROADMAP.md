# Roadmap – AppConnect Delphi 08xx

Eigentümerentscheidung 29.11.2026: Funktionalität vor weiterer Performance. AP Protection aus dem aktiven Entwicklungsfokus genommen; historische Testergebnisse bleiben erhalten. Keine Änderung der Schutzmechanismen.

| Phase | Aufgabe | Abnahmekriterium | Status |
|---|---|---|---|
| A1 | Firmware- und Komponenten-Inventar | Hash-locked Images, alle AppConnect-Wurzeln, ELF/JAR/JXE, DT_NEEDED, direkte/transitive Abhängigkeiten, nicht auflösbare Verweise | EXTBIN inventarisiert, STDF/STDB und HMI-IFS extrahiert; Systemlibs offen |
| A2 | AndroidAuto, CarPlay, gemeinsame Bibliotheken dekompilieren | pro Binary Funktionsliste, Pseudocode, Imports/Exports, Xrefs, Abdeckungsbericht und Fehlerliste | 38 ELF / 48.269 Funktionen exportiert; externe und dynamische Abhängigkeiten offen |
| A3 | HMI/AppConnect-Schicht | Session-/Focus-Consumer, Event-IDs, Objekt-/Callback-ABI, Start/Stop, Gerätezustände; Java/JXE getrennt | 2 JXE: 24.735 Klassen konvertiert, 470 AppConnect-Klassen disassembliert; finale UI-Transitions offen |
| A4 | Semantische Dokumentation und reproduzierbare Builds | Modulatlas mit Funktionsbeschreibungen, Datenfluss/Sequenzen; QNX-SDK, rekonstruiertes buildfähiges Source, ABI- und Symbolvergleich | SDP 6.5.0 GA geprüft (GCC 4.4.2, OEM libcpp/libstdc++ byte-identisch, Probes PASS); Buildweg `tools/qnx_cc.py` (GNU-Treiber mit qcc-Profil-Flags) – [Issue #8](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/8) |
| B1 | Android Auto Autostart | normaler autorisierter Session-Start, Telefonpräferenz/Focus, einmaliger HMI-Wechsel; USB/AAWireless/aa-proxy, Consent und Prioritätsanzeigen unverändert | WAIT – [Issue #2](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/2); Autoconnect aktuell USB und aa-proxy funktionsfähig, kein Fix |
| B2 | Weitere AA-Funktionen | priorisierte Lücken aus Funktionskatalog implementieren und am Prüfstand prüfen | Medienmetadaten WAIT – [Issue #4](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/4); Hostmodell/Java-Adapter geprüft, Receiver/ASL-Anbindung offen. NavigationStatus aktiv – [Issue #5](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/5) |
| B3 | CarPlay Feature-Parität | eigene Protokoll-/HMI-Funktionen, Auto-Launch und geeignete Erweiterungen; separate Tests | offen |
| B4 | Feature-Abnahme | Eigentümer bestätigt gewünschte Funktionen, reproduzierbare Kandidaten, Vergleich zu OEM, manuelle Rückkehr/Disconnect/Recovery | offen |
| C1 | Performanceoptimierung | Profiling, tatsächliche FPS, Frame-Pacing, Decoder/Zero-Copy, Credits, Latenz, Bitrate, Audio/Video-Sync; erst nach B4 | zurückgestellt |

## Definition „vollständig“

Alle in der definierten Firmware-Version erreichbaren AppConnect-Binaries und Libraries erhalten eine Inventarzeile, Hash, Export-/Import-Liste, erkannte Funktionen mit Erfolgsquote und Status semantischer Dokumentation. Indirekte/dynamische Loads, externe Systemlibs und fehlende Images separat ausweisen. Für unbekannte Funktionsgrenzen, Thunks und Datenbereiche gibt es keine fiktive Abdeckung. Vollständigkeit des automatischen Ghidra-Exports bedeutet nicht vollständiges Verständnis oder Wiederherstellung des OEM-Quelltexts.

## B1 Autostart: pausiert (WAIT)

Wiederaufnahme bei erneutem Fehler; keine Änderung auf Verdacht. Featureentwicklung B2 parallel fortsetzen.

### Bei Wiederaufnahme

- HMI/AppConnect-Consumer von AA-Event 0x1747 und Start-Event 0x1752 identifizieren; Startobjekt/ABI nachvollziehen.
- Session-Start und Sichtbarkeitswechsel getrennt behandeln. Telefon-VideoFocusRequest, Reason, Antwort und HMI-Freigabe passiv korrelieren. Vergleich mit AAWireless Auto Video Focus, aa-proxy, direktem USB.
- Erst nach Rekonstruktion des normalen OEM-Aufrufs einen einmaligen Autostart je autorisierter Verbindung implementieren. Keine erzwungene Fokus- oder Prioritätsänderung. Manuelles Verlassen und erneute Verbindung getrennt behandeln.
- Regression: kein AA-Gerät, initiale Zustimmung, Mehrfachereignisse, aktives CP/AA, Disconnect, OEM-Menü, Kamera/PDC, Audio, Anruf, Start mit bereits verbundenem Gerät.

## B2 – aktuelle Reihenfolge

1. Medienmetadaten und Playback-Status: WAIT ([Issue #4](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/4)); bei Wiederaufnahme Receiver-Registrierung/Callback-ABI und DSI-/ASL-Integration rekonstruieren, Titel/Interpret/Album zuerst; Cover-Art separat prüfen.
2. NavigationStatus: aktiv ([Issue #5](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/5)); OEM-BAP-Lesepfad und getrennte AA-Guidance-Verwaltung identifiziert; Legacy C++98 Host-Prototyp/Tests bestanden. Native DSI-/HMI-Integration offen.
3. PhoneStatus, MediaBrowser und weitere Funktionen nach tatsächlichem Protokollsupport.
4. CarPlay-Analyse und Feature-Parität; weitere Performance erst nach Feature-Abnahme.

Build-Voraussetzung: `qnxsdp-6.5.0-201007091524-dvd.iso` (SHA-256 030b3e69…3081) am 30.11.2026 statisch geprüft: Toolchain und C/C++-Runtime passen zur OEM-ABI; libscreen-Header und OEM-OpenSSL fehlen im SDK. Buildweg: `tools/qnx_cc.py` (Eigentümerentscheidung, qcc nicht erforderlich). [SDK-Check](analysis/qnx-sdk.md).

## Issue-Backlog

[Alle 35 Feature-/Entwicklungsissues mit aktuellem Status und Abnahmekriterien](FEATURE-BACKLOG.md). Navigation ist aktiv; Autoconnect, Auto Video Focus, Medienmetadaten und Cover-Art bleiben WAIT. Performance erst nach B4. Weitere Machbarkeitsstudien sind keine Zusage der Umsetzbarkeit.

## Protokoll-Upgrade (Machbarkeitsstudie)
[Issue #37](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/37): aktuellste nachweisbare AA-Protokollversion, VersionNegotiation, Discovery und Endpoint-Schemas mit OEM-Receiver vergleichen; ABI, SDK und Ressourcen prüfen; kompatible Erweiterung, Übersetzung oder Neuimplementierung als Alternativen bewerten. Status planned, Navigation bleibt aktiv. Kein Versionsnummer-Patch als vermeintliches Upgrade.

AA Navigation (#5): OEM InfoStates (Smartphone-Guidance-Status) vorhanden, aber keine AA-Manövergetter; NAR-NoNavi-Factory ohne entsprechende Stages. 119 Guidance-Klassen exportiert (67 neue), Legacy-Wire-Feldnamen aus OEM-Symbolwerten bestätigt, Freshness-Hosttests bestanden. Gerätevariante/Producer/Ownership/QNX-Integration offen.
