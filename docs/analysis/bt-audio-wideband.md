# Bluetooth-Audioqualität: Wideband-Telefonie (mSBC) und SBC-Bitpool

Stand 2026-12-02. Firmware MST2_EU_VW_P0879D, PhoneServer `/extbin/apps/bin/PhoneServer`
(3 996 696 Byte, sha256 `bc80d850e17884a3…`, aus `mib2patch/firmware/EXTBIN_APPS.bin`),
ALPS-Modul-Firmware `20150522_UGZZF_X101B_D409.mot` (läuft auf dem Modul, Basis 0x18010000,
SH-2A big-endian). Baut auf `bt-wlan-modulfirmware-mods.md` (PR #72) auf.

Ergebnis in einem Satz: **Wideband-Telefonie ist host-seitig schaltbar** (Modul-Konfigschalter
`WBS_enable`, den PhoneServer nie setzt), **der SBC-Bitpool nicht** (kein Host-Parameter, steckt in
der Modul-Firmware; Modul flashen ist tabu).

## 1. Wer macht was

| Teil | Wo | Befund |
|---|---|---|
| BT-Stack (HCI, L2CAP, RFCOMM, HFP, A2DP/AVDTP) | ALPS-Modul (SH-2A, BlueDragon) | Codec-Aushandlung (CVSD/mSBC, SBC-Parameter) passiert hier |
| Funk/Audio-DSP | CSR8311 im Modul (PSKeys, `lsf_a2dp_br_*.psr`) | SBC-Dekodierung und PCM zum Host |
| Steuerung | PhoneServer über UART (`AlpsThread`, Rahmen + Nachrichten-ID) | konfiguriert das Modul beim BT-Start |
| WLAN/PAN/DUN | `devnp-ugzzf-dra74x.so` (SDIO) | kennt die BT_APPL-Namen, für Audio irrelevant |

PhoneServer schaltet keine Abtastrate am Host um: der WBS-Status wird nur für die GEM-Anzeige
gespeichert (Getter 0x3bdb24 wird nur aus der GEM-Diag-Verteilung 0x2c41b0 gerufen). Das Modul
liefert also selbst passendes PCM (VoCLE-Echo-/Rauschunterdrückung im Modul hat eigene
Schmal-/Breitband-Bänke, `BT_APPL_VOCLE_SYS_SET_BANK_PARAM`).

## 2. Modul-Konfig-DB (D409)

Tabelle ab **0x18157F70**, 192 Einträge à 16 Byte (big-endian):
`u16 id | u16 idx | u8 size | u24 offset | u8 typ | 3×pad | u32 Namenszeiger`.
Vollständige Liste: [`alps-d409-konfig-db.txt`](alps-d409-konfig-db.txt).

Für Audio relevant:

| ID | Größe | Name | Wer setzt es |
|---|---|---|---|
| 0x100A / 0x105A | 2 | `hf_supported_features` (Instanz 0/1) | PhoneServer: **0x00F7** |
| 0x100F / 0x105F | 1 | `WBS_enable` (Instanz 0/1) | **niemand** (Modul-Standard) |
| 0x100E | 1 | `sco_mode_control` | niemand |
| 0x1010 / 0x1060 | 1 | `sco_policy` | niemand |
| 0x1009 / 0x1059 | 1 | `audo_disable_ecnr` | niemand |
| 0x20F1 | 2 | `avp_supported_features` (AVRCP/A2DP) | niemand |

`hf_supported_features = 0xF7` = EC/NR, 3-Wege, CLI, Lautstärke, erweiterter Rufstatus,
erweiterte Rufsteuerung, **Codec Negotiation (Bit 7)**. Bit 3 (Sprachwahl) ist aus.
Ein SBC-Bitpool-, Abtastraten- oder Codec-Parameter für A2DP **kommt in der DB nicht vor**.

## 3. Wie PhoneServer das Modul konfiguriert

- Nachrichten an das Modul: `u16 msgId | u16 len | payload` (Writer `0x46934c` = u16,
  `0x4692d0` = u8). `BT_APPL_SET_CONFIGURATION` hat Typ **0x200**, Nutzlast ein TLV
  `u16 konfigId | u16 len | wert`.
- TLV-Writer im PhoneServer: 0x3a520c (0x3001 instance_select), 0x3a5288 (0x0352),
  0x3a5314/5350/538c (0x5001-0x5003 priority_pbap/hfp/spp), 0x3a5448 (0x501A), 0x3a54c4 (0x3031),
  **0x3a5540 (0x100A hf_supported_features)**, 0x2f39b8 (0x0304), 0x2f3858 (0x0306),
  generisch 0x3a53c8 (`{u16 id, u8 wert}`).
- Nachrichten-Objekte (76 Byte, `operator new`): 0x3a88a4 = SetConfig(hf-features),
  **0x3a8930 = SetConfig(u16 id, u8 wert) generisch**; anhängen an die Sendeliste mit
  **0x3a8dd4** (`list << msg`, gibt list zurück).
- **PWR_StartBt** (PS_PWR.cpp, ab ca. 0x3a1d00) baut beim Bluetooth-Start die Konfigliste:
  `hf = 0xF7` (0x3a202c), Instanz 1 = 0xF7 nur bei Zwei-Telefon-Betrieb, dann
  `list << hf(0)` (0x3a21fc/0x3a220c) und `list << hf(1)`; zweiter, gleich gebauter Pfad bei
  0x3a2498/0x3a24a8. `WBS_enable` wird nirgends gesendet (kein Aufbau mit ID 0x100F/0x105F).

## 4. Was heute ausgehandelt wird (nachprüfbar)

- Das Modul meldet bei jedem SCO-Aufbau, ob Breitband läuft: Handler 0x33f048 nimmt Byte 20 der
  Meldung → `PS_GEMDiag_updateWBSActive` (0x3bda98) → int **0x00503154**; SCO-Abbau (0x33f08c)
  setzt 0. GEM zeigt das ab Werk: **GEM → Telephone → „WBS activity“** (Persistenz-Key
  `per 0x01b800e1 64`, `Telephone.esd`).
- Ob das Handy mSBC kann, hängt am Modul-Schalter `WBS_enable`: nur dann bietet das Modul mSBC
  in AT+BAC an. Weil PhoneServer ihn nicht setzt, gilt der (unbekannte) Modul-Standard. Der
  Monitor von `btaudio` schreibt den Status jedes Gesprächs nach `mods/log/btaudio.log`.

## 5. Der Mod: btaudio (`features/bt-audio`, SD `mods/btaudio`, Schalter `mods/BT_WIDEBAND`)

- Nur RAM, keine Datei wird verändert, nichts aus der AP-Prüfliste berührt.
- `btaudio hook` hängt sich wie `pspatch hook` als Debugger an PhoneServer und setzt
  Ausführungs-Breakpoints auf **0x3a2210 und 0x3a24ac** (jeweils `mov r4, r0` direkt nach
  `list << hf(0)`) sowie auf 0x10a418 (`_init`, läuft nur beim Prozessstart) als Rücksprungfalle.
- Bei Treffer ruft btaudio **im angehaltenen PhoneServer-Thread** die vorhandenen Funktionen auf:
  `obj = operator new(76)` (0x10aea8), `SetConfig(obj, {0x100F, 1})` (0x3a8930),
  `list << obj` (0x3a8dd4), dasselbe für 0x105F. Danach Original-Register zurück, `mov r4, r0`
  nachgebildet, pc = Treffer + 4. Code wird nicht geschrieben (procfs lehnt Code-Schreiben ab,
  siehe PAN-Thread); PhoneServer sendet die zwei zusätzlichen SET_CONFIGURATION selbst.
- Vor dem Anhängen prüft btaudio die Signatur (String @0x4b9930) und 6+6+3+4+4+2 Original-Wörter
  an allen benutzten Adressen. Andere Firmware = nichts wird gesetzt.
- Ein Kind-Prozess liest 0x503154 jede Sekunde (nur lesend) und loggt jede Änderung.
- Wirkt beim nächsten Bluetooth-Start (Radiostart; oder Bluetooth im Menü aus/an).
- Nicht gleichzeitig mit `pspatch hook` (PAN-Patch, `pan_patch=1`): das Skript startet dann
  keinen Hook und loggt das.

**Ungetestet auf dem Radio.** Risiko: schlägt der Debug-Eingriff fehl, hängt oder stürzt
PhoneServer (Telefon/BT weg bis Radio-Neustart). Rückfall: `mods/BT_WIDEBAND` löschen oder im
GEM ausschalten; Radio-Neustart stellt immer den Originalzustand her.

Erwartung beim Test: im Log `WBS_enable=1 eingereiht fuer 2/2 HFP-Instanzen`, danach bei einem
Telefonat `WBS aktiv=1 -> Gespraech in BREITBAND`. Steht dort schon ohne Hook `WBS aktiv=1`, ist
`WBS_enable` im Modul ab Werk an und der Hook bringt nichts.

## 6. SBC-Bitpool (A2DP-Musik)

- Kein Konfig-Eintrag in der Modul-DB, kein Parameter im PhoneServer, keine Nachricht in den
  66 `BT_APPL_*`-Typen. Die SBC-Fähigkeiten (max. Bitpool) meldet der AVDTP-Endpunkt im Modul
  (BlueDragon `layer\AV\avdtp*.c`), dekodiert wird im CSR8311.
- Ändern ginge nur per Patch der Modul-Firmware → **nicht machbar ohne Flash (verboten)**.
- Praxis: Android sendet SBC ohnehin mit Bitpool ≤ 53 (Standard „High Quality“, ca. 328 kbit/s
  bei 44,1 kHz Joint Stereo). Ein höherer Max-Bitpool beim Empfänger brächte nur mit „SBC XQ“
  (Dual Channel, Entwickleroptionen) etwas. Mit Android Auto über aa-proxy läuft Musik ohnehin
  nicht über A2DP, sondern im AA-Strom (AAC/PCM über WLAN/USB) – dort ist BT-SBC egal.

## 7. Quellen und Werkzeuge

- `arm-linux-gnueabi-objdump -d PhoneServer`, Adressen via movw/movt-Paare (Skript im Thread).
- Modul: `objcopy -I srec -O binary …D409.mot`, Tabelle per Zeigersuche auf die Namensstrings.
- Nichts davon (Firmware-Bytes) wird veröffentlicht; nur Adressen, IDs und Namen.
