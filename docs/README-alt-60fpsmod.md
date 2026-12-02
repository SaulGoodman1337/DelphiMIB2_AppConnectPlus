# Delphi MIB2 AppConnect – Reverse Engineering & Feature Development

Zielplattform: VW MIB STD2 **Delphi 08xx**, HMI H29.319.115, QNX/ARM. Kein Preh und kein MIB2 High. Projektstand 29.11.2026.

**Aktueller Schwerpunkt: AppConnect vollständig analysieren und dokumentieren; danach Android-Auto-Autostart als erste Funktion entwickeln.** Android Auto und CarPlay werden gleichwertig betrachtet. Die weitere Performanceoptimierung folgt erst nach der Funktionsphase.

## Einstieg

- [**Gesamtübersicht**](docs/OVERVIEW.md) – alle RC-Varianten, Patches/Hooks, Befunde und welcher Branch was enthält (Stand 02.12.2026).
- [**Backlog**](docs/BACKLOG.md) – jedes Thema mit Status, Verweis und nächstem Schritt (feste Regel: alles im Repo dokumentieren).
- [Roadmap](docs/ROADMAP.md) – Prioritäten, Meilensteine, Abnahmekriterien.
- [Funktionskatalog](docs/CAPABILITIES.md) – vorhandene, fehlende oder noch nicht nachgewiesene AA-/CP-Funktionen.
- [AppConnect-Analyse](docs/analysis/README.md) – Firmware-Inventar, Dekompilierung, Bibliotheken, HMI und Abdeckung.
- [Autostart](docs/rc6-video-focus-capability-audit.md) – aktueller Befund zu Video Focus, HMI und AAWireless.
- [RC6-Builder](release/rc6/build_from_oem.py) – reproduzierbarer Offline-Build.
- [Historische Dokumentation](docs/archive/README.md) – RC1–RC5, AP Protection und Performanceforschung.

## Stand

- [Nativer Gesamtexport und HMI-Befunde](docs/analysis/native-coverage.md): 38 ELF, 45 Pfade, 48.269/48.269 erkannte Funktionen, 0 Fehler; 193 DSI-Java-Klassen disassembliert. Unbekannte/externe Funktionen und semantische Rekonstruktion separat.
- RC6: 60-FPS-Anmeldung, 110 DPI, vier Frame-Credits; OEM-Identität und separate Dev-Bench-Variante. Autostart nicht enthalten. Eigentümer meldet funktionierenden 60-FPS-Mod ohne ausgelöste AP Protection.
- CarPlay und gemeinsame Libraries: nativer Export erfolgt. Zwölf Systembibliotheksnamen unaufgelöst; beide HMI-JXE extrahiert, ROM-Klassenkonvertierung offen. Rekompilierung und vollständige semantische Dokumentation offen.
- AP Protection ist laut Eigentümer keine aktuelle Entwicklungspriorität mehr. OEM-Schutzmechanismen bleiben unverändert. Kein Eingriff in Fahrzeugfunktionen, Fahrstatus, Kamera/PDC, Prioritätsanzeigen oder Watchdog. Offline-Analyse und isolierter Prüfstand; keine eigenständige Geräteinstallation.

## Reproduktion

Die exakten OEM-Images sind im privaten Firmware-Referenzprojekt vorhanden. EXTBIN_APPS.bin hat SHA-256 `4241058e0d69dfdfaf1b0d7569b5cd42cf8db9c57037d3d6da6e3fbf91d6346c`. Das ist ein gzip-TAR, kein ausführbares Programm. AndroidAuto OEM: SHA-256 `797264def1eb4bc96d3b8adcb63d54c3344d50889f760a23e69b2bc574cb81e0`, 482.967 Bytes.

```sh
python3 tools/appconnect_inventory.py /path/EXTBIN_APPS.bin /path/new-inventory
python3 tools/decompile_appconnect.py /path/new-inventory /path/ghidra /path/new-export
```

Die Ausgaben sind statische Analyseartefakte, keine buildfähigen Quelltexte. Proprietäre Originale nicht öffentlich bereitstellen. Siehe [Arbeitsregeln](AGENTS.md). Frühere Installationsskripte sind historische Kandidaten und keine aktuelle Installationsanweisung.
