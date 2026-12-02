# RC45: Ton-Lag beim Start, Kern-Aufteilung, Kartenwechsel im Betrieb

Stand 2026-12-02 abends. Anlass: Daniel 18:05 "Beim Start laggt der sound
extrem. Beim Start von navi auch. Bin nicht sicher ob die sdcard einfach nur
langsam ist. Kann ich im laufenden Betrieb eine andere sdcard einlegen und die
flashen mit dem Android tool?" und 18:06 "Die SD card ist alt und langsam."
Umsetzung: `release/rc45-aa6p` (README-DE.md dort), `features/cpupin`.

## 1. Ton-Lag: was die Logs hergeben

Direkt gemessen ist der Lag nicht (kein Logger misst bisher Schreibzeiten).
Belegt ist die Kette, die ihn erklaert:

1. Die Karte ist so eingebunden (boot.log, Prozessliste):
   `devb-sd cam pnp,bounce=64k disk name=sdc blk noatime,cache=512K, dos exe=all`.
   FAT, 512 KiB Cache, keine commit-Option. Anhaengendes Schreiben aendert bei
   jeder Zeile Dateilaenge, FAT und Verzeichniseintrag.
2. Unser Code im AndroidAuto-Programm schrieb bis RC44 jede Logzeile mit
   `write()` synchron in dem Thread, der sie erzeugt. Der Protokoll-Mitschnitt
   (trace=1) haengt in routeMessage aller Kanaele, also im Empfangs-Thread der
   Bibliothek. Derselbe Thread reicht die Audiodaten des Handys an die Senken.
3. Menge beim Start (aatrace.log der Fahrt 2026-12-02, Lauf 4): Sekunde 4 nach
   Sitzungsbeginn 85 Zeilen (5,0 KiB), Sekunden 8 und 9 je 61 Zeilen (5,4 und
   8,0 KiB), danach 10 bis 30 Zeilen pro Sekunde. Dazu kommen aa6.log,
   gps.log, nav.log, media.log, profile.log. Beim Start der Navigation kommt
   ein Schwall auf Kanal 9 (0x8006/0x8007 mit vollem Inhalt in nav.log und im
   Mitschnitt).
4. Braucht die alte Karte je Schreibvorgang auch nur 10 bis 50 ms, steht der
   Empfangs-Thread in diesen Sekunden mehrere hundert Millisekunden bis
   Sekunden still. Genau dann laeuft der Ton leer.

Das passt zu "beim Start" und "beim Start der Navigation" und dazu, dass es
waehrend der Fahrt ruhig ist (der Mitschnitt zaehlt dann nur noch). Es ist
eine begruendete Erklaerung, kein Messwert. Den Messwert liefert RC45:
`mods/log/logio.log`, Feld `max_us`.

Weitere Schreiber auf dieselbe Karte, nicht in AndroidAuto:

- HMI-Erweiterung (Java, im HMI-Prozess j9): `hmi-ext.log` 332 KiB und
  `aacar.log` 4,2 MiB in einer Fahrt. Falls dort synchron aus HMI-Threads
  geschrieben wird, bremst die Karte die Bedienung (Touch). Gemeldet an den
  Jar-Thread.
- Shell-Logger aus boot.sh/diag.sh (sloginfo alle 5 s, pidin alle 10 s,
  watch alle 30 s). Eigene Prozesse, sie halten keinen AA-Thread an, belegen
  aber die Karte. Gemeldet an den Overlay-Thread (Vorschlag: nach /ramdisk
  schreiben und gesammelt kopieren).

## 2. Fix und Messung in RC45

`logbuf=1`: Logzeilen gehen in einen Ring im RAM (128 KiB), ein eigener Thread
schreibt auf die Karte. Kein AA-Thread wartet mehr auf die Karte. Einzelheiten,
Grenzen (volle Karte/voller Ring: Zeilen werden verworfen und gezaehlt; hartes
Ausschalten: letzte Zeilen koennen fehlen; Absturz: Ring wird vorher
geschrieben) und Tests: `release/rc45-aa6p/README-DE.md`.

Auswertung nach der naechsten Fahrt:

