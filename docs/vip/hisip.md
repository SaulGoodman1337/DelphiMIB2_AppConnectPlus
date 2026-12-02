# HiSIP im VIP – Kanäle und Nachrichten

Stand 30.11.2026, statisch aus `VIP1.bin` (`VIP_20191212_SOP4.1`). Rohliste aller gefundenen Sendenachrichten:
[`data/hisip_tx.csv`](data/hisip_tx.csv) (263 Einträge).

## Rahmenformat (belegt)

Gesendet wird über `Com_Mgr_Rtr` (`com_mgr_rtr.c`, Funktion `0x800F2924(path, buf, len)`):

| Byte | Inhalt |
|---|---|
| 0 | Ziel-/Quellknoten (Encoder schreibt `1`) |
| 1 | `2` (vermutlich Knoten-ID des VIP) |
| 2 | **AID** (Kanal) |
| 3 | **FID** (Funktion) |
| 4… | Nutzdaten |

`path`: `0` = AP, `1` = AP-PSD, `2` = HKP, `4` = Broadcast AP + HKP. Mindestlänge 4 Byte. Solange der AP im
Zustand MMI_IOC ist, werden Nachrichten an ihn verworfen und geloggt („HiSIP Messages to AP when AP in MMI_IOC“).
Jeder Kanal tauscht beim Start eine Versionsnachricht aus und loggt Abweichungen
(„HiSIP version VIP(%d.%2d) is different to AP …“).

**FID-Aufbau (vermutet, durch alle Tabellen gestützt):** `FID = (Funktion << 2) | Typ`, Typ `0` = REQ,
`1` = REPORT, `2` = CMD. Beispiel AID 0x06: `0x04` REQ, `0x05` REPORT, `0x06` CMD, `0x09` „Func START REPORT“,
`0x0A` „Func START“ (CMD), `0x12` „DTC SET“ (CMD).

## Kanäle (AID-Tabelle 0x80429B90, belegt)

| AID | Name | Encoder/Decoder | TX-Nachrichten | Empfang (Dispatcher 0x8012C97C) |
|---|---|---|---|---|
| 0x04 | POWER_SYNC | `com_mgr_*_hisip_power_sync.c` | 37 | `0x800FCFD8` |
| 0x05 | VEHICLE_IF | `…vehicle_if.c` | 14 | `0x80131004` |
| 0x06 | DIAGNOSTICS | `…diagnostics.c` | 13 | `0x8012BDC4` |
| 0x08 | THEFT | `…theft.c` | 13 | `0x8011A978` |
| 0x10 | KEYBOARDS | `…keyboards.c` | 8 | `0x80124754` |
| 0x15 | MOST | `…most.c` | 7 | `0x8012D348` |
| 0x16 | CAN_MOST_RTR | `…can_most_rtr.c` | 7 | `0x80131950` |
| 0x17 | NAV_PSD | `…nav_psd.c` | 2 | `0x800F2124` |
| 0x18 | NAV_POS | `…nav_pos.c` | 19 | `0x8011963C` |
| 0x22 | AMPLIFIER | `…amp.c` | 10 | `0x80129B10` |
| 0x34 | DVD | `…versatile_disk_drv.c` | 7 | `0x80133504` |
| 0x40 | AMFM | `…am_fm_tuner.c` | 19 | `0x80129F64` |
| 0x50 | BAP_CM (Car-Menüs) | `…bap_carmenu.c` | 38 | `0x800FFEB8` |
| 0x55 | BAP_KOMBI | `…bap_kombi.c` | 9 | `0x80131120` |
| 0x56 | BAP-Verstärker (nicht in Namenstabelle) | `bap_app_amplifier.c` | – | `0x80132388` |
| 0x70 | SW_UPDATE | `…sw_update.c` | 25 | `0x8012AFF8` |
| 0x71 | PERSISTENT | `…persistence.c` | 18 | `0x80124D8C` |
| 0xF1 | DEBUG | `…dbg.c` | 5 | `0x801319C8` |
| 0xFE | SYSTEM | `…system.c` | 12 | `0x8012F4D8` |

Die Shell-Hilfe (`hisip_channel`) nennt dieselbe Liste: „0x04 Psync, 0x05 VehIF, 0x06 Diag, 0x08 Theft, 0x10 KBD,
0x15 MOST, 0x16 CMR, 0x17 PSD, 0x18 NSR, 0x22 AMP, 0x34 CD, 0x40 AMFM, 0x50 BAP_CM, 0x55 BAP_KOMBI, 0x70 SWDL,
0x71 Pers, 0xF1 DEBUG, 0xFE SYSTEM“.

## Gesendete FIDs je Kanal (belegt aus Encoder-Funktionen)

Ziel `H` = auch/nur an HKP. Typ nach obiger Regel.

