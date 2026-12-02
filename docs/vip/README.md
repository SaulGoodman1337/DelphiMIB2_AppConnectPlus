# VIP-Firmware (Delphi MIB2, VIP_20191212_SOP4.1) – Zerlegung und Fähigkeiten

Stand 30.11.2026. Nur statische Analyse: am Fahrzeug und an der VIP-Firmware wurde nichts geändert, nichts
geflasht, kein Befehl ausgeführt. **Belegt** heißt: direkt aus Tabelle/String/Pseudocode abgelesen (Adresse
angegeben). **Vermutet** heißt: plausible Deutung ohne vollständigen Codebeweis.

Weitere Dateien:
* [befehle.md](befehle.md) – alle VIP-Shell-/VIPCmd-Befehle mit Einstufung lesend/schreibend/gefährlich
* [hisip.md](hisip.md) – HiSIP-Rahmen, Kanäle, gesendete/empfangene FIDs
* [data/](data/) – Rohlisten (Shell-Befehle, HiSIP-TX, 1264 Eventnamen, statische Tabellen, Sektionen)
* [`tools/vip/vip_unpack.py`](../../tools/vip/vip_unpack.py) – Container → ELF + Tabellendump (reproduzierbar)
* [`tools/vip/*.java`](../../tools/vip/) – Ghidra-Headless-Skripte (Funktionen anlegen, Pseudocode/Strings exportieren)

## 1. Kurzfassung

* Der VIP ist der Fahrzeug-Controller des Radios: CAN (MIB-CAN/ICAN), BAP-Car-Menüs, Klemmen-/Power-Management,
  UKW/AM-Tuner, Verstärker, Tastenfeld, Persistenz, Diebstahlschutz und Watchdog. Zum QNX-Hauptprozessor (AP) und
  zum Standby-Controller (HKP) spricht er HiSIP.
* **Beliebige CAN-Frames senden oder als UDS-Tester andere Steuergeräte abfragen kann er nicht** – es gibt dafür
  weder Shell-Befehl noch HiSIP-Nachricht. Belegt sind nur: Antworten des eigenen Diagnoseservers, ein Tunnel, mit
  dem der AP ISO-TP-Daten auf **festen** PDUs des Radios ausgibt (CMR), und Test-/NM-Botschaften.
  Für eigene CAN-/VCDS-artige Abfragen bleibt der OBD-Dongle der richtige Weg.
* VIPCmd ist nur ein Relay zur VIP-Shell. Die Shell nimmt Befehle vom AP **nur bei freigeschaltetem
  „Debug input“** an (Entwicklungsgerät oder 16-Byte-Freischaltung). Auf einem Seriengerät verpuffen sie still.
  Das erklärt sehr wahrscheinlich, warum `VIPCmd tdev r 4` am Gerät nichts getan hat.
* Gefährlichste Befehle: `theft_enable`, `dbg_lock`, `ff nfct`, `diag swdl …`, `diag dataset …`, `tdev …`.

## 2. Datei, Container, Speicherlayout (belegt)

| | |
|---|---|
| Dateien | `firmware/VIP1.bin`, `VIP2.bin` im Repo mib2patch, je 2 621 440 Byte (= 2,5 MiB NOR-Partition) |
| SHA-256 | VIP1 `e1892b727050e11ae838a655f068e1bd9f4271fd6982d339611ab62fc0071716`, VIP2 `472a705499404ca38f9863d02b3b7c70f14cf195511db4ae95e75eda964f9ab9` |
| Unterschied | nur 7 Byte im Kopf (0x21–0x24 Prüfsumme, 0xB9/0xBC/0xC1 Slotkennung). Nutzdaten identisch → A/B-Kopien |
| Kopf 0x20 | Magic `22 66 88 55 33 CC`, Build `VIP_20191212_SOP4.1`, `12516 / 1251`, `20191212181612`, `STD2Nav_EU_VW AP_20191212_SOP4.1` |
| Sektionstabelle | ab 0x200: `u32 0x100, u32 9, u32 Anzahl=6, u32 2`, dann 6 × 0x54 Byte `{typ, name[64], off(+0x200), addr, filesz, memsz}` |
| Belegt | 0x202C07 von 0x280000 Byte |
| Updater | `/extbin/apps/bin/VIPUpdate` schreibt Partition 1/2 in `/dev/fs0` (NOR); `VIPUpdate -i` zeigt Partitionsinfo |

