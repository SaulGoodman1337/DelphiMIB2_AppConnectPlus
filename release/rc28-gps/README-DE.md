# RC28-GPS – Auto-GPS mitloggen, das AA ans Handy gibt (v2)

Status: Prüfstand (Emulator: emu_gps 23, emu_rc27 10, emu_rc26 12, emu_rc25 12, emu_rc24 16, emu_rc23 6,
emu_rc22 21, emu_rc21 17, emu_rc20 44, emu_rc19 PASS; OEM-Lib und lib v7), **nicht am Radio getestet**.

RC28 = RC27-AFReply plus GPS-Logger. Alles andere bleibt wie in RC27.

## Was es macht
Das Original-AndroidAuto gibt die GPS-Position des Radios (Antenne der Werksnavi) schon selbst ans Handy
weiter (SensorSource::reportLocationData), aber nur mit gültigem Fix. RC28 schaut dabei nur zu: Die zwei
Import-Einträge (GOT) von AndroidAuto für Position und Satelliten zeigen auf kleine Wrapper, die eine
Zeile loggen und dann die Lib-Funktion mit **unveränderten** Werten aufrufen. Das Handy bekommt exakt
dasselbe wie vorher.

`<Karte>/mods/log/gps.log`:
```
0.512 L lat=52.4987654 lon=13.4049800 acc=5 alt=48 kmh10=500 brg=272 n=1
3.104 G use=7 view=12
```
- `L` max. 1x pro Sekunde: Breite/Länge in Grad, Genauigkeit und Höhe in m, Tempo in 0,1 km/h, Richtung in Grad,
  `-` = Wert liefert das Radio nicht, `n` = Anzahl Positionen seit Start (auch die nicht geloggten).
- `G` bei jeder Änderung: Satelliten im Fix / sichtbar.
- `B lib=..` = Hook gesetzt. `E hook not set` = unerwartete Lib, nichts geändert.
- Keine `L`-Zeilen, während AA läuft = Radio hat keinen Fix oder gibt nichts weiter.

## v2: Wechsel Auto-GPS / Handy-GPS sichtbar
Ob das Handy die Auto-Position will, entscheidet das Handy selbst: Es schickt pro Sensor eine Anfrage
(SensorRequest) mit Intervall, oder -1 zum Abbestellen. Die Lib schickt die Auto-Position **nur**, solange
Standort (Typ 1) bestellt ist, sonst verwirft sie sie still. v2 loggt jede Änderung:
```
12.004 P type=1 period=-1     Handy will die Auto-Position nicht (nutzt eigenes GPS)
40.517 P type=1 period=1000   Handy hat die Auto-Position bestellt
41.002 L lat=... n=37 tx=1    tx=1: ging ans Handy, tx=0: verworfen, weil nicht bestellt
```
Andere Typen: 3 Tempo, 10 Gang, 13 Tag/Nacht, 14 Gyro … (P-Zeilen zeigen, was das Handy überhaupt abonniert).
Geprüft werden die Abos bei jedem Positions-, Satelliten- und Tempo-Aufruf (Tempo kommt periodisch).

## Einschalten
`mods/aa/aa.cfg`: `gps=1` (Standard in diesem Paket), `gps=0` = exakt RC27. Optional `gps_log=`.

## AP-Sicherheit
Nur RAM: Der Hook schreibt zur Laufzeit zwei Zeiger im RW-Speicher des AA-Prozesses. Keine Datei der
Firmware wird geändert, AndroidAuto/Lib sind nicht AP-geprüft.

## Bauen / Prüfen
Quellen: `src/rc27-to-rc28.patch` (cfg.c, nav.c, aa.c, aa.cfg) + `src/gps.c` auf release/rc27-afreply.
```
sh build_blob.sh .
python3 build_rc28.py AndroidAuto.RC19-ZeroCopy out/
python3 emu_gps.py out/AndroidAuto.RC28-GPS libautoreceiver.so.1
```