| AID | FIDs |
|---|---|
| 0x04 POWER_SYNC | 00 01 05 08 09 14 15 16 18 19 1A 1C 1D 21 24 25 2A 2C 30 34 38 3C 3E 44 48 4C 5A 5C 60 65 68 CC D0 D6 DE EA EE |
| 0x05 VEHICLE_IF | 00 01 05 09 0D 11 15 19 1D 21 25 2C 71 9A |
| 0x06 DIAGNOSTICS | 00 01 04 06 0A 0E 19 1E 22 25 28 29 2A |
| 0x08 THEFT | 00 01 05 09 0D 10 15 1A 1D 21 25 28 2D |
| 0x10 KEYBOARDS | 00 01 0D 15 21 25 29 FE |
| 0x15 MOST | 00 01 10 14 18 2C 31 |
| 0x16 CAN_MOST_RTR | 00 01 05 0A 0C 10 FE |
| 0x17 NAV_PSD | 00 01 |
| 0x18 NAV_POS | 00 01 05 09 0D 11 15 19 1D 2D 45 51 55 59 5D 61 65 69 6D |
| 0x22 AMPLIFIER | 00 01 05 08 0E 12 15 1D 21 FE |
| 0x34 DVD | 00 01 09 0E 48 4E 52 |
| 0x40 AMFM | 00 01 05 09 25 31 35 39 3D 41 59 5D 61 65 6D 81 85 F1 F5 |
| 0x50 BAP_CM | 00 01 15 19 21 25 31 35 39 3D 41 44 45 46 49 4D 51 5D 61 65 69 6D 75 7D 85 89 8D 91 99 9D D5 E1 E5 E9 ED F5 F9 FD |
| 0x55 BAP_KOMBI | 00 01 05 09 0D 11 15 19 1D |
| 0x70 SW_UPDATE | 00 01 05 09 0D 11 15 19 1D 21 25 29 41 45 49 4D 51 55 59 5E 62 66 6A 6E 82 |
| 0x71 PERSISTENT | 00 01 04 06 08 0E 12 16 1C 21 25 26 29 2E 31 46 51 56 |
| 0xF1 DEBUG | 00 01 05 06 09 |
| 0xFE SYSTEM | 00 01 05 09 0C 0E 10 12 15 19 20 22 |

`00`/`01` sind in jedem Kanal Versionsanfrage/-bericht.

## Empfangene FIDs (vermutet)

Die Decoder werten FID meist per `switch` aus. Die folgenden Werte sind `case`-/Vergleichskonstanten aus dem
jeweiligen Decoder. Sie enthalten FIDs, aber auch einzelne Längen/Unterwerte, daher nur als Kandidaten:

| AID | Kandidaten |
|---|---|
| 0x04 | 04 05 06 07 08 09 0E 12 14 18 19 1A 20 22 25 29 31 3D 42 45 49 5D 61 66 69 CD D1 D5 |
| 0x05 | 08 0C 10 18 1C 20 24 2D 99 |
| 0x06 | 05 09 0D 16 18 1A 24 26 29 (decken sich mit der FID-Tabelle unten) |
| 0x08 | 04 08 0D 11 14 1E 24 |
| 0x17 | 05 06 09 0D 12–17 1A 1B 1D 21 25 29 2D 31 |
| 0x18 | 0C 0D 0E 10 11 18 21 3D 4D |
| 0x22 | 05 06 09 11 14 1C 20 |
| 0x40 | 08 16 30 32 34 36 3A 40 58 5C 64 6A 6E 82 84 86 F2 F4 |
| 0x50 | ~70 Werte (gerade FIDs = CMD/REQ vom AP für Car-Menüs) |
| 0x55 | 06 0E 1A 28–2A 31–34 37 46 |
| 0x70 | 04 08 16 1A 1E 22 40 44 48 4C 50 56 5D 61 64 65 69 81 AB |
| 0x71 | 05 09 11 15 19 20 25 2A 30 49 4E |
| 0xF1 | **06** = Shell-Befehl für VIP, **09**/**15** = Text an HKP-Shell, **05** = HKP-Ausgabe, 00/01 Version |
| 0xFE | 0D 11 14 18 |

## Diagnose-Kanal AID 0x06 (Tabelle, belegt)

| Richtung | FID | Name |
|---|---|---|
| VIP→AP | 0x04 / 0x06 / 0x0A / 0x0E / 0x25 / 0x29 | Cust REQ / Cust CMD / Func START / Func STOP / GEM REPORT / IRC REPORT |
| VIP→HKP | 0x04 / 0x06 / 0x19 / 0x1E / 0x22 | Cust REQ / Cust CMD / MDiag REPORT / MDiag Error SET / Error CLEAR |
| AP→VIP | 0x05 / 0x12 / 0x16 / 0x09 / 0x0D / 0x24 / 0x26 | Cust REPORT / DTC SET / DTC CLR / Func START REPORT / Func STOP REPORT / GEM REQ / GEM CMD |
| HKP→VIP | 0x05 / 0x12 / 0x16 / 0x18 / 0x1A / 0x29 | Cust REPORT / DTC SET / DTC CLR / MDiag REQ / MDiag CMD / IRC REPORT |

## Interne Events

[`data/events.txt`](data/events.txt) enthält 1264 Event-Namen aus der Firmware (`CAN_EV_*`, `CMR_EV_*`,
`COM_PROXY_*`, `DIAG_EV_*`, `SYS_EV_*` …). Für CAN/Tester relevant:
`CAN_EV_TP_TX_MESSAGE_REQ`, `CAN_EV_SEND_CMR_STD_MSG_REQ`, `CMR_EV_SEND_STD_MSG_REQ`,
`COM_PROXY_CAN_MOST_STD_CAN_MSG_CMD`, `COM_PROXY_CAN_MOST_DIAG_MSG_MOST_REQ`, `COM_PROXY_CAN_MOST_KS_MSG_MOST_REQ`,
`CAN_EVG_TEST_RX_MSG_RECV`.
