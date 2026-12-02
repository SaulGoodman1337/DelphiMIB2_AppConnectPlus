# SD-Karten-Overlay beim Radiostart – Machbarkeit

Stand 30.11.2026. Nur statische Analyse von MST2_EU_VW_P0876D (MIB2 Delphi 3Q0 035 874 C). Nichts am Gerät ausgeführt, kein Image verändert.

## Ergebnis

1. Das Overlay selbst ist machbar. Dateien lassen sich flüchtig im RAM überlagern, ohne STDF, STDB, HOME oder `/extbin` zu verändern. Der beste Weg sind Prefix-Symlinks im QNX-Prozessmanager (`ln -sP`) auf Kopien in `/tmp`. Nach einem Neustart ohne SD-Karte ist alles wieder original.
2. Der Auslöser ist das Problem. `/ffs/etc/rc` führt `/sdc1/delphi.sh` nur aus, wenn `/tmp/developer` existiert. Diese Datei legt `SysInfo -c` beim Booten anhand des OTP-Sperrstatus an. Bei einem gesperrten OTP (Serien-/Produktionsgerät) entsteht stattdessen `/tmp/production`, und das SD-Skript wird **nie** ausgeführt. Ob dein Gerät ein Entwicklungsgerät ist, lässt sich nur live prüfen (siehe unten).
3. Native Prozesse, die procman erst nach dem Hook startet, lassen sich überlagern (AndroidAuto, CarPlay, deren Bibliotheken). Die Java-HMI (`runHMI.sh`, MIBHMI.jxe) läuft zu diesem Zeitpunkt schon und lässt sich ohne HMI-Neustart nicht überlagern.

## Bootkette (Belege)

| Schritt | Fundstelle | Inhalt |
|---|---|---|
| Boot-IFS | STDB.bin, LZO-IFS ab 0x200, `proc/boot/.script` | startet `on -p 15 ksh /ffs/etc/rc` mit `PATH=/proc/boot:/extbin/apps/bin:/ifs2:...` und `LD_LIBRARY_PATH=/proc/boot:/extbin/apps/lib:/ifs2:...`. Symlinks: `/tmp -> /dev/shmem`, `/etc -> /ffs/etc` |
| `/ffs/etc/rc` | STDF.bin 0x101c0–0x10f01 (F3S) | früh `SysInfo -c`; `mount -t qnx6 /dev/mmc0t177 /extbin` (schreibbar); MountIFS für `/ifs1`, `/ifs2`; `procman -f /etc/procman_core.cfg &`; danach `sleep 12`, `waitfor /sdc1 10`, dann SD-Hook |
| SD-Hook | STDF 0x10b19 | `if [ -f /tmp/developer ]`: wenn `/sdc1/delphi.sh` existiert, wird es mit Argument `/sdc1/` aufgerufen, sonst `/sdc2/delphi.sh` mit `/sdc2/` |
| Marker | STDB `proc/boot/SysInfo` (SHA-256 7d609e1f…cfb93), Strings 0x28191, 0x28640, 0x28658, 0x29418, 0x29458 | Usage: „-c: create an empty flag file in /dev/shmem reflecting BoardType“. Pfade `/dev/shmem/developer` und `/dev/shmem/production`. „OTP not locked. Development Unit“ und „OTP locked. Production Unit“ |
| SD-Mount | STDF `sdstart` 0x39640, MediaHandler | FAT (`dos`) mit `exe=all`. exFAT und NTFS werden laut MediaHandler ignoriert |
| Dienste | STDF `/etc/procman_core.cfg` 0x15d80 | `AndroidAutoServices`, `AndroidAuto`, `CarPlayServices`, `CarPlay` in Konfiguration `-c15` mit Flag `-r`; die HMI als `/extbin/apps/hmi/HMI/runHMI.sh` in `-c0` |

Die Kette der Marker-Herkunft ist über Strings und den Usage-Text belegt, nicht über eine Disassemblierung der Verzweigung. Das reicht als Arbeitshypothese, der Live-Check unten bestätigt es endgültig. Damit ist auch der offene Punkt „Trace OEM creation of /tmp/developer“ aus `mib2patch/TODO.md` beantwortet. `/dev/shmem` ist RAM, ein von Hand angelegtes `/tmp/developer` überlebt keinen Neustart.

### Eigenschaften des SD-Hooks

- Läuft als root, synchron in `/ffs/etc/rc`. Lange Arbeiten in den Hintergrund legen, sonst verzögert sich nur der Rest von rc (qconn-Check).
- Wird direkt ausgeführt und braucht daher eine Shebang-Zeile (`#!/bin/ksh`) und Unix-Zeilenenden (LF). FAT liefert per `exe=all` das Ausführungsrecht.
- Zeitpunkt: frühestens etwa 12 s nach dem procman-Start, plus bis zu 10 s Warten auf `/sdc1`. Dann laufen die `-c0`-Prozesse inklusive HMI bereits.
- OEM-Anzeige: Während das Skript läuft, zeigt `iv` `update.png` (blau, z=200), danach `completed_successfully.png` (grün, Exitcode 0) oder `aborted.png` (rot). Beide `iv`-Aufrufe haben kein `-qat=<n>`. Ob das Bild stehen bleibt, bis die HMI es verdeckt, muss live beobachtet werden.
- Nur Slot 1 **oder** Slot 2: Liegt `delphi.sh` auf `/sdc1`, wird `/sdc2` nicht mehr geprüft.