| Sektion | Adresse | Größe | Inhalt |
|---|---|---|---|
| 0 | 0x00000000 | 0x50 | Reset-Stub |
| 1 | 0x00000400 | 0x140 | Vektortabelle: SP `0x8042B90C`, Reset `0x8013354D`, Default-Handler `0x8012D635` |
| 2 | 0x000007F0 | 0x10 (bss) | – |
| 3 | **0x80000000** | 0x1EFBA8 | Code + Konstanten (.text/.const) – **Ladeadresse** |
| 4 | 0x80280000 | 0x198E40 (bss) | RAM |
| 5 | 0x80418E40 | 0x17ACC (0x12ACB init) | .data, Stack-Ende 0x8042B90C |

Code und Daten liegen also im DDR ab 0x80000000 (über die AMMU der IPU abgebildet, **vermutet**), nur Stub und
Vektoren im unteren Adressbereich.

## 3. Prozessor und Betriebssystem

* **Belegt:** TI SYS/BIOS `bios_6_37_05_35` (Pfade `C:/ti/bios_6_37_05_35/packages/ti/sysbios/...`), XDCtools,
  darauf eine XSAL-Schicht (`xsal_*_sysbios.c`), Komponentenstruktur „MIB core“ von Delphi.
* **Belegt:** Dieselbe Firmware unterstützt zwei Plattformen: String-Paare `M3Core`/`TI814X_PG2.0` und
  `M4Core`/`DRA7xx`, Boardnamen `J5ECO RadioBoard …`, `J6 HW01…HW04 Sample`, `J6 Nav HW04`, Datei `dio_j5e_j6.c`,
  L3-Ziele `IPU1_TARG`, `IPU2_TARG`.
* **Belegt:** Ghidra findet keine Gleitkomma-Operationen → Code ist für Cortex-M3 kompatibel übersetzt
  (Thumb-2, ohne FPU). Auf diesem Gerät (Jacinto 6, `DRA7xx`) läuft er auf einem **Cortex-M4-Kern der IPU**.
  Disassemblieren als ARM Thumb-2, Little Endian (Ghidra `ARM:LE:32:Cortex`).

## 4. Tasks und Module

### Threads (Tabelle 0x801D724C, belegt: Name, ID, Priorität, Stack)

| Thread | ID | Prio | Stack | | Thread | ID | Prio | Stack |
|---|---|---|---|---|---|---|---|---|
| SysPwrFail | 5 | 12 | 4 KiB | | AMFM_Mngr | 25 | 6 | 4 KiB |
| CAN | 7 | 11 | 4 KiB | | Amplifier | 26 | 6 | 4 KiB |
| CAN_MOST | 10 | 10 | 4 KiB | | Keypanel | 27 | 6 | 4 KiB |
| Nav_Sensor | 11 | 10 | 4 KiB | | CD_Handler | 28 | 6 | 4 KiB |
| PSD | 12 | 10 | 4 KiB | | AMFM_Diag | 29 | 6 | 4 KiB |
| Diagnostic | 13 | 10 | 4 KiB | | DLOG | 32 | 6 | 4 KiB |
| Com_Proxy | 14 | 10 | 4 KiB | | BAP Appl | 33 | 6 | 5 KiB |
| ComMgr_Ser | 15 | 10 | 4 KiB | | Theft_Prot | 34 | 6 | 4 KiB |
| CMgrSer_Rx | 16 | 10 | 4 KiB | | PStorage | 35 | 6 | 4 KiB |
| EL_Adpt_Tx | 17 | 10 | 4 KiB | | Dimming | 36 | 6 | 4 KiB |
| EL_Adpt_Rx | 22 | 10 | 4 KiB | | ED_Term | 37 | 6 | 4 KiB |
| Accel | 24 | 8 | 4 KiB | | Tcs_AP_Tcpip | 38 | 6 | 4 KiB |

Zusätzlich (aus Strings/Create-Aufrufen, belegt, ohne Tabellenwerte): `Startup` (Prio 31), Sysman, TCS
(„DG-TraceComServer“), `WdgSuperVi` (Watchdog-Supervisor), AMFM_Bgnd, RDS-Decoder, XSAL-Timer, SOH, Testthreads
der `ff`/`ttw`/`srt`-Befehle.

### Module

