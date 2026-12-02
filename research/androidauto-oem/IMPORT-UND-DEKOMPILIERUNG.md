# Vollständiger AndroidAuto-Atlas und Ghidra-Export

Stand 2026-11-29. Nur Offline-Analyse; keine OEM-Dateiänderung, kein neuer Patch, keine Geräteaktion. RC5 läuft laut Eigentümer derzeit im Vergleich AAWireless gegenüber direktem USB; Ergebnis noch offen. P0 bleibt unverändert.

## Archiv verifiziert

OEM AndroidAuto SHA-256 797264def1eb4bc96d3b8adcb63d54c3344d50889f760a23e69b2bc574cb81e0.
Originales AndroidAuto_Delphi08xx_Binary_Atlas.zip SHA-256 9a838bfe734b7a99f1d99ffe2073ec2cd218004fc7c939ce039bbd0966f304c2. Alle elf Dateihashes des Originalatlas erneut mit sha256sum -c geprüft (PASS). ZIP enthält die vollständige lineare Disassembly, ELF-Metadaten, Symbolinventare, Strings, Sektionshex, direkten Aufrufindex, heuristische Funktionseinstiege, Quellpfadhinweise und zwei Dokumentationen. Kein vollständiger Callgraph oder ursprünglicher Quellcode.

Zusätzlich erzeugtes AndroidAuto_Atlas_Git_Import.zip (1323923 Bytes, SHA-256 b4e492e4d73d50f5ddc3fabe24f549ff6d23cc91c2d05135db8a09bfdfc380f6) enthält alle zwölf Dateien einschließlich SHA256SUMS.txt bereits in der Zielstruktur research/androidauto-oem/. Alle Einträge bytegleich zum Original-ZIP, ZIP-CRC bestanden.

## Import
Im autorisierten lokalen Clone dieses privaten Repositories, aus dem Repository-Wurzelverzeichnis:
```sh
python tools/import_androidauto_atlas.py /path/to/AndroidAuto_Delphi08xx_Binary_Atlas.zip .
git add research/androidauto-oem
git commit -m "Import complete verified AndroidAuto OEM atlas"
git push origin main
```
Alternativ das neue Git-Import-ZIP in die Wurzel entpacken; vorhandene Dateien vor Überschreiben prüfen. Importer prüft das exakte Archiv, jede Datei, verweigert widersprüchliche vorhandene Inhalte und nimmt keine Git-Schreibaktionen vor. Lokal mit dem Originalarchiv zweimal erfolgreich ausgeführt, Konfliktfall korrekt abgelehnt. Der vollständige Atlas ist in dieser Sitzung nicht direkt aus dem lokalen Dateispeicher über die GitHub-Verbindung übertragbar. Nicht behaupten, dass alle Rohdateien bereits committed sind.

## Ghidra-Export
Java 21 vorhanden; Ghidra, radare2 und angr nicht installiert. Netzwerkprüfung zum Ghidra-Download scheiterte (DNS); pip index für angr lieferte keinen verfügbaren Build. Kein echter Decompiler ausgeführt. ExportAndroidAuto.java ist ein vorbereiteter, noch nicht in Ghidra kompilierter/ausgeführter Post-Script. Es durchläuft alle erkannten Funktionen und exportiert Pseudocode, Funktionsindex und Coverage einschließlich fehlgeschlagener Funktionen.

Nach rechtmäßiger Installation von Ghidra (https://github.com/NationalSecurityAgency/ghidra/releases), OEM SHA256 prüfen und in einem separaten Analyseprojekt importieren. Aus der Repository-Wurzel, Beispiel für Linux:
```sh
/path/to/ghidra/support/analyzeHeadless /path/to/existing/project-parent AndroidAutoOEM \
  -import /path/to/verified/AndroidAuto \
  -scriptPath research/androidauto-oem/ghidra \
  -postScript ExportAndroidAuto.java /path/to/new/export-directory
```
Unter Windows entsprechend support/analyzeHeadless.bat und absolute Pfade nutzen. Projekt-Elternverzeichnis und Elternverzeichnis des Exports müssen bereits existieren, das Exportverzeichnis selbst darf nicht existieren. ELF-Import und automatisch erkannte ARM little-endian 32-bit Sprache prüfen; keine erzwungene ABI-Annahme, keine Ausführung der ARM-Datei. Danach functions.tsv, coverage.txt und decompiled.c prüfen; nicht erkannte oder fehlgeschlagene Funktionen manuell nacharbeiten. Die erzeugten C-ähnlichen Ausgaben sind Pseudocode, nicht Original-C++ und nicht automatisch vollständig. Kein SDK für diesen statischen Analyseweg nötig.

## Wireless-Test
Vergleich gleiche Bewegung, gleiche AA-Version und Auflösung, gleiche DPI und gleiches Credit-Fenster. Direkte USB- und AAWireless-Verbindung getrennt betrachten. 60/30 FPS sind noch subjektive Eindrücke; objektive Messung ausstehend. WLAN-/ACK-Laufzeit und abweichende Aushandlung bleiben getrennte Hypothesen. Keine weitere Modifikation, keine Schutzänderung.