## Overlay-Techniken

| Technik | Bewertung |
|---|---|
| **Prefix-Symlink `ln -sP` nach `/proc/boot/<Name>`** | Empfohlen. `ln` mit `-P` liegt im Boot-IFS. `/proc/boot` steht in PATH und LD_LIBRARY_PATH an erster Stelle, und weder AndroidAuto noch CarPlay haben RPATH/RUNPATH (`readelf -d`). Ein Link `/proc/boot/AndroidAuto` wird also vor `/extbin/apps/bin/AndroidAuto` gefunden, ebenso Bibliotheken wie `/proc/boot/libautoreceiver.so.1`. Das Ziel existiert dort nicht, deshalb ist kein `-f` nötig, und am Original wird nichts angefasst. Live noch nicht geprüft |
| Prefix-Symlink auf den exakten Pfad (z. B. `/extbin/apps/cfg/...`) | Nötig für Dateien, die per absolutem Pfad geöffnet werden. `ln` verweigert das, weil das Ziel existiert. **Niemals `ln -f -sP`** verwenden, denn `-f` löscht laut den `ln`-Meldungen vorher die echte Datei. Stattdessen ein kleines eigenes Tool mit `pathmgr_symlink()` (QNX-libc) über `tools/qnx_cc.py` bauen |
| Union-Mount (zweites Dateisystem über `/extbin/apps/bin` oder `/extbin/apps/lib`) | Möglich, aber schwerer. Braucht ein zweites Dateisystem (qnx6-Partition auf der SD, `devb-ram` aus `/extbin/apps/usr/bin` oder ein eigenes IFS über das OEM-Tool `MountIFS`, dessen Optionen nicht dokumentiert sind). Lohnt sich erst bei vielen Dateien |
| LD_LIBRARY_PATH ändern | Wirkt nicht: procman ist längst gestartet und vererbt seine Umgebung. Über `/proc/boot`-Links erreicht man denselben Effekt |
| Prozess neu starten | Nicht verifiziert. procman (SHA-256 e52210f9…64ae) protokolliert „exited with code“, eine Neustartlogik ist in den Strings nicht erkennbar. Die Bedeutung von `-r` und der Startzeitpunkt der Konfiguration 15 sind offen. Ein `slay AndroidAuto` könnte AA bis zum nächsten Neustart lahmlegen. Deshalb keinen Neustart einplanen, solange das nicht live geklärt ist |
| `rm` als Rückbau | Verboten. Gibt es den Link nicht, löscht `rm /extbin/...` die echte Datei. Rückbau heißt: Karte raus und Neustart |

Kopien der Dateien liegen besser auf der RAM-Disk `/ramdisk/sdmods` als direkt auf FAT. Dann stört ein Entfernen der Karte laufende Prozesse nicht. AndroidAuto braucht etwa 0,5 MB. Auf dem Gerät gibt es kein `sha256sum` und kein `cksum`. Hashes prüft man deshalb am PC oder mit einem eigenen kleinen Tool.

## Bestehende Patches