118 Modul-IDs (`*_MODULE_ID`), u. a. CAN, CAN_MOST_RTR, COM_MGR_ENCODE/DECODE/RTR/SER/SHM, COM_PROXY,
DIAG_* (CUST, GEM, IRC, MANUF, MPT, PS, TERM, COM_MAN), BAP_CAN_SERVICES, BAP_FRM_WRK, BAP_KOMBI, BAP_AMP,
THEFT_PROT, PERSISTENT_STORAGE, KEYPANEL, DIMMING, ACCEL, AMPLIFIER(_DRV), TAS54XXB/TDF85XX/DAX50LV-Verstärker,
AM_FM_* (≈30), RDS_DECODER, TUNER_MGR, RV_CAMERA, SPLASH_SCR, NAV_SENSOR_RTR, PSD, SOH, TCS_AP, VIP_LOGGER,
HKP_LOGGER, EASYLINK_ADAPTOR, DESIP, XSAL_*.

Quelldateien (aus Assert-/Trace-Strings) gruppiert:

* **CAN/Netz:** `can_ctrl.c`, `can_il_rx.c`, `can_il_tx.c`, `can_tp.c`, `can_trcv.c`, `can_diag.c`,
  `can_most_rtr.c`, `nmh.c`, `nmh_partial.c`
* **BAP:** `bap_dispatcher.c`, `bap_can.c`, `bap_app_*.c` (acc, amplifier, awv, bc, brake, charisma, clock,
  doorlocking, ecall, eff_ass, elight, eni, exbox, homelink, hybrid, ilight, isafety, ldw, mirror, mke,
  nightvision, pd_ass, rd, sc, seat, seat_pneumatic, sia, stst, swa, tad, tsd, um, wiper …), `bap_car_*.c`
  (asd, ecall, eni, kombi, mfl, nav, online_fcts, phone, sds)
* **HiSIP:** `com_mgr_encode_hisip_*.c`, `com_mgr_decode_hisip_*.c`, `com_proxy_*.c`, `com_mgr_rtr.c`, `desip_*`
* **Diagnose:** `diag_*.c`, `uds_cfg.c`, `deh_cfg.c`
* **System:** `sys_man*.c`, `sys_power_fail.c`, `sys_run_level.c`, `wdg_supervisor.c`, `dlog_*`, `theft*.c`,
  `pstorage_task.c`, `main.c`, `startup_thread.c`, `test_thread.c`, `remote_control_*.c`
* **Audio/Tuner:** `amfm_*`, `rds_*`, `tuner_dirana3_*`, `tuner_sabre_*`, `amplifier_*`, `tas54xxb_amp_drvr.c`
* **Sonstiges:** `keypanel_*`, `dimming_*`, `accel_drv_ais328dq.c` (Beschleunigungssensor), `nav_psd_rtr.c`,
  `nav_sensor_rtr.c`, `cd_handler.c`, `easylink_adaptor_*`

## 5. HiSIP

Kurz (Details in [hisip.md](hisip.md)): 19 Kanäle, Rahmen `[knoten, 2, AID, FID, daten]`, FID =
`(Funktion<<2)|Typ` mit Typ REQ/REPORT/CMD (Typregel vermutet). 263 gesendete AID/FID-Kombinationen aus den
Encodern extrahiert, Empfangsdispatcher pro AID adressiert. Für eigene Zwecke interessant:

* **AID 0x50 BAP_CM** – Car-Menüs (Klima, Licht, Sitze, RDK, Assistenz …) zwischen AP und Fahrzeug. Das ist der
  Weg, über den die HMI die CAR-Menüs bekommt; die Daten kommen am AP als DSI an (siehe aa-vehicle-app-Analyse).
* **AID 0x16 CAN_MOST_RTR** – Diag-/KS-Tunnel und „STD_CAN_MSG“ (siehe Abschnitt 7).
* **AID 0xF1 DEBUG** – Shell-Befehle (FID 0x06) und HKP-Shell (FID 0x09/0x15).
* **AID 0x10 KEYBOARDS** – Tasten/Drehgeber des Tastenfelds an den AP.

## 6. CAN und BAP

### Belegt

* **Diagnose-/TP-Empfangstabelle 0x801E1688** (25 × `{can_id, cfg*, flags}`):
  11 bit `0x773`, `0x700`, `0x76F`, `0x76D`, `0x770`, 4 × `0x280`; 29 bit `0x17FC0173`, `0x17FC016F`,
  `0x17FC016D`, `0x17FC0170`, `0x17F8F073/F173/F273`, `0x17FAF073/F173/F273`, `0x17FE05F0/05F1/05F2`,
  `0x17FE060E`, `0x17FE0647`, `0x17FE0636`.
  Deutung (**vermutet**): `0x773` = physische UDS-Anfrage an Adresse 0x5F (Radio), `0x700` = funktionale Anfrage,
  `0x76D/0x76F/0x770` und `0x17FC016D/6F/70/73` = weitere eigene Diagnoseadressen (Subsysteme/29-bit-Varianten),
  die `0x17F8…/0x17FA…/0x17FE…`-IDs = Komponentenschutz- und BAP-Transport.
