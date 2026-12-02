# VIP-Shell / VIPCmd – vollständige Befehlsliste mit Einstufung

Stand 30.11.2026, statische Analyse von `VIP1.bin` (Build `VIP_20191212_SOP4.1`, SHA-256 `e1892b72…1716`).
Rohdaten: [`data/shell_commands.tsv`](data/shell_commands.tsv) (Modul, Befehl, Original-Hilfetext) und der
`diag`-Baum in [`data/tables.txt`](data/tables.txt).

## Wie VIPCmd funktioniert (belegt)

* `/extbin/apps/bin/VIPCmd` (158 KB, QNX/XSAL) ist nur ein **Relay**: Usage-Text
  `****** %s Tool for Sending Shell Messages to VIP ********`, `usage: VIPCmd [cmd] [arg0] [arg1]..`.
  Es enthält selbst keine Befehlsliste. Die Befehle stehen ausschließlich in der VIP-Firmware.
* Auf dem VIP kommt der Text über HiSIP **AID 0xF1 (DEBUG), FID 0x06** an (`com_proxy_dbg.c`, Funktion
  `0x801319C8`). Dort wird er nur dann an den Shell-Interpreter (`0x800CF590`) übergeben, wenn das Flag
  `0x8042B132` = 1 ist.
* Dieses Flag setzt ausschließlich `0x801122C8`, aufgerufen aus `0x800E5980` („Debug input enabled: %d“),
  das gleichzeitig die TCS-RX-Kanäle sperrt bzw. freigibt (`TCS RX channels LOCKED/UNLOCKED`).
* Wann „Debug input“ an ist, entscheidet `0x800A1720` (`theft_sc_data.c`):
  1. SC-Datenbyte `[0x0F] == 0xDE` → freigeschaltet („Notify other processors to enable debug input“),
  2. sonst Diebstahlschutz aktiv (`0x8042B6CD` ≠ 0) → **gesperrt**,
  3. sonst („Dev unit – ignore PS contents and enable debug input“) → frei.

**Folge:** Auf einem Seriengerät mit aktivem Diebstahlschutz ignoriert der VIP VIPCmd-Befehle stillschweigend,
außer der Debug-Eingang wurde vorher mit `dbg_unlock <32 Hex-Zeichen>` (16-Byte-Geheimnis, Event 0x5DE an die
Theft-Task) freigeschaltet. Das passt zur Gerätebeobachtung vom 30.11., dass `VIPCmd tdev r 4` nichts bewirkt hat
(Zusammenhang **vermutet**, nicht am Gerät bewiesen). Ein entwickler-markiertes Gerät (gleiche Bedingung wie bei
der AP-Protection-Ausnahme) würde die Befehle annehmen.

Die Shell gibt ihre Antworten über `FUN_800cf21c` (printf in den Trace/TCS-Kanal) aus. Wo das auf QNX-Seite
sichtbar wird (VIPLogger, Trace-Server) ist **nicht geprüft**.

## Legende

| Stufe | Bedeutung |
|---|---|
| **L** | nur lesend, keine Zustandsänderung (Ausgabe, Statistik, Speicher lesen) |
| **S** | schreibend, aber flüchtig/harmlos (Trace-Pegel, Testmodus bis Neustart, Tuner-Bedienung) |
| **G** | gefährlich: persistente Änderung, Neustart/Abschaltung, Absturz, Watchdog, CAN-Senden, SWDL, Diebstahlschutz |
| **!!!** | nie ausführen, kann das Gerät dauerhaft sperren oder bricken |

Die Einstufung beruht auf Hilfetext + Pseudocode des Handlers. Wo der Handler nicht im Detail gelesen wurde, ist
das in der Spalte „Beleg“ als *Hilfetext* markiert.

## Shell-Grundbefehle (Modul „Shell“)

| Befehl | Stufe | Funktion | Beleg |
|---|---|---|---|
| `help [cmd]` | L | Befehlsliste bzw. Unterbefehle | Handler 0x800CEFAC |
| `exit` | L | Shell verlassen | Hilfetext |
| `print 0/1/2`, `print stdout 0/1` | S | printf-Ausgabe umschalten | Hilfetext |

## System (sysman)

