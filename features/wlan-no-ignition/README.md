# WLAN ohne Zündung (Issue #49)

Stand 30.11.2026. Ziel: Das WLAN des MIB2 Delphi (P0879D) soll auch ohne Zündung angehen. Schaltbar im GEM-Menü „AA-Mods“. Es wird keine Datei im Flash geändert und keine AP-geschützte Datei angefasst.

**Status:** Analyse und Werkzeug fertig, Cross-Build für QNX 6.5.0 armle-v7. **Auf dem Radio noch nicht getestet.**

## Befund aus PhoneServer (`/extbin/apps/bin/PhoneServer`, 3 996 696 Byte, 12.12.2019)

Disassembliert mit `ntoarmv7-objdump` aus dem SDP 6.5.0. Die Funktionsnamen kommen aus den Log-Strings von `PS_PWR.cpp` und `PS_WLAN.cpp`.

| Adresse | Funktion | Inhalt |
|---|---|---|
| `0x3a390c` | `PWR_SetClamps(clampS, clamp15)` | DSI-Ereignis `EV_MIB_DSI_CLAMPSTATE`. Speichert Klemme S in `0x503044` und Klemme 15 in `0x503045`. Bei S aus wird BT gestoppt (`PWR_StopBt`), danach `CheckStartWlan`. |
| `0x3a3a18` | `PWR_GetClampS()` | liest `0x503044` |
| `0x3a3a2c` | `PWR_GetClamp15()` | wird nirgends aufgerufen |
| `0x3a2728` | `CheckStartWlan` | `gate = (alpsState == 2) && PWR_GetClampS()`. Ändert sich `gate` (`0x503046`), wird Ereignis `0x12f4` an PS_WLAN geschickt. |
| `0x3f2e0c` | `PS_WLAN_On_Clamp_Change` (vtable `0x4c04f0` + 0x28) | speichert `gate` in `this+4`. Bei 1 → `PS_WLAN_On_Startup`, bei 0 → WLAN aus. |
| `0x3f2f74` | `PS_WLAN_On_Startup` (vtable + 0x3c) | WLAN an, wenn (nicht Produktions- und nicht Transportmodus und in BC/AC freigegeben) bzw. laut Persistenz an, **und** `this+4` (Klemme) gesetzt ist. Log: `WLAN Mode:(2) … clamp state %d` |

Ergebnis: Für das WLAN zählt nur **Klemme S** (Schlüssel/Keyless erkannt), nicht Klemme 15. Ohne S schaltet PhoneServer das WLAN ab, auch wenn das Radio per Taste läuft.

## Lösung: Patch im RAM (`wlanign`)

`wlanign` sucht den laufenden PhoneServer-Prozess, öffnet `/proc/<pid>/as` und ersetzt bei `0x3a2790` den Befehl `bl PWR_GetClampS` (`eb0004a0`) durch `mov r0, #1` (`e3a00001`). Damit gilt `gate = (alpsState == 2)`. BT und alles andere bleiben unverändert.

- Vor jedem Schreiben werden 9 Befehlswörter um die Stelle (`0x3a2788` bis `0x3a27a8`) mit dieser Firmware verglichen. Passt etwas nicht, wird nichts geschrieben („unbekannte PhoneServer-Version“).
- Nach dem Schreiben wird zurückgelesen.
- Die Datei `PhoneServer` bleibt unverändert, also gibt es keine CRC-Abweichung für die AP-Prüfung. PhoneServer steht ohnehin nicht auf der Liste der AP-geprüften Dateien.
- `wlanign off` schreibt den Originalbefehl zurück. Ein Neustart des Radios stellt ihn ebenfalls her.

**Wann es wirkt:** PhoneServer wertet den Befehl nur in `CheckStartWlan` aus, also bei einem Klemmenwechsel und nach dem Start des ALPS-Moduls. Beim Radiostart setzt `boot.sh` den Patch, sobald PhoneServer läuft. Das ist früher als der ALPS-Start, der erst `btstart` und den WLAN-Treiber braucht. Wird der Schalter im GEM eingeschaltet, während das WLAN wegen Zündung aus schon aus ist, geht es erst nach dem nächsten Klemmenwechsel oder Radio-Neustart an.

**Strom:** Der Patch hält das Radio nicht wach. Geht das Radio in den Ruhezustand, stoppt PhoneServer das ALPS-Modul wie bisher über den Runlevel (`PWR_IsAlpsStartAllowed`), und das WLAN geht mit aus.

**Unsicherheiten (am Radio prüfen):**
1. Ob procfs unter QNX 6.5 das Schreiben in das Codesegment eines laufenden Prozesses ohne Anhalten erlaubt. pdebug setzt Breakpoints auf diesem Weg, deshalb ist es wahrscheinlich. Schlägt es fehl, meldet `wlanign` „Schreiben fehlgeschlagen“ und ändert nichts.
2. Ob das ALPS-Modul bei Klemme S aus überhaupt läuft (`alpsState == 2`). In `PWR_SetClamps` wird bei S aus nur BT gestoppt, nicht ALPS. Laut Code sollte das WLAN also angehen können.