* **Zeitüberwachte Botschaften** (Timeout-DTC-Namen, belegt): `AIRBAG_01`, `BEM_02`, `DIMMING_01`, `ESP_10`,
  `GATEWAY_7x`, `CLAMPS_STATUS_01` (= `Klemmen_Status_01`), `KOMBI_01`, `MOTOR_26`, `SYSTEMINFO_01`, `VIN_01`,
  `BCM_01`, `KLIMA_02`, `MMI_05`, `SMLS_01`, `VSG_01`. Weitere erwähnte Botschaften: `ESP_02`, `ESP_24`, `LR_01`,
  `TLO_01/02`, `NavPos/Nav_Pos_01`, `Nav_Data_01…03`, `PSD_SR_04…06`, `PSD_LR_01`.
* **Gesendete Navi-Botschaften:** Events `CAN_EV_TRANSMIT_NAV_DATA_01…03`, `CAN_EV_TRANSMIT_NAV_POS_01`,
  `CAN_EV_TRANSMIT_TLO_01/02` (Navi-Daten aus dem AP gehen über den VIP auf CAN).
* **BAP-Funktionseinheiten mit Timeout-DTC** (Tabelle 0x801B11E4): KLIMA, PARK_HEATER, HUD, ACC,
  AIR_SUSPENSION, RDK, INT_LIGHT, EXT_LIGHT, PARK_ASSISTANCE_OPS, REAR_VIEW_CAMERA, WIPER, DOOR_LOCKING, MIRROR,
  BC_SETUP, SEAT_1/2, TIME_DATE, SIA, UNIT_MASTER, GARAGE_DOOR_OPEN, Charisma, NightVision, LDW_HCA, SWA, AWV,
  Hybrid, Sideview, BELT_TIGHTER, SIGN_DISP, MKE, BCME, TILT_ANGLE, BATTERY_MANAGEMENT, BREAK,
  START_STOP_CONDITIONS, DVBT_TUNER, AMPLIFIER, RSE, NOTRUF_MODUL, SPECIAL_FEATURES, TRAILER_ASSISTANT, ENI,
  EXBOXM2, RANGE_DATA, PEDESTRIAN_ASSIST, SITZPNEUMATIK, EFFICIENCY_ASSIST, DISPLAY_CONFIG.
* Netzwerkmanagement `nmh.c` für MIB-CAN und ICAN, Wakeup-/Sleep-Logik im Sysman.

### Nicht gefunden (offen)

Die Zuordnung **CAN-ID ↔ Botschaftsname** für den normalen Interaction Layer (`can_il_rx.c`/`can_il_tx.c`) ist
handle-basiert generiert; die ID-Tabellen des CAN-Treibers wurden nicht lokalisiert (weder als u32 noch als
DCAN-ARB-Registerwert). Daher keine vollständige ID-Liste – nur die Diagnose-IDs oben.

## 7. Kann der VIP beliebige CAN-Frames oder ISO-TP/UDS als Tester senden?

**Antwort: Nein, nicht ohne Firmware-Änderung (belegt, mit Restunsicherheit bei unentdeckten Pfaden).**

1. **Shell:** Kein Befehl nimmt eine CAN-ID entgegen. Die CAN-Befehle sind NM-Start/Stopp, `can-dummies`
   (setzt einen Dummy-Modus, `0x800099CC`), `ps_values`, und die Simulationen `ap-diag-resp`/`ap-ks-resp`.
2. **`uds …`** ruft den **eigenen** Diagnoseserver des VIP lokal auf (`0x800F5DC4` → Tabelle 0x801E066C mit
   Session-Prüfung). Es geht nichts auf den Bus, und es gibt keine Ziel-Adresse.