| Befehl | Stufe | Funktion |
|---|---|---|
| `tasks` | L | Threadliste |
| `evt <id>` | L | Eventnamen zu ID (Namen siehe `data/events.txt`) |
| `r <addr\|p\|n> [len≤4096]` | L | VIP-Speicher lesen (Hexdump) |
| `trace <mod> <lev>` | S | Tracelevel (255 = alle Module) |
| `tcs S/A/R dev flags` | S | Trace-Routing |
| `srl 0-10` | **G** | Run-Level setzen |
| `tdev <ev>` | **G** | Sysman-Ereignisse: `0` ON-Taste, `1/2` Klemme S an/aus, `3/4` KL15 an/aus, `5` CAN-Wakeup, `6` CAN aus, `7/8` SWDL Start/Ende, `9` Trace, `s` CAN-Sleep, `e/i` CD, `r [n]` Neustart, `c/x` Kunden-SWDL, `p` OPS/RVC, `d/f` Diag Start/Ende, `t/y` Telefon, `m` MOST suspend, `l 0/1` Lock-Car, `b 0-3` BEM, `h 0-3` Temperatur, `z 0-3` IOC/Notabschaltung, `n` Sleep, `a` Timer-Default |

## Tests/Analyse (Modul „DLOG“)

| Befehl | Stufe | Funktion |
|---|---|---|
| `sr stack [id]`, `sr heap`, `sr qu` | L | Stack-/Heap-/Queue-Status |
| `sr soh+`/`soh-`/`sohr` | S | State-of-Health-Messung |
| `dlog once/cyc/stop/pause/reset/Mstart/Mstop/gett` | S | Durchsatzanalyse (erzeugt Last) |
| `eht cr/swi` | **G** | Test-Task für Error-Hook (löst Fehlerbehandlung aus) |
| `mutext start/time/cyc/kill` | **G** | Mutex-Test-Tasks |
| `srt start/resm/kill` | **G** | Reaktionszeit-Test-Tasks |
| `ttw crt/chgt/kill` | **G** | Lastsimulation bis 100 % CPU |
| `ff read <adr> <n>` | L | Speicher lesen |
| `ff div0/align/adr/assert/erise/prio` | **G** | erzwingt Absturz/Exception |
| `ff ht/htb/htkill` | **G** | hängender Thread → Watchdog-Reset |
| `ff swdg` | **G** | Watchdog-Füttern stoppen → Reset |
| `ff write/rwr <adr> <n>` | **G** | schreibt Testmuster in beliebige Adresse |
| `ff nfct [adr]` | **!!!** | springt an beliebige Adresse |

## Diagnose (`diag …`, Baum 0x801CD260)

| Befehl | Stufe | Funktion |
|---|---|---|
| `diag comp list` | L | überwachte Komponenten |
| `diag ps block list`, `diag ps item list`, `diag ps item read <mod> <item>` | L | Persistenz lesen |
| `diag dtc list id/sto/actv/pass/nt/all` | L | Fehlerspeicher lesen |
| `diag dataset list` | L | Datensätze mit CRC-Status |
| `diag swdl status` | L | SWDL-Status |
| `diag fid_list` | L | Diag-HiSIP-FIDs |
| `diag context` | S | Ausgabeformat |
| `diag comp alive/not_alive/ready/not_ready` | **G** | Komponentenflags fälschen |
| `diag ses`, `diag reset`, `diag mvb`, `diag adpt`, `diag act`, `diag cond_full`, `diag mil` | **G** | Session, Reset, Anpassung, Stellglied, km-Stand |
| `diag ps item edit/set/write/reset`, `diag ps block lock/unlock/reset`, `diag ps lock_mode/flush/wait` | **G** | Persistenz schreiben |
| `diag ps dtc store/report lock/unlock`, `diag ps flush lock/unlock` | **G** | persistente Sperren |
| `diag dtc actv/cf_actv/pass/cf_pass/clr/clr_all`, `diag dtc report/store lock/unlock` | **G** | DTCs setzen/löschen |
| `diag dataset start/do/finish/fix_crc/fix_crc_all` | **!!!** | Datensatz (Codierung) schreiben/CRC fälschen |
| `diag vipap/viphkp/apvip/hkpvip <fid> …` | **G** | rohe Diag-HiSIP-Nachrichten einspeisen |
| `diag swdl lock_unit/choose/get_train/start/back_doc/adpt/all` | **!!!** | Softwareupdate starten |

## UDS (`uds …`)

`uds <bytes>` führt einen UDS-Request **lokal im VIP-Diagnoseserver** aus (kein CAN-Versand); `uds add` sammelt
Bytes, `uds clear` leert. Dienste laut Tabelle 0x801E066C mit Session-Maske:

