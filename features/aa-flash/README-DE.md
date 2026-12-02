# aa-flash: SD-Pakete aus der App einspielen, mit automatischem Rueckfall

Stand 2026-12-02, gehoert zu RC43-AA6M und AA-Fahrzeug 0.8.

Daniels Vorgabe: Zips ueber die App flashen, keine Pruefsummen, Rueckfall auf die alte
Version, wenn ein Image eine Reboot-Schleife ausloest.

## Dateien

| Datei | Zweck |
|---|---|
| `delphi.sh` | v2 des Karten-Einstiegs (`/sdc1/delphi.sh`), ersetzt die Version im gesamttest |
| `delphi.sh.orig` | bisherige Version (nur boot.sh starten), zum Vergleich |
| `test_delphi.sh` | Hosttest mit Fake-Karte (21 Pruefungen, `sh test_delphi.sh`) |

## Ablauf

1. Die App entpackt das ZIP auf dem Handy und laedt jede Datei ueber den Tunnel
   (Binaerbefehle 0x4D34 OPENW/WRITE/CLOSE, siehe `release/rc43-aa6m/link.c`) nach
   `<Karte>/aaflash/up_<zeit>/<pfad>`. Zum Schluss legt sie `READY` an.
   Ohne `READY` gilt der Upload als abgebrochen und wird beim naechsten Start geloescht.
2. Beim naechsten Radiostart kopiert sich `delphi.sh` nach `/ramdisk/delphi-run.sh` und
   laeuft von dort weiter (es darf sich selbst ersetzen).
3. Gibt es ein fertiges `up_*` (das letzte gewinnt): jeder Eintrag der Kartenwurzel, den das
   Paket enthaelt (`mods`, `delphi.sh`, `VERSION.txt` ...), wird nach `aaflash/old/`
   verschoben und durch den Paketinhalt ersetzt. Eintraege, die nicht im Paket sind
   (z. B. `ssh/`), bleiben unberuehrt. `mods/log` bleibt immer auf der Karte.
   Nur `mv` auf derselben FAT-Partition, also schnell und ohne Kopie.
4. Probelauf: `aaflash/TRIAL` und `aaflash/tries`. Jeder Start zaehlt `tries` hoch.
   150 s nach `boot.sh` loescht ein Hintergrundjob `TRIAL` und `tries` und schreibt
   "Probelauf erfolgreich" in `mods/log/flash.log`.
5. Startet das Radio vorher neu (Absturz, Reboot-Schleife), zaehlt der naechste Start weiter.
   Beim 4. Start ohne Erfolg (oder wenn die App `aaflash/ROLLBACK` angelegt hat) wird
   `aaflash/old` zurueckgetauscht. Die verworfene Version liegt danach in `aaflash/bad/`.
6. Alles wird in `mods/log/flash.log` protokolliert (vor dem Start von boot.sh).

Die Uhr spielt keine Rolle (das Radio startet oft mit Datum 2015), gezaehlt werden Starts.

## Grenzen

- Ein Paket, bei dem schon `delphi.sh` selbst kaputt ist, kann sich nicht selbst
  zurueckrollen. Die App spielt deshalb immer das eigene `delphi.sh` aus dem ZIP ein; das
  ZIP sollte die getestete v2 enthalten. Notfall: Karte am PC zurueckspielen.
- Haengt das Radio, ohne neu zu starten, laeuft der Zaehler nicht weiter. Dann hilft ein
  manueller Neustart (Taste lang), der zaehlt als Fehlstart.
- AP-Schutz: es wird nur auf der Karte verschoben. Kein Zugriff auf Flash, `/etc`, `/ffs`.