- `logio.log`: `max_us` ueber 20000 (20 ms) heisst, die Karte war bis RC44
  fuer hoerbare Aussetzer gut. `drop` > 0 heisst, die Karte kommt selbst im
  Hintergrund nicht nach.
- Ist der Ton-Lag mit logbuf=1 weg: Ursache war die Karte. Ist er noch da:
  CPU/Audio (dann cpu= und rxprio= vergleichen, profile.log Feld gap).

## 3. Kern-Aufteilung (cpu=)

Zwei Cortex-A15. cpu=1: arbeitende AA-Threads auf Kern 2, HMI (j9) und
DisplayManagement auf Kern 1. cpu=2 umgekehrt, cpu=0 aus. AA-Seite im Binary
(ThreadCtl je Thread), HMI-Seite ueber `mods/cpupin`. Kontrolle: crash.log
Zeilen `# cpu tid=.. mask=.. rc=0`, cpupin.log `threads=.. ok=..`.
Unbelegt: welcher Prozess den Touch liest (Annahme DisplayManagement), und ob
die Aufteilung die Bedienung verbessert; der Thread "Touch-Latenz" erwartet
einen Effekt nur bei laufendem AA. Messung mit HMI_LAT.

## 4. Kartenwechsel im laufenden Betrieb und Bespielen ueber die App

Laeuft link weiter, wenn die Karte gezogen wird?
Ja. AndroidAuto laeuft aus `/ramdisk/sdmods/AndroidAuto`, aa.cfg liegt als
RAM-Kopie daneben, link.c ist Teil dieses Programms. Was beim Ziehen endet:
die offenen Log-Dateien (ihre Dateinummern zeigen auf die alte Karte; es wird
bis zum naechsten AA- oder Radio-Start nichts mehr protokolliert) und
Shell-Skripte, die von der Karte selbst gelesen werden (diag.sh, Schleifen in
boot.sh).

Unter welchem Pfad erscheint die neue Karte?
Im selben Schacht wieder als `/sdc1` (heute `/dev/sdc0t12` auf `/sdc1`, Typ
12 = FAT32). Der Treiber laeuft mit `pnp`, das Radio haengt Karten auch fuer
Medien im Betrieb ein. Fuer den Wechsel im Betrieb ist das nicht am Geraet
geprueft. link nimmt die Kartenwurzel aus `/ramdisk/sdmods/card`; bleibt der
Schacht gleich, stimmt der Pfad. Die Karte muss FAT32 sein. Karten ab 64 GB
sind ab Werk exFAT und werden nicht eingehaengt.

Schreibt der Flash-Weg auf eine leere Karte korrekt?
Das Hochladen ja, das Aktivieren nein:

- Hochladen: link (OPENW/WRITE/CLOSE/MKDIR, legt Elternordner an) schreibt
  jeden Pfad relativ zur Kartenwurzel, auch auf eine leere Karte.
- Aktivieren: Das Paket liegt dann in `aaflash/up_<id>/` mit READY. Eingespielt
  wird es von `delphi.sh` beim naechsten Start. Den Start macht VWs rc ueber
  `<Karte>/delphi.sh`. Auf einer leeren Karte gibt es diese Datei nicht: Das
  Radio startet ohne Overlay, das Paket bleibt in aaflash liegen.
- Loesung ohne Aenderung am Radio: Die App schreibt bei einer leeren Karte
  zusaetzlich `delphi.sh` in die Kartenwurzel (als letzte Datei). Dann laeuft
  beim naechsten Start delphi.sh v2 aus dem RAM, findet das fertige Paket,
  schiebt es an seinen Platz (dabei ersetzt es sich selbst) und startet
  boot.sh mit Probelauf. Gelesen am Skript, nicht am Geraet getestet. Die
  Aenderung gehoert in die App (Thread "Tempolimit per Handy-App in die MFA").
- Dauer: 24 MB Paket etwa 2 bis 6 Minuten (docs/analysis/aa-link-bidirectional.md),
  nur waehrend AA verbunden ist.

Empfehlung: Fuer den Tausch auf eine schnellere Karte ist der Weg ueber
Handy und OTG-Leser (ZIP auf FAT32 entpacken) heute der sichere. Der Tausch im
Betrieb ueber die App geht, sobald die App delphi.sh mitschreibt.