## Dateien

| Datei | Zweck |
|---|---|
| `src/wlanign.c` | Patch-Werkzeug (`on`, `off`, `status`; Exit 0 = an, 1 = aus, 2 = Fehler) |
| `sd/wlanign/wlanign` | Build für QNX 6.5.0 armle-v7 (ARM, nicht Thumb) |
| `sd/wlanign/wlanign.sh` | Wrapper für Boot und GEM. Kopiert das Programm nach `/ramdisk/sdmods`. `--boot` wartet bis 300 s auf PhoneServer und setzt den Patch dann sofort. |
| `boot-block.sh` | Block für `mods/boot.sh` (Schalter `mods/WLAN_NO_IGNITION`) |

Auf der Karte: `<Karte>/mods/wlanign/{wlanign,wlanign.sh}`, Schalter `<Karte>/mods/WLAN_NO_IGNITION`, Log `<Karte>/mods/log/wlanign.log`.

## Build

```sh
. env.sh   # QNX_HOST/QNX_TARGET, siehe docs/analysis/qnx-sdk.md
ntoarmv7-gcc -O2 -marm -Wall -Wextra -o sd/wlanign/wlanign src/wlanign.c
ntoarmv7-strip sd/wlanign/wlanign
```

## Tests

- Wrapper mit Mock-`pidin` und Mock-Programm unter dash, mksh und bash: `status`, `--boot` (PhoneServer erscheint erst nach 2 s), `off`.
- Die Vergleichsbytes stammen aus der PhoneServer-Datei des Updatepakets P0879D.
- Am Radio offen: `ksh <Karte>/mods/wlanign/wlanign.sh on`, dann Zündung aus (Schlüssel ab) bei laufendem Radio, und prüfen, ob `SOCK=/dev/d_ugzzf ifconfig wlan0` eine Adresse behält.

## Version 2: wlanhold (03.12.2026)

**Befund am Radio (02.12./03.12.):** `wlanign on` scheiterte jedes Mal mit „Schreiben fehlgeschlagen: Server fault on msg pass“ (EFAULT). procfs lässt das Schreiben in die schreibgeschützten Codeseiten des laufenden PhoneServer nicht zu. Lesen klappt, die Versionsprüfung war also in Ordnung.

**Neuer Weg, nur über Daten (beschreibbare Seiten):** `src/wlanhold.c`, auf der Karte `mods/bin/wlanign/wlanhold`. Adressen aus dem Disassembly von PhoneServer P0879D:

| Adresse | Inhalt | Wer schreibt/liest |
|---|---|---|
| `0x503038` (int) | alpsState, 2 = ALPS läuft | ALPS-Zustand, danach Aufruf `CheckStartWlan` (`0x3a2900`) |
| `0x503044` (byte) | Klemme S | geschrieben von `PWR_SetClamps` (`0x3a39a0`), gelesen von `PWR_GetClampS` |
| `0x503046` (byte) | letzter gate-Wert | `CheckStartWlan` schickt nur bei Änderung ein Ereignis an PS_WLAN (`0x3a27bc`–`0x3a2834`) |

`wlanhold hold` prüft alle 250 ms:
1. Klemme S = 0 → 1 schreiben. Damit ergibt jede spätere Prüfung (ALPS-Start nach Wecken ohne Zündung, BT-Freigabe) „Klemme an“.
2. gate = 1 bei alpsState 2 → 0 schreiben. Zieht man die Zündung ab, setzt `PWR_SetClamps` Klemme S zwar auf 0 und ruft `CheckStartWlan` sofort auf, das rechnet gate 0. Weil aber 0 gespeichert ist, geht **kein Aus-Ereignis** an PS_WLAN, und das WLAN bleibt an. Beim nächsten Zündung-an kommt ein zweites „an“ (PS_WLAN_On_Startup), da ist das WLAN schon an.

Vor dem ersten Schreiben werden vier Code-Stellen (GetClampS, SetClamps, CheckStartWlan alps/gate) mit dieser Firmware verglichen. Passt etwas nicht, schreibt wlanhold nichts. Ein Radio-Neustart stellt den OEM-Zustand her. Strom: Geht das Radio schlafen, stoppt PhoneServer das ALPS-Modul wie bisher.

Build: `ntoarmv7-gcc -O2 -marm -Wall -Wextra -o sd/wlanign/wlanhold src/wlanhold.c && ntoarmv7-strip sd/wlanign/wlanhold`

**Am Radio offen:** Zündung aus bei laufendem Radio. Im `wlanign.log` müssen „Klemme S war 0, auf 1 gesetzt“ und eine Zeile mit `klemmeS=0` → `1` stehen, `wlan.log` behält die Adresse.
