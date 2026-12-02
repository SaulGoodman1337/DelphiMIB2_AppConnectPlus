# Full-Backup auf SD-Karte (fs0 / fs0 + eMMC)

Stand 30.11.2026, Firmware MST2_EU_VW_P0879D. Auf dem Radio noch nicht getestet.

Wunsch Daniel: Full-Backup im GEM-Menü „AA-Mods“, auswählbar „nur fs0“ oder „mit eMMC“. Nur lesend, AP-Schutz unberührt.

## Befunde aus der Firmware

### Speicher

| Speicher | Treiber (Quelle) | Knoten | Inhalt |
|---|---|---|---|
| QSPI-NOR („fs0“) | `devf-generic -r -x1 edma=8,clk=64000000,dc=0` (Boot-IFS `flash_start`, STDB) | `/dev/fs0` (ganzes Array, roh), `/dev/fs0pN` (Partitionen) | IPL/Boot, Boot-IFS (STDB), F3S-Dateisystem `/ffs` (STDF, mit `/etc/rc`), Notfallsystem |
| eMMC | `devb-sd ... name=mmc ... sd d=sddriver_j6:if=2,name=emmc` (`emmcstart`, STDF) | `/dev/mmc0` (ganz), `/dev/mmc0t177..t180` | QNX6: t177 `/extbin`, t178 `/lng`, t179 `/media`, t180 `/persistence` |
| RAM-Disk | `devf-ram -s0,32m,,,512k -i1`, `flashctl -p /dev/fs1p0 -e -f -n /ramdisk -m` | `/dev/fs1p0` | `/ramdisk` (flüchtig, wird nicht gesichert) |
| SD-Karte | `devb-sd ... name=sdc ... if=0,if=1`, FAT mit `exe=all` | `/sdcN` | Ziel des Backups |

Partitionierung laut `format_emmc` im Boot-IFS (Zylinder): t177 0–2623, t178 2624–5471, t179 5472–6415, t180 6416–6927. Die echte Byte-Größe von `/dev/mmc0` ist noch nicht gemessen; „Quellen anzeigen“ im Menü liefert sie.

`format_emmc` (löscht und formatiert die eMMC) und `flashctl` liegen im Boot-IFS. Das Backup ruft beide nie auf.

### Werkzeuge auf dem Radio

Durchsucht: Boot-IFS (STDB, unkomprimiertes imagefs ab 0x24308), `/ffs` (STDF, F3S), `/extbin/apps/usr/bin`, `/extbin/apps/bin`, `/ifs2` (`delphibin.ifs`, LZO).

- **Nicht vorhanden:** `dd`, `split`, `head`, `tail`, `printf`, `sed`, `sha256sum`, `md5sum`, `cksum`, `openssl`.
- Vorhanden: `cat`, `ls`, `tar` (GNU, `/ffs/sbin`), `df`, `find`, `grep`, `awk`, `mkdir`, `cp`, `mv`, `rm`, `sync`, `fdisk`, `gzip` (`/ifs2`), `nice`.

Ein Rohabbild mit Teilung und Prüfsummen geht deshalb nicht mit Shell-Mitteln. Dafür gibt es das eigene Programm `mibdump`.

## Umsetzung