| Patch | Umstellbar? | Wie |
|---|---|---|
| RC6 (AndroidAuto, 60 FPS, 110 DPI, 4 Credits) | ja, wenn AA beim Hook noch nicht läuft | `/proc/boot/AndroidAuto -> /tmp/sdmods/AndroidAuto`. `/extbin/apps/bin/AndroidAuto` kann wieder auf OEM (797264de…81e0) zurück. Die Karte wird dann der Schalter |
| Dropbear (SSH-Task) | ja, ohne Overlay | aus dem Hook im Hintergrund starten: `SOCK=/dev/d_ugzzf /tmp/sdmods/dropbear ...` (siehe `SSH-WLAN-Befund.md`) |
| Codec-Adapter (#27) | noch kein Artefakt | Als Bibliothek: Link in `/proc/boot`. DSP-Firmware `mcp.bin` wird von ConnectMCP vor dem Hook geladen und ist ohne dessen Neustart nicht überlagerbar |
| ProjectionKeys / Java-HMI | nein | HMI läuft vor dem Hook (`-c0`). Ein HMI-Neustart widerspricht den Projektregeln |

## Empfohlener Aufbau der SD-Karte

FAT32, MBR, eine Partition, im Slot 1.

```
/sdc1/
  delphi.sh              Einstieg, nur für den OEM-Hook. Ruft mods/boot.sh auf und gibt sofort 0 zurück
  mods/
    ENABLE               Schalter. Fehlt die Datei, tut boot.sh nichts
    boot.sh              Logik: Prüfungen, Kopieren, Links, Dienste starten
    overlay.list         eine Zeile pro Datei: <Quelle relativ zu mods/> <Linkname>
    bin/AndroidAuto      z. B. RC6
    lib/                 überlagerte Bibliotheken
    ssh/                 dropbear, authorized_keys, hostkey
    log/boot.log         Protokoll jedes Starts
```

Ablauf von `boot.sh` (Entwurf, nicht getestet):

1. Abbrechen, wenn `mods/ENABLE` fehlt oder `SYSTEM_RUNMODE=swdl` ist.
2. Basis prüfen: Größe von `/extbin/apps/bin/AndroidAuto` muss zur erwarteten OEM- oder RC-Datei passen, sonst nichts tun.
3. Mit `pidin` protokollieren, ob AndroidAuto, CarPlay und die Services schon laufen. Laufen sie, keine Links setzen, sondern nur protokollieren.
4. Dateien nach `/ramdisk/sdmods` kopieren, dann für jede Zeile in `overlay.list` `ln -sP /ramdisk/sdmods/<Datei> /proc/boot/<Name>` ausführen. Kein `-f`. (Nicht `/tmp`: shmem kann keine Verzeichnisse.)
5. Dienste wie Dropbear mit `&` starten, Exitcode 0 zurückgeben.

## Wenn das Gerät ein Produktionsgerät ist

Dann gibt es keinen Auslöser ohne Änderung. Die Alternativen, von klein nach groß:

1. **Manuell über Telnet** (USB-Ethernet): nach jedem Start `ksh /sdc1/mods/boot.sh /sdc1/` ausführen. Keine Änderung, aber AA muss dann evtl. schon laufen. Damit ist es nur nutzbar, wenn ein sicherer Neustart von AA geklärt ist.
2. **Einmaliger Starter statt AndroidAuto** in `/extbin/apps/bin`. Das ist dieselbe Eingriffsstufe wie die heutige 60-FPS-Installation: ein kleines ksh-Skript ruft die SD-Variante per `exec` auf, falls vorhanden, sonst `AndroidAuto.oem`. procman kann Skripte direkt starten (so startet er `runHMI.sh`), und `exec` behält die PID. Vorteil: Das Overlay greift genau beim Start von AA, ein Neustart ist nie nötig. Danach liegen alle weiteren Änderungen nur noch auf der Karte. Es ist aber eine Änderung am System, deshalb nur nach deiner ausdrücklichen Freigabe.
3. `/ffs/etc/rc` oder andere Dateien im F3S-Flash ändern: nicht empfohlen.

Die GEM-`script`-Einträge (z. B. `/ffs/sbin/usbcert_*.sh`, `/scripts/force_rp.script`) zeigen auf feste interne Pfade und taugen nicht als SD-Auslöser. Auch `/home/root/*_yes`-Flags schalten nur OEM-Funktionen.

## Live-Checks (read-only, über Telnet)

```sh
ls -l /tmp/developer /tmp/production   # welcher Gerätetyp?
pidin -f an | grep -iE "android|carplay" # kurz nach dem Start, noch ohne Telefon: laufen AA/CarPlay schon?
ls -l /sdc1 /sdc2                       # Mount-Zuordnung der Slots
```

Erster Test nach Backup (nur wenn `/tmp/developer` existiert): der vorhandene Marker-Test `mib2patch/research/sd-preflight/delphi.sh`. Danach als zweiter Schritt einen einzelnen `/proc/boot`-Link auf eine harmlose Kopie setzen und mit `which` und `ls -l /proc/boot` prüfen, ob er aufgelöst wird.

## Gerätebefund 30.11.2026

Erster Lauf des Testimages am Radio des Eigentümers: rotes „aborted“-Bild. Das `boot.log` zeigte `mkdir: /tmp/sdmods: Function not implemented`. `/tmp` ist `/dev/shmem`, und shmem kennt keine Verzeichnisse. Arbeitsverzeichnisse liegen deshalb jetzt in `/ramdisk` (rc wartet vor dem Hook auf `/ramdisk`). Belegt ist damit auch, dass der Hook auf diesem Gerät läuft. Im Log stand `developer=ja production=ja`, es existieren also beide Marker.

### Zweiter Lauf (30.11.2026)

- Hook lief durch (grün). Beim Hook liefen AndroidAuto, AndroidAutoServices und CarPlay schon. Die Konfiguration 15 startet also vor dem SD-Hook.
- `ln -sP /ramdisk/sdmods/AndroidAuto /proc/boot/AndroidAuto` funktioniert, `which AndroidAuto` liefert `/proc/boot/AndroidAuto`.
- `slay AndroidAuto` führt zu einem sofortigen Neustart durch procman (neue PID, Argumente `-t -X15`). Das Skript beendet AA deshalb nach dem Link einmal und prüft das geladene Programm mit `pidin -p <PID> mem`.
- Dropbear 2022.83 ist ohne Syslog gebaut, `-E` ist darum eine ungültige Option. Entfernt.

## Offene Punkte

- Gerätetyp (OTP) live prüfen.
- Startzeitpunkt von Konfiguration 15 relativ zum SD-Hook und Bedeutung der procman-Flags `-r`, `-l`, `-x`.
- Ob ein `ln -sP` unter `/proc/boot` aufgelöst wird (QNX-Verhalten plausibel, nicht getestet).
- Ob die `iv`-Statusbilder stehen bleiben.
