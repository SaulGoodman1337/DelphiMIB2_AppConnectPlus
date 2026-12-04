# therm: Thermik-Logger (nur lesend)

Baustein für das SD-Gesamtpaket. Hintergrund und Firmware-Befund: Repo Mib2DelphiAppconnect60fpsmod,
`docs/analysis/luefter-thermik.md` (Lüfter wird vom HKP geregelt, CPU-Drosselung ab 80 °C).

| Datei | Zweck |
|---|---|
| `thermrd.c`, `adc_table.h` | QNX-Programm, liest nur `CTRL_CORE_TEMP_SENSOR_MPU` (0x4A00232C, Bits 9:0) und rechnet mit der TI-Tabelle (identisch mit `adc_to_temp_table` in `dvfsmgr-j6`) in 0,1 °C um. Schreibt nie ins Register; dvfsmgr startet die Wandlungen. |
| `sd/mods/bin/therm/therm.sh` | Ablauf: Kopf (Schwellen aus `/ramdisk/dvfs_j6.conf`), Minutenzeilen über `thermrd loop`, Drossel-Ereignisse aus `sloginfo`, optional `HKPCmd help`. |
| `therm-sd.patch` | Änderungen an `mods/boot.sh` (Start bei Schalter `THERM_LOG`) und `mods/bin/menu/menu.sh` (GEM-Schalter `THERM_LOG`, `HKP_HILFE`, Anzeige `therm`), gegen gesamttest sha 749fbe7f. |

Bau: `ntoarmv7-gcc -marm -O2 -Wall -o thermrd thermrd.c` (QNX 6.5, GCC 4.4.2, immer `-marm`).
Host-Test: `thermrd.c` mit einer Attrappe für `mmap_device_memory` (Registerwert 0x400|700 → 25,8 °C) und
`therm.sh` mit Attrappen für `sloginfo`, `pidin`, `HKPCmd` durchgespielt (Kopf, Minutenzeile,
slog-Ereignis, Ende beim Entfernen des Schalters, `once`). Am Radio noch nicht gelaufen.
