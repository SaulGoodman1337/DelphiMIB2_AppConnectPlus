# AppConnect Analyse – Einstieg und Abdeckung

## Umfang

Firmware Delphi 08xx, EXTBIN_APPS sowie STDF/STDB und weitere Komponenten, soweit für AppConnect und dessen Laufzeitabhängigkeiten erforderlich. Keine Analyse von Bootloader/Flash als Voraussetzung für Funktionsentwicklung. EXTBIN ist ein gzip-TAR. Die HMI kann Java/J9-JXE und native ELF-Komponenten enthalten; JXE ist nicht automatisch als normale Java-JAR dekompilierbar.

## Vorhandene Befunde

- [Nativer Gesamtexport, Receiver-Endpunkte, HMI und Autostart-Evidenz](native-coverage.md): 38 ELF, 48.269 erkannte Funktionen vollständig exportiert, 193 Java-Klassen disassembliert; beide JXE aus IFS gewonnen.

- [AndroidAuto OEM Atlas](../../research/androidauto-oem/README-DE.md), [Ghidra-Export](../../research/androidauto-oem/ghidra-output/coverage.txt): 2214 erkannte, 2214 dekompilierte, 0 fehlgeschlagene Funktionen. Externe und nicht erkannte Funktionen ausgeschlossen.
- [AA Funktions-/Patchatlas](../../research/androidauto-oem/10-patch-atlas.md)
- [Autostart Startservice](../rc6-autostart-research.md) und [Video-Focus-/HMI-Pfad](../rc6-video-focus-capability-audit.md)
- [Funktionskatalog](../CAPABILITIES.md)

## Reproduzierbare Analyse

1. `tools/appconnect_inventory.py`: prüft EXTBIN-SHA256, inventarisiert TAR-Mitglieder und alle ELF, erfasst DT_NEEDED/SONAME, sucht AppConnect-Wurzeln, traversiert direkte/transitive Abhängigkeiten, markiert fehlende und mehrdeutige Auflösungen und HMI-Kandidaten.
2. `tools/decompile_appconnect.py`: verifiziert alle ausgewählten ELF-Hashes, importiert jede Datei getrennt in Ghidra, exportiert erkannte Funktionen und deren Pseudocode sowie Fehler-/Laufstatus. Kein OEM-Code wird ausgeführt.
3. Weitere Image-/HMI-Analyse: fehlende Abhängigkeiten zuordnen; dlopen-/Plug-in-Pfade und Java/JXE erfassen. Xref-/Funktionsatlas für 38 native ELF liegt lokal vor; semantische Dokumentation folgt je Modul.
4. Rekompilierung erst nach buildfähiger Rekonstruktion und passendem QNX SDK; symbolische Pseudocode-Ausgabe ist keine Bibliothek.

Ausgaben können groß sein; private lokale Artefakte vorziehen, keine OEM-Rohdaten öffentlich publizieren. Jeder unvollständige Export muss klar gekennzeichnet sein.

- [Analysearchive und SHA-256](ARCHIVE.md)

- [Java-HMI: Reconnect, StartService und Auto Video Focus](hmi-autostart.md) – 24.735 ROM-Klassen konvertiert, 470 relevante Bytecode-Exporte; OEM-Autostartpfad statisch nachgewiesen.

- [AA Medienmetadaten und Playback-Status](aa-media-metadata.md) – erster B2-Funktionspfad.
- [QNX SDP 6.5.0 – Toolchain-Plan](qnx-sdk.md).

- [OEM-Medienmodell und Java-HMI-Adapter](aa-media-hmi.md) – OEM-List/Property-Pfad, Source-Ownership und compile-only Typprüfung.

- [AA Cluster-Navigation](aa-cluster-navigation.md): 770 zusätzliche ausgewählte Navigationsklassen, Receiver- und OEM-BAP-Pfad, offene Integration.

- [ALPS-UGZZF-Modulfirmware: Mod-Analyse (RFCOMM, Performance, 5 GHz)](bt-wlan-modulfirmware-mods.md): D409/X101B (läuft) vs. C300/X1A1A (PC) sind verschiedene HW-Varianten; BT-Stack + WLAN-SME im SH-2A-Modul; 5-GHz-Kanaltabelle in FW, aber HW/Antenne dagegen; Flash per BTUpdate RSA-signiert. Empfehlung: nur WBS/Codec host-seitig lohnt, kein Modul-Flash.

- [ALPS-Modul: Patch- & Flash-Plan (Experiment)](bt-modul-flash-plan.md): Signatur ist Host-Gate (BTUpdate/metainfo2), Modul prüft offenbar nicht → eigener Flasher umgeht sie ohne Schlüssel und ohne AP-Eingriff. Zweistufiger Loader (ctrl+fwdl im RAM, nur App in Flash) → App-Flash rettbar via Stock-D409. Stufiger Go/No-Go-Plan; Gerät erst nach Daniels Freigabe des genauen Inhalts.