| SID | Dienst | Sessions | Stufe |
|---|---|---|---|
| 0x10 | DiagnosticSessionControl | alle | G |
| 0x11 | ECUReset | alle | G |
| 0x14 | ClearDTC | alle | G |
| 0x19 | ReadDTCInformation | alle | L |
| 0x22 | ReadDataByIdentifier | alle | L |
| 0x27 | SecurityAccess | nicht Default | G |
| 0x28 | CommunicationControl | nicht Default | G |
| 0x2E | WriteDataByIdentifier | alle | G |
| 0x2F | IOControlByIdentifier | alle | G |
| 0x31 | RoutineControl | nicht Default | G |
| 0x34–0x37 | Download/Upload/Transfer | nur Programmier-/Extended | !!! |
| 0x3E | TesterPresent | alle | L |
| 0x85/0x86/0x87 | ControlDTCSetting/ResponseOnEvent/LinkControl | nicht Default | G |
| 0x01–0x09, 0x23, 0x3D | (OBD/ReadMemory/WriteMemory) | – | ohne Handler |

## CAN (Modul „CAN“)

| Befehl | Stufe | Funktion |
|---|---|---|
| `trcv_state` | L | CAN-Transceiverstatus |
| `can-dummies <n>` | **G** | Dummy-Botschaften auf MIB-CAN senden |
| `mib-start`, `ican-start`, `cab03-state`, `cab04-state` | **G** | Netzwerkmanagement starten/stoppen |
| `ap-diag-resp <id> <len> <bytes…>` | **G** | Diag-Antwort „vom AP“ über ISO-TP senden (feste PDU, siehe Bericht) |
| `ap-ks-resp <id> <len> <bytes…>` | **G** | KS-(Komponentenschutz-)Antwort senden |
| `mmx_state`, `max_clust_time`, `ps_values`, `sub-system-activ` | **G** | Zustände simulieren / Werte senden |

## Theft / Debug-Eingang

| Befehl | Stufe | Funktion |
|---|---|---|
| `dbg_unlock <32 hex>` | G | Debug-Eingang mit 16-Byte-Geheimnis freischalten (Event 0x5DE) |
| `dbg_lock <32 hex>` | **!!!** | Debug-Eingang sperren (sperrt VIPCmd aus) |
| `theft_enable` | **!!!** | Diebstahlschutz aktivieren, macht ein Entwicklungsgerät zum Seriengerät (AP-Protection und Debug-Sperre dann aktiv) |

## Watchdog

| Befehl | Stufe | Funktion |
|---|---|---|
| `wdg_cfg` | L | Watchdog-IDs/Namen |
| `voltage` | L | Bordspannung |
| `wdg_stm <id>` / `wdg_rtm <id>` | **G** | Watchdog in/aus Testmodus |

## HKP

| Befehl | Stufe | Funktion |
|---|---|---|
| `hkp`/`HKP`/`HKP_Cmd <text>` | **G** | Text 1:1 an die HKP-Shell (Inhalt unbekannt) |

## HiSIP-Trace

| Befehl | Stufe | Funktion |
|---|---|---|
| `hisip_stat HKP/AP [on/rst/initial]` | L/S | Statistik (rst setzt Zähler zurück) |
| `hisip_channel <aid>` | S | Trace für einen Kanal |
| `hisip <node> <aid> <fid>` | S | Trace-Filter |
| `cpxy` | S | Com-Proxy-Traces |

## Tastenfeld, Dimmung, BAP, Beschleunigungssensor, Version

| Befehl | Stufe | Funktion |
|---|---|---|
| `version` | L | Versionsinfo |
| `kp_key <code> <state>`, `kp_knob`, `kp_ts`, `kp_prox` | S | Tasten/Drehgeber/Touch/Annäherung **simulieren** (geht als Tastenereignis an den AP) |
| `kp_tm`, `kp_tx`, `kp_lvds`, `kp_mech` | G | Tastenfeld-Tests |
| `dim xs xd` | S | Dimmwert |
| `dvi <ms>` | S | BAP-DVI-Intervall |
| `accel_xyz`, `accel_iic_r` | L | Beschleunigungssensor lesen |
| `accel`, `accel_sim`, `accel_init` | S | Sensor-App/Simulation |
| `accel_iic_w` | G | I²C schreiben |

## Tuner, Verstärker

Rund 70 Befehle (`tune`, `seek`, `list`, `req …`, `drv-*`, `d3r/d3w`, `sabre-*`, `AMFM_*`, `act`, `mvb`,
`amp_*`, `spk_diag` …), vollständig in `data/shell_commands.tsv`. Lesend sind `list`, `req …`, `drv-info`,
`drv-version`, `drv-wsh`, `drv-agc`, `d3r`, `sabre-read`, `amp_NXP_read`, `amp_ST_read`. Persistente
Änderungen machen `AMFM_area … s`, `AMFM_par w … s`, `REGION`, `HWC`, `PL`, `SPC`, `AMFM_init`
(Stufe G). Rohe Chip-Schreibzugriffe `d3w`, `sabre-write`, `amp_*_write` sind ebenfalls G.
`set_diagmode` blockiert die gesamte HMI-Kommunikation des Tuners (G).