3. **ISO-TP-Senden** (`CMR_TP_SendMsg`, `CAN_EV_TP_TX_MESSAGE_REQ`) wird nur von zwei Stellen benutzt:
   * `CMR_Tx_Diag_Msg` (`0x80088EF0`): Der AP liefert über HiSIP AID 0x16 bis 4095 Byte und einen **Kanalindex
     0–6**. Der Index wird über die feste Tabelle `0x801EB184`/`0x801EB192` auf eine TX-PDU-Nummer
     (`0x0F 0x10 0x11 0x01 0x12/0x16 0x13/0x17 0x14/0x18`) abgebildet. Die CAN-ID steckt in der PDU-Konfiguration,
     ist also **nicht wählbar**. Zweck: Antworten des AP-Diagnosemanagers (Radio-Adresse 0x5F) auf den Bus bringen.
   * `CMR_Tx_KS_Msg` (`0x80088B2C`): gleiches Prinzip für Komponentenschutz.
   * `ap-diag-resp`/`ap-ks-resp` füttern genau diesen Pfad (max. 32 Byte).
   Damit ließe sich höchstens ein ISO-TP-Paket **auf der Antwort-ID des Radios** ausgeben. Ein anderes Steuergerät
   hört auf diese ID nicht als Anfrage, und die Antworten anderer Steuergeräte (z. B. `0x7E8`) stehen nicht in der
   RX-Tabelle → keine Tester-Rolle.
4. **„STD_CAN_MSG“** (`COM_PROXY_CAN_MOST_STD_CAN_MSG_CMD`, `0x80089760`): kopiert max. 13 Byte in ein
   16-Byte-Telegramm (`[kanal, länge, typ, daten]`) und schickt es als Event 0x23B an den CAN-Thread. Gesendet
   werden laut Sysman nur vordefinierte „CMR-Standardbotschaften“ (Flag `can_send_cmr_msgs_flag`, Klemmen-Timeout).
   Ob dort eine ID frei wählbar ist, wurde nicht bis zum Treiber verfolgt → **offen, aber unwahrscheinlich**.
5. **Debug-/Testbefehle:** `ff write`/`ff nfct` könnten theoretisch beliebigen Code ausführen – das ist Ausnutzen
   eines Testbefehls, verletzt die Projektregeln und wäre ohnehin nur bei freigeschaltetem Debug-Eingang möglich.

**Empfehlung:** Für VCDS-artige Funktionen (Klimadaten, Messwerte anderer Steuergeräte) weiter den OBD-Dongle
verwenden. Was der VIP schon an Fahrzeugdaten bekommt, erreicht der AP über BAP_CM/VEHICLE_IF bzw. DSI.

## 8. VIPCmd

Siehe [befehle.md](befehle.md). Kernaussagen:

* 20 Shell-Module, 127 Befehle, 60 Unterbefehle, dazu der `diag`-Baum mit 108 Knoten.
* Annahme nur bei freigeschaltetem Debug-Eingang (Abschnitt „Wie VIPCmd funktioniert“).
* `tdev r <n>` löst `SYS_EV_TD_SYSTEM_RESTART` aus. Ursachentabelle 0x801EA5AC (Index belegt durch
  Tabellenreihenfolge, Verwendung als `n` vermutet): 0 HW_RESET, 1 HKP_WD_RESET, 2 VIP_WD_RESET, 3 AP_WD_RESET,
  **4 MANUAL_RESET**, 5 WAKEUP_FROM_SLEEP, 6 SWDL_NORMAL, 7 SWDL_FINISHED, 8 DIAG, 9 HMI_RESET, 10 MMX_RESET,
  11 THEFT_FORCE_EB, 12 MAN_DIAG, 13 RCC_SWDL_EM, 14 MMX_SWDL_EM, 15 RESET_3V3_FAULT, 16 INIC_RESET,
  17 FAST_SHUTDOWN_MMI_OFF, 18 DSP_WD_RESET, 19 PWR_GOOD_AGAIN, 20 CAN_WAKEUP_DRG_SHUTDOWN. Die bisherige
  Projektnotiz hatte ab Index 8 eine Verschiebung (DIAG fehlte); Index 4 stimmt.

## 9. Watchdog (belegt, `wdg_supervisor.c`, Thread `WdgSuperVi`)

* Zweistufig: Der VIP-eigene SOH-Thread füttert den Hardware-Watchdog (`SOH_EV_FEED_WATCHDOG`, Timer
  `update_watchdog`). Der HKP ist übergeordneter „Wd_Manager“ und kann den VIP zurücksetzen.
* Überwachte Instanzen: `-Wd_MASTER_Gateway-`, `-Wd_MASTER_Clamp15-`, `-Wd_MASTER_MMI_IOC-`,
  `-Wd_MASTER_QCritical-`, `-Wd_VIP_SOH-`, `-Wd_AP_Supervisor-`.