| Datei | Zweck |
|---|---|
| `features/full-backup/src/mibdump.c` | Lesewerkzeug: `size`, `free`, `dump`, `verify`, `hash`. Quelle nur `O_RDONLY`, Teile zu 1024 MiB (`O_EXCL`), SHA-256 je Teil und gesamt, Statusdatei, Schutzliste für Ziele, Ziel nur mit Markierung `.mibbackup` |
| `features/full-backup/src/crt0.S`, `libc_stub.c`, `build.sh` | Build ohne SDK: clang/ld.lld, `-marm -mcpu=cortex-a15`, eigener Start nach dem crt1 des SDP 6.5.0 (aus `wlanign` disassembliert), Link gegen einen `libc.so.3`-Stub. Ergebnis: ELF wie von `ntoarmv7-gcc` (Interpreter `/usr/lib/ldqnx.so.2`, `NEEDED libc.so.3`, e_flags 0x5000002, 2 LOAD-Segmente) |
| `release/sd-overlay/backup/backup.sh` | Ablauf: Karte über den eigenen Pfad finden (kein `/sdcN`), Quellen ermitteln, Größen und freien Platz prüfen (`df` und `statvfs64`, der kleinere Wert), Hintergrundlauf mit Sperre, Rohabbilder, `tar` von `/ffs` (und `/persistence`), Zurücklesen aller Teile, `SHA256SUMS.txt`, `ERGEBNIS.txt`, Log `mods/log/backup.log`, Stand `mods/log/backup.status` |
| `release/sd-overlay/menu/menu.sh` | GEM-Seite „Backup: <Stand>“ mit beiden Modi, Status, Prüfen, Liste, Platz, Log |
| `release/sd-overlay/backup/LIESMICH-backup.txt` | Anleitung auf der Karte, wird in jedes Backup kopiert (Prüfen und Wiederherstellen) |

Modi:

- **fs0:** `/dev/fs0` und jede `/dev/fs0pN` (nicht `fs1`, das ist die RAM-Disk) + `ffs.tar`.
- **voll:** fs0 + `/dev/mmc0` (MBR + alle vier Partitionen) + `persistence.tar`.

Die Teilgröße 1024 MiB hält jede Datei sicher unter der FAT32-Grenze von 4 GiB.

### AP-Schutz

Kein Schreibzugriff auf internen Speicher, kein `mount`/`umount`, kein `fdisk`-Aufruf, kein `flashctl`. Die 11 geprüften Dateien werden nur gelesen (`/etc/rc` steckt in `ffs.tar` und im fs0-Abbild). Neue Dateien entstehen nur auf der Karte. Das Menü ist wie bisher nur ein Link im GEM-Ordner.

## Tests (am PC)

- `features/full-backup/tests/host_test.sh`: derselbe Quelltext als Linux-Build (`-DHOST`). 17/17: Teilung, `sha256sum -c`, Gesamt-SHA, `verify` erkennt ein gekipptes Byte, kein Überschreiben, Schutzregeln (`/dev`, `/ffs`, `..`, ohne Markierung, Name mit `/`), Quelle ohne Größe (Pipe).
- `features/full-backup/tests/mock_backup.sh`: `backup.sh` unter mksh mit Ersatz-`/dev`. 19/19: beide Modi, fs1 wird übersprungen, Teile identisch mit der Quelle, Doppelstart abgelehnt, `verify` OK/Fehler, Abbruch ohne Ordner bei zu wenig Platz, keine `printf`/`head`/`tail`/`sed`.
- GEM-Seite mit `ESDFileParser` aus GEM.jar (P0879D) geparst: keine Fehler.

## Offen (Gerätetest)

1. Läuft `mibdump` (eigener Start ohne SDK-crt)? Erster Schritt im Menü: „Quellen, Größen und freien Platz anzeigen“. Meldet es „mibdump läuft nicht“, baue ich es mit `ntoarmv7-gcc` neu (`build.sh`-Kommentar).
2. Liefert `lseek64(SEEK_END)` auf `/dev/fs0` und `/dev/mmc0` die Größe? Sonst liest `mibdump` bis zum Ende (Größe „?“, Platzprüfung dann nur mit Warnung).
3. Größe des NOR-Chips und der eMMC, Lesegeschwindigkeit.
4. Ist `/dev/fs0` der ganze Chip? Für Weg 4 der Wiederherstellung (Programmiergerät) wichtig.

## Wiederherstellung

Steht in `LIESMICH-backup.txt` (Prüfen unter Windows/Linux, Teile zusammensetzen, `mmc0.img` read-only mit dem Linux-qnx6-Treiber mounten, vier Wege von Einzeldatei über SWDL bis Programmiergerät). Bewusst kein Zurückspiel-Skript.
