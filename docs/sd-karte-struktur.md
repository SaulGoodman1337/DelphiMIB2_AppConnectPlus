# SD-Karte: neue Ordnerstruktur (bin / config / log)

Stand 2026-12-03. Auftrag Daniel (2026-12-02 23:42): "Bin, Logs, Config haben alle ihre eigenen
Folder, es gibt eine uebersichtliche und verstaendliche Struktur." Dazu: die Bluetooth/WLAN-
Verbindung der App (nativer Server aaappd mit BT-PAN/WLAN) faellt weg; die HMI-Komponente aaapp bleibt, die App spricht nur noch ueber den Dongle (link=1).

## Zielstruktur

```
<Karte>/
  delphi.sh  VERSION.txt  LIESMICH.txt  CHANGELOG.txt   Wurzel (delphi.sh = Autorun, fest)
  aaflash/                                             nur von der App angelegt
  mods/
    boot.sh                 fest (delphi.sh v2 und App pruefen genau diesen Pfad)
    config/                 EINSTELLUNGEN
      aa.cfg aacar.cfg aanav.cfg aakeys.cfg cp.cfg radio.txt
      schalter/             alle Schalterdateien (AA_RCn, AA_PROTO, DIAG, ENABLE_*, INSTALL_*,
                            HMI_OFF_*, *.done/*.failed ...)
    bin/                    PROGRAMME
      aa/ (AndroidAuto.RCnn-*, AndroidAuto.OEM, lib/)  starter/ cp/ hmi-ext/ menu/ ssh/
      backup/ btaudio/ btpers/ chipid/ cpupin/ dcan2/ diaglog/ hmilat/ reboot/
    log/                    LOGS (unveraendert, alle Programme und der App-Export)
```

`mods/log` bleibt, weil alle Binaries und die App fest dorthin schreiben bzw. von dort lesen.
FAT-Pruefung: kein Schalter heisst wie ein Ordner (Schalter liegen allein in config/schalter).

## Pfadtabelle alt -> neu

| alt | neu |
|---|---|
| mods/<SCHALTER> (Grossbuchstaben, auch .done/.failed/.off) | mods/config/schalter/<SCHALTER> |
| mods/aa/aa.cfg | mods/config/aa.cfg |
| mods/aa/radio.txt | mods/config/radio.txt |
| mods/aacar.cfg, aanav.cfg, aakeys.cfg | mods/config/aacar.cfg, aanav.cfg, aakeys.cfg |
| mods/cp/cp.cfg | mods/config/cp.cfg |
| mods/aa/AndroidAuto.*, mods/aa/lib/ | mods/bin/aa/AndroidAuto.*, mods/bin/aa/lib/ |
| mods/<werkzeug>/ (starter, cp, hmi-ext, menu, backup, btaudio, btpers, chipid, cpupin, dcan2, diaglog, hmilat, reboot) | mods/bin/<werkzeug>/ |
| <Karte>/ssh/ | mods/bin/ssh/ |
| mods/aaapp.cfg, mods/ENABLE_AAAPP | mods/config/aaapp.cfg, mods/config/schalter/ENABLE_AAAPP (HMI-Komponente aaapp bleibt, die App braucht values.txt/cmd.txt in /ramdisk/sdmods/aaapp) |
| mods/aaapp/ (aaappd, BT-PAN/WLAN-Bruecke, pspatch) | entfaellt (App nur noch ueber den Dongle) |
| mods/log/ | bleibt |
| mods/boot.sh, delphi.sh | bleiben |

## Wer liest welchen Pfad, und was sich aendert

| Teil | liegt wo | Aenderung | wer |
|---|---|---|---|
| boot.sh, menu.sh, diag.sh, cpupin.sh, btaudio.sh, btpers.sh, hmilat.sh, backup.sh, reboot.sh, Installer | Karte | Variablen XCFG/XSW/XBIN, nur neue Struktur (kommen immer zusammen mit ihr) | Paket-Thread, erledigt |
| AA-Starter (/extbin/apps/bin/AndroidAuto) | Radio, installiert | v9 erkennt neue und alte Struktur; INSTALL_STARTER aktualisiert v8 -> v9 | Paket-Thread, erledigt |
| CarPlay-Starter (/extbin/apps/bin/CarPlay) | Radio, installiert | v2 erkennt neue und alte Struktur; INSTALL_CP_STARTER aktualisiert | Paket-Thread, erledigt |
| delphi.sh v2 | Karte | HIDE_STATUS unter config/schalter | Paket-Thread, erledigt |
| AA-Binary (RC) | Karte | liest `<Karte>/mods/aa/radio.txt` fest -> `mods/config/radio.txt` (alt als Rueckfall); Rueckfall-aa.cfg `/sdcN/mods/aa/aa.cfg` -> `mods/config/aa.cfg`. Logs bleiben mods/log | RC-Thread (RC46) |
| HMI-Jar (aacar, aanav, aakeys, aaapp, aareboot, Log) | im HMI installiert | liest `mods/aacar.cfg`, `mods/aanav.cfg`, `mods/aakeys.cfg`, `mods/HMI_OFF_<komp>` -> `mods/config/...` bzw. `mods/config/schalter/HMI_OFF_<komp>` (alt als Rueckfall); aaapp-Komponente bleibt (liest dann mods/config/aaapp.cfg und mods/config/schalter/ENABLE_AAAPP) | HMI-Thread |
| App AA-Fahrzeug (Wartung: Settings, Schalter, Logs) | Handy | Settings/Schalter unter mods/config bzw. mods/config/schalter; Log-Export mods/log unveraendert; BT/WLAN-Verbindung entfernen | App-Thread |

## Umstieg auf dem Radio

1. Beim ersten Start mit der neuen Karte laeuft noch der alte Starter v8. Er findet
   mods/ENABLE_AA nicht und startet das OEM-AA. boot.sh laedt die RC-Variante dann selbst
   (Weg ueber /proc/boot/AndroidAuto, wie ohne Starter) und INSTALL_STARTER ersetzt den Starter
   durch v9. Ab dem naechsten Radiostart laedt v9 direkt.
2. Der CarPlay-Starter v2 kommt genauso ueber INSTALL_CP_STARTER.
3. Die HMI-Erweiterung muss mit dem neuen Jar neu installiert werden (INSTALL_HMI_EXT), sonst
   findet sie aacar.cfg usw. nicht.
4. Beim App-Flash tauscht delphi.sh v2 ganz mods/ aus, mods/log bleibt erhalten. Beim
   Bespielen per PC: mods/ komplett ersetzen und /ssh in der Wurzel loeschen, mods/log behalten.

## Stand

Die Kartenteile sind umgebaut (Bauordner img15). Das ZIP wird erst ausgeliefert, wenn das
HMI-Jar und ein RC mit den neuen Pfaden da sind, sonst fehlen Kombi-Seiten und Senderliste.