* **AP-Überwachung:** Der AP muss Alive-Meldungen schicken. Stufen FIRST_WARNING → SECOND_WARNING → TIMEOUT:
  „-%s- is DEAD → Request HKP Reset“, ab Wd_Appl-Zähler ≥ 5 „Request Shutdown to IOC/OFF“. Weitere Aktionen:
  Shutdown an HKP, Übergang in IOC, „send CL15 OFF and cancel online mode requests“.
* Zähler „DeadMode / Wd_Appl / Manual“ werden persistent geführt; Watchdog-Ereignisse gehen per IRC an die
  Diagnose. Testmodus über `wdg_stm`/`wdg_rtm` (nicht benutzen).

## 10. AP-Schutz-Prüfung

Bereits gesondert analysiert (PR #47, `docs/analysis/ap-protection-ausloeser.md` auf dem damaligen Branch):
`theft_sc_fsm.c` vergleicht zwei CRC32-Werte, die der AP-SystemManager über 11 feste Dateien berechnet, mit den
in der Persistenz gespeicherten Werten; zu viele Abweichungen → Neustart in den Notfallmodus (EMB). Die Strings
`Get_Ps_Checksums`/`Are_Checksums_Initial` (Tabelle bei 0x800465A4) liegen im selben Modul.

Neu aus dieser Analyse: Die Ausnahme für **Entwicklungsgeräte** und die **Debug-Eingang-Freigabe** hängen an
derselben Bedingung (Diebstahlschutz nicht aktiviert, `0x8042B6CD` = 0, bzw. SC-Byte `0xDE`). `theft_enable`
würde beides auf einem Entwicklungsgerät scharf schalten.

## 11. Was ohne Firmware-Änderung sicher nutzbar ist

* **Immer (rein statisch):** alle Listen in diesem Ordner; `VIPMisc -d`/`-s` (Builddatum/-nummer) und
  `VIPUpdate -i` (Partitionsinfo) laufen auf QNX und lesen nur.
* **Nur wenn der Debug-Eingang offen ist, und nur lesend** (Stufe L in befehle.md): `version`, `help`, `tasks`,
  `sr stack/heap/qu`, `hisip_stat AP`, `wdg_cfg`, `voltage`, `trcv_state`, `diag dtc list all`,
  `diag ps item list`, `diag dataset list`, `diag swdl status`, `evt <id>`, `r <addr> <len>`.
* **Über die normalen Pfade, ohne VIPCmd:** Fahrzeugdaten über BAP_CM/VEHICLE_IF → DSI (bereits genutzt von
  aacar/hmi-ext), Tastenereignisse über KEYBOARDS → DSIKeyPanel (bereits genutzt für Tastenumbelegung).
* **Nicht nutzbar:** freie CAN-Botschaften, UDS-Tester, Ändern von Codierung/Datensätzen.

## 12. Vorschlag für einen Live-Test (nur mit Daniels Freigabe)

Ein einziger lesender Befehl genügt, um zu klären, ob VIPCmd an diesem Gerät überhaupt ankommt:

```
/extbin/apps/bin/VIPCmd version
```

Danach im VIP-Log/Trace (VIPLogger) nach der Versionsausgabe suchen. Kommt nichts, ist der Debug-Eingang gesperrt
und alle VIPCmd-basierten Ideen (auch der Neustart über `tdev`) sind auf diesem Gerät hinfällig.

## 13. Methode und Grenzen

* Container mit `tools/vip/vip_unpack.py` in ELF gewandelt, Ghidra 11.1.2 headless (Auto-Analyse, danach
  `MkFuncs.java`: Funktionen an allen Thumb-Codezeigern anlegen → 11 977 Funktionen), `Export.java` für
  Pseudocode, Funktionsliste und String-Querverweise. Diese Exporte enthalten Originalcode und werden **nicht**
  eingecheckt.
* Shell-Befehle aus allen Aufrufen der Registrierfunktionen `0x800CF048` (Befehl) und `0x800CF0DA`
  (Unterbefehl) extrahiert; Modulnamen aus der Init-Tabelle `0x801E6D30`.
* HiSIP-TX aus Encoder-Funktionen (Schreibzugriffe `buf[2]=AID`, `buf[3]=FID` vor `0x800F2924`). Bei Funktionen
  mit mehreren Nachrichten wurde nur die erste erfasst → Liste kann unvollständig sein.
* Kein Gerätetest. Alle Aussagen über das Laufzeitverhalten (Debug-Eingang an diesem Gerät, Ausgabeweg der Shell)
  sind ungetestet.
