# cpupin: Kern-Aufteilung fuer fremde Prozesse (RC45, Schalter cpu=)

- `cpupin.c`: QNX-Programm, setzt Kernmaske und Vererbungsmaske aller Threads
  eines Prozesses ueber `/proc/<pid>/as`, `DCMD_PROC_THREADCTL`,
  `_NTO_TCTL_RUNMASK_GET_AND_SET_INHERIT` (Rueckfall `_NTO_TCTL_RUNMASK`).
  Beendet, stoppt und beschreibt nichts. Bau:
  `ntoarmv7-gcc -marm -O2 -Wall -o cpupin cpupin.c` (gcc 4.4.2 aus
  qnx650-linux-arm-subset.tgz). `cpupin` hier ist dieses Ergebnis.
- `cpupin.sh`: liest `cpu=` aus `/ramdisk/sdmods/aa.cfg`, kopiert sich und das
  Programm in die Ramdisk und setzt alle 30 s bei Aenderung (PID, Schalter) die
  Maske fuer `j9` und `DisplayManagement`. Log `<Karte>/mods/log/cpupin.log`.
- Einbau in boot.sh (Overlay), nach der RAM-Kopie von aa.cfg:
  `[ -f $M/cpupin/cpupin.sh ] && ksh $M/cpupin/cpupin.sh $SD </dev/null >/dev/null 2>&1 &`
- Karte: `mods/cpupin/cpupin`, `mods/cpupin/cpupin.sh`. Kein Schalter in
  `mods/` (kein Namenskonflikt auf FAT), geschaltet wird ueber aa.cfg/Menue.
- AP-Schutz: keine der geschuetzten Dateien wird beruehrt, nichts in
  /extbin oder /proc/boot angelegt.
- Stand: am Geraet nicht gelaufen. Die AA-Seite macht das AA-Binary selbst
  (features/aa-rc/rc45-aa6p, crash.c cpu_pin).
