ProjectionKeys — Backup-Inventur und SD-Autorun-Test

Keine Installation. Keine Änderung an QNX, HMI, Flash oder Prozessmanager.
1. Zunächst nur inventory.sh auf eine FAT32-SD-Karte kopieren.
2. Mit Telnet im Stand bei stabiler Stromversorgung:
   ksh /sdc1/inventory.sh
   Slot 2: /sdc2. Ausgabe lokal sichern; Seriennummern vor Weitergabe schwärzen.
   Optional bei sicher bestätigter SD-Mount-Zuordnung:
   ksh /sdc1/inventory.sh > /sdc1/PK_INVENTORY.txt 2>&1
3. Erst nach Backup und Review: delphi.sh und PK_AUTORUN_TEST.txt auf eine
   separate, leere SD-Karte kopieren. Keine anderen delphi.sh verwenden.
   Beim normalen Neustart prüft die originale STDF /tmp/developer und
   führt gegebenenfalls das SD-Skript aus. Keine Developer-Aktivierung
   oder Flash-Änderung für diesen Test. Bei Erfolg liegt auf der SD
   PK_AUTORUN_RESULT.txt. Fehlende Datei ist kein Beweis gegen Autorun:
   Developer-Marker, Mount, Interpreter oder Schreibrechte können fehlen.
   Der OEM-Autorun zeigt ggf. einen Statusbildschirm an.
4. Karte nach abgeschlossenem Test und ausgeschaltetem Gerät entfernen.

Dies ist noch kein vollständiges Backup. Größe und Zuordnung der realen
Speicher müssen vor einem Rohdump überprüft werden. Kein Restore-Skript.
